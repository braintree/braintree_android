package com.braintreepayments.api.localpayment

import com.braintreepayments.api.core.AnalyticsParamRepository
import com.braintreepayments.api.core.IntegrationType
import com.braintreepayments.api.core.MerchantRepository
import com.braintreepayments.api.core.PostalAddress
import com.braintreepayments.api.testutils.Fixtures
import com.braintreepayments.api.testutils.MockkBraintreeClientBuilder
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.json.JSONException
import org.json.JSONObject
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import org.skyscreamer.jsonassert.JSONAssert
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Suppress("MaxLineLength")
class LocalPaymentApiUnitTest {
    private val testDispatcher = StandardTestDispatcher()

    private lateinit var analyticsParamRepository: AnalyticsParamRepository
    private lateinit var merchantRepository: MerchantRepository

    @BeforeEach
    fun beforeEach() {
        analyticsParamRepository = mockk(relaxed = true)
        merchantRepository = mockk(relaxed = true)

        every { analyticsParamRepository.sessionId } returns "sample-session-id"
        every { merchantRepository.integrationType } returns IntegrationType.CUSTOM
    }

    @Test
    fun `when createPaymentMethod is called, sends expected POST body params`() =
        runTest(testDispatcher) {
            val braintreeClient =
                MockkBraintreeClientBuilder()
                    .returnUrlScheme("sample-scheme")
                    .sendPostSuccessfulResponse(Fixtures.PAYMENT_METHODS_LOCAL_PAYMENT_CREATE_RESPONSE)
                    .build()

            val captor = slot<String>()
            coEvery {
                braintreeClient.sendPOST(
                    url = eq("/v1/local_payments/create"),
                    data = capture(captor),
                )
            } returns Fixtures.PAYMENT_METHODS_LOCAL_PAYMENT_CREATE_RESPONSE

            val sut =
                LocalPaymentApi(
                    braintreeClient,
                    analyticsParamRepository,
                    merchantRepository,
                )
            sut.createPaymentMethod(getIdealLocalPaymentRequest())

            val requestBody = captor.captured

            val expectedJSON = JSONObject()
            expectedJSON.put("intent", "sale")
            expectedJSON.put("returnUrl", "sample-scheme://local-payment-success")
            expectedJSON.put("cancelUrl", "sample-scheme://local-payment-cancel")
            expectedJSON.put("fundingSource", "ideal")
            expectedJSON.put("amount", "1.10")
            expectedJSON.put("currencyIsoCode", "EUR")
            expectedJSON.put("firstName", "Jon")
            expectedJSON.put("lastName", "Doe")
            expectedJSON.put("payerEmail", "jon@getbraintree.com")
            expectedJSON.put("phone", "639847934")
            expectedJSON.put("merchantAccountId", "local-merchant-account-id")
            expectedJSON.put("paymentTypeCountryCode", "NL")
            expectedJSON.put("line1", "836486 of 22321 Park Lake")
            expectedJSON.put("line2", "Apt 2")
            expectedJSON.put("city", "Den Haag")
            expectedJSON.put("state", "CA")
            expectedJSON.put("postalCode", "2585 GJ")
            expectedJSON.put("countryCode", "NL")
            expectedJSON.put(
                "experienceProfile",
                JSONObject().apply {
                    put("noShipping", true)
                    put("brandName", "My Brand!")
                },
            )

            JSONAssert.assertEquals(expectedJSON, JSONObject(requestBody), true)
        }

    @Test
    fun `when sendPOST fails with an IOException, createPaymentMethod throws that exception`() =
        runTest(testDispatcher) {
            val error = IOException("error")
            val braintreeClient =
                MockkBraintreeClientBuilder()
                    .sendPostErrorResponse(error)
                    .build()

            val sut =
                LocalPaymentApi(
                    braintreeClient,
                    analyticsParamRepository,
                    merchantRepository,
                )

            try {
                sut.createPaymentMethod(getIdealLocalPaymentRequest())
                fail("Expected createPaymentMethod to throw an exception due to HTTP error")
            } catch (e: Exception) {
                assertNotNull(e)
                assertEquals(error, e)
            }
        }

    @Test
    fun `when sendPOST returns an error response body, createPaymentMethod throws an exception`() =
        runTest(testDispatcher) {
            val braintreeClient =
                MockkBraintreeClientBuilder()
                    .sendPostSuccessfulResponse(Fixtures.ERROR_RESPONSE)
                    .build()

            val sut =
                LocalPaymentApi(
                    braintreeClient,
                    analyticsParamRepository,
                    merchantRepository,
                )

            try {
                sut.createPaymentMethod(getIdealLocalPaymentRequest())
                fail("Expected createPaymentMethod to throw an exception due to invalid JSON response")
            } catch (e: Exception) {
                assertNotNull(e)
            }
        }

    @Test
    fun `when createPaymentMethod succeeds, returns result containing the original request and approval data`() =
        runTest(testDispatcher) {
            val braintreeClient =
                MockkBraintreeClientBuilder()
                    .sendPostSuccessfulResponse(Fixtures.PAYMENT_METHODS_LOCAL_PAYMENT_CREATE_RESPONSE)
                    .build()

            val sut =
                LocalPaymentApi(
                    braintreeClient,
                    analyticsParamRepository,
                    merchantRepository,
                )

            val request = getIdealLocalPaymentRequest()
            val result = sut.createPaymentMethod(request)

            assertNotNull(result)
            assertEquals(request, result.request)
            assertEquals(
                "https://checkout.paypal.com/latinum?token=payment-token",
                result.approvalUrl,
            )
            assertEquals("local-payment-id-123", result.paymentId)
        }

    @Test
    @Throws(JSONException::class)
    fun `when tokenize is called, sends expected POST body params`() =
        runTest(testDispatcher) {
            val braintreeClient =
                MockkBraintreeClientBuilder()
                    .sendPostSuccessfulResponse(Fixtures.PAYMENT_METHODS_LOCAL_PAYMENT_RESPONSE)
                    .build()

            val captor = slot<String>()
            coEvery {
                braintreeClient.sendPOST(
                    url = eq("/v1/payment_methods/paypal_accounts"),
                    data = capture(captor),
                )
            } returns Fixtures.PAYMENT_METHODS_LOCAL_PAYMENT_RESPONSE
            val sut =
                LocalPaymentApi(
                    braintreeClient,
                    analyticsParamRepository,
                    merchantRepository,
                )

            val webUrl = "sample-scheme://local-payment-success?paymentToken=successTokenId"
            sut.tokenize("local-merchant-account-id", webUrl, "sample-correlation-id")

            val requestBody = captor.captured

            val expectedJSON = JSONObject()
            expectedJSON.put("merchant_account_id", "local-merchant-account-id")

            val paypalAccount =
                JSONObject()
                    .put("intent", "sale")
                    .put("response", JSONObject().put("webURL", webUrl))
                    .put("options", JSONObject().put("validate", false))
                    .put("response_type", "web")
                    .put("correlation_id", "sample-correlation-id")
            expectedJSON.put("paypal_account", paypalAccount)

            val metaData =
                JSONObject()
                    .put("source", "client")
                    .put("integration", "custom")
                    .put("sessionId", "sample-session-id")
            expectedJSON.put("_meta", metaData)

            JSONAssert.assertEquals(expectedJSON, JSONObject(requestBody), true)
        }

    @Test
    fun `when sendPOST fails with an IOException, tokenize throws that exception`() =
        runTest(testDispatcher) {
            val error = IOException("error")
            val braintreeClient =
                MockkBraintreeClientBuilder()
                    .sendPostErrorResponse(error)
                    .build()

            val sut =
                LocalPaymentApi(
                    braintreeClient,
                    analyticsParamRepository,
                    merchantRepository,
                )

            val webUrl = "sample-scheme://local-payment-success?paymentToken=successTokenId"
            try {
                sut.tokenize("local-merchant-account-id", webUrl, "sample-correlation-id")
                fail("Expected tokenize to throw an exception due to HTTP error")
            } catch (e: Exception) {
                assertNotNull(e)
                assertEquals(error, e)
            }
        }

    @Test
    fun `when sendPOST returns invalid JSON, tokenize throws a JSONException`() =
        runTest(testDispatcher) {
            val braintreeClient =
                MockkBraintreeClientBuilder()
                    .sendPostSuccessfulResponse("not-json")
                    .build()

            val sut =
                LocalPaymentApi(
                    braintreeClient,
                    analyticsParamRepository,
                    merchantRepository,
                )

            val webUrl = "sample-scheme://local-payment-success?paymentToken=successTokenId"
            try {
                sut.tokenize("local-merchant-account-id", webUrl, "sample-correlation-id")
                fail("Expected tokenize to throw an exception due to invalid JSON response")
            } catch (e: Exception) {
                assertNotNull(e)
                assertTrue(e is JSONException)
            }
        }

    @Test
    fun `when tokenize succeeds, returns a nonce parsed from the response`() =
        runTest(testDispatcher) {
            val braintreeClient =
                MockkBraintreeClientBuilder()
                    .sendPostSuccessfulResponse(Fixtures.PAYMENT_METHODS_LOCAL_PAYMENT_RESPONSE)
                    .build()

            val sut =
                LocalPaymentApi(
                    braintreeClient,
                    analyticsParamRepository,
                    merchantRepository,
                )

            val webUrl = "sample-scheme://local-payment-success?paymentToken=successTokenId"
            val result = sut.tokenize("local-merchant-account-id", webUrl, "sample-correlation-id")

            assertNotNull(result)
            assertEquals("e11c9c39-d6a4-0305-791d-bfe680ef2d5d", result.string)
            assertEquals("084afbf1db15445587d30bc120a23b09", result.clientMetadataId)
            assertEquals("jon@getbraintree.com", result.email)
            assertEquals("Jon", result.givenName)
            assertEquals("Doe", result.surname)
            assertEquals("9KQSUZTL7YZQ4", result.payerId)

            val shippingAddress = result.shippingAddress
            assertEquals("Jon Doe", shippingAddress.recipientName)
            assertEquals("836486 of 22321 Park Lake", shippingAddress.streetAddress)
        }

    private fun getIdealLocalPaymentRequest(): LocalPaymentRequest {
        val address = PostalAddress()
        address.streetAddress = "836486 of 22321 Park Lake"
        address.extendedAddress = "Apt 2"
        address.countryCodeAlpha2 = "NL"
        address.locality = "Den Haag"
        address.region = "CA"
        address.postalCode = "2585 GJ"

        val request = LocalPaymentRequest(true)
        request.paymentType = "ideal"
        request.amount = "1.10"
        request.address = address
        request.phone = "639847934"
        request.email = "jon@getbraintree.com"
        request.givenName = "Jon"
        request.surname = "Doe"
        request.isShippingAddressRequired = false
        request.merchantAccountId = "local-merchant-account-id"
        request.currencyCode = "EUR"
        request.paymentTypeCountryCode = "NL"
        request.displayName = "My Brand!"

        return request
    }
}
