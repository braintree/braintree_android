package com.braintreepayments.api.paypalsavedpaymentmethod.xml

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.RippleDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.text.style.UnderlineSpan
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import com.braintreepayments.api.paypalsavedpaymentmethod.R
import com.braintreepayments.api.paypalsavedpaymentmethod.styling.PayPalSavedPaymentMethodStyleResolver

/**
 * Asks the buyer to add a card when their PayPal account has nothing to charge. Tapping anywhere on it starts the edit
 * flow.
 */
internal class AddCardPromptView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
    private val iconView: View
    private val textView: TextView
    private val chipTextColor =
        ContextCompat.getColor(context, R.color.paypal_saved_payment_method_funding_instrument_chip_text)
    private val linkText = context.getString(R.string.paypal_saved_payment_method_add_card_link)
    private val prompt = context.getString(R.string.paypal_saved_payment_method_add_card_prompt, linkText)
    private val actionLabel = context.getString(R.string.paypal_saved_payment_method_add_card_action_label)

    private var onAddCardClick: () -> Unit = {}

    init {
        orientation = HORIZONTAL
        gravity = Gravity.TOP
        isBaselineAligned = false
        LayoutInflater.from(context).inflate(R.layout.paypal_saved_payment_method_add_card_prompt, this)
        iconView = findViewById(R.id.paypal_saved_payment_method_add_card_icon)
        textView = findViewById(R.id.paypal_saved_payment_method_add_card_text)
        background = ContextCompat.getDrawable(context, R.drawable.paypal_saved_payment_method_add_card_background)
        clipToOutline = true
        foreground = RippleDrawable(
            ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.paypal_saved_payment_method_funding_instrument_chip_ripple)
            ),
            null,
            ContextCompat.getDrawable(context, R.drawable.paypal_saved_payment_method_add_card_background)
        )
        val horizontalPadding = resources.getDimensionPixelSize(
            R.dimen.paypal_saved_payment_method_funding_instrument_chip_horizontal_padding
        )
        val verticalPadding = resources.getDimensionPixelSize(
            R.dimen.paypal_saved_payment_method_funding_instrument_chip_vertical_padding
        )
        setPaddingRelative(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)

        // Screen readers treat the whole pill as one button, and announce it when it replaces the chip.
        contentDescription = prompt
        isClickable = true
        isFocusable = true
        textView.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        setOnClickListener { if (isEnabled) onAddCardClick() }
        ViewCompat.replaceAccessibilityAction(this, AccessibilityActionCompat.ACTION_CLICK, actionLabel, null)
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        })
    }

    /** Pass [brandName] when the logo and label are hidden, so screen readers still say the prompt is for PayPal. */
    fun bind(
        resolvedStyle: PayPalSavedPaymentMethodStyleResolver,
        enabled: Boolean,
        brandName: String?,
        onAddCardClick: () -> Unit
    ) {
        this.onAddCardClick = onAddCardClick
        isEnabled = enabled
        contentDescription = listOfNotNull(brandName, prompt).joinToString(", ")
        textView.applyTextStyle(resolvedStyle, resolvedStyle.fundingInstrumentTextFontSizeSp, textColor = chipTextColor)
        val linkTypeface = textView.typefaceFor(resolvedStyle, TextWeight.MEDIUM)
        textView.text = addCardPromptText(prompt, linkText, linkTypeface)
    }

    // Lines the icon up with the first line of text, even when the text wraps.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val iconParams = iconView.layoutParams as MarginLayoutParams
        val textParams = textView.layoutParams as MarginLayoutParams
        iconParams.topMargin = 0
        textParams.topMargin = 0
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)

        val offset = (textView.layout.getLineBottom(0) - iconView.measuredHeight) / 2
        if (offset > 0) iconParams.topMargin = offset else textParams.topMargin = -offset
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/** The prompt with [linkText] underlined in [linkTypeface]. */
private fun addCardPromptText(prompt: String, linkText: String, linkTypeface: Typeface): CharSequence =
    SpannableString(prompt).apply {
        val linkStart = prompt.indexOf(linkText)
        if (linkStart >= 0) {
            val linkEnd = linkStart + linkText.length
            setSpan(UnderlineSpan(), linkStart, linkEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(TypefaceSpanCompat(linkTypeface), linkStart, linkEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

/** Used because `TypefaceSpan(Typeface)` needs Android 9. */
private class TypefaceSpanCompat(private val typeface: Typeface) : MetricAffectingSpan() {
    override fun updateDrawState(textPaint: TextPaint) {
        textPaint.typeface = typeface
    }

    override fun updateMeasureState(textPaint: TextPaint) {
        textPaint.typeface = typeface
    }
}
