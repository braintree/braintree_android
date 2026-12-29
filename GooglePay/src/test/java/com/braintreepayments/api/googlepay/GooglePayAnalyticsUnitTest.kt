package com.braintreepayments.api.googlepay

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class GooglePayAnalyticsUnitTest {
    @Test
    fun `analytics event constants match expected event names`() {
        assertEquals(
            "google-pay:payment-request:started",
            GooglePayAnalytics.PAYMENT_REQUEST_STARTED,
        )
        assertEquals(
            "google-pay:payment-request:failed",
            GooglePayAnalytics.PAYMENT_REQUEST_FAILED,
        )
        assertEquals(
            "google-pay:payment-request:succeeded",
            GooglePayAnalytics.PAYMENT_REQUEST_SUCCEEDED,
        )
        assertEquals(
            "google-pay:tokenize:started",
            GooglePayAnalytics.TOKENIZE_STARTED,
        )
        assertEquals(
            "google-pay:tokenize:failed",
            GooglePayAnalytics.TOKENIZE_FAILED,
        )
        assertEquals(
            "google-pay:tokenize:succeeded",
            GooglePayAnalytics.TOKENIZE_SUCCEEDED,
        )
        assertEquals(
            "google-pay:payment-sheet:canceled",
            GooglePayAnalytics.PAYMENT_SHEET_CANCELED,
        )
    }
}
