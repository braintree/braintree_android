package com.braintreepayments.api.core.usecase

import androidx.core.net.toUri
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.Test
import kotlin.test.assertEquals

@ExtendWith(RobolectricExtension::class)
class GetAppLinksCompatibleBrowserUseCaseUnitTest {

    private val getDefaultAppUseCase: GetDefaultAppUseCase = mockk(relaxed = true)

    internal lateinit var sut: GetAppLinksCompatibleBrowserUseCase
    private val sampleUri = "https://example.com".toUri()

    @BeforeEach
    fun setUp() {
        sut = GetAppLinksCompatibleBrowserUseCase(getDefaultAppUseCase)
    }

    @Test
    fun `when invoke is called with Chrome as default browser, returns true`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.android.chrome"

        val result = sut(sampleUri)

        assertEquals(true, result)
    }

    @Test
    fun `when invoke is called with Chrome canary as default browser, returns true`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.android.chrome.canary"

        val result = sut(sampleUri)

        assertEquals(true, result)
    }

    @Test
    fun `when invoke is called with incomplete appId of Chrome as default browser, returns false`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.android"

        val result = sut(sampleUri)

        assertEquals(false, result)
    }

    @Test
    fun `when invoke is called with Brave as default browser, returns true`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.brave.browser"

        val result = sut(sampleUri)

        assertEquals(true, result)
    }

    @Test
    fun `when invoke is called with Samsung Browser as default browser, returns true`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.sec.android.app.sbrowser"

        val result = sut(sampleUri)

        assertEquals(true, result)
    }

    @Test
    fun `when invoke is called with Firefox as default browser, returns true`() {
        every { getDefaultAppUseCase(sampleUri) } returns "org.mozilla.firefox"

        val result = sut(sampleUri)

        assertEquals(true, result)
    }

    @Test
    fun `when invoke is called with Microsoft Edge as default browser, returns true`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.microsoft.emmx"

        val result = sut(sampleUri)

        assertEquals(true, result)
    }

    @Test
    fun `when invoke is called with Mi Browser as default browser, returns false`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.mi.globalbrowser"

        val result = sut(sampleUri)

        assertEquals(false, result)
    }

    @Test
    fun `when invoke is called with UC Browser as default browser, returns false`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.UCMobile.intl"

        val result = sut(sampleUri)

        assertEquals(false, result)
    }

    @Test
    fun `when invoke is called with DuckDuckGo as default browser, returns false`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.duckduckgo.mobile.android"

        val result = sut(sampleUri)

        assertEquals(false, result)
    }

    @Test
    fun `when invoke is called with Opera as default browser, returns false`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.opera.browser"

        val result = sut(sampleUri)

        assertEquals(false, result)
    }

    @Test
    fun `when invoke is called with Opera GX as default browser, returns false`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.opera.gx"

        val result = sut(sampleUri)

        assertEquals(false, result)
    }

    @Test
    fun `when invoke is called with Opera Mini as default browser, returns false`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.opera.mini.native"

        val result = sut(sampleUri)

        assertEquals(false, result)
    }

    @Test
    fun `when invoke is called with Yandex Browser as default browser, returns false`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.yandex.browser"

        val result = sut(sampleUri)

        assertEquals(false, result)
    }

    @Test
    fun `when invoke is called with unknown browser as default browser, returns false`() {
        every { getDefaultAppUseCase(sampleUri) } returns "com.unknown.browser"

        val result = sut(sampleUri)

        assertEquals(false, result)
    }

    @Test
    fun `when invoke is called and default browser is null, returns false`() {
        every { getDefaultAppUseCase(sampleUri) } returns null

        val result = sut(sampleUri)

        assertEquals(false, result)
    }
}
