package com.braintreepayments.api.paymentactions

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class PaymentActionThreeDSecureOptionsUnitTest {

    @Test
    fun `defaults match the 3D Secure module's ThreeDSecureRequest defaults`() {
        val options = PaymentActionThreeDSecureOptions()

        assertEquals(PaymentActionThreeDSecureUiType.BOTH, options.uiType)
        assertNull(options.renderTypes)
        assertNull(options.uiCustomization)
        assertNull(options.requestorAppUrl)
    }

    @Test
    fun `customization numbers default to 0, which means not set`() {
        assertEquals(0, PaymentActionThreeDSecureButtonCustomization().textFontSize)
        assertEquals(0, PaymentActionThreeDSecureButtonCustomization().cornerRadius)
        assertEquals(0, PaymentActionThreeDSecureLabelCustomization().headingTextFontSize)
        assertEquals(0, PaymentActionThreeDSecureTextBoxCustomization().borderWidth)
        assertEquals(0, PaymentActionThreeDSecureToolbarCustomization().textFontSize)
    }

    /** Asserts [same] equals [base] with the same hash code, and each of [changed] differs from [base]. */
    private fun <T> assertValueEquality(base: T, same: T, changed: List<T>) {
        assertEquals(base, same)
        assertEquals(base.hashCode(), same.hashCode())
        changed.forEach { assertNotEquals(base, it) }
    }

    @Test
    fun `options are equal when every value is equal`() {
        fun options(
            uiType: PaymentActionThreeDSecureUiType = PaymentActionThreeDSecureUiType.NATIVE,
            renderTypes: List<PaymentActionThreeDSecureRenderType>? = listOf(PaymentActionThreeDSecureRenderType.OTP),
            uiCustomization: PaymentActionThreeDSecureUiCustomization? = PaymentActionThreeDSecureUiCustomization(
                toolbarCustomization = PaymentActionThreeDSecureToolbarCustomization(headerText = "Verify"),
            ),
            requestorAppUrl: String? = "com.example://return",
        ) = PaymentActionThreeDSecureOptions(uiType, renderTypes, uiCustomization, requestorAppUrl)

        assertValueEquality(
            options(),
            options(),
            listOf(
                options(uiType = PaymentActionThreeDSecureUiType.HTML),
                options(renderTypes = listOf(PaymentActionThreeDSecureRenderType.OOB)),
                options(
                    uiCustomization = PaymentActionThreeDSecureUiCustomization(
                        toolbarCustomization = PaymentActionThreeDSecureToolbarCustomization(headerText = "Other"),
                    )
                ),
                options(requestorAppUrl = "com.example://other"),
            ),
        )
    }

    @Test
    fun `UI customizations are equal when every value is equal`() {
        fun customization(
            buttons: Map<PaymentActionThreeDSecureButtonType, PaymentActionThreeDSecureButtonCustomization> = mapOf(
                PaymentActionThreeDSecureButtonType.BUTTON_TYPE_VERIFY to
                    PaymentActionThreeDSecureButtonCustomization(textColor = "#000001"),
            ),
            label: PaymentActionThreeDSecureLabelCustomization? = PaymentActionThreeDSecureLabelCustomization(textFontSize = 1),
            textBox: PaymentActionThreeDSecureTextBoxCustomization? = PaymentActionThreeDSecureTextBoxCustomization(borderWidth = 1),
            toolbar: PaymentActionThreeDSecureToolbarCustomization? = PaymentActionThreeDSecureToolbarCustomization(buttonText = "Cancel"),
        ) = PaymentActionThreeDSecureUiCustomization(buttons, label, textBox, toolbar)

        assertValueEquality(
            customization(),
            customization(),
            listOf(
                customization(
                    buttons = mapOf(
                        PaymentActionThreeDSecureButtonType.BUTTON_TYPE_VERIFY to
                            PaymentActionThreeDSecureButtonCustomization(textColor = "#000002"),
                    )
                ),
                customization(label = PaymentActionThreeDSecureLabelCustomization(textFontSize = 2)),
                customization(textBox = PaymentActionThreeDSecureTextBoxCustomization(borderWidth = 2)),
                customization(toolbar = PaymentActionThreeDSecureToolbarCustomization(buttonText = "Close")),
            ),
        )
    }

    @Test
    fun `button customizations are equal when every value is equal`() {
        val base = PaymentActionThreeDSecureButtonCustomization("Font", "#000001", 1, "#000002", 2)
        assertValueEquality(
            base,
            PaymentActionThreeDSecureButtonCustomization("Font", "#000001", 1, "#000002", 2),
            listOf(
                PaymentActionThreeDSecureButtonCustomization("Other", "#000001", 1, "#000002", 2),
                PaymentActionThreeDSecureButtonCustomization("Font", "#000009", 1, "#000002", 2),
                PaymentActionThreeDSecureButtonCustomization("Font", "#000001", 9, "#000002", 2),
                PaymentActionThreeDSecureButtonCustomization("Font", "#000001", 1, "#000009", 2),
                PaymentActionThreeDSecureButtonCustomization("Font", "#000001", 1, "#000002", 9),
            ),
        )
    }

    @Test
    fun `label customizations are equal when every value is equal`() {
        val base = PaymentActionThreeDSecureLabelCustomization("Font", "#000001", 1, "#000002", "Heading", 2)
        assertValueEquality(
            base,
            PaymentActionThreeDSecureLabelCustomization("Font", "#000001", 1, "#000002", "Heading", 2),
            listOf(
                PaymentActionThreeDSecureLabelCustomization("Other", "#000001", 1, "#000002", "Heading", 2),
                PaymentActionThreeDSecureLabelCustomization("Font", "#000009", 1, "#000002", "Heading", 2),
                PaymentActionThreeDSecureLabelCustomization("Font", "#000001", 9, "#000002", "Heading", 2),
                PaymentActionThreeDSecureLabelCustomization("Font", "#000001", 1, "#000009", "Heading", 2),
                PaymentActionThreeDSecureLabelCustomization("Font", "#000001", 1, "#000002", "Other", 2),
                PaymentActionThreeDSecureLabelCustomization("Font", "#000001", 1, "#000002", "Heading", 9),
            ),
        )
    }

    @Test
    fun `text box customizations are equal when every value is equal`() {
        val base = PaymentActionThreeDSecureTextBoxCustomization("Font", "#000001", 1, 2, "#000002", 3)
        assertValueEquality(
            base,
            PaymentActionThreeDSecureTextBoxCustomization("Font", "#000001", 1, 2, "#000002", 3),
            listOf(
                PaymentActionThreeDSecureTextBoxCustomization("Other", "#000001", 1, 2, "#000002", 3),
                PaymentActionThreeDSecureTextBoxCustomization("Font", "#000009", 1, 2, "#000002", 3),
                PaymentActionThreeDSecureTextBoxCustomization("Font", "#000001", 9, 2, "#000002", 3),
                PaymentActionThreeDSecureTextBoxCustomization("Font", "#000001", 1, 9, "#000002", 3),
                PaymentActionThreeDSecureTextBoxCustomization("Font", "#000001", 1, 2, "#000009", 3),
                PaymentActionThreeDSecureTextBoxCustomization("Font", "#000001", 1, 2, "#000002", 9),
            ),
        )
    }

    @Test
    fun `toolbar customizations are equal when every value is equal`() {
        val base = PaymentActionThreeDSecureToolbarCustomization("Font", "#000001", 1, "#000002", "Header", "Cancel")
        assertValueEquality(
            base,
            PaymentActionThreeDSecureToolbarCustomization("Font", "#000001", 1, "#000002", "Header", "Cancel"),
            listOf(
                PaymentActionThreeDSecureToolbarCustomization("Other", "#000001", 1, "#000002", "Header", "Cancel"),
                PaymentActionThreeDSecureToolbarCustomization("Font", "#000009", 1, "#000002", "Header", "Cancel"),
                PaymentActionThreeDSecureToolbarCustomization("Font", "#000001", 9, "#000002", "Header", "Cancel"),
                PaymentActionThreeDSecureToolbarCustomization("Font", "#000001", 1, "#000009", "Header", "Cancel"),
                PaymentActionThreeDSecureToolbarCustomization("Font", "#000001", 1, "#000002", "Other", "Cancel"),
                PaymentActionThreeDSecureToolbarCustomization("Font", "#000001", 1, "#000002", "Header", "Close"),
            ),
        )
    }
}
