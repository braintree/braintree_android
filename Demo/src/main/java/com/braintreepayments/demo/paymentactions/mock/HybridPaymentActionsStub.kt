package com.braintreepayments.demo.paymentactions.mock

import android.util.Base64
import com.braintreepayments.demo.CaptureMethod
import com.braintreepayments.demo.ConfirmationMethod
import com.braintreepayments.demo.CreatedPaymentAction
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.util.UUID

/**
 * TODO: Remove once the Payment Actions backend is ready.
 *
 * Stands in for the Payment Actions GraphQL server only, like the iOS demo's HybridPaymentActionsStub.
 * The real SDK talks to it, and every 3DS step is real: the challenge payload comes from the sandbox
 * Gateway's lookup, and Cardinal presents the actual challenge.
 *
 * [begin] points the client token's `configUrl` at this local server, and the
 * configuration served from here points `graphQL.url` here too. Everything else in the configuration
 * stays real, so the Gateway and Cardinal calls still go to sandbox.
 *
 */
@Suppress("TooManyFunctions")
internal class HybridPaymentActionsStub(
    private val httpClient: OkHttpClient = OkHttpClient(),
) {

    private enum class Stage {
        REQUIRES_PAYMENT_METHOD,
        READY_FOR_CONFIRMATION,
        AWAITING_DEVICE_DATA,
        AWAITING_CHALLENGE,
        AUTHORIZED,
    }

    private class Challenge(val acsUrl: String, val payload: String, val transactionId: String)

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = respond(request)
        }
    }

    private var baseUrl: String? = null
    private var configuration = JSONObject()
    private var clientApiUrl = ""
    private var authorizationFingerprint = ""
    // defaults to automatic, changes with the value the user picks from demo
    private var confirmationMethod = ConfirmationMethod.AUTOMATIC
    private var captureMethod = CaptureMethod.AUTOMATIC
    private var paymentActionId = ""
    private var nonce = ""
    private var bin = ""
    private var stage = Stage.REQUIRES_PAYMENT_METHOD
    private var hasAuthenticated = false
    private var challenge: Challenge? = null
    private var version = 0

    /**
     * Starts a new Payment Action and returns it with the client token the SDK must use for it:
     * [clientToken] pointed at this server.
     */
    @Synchronized
    fun begin(
        clientToken: String,
        confirmationMethod: ConfirmationMethod,
        captureMethod: CaptureMethod,
    ): CreatedPaymentAction {
        val token = JSONObject(String(Base64.decode(clientToken, Base64.DEFAULT)))
        authorizationFingerprint = token.getString("authorizationFingerprint")
        val realConfiguration = fetchConfiguration(token.getString("configUrl"))
        clientApiUrl = realConfiguration.getString("clientApiUrl")

        val serverUrl = start()
        val graphQL = realConfiguration.optJSONObject("graphQL")
            ?: JSONObject().also { realConfiguration.put("graphQL", it) }
        graphQL.put("url", "$serverUrl/graphql")
        configuration = realConfiguration

        this.confirmationMethod = confirmationMethod
        this.captureMethod = captureMethod
        paymentActionId = "hybrid-pa-${UUID.randomUUID().toString().take(ID_SUFFIX_LENGTH)}"
        nonce = ""
        bin = ""
        stage = Stage.REQUIRES_PAYMENT_METHOD
        hasAuthenticated = false
        challenge = null
        version = 0

        token.put("configUrl", "$serverUrl/configuration")
        return CreatedPaymentAction(
            clientToken = Base64.encodeToString(token.toString().toByteArray(), Base64.NO_WRAP),
            paymentActionId = paymentActionId,
            status = "REQUIRES_PAYMENT_METHOD",
        )
    }

    /** Plays the merchant server confirming the Payment Action. */
    @Synchronized
    fun confirm(paymentActionId: String) {
        check(paymentActionId == this.paymentActionId && stage == Stage.READY_FOR_CONFIRMATION) {
            "The Payment Action isn't in a state that allows confirming. Create a new Payment Action."
        }
        stage = if (hasAuthenticated) Stage.AUTHORIZED else Stage.AWAITING_DEVICE_DATA
    }

    @Synchronized
    private fun respond(request: RecordedRequest): MockResponse =
        when (request.requestUrl?.encodedPath) {
            "/configuration" -> json(configuration)
            "/graphql" -> json(respondToGraphQL(JSONObject(request.body.readUtf8())))
            else -> MockResponse().setResponseCode(HTTP_NOT_FOUND)
        }

    // Every failure, including the Gateway's, goes back as a GraphQL error, so the SDK returns it as
    // a Failure the Demo shows instead of the stub crashing the app.
    @Suppress("TooGenericExceptionCaught")
    private fun respondToGraphQL(body: JSONObject): JSONObject {
        return try {
            JSONObject().put("data", handleGraphQL(body))
        } catch (error: Exception) {
            val message = "Stubbed Payment Actions server: ${error.message ?: error}"
            JSONObject().put("errors", JSONArray().put(JSONObject().put("message", message)))
        }
    }

    private fun handleGraphQL(body: JSONObject): JSONObject {
        val query = body.getString("query")
        val input = body.optJSONObject("variables")?.optJSONObject("input")

        val operation = when {
            "mutation SetPaymentActionPaymentMethod" in query -> {
                setPaymentMethod(checkNotNull(input))
                "setPaymentActionPaymentMethod"
            }
            "mutation SignalCustomerActionComplete" in query -> {
                applySignal(checkNotNull(input).getJSONObject("customerActionComplete"))
                "signalCustomerActionComplete"
            }
            "query GetPaymentAction" in query -> null
            else -> error("Unrecognized Payment Actions request.")
        }

        val paymentAction = paymentActionJson()
        return if (operation == null) {
            JSONObject().put("paymentAction", paymentAction)
        } else {
            JSONObject().put(operation, JSONObject().put("paymentAction", paymentAction))
        }
    }

    private fun setPaymentMethod(input: JSONObject) {
        val card = input.getJSONObject("paymentMethod")
            .getJSONObject("paymentMethodDetails")
            .getJSONObject("creditCard")
        nonce = tokenize(card)
        bin = card.getString("number").take(BIN_LENGTH)
        hasAuthenticated = false
        challenge = null
        stage = if (confirmationMethod == ConfirmationMethod.MANUAL) {
            Stage.READY_FOR_CONFIRMATION
        } else {
            Stage.AWAITING_DEVICE_DATA
        }
    }

    private fun applySignal(customerActionComplete: JSONObject) {
        val deviceData = customerActionComplete.optJSONObject("deviceDataCollection")
        when {
            deviceData != null -> {
                challenge = lookUpChallenge(deviceData.getString("dfReferenceId"))
                if (challenge != null) stage = Stage.AWAITING_CHALLENGE else finishAuthentication()
            }
            customerActionComplete.has("challenge") -> finishAuthentication()
            else -> error("The Payment Action isn't in a state that allows this step.")
        }
    }

    private fun finishAuthentication() {
        hasAuthenticated = true
        stage = if (confirmationMethod == ConfirmationMethod.MANUAL) {
            Stage.READY_FOR_CONFIRMATION
        } else {
            Stage.AUTHORIZED
        }
    }

    /**
     * The existing 3DS flow's own lookup call, which is where a real challenge payload comes from.
     */
    private fun lookUpChallenge(dfReferenceId: String): Challenge? {
        val lookup = postToGateway(
            step = "Gateway lookup",
            path = "v1/payment_methods/$nonce/three_d_secure/lookup",
            body = JSONObject()
                .put("amount", AMOUNT)
                .put("df_reference_id", dfReferenceId)
                .put("challenge_requested", false)
                .put("data_only_requested", false)
                .put("exemption_requested", false)
                .put("additional_info", JSONObject())
        ).optJSONObject("lookup") ?: return null

        val acsUrl = lookup.stringOrNull("acsUrl") ?: return null
        return Challenge(
            acsUrl = acsUrl,
            payload = lookup.getString("pareq"),
            transactionId = lookup.getString("transactionId"),
        )
    }

    private fun tokenize(card: JSONObject): String {
        val creditCard = JSONObject()
            .put("number", card.getString("number"))
            .put("expirationMonth", card.getString("expirationMonth"))
            .put("expirationYear", card.getString("expirationYear"))
            .put("options", JSONObject().put("validate", false))
        card.stringOrNull("cvv")?.let { creditCard.put("cvv", it) }

        val body = JSONObject().put("creditCard", creditCard)
        return postToGateway("Tokenizing card", "v1/payment_methods/credit_cards", body)
            .getJSONArray("creditCards")
            .getJSONObject(0)
            .getString("nonce")
    }

    private fun postToGateway(step: String, path: String, body: JSONObject): JSONObject {
        val request = Request.Builder()
            .url("$clientApiUrl/$path")
            .header("Accept", "application/json")
            .post(body.put("authorizationFingerprint", authorizationFingerprint).toString().toRequestBody(JSON))
            .build()
        return execute(step, request)
    }

    private fun fetchConfiguration(configUrl: String): JSONObject {
        val url = configUrl.toHttpUrl().newBuilder()
            .addQueryParameter("configVersion", "3")
            .addQueryParameter("authorizationFingerprint", authorizationFingerprint)
            .build()
        return execute("Fetching configuration", Request.Builder().url(url).build())
    }

    private fun execute(step: String, request: Request): JSONObject {
        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("$step failed: HTTP ${response.code} ${body.take(ERROR_PREVIEW_LENGTH)}")
            }
            return JSONObject(body)
        }
    }

    private fun paymentActionJson(): JSONObject {
        version += 1
        val paymentAction = JSONObject()
            .put("id", paymentActionId)
            .put("version", version)
            .put("nextAction", JSONObject.NULL)

        when (stage) {
            Stage.REQUIRES_PAYMENT_METHOD -> paymentAction.put("status", "REQUIRES_PAYMENT_METHOD")
            Stage.READY_FOR_CONFIRMATION -> paymentAction.put("status", "READY_FOR_CONFIRMATION")
            Stage.AWAITING_DEVICE_DATA -> paymentAction
                .put("status", "REQUIRES_CUSTOMER_ACTION")
                .put(
                    "nextAction",
                    JSONObject()
                        .put("__typename", "PaymentActionThreeDSecureAuthentication")
                        .put("bin", bin)
                )
            // acsRenderingType is left out rather than sent as null
            Stage.AWAITING_CHALLENGE -> paymentAction
                .put("status", "REQUIRES_CUSTOMER_ACTION")
                .put(
                    "nextAction",
                    JSONObject()
                        .put("__typename", "PaymentActionThreeDSecureChallenge")
                        .put("acsUrl", challenge?.acsUrl.orEmpty())
                        .put("challengePayload", challenge?.payload.orEmpty())
                        .put("mpiTransactionId", challenge?.transactionId.orEmpty())
                )
            Stage.AUTHORIZED -> paymentAction.put(
                "status",
                if (captureMethod == CaptureMethod.MANUAL) "REQUIRES_CAPTURE" else "SUCCEEDED"
            )
        }
        return paymentAction
    }

    // Starts the server on the first call only, then returns the saved URL. Uses 127.0.0.1 rather than
    // "localhost" because network_security_config.xml allows plain http only for that exact host.
    private fun start(): String = baseUrl ?: run {
        server.start(InetAddress.getByName(LOOPBACK_ADDRESS), 0)
        "http://$LOOPBACK_ADDRESS:${server.port}".also { baseUrl = it }
    }

    private fun json(body: JSONObject) = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(body.toString())

    private fun JSONObject.stringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

    private companion object {
        const val TAG = "HybridPaymentActions"
        const val LOOPBACK_ADDRESS = "127.0.0.1"
        const val HTTP_NOT_FOUND = 404
        const val ID_SUFFIX_LENGTH = 8
        const val BIN_LENGTH = 6
        const val AMOUNT = "1.00"
        const val ERROR_PREVIEW_LENGTH = 300
        val JSON = "application/json".toMediaType()
    }
}
