package com.braintreepayments.api.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@ExtendWith(RobolectricExtension::class)
class VisaCheckoutConfigurationUnitTest {
    @Test
    fun `when json contains all fields, VisaCheckoutConfiguration is enabled with values and mapped card brands`() {
        val input =
            JSONObject()
                .put("apikey", "sample-api-key")
                .put("externalClientId", "sample-external-client-id")
                .put(
                    "supportedCardTypes",
                    JSONArray()
                        .put("American Express")
                        .put("Visa")
                        .put("Discover")
                        .put("MasterCard"),
                )
        val sut = VisaCheckoutConfiguration(input)
        assertTrue(sut.isEnabled)
        assertEquals("sample-api-key", sut.apiKey)
        assertEquals("sample-external-client-id", sut.externalClientId)
        val expectedCardBrands = listOf("AMEX", "VISA", "DISCOVER", "MASTERCARD")
        assertEquals(expectedCardBrands, sut.acceptedCardBrands)
    }

    @Test
    fun `when input json is null, VisaCheckoutConfiguration is disabled with default values`() {
        val sut = VisaCheckoutConfiguration(null)
        assertFalse(sut.isEnabled)
        assertEquals("", sut.apiKey)
        assertEquals("", sut.externalClientId)
        assertTrue(sut.acceptedCardBrands.isEmpty())
    }

    @Test
    fun `when input json is empty, VisaCheckoutConfiguration is disabled with default values`() {
        val sut = VisaCheckoutConfiguration(JSONObject())
        assertFalse(sut.isEnabled)
        assertEquals("", sut.apiKey)
        assertEquals("", sut.externalClientId)
        assertTrue(sut.acceptedCardBrands.isEmpty())
    }
}
