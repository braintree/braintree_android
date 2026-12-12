package com.braintreepayments.api.googlepay

import android.os.Parcel
import com.google.android.gms.common.api.Status
import kotlinx.parcelize.parcelableCreator
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertEquals

@ExtendWith(RobolectricExtension::class)
class GooglePayExceptionUnitTest {

        @Test
        fun `parcels GooglePayException successfully`() {
            val status = Status(1, "Some status message")
            val exception = GooglePayException("Some message", status)

            val parcel = Parcel.obtain().apply {
                exception.writeToParcel(this, 0)
                setDataPosition(0)
            }

            val actual = parcelableCreator<GooglePayException>().createFromParcel(parcel)

            assertEquals("Some message", actual.message)
            assertEquals("Some status message", actual.status?.statusMessage)
            assertEquals(1, actual.status?.statusCode)
        }
}
