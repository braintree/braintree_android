package com.braintreepayments.api.uicomponents.compose

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.braintreepayments.api.paypal.PayPalCheckoutRequest
import com.braintreepayments.api.paypal.PayPalResult
import com.braintreepayments.api.testutils.Fixtures
import com.braintreepayments.api.uicomponents.PayPalButtonColor
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PayPalButtonTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun payPalButton_rendersAndIsEnabled() {
        val results = mutableListOf<PayPalResult>()

        composeRule.setContent {
            PayPalButton(
                style = PayPalButtonColor.Blue,
                payPalRequest = PayPalCheckoutRequest("10.00", true),
                authorization = Fixtures.TOKENIZATION_KEY,
                appLinkReturnUrl = Uri.parse("https://example.com/return"),
                deepLinkFallbackUrlScheme = "com.braintreepayments.demo",
                paypalTokenizeCallback = { results.add(it) }
            )
        }

        composeRule.onNodeWithContentDescription("PayPal")
            .assertIsDisplayed()
            .assertIsEnabled()
        composeRule.runOnIdle { assertTrue(results.isEmpty()) }
    }
}
