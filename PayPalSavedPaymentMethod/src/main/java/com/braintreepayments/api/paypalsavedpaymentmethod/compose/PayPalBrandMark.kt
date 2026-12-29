package com.braintreepayments.api.paypalsavedpaymentmethod.compose

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.braintreepayments.api.paypalsavedpaymentmethod.R
import com.braintreepayments.api.paypalsavedpaymentmethod.styling.PayPalSavedPaymentMethodStyleResolver

/**
 * The PayPal logo and label, either of which the merchant can hide. The logo's artwork fits inside a square box, and
 * [labelGap] separates the logo and the label. [belowLabel] goes under the label, and shows even when the logo and
 * label are hidden.
 */
@Composable
internal fun PayPalBrandMark(
    resolvedStyle: PayPalSavedPaymentMethodStyleResolver,
    labelGap: Dp,
    belowLabel: (@Composable () -> Unit)? = null
) {
    val showsLogo = resolvedStyle.showPayPalLogo
    val showsLabel = resolvedStyle.showPayPalLabel
    if (!showsLogo && !showsLabel && belowLabel == null) return
    val logo: @Composable () -> Unit = {
        if (showsLogo) {
            Image(
                painter = painterResource(R.drawable.ic_paypal_brand_logo),
                contentDescription = stringResource(R.string.paypal_saved_payment_method_logo_content_description),
                modifier = Modifier.size(resolvedStyle.logoWidthDp.dp),
                contentScale = ContentScale.Fit
            )
        }
    }
    val textStart = if (showsLogo) labelGap else 0.dp
    if (belowLabel == null) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag(BRAND_MARK_TEST_TAG)) {
            logo()
            if (showsLabel) PayPalLabel(resolvedStyle, Modifier.padding(start = textStart))
        }
    } else {
        LogoBesideLabelAndBelow(
            textStart = textStart,
            belowLabelSpacing = dimensionResource(R.dimen.paypal_saved_payment_method_stacked_layout_spacing),
            logo = logo,
            label = { if (showsLabel) PayPalLabel(resolvedStyle) },
            below = belowLabel,
            modifier = Modifier.testTag(BRAND_MARK_TEST_TAG)
        )
    }
}

/** Keeps the logo centered on the label, so adding content below the label doesn't move the logo down. */
@Composable
private fun LogoBesideLabelAndBelow(
    textStart: Dp,
    belowLabelSpacing: Dp,
    logo: @Composable () -> Unit,
    label: @Composable () -> Unit,
    below: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Layout(contents = listOf(logo, label, below), modifier = modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val logoPlaceable = measurables[0].firstOrNull()?.measure(loose)
        val textX = if (logoPlaceable == null) 0 else logoPlaceable.width + textStart.roundToPx()
        val textConstraints = loose.copy(
            maxWidth = if (loose.hasBoundedWidth) (loose.maxWidth - textX).coerceAtLeast(0) else loose.maxWidth
        )
        val labelPlaceable = measurables[1].firstOrNull()?.measure(textConstraints)
        val belowPlaceable = measurables[2].firstOrNull()?.measure(textConstraints)
        val spacing = if (labelPlaceable != null && belowPlaceable != null) belowLabelSpacing.roundToPx() else 0

        // Without a label, the logo is centered on the content below instead.
        val anchorHeight = labelPlaceable?.height ?: belowPlaceable?.height ?: 0
        val logoHeight = logoPlaceable?.height ?: 0
        val logoY = ((anchorHeight - logoHeight) / 2).coerceAtLeast(0)
        val textY = ((logoHeight - anchorHeight) / 2).coerceAtLeast(0)
        val belowY = textY + (labelPlaceable?.height ?: 0) + spacing

        val width = textX + maxOf(labelPlaceable?.width ?: 0, belowPlaceable?.width ?: 0)
        val height = maxOf(logoY + logoHeight, belowY + (belowPlaceable?.height ?: 0))
        layout(width, height) {
            logoPlaceable?.placeRelative(0, logoY)
            labelPlaceable?.placeRelative(textX, textY)
            belowPlaceable?.placeRelative(textX, belowY)
        }
    }
}

@Composable
private fun PayPalLabel(resolvedStyle: PayPalSavedPaymentMethodStyleResolver, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.paypal_saved_payment_method_label),
        color = Color(resolvedStyle.textColor),
        fontSize = resolvedStyle.labelFontSizeSp.sp,
        fontWeight = FontWeight.Medium,
        fontFamily = resolvedStyle.fontFamily,
        modifier = modifier
    )
}
