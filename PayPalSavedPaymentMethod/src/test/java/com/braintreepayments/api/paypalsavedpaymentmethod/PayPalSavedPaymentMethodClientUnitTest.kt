@file:OptIn(ExperimentalBetaApi::class)

package com.braintreepayments.api.paypalsavedpaymentmethod

import android.content.Context
import com.braintreepayments.api.core.AnalyticsEventParams
import com.braintreepayments.api.core.Authorization
import com.braintreepayments.api.core.BraintreeClient
import com.braintreepayments.api.core.BraintreeException
import com.braintreepayments.api.core.Configuration
import com.braintreepayments.api.core.ExperimentalBetaApi
import com.braintreepayments.api.core.GraphQLConstants
import com.braintreepayments.api.core.MerchantRepository
import com.braintreepayments.api.paypal.PayPalCheckoutRequest
import com.braintreepayments.api.paypal.PayPalClient
import com.braintreepayments.api.paypal.PayPalPaymentAuthRequest
import com.braintreepayments.api.paypal.PayPalPaymentAuthResult
import com.braintreepayments.api.paypal.PayPalResult
import com.braintreepayments.api.paypalsavedpaymentmethod.model.PayPalSavedPaymentMethod
import com.braintreepayments.api.testutils.Fixtures
import com.braintreepayments.api.testutils.FixturesHelper
import com.braintreepayments.api.testutils.MockkBraintreeClientBuilder
import com.braintreepayments.api.testutils.TestConfigurationBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

@RunWith(RobolectricTestRunner::class)
class PayPalSavedPaymentMethodClientUnitTest {

    private val clientTokenRepository =
        repositoryWith(FixturesHelper.base64Encode(Fixtures.CLIENT_TOKEN_WITH_PAYMENT_METHOD_ID_JWT))
    private val clientTokenWithoutJwtRepository = repositoryWith(Fixtures.BASE64_CLIENT_TOKEN)
    private val tokenizationKeyRepository = repositoryWith(Fixtures.TOKENIZATION_KEY)
    private val payPalClient = mockk<PayPalClient>()
    private val context = mockk<Context>()
    private val checkoutRequest = PayPalCheckoutRequest("10.00", true)

    @Test
    fun `fetchPaymentMethod for a buyer default billing agreement sends the paymentMethodIdJwt`() = runTest {
        val braintreeClient = graphQLClient(INSTRUMENT_RESPONSE)
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

        val result = sut.fetchPaymentMethod(
            fundingInstrumentType = PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT,
            merchantAccountId = "merchant-account-1"
        )

        val input = capturedGraphQLInput(braintreeClient)
        assertEquals("STICKY_FI", input.getString("fundingInstrumentType"))
        assertEquals("payment_method_id_jwt", input.getString("paymentMethodIdJwt"))
        assertEquals("merchant-account-1", input.getString("merchantAccountId"))
        assertFalse(input.has("orderId"))
        assertEquals("CREDIT UNION 1", result.paymentMethods.first().label)
        assertNull(result.payer)
    }

    @Test
    fun `fetchPaymentMethod for a buyer default billing agreement ignores an orderId`() = runTest {
        val braintreeClient = graphQLClient(INSTRUMENT_RESPONSE)
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

        sut.fetchPaymentMethod(
            fundingInstrumentType = PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT,
            orderId = "order-456"
        )

        assertFalse(capturedGraphQLInput(braintreeClient).has("orderId"))
    }

    @Test
    fun `fetchPaymentMethod for a buyer updated billing agreement sends the orderId`() = runTest {
        val braintreeClient = graphQLClient(PAYER_RESPONSE)
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

        val result = sut.fetchPaymentMethod(
            fundingInstrumentType = PayPalFundingInstrumentFetchType.BUYER_UPDATED_BILLING_AGREEMENT,
            orderId = "order-456"
        )

        val input = capturedGraphQLInput(braintreeClient)
        assertEquals("FI_FROM_APPROVED_CHECKOUT", input.getString("fundingInstrumentType"))
        assertEquals("order-456", input.getString("orderId"))
        assertFalse(input.has("paymentMethodIdJwt"))
        assertEquals("buyer@example.com", result.payer?.email)
        assertEquals(emptyList<PayPalSavedPaymentMethod>(), result.paymentMethods)
    }

    @Test
    fun `fetchPaymentMethod returns an empty summary when there is nothing to display`() = runTest {
        val braintreeClient = graphQLClient(
            """{ "data": { "paypalFundingInstrumentDetails": { "payer": null, "paymentMethods": [] } } }"""
        )
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

        val result = sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT)

        assertEquals(emptyList<PayPalSavedPaymentMethod>(), result.paymentMethods)
        assertNull(result.payer)
    }

    @Test
    fun `fetchPaymentMethod rejects a tokenization key without sending a request`() = runTest {
        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, tokenizationKeyRepository)

        assertFailsWith<PayPalSavedPaymentMethodException.InvalidAuthorization> {
            sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT)
        }
        coVerify(exactly = 0) { braintreeClient.sendGraphQLPOST(any()) }
    }

    @Test
    fun `fetchPaymentMethod throws MissingPaymentMethodIdJwt without sending a request`() = runTest {
        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenWithoutJwtRepository)

        assertFailsWith<PayPalSavedPaymentMethodException.MissingPaymentMethodIdJwt> {
            sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT)
        }
        coVerify(exactly = 0) { braintreeClient.sendGraphQLPOST(any()) }
    }

    @Test
    fun `fetchPaymentMethod throws MissingOrderId without sending a request`() = runTest {
        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

        assertFailsWith<PayPalSavedPaymentMethodException.MissingOrderId> {
            sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_UPDATED_BILLING_AGREEMENT)
        }
        coVerify(exactly = 0) { braintreeClient.sendGraphQLPOST(any()) }
    }

    @Test
    fun `fetchPaymentMethod throws MissingOrderId for a blank orderId without sending a request`() = runTest {
        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

        assertFailsWith<PayPalSavedPaymentMethodException.MissingOrderId> {
            sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_UPDATED_BILLING_AGREEMENT, orderId = "  ")
        }
        coVerify(exactly = 0) { braintreeClient.sendGraphQLPOST(any()) }
    }

    @Test
    fun `fetchPaymentMethod throws EmptyBodyReturned when the response body is empty`() = runTest {
        val sut = PayPalSavedPaymentMethodClient(graphQLClient(""), payPalClient, clientTokenRepository)

        assertFailsWith<PayPalSavedPaymentMethodException.EmptyBodyReturned> {
            sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT)
        }
    }

    @Test
    fun `fetchPaymentMethod throws a BraintreeException with the message from GraphQL errors`() = runTest {
        val braintreeClient = graphQLClient(
            """
            {
              "errors": [
                {
                  "message": "PAYMENT_METHOD_NOT_FOUND",
                  "path": [ "paypalFundingInstrumentDetails" ],
                  "extensions": { "errorClass": "NOT_FOUND", "errorType": "user_error" }
                }
              ],
              "data": { "paypalFundingInstrumentDetails": null }
            }
            """
        )
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

        val error = assertFailsWith<BraintreeException> {
            sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT)
        }

        assertEquals("PAYMENT_METHOD_NOT_FOUND", error.message)
    }

    @Test
    fun `fetchPaymentMethod returns an add card summary for an ADD_INSTRUMENT_REQUIRED GraphQL error`() =
        runTest {
            val braintreeClient = graphQLClient(
                """
                {
                  "errors": [
                    {
                      "message": "ADD_INSTRUMENT_REQUIRED",
                      "path": [ "paypalFundingInstrumentDetails" ],
                      "extensions": { "errorClass": "VALIDATION", "errorType": "user_error" }
                    }
                  ],
                  "data": { "paypalFundingInstrumentDetails": null }
                }
                """
            )
            val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

            val result = sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT)

            assertTrue(result.isAddInstrumentRequired)
        }

    @Test
    fun `fetchPaymentMethod finds ADD_INSTRUMENT_REQUIRED when it isn't the first GraphQL error`() = runTest {
        val response = """{ "errors": [ { "message": "OTHER" }, { "message": "ADD_INSTRUMENT_REQUIRED" } ] }"""
        val sut = PayPalSavedPaymentMethodClient(graphQLClient(response), payPalClient, clientTokenRepository)

        val result = sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT)

        assertTrue(result.isAddInstrumentRequired)
    }

    @Test
    fun `fetchPaymentMethod uses a fallback message when a GraphQL error has no usable message`() = runTest {
        // A missing message, a blank message, and an error entry that isn't an object.
        listOf("""{ "errors": [ {} ] }""", """{ "errors": [ { "message": "  " } ] }""", """{ "errors": [ "x" ] }""")
            .forEach { response ->
                val sut = PayPalSavedPaymentMethodClient(graphQLClient(response), payPalClient, clientTokenRepository)

                val error = assertFailsWith<BraintreeException> {
                    sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT)
                }

                assertEquals("Unable to fetch the funding instrument details.", error.message)
            }
    }

    @Test
    fun `fetchPaymentMethod throws FailedToParseSummary without funding instrument details`() = runTest {
        val sut = PayPalSavedPaymentMethodClient(graphQLClient("{}"), payPalClient, clientTokenRepository)

        assertFailsWith<PayPalSavedPaymentMethodException.FailedToParseSummary> {
            sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT)
        }
    }

    @Test
    fun `fetchPaymentMethod throws FailedToParseSummary, keeping the cause, when the response is not valid JSON`() =
        runTest {
            val sut = PayPalSavedPaymentMethodClient(graphQLClient("not json"), payPalClient, clientTokenRepository)

            val error = assertFailsWith<PayPalSavedPaymentMethodException.FailedToParseSummary> {
                sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT)
            }

            assertIs<JSONException>(error.cause)
        }

    @Test
    fun `fetchPaymentMethod propagates the error when the request fails`() = runTest {
        val requestError = IOException("network down")
        val braintreeClient = MockkBraintreeClientBuilder().sendGraphQLPostErrorResponse(requestError).build()
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

        val error = assertFailsWith<IOException> {
            sut.fetchPaymentMethod(PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT)
        }

        assertSame(requestError, error)
    }

    @Test
    fun `fetchCreditPresentmentMessages posts the request body to the sandbox URL`() = runTest {
        val braintreeClient = restClient("sandbox", MESSAGING_RESPONSE)
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

        sut.fetchCreditPresentmentMessages(amount = "55.00", currencyCode = "USD")

        val url = slot<String>()
        val data = slot<String>()
        coVerify { braintreeClient.sendPOST(capture(url), capture(data), any()) }
        assertEquals("https://api.sandbox.paypal.com/v2/credit/fetch-presentment-messages", url.captured)

        val body = JSONObject(data.captured)
        val placement = body.getJSONArray("message_placements").getJSONObject(0)
        assertEquals("55.00", placement.getJSONObject("amount").getString("value"))
        assertEquals("USD", placement.getJSONObject("amount").getString("currency_code"))
        assertEquals(
            listOf("ALTERNATIVE_PREFIX_UPPERCASE_OR", "MESSAGE_LENGTH_COMPACT"),
            placement.getJSONArray("content_attributes").toStringList()
        )

        val flowContext = body.getJSONObject("flow_context")
        assertEquals("MOBILE_APP", flowContext.getString("channel"))
        assertEquals("EARLY_PRESENTMENT", flowContext.getString("flow_specifier"))
        assertEquals(
            listOf(
                "BRAND_BRAINTREE",
                "EXPERIENCE_ANDROID_SDK",
                "EXPERIENCE_VIEW_EDIT_FUNDING_INSTRUMENT",
                "EXPERIENCE_EXTERNAL_DIRECT"
            ),
            flowContext.getJSONArray("attributes").toStringList()
        )
    }

    @Test
    fun `fetchCreditPresentmentMessages posts to the production URL in production`() = runTest {
        val braintreeClient = restClient("production", MESSAGING_RESPONSE)
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

        sut.fetchCreditPresentmentMessages(amount = "55.00", currencyCode = "USD")

        val url = slot<String>()
        coVerify { braintreeClient.sendPOST(capture(url), any(), any()) }
        assertEquals("https://api.paypal.com/v2/credit/fetch-presentment-messages", url.captured)
    }

    @Test
    fun `fetchCreditPresentmentMessages returns the parsed message`() = runTest {
        val sut = PayPalSavedPaymentMethodClient(
            restClient("sandbox", MESSAGING_RESPONSE),
            payPalClient,
            clientTokenRepository
        )

        val result = sut.fetchCreditPresentmentMessages(amount = "55.00", currencyCode = "USD")

        assertEquals("Pay in 4", result.mainItems.single().text)
    }

    @Test
    fun `fetchCreditPresentmentMessages rejects a tokenization key without sending a request`() = runTest {
        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, tokenizationKeyRepository)

        assertFailsWith<PayPalSavedPaymentMethodException.InvalidAuthorization> {
            sut.fetchCreditPresentmentMessages(amount = "55.00", currencyCode = "USD")
        }
        coVerify(exactly = 0) { braintreeClient.sendPOST(any(), any(), any()) }
    }

    @Test
    fun `fetchCreditPresentmentMessages throws EmptyBodyReturned when the response body is empty`() = runTest {
        val sut = PayPalSavedPaymentMethodClient(restClient("sandbox", ""), payPalClient, clientTokenRepository)

        assertFailsWith<PayPalSavedPaymentMethodException.EmptyBodyReturned> {
            sut.fetchCreditPresentmentMessages(amount = "55.00", currencyCode = "USD")
        }
    }

    @Test
    fun `fetchCreditPresentmentMessages throws MissingPreferredMessage when there is no message to render`() = runTest {
        val sut = PayPalSavedPaymentMethodClient(
            restClient("sandbox", """{ "messages": [] }"""),
            payPalClient,
            clientTokenRepository
        )

        assertFailsWith<PayPalSavedPaymentMethodException.MissingPreferredMessage> {
            sut.fetchCreditPresentmentMessages(amount = "55.00", currencyCode = "USD")
        }
    }

    @Test
    fun `fetchCreditPresentmentMessages throws MissingPreferredMessage for invalid JSON`() = runTest {
        val sut = PayPalSavedPaymentMethodClient(restClient("sandbox", "not json"), payPalClient, clientTokenRepository)

        val error = assertFailsWith<PayPalSavedPaymentMethodException.MissingPreferredMessage> {
            sut.fetchCreditPresentmentMessages(amount = "55.00", currencyCode = "USD")
        }

        assertIs<JSONException>(error.cause)
    }

    @Test
    fun `fetchCreditPresentmentMessages propagates the error when the request fails`() = runTest {
        val requestError = IOException("network down")
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(Configuration.fromJson(TestConfigurationBuilder().environment("sandbox").build()))
            .sendPostErrorResponse(requestError)
            .build()
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

        val error = assertFailsWith<IOException> {
            sut.fetchCreditPresentmentMessages(amount = "55.00", currencyCode = "USD")
        }

        assertSame(requestError, error)
    }

    @Test
    fun `createEditFundingInstrumentAuthRequest wraps the PayPal request, sent with the buttonSessionId`() = runTest {
        val payPalRequest = mockk<PayPalPaymentAuthRequest.ReadyToLaunch>()
        coEvery {
            payPalClient.createPaymentAuthRequestForEditFi(context, checkoutRequest, "button-session-id")
        } returns payPalRequest
        val sut = PayPalSavedPaymentMethodClient(
            mockk(relaxed = true),
            payPalClient,
            clientTokenRepository,
            buttonSessionId = "button-session-id"
        )

        val result = sut.createEditFundingInstrumentAuthRequest(context, checkoutRequest)

        val readyToLaunch = assertIs<PayPalSavedPaymentMethodAuthRequest.ReadyToLaunch>(result)
        assertSame(payPalRequest, readyToLaunch.paymentAuthRequest)
    }

    @Test
    fun `createEditFundingInstrumentAuthRequest returns Failure with the PayPal error`() = runTest {
        val payPalError = BraintreeException("PayPal failed")
        val payPalFailure = mockk<PayPalPaymentAuthRequest.Failure> { every { error } returns payPalError }
        coEvery {
            payPalClient.createPaymentAuthRequestForEditFi(context, checkoutRequest, any<String>())
        } returns payPalFailure
        val sut = PayPalSavedPaymentMethodClient(mockk(relaxed = true), payPalClient, clientTokenRepository)

        val result = sut.createEditFundingInstrumentAuthRequest(context, checkoutRequest)

        assertSame(payPalError, assertIs<PayPalSavedPaymentMethodAuthRequest.Failure>(result).error)
    }

    @Test
    fun `createEditFundingInstrumentAuthRequest returns Failure with MissingPaymentMethodIdJwt without a JWT`() =
        runTest {
            val sut = PayPalSavedPaymentMethodClient(
                mockk(relaxed = true),
                payPalClient,
                clientTokenWithoutJwtRepository
            )

            val result = sut.createEditFundingInstrumentAuthRequest(context, checkoutRequest)

            assertIs<PayPalSavedPaymentMethodException.MissingPaymentMethodIdJwt>(
                assertIs<PayPalSavedPaymentMethodAuthRequest.Failure>(result).error
            )
            coVerify(exactly = 0) { payPalClient.createPaymentAuthRequestForEditFi(any(), any(), any<String>()) }
        }

    @Test
    fun `createEditFundingInstrumentAuthRequest returns Failure with InvalidAuthorization for a tokenization key`() =
        runTest {
            val sut = PayPalSavedPaymentMethodClient(mockk(relaxed = true), payPalClient, tokenizationKeyRepository)

            val result = sut.createEditFundingInstrumentAuthRequest(context, checkoutRequest)

            assertIs<PayPalSavedPaymentMethodException.InvalidAuthorization>(
                assertIs<PayPalSavedPaymentMethodAuthRequest.Failure>(result).error
            )
            coVerify(exactly = 0) { payPalClient.createPaymentAuthRequestForEditFi(any(), any(), any<String>()) }
        }

    @Test
    fun `editPreconditionFailure is null for a client token with a JWT and names the failure otherwise`() {
        val braintreeClient = mockk<BraintreeClient>(relaxed = true)

        assertNull(PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)
            .editPreconditionFailure())
        assertIs<PayPalSavedPaymentMethodException.MissingPaymentMethodIdJwt>(
            PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenWithoutJwtRepository)
                .editPreconditionFailure()
        )
        assertIs<PayPalSavedPaymentMethodException.InvalidAuthorization>(
            PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, tokenizationKeyRepository)
                .editPreconditionFailure()
        )
    }

    @Test
    fun `both fetch types send the component's buttonSessionId`() = runTest {
        PayPalFundingInstrumentFetchType.entries.forEach { fetchType ->
            val braintreeClient = graphQLClient(INSTRUMENT_RESPONSE)
            val sut = PayPalSavedPaymentMethodClient(
                braintreeClient,
                payPalClient,
                clientTokenRepository,
                buttonSessionId = "button-session-id"
            )

            sut.fetchPaymentMethod(fetchType, orderId = "order-456")

            assertEquals("button-session-id", capturedGraphQLInput(braintreeClient).getString("buttonSessionId"))
        }
    }

    @Test
    fun `each client gets its own buttonSessionId, a UUID without dashes`() {
        val first = PayPalSavedPaymentMethodClient(mockk(), payPalClient, clientTokenRepository).buttonSessionId
        val second = PayPalSavedPaymentMethodClient(mockk(), payPalClient, clientTokenRepository).buttonSessionId

        assertTrue(first.matches(Regex("[0-9a-f]{32}")))
        assertNotEquals(first, second)
    }

    @Test
    fun `sendAnalyticsEvent adds the buttonSessionId and uiType to the params`() {
        val braintreeClient = mockk<BraintreeClient>(relaxed = true)
        val sut = PayPalSavedPaymentMethodClient(
            braintreeClient,
            payPalClient,
            clientTokenRepository,
            buttonSessionId = "button-session-id",
            uiType = "compose"
        )

        sut.sendAnalyticsEvent("event", AnalyticsEventParams(errorDescription = "error"))

        verify {
            braintreeClient.sendAnalyticsEvent(
                "event",
                AnalyticsEventParams(
                    errorDescription = "error",
                    buttonSessionId = "button-session-id",
                    uiType = "compose"
                )
            )
        }
    }

    @Test
    fun `sendAnalyticsEvent passes sendImmediately through`() {
        val braintreeClient = mockk<BraintreeClient>(relaxed = true)
        val sut = PayPalSavedPaymentMethodClient(braintreeClient, payPalClient, clientTokenRepository)

        sut.sendAnalyticsEvent("event", sendImmediately = false)

        verify { braintreeClient.sendAnalyticsEvent("event", any(), false) }
    }

    @Test
    fun `tokenize returns the PayPal client's result`() = runTest {
        val authResult = mockk<PayPalPaymentAuthResult.Success>()
        val result = mockk<PayPalResult>()
        coEvery { payPalClient.tokenize(authResult) } returns result
        val sut = PayPalSavedPaymentMethodClient(mockk(relaxed = true), payPalClient, clientTokenRepository)

        assertSame(result, sut.tokenize(authResult))
    }

    private fun repositoryWith(authorizationString: String): MerchantRepository = mockk {
        every { authorization } returns Authorization.fromString(authorizationString)
    }

    private fun graphQLClient(response: String): BraintreeClient =
        MockkBraintreeClientBuilder().sendGraphQLPostSuccessfulResponse(response).build()

    private fun restClient(environment: String, response: String): BraintreeClient =
        MockkBraintreeClientBuilder()
            .configurationSuccess(
                Configuration.fromJson(TestConfigurationBuilder().environment(environment).build())
            )
            .sendPostSuccessfulResponse(response)
            .build()

    private fun capturedGraphQLInput(braintreeClient: BraintreeClient): JSONObject {
        val body = slot<JSONObject>()
        coVerify { braintreeClient.sendGraphQLPOST(capture(body)) }
        return body.captured.getJSONObject(GraphQLConstants.Keys.VARIABLES).getJSONObject(GraphQLConstants.Keys.INPUT)
    }

    private fun JSONArray.toStringList(): List<String> = (0 until length()).map { getString(it) }

    private companion object {
        const val INSTRUMENT_RESPONSE = """
            {
              "data": {
                "paypalFundingInstrumentDetails": {
                  "payer": null,
                  "paymentMethods": [ { "type": "BANK", "label": "CREDIT UNION 1", "lastDigits": "3357" } ]
                }
              }
            }
        """

        const val PAYER_RESPONSE = """
            {
              "data": {
                "paypalFundingInstrumentDetails": {
                  "payer": { "email": "buyer@example.com", "editable": true },
                  "paymentMethods": []
                }
              }
            }
        """

        const val MESSAGING_RESPONSE = """
            {
              "messages": [
                { "preferred_message": { "content": { "main_items": [ { "type": "TEXT", "text": "Pay in 4" } ] } } }
              ]
            }
        """
    }
}
