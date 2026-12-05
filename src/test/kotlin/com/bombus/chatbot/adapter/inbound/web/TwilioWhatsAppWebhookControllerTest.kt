package com.bombus.chatbot.adapter.inbound.web

import com.bombus.adapter.inbound.web.WebExceptionHandler
import com.bombus.chatbot.application.port.inbound.HandleIncomingWhatsAppMessageUseCase
import com.bombus.chatbot.application.port.inbound.IncomingMessage
import com.bombus.config.BombusApplication
import com.bombus.config.SecurityConfig
import com.bombus.config.TwilioConfig
import org.junit.jupiter.api.Test
import org.mockito.BDDMockito.given
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@WebMvcTest(TwilioWhatsAppWebhookController::class)
@ContextConfiguration(classes = [BombusApplication::class])
@Import(
    TwilioConfig::class,
    SecurityConfig::class,
    TwilioSignatureValidator::class,
    WebExceptionHandler::class,
)
@TestPropertySource(
    properties = [
        "twilio.auth-token=test-auth-token",
        "twilio.public-base-url=https://example.test",
    ],
)
class TwilioWhatsAppWebhookControllerTest(
    @Autowired private val mockMvc: MockMvc,
) {

    @MockitoBean
    private lateinit var handleIncomingMessage: HandleIncomingWhatsAppMessageUseCase

    @Test
    fun `valid signature delegates to the use case and returns its reply as TwiML`() {
        given(handleIncomingMessage.handle(IncomingMessage(phoneNumber = "+5511999999999", text = "quantas colmeias?")))
            .willReturn("Você tem 5 colmeias.")
        val params = linkedMapOf("From" to "whatsapp:+5511999999999", "Body" to "quantas colmeias?")
        val signature = twilioSignature(SIGNED_URL, params)

        mockMvc.post(WEBHOOK_PATH) {
            contentType = MediaType.APPLICATION_FORM_URLENCODED
            header("X-Twilio-Signature", signature)
            params.forEach { (k, v) -> param(k, v) }
        }.andExpect {
            status { isOk() }
            content { contentTypeCompatibleWith(MediaType.TEXT_XML) }
            content { string(org.hamcrest.Matchers.containsString("<Message>")) }
            content { string(org.hamcrest.Matchers.containsString("Você tem 5 colmeias.")) }
        }
    }

    @Test
    fun `location pin form fields are forwarded onto IncomingMessage`() {
        given(
            handleIncomingMessage.handle(
                IncomingMessage(
                    phoneNumber = "+5511999999999",
                    text = "",
                    latitude = 37.7879277,
                    longitude = -122.3937508,
                    address = "375 Beale St, San Francisco, CA 94105",
                    label = "Twilio Inc",
                ),
            ),
        ).willReturn("Localização registrada.")
        val params = linkedMapOf(
            "From" to "whatsapp:+5511999999999",
            "Body" to "",
            "Latitude" to "37.7879277",
            "Longitude" to "-122.3937508",
            "Address" to "375 Beale St, San Francisco, CA 94105",
            "Label" to "Twilio Inc",
        )
        val signature = twilioSignature(SIGNED_URL, params)

        mockMvc.post(WEBHOOK_PATH) {
            contentType = MediaType.APPLICATION_FORM_URLENCODED
            header("X-Twilio-Signature", signature)
            params.forEach { (k, v) -> param(k, v) }
        }.andExpect {
            status { isOk() }
            content { string(org.hamcrest.Matchers.containsString("Localização registrada.")) }
        }
    }

    @Test
    fun `invalid signature returns 403`() {
        val params = linkedMapOf("From" to "whatsapp:+5511999999999", "Body" to "oi")

        mockMvc.post(WEBHOOK_PATH) {
            contentType = MediaType.APPLICATION_FORM_URLENCODED
            header("X-Twilio-Signature", "definitely-not-valid")
            params.forEach { (k, v) -> param(k, v) }
        }.andExpect {
            status { isForbidden() }
            content { contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON) }
            jsonPath("$.title") { value("Forbidden") }
            jsonPath("$.detail") { value("Request signature verification failed") }
            jsonPath("$.status") { value(403) }
        }
    }

    @Test
    fun `missing signature returns 403`() {
        val params = linkedMapOf("From" to "whatsapp:+5511999999999", "Body" to "oi")

        mockMvc.post(WEBHOOK_PATH) {
            contentType = MediaType.APPLICATION_FORM_URLENCODED
            params.forEach { (k, v) -> param(k, v) }
        }.andExpect {
            status { isForbidden() }
            content { contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON) }
            jsonPath("$.title") { value("Forbidden") }
            jsonPath("$.detail") { value("Request signature verification failed") }
        }
    }

    /**
     * Reproduces Twilio's signing algorithm: append each param (sorted by key) as
     * key+value to the URL, then HMAC-SHA1 with the auth token and Base64-encode.
     */
    private fun twilioSignature(url: String, params: Map<String, String>): String {
        val data = StringBuilder(url)
        params.toSortedMap().forEach { (k, v) -> data.append(k).append(v) }
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(AUTH_TOKEN.toByteArray(Charsets.UTF_8), "HmacSHA1"))
        return Base64.getEncoder().encodeToString(mac.doFinal(data.toString().toByteArray(Charsets.UTF_8)))
    }

    companion object {
        const val AUTH_TOKEN = "test-auth-token"
        const val PUBLIC_BASE_URL = "https://example.test"
        const val WEBHOOK_PATH = "/v1/whatsapp/webhook"
        const val SIGNED_URL = "$PUBLIC_BASE_URL$WEBHOOK_PATH"
    }
}
