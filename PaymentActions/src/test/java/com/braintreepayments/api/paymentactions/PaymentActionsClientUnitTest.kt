package com.braintreepayments.api.paymentactions

import com.braintreepayments.api.core.AnalyticsEventParams
import com.braintreepayments.api.core.Authorization
import com.braintreepayments.api.core.BraintreeClient
import com.braintreepayments.api.core.ClientToken
import com.braintreepayments.api.core.TokenizationKey
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame

class PaymentActionsClientUnitTest {

    private val testDispatcher = StandardTestDispatcher()
    private val service = mockk<PaymentActionsService>()
    private val braintreeClient = mockk<BraintreeClient>(relaxed = true)
    private val threeDSecureProvider = mockk<ThreeDSecureProvider>()

    private fun paymentAction(status: PaymentActionStatus) = PaymentAction(id = "pa123", status = status)

    private fun buildClient(authorization: Authorization = mockk<ClientToken>()) = PaymentActionsClient(
        braintreeClient,
        authorization,
        threeDSecureProvider,
        service,
        testDispatcher,
        CoroutineScope(testDispatcher),
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction returns the result of driving the Payment Action`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returnsMany listOf(
            PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.PROCESSING)),
            PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.SUCCEEDED)),
        )

        val result = buildClient().handleNextAction()

        val outcome = assertIs<PaymentActionResult.Completed>(result)
        assertEquals("pa123", outcome.id)
        coVerify(exactly = 2) { service.getPaymentAction() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction propagates service Failure`() = runTest(testDispatcher) {
        val error = networkError()
        coEvery { service.getPaymentAction() } returns PaymentActionServiceResult.Failure(error)

        val result = buildClient().handleNextAction()

        val failure = assertIs<PaymentActionResult.Failure>(result)
        assertEquals(error, failure.error)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction wraps an unexpected throwable in Failure`() = runTest(testDispatcher) {
        val error = IllegalStateException("unexpected")
        coEvery { service.getPaymentAction() } throws error

        val result = buildClient().handleNextAction()

        val failure = assertIs<PaymentActionResult.Failure>(result)
        val invalidResponse = assertIs<PaymentActionError.InvalidResponse>(failure.error)
        assertEquals(invalidResponseMessage("unexpected"), invalidResponse.message)
        assertSame(error, invalidResponse.cause)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction rethrows CancellationException instead of wrapping it`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } throws CancellationException("cancelled")

        assertFailsWith<CancellationException> { buildClient().handleNextAction() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction called while a previous call is in flight returns Failure`() = runTest(testDispatcher) {
        val firstFetch = CompletableDeferred<PaymentActionServiceResult>()
        coEvery { service.getPaymentAction() } coAnswers { firstFetch.await() }
        val client = buildClient()

        val first = async { client.handleNextAction() }
        runCurrent() // first call is now suspended inside the loop, holding the guard

        val second = client.handleNextAction()

        val failure = assertIs<PaymentActionResult.Failure>(second)
        val error = assertIs<PaymentActionError.AlreadyInProgress>(failure.error)
        assertEquals(PaymentActionsClient.HANDLE_NEXT_ACTION_IN_PROGRESS_MESSAGE, error.message)

        firstFetch.complete(PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.SUCCEEDED)))
        assertIs<PaymentActionResult.Completed>(first.await())
        coVerify(exactly = 1) { service.getPaymentAction() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction can be called again after a previous call completes`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returns PaymentActionServiceResult.Success(
            paymentAction(PaymentActionStatus.SUCCEEDED)
        )
        val client = buildClient()

        assertIs<PaymentActionResult.Completed>(client.handleNextAction())
        assertIs<PaymentActionResult.Completed>(client.handleNextAction())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction can be called again after a previous call fails`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } throws IllegalStateException("unexpected") andThen
            PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.SUCCEEDED))
        val client = buildClient()

        assertIs<PaymentActionResult.Failure>(client.handleNextAction())
        assertIs<PaymentActionResult.Completed>(client.handleNextAction())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction with callback delivers the result`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returns PaymentActionServiceResult.Success(
            paymentAction(PaymentActionStatus.SUCCEEDED)
        )
        var result: PaymentActionResult? = null

        buildClient().handleNextAction { result = it }
        advanceUntilIdle()

        assertIs<PaymentActionResult.Completed>(result)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `submitForPaymentAction with PROCESSING re-checks until the Payment Action resolves`() =
        runTest(testDispatcher) {
            val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")
            coEvery { service.setPaymentActionPaymentMethod(creditCard) } returns PaymentActionServiceResult.Success(
                paymentAction(PaymentActionStatus.PROCESSING)
            )
            coEvery { service.getPaymentAction() } returns PaymentActionServiceResult.Success(
                paymentAction(PaymentActionStatus.SUCCEEDED)
            )

            val result = buildClient().submitForPaymentAction(creditCard)

            assertEquals("pa123", assertIs<PaymentActionResult.Completed>(result).id)
            coVerify(exactly = 1) { service.setPaymentActionPaymentMethod(creditCard) }
            coVerify(exactly = 1) { service.getPaymentAction() }
            verify {
                braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.SET_PAYMENT_ACTION_PAYMENT_METHOD_SUCCEEDED)
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `submitForPaymentAction with PROCESSING that never resolves counts the submit response as the first attempt`() =
        runTest(testDispatcher) {
            val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")
            coEvery { service.setPaymentActionPaymentMethod(creditCard) } returns PaymentActionServiceResult.Success(
                paymentAction(PaymentActionStatus.PROCESSING)
            )
            coEvery { service.getPaymentAction() } returns PaymentActionServiceResult.Success(
                paymentAction(PaymentActionStatus.PROCESSING)
            )

            val result = buildClient().submitForPaymentAction(creditCard)

            assertIs<PaymentActionResult.Processing>(result)
            coVerify(exactly = NextActionHandler.MAX_PROCESSING_ATTEMPTS - 1) { service.getPaymentAction() }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `submitForPaymentAction collects 3D Secure device data and continues on the signal response`() =
        runTest(testDispatcher) {
            val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")
            coEvery { service.setPaymentActionPaymentMethod(creditCard) } returns PaymentActionServiceResult.Success(
                PaymentAction(
                    id = "pa123",
                    status = PaymentActionStatus.REQUIRES_CUSTOMER_ACTION,
                    nextAction = NextAction.ThreeDSecureAuthentication(bin = "401288"),
                )
            )
            coEvery { threeDSecureProvider.collectDeviceData() } returns DeviceDataResult.Collected("df-ref")
            coEvery {
                service.signalCustomerActionComplete(CustomerCompletedAction.DeviceDataCollection("df-ref"))
            } returns PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.SUCCEEDED))

            val result = buildClient().submitForPaymentAction(creditCard)

            assertEquals("pa123", assertIs<PaymentActionResult.Completed>(result).id)
            coVerify(exactly = 0) { service.getPaymentAction() }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction presents a 3D Secure challenge and continues on the signal response`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns PaymentActionServiceResult.Success(
                PaymentAction(
                    id = "pa123",
                    status = PaymentActionStatus.REQUIRES_CUSTOMER_ACTION,
                    nextAction = NextAction.ThreeDSecureChallenge(
                        acsUrl = "https://acs.example.com",
                        challengePayload = "challenge-payload",
                        mpiTransactionId = "mpi-tx-id",
                    ),
                )
            )
            coEvery { threeDSecureProvider.presentChallenge("mpi-tx-id", "challenge-payload") } returns
                ChallengeResult.Completed("server-jwt")
            coEvery {
                service.signalCustomerActionComplete(CustomerCompletedAction.Challenge("server-jwt"))
            } returns PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.SUCCEEDED))

            val result = buildClient().handleNextAction()

            assertEquals("pa123", assertIs<PaymentActionResult.Completed>(result).id)
            coVerify(exactly = 1) { service.getPaymentAction() }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction presents the challenge again when called after ThreeDSecureCanceled`() =
        runTest(testDispatcher) {
            // The server wasn't signaled after the abandon, so it still requests the same challenge.
            coEvery { service.getPaymentAction() } returns PaymentActionServiceResult.Success(
                PaymentAction(
                    id = "pa123",
                    status = PaymentActionStatus.REQUIRES_CUSTOMER_ACTION,
                    nextAction = NextAction.ThreeDSecureChallenge(
                        acsUrl = "https://acs.example.com",
                        challengePayload = "challenge-payload",
                        mpiTransactionId = "mpi-tx-id",
                    ),
                )
            )
            coEvery { threeDSecureProvider.presentChallenge("mpi-tx-id", "challenge-payload") } returnsMany listOf(
                ChallengeResult.Abandoned(),
                ChallengeResult.Completed("server-jwt"),
            )
            coEvery {
                service.signalCustomerActionComplete(CustomerCompletedAction.Challenge("server-jwt"))
            } returns PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.SUCCEEDED))
            val client = buildClient()

            val first = client.handleNextAction()
            val second = client.handleNextAction()

            assertEquals("pa123", assertIs<PaymentActionResult.ThreeDSecureCanceled>(first).id)
            assertEquals("pa123", assertIs<PaymentActionResult.Completed>(second).id)
            coVerify(exactly = 2) { threeDSecureProvider.presentChallenge("mpi-tx-id", "challenge-payload") }
            coVerify(exactly = 1) {
                service.signalCustomerActionComplete(CustomerCompletedAction.Challenge("server-jwt"))
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `submitForPaymentAction with SUCCEEDED returns Completed`() = runTest(testDispatcher) {
        val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")
        coEvery { service.setPaymentActionPaymentMethod(creditCard) } returns PaymentActionServiceResult.Success(
            paymentAction(PaymentActionStatus.SUCCEEDED)
        )

        val result = buildClient().submitForPaymentAction(creditCard)

        val outcome = assertIs<PaymentActionResult.Completed>(result)
        assertEquals("pa123", outcome.id)
        verify { braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.SET_PAYMENT_ACTION_PAYMENT_METHOD_STARTED) }
        verify {
            braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.SET_PAYMENT_ACTION_PAYMENT_METHOD_SUCCEEDED)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `submitForPaymentAction propagates service Failure`() = runTest(testDispatcher) {
        val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")
        val error = networkError()
        coEvery { service.setPaymentActionPaymentMethod(creditCard) } returns PaymentActionServiceResult.Failure(error)

        val result = buildClient().submitForPaymentAction(creditCard)

        val failure = assertIs<PaymentActionResult.Failure>(result)
        assertEquals(error, failure.error)
        verify { braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.SET_PAYMENT_ACTION_PAYMENT_METHOD_STARTED) }
        verify {
            braintreeClient.sendAnalyticsEvent(
                PaymentActionsAnalytics.SET_PAYMENT_ACTION_PAYMENT_METHOD_FAILED,
                AnalyticsEventParams(errorDescription = error.message),
                any(),
            )
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `submitForPaymentAction called while handleNextAction is in flight returns Failure`() =
        runTest(testDispatcher) {
            val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")
            val firstFetch = CompletableDeferred<PaymentActionServiceResult>()
            coEvery { service.getPaymentAction() } coAnswers { firstFetch.await() }
            val client = buildClient()

            val first = async { client.handleNextAction() }
            runCurrent() // handleNextAction is now suspended inside the loop, holding the guard

            val second = client.submitForPaymentAction(creditCard)

            val failure = assertIs<PaymentActionResult.Failure>(second)
            val error = assertIs<PaymentActionError.AlreadyInProgress>(failure.error)
            assertEquals(PaymentActionsClient.SUBMIT_FOR_PAYMENT_ACTION_IN_PROGRESS_MESSAGE, error.message)
            coVerify(exactly = 0) { service.setPaymentActionPaymentMethod(any()) }
            // A rejected call never started, so it sends no analytics.
            verify(exactly = 0) { braintreeClient.sendAnalyticsEvent(any(), any(), any()) }

            firstFetch.complete(PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.SUCCEEDED)))
            assertIs<PaymentActionResult.Completed>(first.await())
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction called while submitForPaymentAction is in flight returns Failure`() =
        runTest(testDispatcher) {
            val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")
            val submitResponse = CompletableDeferred<PaymentActionServiceResult>()
            coEvery { service.setPaymentActionPaymentMethod(creditCard) } coAnswers { submitResponse.await() }
            val client = buildClient()

            val first = async { client.submitForPaymentAction(creditCard) }
            runCurrent() // submit is now suspended waiting on the mutation, holding the guard

            val second = client.handleNextAction()

            val failure = assertIs<PaymentActionResult.Failure>(second)
            val error = assertIs<PaymentActionError.AlreadyInProgress>(failure.error)
            assertEquals(PaymentActionsClient.HANDLE_NEXT_ACTION_IN_PROGRESS_MESSAGE, error.message)
            coVerify(exactly = 0) { service.getPaymentAction() }

            submitResponse.complete(PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.SUCCEEDED)))
            assertIs<PaymentActionResult.Completed>(first.await())
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `submitForPaymentAction wraps an unexpected throwable in Failure and sends FAILED analytics`() =
        runTest(testDispatcher) {
            val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")
            val error = IllegalStateException("unexpected")
            coEvery { service.setPaymentActionPaymentMethod(creditCard) } throws error

            val result = buildClient().submitForPaymentAction(creditCard)

            val invalidResponse = assertIs<PaymentActionError.InvalidResponse>(
                assertIs<PaymentActionResult.Failure>(result).error
            )
            assertSame(error, invalidResponse.cause)
            verify {
                braintreeClient.sendAnalyticsEvent(
                    PaymentActionsAnalytics.SET_PAYMENT_ACTION_PAYMENT_METHOD_FAILED,
                    AnalyticsEventParams(errorDescription = invalidResponseMessage("unexpected")),
                    any(),
                )
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `submitForPaymentAction rethrows CancellationException instead of wrapping it`() = runTest(testDispatcher) {
        val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")
        coEvery { service.setPaymentActionPaymentMethod(creditCard) } throws CancellationException("cancelled")

        assertFailsWith<CancellationException> { buildClient().submitForPaymentAction(creditCard) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `submitForPaymentAction can be called again after a previous call fails`() = runTest(testDispatcher) {
        val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")
        coEvery { service.setPaymentActionPaymentMethod(creditCard) } throws IllegalStateException("unexpected") andThen
            PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.SUCCEEDED))
        val client = buildClient()

        assertIs<PaymentActionResult.Failure>(client.submitForPaymentAction(creditCard))
        assertIs<PaymentActionResult.Completed>(client.submitForPaymentAction(creditCard))
    }

    private val threeDSecureChallenge = PaymentActionServiceResult.Success(
        PaymentAction(
            id = "pa123",
            status = PaymentActionStatus.REQUIRES_CUSTOMER_ACTION,
            nextAction = NextAction.ThreeDSecureChallenge(
                acsUrl = "https://acs.example.com",
                challengePayload = "challenge-payload",
                mpiTransactionId = "mpi-tx-id",
            ),
        )
    )
    private val challengeSignal = CustomerCompletedAction.Challenge("server-jwt")

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction sends verify succeeded after a 3D Secure step`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returns threeDSecureChallenge
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns ChallengeResult.Completed("server-jwt")
        coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
            PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.READY_FOR_CONFIRMATION))

        buildClient().handleNextAction()

        verify(exactly = 1) { braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.VERIFY_SUCCEEDED) }
        verify(exactly = 0) { braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.VERIFY_FAILED, any()) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction sends verify failed with the error when a 3D Secure call fails`() =
        runTest(testDispatcher) {
            val error = networkError()
            coEvery { service.getPaymentAction() } returns threeDSecureChallenge
            coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns
                ChallengeResult.Completed("server-jwt")
            coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
                PaymentActionServiceResult.Failure(error)

            buildClient().handleNextAction()

            verify {
                braintreeClient.sendAnalyticsEvent(
                    PaymentActionsAnalytics.VERIFY_FAILED,
                    AnalyticsEventParams(errorDescription = "Network error"),
                )
            }
            verify(exactly = 0) { braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.VERIFY_SUCCEEDED) }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction sends verify failed when a 3D Secure step throws`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returns threeDSecureChallenge
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } throws IllegalStateException("unexpected")

        val result = buildClient().handleNextAction()

        assertIs<PaymentActionResult.Failure>(result)
        verify {
            braintreeClient.sendAnalyticsEvent(
                PaymentActionsAnalytics.VERIFY_FAILED,
                AnalyticsEventParams(errorDescription = invalidResponseMessage("unexpected")),
            )
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction sends no verify outcome for an abandoned challenge`() = runTest(testDispatcher) {
        coEvery { service.getPaymentAction() } returns threeDSecureChallenge
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns ChallengeResult.Abandoned()

        buildClient().handleNextAction()

        // The handler already sent verify:canceled.
        verify(exactly = 0) { braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.VERIFY_SUCCEEDED) }
        verify(exactly = 0) { braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.VERIFY_FAILED, any()) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction sends no verify outcome when the call never reaches 3D Secure`() =
        runTest(testDispatcher) {
            coEvery { service.getPaymentAction() } returns PaymentActionServiceResult.Failure(networkError("offline"))

            buildClient().handleNextAction()

            verify(exactly = 0) { braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.VERIFY_SUCCEEDED) }
            verify(exactly = 0) { braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.VERIFY_FAILED, any()) }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `submitForPaymentAction sends verify succeeded when it reaches 3D Secure`() = runTest(testDispatcher) {
        coEvery { service.setPaymentActionPaymentMethod(any()) } returns threeDSecureChallenge
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns ChallengeResult.Completed("server-jwt")
        coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
            PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.READY_FOR_CONFIRMATION))

        val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")

        buildClient().submitForPaymentAction(creditCard)

        verify(exactly = 1) { braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.VERIFY_SUCCEEDED) }
    }

    // Full event sequence per call: each call that reaches 3D Secure ends with exactly one outcome.

    /** Records every analytics event name sent by both the client and the handler, in order. */
    private fun recordEvents(): MutableList<String> {
        val events = mutableListOf<String>()
        every { braintreeClient.sendAnalyticsEvent(capture(events), any(), any()) } just runs
        return events
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction sends each event once, ending with verify succeeded`() = runTest(testDispatcher) {
        val events = recordEvents()
        coEvery { service.getPaymentAction() } returns PaymentActionServiceResult.Success(
            PaymentAction(
                id = "pa123",
                status = PaymentActionStatus.REQUIRES_CUSTOMER_ACTION,
                nextAction = NextAction.ThreeDSecureAuthentication(bin = "401288"),
            )
        )
        coEvery { threeDSecureProvider.collectDeviceData() } returns DeviceDataResult.Collected("df-ref")
        coEvery {
            service.signalCustomerActionComplete(CustomerCompletedAction.DeviceDataCollection("df-ref"))
        } returns threeDSecureChallenge
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns ChallengeResult.Completed("server-jwt")
        coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
            PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.READY_FOR_CONFIRMATION))

        buildClient().handleNextAction()

        assertEquals(
            listOf(
                PaymentActionsAnalytics.VERIFY_STARTED,
                PaymentActionsAnalytics.DEVICE_DATA_COLLECTION_STARTED,
                PaymentActionsAnalytics.DEVICE_DATA_COLLECTION_SUCCEEDED,
                PaymentActionsAnalytics.CHALLENGE_SUCCEEDED,
                PaymentActionsAnalytics.VERIFY_SUCCEEDED,
            ),
            events,
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction sends each event once, ending with verify failed`() = runTest(testDispatcher) {
        val events = recordEvents()
        coEvery { service.getPaymentAction() } returns threeDSecureChallenge
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns ChallengeResult.Completed("server-jwt")
        coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
            PaymentActionServiceResult.Failure(networkError())

        buildClient().handleNextAction()

        assertEquals(
            listOf(
                PaymentActionsAnalytics.VERIFY_STARTED,
                PaymentActionsAnalytics.CHALLENGE_SUCCEEDED,
                PaymentActionsAnalytics.VERIFY_FAILED,
            ),
            events,
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction sends each event once, ending with verify canceled`() = runTest(testDispatcher) {
        val events = recordEvents()
        coEvery { service.getPaymentAction() } returns threeDSecureChallenge
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns ChallengeResult.Abandoned()

        buildClient().handleNextAction()

        // The handler sends verify:canceled; the client must not add verify:succeeded or verify:failed.
        assertEquals(
            listOf(PaymentActionsAnalytics.VERIFY_STARTED, PaymentActionsAnalytics.VERIFY_CANCELED),
            events,
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction sends verify failed and no verify succeeded for a timed-out challenge`() =
        runTest(testDispatcher) {
            val events = recordEvents()
            coEvery { service.getPaymentAction() } returns threeDSecureChallenge
            coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns
                ChallengeResult.Abandoned(isTimedOut = true)

            val result = buildClient().handleNextAction()

            assertIs<PaymentActionResult.ThreeDSecureCanceled>(result)
            assertEquals(
                listOf(PaymentActionsAnalytics.VERIFY_STARTED, PaymentActionsAnalytics.VERIFY_FAILED),
                events,
            )
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction holds the in-flight guard until the verify outcome is sent`() = runTest(testDispatcher) {
        val sut = buildClient()
        var concurrentResult: PaymentActionResult? = null
        // A second call made while the outcome is being sent must still be rejected.
        every { braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.VERIFY_SUCCEEDED, any()) } answers {
            concurrentResult = runBlocking { sut.handleNextAction() }
        }
        coEvery { service.getPaymentAction() } returns threeDSecureChallenge
        coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns ChallengeResult.Completed("server-jwt")
        coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
            PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.READY_FOR_CONFIRMATION))

        sut.handleNextAction()

        val failure = assertIs<PaymentActionResult.Failure>(concurrentResult)
        assertEquals(PaymentActionsClient.HANDLE_NEXT_ACTION_IN_PROGRESS_MESSAGE, failure.error.message)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `submitForPaymentAction holds the in-flight guard until the verify outcome is sent`() =
        runTest(testDispatcher) {
            val sut = buildClient()
            var concurrentResult: PaymentActionResult? = null
            every { braintreeClient.sendAnalyticsEvent(PaymentActionsAnalytics.VERIFY_SUCCEEDED, any()) } answers {
                concurrentResult = runBlocking { sut.handleNextAction() }
            }
            coEvery { service.setPaymentActionPaymentMethod(any()) } returns threeDSecureChallenge
            coEvery { threeDSecureProvider.presentChallenge(any(), any()) } returns
                ChallengeResult.Completed("server-jwt")
            coEvery { service.signalCustomerActionComplete(challengeSignal) } returns
                PaymentActionServiceResult.Success(paymentAction(PaymentActionStatus.READY_FOR_CONFIRMATION))

            val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")

            sut.submitForPaymentAction(creditCard)

            val failure = assertIs<PaymentActionResult.Failure>(concurrentResult)
            assertEquals(PaymentActionsClient.HANDLE_NEXT_ACTION_IN_PROGRESS_MESSAGE, failure.error.message)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `submitForPaymentAction with a tokenization key returns ClientTokenRequired without a request`() =
        runTest(testDispatcher) {
            val creditCard = CreditCard(number = "4111111111111111", expirationMonth = "12", expirationYear = "2028")

            val result = buildClient(authorization = mockk<TokenizationKey>()).submitForPaymentAction(creditCard)

            val error = assertIs<PaymentActionError.ClientTokenRequired>(assertIs<PaymentActionResult.Failure>(result).error)
            assertEquals(PaymentActionError.CLIENT_TOKEN_REQUIRED_MESSAGE, error.message)
            coVerify(exactly = 0) { service.setPaymentActionPaymentMethod(any()) }
            // Like iOS, the call is rejected before it starts, so it sends no analytics.
            verify(exactly = 0) { braintreeClient.sendAnalyticsEvent(any(), any(), any()) }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `handleNextAction with a tokenization key returns ClientTokenRequired without a request`() =
        runTest(testDispatcher) {
            val result = buildClient(authorization = mockk<TokenizationKey>()).handleNextAction()

            val error = assertIs<PaymentActionError.ClientTokenRequired>(assertIs<PaymentActionResult.Failure>(result).error)
            assertEquals(PaymentActionError.CLIENT_TOKEN_REQUIRED_MESSAGE, error.message)
            coVerify(exactly = 0) { service.getPaymentAction() }
            verify(exactly = 0) { braintreeClient.sendAnalyticsEvent(any(), any(), any()) }
        }
}
