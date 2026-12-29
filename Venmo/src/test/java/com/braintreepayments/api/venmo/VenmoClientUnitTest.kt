package com.braintreepayments.api.venmo

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.braintreepayments.api.BrowserSwitchFinalResult
import com.braintreepayments.api.core.AnalyticsEventParams
import com.braintreepayments.api.core.AnalyticsParamRepository
import com.braintreepayments.api.core.ApiClient
import com.braintreepayments.api.core.Authorization
import com.braintreepayments.api.core.BraintreeException
import com.braintreepayments.api.core.BraintreeRequestCodes
import com.braintreepayments.api.core.Configuration
import com.braintreepayments.api.core.IntegrationType
import com.braintreepayments.api.core.LinkType
import com.braintreepayments.api.core.MerchantRepository
import com.braintreepayments.api.core.usecase.GetAppLinksCompatibleBrowserUseCase
import com.braintreepayments.api.core.usecase.GetDefaultAppUseCase
import com.braintreepayments.api.core.usecase.GetReturnLinkTypeUseCase
import com.braintreepayments.api.core.usecase.GetReturnLinkUseCase
import com.braintreepayments.api.testutils.Fixtures
import com.braintreepayments.api.testutils.MockkBraintreeClientBuilder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Suppress("MaxLineLength")
class VenmoClientUnitTest {

    private lateinit var sut: VenmoClient
    private lateinit var apiClient: ApiClient
    private lateinit var venmoApi: VenmoApi
    private lateinit var sharedPrefsWriter: VenmoSharedPrefsWriter
    private lateinit var analyticsParamRepository: AnalyticsParamRepository
    private lateinit var getReturnLinkTypeUseCase: GetReturnLinkTypeUseCase
    private lateinit var context: Context
    private lateinit var clientToken: Authorization
    private lateinit var tokenizationKey: Authorization
    private lateinit var browserSwitchResult: BrowserSwitchFinalResult.Success

    private lateinit var venmoTokenizeCallback: VenmoTokenizeCallback
    private lateinit var venmoPaymentAuthRequestCallback: VenmoPaymentAuthRequestCallback
    private lateinit var paymentAuthResult: VenmoPaymentAuthResult.Success

    private val merchantRepository = mockk<MerchantRepository>(relaxed = true)
    private val venmoRepository = mockk<VenmoRepository>(relaxed = true)
    private val getReturnLinkUseCase = mockk<GetReturnLinkUseCase>(relaxed = true)

    private val packageManager = mockk<PackageManager>(relaxed = true)
    private val getDefaultAppUseCase: GetDefaultAppUseCase = GetDefaultAppUseCase(packageManager)
    private val getAppLinksCompatibleBrowserUseCase: GetAppLinksCompatibleBrowserUseCase =
        GetAppLinksCompatibleBrowserUseCase(getDefaultAppUseCase)

    private val testDispatcher = StandardTestDispatcher()

    private val venmoEnabledConfiguration: Configuration =
        Configuration.fromJson(Fixtures.CONFIGURATION_WITH_PAY_WITH_VENMO)
    private val venmoDisabledConfiguration: Configuration =
        Configuration.fromJson(Fixtures.CONFIGURATION_WITHOUT_ACCESS_TOKEN)
    private val SUCCESS_URL: Uri =
        Uri.parse("sample-scheme://x-callback-url/vzero/auth/venmo/success?resource_id=a-resource-id")
    private val SUCCESS_URL_WITHOUT_RESOURCE_ID: Uri =
        Uri.parse(
            "sample-scheme://x-callback-url/vzero/auth/venmo/success?username=venmojoe&payment_method_nonce=fakenonce"
        )
    private val CANCEL_URL: Uri = Uri.parse("sample-scheme://x-callback-url/vzero/auth/venmo/cancel")
    private val appSwitchUrl: Uri = Uri.parse("https://example.com")
    private val REQUEST_URL_WITH_RESOURCE_ID: Uri =
        Uri.parse("https://venmo.com/go/checkout?resource_id=request-resource-id")

    private val expectedAnalyticsParams: AnalyticsEventParams = AnalyticsEventParams(
        appSwitchUrl = appSwitchUrl.toString()
    )

    private val expectedVaultAnalyticsParams: AnalyticsEventParams = AnalyticsEventParams(
        isVaultRequest = true, appSwitchUrl = appSwitchUrl.toString()
    )

    @BeforeEach
    fun beforeEach() {
        apiClient = mockk(relaxed = true)
        venmoApi = mockk(relaxed = true)
        analyticsParamRepository = mockk(relaxed = true)
        getReturnLinkTypeUseCase = mockk(relaxed = true)
        context = ApplicationProvider.getApplicationContext()

        venmoTokenizeCallback = mockk(relaxed = true)
        venmoPaymentAuthRequestCallback = mockk(relaxed = true)
        sharedPrefsWriter = mockk(relaxed = true)

        clientToken = Authorization.fromString(Fixtures.BASE64_CLIENT_TOKEN)
        tokenizationKey = Authorization.fromString(Fixtures.TOKENIZATION_KEY)
        browserSwitchResult = mockk(relaxed = true)
        paymentAuthResult = VenmoPaymentAuthResult.Success(browserSwitchResult)
        every { browserSwitchResult.requestUrl } returns appSwitchUrl

        every { analyticsParamRepository.sessionId } returns "session-id"
        every { merchantRepository.integrationType } returns IntegrationType.CUSTOM
        every { merchantRepository.applicationContext } returns context
        every { venmoRepository.venmoUrl } returns appSwitchUrl
        every { getReturnLinkUseCase.invoke(any()) } returns GetReturnLinkUseCase.ReturnLinkResult.AppLink(appSwitchUrl)
        every { getReturnLinkTypeUseCase.invoke(any()) } returns GetReturnLinkTypeUseCase.ReturnLinkTypeResult.APP_LINK
    }

    @Test
    fun `when return link type is app link, initialization sets app link on analyticsParamRepository`() {
        every { getReturnLinkTypeUseCase.invoke() } returns GetReturnLinkTypeUseCase.ReturnLinkTypeResult.APP_LINK
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase
        )

        verify { analyticsParamRepository.linkType = LinkType.APP_LINK }
    }

    @Test
    fun `when return link type is deep link, initialization sets deep link on analyticsParamRepository`() {
        every { getReturnLinkTypeUseCase.invoke() } returns GetReturnLinkTypeUseCase.ReturnLinkTypeResult.DEEP_LINK
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase
        )

        verify { analyticsParamRepository.linkType = LinkType.DEEP_LINK }
    }

    @Test
    fun `when createPaymentContext fails because ECD is disabled, createPaymentAuthRequest returns a failure with the ECD error message`() =
        runTest(testDispatcher) {
        val errorDesc = "Cannot collect customer data when ECD is disabled. Enable this feature " +
                "in the Control Panel to collect this data."

        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { merchantRepository.authorization } returns clientToken

        venmoApi = MockkVenmoApiBuilder()
            .createPaymentContextSuccess("venmo-payment-context-id")
            .build()

        val authRequestSlot = slot<VenmoPaymentAuthRequest>()
        val analyticsSlot = slot<AnalyticsEventParams>()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            profileId = "sample-venmo-merchant",
            collectCustomerBillingAddress = true
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        verify {
            venmoPaymentAuthRequestCallback.onVenmoPaymentAuthRequest(
                capture(authRequestSlot)
            )
        }

        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.TOKENIZE_FAILED,
                capture(analyticsSlot),
                true
            )
        }
        assertFalse(analyticsSlot.captured.isVaultRequest)
        assertEquals(expectedAnalyticsParams.appSwitchUrl, analyticsSlot.captured.appSwitchUrl)
        assertEquals(errorDesc, analyticsSlot.captured.errorDescription)
        verify { analyticsParamRepository.reset() }
        assertTrue(authRequestSlot.captured is VenmoPaymentAuthRequest.Failure)
        assertEquals(
            errorDesc,
            (authRequestSlot.captured as VenmoPaymentAuthRequest.Failure).error.message
        )
    }

    @Suppress("LongMethod")
    @Test
    fun `when deep link is used and createPaymentContext succeeds, createPaymentAuthRequest builds a ready-to-launch Venmo auth challenge`() =
        runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .returnUrlScheme("com.example")
            .build()

        every { merchantRepository.authorization } returns clientToken
        every { getReturnLinkUseCase(any()) } returns GetReturnLinkUseCase.ReturnLinkResult.DeepLink("com.example")

        venmoApi = MockkVenmoApiBuilder()
            .createPaymentContextSuccess("venmo-payment-context-id")
            .build()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            profileId = "sample-venmo-merchant",
            shouldVault = false
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        val authRequestSlot = slot<VenmoPaymentAuthRequest>()
        val succeededAnalyticsSlot = slot<AnalyticsEventParams>()
        verifyOrder {
            braintreeClient.sendAnalyticsEvent(VenmoAnalytics.TOKENIZE_STARTED, AnalyticsEventParams(), true)
            braintreeClient.sendAnalyticsEvent(VenmoAnalytics.CREATE_PAYMENT_CONTEXT_STARTED, any(), any())
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.CREATE_PAYMENT_CONTEXT_SUCCEEDED, capture(succeededAnalyticsSlot), any())
            venmoPaymentAuthRequestCallback.onVenmoPaymentAuthRequest(capture(authRequestSlot))
        }
        assertEquals("venmo-payment-context-id", succeededAnalyticsSlot.captured.contextId)

        val paymentAuthRequest = authRequestSlot.captured
        assertTrue(paymentAuthRequest is VenmoPaymentAuthRequest.ReadyToLaunch)

        val params = paymentAuthRequest.requestParams
        assertEquals(BraintreeRequestCodes.VENMO.code, params.browserSwitchOptions.requestCode)
        assertEquals("com.example", params.browserSwitchOptions.returnUrlScheme)

        val url = params.browserSwitchOptions.url
        assertEquals("com.example://x-callback-url/vzero/auth/venmo/success", url!!.getQueryParameter("x-success"))
        assertEquals("com.example://x-callback-url/vzero/auth/venmo/error", url.getQueryParameter("x-error"))
        assertEquals("com.example://x-callback-url/vzero/auth/venmo/cancel", url.getQueryParameter("x-cancel"))
        assertEquals("sample-venmo-merchant", url.getQueryParameter("braintree_merchant_id"))
        assertEquals("venmo-payment-context-id", url.getQueryParameter("resource_id"))
        assertEquals("MOBILE_APP", url.getQueryParameter("customerClient"))

        val metadata = url.getQueryParameter("braintree_sdk_data")
        val metadataString = String(Base64.decode(metadata, Base64.DEFAULT))
        val expectedMetadata = String.format(
            "{\"_meta\":" +
                    "{\"platform\":\"android\"," +
                    "\"sessionId\":\"session-id\"," +
                    "\"integration\":\"custom\"," +
                    "\"version\":\"%s\"}}",
            com.braintreepayments.api.core.BuildConfig.VERSION_NAME)
        assertEquals(expectedMetadata, metadataString)
    }

    @Test
    fun `when configuration fetch fails, createPaymentAuthRequest forwards the exception to the callback`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationError(IOException("Configuration fetching error"))
            .build()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            profileId = null,
            shouldVault = false
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        val authRequestSlot = slot<VenmoPaymentAuthRequest>()
        verify { venmoPaymentAuthRequestCallback.onVenmoPaymentAuthRequest(capture(authRequestSlot)) }
        assertTrue(authRequestSlot.captured is VenmoPaymentAuthRequest.Failure)
        assertEquals("Configuration fetching error",
            (authRequestSlot.captured as VenmoPaymentAuthRequest.Failure).error.message)

        val analyticsSlot = slot<AnalyticsEventParams>()
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.TOKENIZE_FAILED,
                capture(analyticsSlot),
                true
            )
        }
        assertFalse(analyticsSlot.captured.isVaultRequest)
        assertEquals(expectedAnalyticsParams.appSwitchUrl, analyticsSlot.captured.appSwitchUrl)
        assertEquals("Configuration fetching error", analyticsSlot.captured.errorDescription)
    }

    @Test
    fun `when venmo is not enabled in configuration, createPaymentAuthRequest forwards the exception to the callback`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoDisabledConfiguration)
            .build()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            profileId = null,
            shouldVault = false
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            CoroutineScope(testDispatcher)
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        val authRequestSlot = slot<VenmoPaymentAuthRequest>()
        verify { venmoPaymentAuthRequestCallback.onVenmoPaymentAuthRequest(capture(authRequestSlot)) }
        assertTrue(authRequestSlot.captured is VenmoPaymentAuthRequest.Failure)
        assertEquals(
            "Venmo is not enabled",
            (authRequestSlot.captured as VenmoPaymentAuthRequest.Failure).error.message
        )

        val analyticsSlot = slot<AnalyticsEventParams>()
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.TOKENIZE_FAILED,
                capture(analyticsSlot),
                true
            )
        }
        assertFalse(analyticsSlot.captured.isVaultRequest)
        assertEquals(expectedAnalyticsParams.appSwitchUrl, analyticsSlot.captured.appSwitchUrl)
        assertEquals("Venmo is not enabled", analyticsSlot.captured.errorDescription)
    }

    @Test
    fun `when profileId is null, createPaymentAuthRequest app switches using the merchant id`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { merchantRepository.authorization } returns clientToken

        venmoApi = MockkVenmoApiBuilder()
            .createPaymentContextSuccess("venmo-payment-context-id")
            .build()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            profileId = null,
            shouldVault = false
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        val authRequestSlot = slot<VenmoPaymentAuthRequest>()
        verify { venmoPaymentAuthRequestCallback.onVenmoPaymentAuthRequest(capture(authRequestSlot)) }
        val paymentAuthRequest = authRequestSlot.captured
        assertTrue(paymentAuthRequest is VenmoPaymentAuthRequest.ReadyToLaunch)
        val params = paymentAuthRequest.requestParams
        val url = params.browserSwitchOptions.url
        assertEquals("merchant-id", url!!.getQueryParameter("braintree_merchant_id"))
    }

    @Test
    fun `when an app link uri is set, createPaymentAuthRequest app switches using the app link`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        venmoApi = MockkVenmoApiBuilder()
            .createPaymentContextSuccess("venmo-payment-context-id")
            .build()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            profileId = null,
            shouldVault = false
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        val authRequestSlot = slot<VenmoPaymentAuthRequest>()
        verify { venmoPaymentAuthRequestCallback.onVenmoPaymentAuthRequest(capture(authRequestSlot)) }
        val paymentAuthRequest = authRequestSlot.captured
        assertTrue(paymentAuthRequest is VenmoPaymentAuthRequest.ReadyToLaunch)
        val params = paymentAuthRequest.requestParams
        val url = params.browserSwitchOptions.url
        assertEquals("https://example.com/success", url!!.getQueryParameter("x-success"))
        assertEquals("https://example.com/error", url.getQueryParameter("x-error"))
        assertEquals("https://example.com/cancel", url.getQueryParameter("x-cancel"))
    }

    @Test
    fun `when getReturnLinkUseCase returns a failure, createPaymentAuthRequest forwards the exception as failure`() = runTest(testDispatcher) {
        val exception = BraintreeException()
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { merchantRepository.authorization } returns clientToken
        every { getReturnLinkUseCase.invoke(any()) } returns
                GetReturnLinkUseCase.ReturnLinkResult.Failure(exception)

        venmoApi = MockkVenmoApiBuilder()
            .createPaymentContextSuccess("venmo-payment-context-id")
            .build()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            profileId = "second-pwv-profile-id",
            shouldVault = false
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        val authRequestSlot = slot<VenmoPaymentAuthRequest>()
        verify { venmoPaymentAuthRequestCallback.onVenmoPaymentAuthRequest(capture(authRequestSlot)) }
        assertTrue(authRequestSlot.captured is VenmoPaymentAuthRequest.Failure)
        assertEquals(exception, (authRequestSlot.captured as VenmoPaymentAuthRequest.Failure).error)
    }

    @Test
    fun `when profileId is specified, createPaymentAuthRequest app switches using the profile id and payment context id`() =
        runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { merchantRepository.authorization } returns clientToken

        venmoApi = MockkVenmoApiBuilder()
            .createPaymentContextSuccess("venmo-payment-context-id")
            .build()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            profileId = "second-pwv-profile-id",
            shouldVault = false
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        val authRequestSlot = slot<VenmoPaymentAuthRequest>()
        verify { venmoPaymentAuthRequestCallback.onVenmoPaymentAuthRequest(capture(authRequestSlot)) }
        val paymentAuthRequest = authRequestSlot.captured
        assertTrue(paymentAuthRequest is VenmoPaymentAuthRequest.ReadyToLaunch)
        val params = paymentAuthRequest.requestParams
        val url = params.browserSwitchOptions.url
        assertEquals("second-pwv-profile-id", url!!.getQueryParameter("braintree_merchant_id"))
        assertEquals("venmo-payment-context-id", url.getQueryParameter("resource_id"))
    }

    @Test
    fun `createPaymentAuthRequest sends a tokenize started analytics event`() {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoDisabledConfiguration)
            .build()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            profileId = null,
            shouldVault = false
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)

        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.TOKENIZE_STARTED,
                AnalyticsEventParams(),
                true
            )
        }
    }

    @Test
    fun `when shouldVault is true, createPaymentAuthRequest persists the vault option as true`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { merchantRepository.authorization } returns clientToken

        venmoApi = MockkVenmoApiBuilder()
            .createPaymentContextSuccess("venmo-payment-context-id")
            .build()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            profileId = null,
            shouldVault = true
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        verify { sharedPrefsWriter.persistVenmoVaultOption(context, true) }
    }

    @Test
    fun `when shouldVault is false, createPaymentAuthRequest persists the vault option as false`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { merchantRepository.authorization } returns clientToken

        venmoApi = MockkVenmoApiBuilder()
            .createPaymentContextSuccess("venmo-payment-context-id")
            .build()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            profileId = null,
            shouldVault = false
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        verify { sharedPrefsWriter.persistVenmoVaultOption(context, false) }
    }

    @Test
    fun `when the Venmo API errors creating the payment context, createPaymentAuthRequest forwards the error and sends failure analytics`() =
        runTest(testDispatcher) {
        val graphQLError = BraintreeException("GraphQL error")
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .sendGraphQLPostErrorResponse(graphQLError)
            .build()

        venmoApi = MockkVenmoApiBuilder()
            .createPaymentContextError(graphQLError)
            .build()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            shouldVault = true
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        val authRequestSlot = slot<VenmoPaymentAuthRequest>()
        verify { venmoPaymentAuthRequestCallback.onVenmoPaymentAuthRequest(capture(authRequestSlot)) }
        assertTrue(authRequestSlot.captured is VenmoPaymentAuthRequest.Failure)
        assertEquals(graphQLError, (authRequestSlot.captured as VenmoPaymentAuthRequest.Failure).error)

        verify {
            braintreeClient.sendAnalyticsEvent(VenmoAnalytics.CREATE_PAYMENT_CONTEXT_STARTED, any(), any())
        }
        verify {
            braintreeClient.sendAnalyticsEvent(VenmoAnalytics.CREATE_PAYMENT_CONTEXT_FAILED, any(), any())
        }
        verify(exactly = 0) {
            braintreeClient.sendAnalyticsEvent(VenmoAnalytics.CREATE_PAYMENT_CONTEXT_SUCCEEDED, any(), any())
        }

        val analyticsSlot = slot<AnalyticsEventParams>()
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.TOKENIZE_FAILED,
                capture(analyticsSlot),
                true
            )
        }
        assertFalse(analyticsSlot.captured.isVaultRequest)
        assertEquals(expectedAnalyticsParams.appSwitchUrl, analyticsSlot.captured.appSwitchUrl)
        assertEquals(graphQLError.message, analyticsSlot.captured.errorDescription)
    }

    @Test
    fun `tokenize with a payment context resource id in the return url requests the nonce from venmoApi`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { browserSwitchResult.returnUrl } returns SUCCESS_URL
        every { merchantRepository.authorization } returns clientToken

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()

        coVerify {
            venmoApi.createNonceFromPaymentContext(
                "a-resource-id"
            )
        }

        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.APP_SWITCH_SUCCEEDED,
                expectedAnalyticsParams,
                true
            )
        }
    }

    @Test
    fun `tokenize on a new client sends the contextId from the request url`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { browserSwitchResult.returnUrl } returns CANCEL_URL
        every { browserSwitchResult.requestUrl } returns REQUEST_URL_WITH_RESOURCE_ID
        every { merchantRepository.authorization } returns clientToken

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()

        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.APP_SWITCH_CANCELED,
                AnalyticsEventParams(contextId = "request-resource-id", appSwitchUrl = appSwitchUrl.toString()),
                true
            )
        }
    }

    @Test
    fun `createPaymentAuthRequest clears the contextId from a previous flow`() = runTest(testDispatcher) {
        val graphQLError = BraintreeException("GraphQL error")
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()
        venmoApi = MockkVenmoApiBuilder()
            .createPaymentContextError(graphQLError)
            .build()

        every { browserSwitchResult.returnUrl } returns CANCEL_URL
        every { browserSwitchResult.requestUrl } returns REQUEST_URL_WITH_RESOURCE_ID
        every { merchantRepository.authorization } returns clientToken

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()

        val request = VenmoRequest(paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE)
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        val startedSlot = slot<AnalyticsEventParams>()
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.CREATE_PAYMENT_CONTEXT_STARTED,
                capture(startedSlot),
                any()
            )
        }
        assertNull(startedSlot.captured.contextId)
    }

    @Test
    fun `when return url indicates the user canceled, tokenize returns Cancel and sends app switch canceled analytics`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { browserSwitchResult.returnUrl } returns CANCEL_URL
        every { merchantRepository.authorization } returns clientToken

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()

        val resultSlot = slot<VenmoResult>()
        verify { venmoTokenizeCallback.onVenmoResult(capture(resultSlot)) }
        assertTrue(resultSlot.captured is VenmoResult.Cancel)
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.APP_SWITCH_CANCELED,
                expectedAnalyticsParams,
                true
            )
        }
        verify { analyticsParamRepository.reset() }
    }

    @Test
    fun `when graphQL post succeeds, tokenize returns the nonce to the listener and sends tokenize succeeded analytics`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { browserSwitchResult.returnUrl } returns SUCCESS_URL
        every { merchantRepository.authorization } returns clientToken

        venmoApi = MockkVenmoApiBuilder()
            .createNonceFromPaymentContextSuccess(VenmoAccountNonce.fromJSON(
                JSONObject(Fixtures.PAYMENT_METHODS_VENMO_ACCOUNT_RESPONSE)))
            .build()

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()
        val resultSlot = slot<VenmoResult>()
        verify { venmoTokenizeCallback.onVenmoResult(capture(resultSlot)) }
        assertTrue(resultSlot.captured is VenmoResult.Success)
        val nonce = (resultSlot.captured as VenmoResult.Success).nonce
        assertEquals("fake-venmo-nonce", nonce.string)
        assertEquals("venmojoe", nonce.username)

        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.TOKENIZE_SUCCEEDED,
                expectedAnalyticsParams,
                true
            )
        }
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.QUERY_PAYMENT_CONTEXT_STARTED, any(), any()
            )
        }
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.QUERY_PAYMENT_CONTEXT_SUCCEEDED, any(), any()
            )
        }
        verify(exactly = 0) {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.QUERY_PAYMENT_CONTEXT_FAILED, any(), any()
            )
        }
        verify { analyticsParamRepository.reset() }
    }

    @Suppress("LongMethod")
    @Test
    fun `when graphQL post fails, tokenize forwards the exception to the listener and sends tokenize failed analytics`() = runTest(testDispatcher) {
        val graphQLError = BraintreeException("GraphQL error")
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .sendGraphQLPostErrorResponse(graphQLError)
            .build()

        every { browserSwitchResult.returnUrl } returns SUCCESS_URL
        every { merchantRepository.authorization } returns clientToken

        venmoApi = MockkVenmoApiBuilder()
            .createNonceFromPaymentContextError(graphQLError)
            .build()

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()
        val resultSlot = slot<VenmoResult>()
        verify { venmoTokenizeCallback.onVenmoResult(capture(resultSlot)) }
        assertTrue(resultSlot.captured is VenmoResult.Failure)
        assertEquals(graphQLError, (resultSlot.captured as VenmoResult.Failure).error)

        val analyticsSlot = slot<AnalyticsEventParams>()
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.TOKENIZE_FAILED,
                capture(analyticsSlot),
                true
            )
        }
        assertFalse(analyticsSlot.captured.isVaultRequest)
        assertEquals(expectedAnalyticsParams.appSwitchUrl, analyticsSlot.captured.appSwitchUrl)
        assertEquals(graphQLError.message, analyticsSlot.captured.errorDescription)
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.QUERY_PAYMENT_CONTEXT_STARTED, any(), any()
            )
        }
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.QUERY_PAYMENT_CONTEXT_FAILED, any(), any()
            )
        }
        verify(exactly = 0) {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.QUERY_PAYMENT_CONTEXT_SUCCEEDED, any(), any()
            )
        }
        verify { analyticsParamRepository.reset() }
    }

    @Test
    fun `when a payment context is used and vault option is persisted, tokenize performs a vault request`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { browserSwitchResult.returnUrl } returns SUCCESS_URL
        every { merchantRepository.authorization } returns clientToken

        val nonce = mockk<VenmoAccountNonce>()
        every { nonce.string } returns "some-nonce"

        venmoApi = MockkVenmoApiBuilder()
            .createNonceFromPaymentContextSuccess(nonce)
            .build()

        every { sharedPrefsWriter.getVenmoVaultOption(context) } returns true

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()
        coVerify { venmoApi.vaultVenmoAccountNonce("some-nonce") }
    }

    @Test
    fun `tokenize requests the nonce from the payment context on success`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder().build()

        every { browserSwitchResult.returnUrl } returns SUCCESS_URL
        every { merchantRepository.authorization } returns clientToken

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()
        coVerify { venmoApi.createNonceFromPaymentContext("a-resource-id") }
    }

    @Test
    fun `when vault option is persisted, tokenize performs a vault request with the resulting nonce`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { browserSwitchResult.returnUrl } returns SUCCESS_URL
        every { merchantRepository.authorization } returns clientToken

        val venmoApi = MockkVenmoApiBuilder()
            .createNonceFromPaymentContextSuccess(VenmoAccountNonce.fromJSON(
                JSONObject(Fixtures.PAYMENT_METHODS_VENMO_ACCOUNT_RESPONSE)))
            .build()

        every { sharedPrefsWriter.getVenmoVaultOption(context) } returns true

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()
        coVerify { venmoApi.vaultVenmoAccountNonce("fake-venmo-nonce") }
    }

    @Test
    fun `when a tokenization key is used, tokenize does not perform a vault request`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder().build()

        every { browserSwitchResult.returnUrl } returns SUCCESS_URL
        every { sharedPrefsWriter.getVenmoVaultOption(context) } returns true
        every { merchantRepository.authorization } returns tokenizationKey

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()
        coVerify(exactly = 0) { venmoApi.vaultVenmoAccountNonce(any<String>()) }
    }

    @Test
    fun `createPaymentAuthRequest passes the risk correlation id to createPaymentContext`() =
        runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationSuccess(venmoEnabledConfiguration)
            .build()

        every { merchantRepository.authorization } returns clientToken

        val riskCorrelationId = "risk-id-123"
        venmoApi = MockkVenmoApiBuilder()
            .createPaymentContextSuccess("venmo-payment-context-id")
            .build()

        val request = VenmoRequest(
            paymentMethodUsage = VenmoPaymentMethodUsage.SINGLE_USE,
            profileId = "sample-venmo-merchant",
            shouldVault = false,
            riskCorrelationId = riskCorrelationId
        )

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(context, request, venmoPaymentAuthRequestCallback)
        advanceUntilIdle()

        // Verify the request succeeds and returns ReadyToLaunch
        val authRequestSlot = slot<VenmoPaymentAuthRequest>()
        verify { venmoPaymentAuthRequestCallback.onVenmoPaymentAuthRequest(capture(authRequestSlot)) }
        assertTrue(authRequestSlot.captured is VenmoPaymentAuthRequest.ReadyToLaunch)
    }

    @Test
    fun `when the vault call succeeds without a resource id in the return url, tokenize forwards the nonce and sends tokenize succeeded analytics`() =
        runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder().build()

        every { browserSwitchResult.returnUrl } returns SUCCESS_URL_WITHOUT_RESOURCE_ID
        every { merchantRepository.authorization } returns clientToken

        val venmoAccountNonce = mockk<VenmoAccountNonce>()
        venmoApi = MockkVenmoApiBuilder()
            .vaultVenmoAccountNonceSuccess(venmoAccountNonce)
            .build()

        every { sharedPrefsWriter.getVenmoVaultOption(context) } returns true

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()
        val resultSlot = slot<VenmoResult>()
        coVerify { venmoTokenizeCallback.onVenmoResult(capture(resultSlot)) }
        assertTrue(resultSlot.captured is VenmoResult.Success)
        val nonce = (resultSlot.captured as VenmoResult.Success).nonce
        assertEquals(venmoAccountNonce, nonce)
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.TOKENIZE_SUCCEEDED,
                expectedVaultAnalyticsParams,
                true
            )
        }
    }

    @Test
    fun `when a payment context is used and the vault call succeeds, tokenize forwards the nonce to the callback and sends tokenize succeeded analytics`() =
        runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .sendGraphQLPostSuccessfulResponse(Fixtures.VENMO_GRAPHQL_GET_PAYMENT_CONTEXT_RESPONSE)
            .build()

        every { browserSwitchResult.returnUrl } returns SUCCESS_URL
        every { merchantRepository.authorization } returns clientToken

        val venmoAccountNonce = VenmoAccountNonce.fromJSON(
            JSONObject(Fixtures.PAYMENT_METHODS_VENMO_ACCOUNT_RESPONSE))

        venmoApi = MockkVenmoApiBuilder()
            .createNonceFromPaymentContextSuccess(venmoAccountNonce)
            .vaultVenmoAccountNonceSuccess(venmoAccountNonce)
            .build()

        every { sharedPrefsWriter.getVenmoVaultOption(context) } returns true

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()
        val resultSlot = slot<VenmoResult>()
        coVerify { venmoTokenizeCallback.onVenmoResult(capture(resultSlot)) }
        assertTrue(resultSlot.captured is VenmoResult.Success)
        val nonce = (resultSlot.captured as VenmoResult.Success).nonce
        assertEquals(venmoAccountNonce, nonce)
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.TOKENIZE_SUCCEEDED,
                expectedVaultAnalyticsParams,
                true
            )
        }
    }

    @Test
    fun `when the vault call fails without a resource id in the return url, tokenize forwards the error and sends tokenize failed analytics`() =
        runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder().build()

        every { browserSwitchResult.returnUrl } returns SUCCESS_URL_WITHOUT_RESOURCE_ID
        every { merchantRepository.authorization } returns clientToken

        val error = Exception("error")
        venmoApi = MockkVenmoApiBuilder()
            .vaultVenmoAccountNonceError(error)
            .build()

        every { sharedPrefsWriter.getVenmoVaultOption(context) } returns true

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()
        val resultSlot = slot<VenmoResult>()
        coVerify { venmoTokenizeCallback.onVenmoResult(capture(resultSlot)) }
        assertTrue(resultSlot.captured is VenmoResult.Failure)
        assertEquals(error, (resultSlot.captured as VenmoResult.Failure).error)

        val analyticsSlot = slot<AnalyticsEventParams>()
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.TOKENIZE_FAILED,
                capture(analyticsSlot),
                true
            )
        }
        assertEquals(expectedVaultAnalyticsParams.appSwitchUrl, analyticsSlot.captured.appSwitchUrl)
        assertEquals(error.message, analyticsSlot.captured.errorDescription)
    }

    @Test
    fun `when braintreeClient throws a CancellationException fetching configuration, createPaymentAuthRequest does not invoke the callback`() =
    runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .configurationError(kotlin.coroutines.cancellation.CancellationException("cancelled"))
            .build()

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.createPaymentAuthRequest(
            context,
            VenmoRequest(VenmoPaymentMethodUsage.SINGLE_USE),
            venmoPaymentAuthRequestCallback
        )
        advanceUntilIdle()

        verify(exactly = 0) { venmoPaymentAuthRequestCallback.onVenmoPaymentAuthRequest(any()) }
    }

    @Test
    fun `when venmoApi throws a CancellationException, tokenize does not invoke the callback`() = runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .sendGraphQLPostSuccessfulResponse(Fixtures.VENMO_GRAPHQL_GET_PAYMENT_CONTEXT_RESPONSE)
            .build()

        every { browserSwitchResult.returnUrl } returns SUCCESS_URL

        coEvery {
            venmoApi.createNonceFromPaymentContext(any())
        } throws kotlin.coroutines.cancellation.CancellationException("cancelled")

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()

        verify(exactly = 0) { venmoTokenizeCallback.onVenmoResult(any()) }
    }

    @Test
    fun `when a payment context is used and the vault call fails, tokenize forwards the error to the callback and sends tokenize failed analytics`() =
        runTest(testDispatcher) {
        val braintreeClient = MockkBraintreeClientBuilder()
            .sendGraphQLPostSuccessfulResponse(Fixtures.VENMO_GRAPHQL_GET_PAYMENT_CONTEXT_RESPONSE)
            .build()

        every { browserSwitchResult.returnUrl } returns SUCCESS_URL
        every { merchantRepository.authorization } returns clientToken

        val venmoAccountNonce = VenmoAccountNonce.fromJSON(
            JSONObject(Fixtures.PAYMENT_METHODS_VENMO_ACCOUNT_RESPONSE))
        val error = Exception("error")

        venmoApi = MockkVenmoApiBuilder()
            .createNonceFromPaymentContextSuccess(venmoAccountNonce)
            .vaultVenmoAccountNonceError(error)
            .build()

        every { sharedPrefsWriter.getVenmoVaultOption(context) } returns true

        sut = VenmoClient(
            braintreeClient,
            apiClient,
            venmoApi,
            sharedPrefsWriter,
            analyticsParamRepository,
            merchantRepository,
            venmoRepository,
            getDefaultAppUseCase,
            getAppLinksCompatibleBrowserUseCase,
            getReturnLinkTypeUseCase,
            getReturnLinkUseCase,
            testDispatcher,
            this
        )
        sut.tokenize(paymentAuthResult, venmoTokenizeCallback)
        advanceUntilIdle()
        val resultSlot = slot<VenmoResult>()
        coVerify { venmoTokenizeCallback.onVenmoResult(capture(resultSlot)) }
        assertTrue(resultSlot.captured is VenmoResult.Failure)
        assertEquals(error, (resultSlot.captured as VenmoResult.Failure).error)

        val analyticsSlot = slot<AnalyticsEventParams>()
        verify {
            braintreeClient.sendAnalyticsEvent(
                VenmoAnalytics.TOKENIZE_FAILED,
                capture(analyticsSlot),
                true
            )
        }
        assertEquals(expectedVaultAnalyticsParams.appSwitchUrl, analyticsSlot.captured.appSwitchUrl)
        assertEquals(error.message, analyticsSlot.captured.errorDescription)
    }
}
