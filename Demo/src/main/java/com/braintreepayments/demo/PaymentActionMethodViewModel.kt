package com.braintreepayments.demo

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.braintreepayments.api.paymentactions.PaymentActionRequest
import com.braintreepayments.api.paymentactions.PaymentActionResult
import com.braintreepayments.api.paymentactions.PaymentActionsClient
import com.braintreepayments.api.paymentactions.ServerAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * Owns the method agnostic submit -> branch -> handleNextAction loop driven by [PaymentActionResult].
 * Subclasses capture payment method details, build a [PaymentActionRequest], and call [submit].
 *
 * The client's callback overloads are intentionally not used: they launch into the client's own
 * scope without error handling and the service's getPaymentAction is still a stub that throws
 * NotImplementedError (an Error, not an Exception).
 */
class PaymentActionMethodViewModel(
    application: Application,
    savedStateHandle: SavedStateHandle,
) : AndroidViewModel(application) {

    private val clientToken: String = requireNotNull(savedStateHandle[ARG_CLIENT_TOKEN])
    val paymentActionId: String = savedStateHandle.get<String>(ARG_PAYMENT_ACTION_ID).orEmpty()
    private val flow: PaymentActionsFlow = savedStateHandle[ARG_FLOW] ?: PaymentActionsFlow.CARD
    private val confirmationMethod: ConfirmationMethod =
        savedStateHandle[ARG_CONFIRMATION_METHOD] ?: ConfirmationMethod.AUTOMATIC

    private val _flowState = MutableStateFlow<PaymentActionFlowState>(PaymentActionFlowState.Idle)
    val flowState: StateFlow<PaymentActionFlowState> = _flowState.asStateFlow()

    private val _events = Channel<PaymentActionMethodEvent>(Channel.BUFFERED)
    val events: Flow<PaymentActionMethodEvent> = _events.receiveAsFlow()

    private var paymentActionsClient: PaymentActionsClient? = null
    private var inFlight: Job? = null

    fun submit(request: PaymentActionRequest) {
        if (inFlight?.isActive == true) return
        inFlight = viewModelScope.launch { route(runCatchingErrors { driveToOutcome(request) }) }
    }

    fun advance() {
        if (inFlight?.isActive == true) return
        showProgress(R.string.payment_actions_progress_next_action)
        inFlight = viewModelScope.launch { route(runCatchingErrors { client().handleNextAction() }) }
    }

    /**
     * Runs one payment from submission to an outcome, playing the merchant for MANUAL confirmation,
     * After every confirm it re-enters via handleNextAction
     * instead of assuming the payment completed, since a confirm can need 3DS too.
     */
    @Suppress("SwallowedException")
    private suspend fun driveToOutcome(request: PaymentActionRequest): PaymentActionResult {
        showProgress(R.string.payment_actions_progress_submitting)
        var result = client().submitForPaymentAction(request)
        var isSubmitResult = true

        repeat(MAX_STEPS) {
            val current = result
            when {
                current is PaymentActionResult.ServerActionRequired &&
                    current.serverAction == ServerAction.CONFIRM &&
                    confirmationMethod == ConfirmationMethod.MANUAL -> {
                    showProgress(R.string.payment_actions_progress_confirming)
                    try {
                        flow.backend.confirm(getApplication(), current.id)
                    } catch (notSupported: UnsupportedOperationException) {
                        // This backend can't confirm yet: hand off to the merchant instead.
                        return current
                    }
                    showProgress(R.string.payment_actions_progress_continuing)
                    result = client().handleNextAction()
                    isSubmitResult = false
                }

                // A result from handleNextAction is final here: the SDK already drove what it can,
                // so calling it again would loop without making progress.
                isSubmitResult && (
                    current is PaymentActionResult.CustomerActionRequired ||
                        current is PaymentActionResult.Processing
                    ) -> {
                    showProgress(R.string.payment_actions_progress_next_action)
                    result = client().handleNextAction()
                    isSubmitResult = false
                }

                else -> return current
            }
        }
        return result
    }

    private fun showProgress(@StringRes message: Int) {
        _flowState.value = PaymentActionFlowState.Submitting(message)
    }

    // Constructed on first use, inside runCatchingErrors: BraintreeClient construction parses the
    // authorization (throws on a malformed token) and overwrites the global MerchantRepository.
    private fun client(): PaymentActionsClient {
        return paymentActionsClient ?: PaymentActionsClient(getApplication(), clientToken).also {
            paymentActionsClient = it
        }
    }

    // Throwable, not Exception: PaymentActionsService.getPaymentAction is a stub that throws
    // NotImplementedError (an Error); the demo must surface it, not crash.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun runCatchingErrors(block: suspend () -> PaymentActionResult): PaymentActionResult {
        return try {
            block()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (t: Throwable) {
            PaymentActionResult.Failure(t)
        }
    }

    private suspend fun route(result: PaymentActionResult) {
        when (result) {
            is PaymentActionResult.Completed ->
                _events.send(PaymentActionMethodEvent.Terminal(STATE_COMPLETED, result.id))
            is PaymentActionResult.Canceled ->
                _events.send(PaymentActionMethodEvent.Terminal(STATE_CANCELED, result.id))
            is PaymentActionResult.Expired ->
                _events.send(PaymentActionMethodEvent.Terminal(STATE_EXPIRED, result.id))
            is PaymentActionResult.Unrecognized ->
                _events.send(PaymentActionMethodEvent.Terminal(STATE_UNRECOGNIZED, result.id))
            is PaymentActionResult.Failure -> _events.send(
                PaymentActionMethodEvent.Terminal(
                    STATE_FAILURE,
                    "",
                    result.error.message ?: result.error.toString()
                )
            )
            is PaymentActionResult.ServerActionRequired ->
                _events.send(PaymentActionMethodEvent.ServerActionRequired(result.id, result.serverAction))
            is PaymentActionResult.PaymentMethodRequired -> {
                _flowState.value = PaymentActionFlowState.PaymentMethodRequired(result.id)
                _events.send(PaymentActionMethodEvent.PaymentMethodRequired(result.id))
            }
            is PaymentActionResult.CustomerActionRequired -> {
                _flowState.value = PaymentActionFlowState.CustomerActionRequired(result.id)
                _events.send(PaymentActionMethodEvent.CustomerActionRequired(result.id))
            }
            // The customer left the 3DS challenge; submitting the card again retries it.
            is PaymentActionResult.ThreeDSecureCanceled -> {
                _flowState.value = PaymentActionFlowState.ThreeDSecureCanceled(result.id)
                _events.send(PaymentActionMethodEvent.PaymentMethodRequired(result.id))
            }
            is PaymentActionResult.Processing -> _flowState.value = PaymentActionFlowState.Processing(result.id)
        }
    }

    companion object {
        const val ARG_CLIENT_TOKEN = "clientToken"
        const val ARG_PAYMENT_ACTION_ID = "paymentActionId"
        const val ARG_FLOW = "flow"
        const val ARG_CONFIRMATION_METHOD = "confirmationMethod"

        private const val MAX_STEPS = 5

        const val STATE_COMPLETED = "COMPLETED"
        const val STATE_CANCELED = "CANCELED"
        const val STATE_EXPIRED = "EXPIRED"
        const val STATE_FAILURE = "FAILURE"
        const val STATE_UNRECOGNIZED = "UNRECOGNIZED"
        const val STATE_SERVER_ACTION_REQUIRED = "SERVER_ACTION_REQUIRED"
    }
}

sealed class PaymentActionMethodEvent {
    class PaymentMethodRequired(val id: String) : PaymentActionMethodEvent()
    class CustomerActionRequired(val id: String) : PaymentActionMethodEvent()
    class ServerActionRequired(val id: String, val serverAction: ServerAction) : PaymentActionMethodEvent()
    class Terminal(val state: String, val id: String, val detail: String = "") : PaymentActionMethodEvent()
}
