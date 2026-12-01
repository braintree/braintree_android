package com.braintreepayments.api.core

import android.content.Context
import android.net.Uri
import androidx.annotation.RestrictTo

/**
 * An internal repository that holds properties set by the integrating merchant.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
class MerchantRepository {

    lateinit var applicationContext: Context
    lateinit var integrationType: IntegrationType

    /**
     * The authorization of the most recently created [BraintreeClient].
     *
     * Only read by components without a [BraintreeClient] reference (the PayPal and Venmo launchers,
     * as a fallback); clients must use [BraintreeClient.authorization] instead.
     */
    @get:Deprecated(
        "Returns the authorization of the most recently created BraintreeClient, " +
            "which may not be the caller's. Use BraintreeClient.authorization; " +
            "components without a client reference may use authorizationOrNull as a fallback."
    )
    lateinit var authorization: Authorization

    /**
     * The most recently created [BraintreeClient]'s authorization, or null if no client exists yet.
     */
    @Suppress("DEPRECATION")
    val authorizationOrNull: Authorization?
        get() = if (::authorization.isInitialized) authorization else null

    lateinit var returnUrlScheme: String
    var appLinkReturnUri: Uri? = null

    var deepLinkFallbackUrlScheme: String? = null

    companion object {

        /**
         * Singleton instance of the MerchantRepository.
         */
        val instance: MerchantRepository by lazy { MerchantRepository() }
    }
}
