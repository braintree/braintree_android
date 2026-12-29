@file:OptIn(ExperimentalBetaApi::class)

package com.braintreepayments.api.paypalsavedpaymentmethod.compose

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.annotation.ColorInt
import androidx.annotation.DimenRes
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.braintreepayments.api.core.ExperimentalBetaApi
import com.braintreepayments.api.paypalsavedpaymentmethod.R
import com.braintreepayments.api.paypalsavedpaymentmethod.imageloader.ImageLoader
import com.braintreepayments.api.paypalsavedpaymentmethod.imageloader.LOADED_IMAGE_TEST_TAG
import com.braintreepayments.api.paypalsavedpaymentmethod.imageloader.PLACEHOLDER_IMAGE_TEST_TAG
import com.braintreepayments.api.paypalsavedpaymentmethod.model.PayPalSavedPaymentMethod
import com.braintreepayments.api.paypalsavedpaymentmethod.model.PayPalSavedPaymentMethodType
import com.braintreepayments.api.paypalsavedpaymentmethod.state.PayPalCreditMessagingContent
import com.braintreepayments.api.paypalsavedpaymentmethod.state.PayPalCreditMessagingDisplayState
import com.braintreepayments.api.paypalsavedpaymentmethod.state.PayPalSavedPaymentMethodDisplayState
import com.braintreepayments.api.paypalsavedpaymentmethod.styling.PayPalSavedPaymentMethodAppearance
import com.braintreepayments.api.paypalsavedpaymentmethod.styling.PayPalSavedPaymentMethodContainerStyle
import com.braintreepayments.api.paypalsavedpaymentmethod.styling.PayPalSavedPaymentMethodCreditMessagingStyle
import com.braintreepayments.api.paypalsavedpaymentmethod.styling.PayPalSavedPaymentMethodFundingInstrumentStyle
import com.braintreepayments.api.paypalsavedpaymentmethod.styling.PayPalSavedPaymentMethodStyleResolver
import com.braintreepayments.api.paypalsavedpaymentmethod.styling.PayPalSavedPaymentMethodViewStyle
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PayPalSavedPaymentMethodContentUnitTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val content = mutableStateOf<Content?>(null)
    private var editClicks = 0
    private val openedUrls = mutableListOf<String>()

    @Before
    fun setUp() {
        // The shimmer sweeps forever, so the clock is driven by hand instead of waiting for the UI to go idle.
        composeTestRule.mainClock.autoAdvance = false
    }

    @Test
    fun `a buyer who has to add a card sees the prompt under the brand, without a chip or Pay Later message`() {
        render(PayPalSavedPaymentMethodDisplayState.AddCardRequired, MESSAGE)

        composeTestRule.onNodeWithTag(BRAND_MARK_TEST_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ADD_CARD_PROMPT_TEST_TAG)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("To continue, add a card")
        assertDoesNotExist(FUNDING_INSTRUMENT_CHIP_TEST_TAG)
        assertDoesNotExist(CREDIT_MESSAGING_TEST_TAG)
    }

    @Test
    fun `the add card prompt is announced when it appears, introduced by PayPal when the brand is hidden`() {
        val noBrand = PayPalSavedPaymentMethodViewStyle(showPayPalLogo = false, showPayPalLabel = false)
        render(PayPalSavedPaymentMethodDisplayState.AddCardRequired, style = noBrand)

        composeTestRule.onNodeWithTag(ADD_CARD_PROMPT_TEST_TAG)
            .assertContentDescriptionEquals("PayPal, To continue, add a card")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
    }

    @Test
    fun `tapping the add card pill starts the edit flow, and does nothing while an edit is running`() {
        render(PayPalSavedPaymentMethodDisplayState.AddCardRequired)
        val prompt = composeTestRule.onNodeWithTag(ADD_CARD_PROMPT_TEST_TAG)

        prompt.assert(SemanticsMatcher("labelled to add a payment method") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Add a payment method"
        })
        prompt.performClick()
        assertEquals(1, editClicks)

        render(PayPalSavedPaymentMethodDisplayState.AddCardRequired, editEnabled = false)
        composeTestRule.onNodeWithTag(ADD_CARD_PROMPT_TEST_TAG).assertIsNotEnabled()
    }

    @Test
    fun `with the add card prompt, the logo is centered on the PayPal label`() {
        render(PayPalSavedPaymentMethodDisplayState.AddCardRequired)

        val logo = composeTestRule.onNodeWithContentDescription("PayPal logo").getBoundsInRoot()
        val label = composeTestRule.onNodeWithText("PayPal").getBoundsInRoot()
        assertEquals((label.top + label.bottom).value / 2, (logo.top + logo.bottom).value / 2, 1f)
    }

    @Test
    fun `with the add card prompt and no label, the logo is centered on the prompt`() {
        render(PayPalSavedPaymentMethodDisplayState.AddCardRequired, style = LOGO_ONLY)

        val logo = composeTestRule.onNodeWithContentDescription("PayPal logo").getBoundsInRoot()
        val prompt = bounds(ADD_CARD_PROMPT_TEST_TAG)
        assertEquals(prompt.center.y, (logo.top + logo.bottom).value / 2, 1f)
    }

    @Test
    fun `in a right-to-left layout the add card prompt is to the left of the logo`() {
        render(PayPalSavedPaymentMethodDisplayState.AddCardRequired, layoutDirection = LayoutDirection.Rtl)

        val logo = composeTestRule.onNodeWithContentDescription("PayPal logo").getBoundsInRoot()
        assertTrue(bounds(ADD_CARD_PROMPT_TEST_TAG).right <= logo.left.value)
    }

    @Test
    fun `only the link part of the add card prompt is underlined`() {
        val text = addCardPromptText("To continue, add a card", "add a card")

        val underlined = text.spanStyles.single { it.item.textDecoration == TextDecoration.Underline }
        assertEquals("add a card", text.substring(underlined.start, underlined.end))
    }

    // A screen wide enough for the large text to fit on one line.
    @Config(qualifiers = "w700dp")
    @Test
    fun `the add card icon is centered on one line, and stays beside the first line when the text wraps`() {
        val style = PayPalSavedPaymentMethodViewStyle(
            container = PayPalSavedPaymentMethodContainerStyle(
                fundingInstrument = PayPalSavedPaymentMethodFundingInstrumentStyle(textFontSizeSp = 30f)
            )
        )
        render(PayPalSavedPaymentMethodDisplayState.AddCardRequired, style = style, width = WIDE)
        val oneLine = addCardPillBounds()
        val oneLineIcon = addCardIconBounds()
        assertEquals(oneLine.center.y, oneLineIcon.center.y, 1f)

        render(PayPalSavedPaymentMethodDisplayState.AddCardRequired, style = style, width = NARROW)
        val wrapped = addCardPillBounds()
        assertTrue("the text didn't wrap", wrapped.height > oneLine.height * 1.5f)
        assertEquals(oneLineIcon.top - oneLine.top, addCardIconBounds().top - wrapped.top, 1f)
    }

    @Test
    fun `the logo isn't cut off when the add card prompt wraps and fills the width`() {
        val style = PayPalSavedPaymentMethodViewStyle(
            container = PayPalSavedPaymentMethodContainerStyle(
                fundingInstrument = PayPalSavedPaymentMethodFundingInstrumentStyle(textFontSizeSp = 30f)
            )
        )
        render(PayPalSavedPaymentMethodDisplayState.AddCardRequired, style = style, width = NARROW)

        val brandMark = composeTestRule.onNodeWithTag(BRAND_MARK_TEST_TAG).fetchSemanticsNode()
        assertEquals(0f, brandMark.positionInRoot.x, 0f)
    }

    @Test
    fun `while loading it shows the logo and label with a shimmer, and the Pay Later shimmer`() {
        render(PayPalSavedPaymentMethodDisplayState.Loading, PayPalCreditMessagingDisplayState.Loading)

        composeTestRule.onNodeWithTag(BRAND_MARK_TEST_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(FUNDING_INSTRUMENT_SHIMMER_TEST_TAG).onChild()
            .assertContentDescriptionEquals("Loading saved payment method")
        composeTestRule.onNodeWithTag(CREDIT_MESSAGING_TEST_TAG).assertIsDisplayed()
        assertDoesNotExist(FUNDING_INSTRUMENT_CHIP_TEST_TAG)
    }

    @Test
    fun `a card is read as a button that changes the payment method, calls back, and is disabled during an edit`() {
        render(CARD)

        // The chip's text is merged into the one element screen readers read.
        composeTestRule.onNodeWithTag(FUNDING_INSTRUMENT_CHIP_TEST_TAG)
            .assertContentDescriptionEquals("Visa, ending in 1 2 3 4")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher("has the change payment method action") {
                it.config.getOrNull(SemanticsActions.OnClick)?.label == "Change payment method"
            })
        composeTestRule.onNodeWithTag(FUNDING_INSTRUMENT_CHIP_TEST_TAG).assertIsEnabled().performClick()
        assertEquals(1, editClicks)

        render(CARD, editEnabled = false)
        composeTestRule.onNodeWithTag(FUNDING_INSTRUMENT_CHIP_TEST_TAG).assertIsNotEnabled()
    }

    @Test
    fun `a card with neither a label nor digits shows no text`() {
        render(cardLabeled(""))
        val chipWithoutText = bounds(FUNDING_INSTRUMENT_CHIP_TEST_TAG)

        render(cardLabeled(null))
        assertEquals(chipWithoutText.width, bounds(FUNDING_INSTRUMENT_CHIP_TEST_TAG).width, 0f)
    }

    @Test
    fun `an email the buyer can't edit isn't a button`() {
        render(PayPalSavedPaymentMethodDisplayState.NoFundingInstrument("buyer@example.com", isEditable = false))

        composeTestRule.onNodeWithTag(FUNDING_INSTRUMENT_CHIP_TEST_TAG)
            .assertContentDescriptionEquals("buyer@example.com")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
    }

    @Test
    fun `screen readers hear the logo as PayPal logo, the label as PayPal, else the chip`() {
        render(CARD)
        composeTestRule.onNodeWithText("PayPal").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("PayPal logo").assertIsDisplayed()

        render(CARD, style = PayPalSavedPaymentMethodViewStyle(showPayPalLabel = false))
        composeTestRule.onNodeWithText("PayPal").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("PayPal logo").assertIsDisplayed()

        render(CARD, style = PayPalSavedPaymentMethodViewStyle(showPayPalLogo = false, showPayPalLabel = false))
        assertDoesNotExist(BRAND_MARK_TEST_TAG)
        composeTestRule.onNodeWithTag(FUNDING_INSTRUMENT_CHIP_TEST_TAG)
            .assertContentDescriptionEquals("PayPal, Visa, ending in 1 2 3 4")
    }

    @Test
    fun `a card without card art shows the generic icon, PayPal Credit shows none`() {
        render(CARD)
        composeTestRule.onNodeWithTag(PLACEHOLDER_IMAGE_TEST_TAG, useUnmergedTree = true).assertExists()

        render(PAYPAL_CREDIT)

        composeTestRule.onNodeWithTag(PLACEHOLDER_IMAGE_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag(FUNDING_INSTRUMENT_CHIP_TEST_TAG).assertContentDescriptionEquals("PayPal Credit")
    }

    @Test
    fun `the Pay Later message lines up with the label, or the leading edge when the logo is hidden`() {
        render(CARD, MESSAGE)
        assertEquals(bounds(CREDIT_MESSAGING_TEST_TAG).left, textBounds("PayPal").left, 1f)

        render(CARD, MESSAGE, style = PayPalSavedPaymentMethodViewStyle(showPayPalLogo = false))

        assertEquals(bounds(CREDIT_MESSAGING_TEST_TAG).left, bounds(BRAND_MARK_TEST_TAG).left, 1f)
    }

    @Test
    fun `an error or offline state shows only the logo and label`() {
        listOf(PayPalSavedPaymentMethodDisplayState.Error, PayPalSavedPaymentMethodDisplayState.NoNetwork).forEach {
            render(it, MESSAGE)

            composeTestRule.onNodeWithTag(BRAND_MARK_TEST_TAG).assertIsDisplayed()
            assertDoesNotExist(FUNDING_INSTRUMENT_CHIP_TEST_TAG)
            assertDoesNotExist(CREDIT_MESSAGING_TEST_TAG)
        }
    }

    @Test
    fun `nothing renders when hidden, or when only the logo and label would show and both are hidden`() {
        render(PayPalSavedPaymentMethodDisplayState.Hidden, MESSAGE)
        assertDoesNotExist(BRAND_MARK_TEST_TAG)
        assertDoesNotExist(FUNDING_INSTRUMENT_CHIP_TEST_TAG)
        assertDoesNotExist(CREDIT_MESSAGING_TEST_TAG)

        val noBrand = PayPalSavedPaymentMethodViewStyle(showPayPalLogo = false, showPayPalLabel = false)

        render(PayPalSavedPaymentMethodDisplayState.NoNetwork, style = noBrand)
        assertDoesNotExist(FUNDING_INSTRUMENT_CHIP_TEST_TAG)
        assertDoesNotExist(BRAND_MARK_TEST_TAG)
        composeTestRule.onRoot().assert(SemanticsMatcher("has no children") { it.children.isEmpty() })

        render(CARD, style = noBrand)
        composeTestRule.onNodeWithTag(FUNDING_INSTRUMENT_CHIP_TEST_TAG).assertIsDisplayed()
    }

    @Test
    fun `the Pay Later message opens its Learn more link`() {
        render(CARD, MESSAGE)

        val link = learnMoreLink()
        link.linkInteractionListener?.onClick(link)

        assertEquals(listOf(URL), openedUrls)
    }

    @Test
    fun `screen readers read the Pay Later message as one element whose action opens Learn more`() {
        render(CARD, MESSAGE)

        composeTestRule.onNodeWithTag(CREDIT_MESSAGING_TEST_TAG)
            .assert(SemanticsMatcher("has no separate link to focus") { it.children.isEmpty() })
            .assert(SemanticsMatcher("has the Learn more action") {
                it.config.getOrNull(SemanticsActions.OnClick)?.label == "Learn more"
            })
            .performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(listOf(URL), openedUrls)
    }

    @Test
    fun `the Pay Later message is hidden after an edit or when the style turns it off`() {
        render(CARD, MESSAGE, isEditCompleted = true)
        assertDoesNotExist(CREDIT_MESSAGING_TEST_TAG)

        render(CARD, MESSAGE, style = PayPalSavedPaymentMethodViewStyle(showPayPalCreditMessaging = false))
        assertDoesNotExist(CREDIT_MESSAGING_TEST_TAG)
    }

    @Test
    fun `the chip sits next to the logo and label when it fits, on the left in right-to-left layouts`() {
        render(CARD, width = WIDE)

        val brand = bounds(BRAND_MARK_TEST_TAG)
        val chip = bounds(FUNDING_INSTRUMENT_CHIP_TEST_TAG)
        assertTrue(chip.left >= brand.right)
        assertEquals(chip.center.y, brand.center.y, 1f)

        render(CARD, width = WIDE, layoutDirection = LayoutDirection.Rtl)

        assertTrue(bounds(FUNDING_INSTRUMENT_CHIP_TEST_TAG).right <= bounds(BRAND_MARK_TEST_TAG).left)
    }

    @Test
    fun `the chip goes below the logo and label when it doesn't fit, but the loading shimmer never stacks`() {
        render(LONG_EMAIL, width = NARROW)

        val brand = bounds(BRAND_MARK_TEST_TAG)
        val chip = bounds(FUNDING_INSTRUMENT_CHIP_TEST_TAG)
        assertTrue(chip.top >= brand.bottom)
        assertTrue(chip.left <= brand.left + 1f)

        // Too narrow for the brand, the gap and the shimmer's own width, so it would stack if it could.
        render(PayPalSavedPaymentMethodDisplayState.Loading, width = TOO_NARROW_FOR_SHIMMER)

        assertTrue(bounds(FUNDING_INSTRUMENT_SHIMMER_TEST_TAG).left >= bounds(BRAND_MARK_TEST_TAG).right)
    }

    @Test
    fun `with the logo shown and the label hidden, the Pay Later message lines up with the chip`() {
        render(CARD, MESSAGE, style = LOGO_ONLY)

        assertEquals(bounds(CREDIT_MESSAGING_TEST_TAG).left, bounds(FUNDING_INSTRUMENT_CHIP_TEST_TAG).left, 1f)
    }

    @Test
    fun `with the label hidden and the chip stacked, the Pay Later message starts with the chip`() {
        render(LONG_EMAIL, MESSAGE, style = LOGO_ONLY, width = NARROW)

        val chip = bounds(FUNDING_INSTRUMENT_CHIP_TEST_TAG)
        assertTrue(chip.top >= bounds(BRAND_MARK_TEST_TAG).bottom)
        assertEquals(bounds(CREDIT_MESSAGING_TEST_TAG).left, chip.left, 1f)
    }

    @Test
    fun `while loading with the label hidden, the Pay Later shimmer lines up with the funding instrument shimmer`() {
        render(
            PayPalSavedPaymentMethodDisplayState.Loading,
            PayPalCreditMessagingDisplayState.Loading,
            style = LOGO_ONLY
        )

        val shimmerStart = bounds(BRAND_MARK_TEST_TAG).right +
            dimenDp(R.dimen.paypal_saved_payment_method_style_default_funding_instrument_margin_start)
        assertEquals(bounds(CREDIT_MESSAGING_TEST_TAG).left, shimmerStart, 1f)
    }

    @Test
    fun `without a link color the Learn more link is underlined in the text color`() {
        render(CARD, MESSAGE, style = PayPalSavedPaymentMethodViewStyle(componentAppearance = appearance(TEXT_COLOR)))

        val linkStyle = learnMoreLinkStyle()
        assertEquals(Color(TEXT_COLOR), linkStyle.color)
        assertEquals(TextDecoration.Underline, linkStyle.textDecoration)
    }

    @Test
    fun `the Learn more link uses the style's link color without an underline`() {
        val style = PayPalSavedPaymentMethodViewStyle(
            componentAppearance = appearance(TEXT_COLOR),
            container = PayPalSavedPaymentMethodContainerStyle(
                creditMessaging = PayPalSavedPaymentMethodCreditMessagingStyle(linkColor = LINK_COLOR)
            )
        )

        render(CARD, MESSAGE, style = style)

        val linkStyle = learnMoreLinkStyle()
        assertEquals(Color(LINK_COLOR), linkStyle.color)
        assertEquals(TextDecoration.None, linkStyle.textDecoration)
    }

    @Test
    fun `portrait card art scales into the chip's frame instead of growing it`() {
        val portraitArt = Bitmap.createBitmap(60, 120, Bitmap.Config.ARGB_8888)
        val imageLoader = mockk<ImageLoader> {
            every { peek(any()) } returns portraitArt
        }

        renderChip(PayPalSavedPaymentMethodType.CARD, imageLoader)

        val art = composeTestRule.onNodeWithTag(LOADED_IMAGE_TEST_TAG, useUnmergedTree = true)
            .getBoundsInRoot()
            .toRect()
        assertEquals(28f, art.width, 0.5f)
        assertTrue(art.height <= 20.5f)
    }

    @Test
    fun `a product shown by its label leaves no space when its art can't be loaded`() {
        val imageLoader = mockk<ImageLoader> {
            every { peek(any()) } returns null
            coEvery { load(any()) } throws IOException("Unexpected code 404")
        }

        renderChip(PayPalSavedPaymentMethodType.PAYPAL_CREDIT, imageLoader)
        composeTestRule.mainClock.advanceTimeByFrame()

        composeTestRule.onNodeWithTag(PLACEHOLDER_IMAGE_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag(LOADED_IMAGE_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    // The chip alone, showing a funding instrument of [type] whose card art comes from [imageLoader].
    private fun renderChip(type: PayPalSavedPaymentMethodType, imageLoader: ImageLoader) {
        val withArt = PayPalSavedPaymentMethodDisplayState.Content(
            PayPalSavedPaymentMethod(type.rawValue, "Visa", ART_URL, "1234", null)
        )
        composeTestRule.setContent {
            FundingInstrumentChip(
                state = withArt,
                resolvedStyle =
                    PayPalSavedPaymentMethodStyleResolver(LocalContext.current, PayPalSavedPaymentMethodViewStyle()),
                editEnabled = true,
                onEditClick = {},
                imageLoader = imageLoader
            )
        }
        composeTestRule.mainClock.advanceTimeByFrame()
    }

    private fun render(
        fundingInstrumentState: PayPalSavedPaymentMethodDisplayState,
        creditMessagingState: PayPalCreditMessagingDisplayState = PayPalCreditMessagingDisplayState.Hidden,
        style: PayPalSavedPaymentMethodViewStyle = PayPalSavedPaymentMethodViewStyle(),
        isEditCompleted: Boolean = false,
        editEnabled: Boolean = true,
        width: Int = WIDE,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr
    ) {
        val isFirstRender = content.value == null
        content.value = Content(
            fundingInstrumentState, creditMessagingState, style, isEditCompleted, editEnabled, width, layoutDirection
        )
        if (isFirstRender) {
            composeTestRule.setContent {
                val current = content.value ?: return@setContent
                CompositionLocalProvider(LocalLayoutDirection provides current.layoutDirection) {
                    PayPalSavedPaymentMethodContent(
                        fundingInstrumentState = current.fundingInstrumentState,
                        creditMessagingState = current.creditMessagingState,
                        style = current.style,
                        onEditClick = { editClicks++ },
                        onLearnMoreClick = { openedUrls += it.url },
                        modifier = Modifier.width(current.width.dp),
                        editEnabled = current.editEnabled,
                        isEditCompleted = current.isEditCompleted
                    )
                }
            }
        }
        Snapshot.sendApplyNotifications()
        composeTestRule.mainClock.advanceTimeByFrame()
    }

    private fun cardLabeled(label: String?) = PayPalSavedPaymentMethodDisplayState.Content(
        PayPalSavedPaymentMethod(PayPalSavedPaymentMethodType.CARD.rawValue, label, null, null, null)
    )

    private fun addCardPillBounds(): Rect =
        composeTestRule.onNodeWithTag(ADD_CARD_PROMPT_TEST_TAG).fetchSemanticsNode().boundsInRoot

    private fun addCardIconBounds(): Rect =
        composeTestRule.onNodeWithTag(ADD_CARD_ICON_TEST_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun learnMoreLink(): LinkAnnotation.Clickable {
        val text = composeTestRule.onNodeWithText("Pay in 4. Learn more")
            .fetchSemanticsNode().config[SemanticsProperties.Text].single()
        return text.getLinkAnnotations(0, text.length).single().item as LinkAnnotation.Clickable
    }

    private fun learnMoreLinkStyle(): SpanStyle = checkNotNull(learnMoreLink().styles?.style)

    private fun appearance(@ColorInt textColor: Int) = PayPalSavedPaymentMethodAppearance(textColor = textColor)

    private fun dimenDp(@DimenRes id: Int): Float {
        val resources = RuntimeEnvironment.getApplication().resources
        return resources.getDimension(id) / resources.displayMetrics.density
    }

    private fun bounds(tag: String): Rect = composeTestRule.onNodeWithTag(tag).getBoundsInRoot().toRect()

    private fun textBounds(text: String): Rect = composeTestRule.onNodeWithText(text).getBoundsInRoot().toRect()

    private fun DpRect.toRect() = Rect(left.value, top.value, right.value, bottom.value)

    private fun assertDoesNotExist(tag: String) = composeTestRule.onNodeWithTag(tag).assertDoesNotExist()

    private data class Content(
        val fundingInstrumentState: PayPalSavedPaymentMethodDisplayState,
        val creditMessagingState: PayPalCreditMessagingDisplayState,
        val style: PayPalSavedPaymentMethodViewStyle,
        val isEditCompleted: Boolean,
        val editEnabled: Boolean,
        val width: Int,
        val layoutDirection: LayoutDirection
    )

    private companion object {
        const val WIDE = 600
        const val NARROW = 240
        const val TOO_NARROW_FOR_SHIMMER = 150
        val LOGO_ONLY = PayPalSavedPaymentMethodViewStyle(showPayPalLabel = false)
        const val URL = "https://www.paypal.com/learn-more"
        const val ART_URL = "https://www.paypalobjects.com/images/visa.png"
        const val TEXT_COLOR = AndroidColor.RED
        const val LINK_COLOR = AndroidColor.BLUE
        val CARD = PayPalSavedPaymentMethodDisplayState.Content(
            PayPalSavedPaymentMethod(PayPalSavedPaymentMethodType.CARD.rawValue, "Visa", null, "1234", null)
        )
        val PAYPAL_CREDIT = PayPalSavedPaymentMethodDisplayState.Content(
            PayPalSavedPaymentMethod(
                PayPalSavedPaymentMethodType.PAYPAL_CREDIT.rawValue,
                "PayPal Credit",
                null,
                null,
                null
            )
        )
        val LONG_EMAIL = PayPalSavedPaymentMethodDisplayState.NoFundingInstrument(
            "a.very.long.buyer.email.address@example.com",
            isEditable = true
        )
        val MESSAGE = PayPalCreditMessagingDisplayState.Content(
            PayPalCreditMessagingContent("Pay in 4.", PayPalCreditMessagingContent.LearnMore("Learn more", URL, false))
        )
    }
}
