package com.braintreepayments.api.shopperinsights

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@Suppress("MaxLineLength", "ktlint:standard:max-line-length")
class EligiblePaymentsApiResultUnitTest {
    @Test
    fun `when fromJson is called with venmo eligibility fields, canBeVaulted, eligibleInPayPalNetwork, and recommended are parsed and recommendedPriority defaults to 0`() {
        // Sample JSON string
        val jsonString =
            """
            {
                "eligible_methods": {
                    "venmo": {
                        "can_be_vaulted": false,
                        "eligible_in_paypal_network": true,
                        "recommended": false
                    }
                }
            }
            """.trimIndent()

        // Convert JSON string to ShopperInsightApiResult object
        val result = EligiblePaymentsApiResult.fromJson(jsonString)

        // Assertions for Venmo
        val venmo = result.eligibleMethods.venmo
        assertNotNull(venmo)
        assertFalse(venmo!!.canBeVaulted)
        assertTrue(venmo.eligibleInPayPalNetwork)
        assertFalse(venmo.recommended)
        assertEquals(0, venmo.recommendedPriority)
    }

    @Test
    fun `when fromJson is called with paypal eligibility fields, canBeVaulted, eligibleInPayPalNetwork, recommended, and recommendedPriority are parsed`() {
        // Sample JSON string
        val jsonString =
            """
            {
                "eligible_methods": {
                    "paypal": {
                        "can_be_vaulted": true,
                        "eligible_in_paypal_network": false,
                        "recommended": true,
                        "recommended_priority": 1
                    }
                }
            }
            """.trimIndent()

        // Convert JSON string to ShopperInsightApiResult object
        val result = EligiblePaymentsApiResult.fromJson(jsonString)

        // Assertions for PayPal
        val paypal = result.eligibleMethods.paypal
        assertNotNull(paypal)
        assertTrue(paypal!!.canBeVaulted)
        assertFalse(paypal.eligibleInPayPalNetwork)
        assertTrue(paypal.recommended)
        assertEquals(1, paypal.recommendedPriority)
    }
}
