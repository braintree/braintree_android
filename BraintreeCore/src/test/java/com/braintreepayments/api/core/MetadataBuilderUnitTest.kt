package com.braintreepayments.api.core

import org.json.JSONException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertEquals

@ExtendWith(RobolectricExtension::class)
class MetadataBuilderUnitTest {
    @Test
    @Throws(JSONException::class)
    fun `build assembles integration, platform, version, sessionId and source into json`() {
        val json =
            MetadataBuilder()
                .integration(IntegrationType.CUSTOM)
                .version()
                .sessionId("session-id")
                .source("form")
                .build()
        assertEquals("custom", json.getString("integration"))
        assertEquals("android", json.getString("platform"))
        assertEquals(BuildConfig.VERSION_NAME, json.getString("version"))
        assertEquals("session-id", json.getString("sessionId"))
        assertEquals("form", json.getString("source"))
    }
}
