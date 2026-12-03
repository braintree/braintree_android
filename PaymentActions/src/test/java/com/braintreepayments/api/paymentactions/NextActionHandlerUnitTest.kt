package com.braintreepayments.api.paymentactions

import com.braintreepayments.api.core.AnalyticsEventParams
import com.braintreepayments.api.core.BraintreeClient
import com.braintreepayments.api.core.BraintreeException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NextActionHandlerUnitTest {

    private val testDispatcher = StandardTestDispatcher()
    private val service = mockk<PaymentActionsService>()
    private val threeDSecureProvider = mockk<ThreeDSecureProvider>()
    private val braintreeClient = mockk<BraintreeClient>()
    private val sut = NextActionHandler(service, threeDSecureProvider, braintreeClient)

    /** Names of every analytics event sent, in order. */
    private val sentEvents = mutableListOf<String>()

    init {
        every { braintreeClient.sendAnalyticsEvent(capture(sentEvents), any(), any()) } just runs
    }

    private fun success(
        status: PaymentActionStatus,
        version: Int? = null,
        nextAction: NextAction? = null,
    ) = PaymentActionServiceResult.Success(
        PaymentAction(id = "pa123", status = status, version = version, nextAction = nextAction)
    )

    /** Runs [NextActionHandler.handle] with a single fetch that returns [status]. */
    private suspend fun handleFetched(status: PaymentActionStatus): PaymentActionResult {
        coEvery { service.getPaymentAction() } returns success(status)
        return sut.handle()
    }

    @Test
    fun `handle with REQUIRES_PAYMENT_METHOD returns PaymentMethodRequired`() = runTest(testDispatcher) {
        val result = handleFetched(PaymentActionStatus.REQUIRES_PAYMENT_METHOD)

        assertEquals("pa123", assertIs<PaymentActionResult.PaymentMethodRequired>(result).id)
    }

    @Test
    fun `handle with READY_FOR_CONFIRMATION returns ServerActionRequired CONFIRM`() = runTest(testDispatcher) {
        val result = handleFetched(PaymentActionStatus.READY_FOR_CONFIRMATION)

        val outcome = assertIs<PaymentActionResult.ServerActionRequired>(result)
        assertEquals("pa123", outcome.id)
        assertEquals(ServerAction.CONFIRM, outcome.serverAction)
    }

    @Test
    fun `handle with REQUIRES_CAPTURE returns ServerActionRequired CAPTURE`() = runTest(testDispatcher) {
        val result = handleFetched(PaymentActionStatus.REQUIRES_CAPTURE)

        val outcome = assertIs<PaymentActionResult.ServerActionRequired>(result)
        assertEquals("pa123", outcome.id)
        assertEquals(ServerAction.CAPTURE, outcome.serverAction)
    }

    @Test
    fun `handle with SUCCEEDED returns Completed`() = runTest(testDispatcher) {
        val result = handleFetched(PaymentActionStatus.SUCCEEDED)

        assertEquals("pa123", assertIs<PaymentActionResult.Completed>(result).id)
    }

    @Test
    fun `handle with CANCELLED returns Canceled`() = runTest(testDispatcher) {
        val result = handleFetched(PaymentActionStatus.CANCELLED)

        assertEquals("pa123", assertIs<PaymentActionResult.Canceled>(result).id)
    }

    @Test
    fun `handle with EXPIRED returns Expired`() = runTest(testDispatcher) {
        val result = handleFetched(PaymentActionStatus.EXPIRED)

        assertEquals("pa123", assertIs<PaymentActionResult.Expired>(result).id)
    }

    @Test
    fun `handle with UNKNOWN returns Unrecognized`() = runTest(testDispatcher) {
        val result = handleFetched(PaymentActionStatus.UNKNOWN)

        assertEquals("pa123", assertIs<PaymentActionResult.Unrecognized>(result).id)
    }

    @Test
    fun `handle with a non-PROCESSING status stops after one fetch without delaying`() = runTest(testDispatcher) {
        val nonProcessingStatuses = PaymentActionStatus.entries - PaymentActionStatus.PROCESSING
        nonProcessingStatuses.forEach { status ->
            val service = mockk<PaymentActionsService>()
            coEvery { service.getPaymentAction() } returns success(status)

            NextActionHandler(service, threeDSecureProvider, braintreeClient).handle()

            coVerify(exactly = 1) { service.getPaymentAction() }
        }
        assertEquals(0, currentTime)
    }

    @Test
    fun `handle with a passed-in non-PROCESSING result maps it without fetching`() = runTest(testDispatcher) {
        val result = sut.handle(success(PaymentActionStatus.SUCCEEDED))

        assertEquals("pa123", assertIs<PaymentActionResult.Completed>(result).id)
        coVerify(exactly = 0) { service.getPaymentAction() }
    }

    @Test
    fun `handle with a passed-in Failure returns it without fetching`() = runTest(testDispatcher) {
        val error = IOException("Network error")

        val result = sut.handle(PaymentActionServiceResult.Failure(error))

        assertSame(error, assertIs<PaymentActionResult.Failure>(result).error)
        coVerify(exactly = 0) { service.getPaymentAction() }
    }

    @Test
    fun `handle with a passed-in PROCESSING result fetches until the Payment Action resolves`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns success(PaymentActionStatus.SUCCEEDED)

            val result = sut.handle(success(PaymentActionStatus.PROCESSING))

            assertIs<PaymentActionResult.Completed>(result)
            coVerify(exactly = 1) { service.getPaymentAction() }
            assertEquals(NextActionHandler.PROCESSING_RETRY_DELAY.inWholeMilliseconds, currentTime)
        }

    @Test
    fun `handle with a passed-in PROCESSING result counts it as the first attempt`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returns success(PaymentActionStatus.PROCESSING)

        val result = sut.handle(success(PaymentActionStatus.PROCESSING))

        assertIs<PaymentActionResult.Processing>(result)
        coVerify(exactly = NextActionHandler.MAX_PROCESSING_ATTEMPTS - 1) { service.getPaymentAction() }
    }

    @Test
    fun `handle detects a version decrease between the passed-in result and the first fetch`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns success(PaymentActionStatus.SUCCEEDED, version = 1)

            val result = sut.handle(success(PaymentActionStatus.PROCESSING, version = 2))

            val error = assertIs<BraintreeException>(assertIs<PaymentActionResult.Failure>(result).error)
            assertEquals(NextActionHandler.VERSION_ANOMALY_MESSAGE, error.message)
        }

    // endregion

    @Test
    fun `handle with PROCESSING then SUCCEEDED re-fetches and returns Completed`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returnsMany listOf(
            success(PaymentActionStatus.PROCESSING),
            success(PaymentActionStatus.SUCCEEDED),
        )

        val result = sut.handle()

        assertEquals("pa123", assertIs<PaymentActionResult.Completed>(result).id)
        coVerify(exactly = 2) { service.getPaymentAction() }
        assertEquals(NextActionHandler.PROCESSING_RETRY_DELAY.inWholeMilliseconds, currentTime)
    }

    @Test
    fun `handle with PROCESSING that never resolves returns Processing after the max attempts`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns success(PaymentActionStatus.PROCESSING)

            val result = sut.handle()

            assertEquals("pa123", assertIs<PaymentActionResult.Processing>(result).id)
            coVerify(exactly = NextActionHandler.MAX_PROCESSING_ATTEMPTS) { service.getPaymentAction() }
            // One delay between each pair of fetches, none after the last.
            val expectedDelay =
                (NextActionHandler.MAX_PROCESSING_ATTEMPTS - 1) * NextActionHandler.PROCESSING_RETRY_DELAY.inWholeMilliseconds
            assertEquals(expectedDelay, currentTime)
        }

    @Test
    fun `handle with an increasing version across fetches does not fail`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returnsMany listOf(
            success(PaymentActionStatus.PROCESSING, version = 1),
            success(PaymentActionStatus.SUCCEEDED, version = 2),
        )

        val result = sut.handle()

        assertIs<PaymentActionResult.Completed>(result)
    }

    @Test
    fun `handle with an unchanged version across PROCESSING fetches does not fail`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returnsMany listOf(
            success(PaymentActionStatus.PROCESSING, version = 3),
            success(PaymentActionStatus.PROCESSING, version = 3),
            success(PaymentActionStatus.SUCCEEDED, version = 3),
        )

        val result = sut.handle()

        assertIs<PaymentActionResult.Completed>(result)
    }

    @Test
    fun `handle with a missing version does not fail`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returnsMany listOf(
            success(PaymentActionStatus.PROCESSING, version = 2),
            success(PaymentActionStatus.SUCCEEDED, version = null),
        )

        val result = sut.handle()

        assertIs<PaymentActionResult.Completed>(result)
    }

    @Test
    fun `handle with a decreasing version returns Failure with a BraintreeException`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returnsMany listOf(
            success(PaymentActionStatus.PROCESSING, version = 2),
            success(PaymentActionStatus.SUCCEEDED, version = 1),
        )

        val result = sut.handle()

        val failure = assertIs<PaymentActionResult.Failure>(result)
        val error = assertIs<BraintreeException>(failure.error)
        assertEquals(NextActionHandler.VERSION_ANOMALY_MESSAGE, error.message)
    }

    @Test
    fun `handle compares against the last known version when an intermediate version is missing`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returnsMany listOf(
                success(PaymentActionStatus.PROCESSING, version = 2),
                success(PaymentActionStatus.PROCESSING, version = null),
                success(PaymentActionStatus.SUCCEEDED, version = 1),
            )

            val result = sut.handle()

            assertIs<PaymentActionResult.Failure>(result)
        }

    @Test
    fun `handle with REQUIRES_CUSTOMER_ACTION stops at the boundary for every nextAction it can't resolve`() =
        runTest(testDispatcher) {
            val nextActions = listOf(
                NextAction.Unrecognized(typeName = "PaymentActionRedirectUrl"),
                null,
            )
            nextActions.forEach { nextAction ->
                val service = mockk<PaymentActionsService>()
                coEvery { service.getPaymentAction() } returns
                    success(PaymentActionStatus.REQUIRES_CUSTOMER_ACTION, nextAction = nextAction)

                val result = NextActionHandler(service, threeDSecureProvider, braintreeClient).handle()

                assertEquals("pa123", assertIs<PaymentActionResult.CustomerActionRequired>(result).id)
                coVerify(exactly = 1) { service.getPaymentAction() }
                coVerify(exactly = 0) { service.signalCustomerActionComplete(any()) }
            }
            coVerify(exactly = 0) { threeDSecureProvider.collectDeviceData() }
            coVerify(exactly = 0) { threeDSecureProvider.presentChallenge(any(), any()) }
        }

    @Test
    fun `handle returns a service Failure as a Failure result without retrying`() = runTest(testDispatcher) {
        val error = IOException("Network error")
        coEvery { service.getPaymentAction() } returns PaymentActionServiceResult.Failure(error)

        val result = sut.handle()

        assertSame(error, assertIs<PaymentActionResult.Failure>(result).error)
        coVerify(exactly = 1) { service.getPaymentAction() }
    }

    @Test
    fun `handle returns a Failure that occurs while re-checking PROCESSING`() = runTest(testDispatcher) {
        val error = IOException("Network error")
        coEvery { service.getPaymentAction() } returnsMany listOf(
            success(PaymentActionStatus.PROCESSING),
            PaymentActionServiceResult.Failure(error),
        )

        val result = sut.handle()

        assertSame(error, assertIs<PaymentActionResult.Failure>(result).error)
        coVerify(exactly = 2) { service.getPaymentAction() }
    }

    private val authentication = NextAction.ThreeDSecureAuthentication(bin = "401288")
    private val ddcSignal = CustomerCompletedAction.DeviceDataCollection(dfReferenceId = "df-ref")

    private fun requiresDeviceData(version: Int? = null) =
        success(PaymentActionStatus.REQUIRES_CUSTOMER_ACTION, version = version, nextAction = authentication)

    private fun stubDeviceDataCollected() {
        coEvery { threeDSecureProvider.collectDeviceData() } returns DeviceDataResult.Collected("df-ref")
    }

    @Test
    fun `handle with a device data request collects, signals, and continues on the signal response`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns requiresDeviceData()
            stubDeviceDataCollected()
            coEvery { service.signalCustomerActionComplete(ddcSignal) } returns
                success(PaymentActionStatus.READY_FOR_CONFIRMATION)

            val result = sut.handle()

            val outcome = assertIs<PaymentActionResult.ServerActionRequired>(result)
            assertEquals(ServerAction.CONFIRM, outcome.serverAction)
            coVerify(exactly = 1) { threeDSecureProvider.collectDeviceData() }
            coVerify(exactly = 1) { service.signalCustomerActionComplete(ddcSignal) }
            coVerify(exactly = 1) { service.getPaymentAction() }
        }

    @Test
    fun `handle with a device data request from the passed-in result collects without fetching`() =
        runTest(testDispatcher) {
            stubDeviceDataCollected()
            coEvery { service.signalCustomerActionComplete(ddcSignal) } returns success(PaymentActionStatus.SUCCEEDED)

            val result = sut.handle(requiresDeviceData())

            assertIs<PaymentActionResult.Completed>(result)
            coVerify(exactly = 0) { service.getPaymentAction() }
        }

    @Test
    fun `handle with a PROCESSING signal response polls until the Payment Action resolves`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returnsMany listOf(
                requiresDeviceData(),
                success(PaymentActionStatus.SUCCEEDED),
            )
            stubDeviceDataCollected()
            coEvery { service.signalCustomerActionComplete(ddcSignal) } returns success(PaymentActionStatus.PROCESSING)

            val result = sut.handle()

            assertIs<PaymentActionResult.Completed>(result)
            coVerify(exactly = 2) { service.getPaymentAction() }
            assertEquals(NextActionHandler.PROCESSING_RETRY_DELAY.inWholeMilliseconds, currentTime)
        }

    @Test
    fun `handle with a challenge in the device data signal response presents it and continues`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns requiresDeviceData()
            stubDeviceDataCollected()
            coEvery { service.signalCustomerActionComplete(ddcSignal) } returns requiresChallenge()
            stubChallengeCompleted()
            coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
                success(PaymentActionStatus.SUCCEEDED)

            val result = sut.handle()

            assertEquals("pa123", assertIs<PaymentActionResult.Completed>(result).id)
            coVerify(exactly = 1) { threeDSecureProvider.presentChallenge("mpi-tx-id", "challenge-payload") }
            coVerify(exactly = 1) { service.getPaymentAction() }
        }

    @Test
    fun `handle returns Failure without signaling when device data collection fails`() =
        runTest(testDispatcher) {
            val error = BraintreeException("setup failed")
            coEvery { service.getPaymentAction() } returns requiresDeviceData()
            coEvery { threeDSecureProvider.collectDeviceData() } returns DeviceDataResult.Failed(error)

            val result = sut.handle()

            assertSame(error, assertIs<PaymentActionResult.Failure>(result).error)
            coVerify(exactly = 0) { service.signalCustomerActionComplete(any()) }
        }

    @Test
    fun `handle returns Failure when the device data signal fails`() = runTest(testDispatcher) {
        val error = IOException("Network error")
        coEvery { service.getPaymentAction() } returns requiresDeviceData()
        stubDeviceDataCollected()
        coEvery { service.signalCustomerActionComplete(ddcSignal) } returns PaymentActionServiceResult.Failure(error)

        val result = sut.handle()

        assertSame(error, assertIs<PaymentActionResult.Failure>(result).error)
    }

    @Test
    fun `handle detects a version decrease in the device data signal response`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returns requiresDeviceData(version = 2)
        stubDeviceDataCollected()
        coEvery { service.signalCustomerActionComplete(ddcSignal) } returns
            success(PaymentActionStatus.SUCCEEDED, version = 1)

        val result = sut.handle()

        val error = assertIs<BraintreeException>(assertIs<PaymentActionResult.Failure>(result).error)
        assertEquals(NextActionHandler.VERSION_ANOMALY_MESSAGE, error.message)
    }

    @Test
    fun `handle returns CustomerActionRequired when the signal response requests device data again`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns requiresDeviceData()
            stubDeviceDataCollected()
            coEvery { service.signalCustomerActionComplete(ddcSignal) } returns requiresDeviceData()

            val result = sut.handle()

            assertEquals("pa123", assertIs<PaymentActionResult.CustomerActionRequired>(result).id)
            coVerify(exactly = 1) { threeDSecureProvider.collectDeviceData() }
            coVerify(exactly = 1) { service.signalCustomerActionComplete(ddcSignal) }
        }

    @Test
    fun `handle collects device data at most once even when a later poll requests it again`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returnsMany listOf(
                requiresDeviceData(),
                requiresDeviceData(),
            )
            stubDeviceDataCollected()
            coEvery { service.signalCustomerActionComplete(ddcSignal) } returns success(PaymentActionStatus.PROCESSING)

            val result = sut.handle()

            assertIs<PaymentActionResult.CustomerActionRequired>(result)
            coVerify(exactly = 1) { threeDSecureProvider.collectDeviceData() }
            coVerify(exactly = 2) { service.getPaymentAction() }
        }

    private val challenge = NextAction.ThreeDSecureChallenge(
        acsUrl = "https://acs.example.com",
        acsRenderingType = null,
        challengePayload = "challenge-payload",
        mpiTransactionId = "mpi-tx-id",
    )
    private val challengeSignal = CustomerCompletedAction.Challenge(cardinalAuthenticationJWT = "server-jwt")

    private fun requiresChallenge(
        nextAction: NextAction.ThreeDSecureChallenge = challenge,
        version: Int? = null,
    ) = success(PaymentActionStatus.REQUIRES_CUSTOMER_ACTION, version = version, nextAction = nextAction)

    private fun stubChallengeCompleted() {
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns ChallengeResult.Completed("server-jwt")
    }

    @Test
    fun `handle with a challenge presents it, signals the JWT, and continues on the signal response`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns requiresChallenge()
            stubChallengeCompleted()
            coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
                success(PaymentActionStatus.READY_FOR_CONFIRMATION)

            val result = sut.handle()

            val outcome = assertIs<PaymentActionResult.ServerActionRequired>(result)
            assertEquals(ServerAction.CONFIRM, outcome.serverAction)
            coVerify(exactly = 1) { threeDSecureProvider.presentChallenge("mpi-tx-id", "challenge-payload") }
            coVerify(exactly = 1) { service.signalCustomerActionComplete(challengeSignal) }
            coVerify(exactly = 1) { service.getPaymentAction() }
            coVerify(exactly = 0) { threeDSecureProvider.collectDeviceData() }
        }

    @Test
    fun `handle with a challenge from the passed-in result presents it without fetching`() =
        runTest(testDispatcher) {
            stubChallengeCompleted()
            coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
                success(PaymentActionStatus.SUCCEEDED)

            val result = sut.handle(requiresChallenge())

            assertIs<PaymentActionResult.Completed>(result)
            coVerify(exactly = 0) { service.getPaymentAction() }
        }

    @Test
    fun `handle with a challenge missing its mpiTransactionId returns Failure without presenting it`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns
                requiresChallenge(challenge.copy(mpiTransactionId = null))

            val result = sut.handle()

            val error = assertIs<BraintreeException>(assertIs<PaymentActionResult.Failure>(result).error)
            assertEquals(NextActionHandler.MISSING_MPI_TRANSACTION_ID_MESSAGE, error.message)
            coVerify(exactly = 0) { threeDSecureProvider.presentChallenge(any(), any()) }
            coVerify(exactly = 0) { service.signalCustomerActionComplete(any()) }
        }

    @Test
    fun `handle with an abandoned challenge returns ThreeDSecureCanceled without signaling`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns requiresChallenge()
            coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns ChallengeResult.Abandoned()

            val result = sut.handle()

            assertEquals("pa123", assertIs<PaymentActionResult.ThreeDSecureCanceled>(result).id)
            coVerify(exactly = 0) { service.signalCustomerActionComplete(any()) }
        }

    @Test
    fun `a new handle call after an abandoned challenge presents the challenge again`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns requiresChallenge()
            coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returnsMany listOf(
                ChallengeResult.Abandoned(),
                ChallengeResult.Completed("server-jwt"),
            )
            coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
                success(PaymentActionStatus.SUCCEEDED)

            assertIs<PaymentActionResult.ThreeDSecureCanceled>(sut.handle())
            val result = sut.handle()

            // The once-per-call limit applies within a call only; each handle call starts fresh.
            assertIs<PaymentActionResult.Completed>(result)
            coVerify(exactly = 2) { threeDSecureProvider.presentChallenge("mpi-tx-id", "challenge-payload") }
            coVerify(exactly = 1) { service.signalCustomerActionComplete(challengeSignal) }
        }

    @Test
    fun `handle returns Failure without signaling when the challenge fails`() = runTest(testDispatcher) {
        val error = BraintreeException("challenge failed")
        coEvery { service.getPaymentAction() } returns requiresChallenge()
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns ChallengeResult.Failed(error)

        val result = sut.handle()

        assertSame(error, assertIs<PaymentActionResult.Failure>(result).error)
        coVerify(exactly = 0) { service.signalCustomerActionComplete(any()) }
    }

    @Test
    fun `handle returns Failure when the challenge signal fails`() = runTest(testDispatcher) {
        val error = IOException("Network error")
        coEvery { service.getPaymentAction() } returns requiresChallenge()
        stubChallengeCompleted()
        coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
            PaymentActionServiceResult.Failure(error)

        val result = sut.handle()

        assertSame(error, assertIs<PaymentActionResult.Failure>(result).error)
    }

    @Test
    fun `handle detects a version decrease in the challenge signal response`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returns requiresChallenge(version = 3)
        stubChallengeCompleted()
        coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
            success(PaymentActionStatus.SUCCEEDED, version = 2)

        val result = sut.handle()

        val error = assertIs<BraintreeException>(assertIs<PaymentActionResult.Failure>(result).error)
        assertEquals(NextActionHandler.VERSION_ANOMALY_MESSAGE, error.message)
    }

    @Test
    fun `handle returns CustomerActionRequired when the signal response requests the challenge again`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns requiresChallenge()
            stubChallengeCompleted()
            coEvery { service.signalCustomerActionComplete(challengeSignal) } returns requiresChallenge()

            val result = sut.handle()

            assertEquals("pa123", assertIs<PaymentActionResult.CustomerActionRequired>(result).id)
            coVerify(exactly = 1) { threeDSecureProvider.presentChallenge(any(), any()) }
            coVerify(exactly = 1) { service.signalCustomerActionComplete(challengeSignal) }
        }

    @Test
    fun `handle sends no analytics when the call never reaches a 3D Secure step`() = runTest(testDispatcher) {
        handleFetched(PaymentActionStatus.READY_FOR_CONFIRMATION)

        assertEquals(emptyList(), sentEvents)
        assertFalse(sut.didStartThreeDSecure)
    }

    @Test
    fun `handle sends verify started once, then the device data and challenge events`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns requiresDeviceData()
            stubDeviceDataCollected()
            coEvery { service.signalCustomerActionComplete(ddcSignal) } returns requiresChallenge()
            stubChallengeCompleted()
            coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
                success(PaymentActionStatus.READY_FOR_CONFIRMATION)

            sut.handle()

            assertEquals(
                listOf(
                    PaymentActionsAnalytics.VERIFY_STARTED,
                    PaymentActionsAnalytics.DEVICE_DATA_COLLECTION_STARTED,
                    PaymentActionsAnalytics.DEVICE_DATA_COLLECTION_SUCCEEDED,
                    PaymentActionsAnalytics.CHALLENGE_SUCCEEDED,
                ),
                sentEvents,
            )
            assertTrue(sut.didStartThreeDSecure)
        }

    @Test
    fun `handle sends device data collection failed with the error`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returns requiresDeviceData()
        coEvery { threeDSecureProvider.collectDeviceData() } returns
            DeviceDataResult.Failed(BraintreeException("setup failed"))

        sut.handle()

        assertEquals(
            listOf(
                PaymentActionsAnalytics.VERIFY_STARTED,
                PaymentActionsAnalytics.DEVICE_DATA_COLLECTION_STARTED,
                PaymentActionsAnalytics.DEVICE_DATA_COLLECTION_FAILED,
            ),
            sentEvents,
        )
        verify {
            braintreeClient.sendAnalyticsEvent(
                PaymentActionsAnalytics.DEVICE_DATA_COLLECTION_FAILED,
                AnalyticsEventParams(errorDescription = "setup failed"),
            )
        }
    }

    @Test
    fun `handle sends challenge failed for a failed authentication and still signals the server`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns requiresChallenge()
            coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns
                ChallengeResult.Completed("server-jwt", isAuthenticated = false)
            coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
                success(PaymentActionStatus.READY_FOR_CONFIRMATION)

            sut.handle()

            assertEquals(
                listOf(PaymentActionsAnalytics.VERIFY_STARTED, PaymentActionsAnalytics.CHALLENGE_FAILED),
                sentEvents,
            )
            coVerify(exactly = 1) { service.signalCustomerActionComplete(challengeSignal) }
        }

    @Test
    fun `handle sends verify canceled and no challenge event for an abandoned challenge`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns requiresChallenge()
            coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns ChallengeResult.Abandoned()

            sut.handle()

            assertEquals(
                listOf(PaymentActionsAnalytics.VERIFY_STARTED, PaymentActionsAnalytics.VERIFY_CANCELED),
                sentEvents,
            )
        }

    @Test
    fun `handle sends verify failed with the timeout message for a timed-out challenge`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns requiresChallenge()
            coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns
                ChallengeResult.Abandoned(isTimedOut = true)

            val result = sut.handle()

            assertIs<PaymentActionResult.ThreeDSecureCanceled>(result)
            assertEquals(
                listOf(PaymentActionsAnalytics.VERIFY_STARTED, PaymentActionsAnalytics.VERIFY_FAILED),
                sentEvents,
            )
            verify {
                braintreeClient.sendAnalyticsEvent(
                    PaymentActionsAnalytics.VERIFY_FAILED,
                    AnalyticsEventParams(errorDescription = ChallengeCoordinator.CHALLENGE_TIMED_OUT_MESSAGE),
                )
            }
        }

    @Test
    fun `handle sends challenge failed with the error for a 3DS error`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returns requiresChallenge()
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns
            ChallengeResult.Failed(BraintreeException("Invalid transition"), is3DSError = true)

        sut.handle()

        assertEquals(
            listOf(PaymentActionsAnalytics.VERIFY_STARTED, PaymentActionsAnalytics.CHALLENGE_FAILED),
            sentEvents,
        )
        verify {
            braintreeClient.sendAnalyticsEvent(
                PaymentActionsAnalytics.CHALLENGE_FAILED,
                AnalyticsEventParams(errorDescription = "Invalid transition"),
            )
        }
    }

    @Test
    fun `handle sends no challenge event when the challenge can't be shown`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returns requiresChallenge()
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns
            ChallengeResult.Failed(BraintreeException("shell launch failed"))

        sut.handle()

        assertEquals(listOf(PaymentActionsAnalytics.VERIFY_STARTED), sentEvents)
    }

    @Test
    fun `handle resets didStartThreeDSecure at the start of each call`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returnsMany listOf(
            requiresChallenge(),
            success(PaymentActionStatus.SUCCEEDED),
        )
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns ChallengeResult.Abandoned()

        sut.handle()
        sut.handle()

        assertFalse(sut.didStartThreeDSecure)
    }
}
