package com.braintreepayments.api.paypalsavedpaymentmethod.state

import android.content.Context
import androidx.annotation.DrawableRes
import com.braintreepayments.api.paypalsavedpaymentmethod.R
import com.braintreepayments.api.paypalsavedpaymentmethod.model.PayPalSavedPaymentMethod
import com.braintreepayments.api.paypalsavedpaymentmethod.model.PayPalSavedPaymentMethodType

// Card and bank products with a subtype (e.g. PayPal Debit) show their label, not the last digits.
private val PayPalSavedPaymentMethod.showsLastDigits: Boolean
    get() = (type == PayPalSavedPaymentMethodType.CARD || type == PayPalSavedPaymentMethodType.BANK) &&
        subtype == null && !lastDigits.isNullOrBlank()

/** The generic card or bank icon, or `null` when the label is shown instead. */
@DrawableRes
internal fun PayPalSavedPaymentMethod.iconRes(): Int? = when {
    !showsLastDigits -> null
    type == PayPalSavedPaymentMethodType.BANK -> R.drawable.ic_fi_bank_placeholder
    else -> R.drawable.ic_fi_card_placeholder
}

/** The last digits of a card or bank, or `null` to show the label instead. */
internal fun PayPalSavedPaymentMethod.lastDigitsOrNull(): String? = lastDigits.takeIf { showsLastDigits }

/** The last digits separated by spaces, so screen readers read each digit. */
internal fun PayPalSavedPaymentMethod.spokenLastDigitsOrNull(): String? =
    lastDigitsOrNull()?.toList()?.joinToString(" ")

/**
 * What screen readers read for the funding instrument chip, or `null` for states that show no chip. [brandName] is
 * "PayPal" when the logo and label are both hidden, otherwise `null`. [describe] builds the text when there are last
 * digits to read or no label.
 */
internal fun PayPalSavedPaymentMethodDisplayState.accessibilityLabel(
    brandName: String?,
    describe: (label: String?, spokenDigits: String?) -> String
): String? = when (this) {
    is PayPalSavedPaymentMethodDisplayState.Content -> {
        val label = paymentMethod.label
        val spokenDigits = paymentMethod.spokenLastDigitsOrNull()
        val description = if (spokenDigits == null && label != null) label else describe(label, spokenDigits)
        listOfNotNull(brandName, description).joinToString(", ")
    }
    is PayPalSavedPaymentMethodDisplayState.NoFundingInstrument ->
        listOfNotNull(brandName, payerEmail).joinToString(", ")
    PayPalSavedPaymentMethodDisplayState.AddCardRequired,
    PayPalSavedPaymentMethodDisplayState.Loading,
    PayPalSavedPaymentMethodDisplayState.NoNetwork,
    PayPalSavedPaymentMethodDisplayState.Error,
    PayPalSavedPaymentMethodDisplayState.Hidden -> null
}

/** Screen reader text such as "Visa, ending in 1 2 3 4", leaving out whichever part is missing. */
internal fun Context.fundingInstrumentDescription(label: String?, spokenDigits: String?): String = when {
    spokenDigits == null -> label ?: getString(R.string.paypal_saved_payment_method_funding_instrument_unlabeled)
    label == null ->
        getString(R.string.paypal_saved_payment_method_funding_instrument_ending_in_unlabeled, spokenDigits)
    else -> getString(R.string.paypal_saved_payment_method_funding_instrument_ending_in, label, spokenDigits)
}

/** Whether the funding instrument row is shown. */
internal val PayPalSavedPaymentMethodDisplayState.showsFundingInstrumentRow: Boolean
    get() = this !is PayPalSavedPaymentMethodDisplayState.NoNetwork &&
        this !is PayPalSavedPaymentMethodDisplayState.Error &&
        this !is PayPalSavedPaymentMethodDisplayState.Hidden

/** Whether the chip is shown. The shimmer or the add card prompt can take its place. */
internal val PayPalSavedPaymentMethodDisplayState.showsFundingInstrumentChip: Boolean
    get() = showsFundingInstrumentRow &&
        this != PayPalSavedPaymentMethodDisplayState.Loading &&
        this != PayPalSavedPaymentMethodDisplayState.AddCardRequired

/**
 * What the Pay Later row shows next to [fundingInstrumentState]; the two load as one unit. While the funding
 * instrument loads, the row shimmers whatever its own state, so a message that arrives early is held back and a failed
 * fetch only hides the row once the funding instrument is shown. Then the row follows its own state (shimmer, message,
 * or hidden if its fetch failed). If the funding instrument fails, can't be edited, or after an edit, it's hidden.
 */
internal fun PayPalCreditMessagingDisplayState.visibleWith(
    fundingInstrumentState: PayPalSavedPaymentMethodDisplayState,
    isEditCompleted: Boolean
): PayPalCreditMessagingDisplayState {
    if (isEditCompleted) return PayPalCreditMessagingDisplayState.Hidden
    return when {
        fundingInstrumentState == PayPalSavedPaymentMethodDisplayState.Loading ->
            PayPalCreditMessagingDisplayState.Loading
        this == PayPalCreditMessagingDisplayState.Hidden -> PayPalCreditMessagingDisplayState.Hidden
        fundingInstrumentState.leavesRoomForCreditMessaging -> this
        else -> PayPalCreditMessagingDisplayState.Hidden
    }
}

/** Whether the Pay Later row fits below this funding instrument state, whatever the message's own state. */
internal val PayPalSavedPaymentMethodDisplayState.leavesRoomForCreditMessaging: Boolean
    get() = when (this) {
        is PayPalSavedPaymentMethodDisplayState.Content -> true
        is PayPalSavedPaymentMethodDisplayState.NoFundingInstrument -> isEditable
        else -> false
    }
