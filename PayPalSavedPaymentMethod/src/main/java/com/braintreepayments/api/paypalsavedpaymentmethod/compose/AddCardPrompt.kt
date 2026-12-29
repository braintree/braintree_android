package com.braintreepayments.api.paypalsavedpaymentmethod.compose

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import com.braintreepayments.api.paypalsavedpaymentmethod.R
import com.braintreepayments.api.paypalsavedpaymentmethod.styling.PayPalSavedPaymentMethodStyleResolver
import kotlin.math.roundToInt

/**
 * Asks the buyer to add a card when their PayPal account has nothing to charge. Tapping anywhere on it starts the edit
 * flow. Pass [brandName] when the logo and label are hidden, so screen readers still say the prompt is for PayPal.
 */
@Composable
internal fun AddCardPrompt(
    resolvedStyle: PayPalSavedPaymentMethodStyleResolver,
    enabled: Boolean,
    onAddCardClick: () -> Unit,
    modifier: Modifier = Modifier,
    brandName: String? = null
) {
    val linkText = stringResource(R.string.paypal_saved_payment_method_add_card_link)
    val prompt = stringResource(R.string.paypal_saved_payment_method_add_card_prompt, linkText)
    val accessibilityLabel = listOfNotNull(brandName, prompt).joinToString(", ")
    val actionLabel = stringResource(R.string.paypal_saved_payment_method_add_card_action_label)
    val textColor = colorResource(R.color.paypal_saved_payment_method_funding_instrument_chip_text)
    val shape = RoundedCornerShape(
        dimensionResource(R.dimen.paypal_saved_payment_method_funding_instrument_chip_corner_radius)
    )
    var firstLineCenter by remember { mutableIntStateOf(0) }

    Row(
        modifier = modifier
            .clip(shape)
            .background(colorResource(R.color.paypal_saved_payment_method_add_card_background))
            .semantics {
                contentDescription = accessibilityLabel
                liveRegion = LiveRegionMode.Polite
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(
                    color = colorResource(R.color.paypal_saved_payment_method_funding_instrument_chip_ripple)
                ),
                enabled = enabled,
                onClickLabel = actionLabel,
                role = Role.Button,
                onClick = onAddCardClick
            )
            .padding(
                horizontal = dimensionResource(
                    R.dimen.paypal_saved_payment_method_funding_instrument_chip_horizontal_padding
                ),
                vertical = dimensionResource(
                    R.dimen.paypal_saved_payment_method_funding_instrument_chip_vertical_padding
                )
            )
    ) {
        // Lines the icon up with the first line of text, even when the text wraps.
        Image(
            painter = painterResource(R.drawable.ic_warning),
            contentDescription = null,
            modifier = Modifier
                .alignBy { it.measuredHeight / 2 }
                .testTag(ADD_CARD_ICON_TEST_TAG)
                .padding(end = dimensionResource(R.dimen.paypal_saved_payment_method_funding_instrument_icon_margin))
                .size(dimensionResource(R.dimen.paypal_saved_payment_method_warning_icon_size))
        )
        Text(
            text = addCardPromptText(prompt, linkText),
            color = textColor,
            fontSize = resolvedStyle.fundingInstrumentTextFontSizeSp.sp,
            fontFamily = resolvedStyle.fontFamily,
            onTextLayout = { firstLineCenter = (it.getLineBottom(0) / 2).roundToInt() },
            modifier = Modifier
                .alignBy { firstLineCenter }
                .clearAndSetSemantics { }
        )
    }
}

/** The prompt with [linkText] underlined in a medium weight. */
internal fun addCardPromptText(prompt: String, linkText: String): AnnotatedString = buildAnnotatedString {
    append(prompt)
    val linkStart = prompt.indexOf(linkText)
    if (linkStart >= 0) {
        addStyle(
            style = SpanStyle(fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline),
            start = linkStart,
            end = linkStart + linkText.length
        )
    }
}
