package com.braintreepayments.api.paymentactions

import com.braintreepayments.api.core.BraintreeClient
import com.braintreepayments.api.core.BraintreeException
import com.braintreepayments.api.core.GraphQLConstants
import com.braintreepayments.api.sharedutils.Json
import org.json.JSONException
import org.json.JSONObject
import kotlin.coroutines.cancellation.CancellationException

/**
 * This is a centralized service for handling all Payment Actions related backend requests.
 * It acts as a thin client in order to insulate our payment method specific clients from the
 * networking layer.
 */
internal class PaymentActionsService(
    private val braintreeClient: BraintreeClient,
) {

    /**
     * Submits a payment method to `setPaymentActionPaymentMethod` GraphQL mutation.
     *
     * On success returns a [PaymentActionServiceResult.Success] wrapping the raw [PaymentAction].
     * On failure returns a [PaymentActionServiceResult.Failure] wrapping a [PaymentActionError].
     *
     * @param paymentMethod the [PaymentActionRequest] to submit to GraphQL.
     * @return a [PaymentActionServiceResult] wrapper denoting success or failure.
     */
    suspend fun setPaymentActionPaymentMethod(
        paymentMethod: PaymentActionRequest,
    ): PaymentActionServiceResult {
        return try {
            braintreeClient
                .sendGraphQLPOST(buildSetPaymentActionPaymentMethodQuery(paymentMethod))
                .toPaymentActionServiceResult { data ->
                    data.getJSONObject(SET_PAYMENT_ACTION_PAYMENT_METHOD_KEY).getJSONObject(PAYMENT_ACTION_KEY)
                }
        } catch (exception: Exception) {
            if (exception is CancellationException) throw exception
            PaymentActionServiceResult.Failure(exception.toPaymentActionError())
        }
    }

    /**
     * Self-fetches the current state of the Payment Action scoped to this client's authorization.
     *
     * On success returns a [PaymentActionServiceResult.Success] wrapping the raw [PaymentAction].
     * On failure returns a [PaymentActionServiceResult.Failure] wrapping a [PaymentActionError].
     *
     * @return a [PaymentActionServiceResult] wrapper denoting success or failure.
     */
    suspend fun getPaymentAction(): PaymentActionServiceResult {
        return try {
            braintreeClient
                .sendGraphQLPOST(buildGetPaymentActionQuery())
                .toPaymentActionServiceResult { data -> data.getJSONObject(PAYMENT_ACTION_KEY) }
        } catch (exception: Exception) {
            if (exception is CancellationException) throw exception
            PaymentActionServiceResult.Failure(exception.toPaymentActionError())
        }
    }

    /**
     * Signals that the customer has completed the current `nextAction` (e.g. device data collection
     * or a 3D Secure challenge), advancing the Payment Action to its next state.
     *
     * On success returns a [PaymentActionServiceResult.Success] wrapping the raw [PaymentAction],
     * which may carry a new `nextAction` if another customer action is required.
     * On failure returns a [PaymentActionServiceResult.Failure] wrapping a [PaymentActionError].
     *
     * @param completedAction the completed action's payload — mirrors the GraphQL `@oneOf` input.
     * @return a [PaymentActionServiceResult] wrapper denoting success or failure.
     */
    suspend fun signalCustomerActionComplete(
        completedAction: CustomerCompletedAction,
    ): PaymentActionServiceResult {
        return try {
            braintreeClient
                .sendGraphQLPOST(buildSignalCustomerActionCompleteQuery(completedAction))
                .toPaymentActionServiceResult { data ->
                    data.getJSONObject(SIGNAL_CUSTOMER_ACTION_COMPLETE_KEY).getJSONObject(PAYMENT_ACTION_KEY)
                }
        } catch (exception: Exception) {
            if (exception is CancellationException) throw exception
            PaymentActionServiceResult.Failure(exception.toPaymentActionError())
        }
    }

    private fun buildSetPaymentActionPaymentMethodQuery(paymentMethod: PaymentActionRequest): JSONObject {
        val input = JSONObject().put(PAYMENT_METHOD_KEY, paymentMethod.toGraphQLVariables())
        val variables = JSONObject().put(GraphQLConstants.Keys.INPUT, input)

        val mutation = """
            mutation SetPaymentActionPaymentMethod(${'$'}input: SetPaymentActionPaymentMethodInput!) {
                setPaymentActionPaymentMethod(input: ${'$'}input) {
                    paymentAction {
                        ${paymentMethod.paymentActionSelectionSet()}
                    }
                }
            }
        """.trimIndent()

        return JSONObject()
            .put(GraphQLConstants.Keys.QUERY, mutation)
            .put(GraphQLConstants.Keys.VARIABLES, variables)
    }

    /**
     * Builds the GraphQL request body for the `GetPaymentAction` query, which self-fetches the
     * current Payment Action using the request's auth fingerprint rather than an explicit id.
     */
    private fun buildGetPaymentActionQuery(): JSONObject {
        val query = """
            query GetPaymentAction {
                paymentAction {
                    ${PaymentActionsGraphQLConstants.PAYMENT_ACTION_SELECTION_SET.trimIndent()}
                }
            }
        """.trimIndent()

        return JSONObject()
            .put(GraphQLConstants.Keys.QUERY, query)
            .put(GraphQLConstants.Keys.VARIABLES, JSONObject())
    }

    /**
     * Builds the GraphQL request body for the `SignalCustomerActionComplete` mutation. Omits
     * `paymentActionId`, since the server resolves the Payment Action from the request's auth
     * fingerprint.
     */
    private fun buildSignalCustomerActionCompleteQuery(completedAction: CustomerCompletedAction): JSONObject {
        val input = JSONObject().put(
            PaymentActionsGraphQLConstants.Keys.CUSTOMER_ACTION_COMPLETE,
            completedAction.toGraphQLVariables(),
        )
        val variables = JSONObject().put(GraphQLConstants.Keys.INPUT, input)

        val mutation = """
            mutation SignalCustomerActionComplete(${'$'}input: SignalCustomerActionCompleteInput!) {
                signalCustomerActionComplete(input: ${'$'}input) {
                    paymentAction {
                        ${PaymentActionsGraphQLConstants.PAYMENT_ACTION_SELECTION_SET.trimIndent()}
                    }
                }
            }
        """.trimIndent()

        return JSONObject()
            .put(GraphQLConstants.Keys.QUERY, mutation)
            .put(GraphQLConstants.Keys.VARIABLES, variables)
    }

    /**
     * Parses a `data` -> ... -> `paymentAction` GraphQL response shared by `setPaymentActionPaymentMethod`,
     * `getPaymentAction`, and `signalCustomerActionComplete`.
     *
     * @param extractPaymentAction navigates from the top-level `data` object to the operation-specific
     *   `paymentAction` object, since each operation nests it under a different parent key.
     */
    private fun String.toPaymentActionServiceResult(
        extractPaymentAction: (JSONObject) -> JSONObject,
    ): PaymentActionServiceResult {
        return try {
            val responseJson = JSONObject(this)
            val errors = responseJson.optJSONArray(GraphQLConstants.Keys.ERRORS)
            if (errors != null && errors.length() > 0) {
                // The raw response stays in the cause for debugging; the message is the server's own.
                val message = Json.optString(errors.optJSONObject(0), MESSAGE_KEY, null)
                    ?.takeIf { it.isNotBlank() }
                    ?: PaymentActionError.UNKNOWN_REASON
                return PaymentActionServiceResult.Failure(
                    PaymentActionError.InvalidResponse(message, BraintreeException(responseJson.toString()))
                )
            }

            val paymentActionJson = extractPaymentAction(responseJson.getJSONObject(DATA_KEY))
            PaymentActionServiceResult.Success(paymentActionJson.toPaymentAction())
        } catch (jex: JSONException) {
            PaymentActionServiceResult.Failure(jex.toPaymentActionError())
        } catch (error: PaymentActionError) {
            PaymentActionServiceResult.Failure(error)
        }
    }

    private fun JSONObject.toPaymentAction(): PaymentAction {
        return PaymentAction(
            id = requireString(ID_KEY, MISSING_ID_MESSAGE),
            status = requireString(STATUS_KEY, MISSING_STATUS_MESSAGE).toPaymentActionStatus(),
            version = Json.optString(this, VERSION_KEY, null),
            nextAction = optJSONObject(NEXT_ACTION_KEY)?.toNextAction(),
        )
    }

    private fun JSONObject.toNextAction(): NextAction {
        val typeName = optString(TYPENAME_KEY).takeIf { it.isNotEmpty() }
        return when (typeName) {
            PaymentActionsGraphQLConstants.TypeNames.THREE_D_SECURE_AUTHENTICATION ->
                NextAction.ThreeDSecureAuthentication(bin = requireString(BIN_KEY, MISSING_BIN_MESSAGE))
            PaymentActionsGraphQLConstants.TypeNames.THREE_D_SECURE_CHALLENGE ->
                NextAction.ThreeDSecureChallenge(
                    acsUrl = requireString(ACS_URL_KEY, MISSING_ACS_URL_MESSAGE),
                    challengePayload = requireString(CHALLENGE_PAYLOAD_KEY, MISSING_CHALLENGE_PAYLOAD_MESSAGE),
                    mpiTransactionId = Json.optString(this, MPI_TRANSACTION_ID_KEY, null),
                )
            else -> NextAction.Unrecognized(typeName)
        }
    }

    /**
     * Reads a required string field. A missing, `null` or empty value throws [PaymentActionError.InvalidResponse]
     * with [message]. Reading through [Json.optString] makes JSON `null` a missing value on every org.json version,
     * rather than the string "null" some versions return.
     */
    private fun JSONObject.requireString(key: String, message: String): String =
        Json.optString(this, key, null)?.takeIf { it.isNotEmpty() }
            ?: throw PaymentActionError.InvalidResponse(message)

    private fun String.toPaymentActionStatus(): PaymentActionStatus {
        return try {
            PaymentActionStatus.valueOf(this.uppercase())
        } catch (_: IllegalArgumentException) {
            PaymentActionStatus.UNKNOWN
        }
    }

    companion object {
        internal const val MISSING_ID_MESSAGE = "Missing Payment Action id."
        internal const val MISSING_STATUS_MESSAGE = "Missing Payment Action status."

        internal const val MISSING_BIN_MESSAGE = "The device data collection next action is missing `bin`."
        internal const val MISSING_ACS_URL_MESSAGE = "The challenge next action is missing a valid `acsUrl`."
        internal const val MISSING_CHALLENGE_PAYLOAD_MESSAGE =
            "The challenge next action is missing `challengePayload`."

        private const val MESSAGE_KEY = "message"
        private const val PAYMENT_METHOD_KEY = "paymentMethod"
        private const val DATA_KEY = "data"
        private const val SET_PAYMENT_ACTION_PAYMENT_METHOD_KEY = "setPaymentActionPaymentMethod"
        private const val SIGNAL_CUSTOMER_ACTION_COMPLETE_KEY = "signalCustomerActionComplete"
        private const val PAYMENT_ACTION_KEY = "paymentAction"
        private const val ID_KEY = "id"
        private const val STATUS_KEY = "status"
        private const val VERSION_KEY = "version"
        private const val NEXT_ACTION_KEY = "nextAction"
        private const val TYPENAME_KEY = "__typename"
        private const val BIN_KEY = "bin"
        private const val ACS_URL_KEY = "acsUrl"
        private const val CHALLENGE_PAYLOAD_KEY = "challengePayload"
        private const val MPI_TRANSACTION_ID_KEY = "mpiTransactionId"
    }
}
