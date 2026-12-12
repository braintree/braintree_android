package com.braintreepayments.api.core

import android.os.Parcel
import com.braintreepayments.api.testutils.Fixtures
import kotlinx.parcelize.parcelableCreator
import org.json.JSONException
import org.json.JSONObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertEquals

@ExtendWith(RobolectricExtension::class)
class BraintreeErrorUnitTest {

    @Test
    @Throws(JSONException::class)
    fun `when BraintreeError is parceled from a field error response, fields survive parceling`() {
        val errorResponse = JSONObject(Fixtures.ERRORS_CREDIT_CARD_ERROR_RESPONSE)
        val errors: List<BraintreeError> =
            BraintreeError.fromJsonArray(errorResponse.getJSONArray("fieldErrors"))
        assertEquals(1, errors.size)

        val error = errors[0]
        val parcel = Parcel.obtain()
        error.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        val parceled = parcelableCreator<BraintreeError>().createFromParcel(parcel)

        assertEquals(error.field, parceled.field)
        assertEquals(error.message, parceled.message)
        assertEquals(error.fieldErrors!!.size, parceled.fieldErrors!!.size)
    }

    @Test
    @Throws(Exception::class)
    fun `when BraintreeError is parceled from a GraphQL error response, fields survive parceling`() {
        val errorResponse = JSONObject(Fixtures.ERRORS_GRAPHQL_CREDIT_CARD_ERROR)
        val errors = BraintreeError.fromGraphQLJsonArray(errorResponse.getJSONArray("errors"))
        assertEquals(1, errors.size)

        val error = errors[0]
        val parcel = Parcel.obtain()
        error.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        val parceled = parcelableCreator<BraintreeError>().createFromParcel(parcel)

        assertEquals(error.field, parceled.field)
        assertEquals(error.message, parceled.message)
        assertEquals(error.fieldErrors!!.size, parceled.fieldErrors!!.size)
    }
}
