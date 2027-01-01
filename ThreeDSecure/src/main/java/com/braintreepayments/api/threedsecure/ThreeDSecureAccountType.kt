package com.braintreepayments.api.threedsecure

enum class ThreeDSecureAccountType(
    internal val stringValue: String,
) {
    CREDIT("credit"),
    DEBIT("debit"),
}
