package com.braintreepayments.api.googlepay

import android.content.Context
import com.braintreepayments.api.core.Configuration
import com.braintreepayments.api.googlepay.GooglePayReadinessResult.NotReadyToPay
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.tasks.Task
import com.google.android.gms.wallet.IsReadyToPayRequest
import com.google.android.gms.wallet.PaymentData
import com.google.android.gms.wallet.Wallet
import com.google.android.gms.wallet.Wallet.WalletOptions
import com.google.android.gms.wallet.WalletConstants
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

internal class GooglePayInternalClient {
    suspend fun isReadyToPay(
        context: Context,
        configuration: Configuration,
        isReadyToPayRequest: IsReadyToPayRequest,
    ): GooglePayReadinessResult =
        suspendCoroutine { continuation ->
            val paymentsClient =
                Wallet.getPaymentsClient(
                    context,
                    WalletOptions
                        .Builder()
                        .setEnvironment(getGooglePayEnvironment(configuration))
                        .build(),
                )
            paymentsClient
                .isReadyToPay(isReadyToPayRequest)
                .addOnCompleteListener { task: Task<Boolean> ->
                    try {
                        val isReady = task.getResult(ApiException::class.java)
                        if (isReady) {
                            continuation.resume(GooglePayReadinessResult.ReadyToPay)
                        } else {
                            continuation.resume(NotReadyToPay(null))
                        }
                    } catch (e: ApiException) {
                        continuation.resume(NotReadyToPay(e))
                    }
                }
        }

    fun loadPaymentData(
        context: Context,
        params: GooglePayPaymentAuthRequestParams,
    ): Task<PaymentData> {
        val paymentsClient =
            Wallet.getPaymentsClient(
                context,
                WalletOptions.Builder().setEnvironment(params.googlePayEnvironment).build(),
            )
        return paymentsClient.loadPaymentData(params.paymentDataRequest)
    }

    private fun getGooglePayEnvironment(configuration: Configuration): Int =
        if ("production" == configuration.googlePayEnvironment) {
            WalletConstants.ENVIRONMENT_PRODUCTION
        } else {
            WalletConstants.ENVIRONMENT_TEST
        }
}
