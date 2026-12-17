package com.braintreepayments.api.paypal

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PayPalAnalyticsUnitTest {

    @Test
    fun `PayPalAnalytics constants match expected event names`() {
        assertEquals("paypal:tokenize:started", PayPalAnalytics.TOKENIZATION_STARTED)
        assertEquals("paypal:tokenize:failed", PayPalAnalytics.TOKENIZATION_FAILED)
        assertEquals("paypal:tokenize:succeeded", PayPalAnalytics.TOKENIZATION_SUCCEEDED)
        assertEquals(
            "paypal:tokenize:browser-login:canceled",
            PayPalAnalytics.BROWSER_LOGIN_CANCELED
        )
    }
}
