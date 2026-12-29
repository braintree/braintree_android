package com.braintreepayments.api.paymentactions

import com.braintreepayments.api.core.BraintreeException
import com.braintreepayments.api.core.ConfigurationException
import org.json.JSONException
import java.io.IOException

/**
 * An error that stopped a Payment Action operation from completing.
 *
 * Each type is a different thing the merchant can do about it. [message] and [cause] carry the detail needed
 * for debugging.
 */
sealed class PaymentActionError(
    message: String,
    cause: Throwable? = null,
) : BraintreeException(message, cause) {

    /**
     * The Payment Action response couldn't be used, for example it was missing its id or status, or a next action
     * was missing required fields. Show a generic error.
     */
    class InvalidResponse internal constructor(
        reason: String,
        cause: Throwable? = null,
    ) : PaymentActionError("$INVALID_RESPONSE_PREFIX$reason", cause)

    /**
     * The client was created with a tokenization key. Payment Actions requires a client token.
     */
    class ClientTokenRequired internal constructor() : PaymentActionError(CLIENT_TOKEN_REQUIRED_MESSAGE)

    /**
     * A previous [PaymentActionsClient.submitForPaymentAction] or [PaymentActionsClient.handleNextAction] call
     * on this client hasn't finished. Wait for it to return.
     */
    class AlreadyInProgress internal constructor(message: String) : PaymentActionError(message)

    /**
     * The merchant account isn't set up for 3D Secure. Enable 3D Secure on the account.
     */
    class ThreeDSecureNotConfigured internal constructor() :
        PaymentActionError(THREE_D_SECURE_NOT_CONFIGURED_MESSAGE)

    /**
     * The 3D Secure challenge needs the app in the foreground. Call again when the app is active.
     */
    class ForegroundRequired internal constructor() :
        PaymentActionError(ChallengeCoordinator.FOREGROUND_REQUIRED_MESSAGE)

    /**
     * The 3D Secure challenge stopped responding and the SDK stopped waiting for it. Retry.
     *
     * A customer who lets the challenge's own time limit run out gets
     * [PaymentActionResult.ThreeDSecureCanceled] instead.
     */
    class ThreeDSecureTimedOut internal constructor() :
        PaymentActionError(ChallengeCoordinator.CHALLENGE_TIMED_OUT_MESSAGE)

    /**
     * A 3D Secure step failed. Retry, or offer another payment method.
     */
    class ThreeDSecureFailed internal constructor(
        reason: String,
        cause: Throwable? = null,
    ) : PaymentActionError("$THREE_D_SECURE_FAILED_PREFIX$reason", cause)

    /**
     * The request didn't reach Braintree, the connection dropped, or the server returned an HTTP error.
     * [cause] holds the underlying error.
     */
    class NetworkError internal constructor(
        message: String,
        cause: Throwable,
    ) : PaymentActionError(message, cause)

    /**
     * [PaymentActionThreeDSecureOptions] were rejected. [message] says what to fix.
     */
    class InvalidThreeDSecureOptions internal constructor(
        message: String,
        cause: Throwable? = null,
    ) : PaymentActionError(message, cause)

    /**
     * A Payment Action's version went backwards between two fetches, which should never happen and indicates a
     * stale or out-of-order response. Not returned yet: `version` is an opaque string, so the SDK can't tell
     * whether it went backwards.
     *
     * TODO: Return this from a `clientVersion` check once the backend confirms the type and ordering guarantee of
     *  `clientVersion`, or remove it. Kept as a placeholder, as on iOS.
     */
    class VersionAnomaly internal constructor() : PaymentActionError(VERSION_ANOMALY_MESSAGE)

    internal companion object {
        const val INVALID_RESPONSE_PREFIX = "The Payment Action response was invalid: "
        const val THREE_D_SECURE_FAILED_PREFIX = "3D Secure failed: "
        const val CLIENT_TOKEN_REQUIRED_MESSAGE = "A client token must be used for Payment Actions integrations."
        const val THREE_D_SECURE_NOT_CONFIGURED_MESSAGE = "3D Secure isn't set up for this merchant account."
        const val VERSION_ANOMALY_MESSAGE = "Payment Action version decreased between fetches."

        /** The reason used when the underlying error has no message. */
        const val UNKNOWN_REASON = "Unknown reason."
        const val NETWORK_ERROR_MESSAGE = "The request to Braintree failed."
    }
}

/**
 * Maps an error from outside this module onto a [PaymentActionError], keeping its message (sent as the analytics
 * error description) and keeping it as the cause.
 *
 * Order matters: [BraintreeException] extends [IOException], so specific types are checked before
 * [IOException]. A [ConfigurationException] wraps the configuration fetch's [IOException], so its cause decides.
 */
internal fun Throwable.toPaymentActionError(): PaymentActionError = when (this) {
    is PaymentActionError -> this
    is ConfigurationException ->
        if (cause is IOException) networkError() else invalidResponse()
    is JSONException, is BraintreeException -> invalidResponse()
    is IOException -> networkError()
    else -> invalidResponse()
}

private fun Throwable.invalidResponse() =
    PaymentActionError.InvalidResponse(messageOr(PaymentActionError.UNKNOWN_REASON), this)

private fun Throwable.networkError() =
    PaymentActionError.NetworkError(messageOr(PaymentActionError.NETWORK_ERROR_MESSAGE), this)

private fun Throwable.messageOr(fallback: String) = message?.takeIf { it.isNotBlank() } ?: fallback
