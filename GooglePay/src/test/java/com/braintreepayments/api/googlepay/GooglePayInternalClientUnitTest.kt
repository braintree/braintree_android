package com.braintreepayments.api.googlepay

import android.app.Activity
import android.content.Context
import com.braintreepayments.api.core.Configuration
import com.braintreepayments.api.testutils.Fixtures
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Status
import com.google.android.gms.tasks.OnCompleteListener
import com.google.android.gms.tasks.OnFailureListener
import com.google.android.gms.tasks.OnSuccessListener
import com.google.android.gms.tasks.Task
import com.google.android.gms.wallet.IsReadyToPayRequest
import com.google.android.gms.wallet.PaymentsClient
import com.google.android.gms.wallet.Wallet
import com.google.android.gms.wallet.WalletConstants
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.concurrent.Executor
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
class GooglePayInternalClientUnitTest {
    // Ref: https://stackoverflow.com/a/75834762
    abstract class MockBooleanTask : Task<Boolean>() {
        override fun addOnFailureListener(p0: OnFailureListener): Task<Boolean> = this

        override fun addOnFailureListener(
            p0: Activity,
            p1: OnFailureListener,
        ): Task<Boolean> = this

        override fun addOnFailureListener(
            p0: Executor,
            p1: OnFailureListener,
        ): Task<Boolean> = this

        override fun getException(): Exception? = null

        override fun isCanceled(): Boolean = false

        override fun isComplete(): Boolean = true

        override fun isSuccessful(): Boolean = true

        override fun addOnSuccessListener(
            p0: Executor,
            p1: OnSuccessListener<in Boolean>,
        ): Task<Boolean> = this

        override fun addOnSuccessListener(
            p0: Activity,
            p1: OnSuccessListener<in Boolean>,
        ): Task<Boolean> = this

        override fun addOnSuccessListener(p0: OnSuccessListener<in Boolean>): Task<Boolean> = this

        override fun addOnCompleteListener(p0: OnCompleteListener<Boolean>): Task<Boolean> {
            p0.onComplete(this)
            return this
        }
    }

    class SuccessfulBooleanTask(
        private val result: Boolean,
    ) : MockBooleanTask() {
        override fun getResult(): Boolean = result

        override fun <X : Throwable?> getResult(p0: Class<X>): Boolean = result
    }

    class FailingBooleanTask(
        private val apiException: ApiException,
    ) : MockBooleanTask() {
        override fun getResult(): Boolean = false

        override fun <X : Throwable?> getResult(p0: Class<X>): Boolean = throw apiException
    }

    private lateinit var context: Context
    private lateinit var isReadyToPayCallback: GooglePayIsReadyToPayCallback
    private lateinit var paymentsClient: PaymentsClient
    private lateinit var isReadyToPayRequest: IsReadyToPayRequest

    @BeforeEach
    fun beforeEach() {
        mockkStatic(Wallet::class)
        context = mockk(relaxed = true)
        isReadyToPayCallback = mockk(relaxed = true)
        paymentsClient = mockk()
        isReadyToPayRequest = IsReadyToPayRequest.fromJson("{}")
    }

    @Test
    fun `isReadyToPay requests Test Wallet environment when configuration environment is Sandbox`() =
        runTest {
            val configuration = Configuration.fromJson(Fixtures.CONFIGURATION_WITH_GOOGLE_PAY)
            every { paymentsClient.isReadyToPay(isReadyToPayRequest) } returns SuccessfulBooleanTask(true)

            val walletOptionsSlot = slot<Wallet.WalletOptions>()
            every { Wallet.getPaymentsClient(any<Context>(), capture(walletOptionsSlot)) } returns paymentsClient

            val sut = GooglePayInternalClient()
            sut.isReadyToPay(context, configuration, isReadyToPayRequest)
            advanceUntilIdle()

            assertEquals(WalletConstants.ENVIRONMENT_TEST, walletOptionsSlot.captured.environment)
        }

    @Test
    fun `isReadyToPay requests Production Wallet environment when configuration environment is Production`() =
        runTest {
            val configuration =
                Configuration.fromJson(Fixtures.CONFIGURATION_WITH_GOOGLE_PAY_PRODUCTION)
            every { paymentsClient.isReadyToPay(isReadyToPayRequest) } returns SuccessfulBooleanTask(true)

            val walletOptionsSlot = slot<Wallet.WalletOptions>()
            every { Wallet.getPaymentsClient(any<Context>(), capture(walletOptionsSlot)) } returns paymentsClient

            val sut = GooglePayInternalClient()
            sut.isReadyToPay(context, configuration, isReadyToPayRequest)

            assertEquals(WalletConstants.ENVIRONMENT_PRODUCTION, walletOptionsSlot.captured.environment)
        }

    @Test
    fun `isReadyToPay forwards success result to callback`() =
        runTest {
            val configuration = Configuration.fromJson(Fixtures.CONFIGURATION_WITH_GOOGLE_PAY)
            every { Wallet.getPaymentsClient(any<Context>(), any()) } returns paymentsClient

            every { paymentsClient.isReadyToPay(isReadyToPayRequest) } returns
                SuccessfulBooleanTask(
                    true,
                )

            val sut = GooglePayInternalClient()
            val result = sut.isReadyToPay(context, configuration, isReadyToPayRequest)
            assertTrue(result is GooglePayReadinessResult.ReadyToPay)
        }

    @Test
    fun `isReadyToPay forwards failure result to callback`() =
        runTest {
            val configuration = Configuration.fromJson(Fixtures.CONFIGURATION_WITH_GOOGLE_PAY)
            every { Wallet.getPaymentsClient(any<Context>(), any()) } returns paymentsClient

            val expectedError = ApiException(Status.RESULT_INTERNAL_ERROR)
            val failedTask: Task<Boolean> = FailingBooleanTask(expectedError)
            every { paymentsClient.isReadyToPay(isReadyToPayRequest) } returns failedTask

            val sut = GooglePayInternalClient()
            val result = sut.isReadyToPay(context, configuration, isReadyToPayRequest)
            assertTrue(result is GooglePayReadinessResult.NotReadyToPay)
            assertSame((result as GooglePayReadinessResult.NotReadyToPay).error, expectedError)
        }
}
