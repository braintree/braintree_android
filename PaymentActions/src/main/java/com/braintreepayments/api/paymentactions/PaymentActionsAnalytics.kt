package com.braintreepayments.api.paymentactions

internal object PaymentActionsAnalytics {
    const val SET_PAYMENT_ACTION_PAYMENT_METHOD_STARTED =
        "payment-actions:set-payment-action-payment-method:started"
    const val SET_PAYMENT_ACTION_PAYMENT_METHOD_SUCCEEDED =
        "payment-actions:set-payment-action-payment-method:succeeded"
    const val SET_PAYMENT_ACTION_PAYMENT_METHOD_FAILED =
        "payment-actions:set-payment-action-payment-method:failed"

    // 3D Secure Lifecycle Events
    const val VERIFY_STARTED = "payment-actions:verify:started"

    /**
     * The SDK finished its 3DS steps without an error. This is not an authentication or payment result:
     * a failed authentication (Cardinal FAILURE) still ends here, since the server makes the final call.
     */
    const val VERIFY_SUCCEEDED = "payment-actions:verify:succeeded"
    const val VERIFY_FAILED = "payment-actions:verify:failed"

    /** Includes Cardinal TIMEOUT, which some devices report for a back press. iOS reports a timeout as failed. */
    const val VERIFY_CANCELED = "payment-actions:verify:canceled"

    // Device Data Collection Events
    const val DEVICE_DATA_COLLECTION_STARTED = "payment-actions:device-data-collection:started"
    const val DEVICE_DATA_COLLECTION_SUCCEEDED = "payment-actions:device-data-collection:succeeded"
    const val DEVICE_DATA_COLLECTION_FAILED = "payment-actions:device-data-collection:failed"

    // 3D Secure Challenge Events
    const val CHALLENGE_SUCCEEDED = "payment-actions:verify:challenge:succeeded"
    const val CHALLENGE_FAILED = "payment-actions:verify:challenge:failed"
}
