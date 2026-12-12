package com.braintreepayments.api.uicomponents.util

import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.InvocationInterceptor
import org.junit.jupiter.api.extension.ReflectiveInvocationContext
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.lang.reflect.Method

/**
 * Runs each test method inside a JUnit 4 [TestRule] (e.g. a Compose test rule), since JUnit Jupiter
 * doesn't support `@Rule`. Register with `@JvmField @RegisterExtension`.
 */
class TestRuleExtension(private val rule: TestRule) : InvocationInterceptor {

    override fun interceptTestMethod(
        invocation: InvocationInterceptor.Invocation<Void>,
        invocationContext: ReflectiveInvocationContext<Method>,
        extensionContext: ExtensionContext
    ) {
        val description = Description.createTestDescription(
            extensionContext.requiredTestClass,
            extensionContext.requiredTestMethod.name
        )
        val statement = object : Statement() {
            override fun evaluate() {
                invocation.proceed()
            }
        }
        rule.apply(statement, description).evaluate()
    }
}
