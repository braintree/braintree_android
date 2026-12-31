package com.braintreepayments.api.core

import com.braintreepayments.api.core.Configuration.Companion.fromJson
import com.braintreepayments.api.sharedutils.BraintreeSharedPreferences
import com.braintreepayments.api.testutils.Fixtures
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNull

@ExtendWith(RobolectricExtension::class)
class ConfigurationCacheUnitTest {
    private var braintreeSharedPreferences: BraintreeSharedPreferences = mockk(relaxed = true)

    @Test
    fun `when saveConfiguration is called, configuration is saved to shared preferences`() {
        val configuration = fromJson(Fixtures.CONFIGURATION_WITHOUT_ACCESS_TOKEN)
        val sut = ConfigurationCache(braintreeSharedPreferences)
        sut.saveConfiguration(configuration, "cacheKey", 123L)
        verify {
            braintreeSharedPreferences.putStringAndLong(
                "cacheKey",
                configuration.toJson(),
                "cacheKey_timestamp",
                123L,
            )
        }
    }

    @Test
    fun `when cache entry has not expired, getConfiguration returns the cached configuration`() {
        val configuration = fromJson(Fixtures.CONFIGURATION_WITHOUT_ACCESS_TOKEN)
        every { braintreeSharedPreferences.containsKey("cacheKey_timestamp") } returns true
        every { braintreeSharedPreferences.getLong("cacheKey_timestamp") } returns 0L
        every { braintreeSharedPreferences.getString("cacheKey", "") } returns configuration.toJson()

        val sut = ConfigurationCache(braintreeSharedPreferences)
        sut.saveConfiguration(configuration, "cacheKey", 0)

        assertEquals(
            configuration.toJson(),
            sut.getConfiguration("cacheKey", TimeUnit.MINUTES.toMillis(5) - 1),
        )
    }

    @Test
    fun `when cache entry has expired, getConfiguration returns null`() {
        val configuration = fromJson(Fixtures.CONFIGURATION_WITHOUT_ACCESS_TOKEN)
        every { braintreeSharedPreferences.containsKey("cacheKey_timestamp") } returns true
        every { braintreeSharedPreferences.getLong("cacheKey_timestamp") } returns TimeUnit.MINUTES.toMillis(5)
        every { braintreeSharedPreferences.getString("cacheKey", "") } returns configuration.toJson()

        val sut = ConfigurationCache(braintreeSharedPreferences)
        sut.saveConfiguration(configuration, "cacheKey", 0)

        assertNull(sut.getConfiguration("cacheKey", TimeUnit.MINUTES.toMillis(20)))
    }
}
