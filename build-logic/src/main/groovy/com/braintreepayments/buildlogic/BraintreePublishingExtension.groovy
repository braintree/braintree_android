package com.braintreepayments.buildlogic

/**
 * DSL for {@code braintreePublishing { ... }}.
 */
class BraintreePublishingExtension {
    /** Maven artifactId and POM name, e.g. "card". */
    String name
    /** POM description. */
    String description
    /** Maven groupId. */
    String groupId = 'com.braintreepayments.api'
}
