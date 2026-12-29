package com.braintreepayments.api.paymentactions

import java.io.IOException

/** A [PaymentActionError.NetworkError] like the one the service returns for an HTTP failure with [message]. */
internal fun networkError(message: String = "Network error") =
    PaymentActionError.NetworkError(message, IOException(message))

/** The message an [PaymentActionError.InvalidResponse] has for [reason]. */
internal fun invalidResponseMessage(reason: String) = PaymentActionError.INVALID_RESPONSE_PREFIX + reason

/** The message a [PaymentActionError.ThreeDSecureFailed] has for [reason]. */
internal fun threeDSecureFailedMessage(reason: String) = PaymentActionError.THREE_D_SECURE_FAILED_PREFIX + reason
