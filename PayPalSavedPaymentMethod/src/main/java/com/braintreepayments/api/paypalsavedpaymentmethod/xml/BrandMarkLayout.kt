package com.braintreepayments.api.paypalsavedpaymentmethod.xml

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.isVisible

/**
 * The PayPal logo beside the label, with the add card prompt under the label. Keeps the logo centered on the label, so
 * showing the prompt doesn't move the logo down. Without a label, the logo is centered on the prompt.
 */
internal class BrandMarkLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val logo = getChildAt(LOGO)
        val column = getChildAt(COLUMN) as ViewGroup
        val logoParams = logo.layoutParams as MarginLayoutParams
        val columnParams = column.layoutParams as MarginLayoutParams
        logoParams.topMargin = 0
        columnParams.topMargin = 0
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)

        val label = column.getChildAt(LABEL)
        val prompt = column.getChildAt(PROMPT)
        if (!prompt.isVisible || !logo.isVisible) return
        val anchorHeight = if (label.isVisible) label.measuredHeight else prompt.measuredHeight
        val offset = (anchorHeight - logo.measuredHeight) / 2
        if (offset > 0) logoParams.topMargin = offset else columnParams.topMargin = -offset
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private companion object {
        const val LOGO = 0
        const val COLUMN = 1
        const val LABEL = 0
        const val PROMPT = 1
    }
}
