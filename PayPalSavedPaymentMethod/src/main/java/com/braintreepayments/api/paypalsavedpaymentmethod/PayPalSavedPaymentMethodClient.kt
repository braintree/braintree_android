package com.braintreepayments.api.paypalsavedpaymentmethod

import android.content.Context
import android.net.Uri
import com.braintreepayments.api.core.AnalyticsEventParams
import com.braintreepayments.api.core.BraintreeClient
import com.braintreepayments.api.core.BraintreeException
import com.braintreepayments.api.core.ClientToken
import com.braintreepayments.api.core.ExperimentalBetaApi
import com.braintreepayments.api.core.GraphQLConstants
import com.braintreepayments.api.core.MerchantRepository
import com.braintreepayments.api.paypal.PayPalCheckoutRequest
import com.braintreepayments.api.paypal.PayPalClient
import com.braintreepayments.api.paypal.PayPalPaymentAuthRequest
import com.braintreepayments.api.paypal.PayPalPaymentAuthResult
import com.braintreepayments.api.paypal.PayPalResult
import com.braintreepayments.api.paypalsavedpaymentmethod.model.PayPalCreditMessagingResult
import com.braintreepayments.api.paypalsavedpaymentmethod.model.PayPalSavedPaymentMethodSummary
import com.braintreepayments.api.sharedutils.Json
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

/**
 * Fetches what to display for a buyer's vaulted PayPal payment method: the buyer's saved funding instrument, and the
 * Pay Later message that accompanies it. Also runs the PayPal side of the edit flow; the views launch the paysheet
 * with `PayPalLauncher` between [createEditFundingInstrumentAuthRequest] and [tokenize].
 *
 * Requires a client token generated with the buyer's payment method ID. A tokenization key carries no
 * `paymentMethodIdJwt`, so the saved funding instrument cannot be resolved. [buttonSessionId] goes on its fetches,
 * its analytics events and the PayPal events of its edit, so PayPal can link them.
 */
@OptIn(ExperimentalBetaApi::class)
internal class PayPalSavedPaymentMethodClient internal constructor(
    private val braintreeClient: BraintreeClient,
    private val payPalClient: PayPalClient,
    private val merchantRepository: MerchantRepository = MerchantRepository.instance,
    val buttonSessionId: String = newButtonSessionId(),
    private val uiType: String? = null
) {

    /**
     * @param context an Android Context.
     * @param authorization a client token generated with the buyer's payment method ID.
     * @param appLinkReturnUrl the Android App Link used to return to the app from the PayPal paysheet.
     * @param deepLinkFallbackUrlScheme a return URL scheme used when the App Link is not available.
     */
    constructor(
        context: Context,
        authorization: String,
        appLinkReturnUrl: Uri,
        deepLinkFallbackUrlScheme: String? = null,
        uiType: String? = null,
        buttonSessionId: String = newButtonSessionId()
    ) : this(
        BraintreeClient(
            context = context,
            authorization = authorization,
            deepLinkFallbackUrlScheme = deepLinkFallbackUrlScheme,
            appLinkReturnUri = appLinkReturnUrl
        ),
        uiType,
        buttonSessionId
    )

    // One BraintreeClient, shared with PayPalClient.
    private constructor(braintreeClient: BraintreeClient, uiType: String?, buttonSessionId: String) :
        this(braintreeClient, PayPalClient(braintreeClient), buttonSessionId = buttonSessionId, uiType = uiType)

    /**
     * Starts the edit flow by creating the PayPal auth request, seeded with the buyer's billing agreement. Launch it
     * with `PayPalLauncher`, then pass the result to [tokenize].
     *
     * @param context an Android Context.
     * @param payPalCheckoutRequest the checkout the edited funding instrument applies to.
     * @return [PayPalSavedPaymentMethodAuthRequest.ReadyToLaunch] with the request to hand to `PayPalLauncher`, or
     * [PayPalSavedPaymentMethodAuthRequest.Failure] if the authorization is not a client token
     * ([PayPalSavedPaymentMethodException.InvalidAuthorization]), the client token carries no payment method ID JWT
     * ([PayPalSavedPaymentMethodException.MissingPaymentMethodIdJwt]), or PayPal fails to build the request. The
     * preconditions are checked before any request, so the paysheet never opens as a regular checkout.
     */
    suspend fun createEditFundingInstrumentAuthRequest(
        context: Context,
        payPalCheckoutRequest: PayPalCheckoutRequest
    ): PayPalSavedPaymentMethodAuthRequest {
        editPreconditionFailure()?.let { return PayPalSavedPaymentMethodAuthRequest.Failure(it) }
        val request = payPalClient.createPaymentAuthRequestForEditFi(context, payPalCheckoutRequest, buttonSessionId)
        return when (request) {
            is PayPalPaymentAuthRequest.ReadyToLaunch -> PayPalSavedPaymentMethodAuthRequest.ReadyToLaunch(request)
            is PayPalPaymentAuthRequest.Failure -> PayPalSavedPaymentMethodAuthRequest.Failure(request.error)
        }
    }

    /**
     * Why an edit can't start, or `null` when it can: the authorization must be a client token that carries a payment
     * method ID JWT. [createEditFundingInstrumentAuthRequest] fails with it before any request, so no
     * `paypal:tokenize:started` follows.
     */
    fun editPreconditionFailure(): PayPalSavedPaymentMethodException? {
        val clientToken = merchantRepository.authorization as? ClientToken
            ?: return PayPalSavedPaymentMethodException.InvalidAuthorization()
        return if (clientToken.paymentMethodIdJwt == null) {
            PayPalSavedPaymentMethodException.MissingPaymentMethodIdJwt()
        } else {
            null
        }
    }

    /**
     * Tokenizes the PayPal account once the buyer returns from the edit flow. On success, the nonce's `paymentId` is
     * the approved order ID to pass to [fetchPaymentMethod] with
     * [PayPalFundingInstrumentFetchType.BUYER_UPDATED_BILLING_AGREEMENT].
     *
     * @param paymentAuthResult the success returned by `PayPalLauncher.handleReturnToApp`.
     */
    suspend fun tokenize(paymentAuthResult: PayPalPaymentAuthResult.Success): PayPalResult =
        payPalClient.tokenize(paymentAuthResult)

    /**
     * Fetches the funding instrument details for a vaulted PayPal payment method.
     *
     * Callers should catch broadly and rethrow [kotlin.coroutines.cancellation.CancellationException].
     *
     * @param fundingInstrumentType Which funding instrument to resolve.
     * [PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT] uses the payment method ID JWT carried by the
     * client token; [PayPalFundingInstrumentFetchType.BUYER_UPDATED_BILLING_AGREEMENT] requires [orderId].
     * @param orderId The approved checkout order ID. Required for a buyer updated billing agreement and ignored
     * otherwise.
     * @param merchantAccountId Optional. A non-default merchant account to resolve the funding instrument against.
     * Applies to both fetch types and is omitted from the request when null.
     * @return The funding instrument details to display for the buyer, or a summary with `isAddInstrumentRequired` set
     * when the buyer has to add a card.
     * @throws PayPalSavedPaymentMethodException if the authorization is not a client token, the identity field for
     * [fundingInstrumentType] is missing or blank, or the response is empty, is not valid JSON, or cannot be parsed.
     * @throws BraintreeException if the GraphQL response contains any other error, or the configuration can't be
     * fetched.
     * @throws java.io.IOException if the request fails.
     */
    @Suppress("ThrowsCount")
    suspend fun fetchPaymentMethod(
        fundingInstrumentType: PayPalFundingInstrumentFetchType,
        orderId: String? = null,
        merchantAccountId: String? = null
    ): PayPalSavedPaymentMethodSummary {
        val clientToken = requireClientToken()

        // The API rejects the request unless exactly the identity field matching the fetch type is sent.
        val body = when (fundingInstrumentType) {
            PayPalFundingInstrumentFetchType.BUYER_DEFAULT_BILLING_AGREEMENT -> {
                val paymentMethodIdJwt = clientToken.paymentMethodIdJwt
                    ?: throw PayPalSavedPaymentMethodException.MissingPaymentMethodIdJwt()

                PayPalFundingInstrumentDetailsGraphQLBody(
                    fundingInstrumentType = fundingInstrumentType,
                    buttonSessionId = buttonSessionId,
                    paymentMethodIdJwt = paymentMethodIdJwt,
                    orderId = null,
                    merchantAccountId = merchantAccountId
                )
            }

            PayPalFundingInstrumentFetchType.BUYER_UPDATED_BILLING_AGREEMENT -> {
                if (orderId.isNullOrBlank()) throw PayPalSavedPaymentMethodException.MissingOrderId()

                PayPalFundingInstrumentDetailsGraphQLBody(
                    fundingInstrumentType = fundingInstrumentType,
                    buttonSessionId = buttonSessionId,
                    paymentMethodIdJwt = null,
                    orderId = orderId,
                    merchantAccountId = merchantAccountId
                )
            }
        }

        val responseBody = braintreeClient.sendGraphQLPOST(body.toJson())
        if (responseBody.isEmpty()) throw PayPalSavedPaymentMethodException.EmptyBodyReturned()

        // GraphQL returns errors in a 200 response, so they are checked here. Needing a card is something to show the
        // buyer, not a failure, so it's returned instead of thrown.
        val response = try {
            JSONObject(responseBody)
        } catch (e: JSONException) {
            throw PayPalSavedPaymentMethodException.FailedToParseSummary(e)
        }
        val errors = response.optJSONArray(GraphQLConstants.Keys.ERRORS)
        if (errors.containsAddInstrumentRequired()) {
            return PayPalSavedPaymentMethodSummary.ADD_INSTRUMENT_REQUIRED_SUMMARY
        }
        if (errors != null && errors.length() > 0) {
            val message = Json.optString(errors.optJSONObject(0), GraphQLConstants.Keys.MESSAGE, null)
                ?.takeIf { it.isNotBlank() }
            throw BraintreeException(message ?: GRAPHQL_ERROR_FALLBACK_MESSAGE)
        }

        val details = response
            .optJSONObject(DATA_KEY)
            ?.optJSONObject(PAYPAL_FUNDING_INSTRUMENT_DETAILS_KEY)
        return PayPalSavedPaymentMethodSummary.fromJson(details)
            ?: throw PayPalSavedPaymentMethodException.FailedToParseSummary()
    }

    /**
     * Fetches the PayPal Pay Later message to display alongside the funding instrument. The message is optional, so
     * when this throws, callers should hide only the Pay Later message and keep showing the funding instrument; it
     * must not fail checkout.
     *
     * Callers should catch broadly and rethrow [kotlin.coroutines.cancellation.CancellationException].
     *
     * @param amount The order amount the message is calculated from, for example `"55.00"`.
     * @param currencyCode The ISO-4217 currency code for [amount], for example `"USD"`.
     * @return The Pay Later message to display.
     * @throws PayPalSavedPaymentMethodException if the authorization is not a client token, the response is empty or
     * not valid JSON, or PayPal returns no message.
     * @throws BraintreeException if the configuration can't be fetched.
     * @throws java.io.IOException if the request fails.
     */
    @Suppress("ThrowsCount")
    suspend fun fetchCreditPresentmentMessages(
        amount: String,
        currencyCode: String
    ): PayPalCreditMessagingResult {
        requireClientToken()

        val configuration = braintreeClient.getConfiguration()
        val baseUrl = if (configuration.environment == PRODUCTION) PRODUCTION_BASE_URL else SANDBOX_BASE_URL
        val responseBody = braintreeClient.sendPOST(
            url = "$baseUrl$CREDIT_PRESENTMENT_MESSAGES_PATH",
            data = PayPalCreditMessagingRequest(amount = amount, currencyCode = currencyCode).toJson().toString()
        )
        if (responseBody.isEmpty()) throw PayPalSavedPaymentMethodException.EmptyBodyReturned()

        val response = try {
            JSONObject(responseBody)
        } catch (e: JSONException) {
            throw PayPalSavedPaymentMethodException.MissingPreferredMessage(e)
        }
        return PayPalCreditMessagingResult.fromJson(response)
            ?: throw PayPalSavedPaymentMethodException.MissingPreferredMessage()
    }

    /** Sends [eventName] with [params], this component's [buttonSessionId] and its UI type. */
    fun sendAnalyticsEvent(
        eventName: String,
        params: AnalyticsEventParams = AnalyticsEventParams(),
        sendImmediately: Boolean = true
    ) {
        braintreeClient.sendAnalyticsEvent(
            eventName,
            params.copy(buttonSessionId = buttonSessionId, uiType = uiType),
            sendImmediately
        )
    }

    private fun requireClientToken(): ClientToken =
        merchantRepository.authorization as? ClientToken
            ?: throw PayPalSavedPaymentMethodException.InvalidAuthorization()

    private fun JSONArray?.containsAddInstrumentRequired(): Boolean {
        if (this == null) return false
        return (0 until length()).any { index ->
            Json.optString(optJSONObject(index), GraphQLConstants.Keys.MESSAGE, null) == ADD_INSTRUMENT_REQUIRED
        }
    }

    private companion object {
        const val DATA_KEY = "data"
        const val PAYPAL_FUNDING_INSTRUMENT_DETAILS_KEY = "paypalFundingInstrumentDetails"
        const val GRAPHQL_ERROR_FALLBACK_MESSAGE = "Unable to fetch the funding instrument details."

        /** The error message PayPal sends when the buyer has no funding instrument it can charge. */
        const val ADD_INSTRUMENT_REQUIRED = "ADD_INSTRUMENT_REQUIRED"

        const val PRODUCTION = "production"
        const val PRODUCTION_BASE_URL = "https://api.paypal.com"
        const val SANDBOX_BASE_URL = "https://api.sandbox.paypal.com"
        const val CREDIT_PRESENTMENT_MESSAGES_PATH = "/v2/credit/fetch-presentment-messages"
    }
}

/** A new render ID: a UUID without dashes, the format of the SDK's `session_id`. */
internal fun newButtonSessionId(): String = UUID.randomUUID().toString().replace("-", "")
