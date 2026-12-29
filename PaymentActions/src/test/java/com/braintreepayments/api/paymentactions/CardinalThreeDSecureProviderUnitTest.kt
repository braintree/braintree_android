package com.braintreepayments.api.paymentactions

import android.content.Context
import androidx.fragment.app.FragmentActivity
import com.braintreepayments.api.core.Configuration
import com.braintreepayments.api.testutils.MockkBraintreeClientBuilder
import com.cardinalcommerce.cardinalmobilesdk.Cardinal
import com.cardinalcommerce.cardinalmobilesdk.enums.CardinalEnvironment
import com.cardinalcommerce.cardinalmobilesdk.enums.CardinalUiType
import com.cardinalcommerce.cardinalmobilesdk.models.CardinalActionCode
import com.cardinalcommerce.cardinalmobilesdk.models.CardinalChallengeObserver
import com.cardinalcommerce.cardinalmobilesdk.models.CardinalConfigurationParameters
import com.cardinalcommerce.cardinalmobilesdk.models.ValidateResponse
import com.cardinalcommerce.cardinalmobilesdk.services.CardinalInitService
import com.cardinalcommerce.cardinalmobilesdk.services.CardinalValidateReceiver
import com.cardinalcommerce.shared.models.exceptions.InvalidInputException
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CardinalThreeDSecureProviderUnitTest {

    private val context = mockk<Context>(relaxed = true)
    private val cardinal = mockk<Cardinal>(relaxed = true)
    private val challengeCoordinator = mockk<ChallengeCoordinator>()
    private val activity = mockk<FragmentActivity>()
    private val observer = mockk<CardinalChallengeObserver>()
    private var observerActivity: FragmentActivity? = null
    private var receiver: CardinalValidateReceiver? = null

    /** Every way a challenge can end, including the coordinator's watchdog. */
    private val challengeOutcomes = listOf(
        ChallengeResult.Completed("server-jwt"),
        ChallengeResult.Abandoned(),
        ChallengeResult.Failed(PaymentActionError.ThreeDSecureFailed("Cardinal reported an error")),
        ChallengeResult.Failed(PaymentActionError.ThreeDSecureTimedOut()),
    )

    @Before
    fun setUp() {
        mockkStatic(Cardinal::class)
        every { Cardinal.getInstance() } returns cardinal
        // Each test starts as a new process
        CardinalThreeDSecureProvider.sessionOptions = null
    }

    @After
    fun tearDown() {
        unmockkStatic(Cardinal::class)
        CardinalThreeDSecureProvider.sessionOptions = null
    }

    private fun configuration(environment: String = "sandbox", jwt: String? = "cardinal-jwt") =
        mockk<Configuration> {
            every { this@mockk.environment } returns environment
            every { cardinalAuthenticationJwt } returns jwt
        }

    private fun buildSut(
        configuration: Configuration = configuration(),
        options: PaymentActionThreeDSecureOptions = PaymentActionThreeDSecureOptions(),
    ) = CardinalThreeDSecureProvider(
        context,
        MockkBraintreeClientBuilder().configurationSuccess(configuration).build(),
        launchOptions = options,
        challengeCoordinator = challengeCoordinator,
        createObserver = { activity, receiver ->
            observerActivity = activity
            this.receiver = receiver
            observer
        },
    )

    /** Makes Cardinal answer `init` by completing setup with [sessionId]. */
    private fun stubSetupCompleted(sessionId: String = "df-ref") {
        every { cardinal.init(any(), any<CardinalInitService>()) } answers {
            secondArg<CardinalInitService>().onSetupCompleted(sessionId)
        }
    }

    private fun captureParameters(): CardinalConfigurationParameters {
        val parameters = slot<CardinalConfigurationParameters>()
        verify { cardinal.configure(context, capture(parameters)) }
        return parameters.captured
    }

    @Test
    fun `collectDeviceData configures Cardinal for a non-production environment`() = runTest {
        stubSetupCompleted()

        buildSut(configuration(environment = "sandbox")).collectDeviceData()

        val parameters = captureParameters()
        assertEquals(CardinalEnvironment.STAGING, parameters.environment)
        assertEquals(CardinalThreeDSecureProvider.REQUEST_TIMEOUT_MS, parameters.requestTimeout)
        assertEquals(CardinalThreeDSecureProvider.CHALLENGE_TIMEOUT_MINUTES, parameters.challengeTimeout)
        assertTrue(parameters.isEnableDFSync)
        assertTrue(parameters.isEnableLogging)
        assertEquals(CardinalUiType.BOTH, parameters.uiType)
    }

    @Test
    fun `collectDeviceData configures Cardinal for production with logging disabled`() = runTest {
        stubSetupCompleted()

        buildSut(configuration(environment = "production")).collectDeviceData()

        val parameters = captureParameters()
        assertEquals(CardinalEnvironment.PRODUCTION, parameters.environment)
        assertFalse(parameters.isEnableLogging)
    }

    @Test
    fun `collectDeviceData configures, then initializes with the 2-arg init and the configuration JWT`() =
        runTest {
            stubSetupCompleted()

            buildSut().collectDeviceData()

            verifyOrder {
                cardinal.configure(context, any())
                cardinal.init("cardinal-jwt", any<CardinalInitService>())
            }
            verify(exactly = 0) { cardinal.init(any(), any<String>(), any()) }
        }

    @Test
    fun `collectDeviceData returns the setup session id as the dfReferenceId`() = runTest {
        stubSetupCompleted(sessionId = "df-ref")

        val result = buildSut().collectDeviceData()

        assertEquals("df-ref", assertIs<DeviceDataResult.Collected>(result).dfReferenceId)
    }

    @Test
    fun `collectDeviceData with a missing JWT returns Failed without touching Cardinal`() = runTest {
        val result = buildSut(configuration(jwt = null)).collectDeviceData()

        val error = assertIs<PaymentActionError.ThreeDSecureNotConfigured>(assertIs<DeviceDataResult.Failed>(result).error)
        assertEquals(PaymentActionError.THREE_D_SECURE_NOT_CONFIGURED_MESSAGE, error.message)
        verify(exactly = 0) { cardinal.configure(any(), any()) }
        verify(exactly = 0) { cardinal.init(any(), any<CardinalInitService>()) }
    }

    @Test
    fun `collectDeviceData with an empty JWT returns Failed`() = runTest {
        val result = buildSut(configuration(jwt = "")).collectDeviceData()

        val error = assertIs<PaymentActionError.ThreeDSecureNotConfigured>(assertIs<DeviceDataResult.Failed>(result).error)
        assertEquals(PaymentActionError.THREE_D_SECURE_NOT_CONFIGURED_MESSAGE, error.message)
    }

    @Test
    fun `collectDeviceData returns Failed when Cardinal validates instead of completing setup`() = runTest {
        every { cardinal.init(any(), any<CardinalInitService>()) } answers {
            secondArg<CardinalInitService>().onValidated(null, null)
        }

        val result = buildSut().collectDeviceData()

        val error = assertIs<PaymentActionError.ThreeDSecureFailed>(assertIs<DeviceDataResult.Failed>(result).error)
        assertEquals(threeDSecureFailedMessage(CardinalThreeDSecureProvider.CARDINAL_SETUP_VALIDATION_FAILED_MESSAGE), error.message)
    }

    @Test
    fun `collectDeviceData returns Failed with Cardinal's error description when one is provided`() = runTest {
        val validateResponse = mockk<ValidateResponse> {
            every { errorDescription } returns "Invalid JWT signature"
        }
        every { cardinal.init(any(), any<CardinalInitService>()) } answers {
            secondArg<CardinalInitService>().onValidated(validateResponse, null)
        }

        val result = buildSut().collectDeviceData()

        val error = assertIs<PaymentActionError.ThreeDSecureFailed>(assertIs<DeviceDataResult.Failed>(result).error)
        assertEquals(threeDSecureFailedMessage("Invalid JWT signature"), error.message)
    }

    @Test
    fun `collectDeviceData falls back to the default message when Cardinal's error description is blank`() =
        runTest {
            val validateResponse = mockk<ValidateResponse> {
                every { errorDescription } returns "  "
            }
            every { cardinal.init(any(), any<CardinalInitService>()) } answers {
                secondArg<CardinalInitService>().onValidated(validateResponse, null)
            }

            val result = buildSut().collectDeviceData()

            val error = assertIs<PaymentActionError.ThreeDSecureFailed>(assertIs<DeviceDataResult.Failed>(result).error)
            assertEquals(threeDSecureFailedMessage(CardinalThreeDSecureProvider.CARDINAL_SETUP_VALIDATION_FAILED_MESSAGE), error.message)
        }

    @Test
    fun `collectDeviceData keeps the first result when Cardinal calls back twice`() = runTest {
        every { cardinal.init(any(), any<CardinalInitService>()) } answers {
            val service = secondArg<CardinalInitService>()
            service.onSetupCompleted("df-ref")
            service.onValidated(null, null)
        }

        val result = buildSut().collectDeviceData()

        assertEquals("df-ref", assertIs<DeviceDataResult.Collected>(result).dfReferenceId)
    }

    @Test
    fun `collectDeviceData returns Failed wrapping the cause when configure throws`() = runTest {
        val cause = InvalidInputException("bad input", Throwable())
        every { cardinal.configure(any(), any()) } throws cause

        val result = buildSut().collectDeviceData()

        val error = assertIs<PaymentActionError.ThreeDSecureFailed>(assertIs<DeviceDataResult.Failed>(result).error)
        assertEquals(threeDSecureFailedMessage("${CardinalThreeDSecureProvider.CARDINAL_SETUP_ERROR_MESSAGE} bad input"), error.message)
        assertSame(cause, error.cause)
        verify(exactly = 0) { cardinal.init(any(), any<CardinalInitService>()) }
    }

    @Test
    fun `collectDeviceData returns Failed wrapping the cause when init throws`() = runTest {
        val cause = IllegalStateException("init failed")
        every { cardinal.init(any(), any<CardinalInitService>()) } throws cause

        val result = buildSut().collectDeviceData()

        val error = assertIs<PaymentActionError.ThreeDSecureFailed>(assertIs<DeviceDataResult.Failed>(result).error)
        assertEquals(threeDSecureFailedMessage("${CardinalThreeDSecureProvider.CARDINAL_SETUP_ERROR_MESSAGE} init failed"), error.message)
        assertSame(cause, error.cause)
    }

    @Test
    fun `collectDeviceData reports the detail Cardinal puts on the cause`() = runTest {
        every { cardinal.configure(any(), any()) } throws
            InvalidInputException("InvalidInputException", Throwable("Caught in Cardinal.configure"))

        val result = buildSut().collectDeviceData()

        val error = assertIs<PaymentActionError.ThreeDSecureFailed>(assertIs<DeviceDataResult.Failed>(result).error)
        assertEquals(
            threeDSecureFailedMessage("${CardinalThreeDSecureProvider.CARDINAL_SETUP_ERROR_MESSAGE} Caught in Cardinal.configure"),
            error.message,
        )
    }

    @Test
    fun `collectDeviceData returns Failed when the configuration can't be fetched`() = runTest {
        val configurationError = IOException("No configuration")
        val sut = CardinalThreeDSecureProvider(
            context,
            MockkBraintreeClientBuilder().configurationError(configurationError).build(),
        )

        val result = sut.collectDeviceData()

        val error = assertIs<PaymentActionError.NetworkError>(assertIs<DeviceDataResult.Failed>(result).error)
        assertEquals("No configuration", error.message)
        assertSame(configurationError, error.cause)
        verify(exactly = 0) { cardinal.configure(any(), any()) }
    }

    @Test
    fun `presentChallenge without a session sets Cardinal up, then presents with itself as the registrar`() = runTest {
        stubSetupCompleted()
        val challengeResult = ChallengeResult.Completed("server-jwt")
        coEvery { challengeCoordinator.startChallenge(any(), any(), any()) } returns challengeResult
        val sut = buildSut()

        val result = sut.presentChallenge("mpi-tx-id", "challenge-payload")

        assertSame(challengeResult, result)
        coVerifyOrder {
            cardinal.configure(context, any())
            cardinal.init("cardinal-jwt", any<CardinalInitService>())
            challengeCoordinator.startChallenge("mpi-tx-id", "challenge-payload", sut)
        }
    }

    @Test
    fun `presentChallenge with a missing JWT returns Failed without presenting the challenge`() = runTest {
        val result = buildSut(configuration(jwt = null)).presentChallenge("mpi-tx-id", "challenge-payload")

        val error = assertIs<PaymentActionError.ThreeDSecureNotConfigured>(assertIs<ChallengeResult.Failed>(result).error)
        assertEquals(PaymentActionError.THREE_D_SECURE_NOT_CONFIGURED_MESSAGE, error.message)
        coVerify(exactly = 0) { challengeCoordinator.startChallenge(any(), any(), any()) }
    }

    @Test
    fun `presentChallenge returns Failed without presenting the challenge when setup fails`() = runTest {
        every { cardinal.init(any(), any<CardinalInitService>()) } answers {
            secondArg<CardinalInitService>().onValidated(null, null)
        }

        val result = buildSut().presentChallenge("mpi-tx-id", "challenge-payload")

        val error = assertIs<PaymentActionError.ThreeDSecureFailed>(assertIs<ChallengeResult.Failed>(result).error)
        assertEquals(threeDSecureFailedMessage(CardinalThreeDSecureProvider.CARDINAL_SETUP_VALIDATION_FAILED_MESSAGE), error.message)
        coVerify(exactly = 0) { challengeCoordinator.startChallenge(any(), any(), any()) }
    }

    @Test
    fun `presentChallenge continues on the device data session without setting Cardinal up again`() = runTest {
        stubSetupCompleted()
        coEvery { challengeCoordinator.startChallenge(any(), any(), any()) } returns ChallengeResult.Completed("server-jwt")
        val sut = buildSut()

        sut.collectDeviceData()
        sut.presentChallenge("mpi-tx-id", "challenge-payload")

        verify(exactly = 1) { cardinal.configure(any(), any()) }
        verify(exactly = 1) { cardinal.init(any(), any<CardinalInitService>()) }
        coVerify { challengeCoordinator.startChallenge("mpi-tx-id", "challenge-payload", sut) }
    }

    @Test
    fun `presentChallenge sets Cardinal up when device data collection failed`() = runTest {
        var initCalls = 0
        every { cardinal.init(any(), any<CardinalInitService>()) } answers {
            val service = secondArg<CardinalInitService>()
            if (++initCalls == 1) service.onValidated(null, null) else service.onSetupCompleted("df-ref")
        }
        coEvery { challengeCoordinator.startChallenge(any(), any(), any()) } returns ChallengeResult.Completed("server-jwt")
        val sut = buildSut()

        assertIs<DeviceDataResult.Failed>(sut.collectDeviceData())
        val result = sut.presentChallenge("mpi-tx-id", "challenge-payload")

        assertIs<ChallengeResult.Completed>(result)
        verify(exactly = 2) { cardinal.init(any(), any<CardinalInitService>()) }
    }

    @Test
    fun `a challenge through a new provider continues on the device data session of an earlier one`() = runTest {
        stubSetupCompleted()
        coEvery { challengeCoordinator.startChallenge(any(), any(), any()) } returns ChallengeResult.Completed("server-jwt")
        // For example, the merchant builds a new PaymentActionsClient after the Activity is recreated.
        val beforeRecreation = buildSut()
        val afterRecreation = buildSut()

        beforeRecreation.collectDeviceData()
        afterRecreation.presentChallenge("mpi-tx-id", "challenge-payload")

        verify(exactly = 1) { cardinal.configure(any(), any()) }
        verify(exactly = 1) { cardinal.init(any(), any<CardinalInitService>()) }
        coVerify { challengeCoordinator.startChallenge("mpi-tx-id", "challenge-payload", afterRecreation) }
    }

    @Test
    fun `a challenge through a new provider with equal options continues on the device data session`() = runTest {
        stubSetupCompleted()
        coEvery { challengeCoordinator.startChallenge(any(), any(), any()) } returns ChallengeResult.Completed("server-jwt")
        // A recreated Activity builds its options again: a different instance with the same values.
        fun options() = PaymentActionThreeDSecureOptions(uiType = PaymentActionThreeDSecureUiType.NATIVE)

        buildSut(options = options()).collectDeviceData()
        buildSut(options = options()).presentChallenge("mpi-tx-id", "challenge-payload")

        verify(exactly = 1) { cardinal.init(any(), any<CardinalInitService>()) }
    }

    @Test
    fun `a challenge through a provider with other options sets Cardinal up again with its own options`() = runTest {
        stubSetupCompleted()
        coEvery { challengeCoordinator.startChallenge(any(), any(), any()) } returns ChallengeResult.Completed("server-jwt")
        val nativeOnly = buildSut(options = PaymentActionThreeDSecureOptions(uiType = PaymentActionThreeDSecureUiType.NATIVE))
        val htmlOnly = buildSut(options = PaymentActionThreeDSecureOptions(uiType = PaymentActionThreeDSecureUiType.HTML))

        nativeOnly.collectDeviceData()
        htmlOnly.presentChallenge("mpi-tx-id", "challenge-payload")

        val parameters = mutableListOf<CardinalConfigurationParameters>()
        verify(exactly = 2) { cardinal.configure(context, capture(parameters)) }
        assertEquals(listOf(CardinalUiType.NATIVE, CardinalUiType.HTML), parameters.map { it.uiType })
        coVerifyOrder {
            cardinal.init(any(), any<CardinalInitService>())
            cardinal.init(any(), any<CardinalInitService>())
            challengeCoordinator.startChallenge("mpi-tx-id", "challenge-payload", htmlOnly)
        }
    }

    @Test
    fun `a challenge in a new process sets Cardinal up before presenting`() = runTest {
        stubSetupCompleted()
        coEvery { challengeCoordinator.startChallenge(any(), any(), any()) } returns ChallengeResult.Completed("server-jwt")
        buildSut().collectDeviceData()
        // A new process starts without a session, whatever the previous process had.
        CardinalThreeDSecureProvider.sessionOptions = null
        val sut = buildSut()

        sut.presentChallenge("mpi-tx-id", "challenge-payload")

        coVerifyOrder {
            cardinal.init(any(), any<CardinalInitService>())
            cardinal.init(any(), any<CardinalInitService>())
            challengeCoordinator.startChallenge("mpi-tx-id", "challenge-payload", sut)
        }
    }

    @Test
    fun `presentChallenge cleans Cardinal up after the challenge, whatever the outcome`() = runTest {
        stubSetupCompleted()
        val sut = buildSut()

        challengeOutcomes.forEach { outcome ->
            coEvery { challengeCoordinator.startChallenge(any(), any(), any()) } coAnswers {
                // Cleanup only once the challenge has ended, never while it can still start.
                verify(exactly = 0) { cardinal.cleanup() }
                outcome
            }
            sut.collectDeviceData()

            val result = sut.presentChallenge("mpi-tx-id", "challenge-payload")

            assertSame(outcome, result)
            verify(exactly = 1) { cardinal.cleanup() }
            assertNull(CardinalThreeDSecureProvider.sessionOptions)
            clearMocks(cardinal, answers = false)
        }
    }

    @Test
    fun `presentChallenge cleans Cardinal up when the challenge is canceled`() = runTest {
        stubSetupCompleted()
        coEvery { challengeCoordinator.startChallenge(any(), any(), any()) } throws CancellationException("canceled")
        val sut = buildSut()
        sut.collectDeviceData()

        assertFailsWith<CancellationException> { sut.presentChallenge("mpi-tx-id", "challenge-payload") }

        verify { cardinal.cleanup() }
        assertNull(CardinalThreeDSecureProvider.sessionOptions)
    }

    @Test
    fun `the challenge after a cleanup sets Cardinal up first, whatever the outcome`() = runTest {
        stubSetupCompleted()
        val sut = buildSut()

        challengeOutcomes.forEach { outcome ->
            clearMocks(cardinal, challengeCoordinator, answers = false)
            coEvery { challengeCoordinator.startChallenge(any(), any(), any()) } returnsMany
                listOf(outcome, ChallengeResult.Completed("server-jwt"))
            sut.collectDeviceData()

            sut.presentChallenge("mpi-tx-id", "challenge-payload")
            sut.presentChallenge("mpi-tx-id-2", "challenge-payload-2")

            coVerifyOrder {
                cardinal.init(any(), any<CardinalInitService>())
                challengeCoordinator.startChallenge("mpi-tx-id", "challenge-payload", sut)
                cardinal.cleanup()
                cardinal.init(any(), any<CardinalInitService>())
                challengeCoordinator.startChallenge("mpi-tx-id-2", "challenge-payload-2", sut)
            }
        }
    }

    @Test
    fun `presentChallenge doesn't clean Cardinal up when setup fails before the challenge`() = runTest {
        every { cardinal.init(any(), any<CardinalInitService>()) } answers {
            secondArg<CardinalInitService>().onValidated(null, null)
        }

        buildSut().presentChallenge("mpi-tx-id", "challenge-payload")

        verify(exactly = 0) { cardinal.cleanup() }
    }

    @Test
    fun `collectDeviceData never cleans Cardinal up, so the challenge can continue on its session`() = runTest {
        stubSetupCompleted()

        buildSut().collectDeviceData()

        verify(exactly = 0) { cardinal.cleanup() }
        assertNotNull(CardinalThreeDSecureProvider.sessionOptions)
    }

    @Test
    fun `the challenge watchdog outlasts Cardinal's own challenge timeout`() {
        assertTrue(
            CardinalThreeDSecureProvider.CHALLENGE_WATCHDOG_TIMEOUT.inWholeMinutes >
                CardinalThreeDSecureProvider.CHALLENGE_TIMEOUT_MINUTES
        )
    }

    private fun map(
        actionCode: CardinalActionCode?,
        serverJwt: String? = "server-jwt",
        errorDescription: String? = null,
    ) = CardinalThreeDSecureProvider.toChallengeResult(actionCode, serverJwt, errorDescription)

    private fun ChallengeResult.errorMessage(): String? =
        assertIs<PaymentActionError.ThreeDSecureFailed>(assertIs<ChallengeResult.Failed>(this).error).message

    @Test
    fun `SUCCESS and NOACTION with a server JWT complete as authenticated`() {
        listOf(CardinalActionCode.SUCCESS, CardinalActionCode.NOACTION).forEach {
            assertEquals(ChallengeResult.Completed("server-jwt", isAuthenticated = true), map(it))
        }
    }

    @Test
    fun `FAILURE with a server JWT completes as not authenticated`() {
        assertEquals(ChallengeResult.Completed("server-jwt", isAuthenticated = false), map(CardinalActionCode.FAILURE))
    }

    @Test
    fun `SUCCESS, NOACTION and FAILURE without a server JWT fail`() {
        listOf(CardinalActionCode.SUCCESS, CardinalActionCode.NOACTION, CardinalActionCode.FAILURE).forEach { code ->
            listOf(null, "").forEach { jwt ->
                val message = map(code, serverJwt = jwt).errorMessage()

                assertEquals(threeDSecureFailedMessage(CardinalThreeDSecureProvider.MISSING_SERVER_JWT_MESSAGE), message)
            }
        }
    }

    @Test
    fun `CANCEL and TIMEOUT mean the customer abandoned the challenge`() {
        assertEquals(ChallengeResult.Abandoned(), map(CardinalActionCode.CANCEL, serverJwt = null))
        assertEquals(ChallengeResult.Abandoned(isTimedOut = true), map(CardinalActionCode.TIMEOUT, serverJwt = null))
    }

    @Test
    fun `ERROR fails with Cardinal's error description`() {
        val result = map(CardinalActionCode.ERROR, errorDescription = "Invalid transition")

        assertEquals(threeDSecureFailedMessage("Invalid transition"), result.errorMessage())
    }

    @Test
    fun `ERROR without an error description fails with the default message`() {
        listOf(null, " ").forEach { description ->
            val result = map(CardinalActionCode.ERROR, errorDescription = description)

            assertEquals(threeDSecureFailedMessage(CardinalThreeDSecureProvider.CHALLENGE_ERROR_MESSAGE), result.errorMessage())
        }
    }

    @Test
    fun `a missing action code fails as unrecognized`() {
        val message = map(actionCode = null).errorMessage()

        assertTrue(message!!.startsWith(threeDSecureFailedMessage(CardinalThreeDSecureProvider.UNRECOGNIZED_ACTION_CODE_MESSAGE)))
    }

    @Test
    fun `register builds Cardinal's observer on the shell activity`() {
        buildSut().register(activity) {}

        assertSame(activity, observerActivity)
    }

    @Test
    fun `the starter continues the challenge with Cardinal through the registered observer`() {
        buildSut().register(activity) {}.start("mpi-tx-id", "challenge-payload")

        verify { cardinal.cca_continue("mpi-tx-id", "challenge-payload", observer) }
    }

    @Test
    fun `the starter throws when Cardinal rejects the challenge`() {
        val cause = InvalidInputException("invalid payload", Throwable())
        every { cardinal.cca_continue(any(), any(), any<CardinalChallengeObserver>()) } throws cause

        val starter = buildSut().register(activity) {}

        assertSame(cause, assertFailsWith<InvalidInputException> { starter.start("mpi-tx-id", "challenge-payload") })
    }

    @Test
    fun `Cardinal's verdict reaches onResult as a ChallengeResult`() {
        var result: ChallengeResult? = null
        buildSut().register(activity) { result = it }
        val validateResponse = mockk<ValidateResponse> {
            every { actionCode } returns CardinalActionCode.SUCCESS
            every { errorDescription } returns null
        }

        receiver!!.onValidated(mockk<Context>(), validateResponse, "server-jwt")

        assertEquals(ChallengeResult.Completed("server-jwt"), result)
    }

    @Test
    fun `a verdict without a ValidateResponse reaches onResult as a failure`() {
        var result: ChallengeResult? = null
        buildSut().register(activity) { result = it }

        receiver!!.onValidated(mockk<Context>(), null, null)

        assertIs<ChallengeResult.Failed>(result)
    }
}
