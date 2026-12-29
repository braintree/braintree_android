package com.braintreepayments.api.paymentactions

import android.content.Intent
import android.os.Looper
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [RecordingShadowActivity::class])
class ChallengeShellActivityUnitTest {

    private val registrar = FakeChallengeRegistrar()
    private val tokens = mutableListOf<String>()

    @After
    fun tearDown() {
        tokens.forEach(PendingChallenges::remove)
    }

    private fun pendingChallenge() = PendingChallenge("mpi-tx-id", "challenge-payload", registrar)

    private fun register(challenge: PendingChallenge): String = PendingChallenges.add(challenge).also(tokens::add)

    private fun shell(token: String?): ActivityController<ChallengeShellActivity> {
        val intent = Intent(ApplicationProvider.getApplicationContext(), ChallengeShellActivity::class.java)
        token?.let { intent.putExtra(ChallengeShellActivity.EXTRA_TOKEN, it) }
        return Robolectric.buildActivity(ChallengeShellActivity::class.java, intent)
    }

    private fun idleMainLooper() = shadowOf(Looper.getMainLooper()).idle()

    private fun PendingChallenge.outcome(): ChallengeResult = runBlocking { withTimeout(1_000) { awaitOutcome() } }

    private fun ChallengeShellActivity.closeCalls() = Shadow.extract<RecordingShadowActivity>(this).closeCalls

    /** Ends [challenge] from a background thread, as the coordinator's watchdog or a cancellation does. */
    private fun endFromBackground(challenge: PendingChallenge, message: String) {
        Thread { challenge.complete(ChallengeResult.Failed(PaymentActionError.ThreeDSecureFailed(message))) }.apply {
            start()
            join()
        }
    }

    @Test
    fun `a shell with an unknown token finishes without touching the provider`() {
        val controller = shell("unknown-token").create()

        assertTrue(controller.get().isFinishing)
        assertTrue(registrar.registeredActivities.isEmpty())
    }

    @Test
    fun `a shell without a token finishes without touching the provider`() {
        val controller = shell(token = null).create()

        assertTrue(controller.get().isFinishing)
        assertTrue(registrar.registeredActivities.isEmpty())
    }

    @Test
    fun `a shell for a challenge that already ended finishes without touching the provider`() {
        val challenge = pendingChallenge()
        challenge.complete(ChallengeResult.Failed(PaymentActionError.ThreeDSecureFailed("handshake timed out")))

        val controller = shell(register(challenge)).create()

        assertTrue(controller.get().isFinishing)
        assertTrue(registrar.registeredActivities.isEmpty())
    }

    @Test
    fun `a new shell attaches, registers on itself, and starts the challenge once`() = runBlocking {
        val challenge = pendingChallenge()

        val controller = shell(register(challenge)).setup()
        idleMainLooper()

        challenge.awaitAttached()
        assertEquals(listOf<FragmentActivity>(controller.get()), registrar.registeredActivities)
        assertEquals(listOf("mpi-tx-id" to "challenge-payload"), registrar.starts)
        assertEquals(PendingChallenge.State.ISSUED, challenge.state)
        assertFalse(controller.get().isFinishing)
    }

    @Test
    fun `a recreated shell registers again but never starts the challenge again`() {
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).setup()
        idleMainLooper()

        controller.recreate()
        idleMainLooper()

        assertEquals(2, registrar.registeredActivities.size)
        assertSame(controller.get(), registrar.registeredActivities.last())
        assertEquals(1, registrar.starts.size)
        // A configuration change isn't the customer leaving.
        assertEquals(PendingChallenge.State.ISSUED, challenge.state)
    }

    @Test
    fun `a shell attaching to a challenge that was attached but never started starts it`() {
        val challenge = pendingChallenge()
        // A previous shell attached, then was destroyed before its posted start ran.
        challenge.attach()

        shell(register(challenge)).setup()
        idleMainLooper()

        assertEquals(1, registrar.starts.size)
        assertEquals(PendingChallenge.State.ISSUED, challenge.state)
    }

    @Test
    fun `the provider's verdict ends the challenge and closes the shell`() {
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).setup()
        idleMainLooper()

        registrar.deliver(ChallengeResult.Completed("server-jwt"))
        idleMainLooper()

        assertEquals(ChallengeResult.Completed("server-jwt"), challenge.outcome())
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun `a verdict delivered on a background thread closes the shell`() {
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).setup()
        idleMainLooper()

        Thread { registrar.deliver(ChallengeResult.Completed("server-jwt")) }.apply {
            start()
            join()
        }
        idleMainLooper()

        assertEquals(ChallengeResult.Completed("server-jwt"), challenge.outcome())
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun `the shell closes when the challenge ends elsewhere, such as the coordinator's watchdog`() {
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).setup()
        idleMainLooper()

        challenge.complete(ChallengeResult.Failed(PaymentActionError.ThreeDSecureFailed("timed out")))
        idleMainLooper()

        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun `finishing the shell before a verdict reports the challenge abandoned`() {
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).setup()
        idleMainLooper()

        controller.get().finish()
        controller.pause().stop().destroy()

        assertEquals(ChallengeResult.Abandoned(), challenge.outcome())
    }

    @Test
    fun `a back press before the challenge starts reports it abandoned without starting it`() {
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).create()

        // The start is posted to run after onCreate; the back press lands first.
        controller.get().onBackPressedDispatcher.onBackPressed()
        idleMainLooper()
        controller.destroy()

        assertTrue(registrar.starts.isEmpty())
        assertEquals(ChallengeResult.Abandoned(), challenge.outcome())
    }

    @Test
    fun `a provider that can't start the challenge ends it as Failed and closes the shell`() {
        val cause = IllegalStateException("invalid transaction id")
        registrar.startError = cause
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).setup()

        idleMainLooper()

        val error = assertIs<PaymentActionError.ThreeDSecureFailed>(assertIs<ChallengeResult.Failed>(challenge.outcome()).error)
        assertEquals(threeDSecureFailedMessage(ChallengeShellActivity.CHALLENGE_START_FAILED_MESSAGE), error.message)
        assertSame(cause, error.cause)
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun `the shell claims the challenge before starting it`() {
        val challenge = pendingChallenge()
        var stateWhenStarted: PendingChallenge.State? = null
        registrar.onStart = { stateWhenStarted = challenge.state }

        shell(register(challenge)).setup()
        idleMainLooper()

        // Already ISSUED when the provider is called: a concurrent complete() either wins before the
        // claim, and the start is skipped, or lands after it, never between the check and the start.
        assertEquals(PendingChallenge.State.ISSUED, stateWhenStarted)
    }

    @Test
    fun `a challenge that ends on another thread before the posted start runs is never started`() {
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).create()

        // For example, handleNextAction canceled on a background dispatcher right after the shell attached.
        Thread { challenge.complete(ChallengeResult.Failed(PaymentActionError.ThreeDSecureFailed("interrupted"))) }.apply {
            start()
            join()
        }
        idleMainLooper()

        assertTrue(registrar.starts.isEmpty())
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun `the provider's challenge screen, launched through the result registry, reaches the shell's startActivityForResult`() {
        // Pins androidx.activity's routing: if an upgrade stops calling startActivityForResult, this fails.
        registrar.launchScreenThroughRegistry = true
        val challenge = pendingChallenge()

        val controller = shell(register(challenge)).setup()
        idleMainLooper()

        val launched = shadowOf(controller.get()).nextStartedActivityForResult
        assertEquals(CHALLENGE_SCREEN_ACTION, launched.intent.action)
        assertEquals(launched.requestCode, challenge.challengeScreenRequestCode)
    }

    @Test
    fun `a plain startActivity from the shell isn't taken for the challenge screen`() {
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).setup()
        idleMainLooper()

        controller.get().startActivity(Intent(CHALLENGE_SCREEN_ACTION))

        assertNull(challenge.challengeScreenRequestCode)
    }

    @Test
    fun `when the watchdog ends the challenge, the challenge screen is finished before the shell`() {
        registrar.launchScreenThroughRegistry = true
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).setup()
        idleMainLooper()

        endFromBackground(challenge, ChallengeCoordinator.CHALLENGE_TIMED_OUT_MESSAGE)
        idleMainLooper()

        val requestCode = challenge.challengeScreenRequestCode!!
        assertEquals(listOf("finishActivity($requestCode)", "finish"), controller.get().closeCalls())
    }

    @Test
    fun `when handleNextAction is canceled mid-challenge, the challenge screen is finished before the shell`() {
        registrar.launchScreenThroughRegistry = true
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).setup()
        idleMainLooper()

        endFromBackground(challenge, ChallengeCoordinator.CHALLENGE_INTERRUPTED_MESSAGE)
        idleMainLooper()

        val requestCode = challenge.challengeScreenRequestCode!!
        assertEquals(listOf("finishActivity($requestCode)", "finish"), controller.get().closeCalls())
    }

    @Test
    fun `a shell recreated during the challenge still finishes the challenge screen`() {
        registrar.launchScreenThroughRegistry = true
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).setup()
        idleMainLooper()
        val requestCode = challenge.challengeScreenRequestCode!!

        // A rotation while Cardinal's screen is up, then the watchdog ends the challenge.
        controller.recreate()
        idleMainLooper()
        endFromBackground(challenge, ChallengeCoordinator.CHALLENGE_TIMED_OUT_MESSAGE)
        idleMainLooper()

        assertEquals(listOf("finishActivity($requestCode)", "finish"), controller.get().closeCalls())
    }

    @Test
    fun `a shell that never launched a challenge screen just finishes when the challenge ends`() {
        val challenge = pendingChallenge()
        val controller = shell(register(challenge)).setup()
        idleMainLooper()

        endFromBackground(challenge, ChallengeCoordinator.CHALLENGE_TIMED_OUT_MESSAGE)
        idleMainLooper()

        assertEquals(listOf("finish"), controller.get().closeCalls())
    }

    /**
     * A [ChallengeRegistrar] that records what the shell does and lets a test deliver the provider's verdict.
     */
    private class FakeChallengeRegistrar : ChallengeRegistrar {
        val registeredActivities = mutableListOf<FragmentActivity>()
        val starts = mutableListOf<Pair<String, String>>()
        var startError: RuntimeException? = null
        var onStart: (() -> Unit)? = null

        /** Launches a challenge screen for a result the way Cardinal does, through the Activity's result registry. */
        var launchScreenThroughRegistry = false
        private var onResult: ((ChallengeResult) -> Unit)? = null

        override fun register(activity: FragmentActivity, onResult: (ChallengeResult) -> Unit): ChallengeStarter {
            registeredActivities += activity
            this.onResult = onResult
            val launcher = if (launchScreenThroughRegistry) {
                activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
            } else {
                null
            }
            return ChallengeStarter { transactionId, payload ->
                onStart?.invoke()
                startError?.let { throw it }
                starts += transactionId to payload
                launcher?.launch(Intent(CHALLENGE_SCREEN_ACTION))
            }
        }

        fun deliver(result: ChallengeResult) {
            onResult!!.invoke(result)
        }
    }

    private companion object {
        const val CHALLENGE_SCREEN_ACTION = "com.example.CHALLENGE_SCREEN"
    }
}
