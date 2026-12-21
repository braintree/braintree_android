package com.braintreepayments.api.uicomponents.compose

import com.braintreepayments.api.uicomponents.util.TestRuleExtension
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import com.braintreepayments.api.core.AnalyticsClient
import com.braintreepayments.api.core.AnalyticsEventParams
import com.braintreepayments.api.paypal.PayPalClient
import com.braintreepayments.api.paypal.PayPalLauncher
import com.braintreepayments.api.paypal.PayPalPaymentAuthCallback
import com.braintreepayments.api.paypal.PayPalPaymentAuthRequest
import com.braintreepayments.api.paypal.PayPalRequest
import com.braintreepayments.api.paypal.PayPalResult
import com.braintreepayments.api.paypal.PayPalTokenizeCallback
import com.braintreepayments.api.uicomponents.PayPalButtonColor
import com.braintreepayments.api.uicomponents.UIComponentsAnalytics
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Covers what [PayPalButton] adds on top of [PayPalButtonFlow] (which has its own tests): analytics and delegation.
 * The flow constructs its own client and launcher, so those constructors are mocked.
 */
@ExtendWith(RobolectricExtension::class)
class PayPalButtonUnitTest {

    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @JvmField
    @RegisterExtension
    val composeRuleExtension = TestRuleExtension(composeRule)

    private val analyticsClient: AnalyticsClient = mockk(relaxed = true)
    private val repository: PendingRequestRepository = mockk(relaxed = true)
    private val payPalRequest: PayPalRequest = mockk(relaxed = true)
    private val results = mutableListOf<PayPalResult>()
    private val authCallbackSlot = slot<PayPalPaymentAuthCallback>()

    @BeforeEach
    fun setUp() {
        mockkObject(AnalyticsClient.Companion)
        every { AnalyticsClient.lazyInstance } returns lazyOf(analyticsClient)
        mockkConstructor(PayPalClient::class, PayPalLauncher::class)
        every {
            anyConstructed<PayPalClient>().createPaymentAuthRequest(any(), any(), capture(authCallbackSlot))
        } returns Unit
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    private fun setContent() {
        composeRule.setContent {
            PayPalButton(
                style = PayPalButtonColor.Blue,
                payPalRequest = payPalRequest,
                authorization = "sandbox_tokenization_key",
                appLinkReturnUrl = Uri.parse("https://example.com/return"),
                deepLinkFallbackUrlScheme = "com.example.app",
                pendingRequestRepository = repository,
                paypalTokenizeCallback = PayPalTokenizeCallback { results.add(it) }
            )
        }
        composeRule.waitForIdle()
    }

    private fun click() {
        composeRule.onRoot().performClick()
        composeRule.waitForIdle()
    }

    private fun pauseAndResume() {
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()
    }

    @Test
    fun `sends presented event once with compose ui type`() {
        setContent()
        pauseAndResume()

        verify(exactly = 1) {
            analyticsClient.sendEvent(
                UIComponentsAnalytics.PAYPAL_BUTTON_PRESENTED,
                AnalyticsEventParams(uiType = UIComponentsAnalytics.UI_TYPE_COMPOSE)
            )
        }
    }

    @Test
    fun `missing registry reports failure without resolving analytics`() {
        every { AnalyticsClient.lazyInstance } returns lazy { error("Analytics must not initialize") }
        val applicationContext = composeRule.activity.applicationContext

        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides applicationContext) {
                PayPalButton(
                    style = PayPalButtonColor.Blue,
                    payPalRequest = payPalRequest,
                    authorization = "sandbox_tokenization_key",
                    appLinkReturnUrl = Uri.parse("https://example.com/return"),
                    deepLinkFallbackUrlScheme = "com.example.app",
                    pendingRequestRepository = repository,
                    paypalTokenizeCallback = PayPalTokenizeCallback { results.add(it) }
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(
            "ActivityResultRegistry is null. ActivityResultRegistry cannot be null for this flow.",
            (results.single() as PayPalResult.Failure).error.message
        )
    }

    @Test
    fun `resolves analytics after entering flow and sends presented and selected events`() {
        var flowEntered = false
        val registryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry
                get() {
                    flowEntered = true
                    return composeRule.activity.activityResultRegistry
                }
        }
        every { AnalyticsClient.lazyInstance } returns lazy {
            check(flowEntered) { "Analytics initialized before entering PayPalButtonFlow" }
            analyticsClient
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                PayPalButton(
                    style = PayPalButtonColor.Blue,
                    payPalRequest = payPalRequest,
                    authorization = "sandbox_tokenization_key",
                    appLinkReturnUrl = Uri.parse("https://example.com/return"),
                    deepLinkFallbackUrlScheme = "com.example.app",
                    pendingRequestRepository = repository,
                    paypalTokenizeCallback = PayPalTokenizeCallback { results.add(it) }
                )
            }
        }
        composeRule.waitForIdle()
        click()

        verifyOrder {
            analyticsClient.sendEvent(
                UIComponentsAnalytics.PAYPAL_BUTTON_PRESENTED,
                AnalyticsEventParams(uiType = UIComponentsAnalytics.UI_TYPE_COMPOSE)
            )
            analyticsClient.sendEvent(
                UIComponentsAnalytics.PAYPAL_BUTTON_SELECTED,
                AnalyticsEventParams(uiType = UIComponentsAnalytics.UI_TYPE_COMPOSE)
            )
        }
        verify(exactly = 1) { analyticsClient.sendEvent(UIComponentsAnalytics.PAYPAL_BUTTON_PRESENTED, any()) }
        verify(exactly = 1) { analyticsClient.sendEvent(UIComponentsAnalytics.PAYPAL_BUTTON_SELECTED, any()) }
    }

    @Test
    fun `does not send selected event before the button is clicked`() {
        setContent()

        verify(exactly = 0) {
            analyticsClient.sendEvent(UIComponentsAnalytics.PAYPAL_BUTTON_SELECTED, any())
        }
    }

    @Test
    fun `click sends selected event and creates payment auth request with the request`() {
        setContent()

        click()

        verify(exactly = 1) {
            analyticsClient.sendEvent(
                UIComponentsAnalytics.PAYPAL_BUTTON_SELECTED,
                AnalyticsEventParams(uiType = UIComponentsAnalytics.UI_TYPE_COMPOSE)
            )
        }
        verify { anyConstructed<PayPalClient>().createPaymentAuthRequest(any(), payPalRequest, any()) }
    }

    @Test
    fun `payment auth request Failure is forwarded to the tokenize callback`() {
        setContent()
        click()
        val error = Exception("auth request failed")
        val failure = mockk<PayPalPaymentAuthRequest.Failure>(relaxed = true)
        every { failure.error } returns error

        authCallbackSlot.captured.onPayPalPaymentAuthRequest(failure)
        composeRule.waitForIdle()

        assertEquals(error, (results.single() as PayPalResult.Failure).error)
    }

    @Test
    fun `no result is reported until the flow completes`() {
        setContent()
        click()

        assertTrue(results.isEmpty())
    }
}
