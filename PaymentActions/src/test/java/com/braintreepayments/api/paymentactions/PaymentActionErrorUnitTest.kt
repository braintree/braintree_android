package com.braintreepayments.api.paymentactions

import com.braintreepayments.api.core.BraintreeException
import com.braintreepayments.api.core.ConfigurationException
import org.json.JSONException
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class PaymentActionErrorUnitTest {

    @Test
    fun `a PaymentActionError is returned unchanged`() {
        val error = PaymentActionError.ForegroundRequired()

        assertSame(error, error.toPaymentActionError())
    }

    @Test
    fun `an IOException maps to NetworkError, keeping its message and cause`() {
        val error = IOException("Unexpected code 503")

        val mapped = assertIs<PaymentActionError.NetworkError>(error.toPaymentActionError())

        assertEquals("Unexpected code 503", mapped.message)
        assertSame(error, mapped.cause)
    }

    // BraintreeException extends IOException, so a plain `is IOException` check would call it a network error.
    @Test
    fun `a BraintreeException maps to InvalidResponse, not NetworkError`() {
        val error = BraintreeException("bad response")

        val mapped = assertIs<PaymentActionError.InvalidResponse>(error.toPaymentActionError())

        assertEquals(invalidResponseMessage("bad response"), mapped.message)
        assertSame(error, mapped.cause)
    }

    // The configuration fetch wraps its IOException in a ConfigurationException, a BraintreeException.
    @Test
    fun `a ConfigurationException caused by an IOException maps to NetworkError`() {
        val error = ConfigurationException("Request for configuration has failed: offline", IOException("offline"))

        val mapped = assertIs<PaymentActionError.NetworkError>(error.toPaymentActionError())

        assertEquals("Request for configuration has failed: offline", mapped.message)
        assertSame(error, mapped.cause)
    }

    @Test
    fun `a ConfigurationException without an IOException cause maps to InvalidResponse`() {
        val error = ConfigurationException("Configuration responseBody is null")

        val mapped = assertIs<PaymentActionError.InvalidResponse>(error.toPaymentActionError())

        assertSame(error, mapped.cause)
    }

    @Test
    fun `a JSONException maps to InvalidResponse`() {
        val error = JSONException("No value for data")

        val mapped = assertIs<PaymentActionError.InvalidResponse>(error.toPaymentActionError())

        assertEquals(invalidResponseMessage("No value for data"), mapped.message)
        assertSame(error, mapped.cause)
    }

    @Test
    fun `any other error maps to InvalidResponse`() {
        val error = IllegalStateException("unexpected")

        val mapped = assertIs<PaymentActionError.InvalidResponse>(error.toPaymentActionError())

        assertEquals(invalidResponseMessage("unexpected"), mapped.message)
        assertSame(error, mapped.cause)
    }

    @Test
    fun `an error without a message gets the generic message for its type`() {
        assertEquals(
            PaymentActionError.INVALID_RESPONSE_PREFIX + PaymentActionError.UNKNOWN_REASON,
            IllegalStateException().toPaymentActionError().message,
        )
        assertEquals(
            PaymentActionError.NETWORK_ERROR_MESSAGE,
            IOException("  ").toPaymentActionError().message,
        )
    }

    @Test
    fun `errors with a fixed message use it`() {
        assertEquals(PaymentActionError.CLIENT_TOKEN_REQUIRED_MESSAGE, PaymentActionError.ClientTokenRequired().message)
        assertEquals(
            "3D Secure isn't set up for this merchant account.",
            PaymentActionError.ThreeDSecureNotConfigured().message,
        )
        assertEquals(ChallengeCoordinator.FOREGROUND_REQUIRED_MESSAGE, PaymentActionError.ForegroundRequired().message)
        assertEquals(ChallengeCoordinator.CHALLENGE_TIMED_OUT_MESSAGE, PaymentActionError.ThreeDSecureTimedOut().message)
    }

    // A shared instance would keep the stack trace of wherever it was first created.
    @Test
    fun `errors with a fixed message are new instances each time`() {
        assertNotSame(PaymentActionError.ClientTokenRequired(), PaymentActionError.ClientTokenRequired())
    }
}
