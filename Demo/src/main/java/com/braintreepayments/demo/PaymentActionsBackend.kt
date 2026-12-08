package com.braintreepayments.demo

import android.content.Context

/**
 * The merchant's server: the only part of a Payment Actions integration the app doesn't own. It
 * creates the Payment Action and, for MANUAL confirmation, confirms it.
 *
 * The SDK calls stay in [PaymentActionMethodViewModel], so swapping the backend never changes the
 * journey on screen.
 *
 * TODO: This interface only exists so the 3DS flow can use the stubbed backend. Once the Payment
 *  Actions backend is ready and the `paymentactions/mock` package is deleted, [PaymentActionsMerchant]
 *  is the only implementation: delete this interface (moving [CreatedPaymentAction] next to
 *  [PaymentActionsMerchant]) and call [PaymentActionsMerchant] directly.
 */
interface PaymentActionsBackend {

    suspend fun createPaymentAction(
        context: Context,
        confirmationMethod: ConfirmationMethod,
        captureMethod: CaptureMethod,
    ): CreatedPaymentAction

    /** Plays the merchant server confirming the Payment Action. */
    suspend fun confirm(context: Context, paymentActionId: String)
}

/** A new Payment Action and the single-use client token bound to it. */
data class CreatedPaymentAction(
    val clientToken: String,
    val paymentActionId: String,
    val status: String,
)
