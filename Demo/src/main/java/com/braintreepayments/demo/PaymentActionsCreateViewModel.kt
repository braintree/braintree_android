package com.braintreepayments.demo

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PaymentActionsCreateViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(PaymentActionsCreateUiState())
    val uiState: StateFlow<PaymentActionsCreateUiState> = _uiState.asStateFlow()

    fun createPaymentAction() {
        if (_uiState.value.isCreating) return
        _uiState.update {
            it.copy(
                isCreating = true,
                errorMessage = null,
                clientToken = null,
                paymentActionId = null,
                status = null,
            )
        }

        val state = _uiState.value

        // Each create call mints a new single use client token bound to a new payment action.
        // Any backend failure (network, HTTP, malformed JSON) is shown on screen, not thrown.
        @Suppress("TooGenericExceptionCaught")
        viewModelScope.launch {
            try {
                val created = state.flow.backend.createPaymentAction(
                    getApplication(),
                    state.confirmationMethod,
                    state.captureMethod,
                )
                _uiState.update {
                    it.copy(
                        isCreating = false,
                        clientToken = created.clientToken,
                        paymentActionId = created.paymentActionId,
                        status = created.status,
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _uiState.update { it.copy(isCreating = false, errorMessage = error.message ?: error.toString()) }
            }
        }
    }

    fun setFlow(flow: PaymentActionsFlow) {
        _uiState.update { state ->
            if (state.isCreating || state.flow == flow) {
                state
            } else {
                state.copy(
                    flow = flow,
                    clientToken = null,
                    paymentActionId = null,
                    status = null,
                    errorMessage = null,
                )
            }
        }
    }

    fun setConfirmationMethod(method: ConfirmationMethod) {
        _uiState.update { state ->
            if (state.isCreating || state.confirmationMethod == method) {
                state
            } else {
                state.copy(
                    confirmationMethod = method,
                    clientToken = null,
                    paymentActionId = null,
                    status = null,
                    errorMessage = null,
                )
            }
        }
    }

    fun setCaptureMethod(method: CaptureMethod) {
        _uiState.update { state ->
            if (state.isCreating || state.captureMethod == method) {
                state
            } else {
                state.copy(
                    captureMethod = method,
                    clientToken = null,
                    paymentActionId = null,
                    status = null,
                    errorMessage = null,
                )
            }
        }
    }
}

data class PaymentActionsCreateUiState(
    val flow: PaymentActionsFlow = PaymentActionsFlow.CARD,
    val confirmationMethod: ConfirmationMethod = ConfirmationMethod.AUTOMATIC,
    val captureMethod: CaptureMethod = CaptureMethod.AUTOMATIC,
    val isCreating: Boolean = false,
    val clientToken: String? = null,
    val paymentActionId: String? = null,
    val status: String? = null,
    val errorMessage: String? = null,
)
