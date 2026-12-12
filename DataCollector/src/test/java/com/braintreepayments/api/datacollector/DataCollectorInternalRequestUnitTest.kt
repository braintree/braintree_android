package com.braintreepayments.api.datacollector

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class DataCollectorInternalRequestUnitTest {
    @Test
    fun `when clientMetadataId is set with a value longer than 32 characters, it is trimmed to 32 characters`() {
        val request = DataCollectorInternalRequest(true)
        request.clientMetadataId = "pairing-id-pairing-id-pairing-idXXX"

        assertEquals("pairing-id-pairing-id-pairing-id", request.clientMetadataId)
        assertEquals(32, request.clientMetadataId!!.length)
    }
}
