package com.braintreepayments.api.uicomponents.cardfields

import android.app.Application
import android.content.Context
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import com.braintreepayments.api.uicomponents.R
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.Shadows
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@ExtendWith(RobolectricExtension::class)
class CvvTextInputViewUnitTest {

    private lateinit var context: Context

    @BeforeEach
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `constructor sets input type to number password`() {
        val view = CvvTextInputView(context)

        val editText = view.findViewById<EditText>(R.id.text_input_edit_text)
        assertEquals(
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
            editText.inputType
        )
    }

    @Test
    fun `constructor sets cvv hint`() {
        val view = CvvTextInputView(context)

        val editText = view.findViewById<EditText>(R.id.text_input_edit_text)
        assertEquals(context.getString(R.string.cvv_hint), editText.contentDescription.toString())
    }

    @Test
    fun `getRawCvv returns empty string when no text`() {
        val view = CvvTextInputView(context)

        assertEquals("", view.getRawCvv())
    }

    @Test
    fun `getRawCvv returns raw digits`() {
        val view = CvvTextInputView(context)

        view.setText("123")

        assertEquals("123", view.getRawCvv())
    }

    @Test
    fun `typing more than 3 digits truncates to 3 by default`() {
        val view = CvvTextInputView(context)

        view.setText("1234")

        assertEquals("123", view.getRawCvv())
    }

    @Test
    fun `updateCardBrand with AMEX allows 4 digits`() {
        val view = CvvTextInputView(context)

        view.updateCardBrand(CardBrand.AMEX)
        view.setText("1234")

        assertEquals("1234", view.getRawCvv())
    }

    @Test
    fun `updateCardBrand with AMEX truncates to 4 digits`() {
        val view = CvvTextInputView(context)

        view.updateCardBrand(CardBrand.AMEX)
        view.setText("12345")

        assertEquals("1234", view.getRawCvv())
    }

    @Test
    fun `updateCardBrand from AMEX to VISA preserves existing 4-digit cvv`() {
        val view = CvvTextInputView(context)

        view.updateCardBrand(CardBrand.AMEX)
        view.setText("1234")
        view.updateCardBrand(CardBrand.VISA)

        assertEquals("1234", view.getRawCvv())
    }

    @Test
    fun `updateCardBrand with VISA allows 3 digits`() {
        val view = CvvTextInputView(context)

        view.updateCardBrand(CardBrand.VISA)
        view.setText("123")

        assertEquals("123", view.getRawCvv())
    }

    @Test
    fun `updateCardBrand with VISA truncates to 3 digits`() {
        val view = CvvTextInputView(context)

        view.updateCardBrand(CardBrand.VISA)
        view.setText("1234")

        assertEquals("123", view.getRawCvv())
    }

    @Test
    fun `updateCardBrand with UNKNOWN allows 3 digits`() {
        val view = CvvTextInputView(context)

        view.updateCardBrand(CardBrand.UNKNOWN)
        view.setText("123")

        assertEquals("123", view.getRawCvv())
    }

    @Test
    fun `updateCardBrand with UNKNOWN allows 4 digits`() {
        val view = CvvTextInputView(context)

        view.updateCardBrand(CardBrand.UNKNOWN)
        view.setText("1234")

        assertEquals("1234", view.getRawCvv())
    }

    @Test
    fun `updateCardBrand with UNKNOWN truncates to 4 digits`() {
        val view = CvvTextInputView(context)

        view.updateCardBrand(CardBrand.UNKNOWN)
        view.setText("12345")

        assertEquals("1234", view.getRawCvv())
    }

    @Test
    fun `updateCardBrand from VISA to AMEX immediately allows typing 4th digit when field is full`() {
        val view = CvvTextInputView(context)
        view.updateCardBrand(CardBrand.VISA)
        view.setText("123")

        view.updateCardBrand(CardBrand.AMEX)
        view.editText.text.append("4")

        assertEquals("1234", view.getRawCvv())
    }

    @Test
    fun `linkTo initializes cvv length from current card number brand`() {
        val cvvView = CvvTextInputView(context)
        val cardNumberView = CardNumberTextInputView(context)
        cardNumberView.setText("37")

        cvvView.linkTo(cardNumberView)
        cvvView.setText("12345")

        assertEquals("1234", cvvView.getRawCvv())
    }

    @Test
    fun `linkTo updates cvv length filter when linked card number brand changes`() {
        val cvvView = CvvTextInputView(context)
        val cardNumberView = CardNumberTextInputView(context)
        cvvView.linkTo(cardNumberView)
        cvvView.setText("123")

        cardNumberView.setText("37")
        cvvView.editText.text.append("4")

        assertEquals("1234", cvvView.getRawCvv())
    }

    @Test
    fun `constructor adds trailing icon with cvv hint content description`() {
        val view = CvvTextInputView(context)

        val trailingIcon = findTrailingIconView(view)
        assertNotNull(trailingIcon)
        assertEquals(
            context.getString(R.string.cvv_hint_icon_description),
            trailingIcon?.contentDescription.toString()
        )
    }

    @Test
    fun `clicking trailing icon shows cvv hint overlay`() {
        val view = CvvTextInputView(context)

        findTrailingIconView(view)?.performClick()

        val popup = Shadows.shadowOf(context as Application).latestPopupWindow
        assertNotNull(popup)
        assertTrue(popup!!.isShowing)
    }

    @Test
    fun `clicking close button dismisses cvv hint overlay`() {
        val view = CvvTextInputView(context)
        findTrailingIconView(view)?.performClick()
        val popup = Shadows.shadowOf(context as Application).latestPopupWindow!!

        popup.contentView.findViewById<View>(R.id.close_button).performClick()

        assertFalse(popup.isShowing)
    }

    private fun findTrailingIconView(parent: CvvTextInputView): ImageView? {
        val expectedDescription = parent.context.getString(R.string.cvv_hint_icon_description)
        val container = parent.findViewById<FrameLayout>(R.id.input_container)
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (child is ImageView && child.contentDescription == expectedDescription) return child
        }
        return null
    }
}
