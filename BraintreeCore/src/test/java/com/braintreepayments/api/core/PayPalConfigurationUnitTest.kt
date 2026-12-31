package com.braintreepayments.api.core

import org.json.JSONException
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@ExtendWith(RobolectricExtension::class)
class PayPalConfigurationUnitTest {
    @Test
    @Throws(JSONException::class)
    fun `when json contains all fields, PayPalConfiguration parses all values`() {
        val input =
            JSONObject()
                .put("displayName", "sample display name")
                .put("clientId", "sample-client-id")
                .put("privacyUrl", "https://example.com/privacy_url")
                .put("userAgreementUrl", "https://example.com/user_agreement_url")
                .put("directBaseUrl", "https://example.com/direct_base_url")
                .put("environment", "live")
                .put("touchDisabled", true)
                .put("currencyIsoCode", "USD")

        val sut = PayPalConfiguration(input)
        assertEquals("sample display name", sut.displayName)
        assertEquals("sample-client-id", sut.clientId)
        assertEquals("https://example.com/privacy_url", sut.privacyUrl)
        assertEquals("https://example.com/user_agreement_url", sut.userAgreementUrl)
        assertEquals("https://example.com/direct_base_url/v1/", sut.directBaseUrl)
        assertEquals("live", sut.environment)
        assertEquals("USD", sut.currencyIsoCode)
        assertTrue(sut.isTouchDisabled)
    }

    @Test
    fun `when input json is null, PayPalConfiguration has null fields and touch disabled is true`() {
        val sut = PayPalConfiguration(null)
        assertNull(sut.displayName)
        assertNull(sut.clientId)
        assertNull(sut.privacyUrl)
        assertNull(sut.userAgreementUrl)
        assertNull(sut.directBaseUrl)
        assertNull(sut.environment)
        assertTrue(sut.isTouchDisabled)
    }

    @Test
    fun `when input json is empty, PayPalConfiguration has null fields and touch disabled is true`() {
        val sut = PayPalConfiguration(JSONObject())
        assertNull(sut.displayName)
        assertNull(sut.clientId)
        assertNull(sut.privacyUrl)
        assertNull(sut.userAgreementUrl)
        assertNull(sut.directBaseUrl)
        assertNull(sut.environment)
        assertTrue(sut.isTouchDisabled)
    }
}
