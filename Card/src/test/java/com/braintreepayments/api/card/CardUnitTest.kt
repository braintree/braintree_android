package com.braintreepayments.api.card

import com.braintreepayments.api.core.BraintreeException
import com.braintreepayments.api.core.GraphQLConstants
import com.braintreepayments.api.core.IntegrationType
import com.braintreepayments.api.core.MetadataBuilder
import com.braintreepayments.api.core.PaymentMethod
import com.braintreepayments.api.testutils.CardNumber.VISA
import org.json.JSONException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@ExtendWith(RobolectricExtension::class)
@Suppress("MaxLineLength", "ktlint:standard:max-line-length")
class CardUnitTest {
    private val creditCardKey = "creditCard"
    private val billingAddressKey = "billingAddress"

    private val graphQlMutation =
        "" +
            "mutation TokenizeCreditCard(\$input: TokenizeCreditCardInput!) {" +
            "  tokenizeCreditCard(input: \$input) {" +
            "    token" +
            "    creditCard {" +
            "      bin" +
            "      brand" +
            "      expirationMonth" +
            "      expirationYear" +
            "      cardholderName" +
            "      last4" +
            "      binData {" +
            "        prepaid" +
            "        healthcare" +
            "        debit" +
            "        durbinRegulated" +
            "        commercial" +
            "        payroll" +
            "        issuingBank" +
            "        countryOfIssuance" +
            "        productId" +
            "      }" +
            "    }" +
            "  }" +
            "}"

    private val graphQlMutationWithAuthInsightRequested =
        "" +
            "mutation TokenizeCreditCard(\$input: TokenizeCreditCardInput!, " +
            "\$authenticationInsightInput: AuthenticationInsightInput!) {" +
            "  tokenizeCreditCard(input: \$input) {" +
            "    token" +
            "    creditCard {" +
            "      bin" +
            "      brand" +
            "      expirationMonth" +
            "      expirationYear" +
            "      cardholderName" +
            "      last4" +
            "      binData {" +
            "        prepaid" +
            "        healthcare" +
            "        debit" +
            "        durbinRegulated" +
            "        commercial" +
            "        payroll" +
            "        issuingBank" +
            "        countryOfIssuance" +
            "        productId" +
            "      }" +
            "    }" +
            "    authenticationInsight(input: \$authenticationInsightInput) {" +
            "      customerAuthenticationRegulationEnvironment" +
            "    }" +
            "  }" +
            "}"

    @Test
    fun `when buildJSON is called with all card and billing address fields set, builds full tokenization payload`() {
        val card =
            Card(
                number = VISA,
                expirationMonth = "01",
                expirationYear = "2015",
                cvv = "123",
                cardholderName = "Joe Smith",
                firstName = "Joe",
                lastName = "Smith",
                company = "Company",
                streetAddress = "1 Main St",
                extendedAddress = "Unit 1",
                locality = "Some Town",
                postalCode = "12345",
                region = "Some Region",
                countryCode = "USA",
                shouldValidate = true,
                merchantAccountId = "merchant-account-id",
                isAuthenticationInsightRequested = true,
                integration = IntegrationType.CUSTOM,
                source = "test-source",
                sessionId = "test-session-id",
            )

        val json = card.buildJSON()
        val jsonCard = json.getJSONObject(creditCardKey)
        val jsonBillingAddress = jsonCard.getJSONObject(billingAddressKey)
        val jsonMetadata = json.getJSONObject(MetadataBuilder.META_KEY)

        assertEquals(VISA, jsonCard.getString("number"))
        assertEquals("01", jsonCard.getString("expirationMonth"))
        assertEquals("2015", jsonCard.getString("expirationYear"))
        assertEquals("123", jsonCard.getString("cvv"))
        assertEquals("Joe Smith", jsonCard.getString("cardholderName"))

        assertTrue(json.getBoolean("authenticationInsight"))
        assertEquals("merchant-account-id", json.getString("merchantAccountId"))

        assertTrue(
            jsonCard.getJSONObject(PaymentMethod.OPTIONS_KEY).getBoolean("validate"),
        )

        assertEquals("Joe", jsonBillingAddress.getString("firstName"))
        assertEquals("Smith", jsonBillingAddress.getString("lastName"))
        assertEquals("Company", jsonBillingAddress.getString("company"))
        assertEquals("1 Main St", jsonBillingAddress.getString("streetAddress"))
        assertEquals("Unit 1", jsonBillingAddress.getString("extendedAddress"))
        assertEquals("Some Town", jsonBillingAddress.getString("locality"))
        assertEquals("12345", jsonBillingAddress.getString("postalCode"))
        assertEquals("Some Region", jsonBillingAddress.getString("region"))
        assertEquals("USA", jsonBillingAddress.getString("countryCodeAlpha3"))

        assertEquals(IntegrationType.CUSTOM.stringValue, jsonMetadata.getString("integration"))
        assertEquals("test-source", jsonMetadata.getString("source"))
        assertEquals("test-session-id", jsonMetadata.getString("sessionId"))
    }

    @Test
    @Throws(JSONException::class)
    fun `when buildJSON is called with only postal code set, omits other billing address fields`() {
        val card = Card()
        card.postalCode = "60606"

        val billingAddress =
            card
                .buildJSON()
                .getJSONObject(creditCardKey)
                .getJSONObject(billingAddressKey)

        billingAddress.let {
            assertFalse(billingAddress.has("firstName"))
            assertFalse(billingAddress.has("lastName"))
            assertFalse(billingAddress.has("company"))
            assertFalse(billingAddress.has("streetAddress"))
            assertFalse(billingAddress.has("extendedAddress"))
            assertFalse(billingAddress.has("locality"))
            assertEquals("60606", billingAddress.getString("postalCode"))
            assertFalse(billingAddress.has("region"))
            assertFalse(billingAddress.has("countryCode"))
            assertFalse(billingAddress.has("countryName"))
            assertFalse(billingAddress.has("countryCodeAlpha2"))
            assertFalse(billingAddress.has("countryCodeAlpha3"))
            assertFalse(billingAddress.has("countryCodeNumeric"))
        }
    }

    @Test
    @Throws(JSONException::class)
    fun `when buildJSON is called with integration and source set, includes them in metadata`() {
        val card = Card(integration = IntegrationType.CUSTOM, source = "form")

        val metadata =
            card
                .buildJSON()
                .getJSONObject(MetadataBuilder.META_KEY)

        metadata.let {
            assertEquals(IntegrationType.CUSTOM.stringValue, metadata.getString("integration"))
            assertEquals("form", metadata.getString("source"))
        }
    }

    @Test
    @Throws(JSONException::class)
    fun `when buildJSON is called with source set, includes source in meta object`() {
        val card = Card(source = "form")
        val jsonObject = card.buildJSON()

        assertEquals(
            "form",
            jsonObject.getJSONObject("_meta").getString("source"),
        )
    }

    @Test
    @Throws(JSONException::class)
    fun `when buildJSON is called with integration set, sets integration field in metadata`() {
        val card = Card(integration = IntegrationType.CUSTOM)

        val metadata = card.buildJSON().getJSONObject(MetadataBuilder.META_KEY)

        assertEquals(IntegrationType.CUSTOM.stringValue, metadata.getString("integration"))
    }

    @Test
    @Throws(JSONException::class)
    fun `when buildJSON is called and shouldValidate is not set, validate option defaults to false`() {
        val card = Card()
        val json = card.buildJSON().getJSONObject(creditCardKey)

        assertFalse(json.getJSONObject("options").getBoolean("validate"))
    }

    @Test
    @Throws(JSONException::class)
    fun `when buildJSON is called and shouldValidate is true, validate option is true`() {
        val card = Card(shouldValidate = true)

        val json = card.buildJSON().getJSONObject(creditCardKey)

        assertTrue(json.getJSONObject("options").getBoolean("validate"))
    }

    @Test
    @Throws(JSONException::class)
    fun `when buildJSON is called and shouldValidate is false, validate option is false`() {
        val card = Card(shouldValidate = false)

        val builtCard = card.buildJSON().getJSONObject(creditCardKey)

        assertFalse(builtCard.getJSONObject("options").getBoolean("validate"))
    }

    @Test
    @Throws(JSONException::class)
    fun `when buildJSON is called with an empty card, omits empty string fields, keeps options object, and excludes billing address`() {
        val card = Card()

        assertEquals(1, card.buildJSON().getJSONObject(creditCardKey).length())
        assertTrue(card.buildJSON().getJSONObject(creditCardKey).has("options"))
        assertFalse(card.buildJSON().has(billingAddressKey))
    }

    @Test
    @Throws(JSONException::class)
    fun `when buildJSON is called and isAuthenticationInsightRequested is true with merchant account id, includes authenticationInsight and merchantAccountId`() {
        val card = Card()
        card.isAuthenticationInsightRequested = true
        card.merchantAccountId = "merchant_account_id"

        val json = card.buildJSON()

        assertTrue(json.getBoolean("authenticationInsight"))
        assertEquals("merchant_account_id", json.getString("merchantAccountId"))
    }

    @Test
    @Throws(JSONException::class)
    fun `when buildJSON is called and isAuthenticationInsightRequested is false, omits authenticationInsight field`() {
        val card = Card(isAuthenticationInsightRequested = false)

        val json = card.buildJSON()

        assertFalse(json.has("authenticationInsight"))
    }

    @Test
    @Suppress("LongMethod")
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called with all card and billing address fields set, builds full graphQL tokenization payload`() {
        val card =
            Card(
                number = VISA,
                expirationMonth = "01",
                expirationYear = "2015",
                cvv = "123",
                cardholderName = "Joe Smith",
                firstName = "Joe",
                lastName = "Smith",
                company = "Company",
                streetAddress = "1 Main St",
                extendedAddress = "Unit 1",
                locality = "Some Town",
                postalCode = "12345",
                region = "Some Region",
                countryCode = "USA",
                shouldValidate = true,
                merchantAccountId = "merchant-account-id",
                isAuthenticationInsightRequested = true,
                integration = IntegrationType.CUSTOM,
                source = "test-source",
                sessionId = "test-session-id",
            )

        val json = card.buildJSONForGraphQL()
        val jsonCard =
            json
                .getJSONObject(GraphQLConstants.Keys.VARIABLES)
                .getJSONObject(GraphQLConstants.Keys.INPUT)
                .getJSONObject(creditCardKey)
        val jsonBillingAddress = jsonCard.getJSONObject(billingAddressKey)
        val jsonOptions =
            json
                .getJSONObject(GraphQLConstants.Keys.VARIABLES)
                .getJSONObject(GraphQLConstants.Keys.INPUT)
                .getJSONObject(PaymentMethod.OPTIONS_KEY)
        val jsonMetadata = json.getJSONObject("clientSdkMetadata")

        assertEquals(
            graphQlMutationWithAuthInsightRequested,
            json.getString(GraphQLConstants.Keys.QUERY),
        )
        assertEquals(VISA, jsonCard.getString("number"))
        assertEquals("01", jsonCard.getString("expirationMonth"))
        assertEquals("2015", jsonCard.getString("expirationYear"))
        assertEquals("123", jsonCard.getString("cvv"))
        assertEquals("Joe Smith", jsonCard.getString("cardholderName"))
        assertTrue(jsonOptions.getBoolean("validate"))
        assertEquals("Joe", jsonBillingAddress.getString("firstName"))
        assertEquals("Smith", jsonBillingAddress.getString("lastName"))
        assertEquals("Company", jsonBillingAddress.getString("company"))
        assertEquals("1 Main St", jsonBillingAddress.getString("streetAddress"))
        assertEquals("Unit 1", jsonBillingAddress.getString("extendedAddress"))
        assertEquals("Some Town", jsonBillingAddress.getString("locality"))
        assertEquals("12345", jsonBillingAddress.getString("postalCode"))
        assertEquals("Some Region", jsonBillingAddress.getString("region"))
        assertEquals("USA", jsonBillingAddress.getString("countryCode"))
        assertEquals(IntegrationType.CUSTOM.stringValue, jsonMetadata.getString("integration"))
        assertEquals("test-source", jsonMetadata.getString("source"))
        assertEquals("test-session-id", jsonMetadata.getString("sessionId"))
    }

    @Test
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called with only postal code set, omits other billing address fields`() {
        val card = Card(postalCode = "60606")

        val json = card.buildJSONForGraphQL()
        val jsonCard =
            json
                .getJSONObject(GraphQLConstants.Keys.VARIABLES)
                .getJSONObject(GraphQLConstants.Keys.INPUT)
                .getJSONObject(creditCardKey)
        val billingAddress = jsonCard.getJSONObject(billingAddressKey)

        assertFalse(billingAddress.has("firstName"))
        assertFalse(billingAddress.has("lastName"))
        assertFalse(billingAddress.has("company"))
        assertFalse(billingAddress.has("streetAddress"))
        assertFalse(billingAddress.has("extendedAddress"))
        assertFalse(billingAddress.has("locality"))
        assertEquals("60606", billingAddress.getString("postalCode"))
        assertFalse(billingAddress.has("region"))
        assertFalse(billingAddress.has("countryCode"))
        assertFalse(billingAddress.has("countryName"))
        assertFalse(billingAddress.has("countryCodeAlpha2"))
        assertFalse(billingAddress.has("countryCodeAlpha3"))
        assertFalse(billingAddress.has("countryCodeNumeric"))
    }

    @Test
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called with integration and source set, includes them in clientSdkMetadata`() {
        val card = Card(integration = IntegrationType.CUSTOM, source = "form")

        val json = card.buildJSONForGraphQL()
        val metadata = json.getJSONObject("clientSdkMetadata")

        assertEquals("custom", metadata.getString("integration"))
        assertEquals("form", metadata.getString("source"))
    }

    @Test
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called with source set, includes source in clientSdkMetadata`() {
        val card = Card(source = "form")

        val json = card.buildJSONForGraphQL()
        assertEquals(
            "form",
            json.getJSONObject("clientSdkMetadata").getString("source"),
        )
    }

    @Test
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called with integration set, sets integration field in clientSdkMetadata`() {
        val card = Card(integration = IntegrationType.CUSTOM)

        val json = card.buildJSONForGraphQL()

        assertEquals(
            IntegrationType.CUSTOM.stringValue,
            json.getJSONObject("clientSdkMetadata").getString("integration"),
        )
    }

    @Test
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called and shouldValidate is not set, validate option defaults to false`() {
        val card = Card()

        val json = card.buildJSONForGraphQL()
        val jsonOptions =
            json
                .getJSONObject(GraphQLConstants.Keys.VARIABLES)
                .getJSONObject(GraphQLConstants.Keys.INPUT)
                .getJSONObject(PaymentMethod.OPTIONS_KEY)

        assertFalse(jsonOptions.getBoolean("validate"))
    }

    @Test
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called and shouldValidate is true, validate option is true`() {
        val card = Card(shouldValidate = true)

        val json = card.buildJSONForGraphQL()
        val jsonOptions =
            json
                .getJSONObject(GraphQLConstants.Keys.VARIABLES)
                .getJSONObject(GraphQLConstants.Keys.INPUT)
                .getJSONObject(PaymentMethod.OPTIONS_KEY)

        assertTrue(jsonOptions.getBoolean("validate"))
    }

    @Test
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called and shouldValidate is false, validate option is false`() {
        val card = Card(shouldValidate = false)

        val json = card.buildJSONForGraphQL()
        val jsonOptions =
            json
                .getJSONObject(GraphQLConstants.Keys.VARIABLES)
                .getJSONObject(GraphQLConstants.Keys.INPUT)
                .getJSONObject(PaymentMethod.OPTIONS_KEY)

        assertFalse(jsonOptions.getBoolean("validate"))
    }

    @Test
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called with an empty card, produces empty credit card object`() {
        val card = Card()

        val json = card.buildJSONForGraphQL()
        val jsonCard =
            json
                .getJSONObject(GraphQLConstants.Keys.VARIABLES)
                .getJSONObject(GraphQLConstants.Keys.INPUT)
                .getJSONObject(creditCardKey)

        assertFalse(jsonCard.keys().hasNext())
    }

    @Test
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called and merchant account id is set and isAuthenticationInsightRequested is true, includes authenticationInsightInput and auth insight query`() {
        val card = Card(merchantAccountId = "merchant-account-id", isAuthenticationInsightRequested = true)

        val json = card.buildJSONForGraphQL()
        val variablesJson = json.optJSONObject(GraphQLConstants.Keys.VARIABLES)

        assertEquals(
            variablesJson!!
                .getJSONObject("authenticationInsightInput")["merchantAccountId"],
            "merchant-account-id",
        )
        assertEquals(
            graphQlMutationWithAuthInsightRequested,
            json.getString(GraphQLConstants.Keys.QUERY),
        )
    }

    @Test
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called and merchant account id is set and isAuthenticationInsightRequested is false, omits authenticationInsightInput and uses base query`() {
        val card = Card()
        card.merchantAccountId = "merchant-account-id"
        card.isAuthenticationInsightRequested = false

        val json = card.buildJSONForGraphQL()
        val variablesJson = json.optJSONObject(GraphQLConstants.Keys.VARIABLES)

        assertNull(variablesJson.optJSONObject("authenticationInsightInput"))
        assertEquals(graphQlMutation, json.getString(GraphQLConstants.Keys.QUERY))
    }

    @Test
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called and merchant account id is null and isAuthenticationInsightRequested is true, throws BraintreeException`() {
        val card = Card()
        card.merchantAccountId = null
        card.isAuthenticationInsightRequested = true

        val expectedException =
            assertFailsWith<BraintreeException> {
                card.buildJSONForGraphQL()
            }

        assertEquals(
            "A merchant account ID is required when " +
                "authenticationInsightRequested is true.",
            expectedException.message,
        )
    }

    @Test
    @Throws(Exception::class)
    fun `when buildJSONForGraphQL is called and merchant account id is null and isAuthenticationInsightRequested is false, omits authenticationInsightInput and uses base query`() {
        val card = Card()
        card.merchantAccountId = null
        card.isAuthenticationInsightRequested = false

        val json = card.buildJSONForGraphQL()
        val variablesJson = json.optJSONObject(GraphQLConstants.Keys.VARIABLES)

        assertNull(variablesJson.optJSONObject("authenticationInsightInput"))
        assertEquals(graphQlMutation, json.getString(GraphQLConstants.Keys.QUERY))
    }
}
