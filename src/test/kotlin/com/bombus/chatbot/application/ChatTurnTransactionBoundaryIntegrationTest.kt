package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.HandleIncomingWhatsAppMessageUseCase
import com.bombus.chatbot.application.port.inbound.IncomingMessage
import com.bombus.chatbot.application.port.outbound.ConversationAiPort
import com.bombus.chatbot.domain.AgentCompletion
import com.bombus.chatbot.domain.AgentMessage
import com.bombus.chatbot.domain.AgentProfile
import com.bombus.chatbot.domain.ToolDefinition
import com.bombus.config.BombusApplication
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

/**
 * Pins D-11: the router is non-transactional and the linked turn runs inside a real
 * transaction. Deliberately not @Transactional itself, or the assertion would be vacuous.
 */
@Testcontainers
@SpringBootTest(
    classes = [BombusApplication::class, ChatTurnTransactionBoundaryIntegrationTest.Config::class],
    properties = [
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "twilio.auth-token=test-auth-token",
        "twilio.public-base-url=https://example.test",
        "openai.api-key=test-openai-key",
    ],
)
class ChatTurnTransactionBoundaryIntegrationTest {

    @Autowired
    private lateinit var useCase: HandleIncomingWhatsAppMessageUseCase

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var ai: TransactionRecordingAi

    private var usuarioId = 0L

    @BeforeEach
    fun seed() {
        ai.reset()
        usuarioId = jdbc.queryForObject(
            "INSERT INTO usuario (nome) VALUES ('Ana') RETURNING id",
            Long::class.java,
        )!!
        jdbc.update(
            "INSERT INTO usuario_whatsapp (usuario_id, phone_number, display_name) VALUES (?, ?, 'Ana')",
            usuarioId,
            LINKED_PHONE,
        )
    }

    @AfterEach
    fun cleanUp() {
        jdbc.update(
            "DELETE FROM sessao_chat WHERE usuario_whatsapp_id IN (SELECT id FROM usuario_whatsapp WHERE usuario_id = ?)",
            usuarioId,
        )
        jdbc.update("DELETE FROM usuario_whatsapp WHERE usuario_id = ?", usuarioId)
        jdbc.update("DELETE FROM usuario WHERE id = ?", usuarioId)
    }

    @Test
    fun `linked turn runs the model inside a transaction and writes the session`() {
        val reply = useCase.handle(IncomingMessage(LINKED_PHONE, "oi"))

        assertThat(reply).isEqualTo("ok")
        assertThat(ai.transactionStates).containsExactly(true)
        val sessions = jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM sessao_chat s JOIN usuario_whatsapp w ON w.id = s.usuario_whatsapp_id
            WHERE w.usuario_id = ?
            """.trimIndent(),
            Int::class.java,
            usuarioId,
        )
        assertThat(sessions).isEqualTo(1)
    }

    @Test
    fun `unknown number gets the not-linked message and never reaches the model`() {
        val reply = useCase.handle(IncomingMessage(UNKNOWN_PHONE, "oi"))

        assertThat(reply).isEqualTo(
            "Não encontrei uma conta vinculada a este número. Por favor, entre em contato com o suporte.",
        )
        assertThat(ai.transactionStates).isEmpty()
    }

    class TransactionRecordingAi : ConversationAiPort {
        val transactionStates: MutableList<Boolean> = java.util.Collections.synchronizedList(mutableListOf())

        fun reset() = transactionStates.clear()

        override fun complete(
            profile: AgentProfile,
            messages: List<AgentMessage>,
            tools: List<ToolDefinition>,
        ): AgentCompletion {
            transactionStates += TransactionSynchronizationManager.isActualTransactionActive()
            return AgentCompletion.FinalReply("ok")
        }
    }

    @TestConfiguration
    class Config {
        @Bean
        @Primary
        fun transactionRecordingAi(): TransactionRecordingAi = TransactionRecordingAi()
    }

    companion object {
        private const val LINKED_PHONE = "+5511988887777"
        private const val UNKNOWN_PHONE = "+5511900000000"

        @Container
        @ServiceConnection
        @JvmStatic
        val postgres = PostgreSQLContainer("postgres:17")
    }
}
