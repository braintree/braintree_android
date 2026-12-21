package com.braintreepayments.api.uicomponents.compose

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.braintreepayments.api.uicomponents.util.CoroutineTestRule
import com.braintreepayments.api.uicomponents.util.DataStoreMock
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class PendingRequestRepositoryTest {

    @JvmField
    @RegisterExtension
    val coroutineTestRule = CoroutineTestRule()

    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var subject: PendingRequestRepository

    @BeforeEach
    fun setUp() {
        dataStore = DataStoreMock()
        subject = PendingRequestRepository(
            context = mockk(),
            moduleName = "testModule",
            dataStore = dataStore,
            dispatcher = coroutineTestRule.testDispatcher
        )
    }

    @Test
    fun `storePendingRequest stores the pending request in the DataStore`() = runTest {
        val pendingRequest = "test-pending-request"
        subject.storePendingRequest(pendingRequest)

        val storedValue = dataStore.data.first()[stringPreferencesKey("testModule_pending_request_key")]
        assertEquals(pendingRequest, storedValue)
    }

    @Test
    fun `getPendingRequest returns the stored value`() = runTest {
        val pendingRequest = "test-pending-request"
        dataStore.edit { it[stringPreferencesKey("testModule_pending_request_key")] = pendingRequest }

        val result = subject.getPendingRequest()
        assertEquals(pendingRequest, result)
    }

    @Test
    fun `getPendingRequest returns empty value when no value is stored`() = runTest {
        val result = subject.getPendingRequest()
        assertEquals("", result)
    }

    @Test
    fun `clearPendingRequest removes the stored value`() = runTest {
        dataStore.edit { it[stringPreferencesKey("testModule_pending_request_key")] = "test-pending-request" }

        subject.clearPendingRequest()

        val storedValue = dataStore.data.first()[stringPreferencesKey("testModule_pending_request_key")]
        assertNull(storedValue)
    }
}
