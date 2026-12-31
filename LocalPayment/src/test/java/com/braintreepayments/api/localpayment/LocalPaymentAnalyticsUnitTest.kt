package com.braintreepayments.api.localpayment

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class LocalPaymentAnalyticsUnitTest {
    @Test
    fun `analytics event constants match expected event name strings`() {
        assertEquals(
            "local-payment:start-payment:started",
            LocalPaymentAnalytics.PAYMENT_STARTED,
        )
        assertEquals(
            "local-payment:start-payment:succeeded",
            LocalPaymentAnalytics.PAYMENT_SUCCEEDED,
        )
        assertEquals(
            "local-payment:start-payment:failed",
            LocalPaymentAnalytics.PAYMENT_FAILED,
        )
        assertEquals(
            "local-payment:start-payment:browser-login:canceled",
            LocalPaymentAnalytics.PAYMENT_CANCELED,
        )
        assertEquals(
            "local-payment:start-payment:browser-presentation:succeeded",
            LocalPaymentAnalytics.BROWSER_SWITCH_SUCCEEDED,
        )
    }
}
