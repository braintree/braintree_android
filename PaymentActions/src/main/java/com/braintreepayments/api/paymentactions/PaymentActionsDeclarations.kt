package com.braintreepayments.api.paymentactions

import org.json.JSONObject

/**
 * Defines a payment method that can be used with [PaymentActionsService].
 */
sealed class PaymentActionRequest {

    /**
     * Produces the set of GraphQL variables needed to satisfy the GraphQL call in
     * [PaymentActionsService.setPaymentActionPaymentMethod].
     */
    internal abstract fun toGraphQLVariables(): JSONObject

    /**
     * A string representing the selection set for the GraphQL call in
     * [PaymentActionsService.setPaymentActionPaymentMethod].
     */
    internal open fun paymentActionSelectionSet(): String =
        PaymentActionsGraphQLConstants.PAYMENT_ACTION_SELECTION_SET.trimIndent()
}

/**
 * Unvaulted credit card input for a payment action.
 */
class CreditCard(
    val number: String,
    val expirationMonth: String,
    val expirationYear: String,
    val cvv: String? = null,
    val cardholderName: String? = null,
    val streetAddress: String? = null,
    val extendedAddress: String? = null,
    val locality: String? = null,
    val region: String? = null,
    val postalCode: String? = null,
    val countryCodeAlpha2: String? = null,
) : PaymentActionRequest() {

    override fun toGraphQLVariables(): JSONObject {
        return JSONObject().apply {
            streetAddress?.let { put(PaymentActionsGraphQLConstants.Keys.BILLING_ADDRESS_STREET_ADDRESS, it) }
            extendedAddress?.let { put(PaymentActionsGraphQLConstants.Keys.BILLING_ADDRESS_EXTENDED_ADDRESS, it) }
            locality?.let { put(PaymentActionsGraphQLConstants.Keys.BILLING_ADDRESS_LOCALITY, it) }
            region?.let { put(PaymentActionsGraphQLConstants.Keys.BILLING_ADDRESS_REGION, it) }
            postalCode?.let { put(PaymentActionsGraphQLConstants.Keys.BILLING_ADDRESS_POSTAL_CODE, it) }
            countryCodeAlpha2?.let {
                put(PaymentActionsGraphQLConstants.Keys.BILLING_ADDRESS_COUNTRY_CODE_ALPHA_2, it)
            }
        }.let { billingAddressFields ->
            JSONObject().apply {
                put(PaymentActionsGraphQLConstants.Keys.CREDIT_CARD_NUMBER, number)
                put(PaymentActionsGraphQLConstants.Keys.CREDIT_CARD_EXPIRATION_MONTH, expirationMonth)
                put(PaymentActionsGraphQLConstants.Keys.CREDIT_CARD_EXPIRATION_YEAR, expirationYear)
                cvv?.let { put(PaymentActionsGraphQLConstants.Keys.CREDIT_CARD_CVV, it) }
                cardholderName?.let { put(PaymentActionsGraphQLConstants.Keys.CREDIT_CARD_CARDHOLDER_NAME, it) }
                if (billingAddressFields.length() > 0) {
                    put(PaymentActionsGraphQLConstants.Keys.CREDIT_CARD_BILLING_ADDRESS, billingAddressFields)
                }
            }
        }.let { creditCardFields ->
            JSONObject().put(PaymentActionsGraphQLConstants.Keys.CREDIT_CARD, creditCardFields)
        }.let { paymentMethodDetails ->
            JSONObject().put(PaymentActionsGraphQLConstants.Keys.PAYMENT_METHOD_DETAILS, paymentMethodDetails)
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CreditCard) return false
        return number == other.number &&
            expirationMonth == other.expirationMonth &&
            expirationYear == other.expirationYear &&
            cvv == other.cvv &&
            cardholderName == other.cardholderName &&
            streetAddress == other.streetAddress &&
            extendedAddress == other.extendedAddress &&
            locality == other.locality &&
            region == other.region &&
            postalCode == other.postalCode &&
            countryCodeAlpha2 == other.countryCodeAlpha2
    }

    override fun hashCode(): Int {
        var result = number.hashCode()
        result = 31 * result + expirationMonth.hashCode()
        result = 31 * result + expirationYear.hashCode()
        result = 31 * result + (cvv?.hashCode() ?: 0)
        result = 31 * result + (cardholderName?.hashCode() ?: 0)
        result = 31 * result + (streetAddress?.hashCode() ?: 0)
        result = 31 * result + (extendedAddress?.hashCode() ?: 0)
        result = 31 * result + (locality?.hashCode() ?: 0)
        result = 31 * result + (region?.hashCode() ?: 0)
        result = 31 * result + (postalCode?.hashCode() ?: 0)
        result = 31 * result + (countryCodeAlpha2?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String {
        return "CreditCard(number='$number', expirationMonth='$expirationMonth', " +
            "expirationYear='$expirationYear', cvv=$cvv, cardholderName=$cardholderName, " +
            "streetAddress=$streetAddress, extendedAddress=$extendedAddress, locality=$locality, " +
            "region=$region, postalCode=$postalCode, countryCodeAlpha2=$countryCodeAlpha2)"
    }
}

/**
 * Type that models the shape of a payment action response.
 *
 * @property version server-assigned revision of the Payment Action, a String in the schema.
 *   `null` when not returned. Not currently used for stale-response detection.
 */
internal data class PaymentAction(
    val id: String,
    val status: PaymentActionStatus,
    val version: String? = null,
    val nextAction: NextAction? = null,
)

/**
 * The next action a Payment Action requires the client to complete, derived from the `nextAction`
 * union's `__typename` in the GraphQL response.
 *
 * An unrecognized `__typename` — a union member this SDK version doesn't know about yet — resolves
 * to [Unrecognized] rather than failing the response, since the schema is additive and new action
 * types (redirect, QR code, CVV input, etc.) may be returned before this SDK supports them.
 */
internal sealed class NextAction {

    /**
     * Device data collection must be performed; [bin] drives method selection (e.g. Cardinal setup).
     */
    data class ThreeDSecureAuthentication(val bin: String) : NextAction()

    /**
     * A 3D Secure challenge must be presented to the customer.
     *
     * @property mpiTransactionId Cardinal's transaction id. `null` when the server omits it (lookup
     *   skipped); the challenge can't be presented then.
     */
    data class ThreeDSecureChallenge(
        val acsUrl: String,
        val challengePayload: String,
        val mpiTransactionId: String?,
    ) : NextAction()

    /**
     * A `nextAction` whose `__typename` was not recognized by this SDK version.
     */
    data class Unrecognized(val typeName: String?) : NextAction()
}

/**
 * Mirrors the GraphQL `CustomerActionCompleteInput` `@oneOf` input on `signalCustomerActionComplete` —
 * exactly one case is ever encoded, enforced by the type system rather than by convention.
 */
internal sealed class CustomerCompletedAction {

    /**
     * Produces the `customerActionComplete` GraphQL variable for this completed action.
     */
    internal abstract fun toGraphQLVariables(): JSONObject

    /**
     * Signals that device data collection (the 3D Secure authentication step) has completed.
     */
    data class DeviceDataCollection(val dfReferenceId: String) : CustomerCompletedAction() {
        override fun toGraphQLVariables(): JSONObject {
            val deviceDataCollection = JSONObject()
                .put(PaymentActionsGraphQLConstants.Keys.DF_REFERENCE_ID, dfReferenceId)
            return JSONObject().put(PaymentActionsGraphQLConstants.Keys.DEVICE_DATA_COLLECTION, deviceDataCollection)
        }
    }

    /**
     * Signals that the 3D Secure challenge has completed.
     */
    data class Challenge(val cardinalAuthenticationJWT: String) : CustomerCompletedAction() {
        override fun toGraphQLVariables(): JSONObject {
            val challenge = JSONObject()
                .put(PaymentActionsGraphQLConstants.Keys.CARDINAL_AUTHENTICATION_JWT, cardinalAuthenticationJWT)
            return JSONObject().put(PaymentActionsGraphQLConstants.Keys.CHALLENGE, challenge)
        }
    }
}

/**
 * Enum of possible payment action status values.
 */
internal enum class PaymentActionStatus {
    CANCELLED,
    EXPIRED,
    PROCESSING,
    READY_FOR_CONFIRMATION,
    REQUIRES_CAPTURE,
    REQUIRES_CUSTOMER_ACTION,
    REQUIRES_PAYMENT_METHOD,
    SUCCEEDED,
    UNKNOWN,
}

/**
 * Wrapper result type for [PaymentActionsService], carrying the raw [PaymentAction]
 * returned by GraphQL.
 */
internal sealed class PaymentActionServiceResult {
    class Success(val paymentAction: PaymentAction) : PaymentActionServiceResult()
    class Failure(val error: PaymentActionError) : PaymentActionServiceResult()
}

/**
 * The result of a Payment Action operation.
 */
sealed class PaymentActionResult {
    class Completed internal constructor(val id: String) : PaymentActionResult()
    class Canceled internal constructor(val id: String) : PaymentActionResult()
    class Expired internal constructor(val id: String) : PaymentActionResult()
    class ServerActionRequired internal constructor(
        val id: String,
        val serverAction: ServerAction,
    ) : PaymentActionResult()

    class PaymentMethodRequired internal constructor(val id: String) : PaymentActionResult()
    class CustomerActionRequired internal constructor(val id: String) : PaymentActionResult()

    /**
     * The customer left the 3D Secure challenge: they canceled it, or the challenge's own time limit ran
     * out. The Payment Action is unchanged; submit the payment method again to retry.
     *
     * If the challenge stops responding, the SDK stops waiting and returns a [Failure] with
     * [PaymentActionError.ThreeDSecureTimedOut] instead.
     */
    class ThreeDSecureCanceled internal constructor(val id: String) : PaymentActionResult()

    /**
     * The operation failed. [error]'s type says what the merchant can do about it.
     */
    class Failure internal constructor(val error: PaymentActionError) : PaymentActionResult()
    class Processing internal constructor(val id: String) : PaymentActionResult()

    /**
     * The Payment Action's status was not recognized by this SDK version.
     */
    class Unrecognized internal constructor(val id: String) : PaymentActionResult()
}

/**
 * A server-driven action the merchant/SDK must perform to advance a payment action.
 */
enum class ServerAction {
    CONFIRM,
    CAPTURE,
}
