package com.braintreepayments.api.paypal

import android.net.Uri
import androidx.core.net.toUri
import androidx.fragment.app.FragmentActivity
import com.braintreepayments.api.BrowserSwitchFinalResult
import com.braintreepayments.api.LaunchType
import com.braintreepayments.api.core.AnalyticsEventParams
import com.braintreepayments.api.core.AnalyticsParamRepository
import com.braintreepayments.api.core.BraintreeClient
import com.braintreepayments.api.core.BraintreeException
import com.braintreepayments.api.core.BraintreeRequestCodes
import com.braintreepayments.api.core.Configuration
import com.braintreepayments.api.core.Configuration.Companion.fromJson
import com.braintreepayments.api.core.ExperimentalBetaApi
import com.braintreepayments.api.core.LinkType
import com.braintreepayments.api.core.MerchantRepository
import com.braintreepayments.api.core.usecase.GetAppLinksCompatibleBrowserUseCase
import com.braintreepayments.api.core.usecase.GetDefaultAppUseCase
import com.braintreepayments.api.core.usecase.GetReturnLinkTypeUseCase
import com.braintreepayments.api.core.usecase.GetReturnLinkTypeUseCase.ReturnLinkTypeResult
import com.braintreepayments.api.core.usecase.GetReturnLinkUseCase
import com.braintreepayments.api.core.usecase.GetReturnLinkUseCase.ReturnLinkResult
import com.braintreepayments.api.core.usecase.GetReturnLinkUseCase.ReturnLinkResult.AppLink
import com.braintreepayments.api.core.usecase.GetReturnLinkUseCase.ReturnLinkResult.DeepLink
import com.braintreepayments.api.testutils.Fixtures
import com.braintreepayments.api.testutils.MockkBraintreeClientBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import junit.framework.TestCase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.json.JSONException
import org.json.JSONObject
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.skyscreamer.jsonassert.JSONAssert
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Suppress("MaxLineLength")
class PayPalClientUnitTest {
    private val testDispatcher = StandardTestDispatcher()
    private val activity = mockk<FragmentActivity>(relaxed = true)
    private val payPalEnabledConfig: Configuration = fromJson(Fixtures.CONFIGURATION_WITH_LIVE_PAYPAL)
    private val payPalDisabledConfig: Configuration = fromJson(Fixtures.CONFIGURATION_WITH_DISABLED_PAYPAL)

    private val payPalTokenizeCallback = mockk<PayPalTokenizeCallback>(relaxed = true)
    private val paymentAuthCallback: PayPalPaymentAuthCallback = mockk(relaxed = true)

    private val merchantRepository: MerchantRepository = mockk(relaxed = true)
    private val getDefaultAppUseCase: GetDefaultAppUseCase = mockk(relaxed = true)
    private val getAppLinksCompatibleBrowserUseCase: GetAppLinksCompatibleBrowserUseCase = mockk(relaxed = true)
    private val getReturnLinkTypeUseCase: GetReturnLinkTypeUseCase =
        mockk<GetReturnLinkTypeUseCase>(relaxed = true)
    private val getReturnLinkUseCase: GetReturnLinkUseCase = mockk(relaxed = true)
    private val analyticsParamRepository: AnalyticsParamRepository = mockk(relaxed = true)

    @Before
    @Throws(JSONException::class)
    fun beforeEach() {
        every { merchantRepository.returnUrlScheme } returns "com.braintreepayments.demo"
        every { getReturnLinkUseCase.invoke() } returns AppLink(Uri.parse("www.example.com"))
        every { getReturnLinkTypeUseCase.invoke() } returns ReturnLinkTypeResult.APP_LINK
    }

    @Test
    fun `when return link type is app link, analyticsParamRepository linkType is set to APP_LINK`() {
        val payPalVaultRequest = PayPalVaultRequest(true)
        val paymentAuthRequest = PayPalPaymentAuthRequestParams(
            payPalVaultRequest,
            null,
            "https://example.com/approval/url",
            "sample-client-metadata-id",
            null,
            "https://example.com/success/url"
        )

        val payPalInternalClient = MockkPayPalInternalClientBuilder()
            .sendRequestSuccess(paymentAuthRequest)
            .build()

        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()

        testPaypalClient(
            braintreeClient,
            payPalInternalClient,
        )

        verify { analyticsParamRepository.linkType = LinkType.APP_LINK }
    }

    @Test
    fun `when return link type is deep link, analyticsParamRepository linkType is set to DEEP_LINK`() {
        every { getReturnLinkTypeUseCase.invoke() } returns ReturnLinkTypeResult.DEEP_LINK
        val payPalVaultRequest = PayPalVaultRequest(true)
        val paymentAuthRequest = PayPalPaymentAuthRequestParams(
            payPalVaultRequest,
            null,
            "https://example.com/approval/url",
            "sample-client-metadata-id",
            null,
            "https://example.com/success/url"
        )

        val payPalInternalClient = MockkPayPalInternalClientBuilder()
            .sendRequestSuccess(paymentAuthRequest)
            .build()

        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()

        testPaypalClient(
            braintreeClient,
            payPalInternalClient,
        )

        verify { analyticsParamRepository.linkType = LinkType.DEEP_LINK }
    }

    @OptIn(ExperimentalBetaApi::class)
    @Test
    @Throws(JSONException::class)
    fun `when createPaymentAuthRequest succeeds for vault request, callback receives ready to launch request and started analytics are sent`() = runTest(testDispatcher) {
        val payPalVaultRequest = PayPalVaultRequest(true)
        payPalVaultRequest.merchantAccountId = "sample-merchant-account-id"
        payPalVaultRequest.shopperSessionId = "test-shopper-session-id"

        val paymentAuthRequest = PayPalPaymentAuthRequestParams(
            payPalRequest = payPalVaultRequest,
            browserSwitchOptions = null,
            approvalUrl = "https://example.com/approval/url",
            clientMetadataId = "sample-client-metadata-id",
            successUrl = "https://example.com/success/url"
        )
        val payPalInternalClient =
            MockkPayPalInternalClientBuilder().sendRequestSuccess(paymentAuthRequest).build()

        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(activity, payPalVaultRequest, paymentAuthCallback)
        advanceUntilIdle()

        val slot = slot<PayPalPaymentAuthRequest>()
        verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }

        val request = slot.captured
        assertTrue(request is PayPalPaymentAuthRequest.ReadyToLaunch)
        val paymentAuthRequestCaptured =
            (request as PayPalPaymentAuthRequest.ReadyToLaunch).requestParams

        val browserSwitchOptions = paymentAuthRequestCaptured.browserSwitchOptions
        assertEquals(
            BraintreeRequestCodes.PAYPAL.code,
            browserSwitchOptions!!.requestCode
        )
        TestCase.assertFalse(browserSwitchOptions.isLaunchAsNewTask)

        assertEquals(
            Uri.parse("https://example.com/approval/url"),
            browserSwitchOptions.url
        )

        val metadata = browserSwitchOptions.metadata
        assertEquals("https://example.com/approval/url", metadata!!.get("approval-url"))
        assertEquals("https://example.com/success/url", metadata.get("success-url"))
        assertEquals("billing-agreement", metadata.get("payment-type"))
        assertEquals("sample-client-metadata-id", metadata.get("client-metadata-id"))
        assertEquals("sample-merchant-account-id", metadata.get("merchant-account-id"))
        assertEquals("paypal-browser", metadata.get("source"))

        verify {
            braintreeClient.sendAnalyticsEvent(
                PayPalAnalytics.TOKENIZATION_STARTED,
                AnalyticsEventParams(
                    isEditFiFlow = false,
                    isVaultRequest = true,
                    shopperSessionId = "test-shopper-session-id"
                ),
                true
            )
        }
    }

    @Test
    fun `when braintreeClient launches browser switch as new task, browserSwitchOptions launchType is ACTIVITY_CLEAR_TOP`() = runTest(testDispatcher) {
        val payPalVaultRequest = PayPalVaultRequest(true)
        payPalVaultRequest.merchantAccountId = "sample-merchant-account-id"

        val paymentAuthRequest = PayPalPaymentAuthRequestParams(
            payPalVaultRequest,
            null,
            "https://example.com/approval/url",
            "sample-client-metadata-id",
            null,
            "https://example.com/success/url"
        )

        val payPalInternalClient =
            MockkPayPalInternalClientBuilder().sendRequestSuccess(paymentAuthRequest)
                .build()

        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig)
                .launchesBrowserSwitchAsNewTask(true).build()

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(activity, payPalVaultRequest, paymentAuthCallback)
        advanceUntilIdle()

        val slot = slot<PayPalPaymentAuthRequest>()
        verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }

        val request = slot.captured
        assertTrue(request is PayPalPaymentAuthRequest.ReadyToLaunch)
        assertTrue(
            (request as PayPalPaymentAuthRequest.ReadyToLaunch)
                .requestParams.browserSwitchOptions?.launchType == LaunchType.ACTIVITY_CLEAR_TOP
        )
    }

    @Test
    fun `when getReturnLinkUseCase returns an app link, browserSwitchOptions appLinkUri is set`() = runTest(testDispatcher) {
        every { getReturnLinkUseCase.invoke(any()) } returns AppLink("www.example.com".toUri())
        val payPalVaultRequest = PayPalVaultRequest(true)
        payPalVaultRequest.merchantAccountId = "sample-merchant-account-id"

        val paymentAuthRequest = PayPalPaymentAuthRequestParams(
            payPalVaultRequest,
            null,
            "https://example.com/approval/url",
            "sample-client-metadata-id",
            null,
            "https://example.com/success/url"
        )

        val payPalInternalClient =
            MockkPayPalInternalClientBuilder().sendRequestSuccess(paymentAuthRequest)
                .build()

        every { merchantRepository.appLinkReturnUri } returns Uri.parse("www.example.com")

        val braintreeClient = MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig)
            .build()

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(activity, payPalVaultRequest, paymentAuthCallback)
        advanceUntilIdle()

        val slot = slot<PayPalPaymentAuthRequest>()
        verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }

        val request = slot.captured
        assertTrue(request is PayPalPaymentAuthRequest.ReadyToLaunch)
        assertEquals(
            merchantRepository.appLinkReturnUri,
            (request as PayPalPaymentAuthRequest.ReadyToLaunch).requestParams.browserSwitchOptions!!.appLinkUri
        )
    }

    @Test
    fun `when getReturnLinkUseCase returns a deep link, browserSwitchOptions returnUrlScheme is set`() = runTest(testDispatcher) {
        every { getReturnLinkUseCase.invoke(any()) } returns DeepLink("com.braintreepayments.demo")
        val payPalVaultRequest = PayPalVaultRequest(true)
        payPalVaultRequest.merchantAccountId = "sample-merchant-account-id"

        val paymentAuthRequest = PayPalPaymentAuthRequestParams(
            payPalVaultRequest,
            null,
            "https://example.com/approval/url",
            "sample-client-metadata-id",
            null,
            "https://example.com/success/url"
        )

        val payPalInternalClient =
            MockkPayPalInternalClientBuilder().sendRequestSuccess(paymentAuthRequest)
                .build()

        val braintreeClient = MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig)
            .build()

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(activity, payPalVaultRequest, paymentAuthCallback)
        advanceUntilIdle()

        val slot = slot<PayPalPaymentAuthRequest>()
        verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }

        val request = slot.captured
        assertTrue(request is PayPalPaymentAuthRequest.ReadyToLaunch)
        assertEquals(
            "com.braintreepayments.demo",
            (request as PayPalPaymentAuthRequest.ReadyToLaunch).requestParams.browserSwitchOptions!!.returnUrlScheme
        )
    }

    @Test
    fun `when getReturnLinkUseCase returns a failure, callback receives failure with that error`() = runTest(testDispatcher) {
        val exception = BraintreeException()
        every { getReturnLinkUseCase.invoke(any()) } returns ReturnLinkResult.Failure(exception)

        val payPalVaultRequest = PayPalVaultRequest(true)
        payPalVaultRequest.merchantAccountId = "sample-merchant-account-id"

        val paymentAuthRequest = PayPalPaymentAuthRequestParams(
            payPalVaultRequest,
            null,
            "https://example.com/approval/url",
            "sample-client-metadata-id",
            null,
            "https://example.com/success/url"
        )

        val payPalInternalClient =
            MockkPayPalInternalClientBuilder().sendRequestSuccess(paymentAuthRequest)
                .build()

        val braintreeClient = MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig)
            .build()

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(activity, payPalVaultRequest, paymentAuthCallback)
        advanceUntilIdle()

        val slot = slot<PayPalPaymentAuthRequest>()
        verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }

        val request = slot.captured
        assertTrue(request is PayPalPaymentAuthRequest.Failure)
        assertEquals(exception, (request as PayPalPaymentAuthRequest.Failure).error)
    }

    @Test
    fun `when PayPal is not enabled in configuration, callback receives failure and failed analytics are sent`() = runTest(testDispatcher) {
        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()

        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalDisabledConfig).build()

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(
            activity, PayPalCheckoutRequest("1.00", true),
            paymentAuthCallback
        )
        advanceUntilIdle()

        val slot = slot<PayPalPaymentAuthRequest>()
        verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }

        val request = slot.captured
        assertTrue(request is PayPalPaymentAuthRequest.Failure)
        assertEquals(
            PayPalClient.Companion.PAYPAL_NOT_ENABLED_MESSAGE,
            (request as PayPalPaymentAuthRequest.Failure).error.message
        )

        val params = AnalyticsEventParams(
            isEditFiFlow = false,
            isVaultRequest = false,
            errorDescription = PayPalClient.Companion.PAYPAL_NOT_ENABLED_MESSAGE
        )
        verify { braintreeClient.sendAnalyticsEvent(PayPalAnalytics.TOKENIZATION_FAILED, params, true) }
        verify { analyticsParamRepository.reset() }
    }

    @Test
    fun `when configuration fetch fails for a checkout request, callback receives failure with that error`() =
        runTest(testDispatcher) {
        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()

        val errorMessage = "Error fetching auth"
        val authError = IOException(errorMessage)
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationError(authError)
            .build()

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(
            activity,
            PayPalCheckoutRequest("1.00", true),
            paymentAuthCallback
        )
        advanceUntilIdle()

        val slot = slot<PayPalPaymentAuthRequest>()
        verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }

        val request = slot.captured
        assertTrue(request is PayPalPaymentAuthRequest.Failure)
        assertEquals(authError, (request as PayPalPaymentAuthRequest.Failure).error)

        val params = AnalyticsEventParams(
            isEditFiFlow = false,
            isVaultRequest = false,
            errorDescription = errorMessage
        )
        verify { braintreeClient.sendAnalyticsEvent(PayPalAnalytics.TOKENIZATION_FAILED, params, true) }
    }

    @Test
    fun `when configuration fetch fails for a vault request, callback receives failure with that error`() = runTest(testDispatcher) {
        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()

        val errorMessage = "Error fetching auth"
        val authError = IOException(errorMessage)
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationError(authError)
            .build()

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(activity, PayPalVaultRequest(true), paymentAuthCallback)
        advanceUntilIdle()

        val slot = slot<PayPalPaymentAuthRequest>()
        verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }

        val request = slot.captured
        assertTrue(request is PayPalPaymentAuthRequest.Failure)
        assertEquals(authError, (request as PayPalPaymentAuthRequest.Failure).error)

        val params = AnalyticsEventParams(
            isEditFiFlow = false,
            isVaultRequest = true,
            errorDescription = errorMessage
        )
        verify { braintreeClient.sendAnalyticsEvent(PayPalAnalytics.TOKENIZATION_FAILED, params, true) }
    }

    @Test
    fun `when payPalRequest enables app switch, analyticsParamRepository didEnablePayPalAppSwitch is set to true`() = runTest(testDispatcher) {
        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()

        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()

        val payPalRequest = PayPalVaultRequest(
            hasUserLocationConsent = true,
            shouldOfferCredit = false,
            recurringBillingDetails = null,
            recurringBillingPlanType = null,
            enablePayPalAppSwitch = true
        )

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(activity, payPalRequest, paymentAuthCallback)
        advanceUntilIdle()

        verify { analyticsParamRepository.didEnablePayPalAppSwitch = true }
    }

    @Test
    fun `when createPaymentAuthRequest is called with a vault request, internal client sendRequest is invoked with that request`() = runTest(testDispatcher) {
        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()

        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()

        val payPalRequest = PayPalVaultRequest(true)

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(activity, payPalRequest, paymentAuthCallback)
        advanceUntilIdle()

        coVerify {
            payPalInternalClient.sendRequest(
                activity,
                payPalRequest,
                any<Configuration>()
            )
        }
    }

    @Test
    fun `when createPaymentAuthRequest is called with a checkout request, internal client sendRequest is invoked with that request`() = runTest(testDispatcher) {
        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()

        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()

        val payPalRequest = PayPalCheckoutRequest("1.00", true)

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(activity, payPalRequest, paymentAuthCallback)
        advanceUntilIdle()

        coVerify {
            payPalInternalClient.sendRequest(
                activity,
                payPalRequest,
                any<Configuration>(),
                editBillingAgreement = false
            )
        }
    }

    @Test
    fun `suspend createPaymentAuthRequestForEditFi asks the internal client to send the edit jwt`() =
        runTest(testDispatcher) {
            val payPalCheckoutRequest = PayPalCheckoutRequest("1.00", true)
            val paymentAuthRequest = PayPalPaymentAuthRequestParams(
                payPalCheckoutRequest,
                null,
                "https://example.com/approval/url",
                "sample-client-metadata-id",
                null,
                "https://example.com/success/url"
            )
            val payPalInternalClient = MockkPayPalInternalClientBuilder()
                .sendRequestSuccess(paymentAuthRequest)
                .build()
            val braintreeClient =
                MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()
            val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

            val result = sut.createPaymentAuthRequestForEditFi(activity, payPalCheckoutRequest, "button-session-id")

            assertTrue(result is PayPalPaymentAuthRequest.ReadyToLaunch)
            coVerify {
                payPalInternalClient.sendRequest(
                    activity,
                    payPalCheckoutRequest,
                    any<Configuration>(),
                    editBillingAgreement = true
                )
            }
        }

    @Test
    fun `createPaymentAuthRequestForEditFi sends is_edit_fi and the buttonSessionId, and keeps them for the return`() =
        runTest(testDispatcher) {
            val payPalCheckoutRequest = PayPalCheckoutRequest("1.00", true)
            val paymentAuthRequest = PayPalPaymentAuthRequestParams(
                payPalCheckoutRequest,
                null,
                "https://example.com/approval/url",
                "sample-client-metadata-id",
                null,
                "https://example.com/success/url"
            )
            val payPalInternalClient = MockkPayPalInternalClientBuilder()
                .sendRequestSuccess(paymentAuthRequest)
                .build()
            val braintreeClient =
                MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()
            val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

            val result = sut.createPaymentAuthRequestForEditFi(activity, payPalCheckoutRequest, "button-session-id")

            val params = (result as PayPalPaymentAuthRequest.ReadyToLaunch).requestParams
            assertTrue(params.isEditFiFlow)
            assertEquals("button-session-id", params.buttonSessionId)
            val metadata = params.browserSwitchOptions!!.metadata!!
            assertTrue(metadata.getBoolean("is-edit-fi-flow"))
            assertEquals("button-session-id", metadata.getString("button-session-id"))
            verify {
                braintreeClient.sendAnalyticsEvent(
                    PayPalAnalytics.TOKENIZATION_STARTED,
                    AnalyticsEventParams(isEditFiFlow = true, buttonSessionId = "button-session-id"),
                    true
                )
            }
        }

    @Test
    fun `createPaymentAuthRequest sends is_edit_fi as false, without a buttonSessionId`() = runTest(testDispatcher) {
        val payPalCheckoutRequest = PayPalCheckoutRequest("1.00", true)
        val paymentAuthRequest = PayPalPaymentAuthRequestParams(
            payPalCheckoutRequest,
            null,
            "https://example.com/approval/url",
            "sample-client-metadata-id",
            null,
            "https://example.com/success/url"
        )
        val payPalInternalClient = MockkPayPalInternalClientBuilder()
            .sendRequestSuccess(paymentAuthRequest)
            .build()
        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()
        val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

        val result = sut.createPaymentAuthRequest(activity, payPalCheckoutRequest)

        val metadata = (result as PayPalPaymentAuthRequest.ReadyToLaunch).requestParams.browserSwitchOptions!!.metadata!!
        assertFalse(metadata.getBoolean("is-edit-fi-flow"))
        assertFalse(metadata.has("button-session-id"))
        verify {
            braintreeClient.sendAnalyticsEvent(
                PayPalAnalytics.TOKENIZATION_STARTED,
                AnalyticsEventParams(isEditFiFlow = false),
                true
            )
        }
    }

    @Test
    fun `tokenize sends is_edit_fi and the buttonSessionId kept in the browser switch metadata`() =
        runTest(testDispatcher) {
            val payPalInternalClient =
                MockkPayPalInternalClientBuilder().tokenizeSuccess(mockk(relaxed = true)).build()
            val approvalUrl = "sample-scheme://onetouch/v1/success?token=EC-HERMES-SANDBOX-EC-TOKEN"
            val browserSwitchResult = mockk<BrowserSwitchFinalResult.Success>()
            every { browserSwitchResult.requestMetadata } returns
                JSONObject().put("approval-url", approvalUrl)
                    .put("success-url", "https://example.com/success")
                    .put("payment-type", "single-payment")
                    .put("is-edit-fi-flow", true)
                    .put("button-session-id", "button-session-id")
            every { browserSwitchResult.returnUrl } returns Uri.parse(approvalUrl)
            val braintreeClient = MockkBraintreeClientBuilder().build()
            val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

            sut.tokenize(PayPalPaymentAuthResult.Success(browserSwitchResult))

            val params = AnalyticsEventParams(
                contextId = "EC-HERMES-SANDBOX-EC-TOKEN",
                appSwitchUrl = approvalUrl,
                isEditFiFlow = true,
                buttonSessionId = "button-session-id"
            )
            verify { braintreeClient.sendAnalyticsEvent(PayPalAnalytics.TOKENIZATION_SUCCEEDED, params, true) }
        }

    @Test
    fun `createPaymentAuthRequestForEditFi without a payment method ID JWT fails and sends tokenization failed`() =
        runTest(testDispatcher) {
            // The internal client checks the shared authorization when it builds the body, so one replaced by a
            // token without a JWT after setup fails here.
            val error = BraintreeException(PayPalInternalClient.MISSING_PAYMENT_METHOD_ID_JWT_MESSAGE)
            val payPalInternalClient = MockkPayPalInternalClientBuilder().sendRequestError(error).build()
            val braintreeClient = MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()
            val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

            sut.createPaymentAuthRequestForEditFi(
                activity,
                PayPalCheckoutRequest("1.00", true),
                "button-session-id",
                paymentAuthCallback
            )
            advanceUntilIdle()

            val slot = slot<PayPalPaymentAuthRequest>()
            verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }
            assertEquals(error, (slot.captured as PayPalPaymentAuthRequest.Failure).error)
            val params = AnalyticsEventParams(
                isVaultRequest = false,
                errorDescription = PayPalInternalClient.MISSING_PAYMENT_METHOD_ID_JWT_MESSAGE,
                isEditFiFlow = true,
                buttonSessionId = "button-session-id"
            )
            verify { braintreeClient.sendAnalyticsEvent(PayPalAnalytics.TOKENIZATION_FAILED, params, true) }
        }

    @Test
    fun `when createPaymentAuthRequestForEditFi is called, internal client sendRequest is invoked with that request`() = runTest(testDispatcher) {
        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()

        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()

        val payPalCheckoutRequest = PayPalCheckoutRequest("1.00", true)

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequestForEditFi(activity, payPalCheckoutRequest, "button-session-id", paymentAuthCallback)
        advanceUntilIdle()

        coVerify {
            payPalInternalClient.sendRequest(
                activity,
                payPalCheckoutRequest,
                any<Configuration>(),
                editBillingAgreement = true
            )
        }
    }

    @Test
    fun `when createPaymentAuthRequestForEditFi succeeds, callback receives ReadyToLaunch`() = runTest(testDispatcher) {
        val payPalCheckoutRequest = PayPalCheckoutRequest("1.00", true)
        val paymentAuthRequest = PayPalPaymentAuthRequestParams(
            payPalCheckoutRequest,
            null,
            "https://example.com/approval/url",
            "sample-client-metadata-id",
            null,
            "https://example.com/success/url"
        )
        val payPalInternalClient = MockkPayPalInternalClientBuilder()
            .sendRequestSuccess(paymentAuthRequest)
            .build()

        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequestForEditFi(activity, payPalCheckoutRequest, "button-session-id", paymentAuthCallback)
        advanceUntilIdle()

        val slot = slot<PayPalPaymentAuthRequest>()
        verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }
        assertTrue(slot.captured is PayPalPaymentAuthRequest.ReadyToLaunch)
    }

    @Test
    fun `the callback createPaymentAuthRequestForEditFi sends the buttonSessionId too`() = runTest(testDispatcher) {
        val payPalCheckoutRequest = PayPalCheckoutRequest("1.00", true)
        val paymentAuthRequest = PayPalPaymentAuthRequestParams(
            payPalCheckoutRequest,
            null,
            "https://example.com/approval/url",
            "sample-client-metadata-id",
            null,
            "https://example.com/success/url"
        )
        val payPalInternalClient = MockkPayPalInternalClientBuilder()
            .sendRequestSuccess(paymentAuthRequest)
            .build()
        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()
        val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

        sut.createPaymentAuthRequestForEditFi(activity, payPalCheckoutRequest, "button-session-id") {
            paymentAuthCallback.onPayPalPaymentAuthRequest(it)
        }
        advanceUntilIdle()

        val slot = slot<PayPalPaymentAuthRequest>()
        verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }
        val params = (slot.captured as PayPalPaymentAuthRequest.ReadyToLaunch).requestParams
        assertEquals("button-session-id", params.buttonSessionId)
        verify {
            braintreeClient.sendAnalyticsEvent(
                PayPalAnalytics.TOKENIZATION_STARTED,
                AnalyticsEventParams(isEditFiFlow = true, buttonSessionId = "button-session-id"),
                true
            )
        }
    }

    @Test
    fun `when createPaymentAuthRequestForEditFi is called and PayPal is not enabled, callback receives failure`() = runTest(testDispatcher) {
        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()

        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalDisabledConfig).build()

        val payPalCheckoutRequest = PayPalCheckoutRequest("1.00", true)

        val sut = testPaypalClient(
            braintreeClient,
            payPalInternalClient,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequestForEditFi(activity, payPalCheckoutRequest, "button-session-id", paymentAuthCallback)
        advanceUntilIdle()

        val slot = slot<PayPalPaymentAuthRequest>()
        verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }
        assertTrue(slot.captured is PayPalPaymentAuthRequest.Failure)
    }

    @Test
    @Throws(JSONException::class)
    fun `when tokenize is called with a billing agreement approval url, internal client tokenizes with expected payload`() = runTest(testDispatcher) {
        val payPalAccountNonce = mockk<PayPalAccountNonce>(relaxed = true)
        val payPalInternalClient =
            MockkPayPalInternalClientBuilder().tokenizeSuccess(payPalAccountNonce).build()
        val approvalUrl =
            "sample-scheme://onetouch/v1/success?" +
                "PayerID=HERMES-SANDBOX-PAYER-ID" +
                "&paymentId=HERMES-SANDBOX-PAYMENT-ID" +
                "&ba_token=EC-HERMES-SANDBOX-EC-TOKEN"
        val browserSwitchResult = mockk<BrowserSwitchFinalResult.Success>(relaxed = true)

        every { browserSwitchResult.requestMetadata } returns
            JSONObject().put("client-metadata-id", "sample-client-metadata-id")
                .put("merchant-account-id", "sample-merchant-account-id")
                .put("intent", "authorize").put("approval-url", approvalUrl)
                .put("success-url", "https://example.com/success")
                .put("payment-type", "billing-agreement")

        val uri = Uri.parse(approvalUrl)
        every { browserSwitchResult.returnUrl } returns uri

        val payPalPaymentAuthResult = PayPalPaymentAuthResult.Success(browserSwitchResult)
        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

        sut.tokenize(payPalPaymentAuthResult, payPalTokenizeCallback)
        advanceUntilIdle()

        val slot = slot<PayPalAccount>()
        coVerify { payPalInternalClient.tokenize(capture(slot)) }

        val payPalAccount = slot.captured
        val tokenizePayload = payPalAccount.buildJSON()
        assertEquals(
            "sample-merchant-account-id",
            tokenizePayload.get("merchant_account_id")
        )

        val payPalTokenizePayload = tokenizePayload.getJSONObject("paypalAccount")
        val expectedPayPalTokenizePayload =
            JSONObject().put("correlationId", "sample-client-metadata-id")
                .put("client", JSONObject())
                .put("response", JSONObject().put("webURL", approvalUrl))
                .put("intent", "authorize").put("response_type", "web")

        JSONAssert.assertEquals(expectedPayPalTokenizePayload, payPalTokenizePayload, true)
    }

    @Test
    @Throws(JSONException::class)
    fun `when tokenize is called with a one-time payment approval url, internal client tokenizes with expected payload`() = runTest(testDispatcher) {
        val payPalAccountNonce = mockk<PayPalAccountNonce>(relaxed = true)
        val payPalInternalClient =
            MockkPayPalInternalClientBuilder().tokenizeSuccess(payPalAccountNonce).build()
        val approvalUrl =
            "sample-scheme://onetouch/v1/success?" +
                "PayerID=HERMES-SANDBOX-PAYER-ID" +
                "&paymentId=HERMES-SANDBOX-PAYMENT-ID" +
                "&token=EC-HERMES-SANDBOX-EC-TOKEN"

        val browserSwitchResult = mockk<BrowserSwitchFinalResult.Success>(relaxed = true)

        every { browserSwitchResult.requestMetadata } returns
            JSONObject().put("client-metadata-id", "sample-client-metadata-id")
                .put("merchant-account-id", "sample-merchant-account-id")
                .put("intent", "authorize").put("approval-url", approvalUrl)
                .put("success-url", "https://example.com/success")
                .put("payment-type", "single-payment")

        val uri = Uri.parse(approvalUrl)
        every { browserSwitchResult.returnUrl } returns uri

        val payPalPaymentAuthResult = PayPalPaymentAuthResult.Success(browserSwitchResult)
        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

        sut.tokenize(payPalPaymentAuthResult, payPalTokenizeCallback)
        advanceUntilIdle()

        val slot = slot<PayPalAccount>()
        coVerify { payPalInternalClient.tokenize(capture(slot)) }

        val payPalAccount = slot.captured
        val tokenizePayload = payPalAccount.buildJSON()
        assertEquals(
            "sample-merchant-account-id",
            tokenizePayload.get("merchant_account_id")
        )

        val payPalTokenizePayload = tokenizePayload.getJSONObject("paypalAccount")
        val expectedPayPalTokenizePayload =
            JSONObject().put("correlationId", "sample-client-metadata-id")
                .put("client", JSONObject())
                .put("response", JSONObject().put("webURL", approvalUrl))
                .put("intent", "authorize").put("response_type", "web")
                .put("options", JSONObject().put("validate", false))

        JSONAssert.assertEquals(expectedPayPalTokenizePayload, payPalTokenizePayload, true)
    }

    @Test
    @Throws(JSONException::class)
    fun `when tokenize receives an onetouch cancel url, callback receives Cancel and browser login canceled analytics are sent`() = runTest(testDispatcher) {
        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()

        val approvalUrl = "sample-scheme://onetouch/v1/cancel"

        val browserSwitchResult = mockk<BrowserSwitchFinalResult.Success>()

        every { browserSwitchResult.requestMetadata } returns
            JSONObject().put("client-metadata-id", "sample-client-metadata-id")
                .put("merchant-account-id", "sample-merchant-account-id")
                .put("intent", "authorize").put("approval-url", approvalUrl)
                .put("success-url", "https://example.com/success")
                .put("payment-type", "single-payment")

        val uri = Uri.parse(approvalUrl)
        every { browserSwitchResult.returnUrl } returns uri

        val payPalPaymentAuthResult = PayPalPaymentAuthResult.Success(browserSwitchResult)
        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

        sut.tokenize(payPalPaymentAuthResult, payPalTokenizeCallback)
        advanceUntilIdle()

        val slot = slot<PayPalResult>()
        verify { payPalTokenizeCallback.onPayPalResult(capture(slot)) }

        val result = slot.captured
        assertTrue(result is PayPalResult.Cancel)

        val params = AnalyticsEventParams(
            isEditFiFlow = false,
            contextId = null,
            isVaultRequest = false,
            appSwitchUrl = approvalUrl
        )
        verify { braintreeClient.sendAnalyticsEvent(PayPalAnalytics.BROWSER_LOGIN_CANCELED, params, true) }
        verify { analyticsParamRepository.reset() }
    }

    @Test
    @Throws(JSONException::class)
    fun `when internal client tokenize succeeds, callback receives Success and succeeded analytics are sent`() = runTest(testDispatcher) {
        val payPalAccountNonce = mockk<PayPalAccountNonce>(relaxed = true)
        val payPalInternalClient =
            MockkPayPalInternalClientBuilder().tokenizeSuccess(payPalAccountNonce).build()

        val approvalUrl =
            "sample-scheme://onetouch/v1/success?" +
                "PayerID=HERMES-SANDBOX-PAYER-ID" +
                "&paymentId=HERMES-SANDBOX-PAYMENT-ID" +
                "&token=EC-HERMES-SANDBOX-EC-TOKEN"

        val browserSwitchResult = mockk<BrowserSwitchFinalResult.Success>()

        every { browserSwitchResult.requestMetadata } returns
            JSONObject().put("client-metadata-id", "sample-client-metadata-id")
                .put("merchant-account-id", "sample-merchant-account-id")
                .put("intent", "authorize").put("approval-url", approvalUrl)
                .put("success-url", "https://example.com/success")
                .put("payment-type", "single-payment")

        val uri = Uri.parse(approvalUrl)
        every { browserSwitchResult.returnUrl } returns uri

        val payPalPaymentAuthResult = PayPalPaymentAuthResult.Success(browserSwitchResult)
        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

        sut.tokenize(payPalPaymentAuthResult, payPalTokenizeCallback)
        advanceUntilIdle()

        val slot = slot<PayPalResult>()
        verify { payPalTokenizeCallback.onPayPalResult(capture(slot)) }

        val result = slot.captured
        assertTrue(result is PayPalResult.Success)
        assertEquals(payPalAccountNonce, (result as PayPalResult.Success).nonce)

        val params = AnalyticsEventParams(
            isEditFiFlow = false,
            contextId = "EC-HERMES-SANDBOX-EC-TOKEN",
            isVaultRequest = false,
            appSwitchUrl = approvalUrl
        )
        verify { braintreeClient.sendAnalyticsEvent(PayPalAnalytics.TOKENIZATION_SUCCEEDED, params, true) }
        verify { analyticsParamRepository.reset() }
    }

    @Test
    @Throws(JSONException::class)
    fun `when tokenize receives a cancel url with switch_initiated_time, callback receives Cancel and app switch canceled analytics are sent`() = runTest(testDispatcher) {
        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()

        val approvalUrl = "https://some-scheme/cancel?switch_initiated_time=17166111926211"

        val browserSwitchResult = mockk<BrowserSwitchFinalResult.Success>()

        every { browserSwitchResult.requestMetadata } returns
            JSONObject().put("client-metadata-id", "sample-client-metadata-id")
                .put("merchant-account-id", "sample-merchant-account-id")
                .put("intent", "authorize").put("approval-url", approvalUrl)
                .put("success-url", "https://example.com/success")
                .put("payment-type", "single-payment")

        val uri = Uri.parse(approvalUrl)
        every { browserSwitchResult.returnUrl } returns uri

        val payPalPaymentAuthResult = PayPalPaymentAuthResult.Success(browserSwitchResult)
        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

        sut.tokenize(payPalPaymentAuthResult, payPalTokenizeCallback)
        advanceUntilIdle()

        val slot = slot<PayPalResult>()
        verify { payPalTokenizeCallback.onPayPalResult(capture(slot)) }

        val result = slot.captured
        assertTrue(result is PayPalResult.Cancel)

        val params = AnalyticsEventParams(appSwitchUrl = approvalUrl, isEditFiFlow = false)
        verify { braintreeClient.sendAnalyticsEvent(PayPalAnalytics.APP_SWITCH_CANCELED, params, true) }
    }

    @Test
    @Throws(JSONException::class)
    fun `when tokenize receives a cancel url without switch_initiated_time, callback receives Cancel and browser login canceled analytics are sent`() = runTest(testDispatcher) {
        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()

        val approvalUrl = "https://some-scheme/cancel"

        val browserSwitchResult = mockk<BrowserSwitchFinalResult.Success>()

        every { browserSwitchResult.requestMetadata } returns
            JSONObject().put("client-metadata-id", "sample-client-metadata-id")
                .put("merchant-account-id", "sample-merchant-account-id")
                .put("intent", "authorize").put("approval-url", approvalUrl)
                .put("success-url", "https://example.com/success")
                .put("payment-type", "single-payment")

        val uri = Uri.parse(approvalUrl)
        every { browserSwitchResult.returnUrl } returns uri

        val payPalPaymentAuthResult = PayPalPaymentAuthResult.Success(browserSwitchResult)
        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

        sut.tokenize(payPalPaymentAuthResult, payPalTokenizeCallback)
        advanceUntilIdle()

        val slot = slot<PayPalResult>()
        verify { payPalTokenizeCallback.onPayPalResult(capture(slot)) }

        val result = slot.captured
        assertTrue(result is PayPalResult.Cancel)

        val params = AnalyticsEventParams(appSwitchUrl = approvalUrl, isEditFiFlow = false)
        verify { braintreeClient.sendAnalyticsEvent(PayPalAnalytics.BROWSER_LOGIN_CANCELED, params, true) }
    }

    @Test
    fun `when internal client sendRequest throws, callback receives failure and failed analytics are sent`() = runTest(testDispatcher) {
        val error = BraintreeException("sendRequest failed")
        val payPalInternalClient = MockkPayPalInternalClientBuilder()
            .sendRequestError(error)
            .build()

        val braintreeClient =
            MockkBraintreeClientBuilder().configurationSuccess(payPalEnabledConfig).build()

        val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)
        sut.createPaymentAuthRequest(activity, PayPalCheckoutRequest("1.00", true), paymentAuthCallback)
        advanceUntilIdle()

        val slot = slot<PayPalPaymentAuthRequest>()
        verify { paymentAuthCallback.onPayPalPaymentAuthRequest(capture(slot)) }

        val request = slot.captured
        assertTrue(request is PayPalPaymentAuthRequest.Failure)
        assertEquals(error, (request as PayPalPaymentAuthRequest.Failure).error)

        val params = AnalyticsEventParams(
            isEditFiFlow = false,
            isVaultRequest = false,
            errorDescription = error.message
        )
        verify { braintreeClient.sendAnalyticsEvent(PayPalAnalytics.TOKENIZATION_FAILED, params, true) }
        verify { analyticsParamRepository.reset() }
    }

    @Test
    fun `when internal client tokenize throws IllegalStateException, callback receives failure and failed analytics are sent`() = runTest(testDispatcher) {
        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()

        val approvalUrl =
            "sample-scheme://onetouch/v1/success?token=EC-HERMES-SANDBOX-EC-TOKEN"

        val browserSwitchResult = mockk<BrowserSwitchFinalResult.Success>(relaxed = true)
        every { browserSwitchResult.requestMetadata } returns
            JSONObject().put("client-metadata-id", "sample-client-metadata-id")
                .put("merchant-account-id", "sample-merchant-account-id")
                .put("intent", "authorize").put("approval-url", approvalUrl)
                .put("success-url", "sample-scheme://onetouch/v1/success")
                .put("payment-type", "single-payment")
        every { browserSwitchResult.returnUrl } returns Uri.parse(approvalUrl)

        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)

        sut.tokenize(PayPalPaymentAuthResult.Success(browserSwitchResult), payPalTokenizeCallback)
        advanceUntilIdle()

        val slot = slot<PayPalResult>()
        verify { payPalTokenizeCallback.onPayPalResult(capture(slot)) }

        val result = slot.captured
        assertTrue(result is PayPalResult.Failure)
        assertTrue((result as PayPalResult.Failure).error is IllegalStateException)

        verify {
            braintreeClient.sendAnalyticsEvent(
                PayPalAnalytics.TOKENIZATION_FAILED,
                any<AnalyticsEventParams>(),
                true
            )
        }
        verify { analyticsParamRepository.reset() }
    }

    @Test
    fun `when internal client sendRequest throws CancellationException, callback is not invoked`() =
    runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(payPalEnabledConfig)
            .build()

        val payPalInternalClient = MockkPayPalInternalClientBuilder()
            .sendRequestError(kotlin.coroutines.cancellation.CancellationException("cancelled"))
            .build()

        val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)
        sut.createPaymentAuthRequest(activity, PayPalVaultRequest(true), paymentAuthCallback)
        advanceUntilIdle()

        verify(exactly = 0) { paymentAuthCallback.onPayPalPaymentAuthRequest(any()) }
    }

    @Test
    fun `when internal client tokenize throws CancellationException, callback is not invoked`() = runTest(testDispatcher) {
        val approvalUrl = "sample-scheme://onetouch/v1/success?token=EC-HERMES-SANDBOX-EC-TOKEN"

        val browserSwitchResult = mockk<BrowserSwitchFinalResult.Success>(relaxed = true)
        every { browserSwitchResult.requestMetadata } returns
            JSONObject().put("client-metadata-id", "sample-client-metadata-id")
                .put("merchant-account-id", "sample-merchant-account-id")
                .put("intent", "authorize").put("approval-url", approvalUrl)
                .put("success-url", "sample-scheme://onetouch/v1/success")
                .put("payment-type", "single-payment")
        every { browserSwitchResult.returnUrl } returns Uri.parse(approvalUrl)

        val payPalInternalClient = MockkPayPalInternalClientBuilder().build()
        coEvery {
            payPalInternalClient.tokenize(any())
        } throws kotlin.coroutines.cancellation.CancellationException("cancelled")

        val braintreeClient = MockkBraintreeClientBuilder().build()
        val sut = testPaypalClient(braintreeClient, payPalInternalClient, testDispatcher, this)
        sut.tokenize(PayPalPaymentAuthResult.Success(browserSwitchResult), payPalTokenizeCallback)
        advanceUntilIdle()

        verify(exactly = 0) { payPalTokenizeCallback.onPayPalResult(any()) }
    }

    private fun testPaypalClient(
        braintreeClient: BraintreeClient,
        payPalInternalClient: PayPalInternalClient,
        dispatcher: CoroutineDispatcher = Dispatchers.Main,
        scope: CoroutineScope = CoroutineScope(dispatcher)
    ): PayPalClient = PayPalClient(
        braintreeClient,
        payPalInternalClient,
        merchantRepository,
        getDefaultAppUseCase,
        getAppLinksCompatibleBrowserUseCase,
        getReturnLinkTypeUseCase,
        getReturnLinkUseCase,
        analyticsParamRepository,
        dispatcher,
        scope
    )
}
