package com.braintreepayments.api.paypalsavedpaymentmethod.xml

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.TouchDelegate
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import com.braintreepayments.api.paypalsavedpaymentmethod.R
import com.braintreepayments.api.paypalsavedpaymentmethod.state.PayPalCreditMessagingContent
import com.braintreepayments.api.paypalsavedpaymentmethod.state.PayPalCreditMessagingDisplayState
import com.braintreepayments.api.paypalsavedpaymentmethod.state.PayPalSavedPaymentMethodDisplayState
import com.braintreepayments.api.paypalsavedpaymentmethod.state.showsFundingInstrumentChip
import com.braintreepayments.api.paypalsavedpaymentmethod.state.showsFundingInstrumentRow
import com.braintreepayments.api.paypalsavedpaymentmethod.state.visibleWith
import com.braintreepayments.api.paypalsavedpaymentmethod.styling.PayPalSavedPaymentMethodStyleResolver

/** Renders the component from its display states. */
internal class PayPalSavedPaymentMethodContentView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
    var onEditClick: () -> Unit = {}
    var onLearnMoreClick: (PayPalCreditMessagingContent.LearnMore) -> Unit = {}

    private val brandView: View
    private val logoView: ImageView
    private val labelView: TextView
    private val fundingInstrumentShimmer: ShimmerPlaceholderView
    private val fundingInstrumentChip: FundingInstrumentChipView
    private val creditMessagingView: PayPalCreditMessagingView
    private val addCardPromptView: AddCardPromptView
    private val fundingInstrumentRow: FundingInstrumentRowLayout

    /** Reused, so the touch target is only rebuilt when the pill or its bounds change. */
    private val touchBounds = Rect()
    private val delegateBounds = Rect()
    private var delegateTarget: View? = null

    /** The style last applied, so a state change alone doesn't rebuild the background and spacing. */
    private var appliedStyle: PayPalSavedPaymentMethodStyleResolver? = null

    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(R.layout.paypal_saved_payment_method_view, this)
        brandView = findViewById(R.id.paypal_saved_payment_method_brand)
        logoView = findViewById(R.id.paypal_saved_payment_method_logo)
        labelView = findViewById(R.id.paypal_saved_payment_method_label)
        fundingInstrumentShimmer = findViewById(R.id.paypal_saved_payment_method_funding_instrument_shimmer)
        fundingInstrumentChip = findViewById(R.id.paypal_saved_payment_method_funding_instrument_chip)
        creditMessagingView = findViewById(R.id.paypal_saved_payment_method_credit_messaging)
        addCardPromptView = findViewById(R.id.paypal_saved_payment_method_add_card_prompt)
        fundingInstrumentRow = findViewById(R.id.paypal_saved_payment_method_funding_instrument_row)
    }

    /**
     * Sets the Pay Later start just before it's measured. It depends on whether the chip stacked, which is known by
     * then, since the row is measured first.
     */
    override fun measureChildWithMargins(
        child: View,
        parentWidthMeasureSpec: Int,
        widthUsed: Int,
        parentHeightMeasureSpec: Int,
        heightUsed: Int
    ) {
        if (child === creditMessagingView) {
            val params = creditMessagingView.layoutParams as MarginLayoutParams
            params.marginStart = creditMessagingStart()
            params.resolveLayoutDirection(layoutDirection)
        }
        super.measureChildWithMargins(child, parentWidthMeasureSpec, widthUsed, parentHeightMeasureSpec, heightUsed)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        updateTouchDelegate()
    }

    /** Gives an editable chip or the add card pill a 48dp touch target without changing how it looks. */
    private fun updateTouchDelegate() {
        val target = if (addCardPromptView.isVisible) addCardPromptView else fundingInstrumentChip
        if (!target.isVisible || !target.isClickable) {
            touchDelegate = null
            return
        }
        val bounds = touchBounds.apply { set(0, 0, target.width, target.height) }
        offsetDescendantRectToMyCoords(target, bounds)
        val minSize = MIN_TOUCH_TARGET_DP.dpToPx(resources)
        bounds.inset(
            -((minSize - bounds.width() + 1) / 2).coerceAtLeast(0),
            -((minSize - bounds.height() + 1) / 2).coerceAtLeast(0)
        )
        if (!bounds.intersect(0, 0, width, height)) {
            touchDelegate = null
            return
        }
        if (touchDelegate != null && target === delegateTarget && bounds == delegateBounds) return
        delegateBounds.set(bounds)
        delegateTarget = target
        touchDelegate = TouchDelegate(Rect(bounds), target)
    }

    fun render(
        fundingInstrumentState: PayPalSavedPaymentMethodDisplayState,
        creditMessagingState: PayPalCreditMessagingDisplayState,
        resolvedStyle: PayPalSavedPaymentMethodStyleResolver,
        editEnabled: Boolean,
        isEditCompleted: Boolean
    ) {
        val showsBrand = resolvedStyle.showPayPalLogo || resolvedStyle.showPayPalLabel
        val isAddCardRequired = fundingInstrumentState == PayPalSavedPaymentMethodDisplayState.AddCardRequired
        isVisible = fundingInstrumentState != PayPalSavedPaymentMethodDisplayState.Hidden &&
            (fundingInstrumentState.showsFundingInstrumentRow || showsBrand)
        if (!isVisible) return
        if (resolvedStyle !== appliedStyle) {
            applyStyle(resolvedStyle)
            appliedStyle = resolvedStyle
        }

        fundingInstrumentShimmer.isVisible = fundingInstrumentState == PayPalSavedPaymentMethodDisplayState.Loading
        fundingInstrumentChip.isVisible = fundingInstrumentState.showsFundingInstrumentChip
        if (fundingInstrumentChip.isVisible) {
            fundingInstrumentChip.bind(fundingInstrumentState, resolvedStyle, editEnabled) { onEditClick() }
        }

        val visibleCreditMessagingState = if (resolvedStyle.showPayPalCreditMessaging) {
            creditMessagingState.visibleWith(fundingInstrumentState, isEditCompleted)
        } else {
            PayPalCreditMessagingDisplayState.Hidden
        }
        creditMessagingView.bind(visibleCreditMessagingState, resolvedStyle) { onLearnMoreClick(it) }
        bindAddCardPrompt(isAddCardRequired, showsBrand, resolvedStyle, editEnabled)
        updateTouchDelegate()
    }

    /** Shows the prompt lined up with the start of the label, even when the logo and label are hidden. */
    private fun bindAddCardPrompt(
        isAddCardRequired: Boolean,
        showsBrand: Boolean,
        resolvedStyle: PayPalSavedPaymentMethodStyleResolver,
        editEnabled: Boolean
    ) {
        addCardPromptView.isVisible = isAddCardRequired
        brandView.isVisible = showsBrand || isAddCardRequired
        (brandView as LinearLayout).gravity = if (isAddCardRequired) Gravity.TOP else Gravity.CENTER_VERTICAL
        if (!isAddCardRequired) return
        addCardPromptView.updateLayoutParams<MarginLayoutParams> {
            marginStart = if (resolvedStyle.showPayPalLogo) resolvedStyle.labelMarginStartDp.dpToPx(resources) else 0
            topMargin = if (resolvedStyle.showPayPalLabel) {
                resources.getDimensionPixelSize(R.dimen.paypal_saved_payment_method_stacked_layout_spacing)
            } else {
                0
            }
        }
        val brandName = if (showsBrand) null else context.getString(R.string.paypal_saved_payment_method_label)
        addCardPromptView.bind(resolvedStyle, editEnabled, brandName) { onEditClick() }
    }

    /** Applies the style; the merchant's height is a minimum, so large text isn't clipped. */
    private fun applyStyle(resolvedStyle: PayPalSavedPaymentMethodStyleResolver) {
        background = GradientDrawable().apply {
            cornerRadius = resolvedStyle.cornerRadiusDp.dpToPx(resources).toFloat()
            setColor(resolvedStyle.backgroundColor)
            val borderWidth = resolvedStyle.borderWidthDp.dpToPx(resources)
            if (borderWidth > 0) setStroke(borderWidth, resolvedStyle.borderColor)
        }
        val horizontalPadding = resolvedStyle.horizontalPaddingDp.dpToPx(resources)
        val verticalPadding = resolvedStyle.verticalPaddingDp.dpToPx(resources)
        setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)
        minimumHeight = resolvedStyle.heightDp?.dpToPx(resources) ?: 0

        val logoSize = resolvedStyle.logoWidthDp.dpToPx(resources)
        val labelGap = resolvedStyle.labelMarginStartDp.dpToPx(resources)
        logoView.isVisible = resolvedStyle.showPayPalLogo
        logoView.updateLayoutParams {
            width = logoSize
            height = logoSize
        }

        labelView.isVisible = resolvedStyle.showPayPalLabel
        labelView.applyTextStyle(resolvedStyle, resolvedStyle.labelFontSizeSp, weight = TextWeight.MEDIUM)
        labelView.updatePaddingRelative(start = if (resolvedStyle.showPayPalLogo) labelGap else 0)

        val fundingInstrumentGap = resolvedStyle.fundingInstrumentMarginStartDp.dpToPx(resources)
        fundingInstrumentShimmer.updateLayoutParams<MarginLayoutParams> { marginStart = fundingInstrumentGap }
        fundingInstrumentChip.updateLayoutParams<MarginLayoutParams> { marginStart = fundingInstrumentGap }
    }

    /** Where the Pay Later message starts: under the label, or at the leading edge without the logo. */
    private fun creditMessagingStart(): Int {
        val style = appliedStyle ?: return 0
        val logoSize = style.logoWidthDp.dpToPx(resources)
        return when {
            !style.showPayPalLogo -> 0
            style.showPayPalLabel -> logoSize + style.labelMarginStartDp.dpToPx(resources)
            fundingInstrumentRow.isStacked -> 0
            else -> logoSize + style.fundingInstrumentMarginStartDp.dpToPx(resources)
        }
    }

    private companion object {
        const val MIN_TOUCH_TARGET_DP = 48f
    }
}
