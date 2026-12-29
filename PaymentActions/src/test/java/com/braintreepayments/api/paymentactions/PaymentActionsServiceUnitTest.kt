package com.braintreepayments.api.paymentactions

import com.braintreepayments.api.core.BraintreeClient
import com.braintreepayments.api.core.BraintreeException
import com.braintreepayments.api.core.ConfigurationException
import com.braintreepayments.api.testutils.MockkBraintreeClientBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.skyscreamer.jsonassert.JSONAssert
import java.io.IOException
import kotlin.test.assertIs
import kotlin.test.assertSame

@Suppress("MaxLineLength")
@OptIn(ExperimentalCoroutinesApi::class)
class PaymentActionsServiceUnitTest {

    private val testDispatcher = StandardTestDispatcher()

    private val paymentMethodVariables = JSONObject().apply {
        put(
            "paymentMethodDetails",
            JSONObject().apply {
                put(
                    "creditCard",
                    JSONObject().apply {
                        put("number", "4111111111111111")
                        put("expirationMonth", "12")
                        put("expirationYear", "2028")
                    },
                )
            },
        )
    }

    private fun mockPaymentMethod(
        variables: JSONObject = paymentMethodVariables,
        selectionSet: String = "id\nstatus",
    ) = mockk<PaymentActionRequest> {
        every { toGraphQLVariables() } returns variables
        every { paymentActionSelectionSet() } returns selectionSet
    }

    @Test
    fun `when setPaymentActionPaymentMethod is called, the correct GraphQL request body is sent`() =
        runTest(testDispatcher) {
            val braintreeClient = mockk<BraintreeClient>(relaxed = true)
            val paymentMethod = mockPaymentMethod()
            val service = PaymentActionsService(braintreeClient)

            val expectedQuery = """
                mutation SetPaymentActionPaymentMethod(${'$'}input: SetPaymentActionPaymentMethodInput!) {
                    setPaymentActionPaymentMethod(input: ${'$'}input) {
                        paymentAction {
                            id status
                        }
                    }
                }
            """
            val expectedVariables = JSONObject().apply {
                put(
                    "input",
                    JSONObject().apply {
                        put("paymentMethod", paymentMethodVariables)
                    }
                )
            }

            service.setPaymentActionPaymentMethod(paymentMethod)
            advanceUntilIdle()

            coVerify {
                braintreeClient.sendGraphQLPOST(withArg { actualRequestBody ->
                    assertEquals(
                        expectedQuery.normalizeWhitespace(),
                        actualRequestBody.getString("query").normalizeWhitespace()
                    )
                    JSONAssert.assertEquals(
                        expectedVariables,
                        actualRequestBody.getJSONObject("variables"),
                        false
                    )
                })
            }
        }

    @Test
    fun `when setPaymentActionPaymentMethod is called and a valid responseBody is returned, Success is returned`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "setPaymentActionPaymentMethod": {
                            "paymentAction": {
                                "id": "pa123",
                                "status": "succeeded"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertTrue(result is PaymentActionServiceResult.Success)
            assertEquals("pa123", (result as PaymentActionServiceResult.Success).paymentAction.id)
            assertEquals(PaymentActionStatus.SUCCEEDED, result.paymentAction.status)
        }

    @Test
    fun `when responseBody status is requires_capture, Success is returned with REQUIRES_CAPTURE status`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "setPaymentActionPaymentMethod": {
                            "paymentAction": {
                                "id": "pa123",
                                "status": "requires_capture"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            val success = result as PaymentActionServiceResult.Success
            assertEquals(PaymentActionStatus.REQUIRES_CAPTURE, success.paymentAction.status)
        }

    @Test
    fun `when responseBody status is ready_for_confirmation, Success is returned with READY_FOR_CONFIRMATION status`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "setPaymentActionPaymentMethod": {
                            "paymentAction": {
                                "id": "pa123",
                                "status": "ready_for_confirmation"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertTrue(result is PaymentActionServiceResult.Success)
            assertEquals(
                PaymentActionStatus.READY_FOR_CONFIRMATION,
                (result as PaymentActionServiceResult.Success).paymentAction.status
            )
        }

    @Test
    fun `when responseBody status is cancelled, Success is returned with CANCELLED status`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "setPaymentActionPaymentMethod": {
                            "paymentAction": {
                                "id": "pa123",
                                "status": "cancelled"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertTrue(result is PaymentActionServiceResult.Success)
            assertEquals(
                PaymentActionStatus.CANCELLED,
                (result as PaymentActionServiceResult.Success).paymentAction.status
            )
        }

    @Test
    fun `when responseBody status is expired, Success is returned with EXPIRED status`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "setPaymentActionPaymentMethod": {
                            "paymentAction": {
                                "id": "pa123",
                                "status": "expired"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertTrue(result is PaymentActionServiceResult.Success)
            assertEquals(
                PaymentActionStatus.EXPIRED,
                (result as PaymentActionServiceResult.Success).paymentAction.status
            )
        }

    @Test
    fun `when responseBody status is an unrecognized value, Success is returned with UNKNOWN status`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "setPaymentActionPaymentMethod": {
                            "paymentAction": {
                                "id": "pa123",
                                "status": "some_unrecognized_status"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertTrue(result is PaymentActionServiceResult.Success)
            assertEquals(
                PaymentActionStatus.UNKNOWN,
                (result as PaymentActionServiceResult.Success).paymentAction.status
            )
        }

    @Test
    fun `when BraintreeClient throws IOException, Failure is returned with a NetworkError`() =
        runTest(testDispatcher) {
            val error = IOException("Network error")

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostErrorResponse(error)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            val failure = result.failure<PaymentActionError.NetworkError>()
            assertEquals(error.message, failure.message)
            assertSame(error, failure.cause)
        }

    @Test
    fun `when BraintreeClient throws a JSONException, Failure is returned with an InvalidResponse`() =
        runTest(testDispatcher) {
            val error = JSONException("parse error")

            val braintreeClient = mockk<BraintreeClient>(relaxed = true)
            coEvery { braintreeClient.sendGraphQLPOST(any()) } throws error

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            val failure = result.failure<PaymentActionError.InvalidResponse>()
            assertEquals(invalidResponseMessage(error.message!!), failure.message)
            assertSame(error, failure.cause)
        }

    @Test
    fun `when BraintreeClient throws CancellationException, it is rethrown and not wrapped in Failure`() =
        runTest(testDispatcher) {
            val braintreeClient = mockk<BraintreeClient>(relaxed = true)
            coEvery { braintreeClient.sendGraphQLPOST(any()) } throws
                kotlin.coroutines.cancellation.CancellationException("cancelled")

            val service = PaymentActionsService(braintreeClient)
            var threwCancellation = false
            try {
                service.setPaymentActionPaymentMethod(mockPaymentMethod())
                advanceUntilIdle()
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                threwCancellation = true
            }

            assertTrue(threwCancellation)
        }

    @Test
    fun `when responseBody has a non-empty errors array, Failure is returned with the server's message`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "errors": [
                        { "message": "payment action not found" }
                    ]
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            val failure = result.failure<PaymentActionError.InvalidResponse>()
            assertEquals(invalidResponseMessage("payment action not found"), failure.message)
            // The raw response is kept for debugging, but not shown as the message.
            val cause = assertIs<BraintreeException>(failure.cause)
            assertTrue(cause.message!!.contains("\"errors\""))
        }

    @Test
    fun `when responseBody has an empty errors array, Success is parsed from data as normal`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "errors": [],
                    "data": {
                        "setPaymentActionPaymentMethod": {
                            "paymentAction": {
                                "id": "pa123",
                                "status": "succeeded"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertTrue(result is PaymentActionServiceResult.Success)
            assertEquals("pa123", (result as PaymentActionServiceResult.Success).paymentAction.id)
        }

    @Test
    fun `when responseBody is malformed JSON, Failure is returned with an InvalidResponse`() =
        runTest(testDispatcher) {
            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse("not valid json")
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertIs<JSONException>(result.failure<PaymentActionError.InvalidResponse>().cause)
        }

    @Test
    fun `when responseBody is missing the data key, Failure is returned with an InvalidResponse`() =
        runTest(testDispatcher) {
            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse("{}")
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertIs<JSONException>(result.failure<PaymentActionError.InvalidResponse>().cause)
        }

    @Test
    fun `when responseBody's data value is not an object, Failure is returned with an InvalidResponse`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": "not an object"
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertIs<JSONException>(result.failure<PaymentActionError.InvalidResponse>().cause)
        }

    @Test
    fun `when responseBody's errors value is not an array, Failure is returned with an InvalidResponse`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "errors": "not an array"
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertIs<JSONException>(result.failure<PaymentActionError.InvalidResponse>().cause)
        }

    @Test
    fun `when responseBody is missing the paymentAction key, Failure is returned with an InvalidResponse`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "setPaymentActionPaymentMethod": {}
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertIs<JSONException>(result.failure<PaymentActionError.InvalidResponse>().cause)
        }

    @Test
    fun `when responseBody is missing the id field, Failure is returned with an InvalidResponse`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "setPaymentActionPaymentMethod": {
                            "paymentAction": {
                                "status": "succeeded"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertEquals(invalidResponseMessage(PaymentActionsService.MISSING_ID_MESSAGE), result.failure<PaymentActionError.InvalidResponse>().message)
        }

    @Test
    fun `when responseBody is missing the status field, Failure is returned with an InvalidResponse`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "setPaymentActionPaymentMethod": {
                            "paymentAction": {
                                "id": "pa123"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.setPaymentActionPaymentMethod(mockPaymentMethod())
            advanceUntilIdle()

            assertEquals(
                invalidResponseMessage(PaymentActionsService.MISSING_STATUS_MESSAGE),
                result.failure<PaymentActionError.InvalidResponse>().message,
            )
        }

    // MARK: - getPaymentAction

    @Test
    fun `when getPaymentAction is called, the correct GraphQL request body is sent`() =
        runTest(testDispatcher) {
            val braintreeClient = mockk<BraintreeClient>(relaxed = true)
            val service = PaymentActionsService(braintreeClient)

            service.getPaymentAction()
            advanceUntilIdle()

            coVerify {
                braintreeClient.sendGraphQLPOST(withArg { actualRequestBody ->
                    assertTrue(actualRequestBody.getString("query").contains("query GetPaymentAction"))
                    assertTrue(actualRequestBody.getString("query").contains("paymentAction {"))
                    assertTrue(!actualRequestBody.getString("query").contains("\$id"))
                    JSONAssert.assertEquals(JSONObject(), actualRequestBody.getJSONObject("variables"), true)
                })
            }
        }

    @Test
    fun `when getPaymentAction returns a nextAction, Success is returned with the parsed nextAction`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "paymentAction": {
                            "id": "pa123",
                            "status": "requires_customer_action",
                            "nextAction": {
                                "__typename": "PaymentActionThreeDSecureInitiationAction",
                                "bin": "401288"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.getPaymentAction()
            advanceUntilIdle()

            val success = result as PaymentActionServiceResult.Success
            assertEquals("pa123", success.paymentAction.id)
            assertEquals(
                NextAction.ThreeDSecureAuthentication(bin = "401288"),
                success.paymentAction.nextAction,
            )
        }

    @Test
    fun `when getPaymentAction returns a 3DS challenge nextAction, Success parses its fields`() =
        runTest(testDispatcher) {
            val nextAction = parseChallenge(
                """
                    "acsUrl": "https://acs.example.com",
                    "challengePayload": "payload-data",
                    "mpiTransactionId": "mpi-tx-id"
                """
            )

            assertEquals(
                NextAction.ThreeDSecureChallenge(
                    acsUrl = "https://acs.example.com",
                    challengePayload = "payload-data",
                    mpiTransactionId = "mpi-tx-id",
                ),
                nextAction,
            )
        }

    @Test
    fun `when a 3DS challenge's mpiTransactionId is absent, it parses as null`() = runTest(testDispatcher) {
        val nextAction = parseChallenge(""" "acsUrl": "https://acs.example.com", "challengePayload": "payload" """)

        assertEquals(null, nextAction.mpiTransactionId)
    }

    @Test
    fun `when a 3DS challenge's mpiTransactionId is JSON null, it parses as null`() = runTest(testDispatcher) {
        val nextAction = parseChallenge(
            """ "acsUrl": "https://acs.example.com", "challengePayload": "payload", "mpiTransactionId": null """
        )

        assertEquals(null, nextAction.mpiTransactionId)
    }

    @Test
    fun `when a 3DS challenge's mpiTransactionId is empty, it is kept as an empty string, as on iOS`() =
        runTest(testDispatcher) {
            val nextAction = parseChallenge(
                """ "acsUrl": "https://acs.example.com", "challengePayload": "payload", "mpiTransactionId": "" """
            )

            assertEquals("", nextAction.mpiTransactionId)
        }

    /**
     * Returns the [NextAction.ThreeDSecureChallenge] parsed from a `getPaymentAction` response whose challenge
     * next action has the given JSON [fields].
     */
    private suspend fun parseChallenge(fields: String): NextAction.ThreeDSecureChallenge {
        val responseBody = """
            {
                "data": {
                    "paymentAction": {
                        "id": "pa123",
                        "status": "requires_customer_action",
                        "nextAction": {
                            "__typename": "PaymentActionThreeDSecureChallengeAction",
                            $fields
                        }
                    }
                }
            }
        """.trimIndent()
        val braintreeClient = MockkBraintreeClientBuilder()
            .sendGraphQLPostSuccessfulResponse(responseBody)
            .build()

        val result = PaymentActionsService(braintreeClient).getPaymentAction()

        val success = result as PaymentActionServiceResult.Success
        return success.paymentAction.nextAction as NextAction.ThreeDSecureChallenge
    }

    @Test
    fun `when getPaymentAction returns an unrecognized nextAction typename, Success returns Unrecognized`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "paymentAction": {
                            "id": "pa123",
                            "status": "requires_customer_action",
                            "nextAction": {
                                "__typename": "PaymentActionRedirectUrl"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.getPaymentAction()
            advanceUntilIdle()

            val success = result as PaymentActionServiceResult.Success
            assertEquals(
                NextAction.Unrecognized(typeName = "PaymentActionRedirectUrl"),
                success.paymentAction.nextAction,
            )
        }

    @Test
    fun `when getPaymentAction returns no nextAction, Success returns a null nextAction`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "paymentAction": {
                            "id": "pa123",
                            "status": "succeeded"
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.getPaymentAction()
            advanceUntilIdle()

            val success = result as PaymentActionServiceResult.Success
            assertEquals(null, success.paymentAction.nextAction)
        }

    @Test
    fun `when getPaymentAction's nextAction is missing required fields, Failure names the missing field`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "paymentAction": {
                            "id": "pa123",
                            "status": "requires_customer_action",
                            "nextAction": {
                                "__typename": "PaymentActionThreeDSecureInitiationAction"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.getPaymentAction()
            advanceUntilIdle()

            assertEquals(
                invalidResponseMessage(PaymentActionsService.MISSING_BIN_MESSAGE),
                result.failure<PaymentActionError.InvalidResponse>().message,
            )
        }

    @Test
    fun `when getPaymentAction's BraintreeClient throws an IOException, Failure is returned with a NetworkError`() =
        runTest(testDispatcher) {
            val error = IOException("Network error")

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostErrorResponse(error)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.getPaymentAction()
            advanceUntilIdle()

            val failure = result.failure<PaymentActionError.NetworkError>()
            assertEquals(error.message, failure.message)
            assertSame(error, failure.cause)
        }

    @Test
    fun `when getPaymentAction is called, the query requests the version field`() =
        runTest(testDispatcher) {
            val braintreeClient = mockk<BraintreeClient>(relaxed = true)
            val service = PaymentActionsService(braintreeClient)

            service.getPaymentAction()
            advanceUntilIdle()

            coVerify {
                braintreeClient.sendGraphQLPOST(withArg { actualRequestBody ->
                    assertTrue(
                        actualRequestBody.getString("query").normalizeWhitespace().contains("id status version")
                    )
                })
            }
        }

    @Test
    fun `when getPaymentAction is called, the query requests the challenge's mpiTransactionId`() =
        runTest(testDispatcher) {
            val braintreeClient = mockk<BraintreeClient>(relaxed = true)
            val service = PaymentActionsService(braintreeClient)

            service.getPaymentAction()
            advanceUntilIdle()

            coVerify {
                braintreeClient.sendGraphQLPOST(withArg { actualRequestBody ->
                    assertTrue(
                        actualRequestBody.getString("query").normalizeWhitespace()
                            .contains("challengePayload mpiTransactionId")
                    )
                })
            }
        }

    @Test
    fun `when getPaymentAction returns a version, Success parses it`() =
        runTest(testDispatcher) {
            val result = getPaymentActionWithVersionJson(""""version": "7",""")

            assertEquals("7", (result as PaymentActionServiceResult.Success).paymentAction.version)
        }

    @Test
    fun `when getPaymentAction returns no version, Success returns a null version`() =
        runTest(testDispatcher) {
            val result = getPaymentActionWithVersionJson("")

            assertEquals(null, (result as PaymentActionServiceResult.Success).paymentAction.version)
        }

    @Test
    fun `when getPaymentAction returns a null version, Success returns a null version`() =
        runTest(testDispatcher) {
            val result = getPaymentActionWithVersionJson(""""version": null,""")

            assertEquals(null, (result as PaymentActionServiceResult.Success).paymentAction.version)
        }

    private suspend fun getPaymentActionWithVersionJson(versionField: String): PaymentActionServiceResult {
        val responseBody = """
            {
                "data": {
                    "paymentAction": {
                        $versionField
                        "id": "pa123",
                        "status": "processing"
                    }
                }
            }
        """.trimIndent()

        val braintreeClient = MockkBraintreeClientBuilder()
            .sendGraphQLPostSuccessfulResponse(responseBody)
            .build()

        return PaymentActionsService(braintreeClient).getPaymentAction()
    }

    // MARK: - signalCustomerActionComplete

    @Test
    fun `when signalCustomerActionComplete is called with deviceDataCollection, the correct GraphQL request body is sent`() =
        runTest(testDispatcher) {
            val braintreeClient = mockk<BraintreeClient>(relaxed = true)
            val service = PaymentActionsService(braintreeClient)

            service.signalCustomerActionComplete(
                CustomerCompletedAction.DeviceDataCollection(dfReferenceId = "df-reference-id"),
            )
            advanceUntilIdle()

            val expectedVariables = JSONObject().apply {
                put(
                    "input",
                    JSONObject().apply {
                        put(
                            "customerActionComplete",
                            JSONObject().apply {
                                put("deviceDataCollection", JSONObject().apply { put("dfReferenceId", "df-reference-id") })
                            },
                        )
                    },
                )
            }

            coVerify {
                braintreeClient.sendGraphQLPOST(withArg { actualRequestBody ->
                    assertTrue(
                        actualRequestBody.getString("query").contains("mutation SignalCustomerActionComplete")
                    )
                    assertTrue(
                        !actualRequestBody.getJSONObject("variables").getJSONObject("input").has("paymentActionId")
                    )
                    JSONAssert.assertEquals(
                        expectedVariables,
                        actualRequestBody.getJSONObject("variables"),
                        false,
                    )
                })
            }
        }

    @Test
    fun `when signalCustomerActionComplete is called with challenge, only the challenge variant is encoded`() =
        runTest(testDispatcher) {
            val braintreeClient = mockk<BraintreeClient>(relaxed = true)
            val service = PaymentActionsService(braintreeClient)

            service.signalCustomerActionComplete(
                CustomerCompletedAction.Challenge(cardinalAuthenticationJWT = "jwt-value"),
            )
            advanceUntilIdle()

            coVerify {
                braintreeClient.sendGraphQLPOST(withArg { actualRequestBody ->
                    val customerActionComplete = actualRequestBody
                        .getJSONObject("variables")
                        .getJSONObject("input")
                        .getJSONObject("customerActionComplete")
                    assertEquals("jwt-value", customerActionComplete.getJSONObject("challenge").getString("cardinalAuthenticationJWT"))
                    assertTrue(!customerActionComplete.has("deviceDataCollection"))
                })
            }
        }

    @Test
    fun `when signalCustomerActionComplete succeeds, Success is returned with the resulting PaymentAction`() =
        runTest(testDispatcher) {
            val responseBody = """
                {
                    "data": {
                        "signalCustomerActionComplete": {
                            "paymentAction": {
                                "id": "pa123",
                                "status": "ready_for_confirmation"
                            }
                        }
                    }
                }
            """.trimIndent()

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostSuccessfulResponse(responseBody)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.signalCustomerActionComplete(
                CustomerCompletedAction.DeviceDataCollection(dfReferenceId = "df-reference-id"),
            )
            advanceUntilIdle()

            val success = result as PaymentActionServiceResult.Success
            assertEquals("pa123", success.paymentAction.id)
            assertEquals(PaymentActionStatus.READY_FOR_CONFIRMATION, success.paymentAction.status)
        }

    @Test
    fun `when signalCustomerActionComplete's BraintreeClient throws an IOException, Failure is returned`() =
        runTest(testDispatcher) {
            val error = IOException("Network error")

            val braintreeClient = MockkBraintreeClientBuilder()
                .sendGraphQLPostErrorResponse(error)
                .build()

            val service = PaymentActionsService(braintreeClient)
            val result = service.signalCustomerActionComplete(
                CustomerCompletedAction.Challenge(cardinalAuthenticationJWT = "jwt-value"),
            )
            advanceUntilIdle()

            val failure = result.failure<PaymentActionError.NetworkError>()
            assertEquals(error.message, failure.message)
            assertSame(error, failure.cause)
        }

    private fun String.normalizeWhitespace(): String = trim().replace(Regex("\\s+"), " ")

    // MARK: - Typed errors

    @Test
    fun `when the errors array has no message, Failure has a generic message`() = runTest(testDispatcher) {
        val result = setPaymentActionPaymentMethodWith(""" { "errors": [ { "extensions": {} } ] } """)

        assertEquals(
            PaymentActionError.INVALID_RESPONSE_PREFIX + PaymentActionError.UNKNOWN_REASON,
            result.failure<PaymentActionError.InvalidResponse>().message,
        )
    }

    @Test
    fun `when the id is empty, Failure is returned with an InvalidResponse`() = runTest(testDispatcher) {
        val result = setPaymentActionPaymentMethodWith(paymentActionBody(""" "id": "", "status": "succeeded" """))

        assertEquals(invalidResponseMessage(PaymentActionsService.MISSING_ID_MESSAGE), result.failure<PaymentActionError.InvalidResponse>().message)
    }

    @Test
    fun `when the id is JSON null, Failure is returned with an InvalidResponse`() = runTest(testDispatcher) {
        val result = setPaymentActionPaymentMethodWith(paymentActionBody(""" "id": null, "status": "succeeded" """))

        assertEquals(invalidResponseMessage(PaymentActionsService.MISSING_ID_MESSAGE), result.failure<PaymentActionError.InvalidResponse>().message)
    }

    @Test
    fun `when the status is empty, Failure is returned with an InvalidResponse`() = runTest(testDispatcher) {
        val result = setPaymentActionPaymentMethodWith(paymentActionBody(""" "id": "pa123", "status": "" """))

        assertEquals(
            invalidResponseMessage(PaymentActionsService.MISSING_STATUS_MESSAGE),
            result.failure<PaymentActionError.InvalidResponse>().message,
        )
    }

    @Test
    fun `when the status is JSON null, Failure is returned with an InvalidResponse`() = runTest(testDispatcher) {
        val result = setPaymentActionPaymentMethodWith(paymentActionBody(""" "id": "pa123", "status": null """))

        assertEquals(
            invalidResponseMessage(PaymentActionsService.MISSING_STATUS_MESSAGE),
            result.failure<PaymentActionError.InvalidResponse>().message,
        )
    }

    @Test
    fun `when a 3DS challenge is missing its acsUrl, Failure names the field`() = runTest(testDispatcher) {
        val result = getPaymentActionWithChallenge(""" "challengePayload": "payload", "mpiTransactionId": "txn" """)

        assertEquals(
            invalidResponseMessage(PaymentActionsService.MISSING_ACS_URL_MESSAGE),
            result.failure<PaymentActionError.InvalidResponse>().message,
        )
    }

    @Test
    fun `when a 3DS challenge is missing its challengePayload, Failure names the field`() = runTest(testDispatcher) {
        val result = getPaymentActionWithChallenge(""" "acsUrl": "https://acs.example.com", "mpiTransactionId": "txn" """)

        assertEquals(
            invalidResponseMessage(PaymentActionsService.MISSING_CHALLENGE_PAYLOAD_MESSAGE),
            result.failure<PaymentActionError.InvalidResponse>().message,
        )
    }

    @Test
    fun `when the configuration can't be fetched, Failure is returned with a NetworkError`() =
        runTest(testDispatcher) {
            val ioError = IOException("offline")
            val braintreeClient = mockk<BraintreeClient>(relaxed = true)
            coEvery { braintreeClient.sendGraphQLPOST(any()) } throws
                ConfigurationException("Request for configuration has failed: offline", ioError)

            val result = PaymentActionsService(braintreeClient).getPaymentAction()

            val failure = result.failure<PaymentActionError.NetworkError>()
            assertEquals("Request for configuration has failed: offline", failure.message)
        }

    private fun paymentActionBody(fields: String) = """
        { "data": { "setPaymentActionPaymentMethod": { "paymentAction": { $fields } } } }
    """.trimIndent()

    private suspend fun setPaymentActionPaymentMethodWith(responseBody: String): PaymentActionServiceResult {
        val braintreeClient = MockkBraintreeClientBuilder()
            .sendGraphQLPostSuccessfulResponse(responseBody)
            .build()
        return PaymentActionsService(braintreeClient).setPaymentActionPaymentMethod(mockPaymentMethod())
    }

    private suspend fun getPaymentActionWithChallenge(fields: String): PaymentActionServiceResult {
        val responseBody = """
            {
                "data": {
                    "paymentAction": {
                        "id": "pa123",
                        "status": "requires_customer_action",
                        "nextAction": { "__typename": "PaymentActionThreeDSecureChallengeAction", $fields }
                    }
                }
            }
        """.trimIndent()
        val braintreeClient = MockkBraintreeClientBuilder()
            .sendGraphQLPostSuccessfulResponse(responseBody)
            .build()
        return PaymentActionsService(braintreeClient).getPaymentAction()
    }

    /** Asserts this is a [PaymentActionServiceResult.Failure] whose error is a [T], and returns the error. */
    private inline fun <reified T : PaymentActionError> PaymentActionServiceResult.failure(): T =
        assertIs<T>(assertIs<PaymentActionServiceResult.Failure>(this).error)
}
