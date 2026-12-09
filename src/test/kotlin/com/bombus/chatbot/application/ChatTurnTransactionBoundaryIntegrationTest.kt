package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.HandleIncomingWhatsAppMessageUseCase
import com.bombus.chatbot.application.port.inbound.IncomingMessage
import com.bombus.chatbot.application.port.outbound.ConversationAiPort
import com.bombus.chatbot.domain.AgentCompletion
import com.bombus.chatbot.domain.AgentMessage
import com.bombus.chatbot.domain.AgentProfile
import com.bombus.chatbot.domain.AssistantToolCall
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
    private var registeredUserId: Long? = null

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
        jdbc.update("DELETE FROM sessao_onboarding WHERE phone_number = ?", UNKNOWN_PHONE)
        registeredUserId?.let { id ->
            jdbc.update("DELETE FROM sessao_chat WHERE usuario_whatsapp_id IN (SELECT id FROM usuario_whatsapp WHERE usuario_id = ?)", id)
            jdbc.update("DELETE FROM usuario_whatsapp WHERE usuario_id = ?", id)
            jdbc.update("DELETE FROM meliponario WHERE owner_id = ?", id)
            jdbc.update("DELETE FROM usuario WHERE id = ?", id)
            registeredUserId = null
        }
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
    fun `onboarding turn calls the model with no transaction open`() {
        ai.script += AgentCompletion.FinalReply("Olá, sou o Bombus")

        val reply = useCase.handle(IncomingMessage(UNKNOWN_PHONE, "oi"))

        assertThat(reply).isEqualTo("Olá, sou o Bombus")
        assertThat(ai.transactionStates).containsExactly(false)
        assertThat(ai.profiles.single()).isInstanceOf(AgentProfile.Prospect::class.java)
    }

    @Test
    fun `onboarding registration commits all rows`() {
        jdbc.update(
            """
            INSERT INTO sessao_onboarding (phone_number, conversation_context, last_message_at, expires_at, draft_nome, draft_meliponario_nome, draft_proposed_at, counter_day, message_count)
            VALUES (?, '[]'::jsonb, now(), now() + interval '10 minutes', 'Maria', 'Flor do Mato', now() - interval '1 minute', current_date, 1)
            """.trimIndent(),
            UNKNOWN_PHONE,
        )
        ai.script += AgentCompletion.ToolCalls(
            listOf(
                AssistantToolCall(
                    "c1",
                    ChatToolNames.REGISTER_ACCOUNT,
                    """{"name":"Maria","meliponarioName":"Flor do Mato","confirmed":true}""",
                ),
            ),
        )

        val reply = useCase.handle(IncomingMessage(UNKNOWN_PHONE, "sim"))

        assertThat(reply).isEqualTo(OnboardingReplies.welcome("Maria", "Flor do Mato"))
        assertThat(ai.transactionStates).containsExactly(false)
        val userId = jdbc.queryForObject(
            "SELECT usuario_id FROM usuario_whatsapp WHERE phone_number = ?",
            Long::class.java,
            UNKNOWN_PHONE,
        )!!
        registeredUserId = userId
        assertThat(jdbc.queryForObject("SELECT nome FROM usuario WHERE id = ?", String::class.java, userId)).isEqualTo("Maria")
        assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM meliponario m JOIN meliponario_membro mb ON mb.meliponario_id = m.id WHERE mb.usuario_id = ? AND m.name = 'Flor do Mato'",
                Int::class.java,
                userId,
            ),
        ).isEqualTo(1)
        assertThat(
            jdbc.queryForObject("SELECT COUNT(*) FROM sessao_onboarding WHERE phone_number = ?", Int::class.java, UNKNOWN_PHONE),
        ).isZero()
        assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM sessao_chat s JOIN usuario_whatsapp w ON w.id = s.usuario_whatsapp_id WHERE w.usuario_id = ?",
                Int::class.java,
                userId,
            ),
        ).isEqualTo(1)
    }

    class TransactionRecordingAi : ConversationAiPort {
        val transactionStates: MutableList<Boolean> = java.util.Collections.synchronizedList(mutableListOf())
        val profiles: MutableList<AgentProfile> = java.util.Collections.synchronizedList(mutableListOf())
        val script: MutableList<AgentCompletion> = java.util.Collections.synchronizedList(mutableListOf())

        fun reset() {
            transactionStates.clear()
            profiles.clear()
            script.clear()
        }

        override fun complete(
            profile: AgentProfile,
            messages: List<AgentMessage>,
            tools: List<ToolDefinition>,
        ): AgentCompletion {
            transactionStates += TransactionSynchronizationManager.isActualTransactionActive()
            profiles += profile
            return if (script.isEmpty()) AgentCompletion.FinalReply("ok") else script.removeAt(0)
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
