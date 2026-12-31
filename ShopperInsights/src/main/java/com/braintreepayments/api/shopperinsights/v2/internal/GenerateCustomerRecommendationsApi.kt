package com.braintreepayments.api.shopperinsights.v2.internal

import com.braintreepayments.api.core.BraintreeClient
import com.braintreepayments.api.core.BraintreeException
import com.braintreepayments.api.core.ExperimentalBetaApi
import com.braintreepayments.api.core.GraphQLConstants
import com.braintreepayments.api.shopperinsights.v2.CustomerRecommendations
import com.braintreepayments.api.shopperinsights.v2.CustomerSessionRequest
import com.braintreepayments.api.shopperinsights.v2.PaymentOptions
import org.json.JSONException
import org.json.JSONObject
import kotlin.coroutines.cancellation.CancellationException

/**
 * API to return customer recommendations using the `GenerateCustomerRecommendations` GraphQL mutation.
 */
@ExperimentalBetaApi
@Suppress("TooGenericExceptionCaught")
internal class GenerateCustomerRecommendationsApi(
    private val braintreeClient: BraintreeClient,
    private val customerSessionRequestBuilder: CustomerSessionRequestBuilder = CustomerSessionRequestBuilder(),
) {
    sealed class GenerateCustomerRecommendationsResult {
        data class Success(
            val customerRecommendations: CustomerRecommendations,
        ) : GenerateCustomerRecommendationsResult()

        data class Error(
            val error: Exception,
        ) : GenerateCustomerRecommendationsResult()
    }

    suspend fun execute(
        customerSessionRequest: CustomerSessionRequest?,
        sessionId: String?,
    ): GenerateCustomerRecommendationsResult =
        try {
            val params = JSONObject()
            params.put(
                QUERY,
                """
                mutation GenerateCustomerRecommendations(${'$'}input: GenerateCustomerRecommendationsInput!) {
                    generateCustomerRecommendations(input: ${'$'}input) {
                        sessionId
                        isInPayPalNetwork
                        paymentRecommendations {
                            paymentOption
                            recommendedPriority
                        }
                        expiresAt
                    }
                }
                """.trimIndent(),
            )

            params.put(VARIABLES, assembleVariables(sessionId, customerSessionRequest))

            try {
                val responseBody = braintreeClient.sendGraphQLPOST(params)
                val recommendationsResult = parseRecommendationsResponse(responseBody)
                GenerateCustomerRecommendationsResult.Success(recommendationsResult)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                GenerateCustomerRecommendationsResult.Error(e)
            }
        } catch (e: JSONException) {
            GenerateCustomerRecommendationsResult.Error(e)
        }

    @Throws(JSONException::class)
    private fun assembleVariables(
        sessionId: String?,
        customerSessionRequest: CustomerSessionRequest?,
    ): JSONObject {
        val input =
            JSONObject().apply {
                putOpt(SESSION_ID, sessionId)

                if (customerSessionRequest != null) {
                    val jsonRequestObjects = customerSessionRequestBuilder.createRequestObjects(customerSessionRequest)
                    put(CUSTOMER, jsonRequestObjects.customer)
                    putOpt(PURCHASE_UNITS, jsonRequestObjects.purchaseUnits)
                    putOpt(PAYPAL_CAMPAIGNS, jsonRequestObjects.campaigns)
                }
            }

        return JSONObject().put(INPUT, input)
    }

    @Throws(JSONException::class, BraintreeException::class)
    private fun parseRecommendationsResponse(responseBody: String): CustomerRecommendations {
        val jsonObject = JSONObject(responseBody)

        val errors = jsonObject.optJSONArray(GraphQLConstants.Keys.ERRORS)
        if (errors != null && errors.length() > 0) {
            val message = errors.getJSONObject(0).optString(GraphQLConstants.Keys.MESSAGE, responseBody)
            throw BraintreeException(message)
        }

        val data = jsonObject.getJSONObject("data")
        val recommendations = data.getJSONObject(GENERATE_CUSTOMER_RECOMMENDATIONS)

        val sessionId = recommendations.getString(SESSION_ID)
        val isInPayPalNetwork = recommendations.getBoolean("isInPayPalNetwork")
        val paymentRecommendations = recommendations.getJSONArray("paymentRecommendations")
        val expiresAt = recommendations.opt(EXPIRES_AT) as? String

        val paymentOptions = mutableListOf<PaymentOptions>()
        for (i in 0 until paymentRecommendations.length()) {
            val recommendation = paymentRecommendations.getJSONObject(i)
            paymentOptions.add(
                PaymentOptions(
                    paymentOption = recommendation.getString("paymentOption"),
                    recommendedPriority = recommendation.getInt("recommendedPriority"),
                ),
            )
        }

        return CustomerRecommendations(
            sessionId = sessionId,
            isInPayPalNetwork = isInPayPalNetwork,
            paymentRecommendations = paymentOptions,
            expiresAt = expiresAt,
        )
    }

    companion object {
        private const val QUERY = "query"
        private const val VARIABLES = "variables"
        private const val INPUT = "input"
        private const val SESSION_ID = "sessionId"
        private const val CUSTOMER = "customer"
        private const val PURCHASE_UNITS = "purchaseUnits"
        private const val PAYPAL_CAMPAIGNS = "paypalCampaigns"
        private const val GENERATE_CUSTOMER_RECOMMENDATIONS = "generateCustomerRecommendations"
        private const val EXPIRES_AT = "expiresAt"
    }
}
