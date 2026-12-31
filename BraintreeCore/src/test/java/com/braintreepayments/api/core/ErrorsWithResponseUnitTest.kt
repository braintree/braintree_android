package com.braintreepayments.api.core

import android.os.Parcel
import com.braintreepayments.api.testutils.Fixtures
import kotlinx.parcelize.parcelableCreator
import org.json.JSONException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@ExtendWith(RobolectricExtension::class)
class ErrorsWithResponseUnitTest {
    @Test
    fun `constructor parses field and message errors from credit card error response`() {
        val response = Fixtures.ERRORS_CREDIT_CARD_ERROR_RESPONSE
        val errorWithResponse = ErrorWithResponse(422, response)
        assertEquals("Credit card is invalid", errorWithResponse.message)
        assertEquals(422, errorWithResponse.statusCode)
        assertNull(errorWithResponse.errorFor("creditCard")?.errorFor("postalCode"))
        assertEquals(
            "Credit card must include number, payment_method_nonce, or venmo_sdk_payment_method_code",
            errorWithResponse.errorFor("creditCard")?.errorFor("base")?.message,
        )
        assertEquals(
            "Credit card number is required",
            errorWithResponse.errorFor("creditCard")?.errorFor("number")?.message,
        )
        assertEquals(
            "Expiration year is invalid",
            errorWithResponse.errorFor("creditCard")?.errorFor("expirationYear")?.message,
        )
    }

    @Test
    fun `error_message is parsed to message field`() {
        val topLevelError = Fixtures.ERRORS_AUTH_FINGERPRINT_WITH_ERROR_MESSAGE_ERROR
        val errorWithResponse = ErrorWithResponse(422, topLevelError)
        assertEquals("Authorization fingerprint is invalid", errorWithResponse.message)
    }

    @Test
    fun `developer_message is parsed to message field`() {
        val topLevelError = Fixtures.ERRORS_AUTH_FINGERPRINT_WITH_DEVELOPER_MESSAGE_ERROR
        val errorWithResponse = ErrorWithResponse(422, topLevelError)
        assertEquals("Authorization fingerprint is invalid", errorWithResponse.message)
    }

    @Test
    fun `message is set to default when message fields are not found`() {
        val topLevelError = Fixtures.ERRORS_AUTH_FINGERPRINT_WITH_UNKNOWN_MESSAGE_ERROR
        val errorWithResponse = ErrorWithResponse(422, topLevelError)
        assertEquals("Parsing error response failed", errorWithResponse.message)
    }

    @Test
    fun `constructor parses top level error message and single field error`() {
        val topLevelError = Fixtures.ERRORS_AUTH_FINGERPRINT_ERROR
        val errorWithResponse = ErrorWithResponse(422, topLevelError)
        assertEquals("Authorization fingerprint is invalid", errorWithResponse.message)
        assertEquals(1, errorWithResponse.fieldErrors?.size)
    }

    @Test
    fun `constructor parses errors across multiple field categories`() {
        val errors = Fixtures.ERRORS_COMPLEX_ERROR_RESPONSE
        val errorWithResponse = ErrorWithResponse(422, errors)
        assertEquals(3, errorWithResponse.errorFor("creditCard")?.fieldErrors?.size)
        assertEquals("is invalid", errorWithResponse.errorFor("customer")?.message)
        assertEquals(0, errorWithResponse.errorFor("customer")?.fieldErrors?.size)
    }

    @Test
    fun `when response is invalid json, constructor sets message to parsing error failed`() {
        val badJson = Fixtures.RANDOM_JSON
        val errorWithResponse = ErrorWithResponse(422, badJson)
        assertEquals("Parsing error response failed", errorWithResponse.message)
    }

    @Test
    @Throws(JSONException::class)
    fun `fromJson parses field and message errors from credit card error response`() {
        val response = Fixtures.ERRORS_CREDIT_CARD_ERROR_RESPONSE
        val errorWithResponse = ErrorWithResponse.fromJson(response)
        assertEquals("Credit card is invalid", errorWithResponse.message)
        assertNull(errorWithResponse.errorFor("creditCard")?.errorFor("postalCode"))
        assertEquals(
            "Credit card must include number, payment_method_nonce, or venmo_sdk_payment_method_code",
            errorWithResponse.errorFor("creditCard")?.errorFor("base")?.message,
        )
        assertEquals(
            "Credit card number is required",
            errorWithResponse.errorFor("creditCard")?.errorFor("number")?.message,
        )
        assertEquals(
            "Expiration year is invalid",
            errorWithResponse.errorFor("creditCard")?.errorFor("expirationYear")?.message,
        )
    }

    @Test
    @Throws(JSONException::class)
    fun `when json parsing fails, fromJson throws JSONException`() {
        assertFailsWith<JSONException> {
            ErrorWithResponse.fromJson(Fixtures.RANDOM_JSON)
        }
    }

    @Test
    fun `fromGraphQLJson parses field and message errors from credit card error response`() {
        val response = Fixtures.ERRORS_GRAPHQL_CREDIT_CARD_ERROR
        val errorWithResponse = ErrorWithResponse.fromGraphQLJson(response)
        assertEquals("Input is invalid.", errorWithResponse.message)
        assertEquals(422, errorWithResponse.statusCode)
        assertEquals(
            "Expiration month is invalid",
            errorWithResponse.errorFor("creditCard")?.errorFor("expirationMonth")?.message,
        )
        assertEquals(
            "Expiration year is invalid",
            errorWithResponse.errorFor("creditCard")?.errorFor("expirationYear")?.message,
        )
        assertEquals(
            "CVV verification failed",
            errorWithResponse.errorFor("creditCard")?.errorFor("cvv")?.message,
        )
    }

    @Test
    fun `fromGraphQLJson parses coercion error message`() {
        val response = Fixtures.ERRORS_GRAPHQL_COERCION_ERROR
        val errorWithResponse = ErrorWithResponse.fromGraphQLJson(response)
        assertEquals(
            "Variable 'input' has coerced Null value for NonNull type 'String!'",
            errorWithResponse.message,
        )
        assertEquals(422, errorWithResponse.statusCode)
    }

    @Test
    fun `when response is invalid json, fromGraphQLJson sets message to parsing error failed`() {
        val badJson = Fixtures.RANDOM_JSON
        val errorWithResponse = ErrorWithResponse.fromGraphQLJson(badJson)
        assertEquals("Parsing error response failed", errorWithResponse.message)
    }

    @Test
    fun `constructor parses duplicate card error code from REST error response`() {
        val errorWithResponse = ErrorWithResponse(422, Fixtures.ERRORS_CREDIT_CARD_DUPLICATE)
        assertEquals(
            81724,
            errorWithResponse.errorFor("creditCard")?.errorFor("number")?.code,
        )
    }

    @Test
    fun `fromGraphQLJson parses duplicate card error code from GraphQL error response`() {
        val errorWithResponse =
            ErrorWithResponse.fromGraphQLJson(Fixtures.ERRORS_GRAPHQL_CREDIT_CARD_DUPLICATE_ERROR)
        assertEquals(
            81724,
            errorWithResponse.errorFor("creditCard")?.errorFor("number")?.code,
        )
    }

    @Test
    @Throws(JSONException::class)
    fun `writeToParcel and createFromParcel preserve statusCode, message, errorResponse and fieldErrors`() {
        val error = ErrorWithResponse.fromJson(Fixtures.ERRORS_CREDIT_CARD_ERROR_RESPONSE)
        val parcel = Parcel.obtain()
        error.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        val parceled = parcelableCreator<ErrorWithResponse>().createFromParcel(parcel)
        assertEquals(error.statusCode, parceled.statusCode)
        assertEquals(error.message, parceled.message)
        assertEquals(error.errorResponse, parceled.errorResponse)
        assertEquals(error.fieldErrors?.size, parceled.fieldErrors?.size)
    }
}
