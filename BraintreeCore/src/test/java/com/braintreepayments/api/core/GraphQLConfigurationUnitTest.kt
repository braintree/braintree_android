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
class GraphQLConfigurationUnitTest {
    @Test
    fun `when json contains url and features, GraphQLConfiguration is enabled with feature and url parsed`() {
        val input =
            JSONObject()
                .put("url", "https://example.com/graphql")
                .put(
                    "features",
                    JSONArray()
                        .put("tokenize_credit_cards"),
                )
        val sut = GraphQLConfiguration(input)
        assertTrue(sut.isEnabled)
        assertTrue(sut.isFeatureEnabled(GraphQLConstants.Features.TOKENIZE_CREDIT_CARDS))
        assertEquals("https://example.com/graphql", sut.url)
    }

    @Test
    fun `when input json is null, GraphQLConfiguration is disabled with default values`() {
        val sut = GraphQLConfiguration(null)
        assertFalse(sut.isEnabled)
        assertFalse(sut.isFeatureEnabled(GraphQLConstants.Features.TOKENIZE_CREDIT_CARDS))
        assertEquals("", sut.url)
    }

    @Test
    fun `when input json is empty, GraphQLConfiguration is disabled with default values`() {
        val sut = GraphQLConfiguration(JSONObject())
        assertFalse(sut.isEnabled)
        assertFalse(sut.isFeatureEnabled(GraphQLConstants.Features.TOKENIZE_CREDIT_CARDS))
        assertEquals("", sut.url)
    }
}
