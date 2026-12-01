package com.braintreepayments.demo.paymentactions.mock

import android.content.Context
import com.braintreepayments.demo.CaptureMethod
import com.braintreepayments.demo.ConfirmationMethod
import com.braintreepayments.demo.CreatedPaymentAction
import com.braintreepayments.demo.FetchClientTokenResult
import com.braintreepayments.demo.Merchant
import com.braintreepayments.demo.PaymentActionsBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * TODO: Remove once the Payment Actions backend is ready.
 *
 * The real SDK and real Cardinal, with only the Payment Actions server stubbed.
 * Uses a regular client token from the sample merchant, since the server-created Payment Action isn't available yet.
 *
 * An `object` so the create screen and the card screen share one stub.
 */
object HybridPaymentActionsBackend : PaymentActionsBackend {

    private val stub by lazy { HybridPaymentActionsStub() }

    override suspend fun createPaymentAction(
        context: Context,
        confirmationMethod: ConfirmationMethod,
        captureMethod: CaptureMethod,
    ): CreatedPaymentAction {
        val clientToken = fetchClientToken(context)
        return withContext(Dispatchers.IO) { stub.begin(clientToken, confirmationMethod, captureMethod) }
    }

    override suspend fun confirm(context: Context, paymentActionId: String) {
        withContext(Dispatchers.IO) { stub.confirm(paymentActionId) }
    }

    private suspend fun fetchClientToken(context: Context): String =
        suspendCancellableCoroutine { continuation ->
            Merchant().fetchClientToken(context) { result ->
                when (result) {
                    is FetchClientTokenResult.Success -> continuation.resume(result.clientToken)
                    is FetchClientTokenResult.Error -> continuation.resumeWithException(result.error)
                }
            }
        }
}
