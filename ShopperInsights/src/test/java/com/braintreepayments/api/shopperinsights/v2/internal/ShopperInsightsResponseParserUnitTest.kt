package com.braintreepayments.api.shopperinsights.v2.internal

import com.braintreepayments.api.core.BraintreeException
import org.json.JSONException
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ShopperInsightsResponseParserUnitTest {
    private val responseParser = ShopperInsightsResponseParser()

    @Test
    fun `parseSessionId returns sessionId when response is valid`() {
        val responseBody =
            """
            {
                "data": {
                    "createCustomerSession": {
                        "sessionId": "test-session-id"
                    }
                }
            }
            """.trimIndent()

        val sessionId = responseParser.parseSessionId(responseBody, "createCustomerSession")
        assertEquals("test-session-id", sessionId)
    }

    @Test
    fun `parseSessionId throws JSONException when response is missing sessionId`() {
        val responseBody =
            """
            {
                "data": {
                    "createCustomerSession": {}
                }
            }
            """.trimIndent()

        assertFailsWith<JSONException> {
            responseParser.parseSessionId(responseBody, "createCustomerSession")
        }
    }

    @Test
    fun `parseSessionId throws JSONException when response is missing data`() {
        val responseBody =
            """
            {
                "invalidKey": {}
            }
            """.trimIndent()

        assertFailsWith<JSONException> {
            responseParser.parseSessionId(responseBody, "createCustomerSession")
        }
    }

    @Test
    fun `parseSessionId throws JSONException when response is malformed`() {
        val responseBody = "invalid-json"

        assertFailsWith<JSONException> {
            responseParser.parseSessionId(responseBody, "createCustomerSession")
        }
    }

    @Test
    fun `parseSessionId throws BraintreeException with GQL error message when response contains errors`() {
        val responseBody =
            """
            {
                "errors": [
                    {
                        "message": "Unauthorized"
                    }
                ]
            }
            """.trimIndent()

        val exception =
            assertFailsWith<BraintreeException> {
                responseParser.parseSessionId(responseBody, "createCustomerSession")
            }
        assertEquals("Unauthorized", exception.message)
    }

    @Test
    fun `parseSessionId throws BraintreeException when errors array is present with no data`() {
        val responseBody =
            """
            {
                "data": null,
                "errors": [
                    {
                        "message": "Unauthorized"
                    }
                ]
            }
            """.trimIndent()

        val exception =
            assertFailsWith<BraintreeException> {
                responseParser.parseSessionId(responseBody, "createCustomerSession")
            }
        assertEquals("Unauthorized", exception.message)
    }

    @Test
    fun `parseSessionId throws BraintreeException with first error message when errors array has multiple errors`() {
        val responseBody =
            """
            {
                "errors": [
                    {
                        "message": "Unauthorized"
                    },
                    {
                        "message": "Something else went wrong"
                    }
                ]
            }
            """.trimIndent()

        val exception =
            assertFailsWith<BraintreeException> {
                responseParser.parseSessionId(responseBody, "createCustomerSession")
            }
        assertEquals("Unauthorized", exception.message)
    }
}
