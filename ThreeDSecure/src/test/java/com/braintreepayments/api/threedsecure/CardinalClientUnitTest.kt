package com.braintreepayments.api.threedsecure

import android.content.Context
import androidx.fragment.app.FragmentActivity
import com.braintreepayments.api.core.BraintreeException
import com.braintreepayments.api.core.Configuration
import com.cardinalcommerce.cardinalmobilesdk.Cardinal
import com.cardinalcommerce.cardinalmobilesdk.enums.CardinalEnvironment
import com.cardinalcommerce.cardinalmobilesdk.enums.CardinalUiType
import com.cardinalcommerce.cardinalmobilesdk.models.CardinalChallengeObserver
import com.cardinalcommerce.cardinalmobilesdk.models.CardinalConfigurationParameters
import com.cardinalcommerce.cardinalmobilesdk.services.CardinalInitService
import com.cardinalcommerce.cardinalmobilesdk.services.CardinalValidateReceiver
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

@Suppress("MaxLineLength", "ktlint:standard:max-line-length")
class CardinalClientUnitTest {
    private lateinit var cardinalInstance: Cardinal
    private lateinit var activity: FragmentActivity
    private lateinit var configuration: Configuration
    private lateinit var context: Context
    private lateinit var cardinalValidateReceiver: CardinalValidateReceiver
    private lateinit var cardinalChallengeObserver: CardinalChallengeObserver

    @BeforeEach
    fun beforeEach() {
        mockkStatic(Cardinal::class)

        context = mockk(relaxed = true)
        configuration = mockk(relaxed = true)
        cardinalInstance = mockk(relaxed = true)
        activity = mockk(relaxed = true)
        cardinalValidateReceiver = mockk(relaxed = true)
        cardinalChallengeObserver = mockk(relaxed = true)
    }

    @Test
    @Throws(BraintreeException::class)
    fun `when initialize is called, configures default cardinal configuration parameters`() =
        runTest {
            every { Cardinal.getInstance() } returns cardinalInstance
            every { cardinalInstance.init(any(), any()) } answers {
                secondArg<CardinalInitService>().onSetupCompleted("session-id")
            }

            val sut = CardinalClient()
            val request = ThreeDSecureRequest()
            sut.initialize(context, configuration, request)

            val parametersSlot = slot<CardinalConfigurationParameters>()
            verify { cardinalInstance.configure(context, capture(parametersSlot)) }

            val parameters = parametersSlot.captured
            assertEquals(CardinalEnvironment.STAGING, parameters.environment)
            assertEquals(8000, parameters.requestTimeout.toLong())
            assertTrue(parameters.isEnableDFSync)
        }

    @Test
    @Throws(BraintreeException::class)
    fun `when initialize is called with v2UiCustomization set, sets toolbar customization on cardinal configuration parameters`() =
        runTest {
            every { Cardinal.getInstance() } returns cardinalInstance
            every { cardinalInstance.init(any(), any()) } answers {
                secondArg<CardinalInitService>().onSetupCompleted("session-id")
            }

            val sut = CardinalClient()
            val v2UiCustomization = ThreeDSecureV2UiCustomization()
            val request = ThreeDSecureRequest()
            request.v2UiCustomization = v2UiCustomization
            sut.initialize(context, configuration, request)

            val parametersSlot = slot<CardinalConfigurationParameters>()
            verify { cardinalInstance.configure(context, capture(parametersSlot)) }

            val parameters = parametersSlot.captured
            assertEquals(
                request.v2UiCustomization!!.cardinalUiCustomization.toolbarCustomization,
                parameters.uiCustomization.toolbarCustomization,
            )
        }

    @Test
    @Throws(BraintreeException::class)
    fun `when initialize is called with production environment, configures cardinal environment as production`() =
        runTest {
            every { Cardinal.getInstance() } returns cardinalInstance
            every { configuration.environment } returns "production"
            every { cardinalInstance.init(any(), any()) } answers {
                secondArg<CardinalInitService>().onSetupCompleted("session-id")
            }

            val sut = CardinalClient()
            val request = ThreeDSecureRequest()
            sut.initialize(context, configuration, request)

            val parametersSlot = slot<CardinalConfigurationParameters>()
            verify { cardinalInstance.configure(context, capture(parametersSlot)) }

            val parameters = parametersSlot.captured
            assertEquals(CardinalEnvironment.PRODUCTION, parameters.environment)
        }

    @Test
    @Throws(BraintreeException::class)
    fun `when initialize is called with uiType set, sets uiType on cardinal configuration parameters`() =
        runTest {
            every { Cardinal.getInstance() } returns cardinalInstance
            every { cardinalInstance.init(any(), any()) } answers {
                secondArg<CardinalInitService>().onSetupCompleted("session-id")
            }

            val sut = CardinalClient()
            val request =
                ThreeDSecureRequest().apply {
                    uiType = ThreeDSecureUiType.BOTH
                }
            sut.initialize(context, configuration, request)

            val parametersSlot = slot<CardinalConfigurationParameters>()
            verify { cardinalInstance.configure(context, capture(parametersSlot)) }

            val parameters = parametersSlot.captured
            assertEquals(CardinalUiType.BOTH, parameters.uiType)
        }

    @Test
    @Throws(BraintreeException::class)
    fun `when initialize is called with renderTypes set, sets render types on cardinal configuration parameters`() =
        runTest {
            every { Cardinal.getInstance() } returns cardinalInstance
            every { cardinalInstance.init(any(), any()) } answers {
                secondArg<CardinalInitService>().onSetupCompleted("session-id")
            }

            val sut = CardinalClient()
            val request =
                ThreeDSecureRequest().apply {
                    renderTypes =
                        listOf(
                            ThreeDSecureRenderType.OTP,
                            ThreeDSecureRenderType.SINGLE_SELECT,
                            ThreeDSecureRenderType.MULTI_SELECT,
                            ThreeDSecureRenderType.OOB,
                            ThreeDSecureRenderType.RENDER_HTML,
                        )
                }
            sut.initialize(context, configuration, request)

            val parametersSlot = slot<CardinalConfigurationParameters>()
            verify { cardinalInstance.configure(context, capture(parametersSlot)) }

            val parameters = parametersSlot.captured
            assertEquals(5, parameters.renderType.length())
        }

    @Test
    @Throws(BraintreeException::class)
    fun `when initialize completes setup, returns and stores the consumer session id`() =
        runTest {
            every { Cardinal.getInstance() } returns cardinalInstance
            every { configuration.cardinalAuthenticationJwt } returns "token"

            every { cardinalInstance.init(any(), any()) } answers {
                val service = secondArg<CardinalInitService>()
                service.onSetupCompleted("session-id")
            }

            val sut = CardinalClient()
            val request = ThreeDSecureRequest()
            val result = sut.initialize(context, configuration, request)

            assertEquals("session-id", result)
            assertEquals("session-id", sut.consumerSessionId)
        }

    @Test
    @Throws(BraintreeException::class)
    fun `when initialize validation returns a null session id, throws BraintreeException`() =
        runTest {
            every { Cardinal.getInstance() } returns cardinalInstance
            every { configuration.cardinalAuthenticationJwt } returns "token"

            every { cardinalInstance.init(any(), any()) } answers {
                val service = secondArg<CardinalInitService>()
                service.onValidated(null, null)
            }

            val sut = CardinalClient()
            val request = ThreeDSecureRequest()
            try {
                sut.initialize(context, configuration, request)
                fail("should not get here")
            } catch (e: BraintreeException) {
                assertEquals("consumer session id not available", e.message)
            }
        }

    @Test
    fun `when cardinal configuration is called with a requestorAppUrl, sets threeDSRequestorAppURL`() =
        runTest {
            every { Cardinal.getInstance() } returns cardinalInstance
            every { cardinalInstance.init(any(), any()) } answers {
                secondArg<CardinalInitService>().onSetupCompleted("session-id")
            }

            val sut = CardinalClient()
            val request = ThreeDSecureRequest()
            request.requestorAppUrl = "www.paypal.com"
            sut.initialize(context, configuration, request)

            val parametersSlot = slot<CardinalConfigurationParameters>()
            verify { cardinalInstance.configure(context, capture(parametersSlot)) }

            val parameters = parametersSlot.captured
            assertEquals("www.paypal.com", parameters.threeDSRequestorAppURL)
        }

    @Test
    fun `when cardinal configure throws a runtime exception, initialize throws BraintreeException wrapping it`() =
        runTest {
            every { Cardinal.getInstance() } returns cardinalInstance
            every { configuration.cardinalAuthenticationJwt } returns "token"

            val sut = CardinalClient()
            val runtimeException = RuntimeException("fake message")
            every { cardinalInstance.configure(any(), any()) } throws runtimeException

            val request = ThreeDSecureRequest()
            try {
                sut.initialize(context, configuration, request)
                fail("should not get here")
            } catch (e: BraintreeException) {
                assertEquals("Cardinal SDK configure Error.", e.message)
                assertSame(runtimeException, e.cause)
            }
        }

    @Test
    fun `when cardinal init throws a runtime exception, initialize throws BraintreeException wrapping it`() =
        runTest {
            every { Cardinal.getInstance() } returns cardinalInstance
            every { configuration.cardinalAuthenticationJwt } returns "token"

            val sut = CardinalClient()
            val runtimeException = RuntimeException("fake message")
            every { cardinalInstance.init(any(), any()) } throws runtimeException

            val request = ThreeDSecureRequest()
            try {
                sut.initialize(context, configuration, request)
                fail("should not get here")
            } catch (e: BraintreeException) {
                assertEquals("Cardinal SDK init Error.", e.message)
                assertSame(runtimeException, e.cause)
            }
        }

    @Test
    @Throws(BraintreeException::class)
    fun `when continueLookup is called, continues cardinal lookup with transaction id and pareq`() {
        every { Cardinal.getInstance() } returns cardinalInstance

        val sut = CardinalClient()
        val threeDSecureLookup = mockk<ThreeDSecureLookup>(relaxed = true)

        every { threeDSecureLookup.transactionId } returns "sample-transaction-id"
        every { threeDSecureLookup.pareq } returns "sample-payer-authentication-request"

        val threeDSecureParams = mockk<ThreeDSecureParams>(relaxed = true)
        every { threeDSecureParams.lookup } returns threeDSecureLookup

        sut.continueLookup(threeDSecureParams, cardinalChallengeObserver)
        verify {
            cardinalInstance.cca_continue(
                "sample-transaction-id",
                "sample-payer-authentication-request",
                cardinalChallengeObserver,
            )
        }
    }

    @Test
    fun `when cardinal cca_continue throws a runtime exception, continueLookup throws BraintreeException wrapping it`() {
        every { Cardinal.getInstance() } returns cardinalInstance

        val runtimeException = RuntimeException("fake message")
        every { cardinalInstance.cca_continue(any(), any(), any()) } throws runtimeException

        val sut = CardinalClient()
        val threeDSecureLookup = mockk<ThreeDSecureLookup>(relaxed = true)
        every { threeDSecureLookup.transactionId } returns "sample-transaction-id"
        every { threeDSecureLookup.pareq } returns "sample-payer-authentication-request"

        val threeDSecureParams = mockk<ThreeDSecureParams>(relaxed = true)
        every { threeDSecureParams.lookup } returns threeDSecureLookup

        try {
            sut.continueLookup(threeDSecureParams, cardinalChallengeObserver)
            fail("should not get here")
        } catch (e: BraintreeException) {
            assertEquals("Cardinal SDK cca_continue Error.", e.message)
            assertSame(runtimeException, e.cause)
        }
    }

    @Test
    fun `when continueLookup is called with a null challengeObserver, throws BraintreeException`() {
        val sut = CardinalClient()

        try {
            sut.continueLookup(mockk(), null)
        } catch (e: BraintreeException) {
            assertEquals("challengeObserver is null", e.message)
        }
    }

    @Test
    fun `when cleanup is called, cleans up cardinal instance`() {
        every { Cardinal.getInstance() } returns cardinalInstance

        val sut = CardinalClient()
        sut.cleanup()
        verify { cardinalInstance.cleanup() }
    }
}
