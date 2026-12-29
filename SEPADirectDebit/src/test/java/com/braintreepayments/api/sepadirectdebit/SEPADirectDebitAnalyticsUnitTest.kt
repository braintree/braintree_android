package com.braintreepayments.api.sepadirectdebit

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class SEPADirectDebitAnalyticsUnitTest {
    @Test
    fun `analytics event constants have expected event name values`() {
        assertEquals(
            "sepa:tokenize:started",
            SEPADirectDebitAnalytics.TOKENIZE_STARTED,
        )
        assertEquals(
            "sepa:tokenize:succeeded",
            SEPADirectDebitAnalytics.TOKENIZE_SUCCEEDED,
        )
        assertEquals("sepa:tokenize:failed", SEPADirectDebitAnalytics.TOKENIZE_FAILED)
        assertEquals(
            "sepa:tokenize:challenge:canceled",
            SEPADirectDebitAnalytics.CHALLENGE_CANCELED,
        )
        assertEquals(
            "sepa:tokenize:create-mandate:challenge-required",
            SEPADirectDebitAnalytics.CREATE_MANDATE_CHALLENGE_REQUIRED,
        )
        assertEquals(
            "sepa:tokenize:create-mandate:succeeded",
            SEPADirectDebitAnalytics.CREATE_MANDATE_SUCCEEDED,
        )
        assertEquals(
            "sepa:tokenize:create-mandate:failed",
            SEPADirectDebitAnalytics.CREATE_MANDATE_FAILED,
        )
        assertEquals(
            "sepa:tokenize:challenge:succeeded",
            SEPADirectDebitAnalytics.CHALLENGE_SUCCEEDED,
        )
        assertEquals(
            "sepa:tokenize:challenge:failed",
            SEPADirectDebitAnalytics.CHALLENGE_FAILED,
        )
    }
}
