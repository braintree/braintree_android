package com.braintreepayments.api.paymentactions

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import com.braintreepayments.api.core.Authorization
import com.braintreepayments.api.core.BraintreeClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * End-to-end 3D Secure journeys on a device/emulator, through the real [PaymentActionsClient],
 * [NextActionHandler], [PaymentActionsService] and [BraintreeClient] (real HTTP, real config fetch).
 *
 * Only two edges are faked, because the sandbox schema doesn't serve 3DS `nextAction`s yet:
 *  - the server: a [MockWebServer] plays both the config endpoint and the Payment Actions GraphQL
 *    API. The client token's `configUrl` points at it
 *  - Cardinal: [FakeThreeDSecureProvider] returns canned results.
 *
 * TODO: once 3DS is deployed to sandbox, point these at real flows and drop the fakes.
 */
@RunWith(AndroidJUnit4ClassRunner::class)
class ThreeDSecurePaymentActionFlowTest {

    private lateinit var context: Context
    private lateinit var mockWebServer: MockWebServer
    private val graphQL = FakeGraphQLApi()

    /**
     * Extra [FakeGraphQLApi]s, one per client token, keyed by the token's fingerprint (the value sent in the
     * `Authorization` header). Lets a test script different responses per client. Requests whose fingerprint
     * isn't registered here fall back to [graphQL].
     */
    private val graphQLByFingerprint = ConcurrentHashMap<String, FakeGraphQLApi>()
    private val provider = FakeThreeDSecureProvider()
    private val card = CreditCard(number = "4000000000001091", expirationMonth = "12", expirationYear = "2030")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        mockWebServer = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    // The SDK appends query params (e.g. ?configVersion=3), so match on the path alone.
                    return when (request.requestUrl?.encodedPath) {
                        CONFIG_PATH -> MockResponse().setBody(configurationJson())
                        GRAPHQL_PATH -> {
                            val fingerprint = request.getHeader("Authorization").orEmpty().removePrefix("Bearer ")
                            (graphQLByFingerprint[fingerprint] ?: graphQL).handle(request.body.readUtf8())
                        }
                        else -> MockResponse().setBody("{}") // analytics and anything else we don't care about
                    }
                }
            }
            start()
        }
    }

    @After
    fun tearDown() {
        mockWebServer.shutdown()
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun deviceDataThenSuccessfulChallenge_completes() = runFlow {
        graphQL.submitResponse = paymentAction("REQUIRES_CUSTOMER_ACTION", 1, authentication)
        graphQL.signalResponses += paymentAction("REQUIRES_CUSTOMER_ACTION", 2, challenge)
        graphQL.signalResponses += paymentAction("SUCCEEDED", 3)

        val result = submitForPaymentAction(card)

        assertEquals("pa123", assertResult<PaymentActionResult.Completed>(result).id)
        assertEquals(listOf("deviceDataCollection", "challenge"), graphQL.signalledActionNames())
        // The SDK sends back exactly what the provider produced, and presents what the server asked for.
        val (deviceData, challengeSignal) = graphQL.signalledActions
        assertEquals("df-ref-1", deviceData.getJSONObject("deviceDataCollection").getString("dfReferenceId"))
        assertEquals("server-jwt-1", challengeSignal.getJSONObject("challenge").getString("cardinalAuthenticationJWT"))
        assertEquals("mpi-1" to "payload-1", provider.presentedChallenge)
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun frictionless_completesWithoutChallenge() = runFlow {
        graphQL.submitResponse = paymentAction("REQUIRES_CUSTOMER_ACTION", 1, authentication)
        graphQL.signalResponses += paymentAction("SUCCEEDED", 2)

        assertResult<PaymentActionResult.Completed>(submitForPaymentAction(card))

        assertEquals(listOf("deviceDataCollection"), graphQL.signalledActionNames())
        assertNull(provider.presentedChallenge)
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun manualConfirmation_handsOffConfirmBeforeAndAfter3DS_thenCompletes() = runFlow {
        graphQL.submitResponse = paymentAction("READY_FOR_CONFIRMATION", 1)
        val submitResult = assertResult<PaymentActionResult.ServerActionRequired>(submitForPaymentAction(card))
        assertEquals(ServerAction.CONFIRM, submitResult.serverAction)

        // The merchant server confirms out of band; the SDK resumes from the server's state, runs 3DS,
        // and the server asks for a second confirm of the authenticated payment.
        graphQL.getResponses += paymentAction("REQUIRES_CUSTOMER_ACTION", 2, authentication)
        graphQL.signalResponses += paymentAction("REQUIRES_CUSTOMER_ACTION", 3, challenge)
        graphQL.signalResponses += paymentAction("READY_FOR_CONFIRMATION", 4)
        val authenticated = assertResult<PaymentActionResult.ServerActionRequired>(handleNextAction())
        assertEquals(ServerAction.CONFIRM, authenticated.serverAction)
        assertEquals(listOf("deviceDataCollection", "challenge"), graphQL.signalledActionNames())

        graphQL.getResponses += paymentAction("SUCCEEDED", 5)
        assertResult<PaymentActionResult.Completed>(handleNextAction())
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun manualCapture_endsAtCaptureHandoffAfter3DS() = runFlow {
        graphQL.submitResponse = paymentAction("REQUIRES_CUSTOMER_ACTION", 1, authentication)
        graphQL.signalResponses += paymentAction("REQUIRES_CUSTOMER_ACTION", 2, challenge)
        graphQL.signalResponses += paymentAction("REQUIRES_CAPTURE", 3)

        val result = assertResult<PaymentActionResult.ServerActionRequired>(submitForPaymentAction(card))

        assertEquals(ServerAction.CAPTURE, result.serverAction)
        assertEquals(listOf("deviceDataCollection", "challenge"), graphQL.signalledActionNames())
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun abandonedChallenge_returnsThreeDSecureCanceled_thenRetryCompletes() = runFlow {
        graphQL.submitResponse = paymentAction("REQUIRES_CUSTOMER_ACTION", 1, authentication)
        graphQL.signalResponses += paymentAction("REQUIRES_CUSTOMER_ACTION", 2, challenge)
        provider.challengeResult = ChallengeResult.Abandoned()

        val canceled = assertResult<PaymentActionResult.ThreeDSecureCanceled>(submitForPaymentAction(card))

        assertEquals("pa123", canceled.id)
        assertEquals(listOf("deviceDataCollection"), graphQL.signalledActionNames()) // challenge never signaled

        // The Payment Action is unchanged server-side, so the shopper can retry the challenge.
        provider.challengeResult = ChallengeResult.Completed("server-jwt-1")
        graphQL.getResponses += paymentAction("REQUIRES_CUSTOMER_ACTION", 2, challenge)
        graphQL.signalResponses += paymentAction("SUCCEEDED", 3)

        assertResult<PaymentActionResult.Completed>(handleNextAction())
        assertEquals(listOf("deviceDataCollection", "challenge"), graphQL.signalledActionNames())
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun softDecline_pollsProcessing_thenAuthenticatesAndCompletes() = runFlow {
        graphQL.submitResponse = paymentAction("PROCESSING", 1)
        graphQL.getResponses += paymentAction("REQUIRES_CUSTOMER_ACTION", 2, authentication)
        graphQL.signalResponses += paymentAction("REQUIRES_CUSTOMER_ACTION", 3, challenge)
        graphQL.signalResponses += paymentAction("SUCCEEDED", 4)

        assertResult<PaymentActionResult.Completed>(submitForPaymentAction(card))

        assertEquals(listOf("deviceDataCollection", "challenge"), graphQL.signalledActionNames())
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun failedAuthentication_isStillSignaled_andServerDecidesOutcome() = runFlow {
        graphQL.submitResponse = paymentAction("REQUIRES_CUSTOMER_ACTION", 1, authentication)
        graphQL.signalResponses += paymentAction("REQUIRES_CUSTOMER_ACTION", 2, challenge)
        graphQL.signalResponses += paymentAction("REQUIRES_PAYMENT_METHOD", 3)
        provider.challengeResult = ChallengeResult.Completed("server-jwt-1", isAuthenticated = false)

        assertResult<PaymentActionResult.PaymentMethodRequired>(submitForPaymentAction(card))

        assertEquals(listOf("deviceDataCollection", "challenge"), graphQL.signalledActionNames())
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun deviceDataCollectionFailure_returnsFailureWithoutSignaling() = runFlow {
        graphQL.submitResponse = paymentAction("REQUIRES_CUSTOMER_ACTION", 1, authentication)
        provider.deviceDataResult = DeviceDataResult.Failed(PaymentActionError.ThreeDSecureFailed("cardinal setup failed"))

        val failure = assertResult<PaymentActionResult.Failure>(submitForPaymentAction(card))

        assertTrue(failure.error is PaymentActionError.ThreeDSecureFailed)
        assertEquals("3D Secure failed: cardinal setup failed", failure.error.message)
        assertTrue(graphQL.signalledActions.isEmpty())
    }

    @Test(timeout = TEST_TIMEOUT_MS)
    fun resumingWithHandleNextAction_runsOnlyTheStepTheServerAsksFor() = runFlow {
        // e.g. the app was recreated: no submit response in hand, only the server's current state.
        graphQL.getResponses += paymentAction("REQUIRES_CUSTOMER_ACTION", 2, challenge)
        graphQL.signalResponses += paymentAction("SUCCEEDED", 3)

        assertResult<PaymentActionResult.Completed>(handleNextAction())

        assertEquals(listOf("challenge"), graphQL.signalledActionNames())
    }

    @Ignore(
        "Fails today: MerchantRepository is a process-wide singleton holding a single authorization, so the " +
            "last BraintreeClient constructed wins and client A's requests go out under client B's token. " +
            "Re-enable once authorization is scoped per client",
    )
    @Test(timeout = TEST_TIMEOUT_MS)
    fun concurrentPaymentActions_signalUnderOwnAuthorization() = runBlocking {
        val flows = listOf("A", "B").map { name ->
            val fingerprint = "fingerprint-$name-${UUID.randomUUID()}"
            val api = FakeGraphQLApi().apply {
                submitResponse = paymentAction("REQUIRES_CUSTOMER_ACTION", 1, authentication, id = "pa-$name")
                signalResponses += paymentAction("REQUIRES_CUSTOMER_ACTION", 2, challenge, id = "pa-$name")
                signalResponses += paymentAction("SUCCEEDED", 3, id = "pa-$name")
            }
            graphQLByFingerprint[fingerprint] = api
            val token = clientToken(fingerprint)
            val client = PaymentActionsClient(
                BraintreeClient(context, token),
                Authorization.fromString(token),
                FakeThreeDSecureProvider(),
            )
            Triple(name, api, client)
        }

        val results = withTimeout(FLOW_TIMEOUT_MS) {
            flows.map { (_, _, client) -> async { client.submitForPaymentAction(card) } }.awaitAll()
        }

        flows.zip(results).forEach { (flow, result) ->
            val (name, api, _) = flow
            assertEquals("pa-$name", assertResult<PaymentActionResult.Completed>(result).id)
            assertEquals(listOf("deviceDataCollection", "challenge"), api.signalledActionNames())
        }
        assertTrue("A signal leaked to an unrelated authorization", graphQL.signalledActions.isEmpty())
    }

    /** Builds a real client pointed at [mockWebServer] and runs [block] against it. */
    private fun runFlow(block: suspend PaymentActionsClient.() -> Unit) = runBlocking {
        val token = clientToken()
        val client = PaymentActionsClient(BraintreeClient(context, token), Authorization.fromString(token), provider)
        withTimeout(FLOW_TIMEOUT_MS) { client.block() }
    }

    /** Asserts [actual] is a [T] and returns it, failing with a readable message otherwise. */
    private inline fun <reified T : PaymentActionResult> assertResult(actual: PaymentActionResult): T {
        val cause = (actual as? PaymentActionResult.Failure)?.error
        assertTrue(
            "Expected ${T::class.simpleName} but was ${actual::class.simpleName}" +
                (cause?.let { ": $it" } ?: ""),
            actual is T,
        )
        return actual as T
    }

    private fun clientToken(fingerprint: String = "fingerprint-${UUID.randomUUID()}"): String {
        // A unique fingerprint keeps the SDK's config cache from leaking between tests.
        val json = JSONObject()
            .put("configUrl", mockWebServer.url(CONFIG_PATH).toString())
            .put("authorizationFingerprint", fingerprint)
        return Base64.encodeToString(json.toString().toByteArray(), Base64.NO_WRAP)
    }

    private fun configurationJson() = JSONObject()
        .put("clientApiUrl", mockWebServer.url("/client_api").toString())
        .put("environment", "sandbox")
        .put("merchantId", "merchant-id")
        .put("graphQL", JSONObject().put("url", mockWebServer.url(GRAPHQL_PATH).toString()))
        .toString()

    private val authentication = """{"__typename":"PaymentActionThreeDSecureInitiationAction","bin":"400000"}"""

    private val challenge = """
        {"__typename":"PaymentActionThreeDSecureChallengeAction","acsUrl":"https://acs.example.com",
         "challengePayload":"payload-1","mpiTransactionId":"mpi-1"}
    """.trimIndent()

    private fun paymentAction(status: String, version: Int, nextAction: String? = null, id: String = "pa123"): String {
        val next = nextAction?.let { ""","nextAction":$it""" }.orEmpty()
        return """{"id":"$id","status":"$status","version":$version$next}"""
    }

    /** Plays the Payment Actions GraphQL API: routes by operation name and wraps canned JSON in `data`. */
    private class FakeGraphQLApi {
        @Volatile var submitResponse: String? = null
        val getResponses = ConcurrentLinkedQueue<String>()
        val signalResponses = ConcurrentLinkedQueue<String>()
        val signalledActions: MutableList<JSONObject> = Collections.synchronizedList(mutableListOf())

        fun handle(requestBody: String): MockResponse {
            val body = JSONObject(requestBody)
            val query = body.getString("query")
            val response = when {
                "SetPaymentActionPaymentMethod" in query ->
                    submitResponse?.let { wrap("setPaymentActionPaymentMethod", it) }
                "SignalCustomerActionComplete" in query -> {
                    signalledActions.add(
                        body.getJSONObject("variables").getJSONObject("input").getJSONObject("customerActionComplete")
                    )
                    signalResponses.poll()?.let { wrap("signalCustomerActionComplete", it) }
                }
                else -> getResponses.poll()?.let { """{"data":{"paymentAction":$it}}""" }
            }
            // A missing canned response means the test and the SDK disagree about the flow: fail loudly.
            return response?.let { MockResponse().setBody(it) } ?: MockResponse().setResponseCode(HTTP_SERVER_ERROR)
        }

        fun signalledActionNames() = signalledActions.toList().map { it.keys().next() }

        private fun wrap(operation: String, paymentAction: String) =
            """{"data":{"$operation":{"paymentAction":$paymentAction}}}"""
    }

    private class FakeThreeDSecureProvider : ThreeDSecureProvider {
        var deviceDataResult: DeviceDataResult = DeviceDataResult.Collected("df-ref-1")
        var challengeResult: ChallengeResult = ChallengeResult.Completed("server-jwt-1")
        var presentedChallenge: Pair<String, String>? = null

        override suspend fun collectDeviceData() = deviceDataResult

        override suspend fun presentChallenge(transactionId: String, payload: String): ChallengeResult {
            presentedChallenge = transactionId to payload
            return challengeResult
        }
    }


    private companion object {
        const val CONFIG_PATH = "/config"
        const val GRAPHQL_PATH = "/graphql"
        const val HTTP_SERVER_ERROR = 500
        const val FLOW_TIMEOUT_MS = 20_000L
        const val TEST_TIMEOUT_MS = 30_000L
    }
}
