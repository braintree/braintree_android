package com.braintreepayments.api.americanexpress

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class AmericanExpressAnalyticsUnitTest {
    @Test
    fun `analytics constants match expected amex rewards balance event names`() {
        assertEquals(
            "amex:rewards-balance:started",
            AmericanExpressAnalytics.REWARDS_BALANCE_STARTED,
        )
        assertEquals(
            "amex:rewards-balance:failed",
            AmericanExpressAnalytics.REWARDS_BALANCE_FAILED,
        )
        assertEquals(
            "amex:rewards-balance:succeeded",
            AmericanExpressAnalytics.REWARDS_BALANCE_SUCCEEDED,
        )
    }
}
