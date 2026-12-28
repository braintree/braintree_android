package com.braintreepayments.api.venmo

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import com.braintreepayments.api.BrowserSwitchClient
import com.braintreepayments.api.BrowserSwitchException
import com.braintreepayments.api.BrowserSwitchFinalResult
import com.braintreepayments.api.BrowserSwitchOptions
import com.braintreepayments.api.BrowserSwitchStartResult
import com.braintreepayments.api.core.AnalyticsClient
import com.braintreepayments.api.core.AnalyticsEventParams
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

@ExtendWith(RobolectricExtension::class)
class VenmoLauncherUnitTest {
    private val browserSwitchClient: BrowserSwitchClient = mockk(relaxed = true)
    private val venmoRepository: VenmoRepository = mockk(relaxed = true)
    private val analyticsClient: AnalyticsClient = mockk(relaxed = true)
    private val activity: ComponentActivity = mockk(relaxed = true)
    private val paymentAuthRequestParams: VenmoPaymentAuthRequestParams = mockk(relaxed = true)
    private val intent: Intent = mockk(relaxed = true)
    private val pendingRequestString = "pending_request_string"
    private val options: BrowserSwitchOptions = mockk(relaxed = true)

    private lateinit var sut: VenmoLauncher

    private val appSwitchUrl = Uri.parse("http://example.com")
    private val launchContextId = "launch-context-id"
    private val returnContextId = "return-context-id"

    @BeforeEach
    fun setup() {
        every { paymentAuthRequestParams.browserSwitchOptions } returns options
        every { venmoRepository.venmoUrl } returns appSwitchUrl
        every { options.url } returns Uri.parse("https://venmo.com/go/checkout?resource_id=$launchContextId")
        every { intent.data } returns Uri.parse("https://example.com/success?resource_id=$returnContextId")

        sut = VenmoLauncher(browserSwitchClient, venmoRepository, lazy { analyticsClient })
    }

    @Test
    fun `when launch is invoked, app switch started analytics event is sent`() {
        sut.launch(activity, VenmoPaymentAuthRequest.ReadyToLaunch(paymentAuthRequestParams))

        verify {
            analyticsClient.sendEvent(
                eventName = VenmoAnalytics.APP_SWITCH_STARTED,
                analyticsEventParams = AnalyticsEventParams(
                    contextId = launchContextId,
                    appSwitchUrl = appSwitchUrl.toString()
                )
            )
        }
    }

    @Test
    fun `when launch succeeds, it returns a started pending request`() {
        val startedPendingRequest = BrowserSwitchStartResult.Started(pendingRequestString)
        every { browserSwitchClient.start(activity, options, true) } returns startedPendingRequest

        val pendingRequest = sut.launch(activity, VenmoPaymentAuthRequest.ReadyToLaunch(paymentAuthRequestParams))

        assertTrue(pendingRequest is VenmoPendingRequest.Started)
        assertEquals(
            startedPendingRequest.pendingRequest,
            (pendingRequest as VenmoPendingRequest.Started).pendingRequestString
        )
    }

    @Test
    fun `when launch is called and Started is returned, app switch succeeded analytics event is sent`() {
        val startedPendingRequest = BrowserSwitchStartResult.Started(pendingRequestString)
        every { browserSwitchClient.start(activity, options, true) } returns startedPendingRequest

        sut.launch(activity, VenmoPaymentAuthRequest.ReadyToLaunch(paymentAuthRequestParams))

        verify {
            analyticsClient.sendEvent(
                eventName = VenmoAnalytics.APP_SWITCH_SUCCEEDED,
                analyticsEventParams = AnalyticsEventParams(
                    contextId = launchContextId,
                    appSwitchUrl = appSwitchUrl.toString()
                )
            )
        }
    }

    @Test
    fun `when browser switch start fails, launch returns a pending request failure`() {
        every { paymentAuthRequestParams.browserSwitchOptions } returns options
        val exception = BrowserSwitchException("error")
        every { browserSwitchClient.start(eq(activity), eq(options), eq(true)) } returns
            BrowserSwitchStartResult.Failure(exception)

        val pendingRequest =
            sut.launch(activity, VenmoPaymentAuthRequest.ReadyToLaunch(paymentAuthRequestParams))

        assertTrue(pendingRequest is VenmoPendingRequest.Failure)
        assertSame(exception, (pendingRequest as VenmoPendingRequest.Failure).error)
    }

    @Test
    fun `when launch is called and Failure is returned, app switch failed analytics event is sent`() {
        every { paymentAuthRequestParams.browserSwitchOptions } returns options
        every { browserSwitchClient.start(eq(activity), eq(options), eq(true)) } returns
            BrowserSwitchStartResult.Failure(BrowserSwitchException("error"))

        sut.launch(activity, VenmoPaymentAuthRequest.ReadyToLaunch(paymentAuthRequestParams))

        verify {
            analyticsClient.sendEvent(
                eventName = VenmoAnalytics.APP_SWITCH_FAILED,
                analyticsEventParams = AnalyticsEventParams(
                    contextId = launchContextId,
                    appSwitchUrl = appSwitchUrl.toString()
                )
            )
        }
    }

    @Test
    fun `when the device cannot perform a browser switch, launch returns a pending request failure`() {
        every { paymentAuthRequestParams.browserSwitchOptions } returns options
        val exception = BrowserSwitchException("browser switch error")
        every {
            browserSwitchClient.assertCanPerformBrowserSwitch(
                eq(activity),
                eq(options)
            )
        } throws exception

        val pendingRequest =
            sut.launch(activity, VenmoPaymentAuthRequest.ReadyToLaunch(paymentAuthRequestParams))

        assertTrue(pendingRequest is VenmoPendingRequest.Failure)
        assertEquals(
            "AndroidManifest.xml is incorrectly configured or another app " +
                "defines the same browser switch url as this app. See " +
                "https://developer.paypal.com/braintree/docs/guides/client-sdk/setup/" +
                "android/v4#browser-switch-setup " +
                "for the correct configuration: browser switch error",
            (pendingRequest as VenmoPendingRequest.Failure).error.message
        )
    }

    @Test
    @Throws(BrowserSwitchException::class)
    fun `when launch is called with a manifest error, app switch failed analytics event is sent`() {
        every { paymentAuthRequestParams.browserSwitchOptions } returns options
        every { browserSwitchClient.assertCanPerformBrowserSwitch(eq(activity), eq(options)) } throws
            BrowserSwitchException("browser switch error")

        sut.launch(activity, VenmoPaymentAuthRequest.ReadyToLaunch(paymentAuthRequestParams))

        verify {
            analyticsClient.sendEvent(
                eventName = VenmoAnalytics.APP_SWITCH_FAILED,
                analyticsEventParams = AnalyticsEventParams(
                    contextId = launchContextId,
                    appSwitchUrl = appSwitchUrl.toString()
                )
            )
        }
    }

    @Test
    fun `when handleReturnToApp is invoked, app switch started analytics event is sent`() {
        sut.handleReturnToApp(VenmoPendingRequest.Started(pendingRequestString), intent)

        verify {
            analyticsClient.sendEvent(
                eventName = VenmoAnalytics.HANDLE_RETURN_STARTED,
                analyticsEventParams = AnalyticsEventParams(
                    contextId = returnContextId,
                    appSwitchUrl = appSwitchUrl.toString()
                )
            )
        }
    }

    @Test
    fun `when a browser switch result exists, handleReturnToApp returns a success result`() {
        val browserSwitchFinalResult = mockk<BrowserSwitchFinalResult.Success>()
        every {
            browserSwitchClient.completeRequest(
                intent,
                pendingRequestString
            )
        } returns browserSwitchFinalResult

        val paymentAuthResult = sut.handleReturnToApp(
            VenmoPendingRequest.Started(pendingRequestString), intent
        )

        assertTrue(paymentAuthResult is VenmoPaymentAuthResult.Success)
        assertSame(
            browserSwitchFinalResult,
            (paymentAuthResult as VenmoPaymentAuthResult.Success).browserSwitchSuccess
        )
    }

    @Test
    fun `when handleReturnToApp is called with Success, handle return succeeded analytics event is sent`() {
        every { browserSwitchClient.completeRequest(intent, pendingRequestString) } returns
            mockk<BrowserSwitchFinalResult.Success>()

        sut.handleReturnToApp(VenmoPendingRequest.Started(pendingRequestString), intent)

        verify {
            analyticsClient.sendEvent(
                eventName = VenmoAnalytics.HANDLE_RETURN_SUCCEEDED,
                analyticsEventParams = AnalyticsEventParams(
                    contextId = returnContextId,
                    appSwitchUrl = appSwitchUrl.toString()
                )
            )
        }
    }

    @Test
    fun `when no browser switch result exists, handleReturnToApp returns NoResult`() {
        every {
            browserSwitchClient.completeRequest(
                intent,
                pendingRequestString
            )
        } returns BrowserSwitchFinalResult.NoResult

        val paymentAuthResult = sut.handleReturnToApp(
            VenmoPendingRequest.Started(pendingRequestString),
            intent
        )

        assertTrue(paymentAuthResult is VenmoPaymentAuthResult.NoResult)
    }

    @Test
    fun `when handleReturnToApp is called without a result, handle return no result analytics event is sent`() {
        every { browserSwitchClient.completeRequest(intent, pendingRequestString) } returns
            BrowserSwitchFinalResult.NoResult

        sut.handleReturnToApp(VenmoPendingRequest.Started(pendingRequestString), intent)

        verify {
            analyticsClient.sendEvent(
                eventName = VenmoAnalytics.HANDLE_RETURN_NO_RESULT,
                analyticsEventParams = AnalyticsEventParams(
                    contextId = returnContextId,
                    appSwitchUrl = appSwitchUrl.toString()
                )
            )
        }
    }

    @Test
    fun `when handleReturnToApp is called with a failure, handle return failed analytics event is sent`() {
        every { browserSwitchClient.completeRequest(intent, pendingRequestString) } returns
            mockk<BrowserSwitchFinalResult.Failure>(relaxed = true)

        sut.handleReturnToApp(VenmoPendingRequest.Started(pendingRequestString), intent)

        verify {
            analyticsClient.sendEvent(
                eventName = VenmoAnalytics.HANDLE_RETURN_FAILED,
                analyticsEventParams = AnalyticsEventParams(
                    contextId = returnContextId,
                    appSwitchUrl = appSwitchUrl.toString()
                )
            )
        }
    }

    @Test
    fun `when return url has no resource_id, contextId falls back to the venmo url`() {
        val venmoUrl = Uri.parse("https://venmo.com/go/checkout?resource_id=$launchContextId")
        every { venmoRepository.venmoUrl } returns venmoUrl
        every { intent.data } returns Uri.parse("https://example.com/cancel")

        sut.handleReturnToApp(VenmoPendingRequest.Started(pendingRequestString), intent)

        verify {
            analyticsClient.sendEvent(
                eventName = VenmoAnalytics.HANDLE_RETURN_STARTED,
                analyticsEventParams = AnalyticsEventParams(
                    contextId = launchContextId,
                    appSwitchUrl = venmoUrl.toString()
                )
            )
        }
    }

    @Test
    fun `when return url is malformed, contextId falls back to the venmo url`() {
        val venmoUrl = Uri.parse("https://venmo.com/go/checkout?resource_id=$launchContextId")
        every { venmoRepository.venmoUrl } returns venmoUrl
        every { intent.data } returns
            Uri.parse("com.example.braintree://x-callback-url/vzero/auth/venmo/success&resource_id=$returnContextId")

        sut.handleReturnToApp(VenmoPendingRequest.Started(pendingRequestString), intent)

        verify {
            analyticsClient.sendEvent(
                eventName = VenmoAnalytics.HANDLE_RETURN_STARTED,
                analyticsEventParams = AnalyticsEventParams(
                    contextId = launchContextId,
                    appSwitchUrl = venmoUrl.toString()
                )
            )
        }
    }

    @Test
    fun `when no url has a resource_id, handle return events have no contextId`() {
        every { intent.data } returns Uri.parse("https://example.com/cancel")

        sut.handleReturnToApp(VenmoPendingRequest.Started(pendingRequestString), intent)

        verify {
            analyticsClient.sendEvent(
                eventName = VenmoAnalytics.HANDLE_RETURN_STARTED,
                analyticsEventParams = AnalyticsEventParams(appSwitchUrl = appSwitchUrl.toString())
            )
        }
    }

    @Test
    fun `showVenmoInGooglePlayStore starts an activity for the venmo play store url`() {
        val activity: ComponentActivity = mockk(relaxed = true)
        val intentSlot = slot<Intent>()

        sut.showVenmoInGooglePlayStore(activity)

        verify { activity.startActivity(capture(intentSlot)) }
        assertEquals(
            intentSlot.captured.data.toString(),
            "https://play.google.com/store/apps/details?id=com.venmo"
        )
    }
}
