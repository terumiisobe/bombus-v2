package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.RegisterWhatsAppAccountCommand
import com.bombus.chatbot.application.port.inbound.RegisterWhatsAppAccountUseCase
import com.bombus.chatbot.application.port.outbound.ChatSessionPort
import com.bombus.chatbot.application.port.outbound.OnboardingSessionPort
import com.bombus.chatbot.application.port.outbound.SaveSessionCommand
import com.bombus.chatbot.application.port.outbound.StoredSession
import com.bombus.chatbot.domain.AccountRegistrationError
import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.ConversationRole
import com.bombus.chatbot.domain.ConversationTurn
import com.bombus.chatbot.domain.PhoneNumber
import com.bombus.chatbot.domain.ProspectRegistration
import com.bombus.colmeia.application.port.inbound.CreateMeliponarioCommand
import com.bombus.colmeia.application.port.inbound.CreateMeliponarioUseCase
import com.bombus.colmeia.domain.ColmeiaCommandError
import com.bombus.config.BombusApplication
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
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
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.time.Instant
import java.time.LocalDate

private const val PHONE = "+5511977776666"
private const val PROPS_NOME = "Ana Souza"
private const val PROPS_MELIPONARIO = "Sítio Abelha"

/**
 * Common setup. Deliberately NOT @Transactional: the use case is called without a surrounding
 * transaction, as in production, so commit/rollback is real. Each subclass has its own Spring
 * context so (c) and (d) can replace one collaborator.
 */
@Testcontainers
abstract class RegisterWhatsAppAccountTransactionTestBase {

    @Autowired
    protected lateinit var useCase: RegisterWhatsAppAccountUseCase

    @Autowired
    protected lateinit var onboarding: OnboardingSessionPort

    @Autowired
    protected lateinit var jdbc: JdbcTemplate

    protected val now: Instant = Instant.parse("2026-01-01T10:00:00Z")

    protected val command = RegisterWhatsAppAccountCommand(
        phone = PhoneNumber(PHONE),
        registration = ProspectRegistration(PROPS_NOME, PROPS_MELIPONARIO),
        seedContext = ConversationContext(
            listOf(
                ConversationTurn(ConversationRole.USER, "sim, vamos"),
                ConversationTurn(ConversationRole.ASSISTANT, "Bem-vinda!"),
            ),
        ),
        now = now,
        sessionExpiresAt = now.plusSeconds(3600),
    )

    @BeforeEach
    fun seedOnboardingRow() {
        cleanUp()
        onboarding.incrementDailyCount(PhoneNumber(PHONE), LocalDate.of(2026, 1, 1))
    }

    @AfterEach
    fun cleanUp() {
        jdbc.update("DELETE FROM sessao_onboarding WHERE phone_number = ?", PHONE)
        jdbc.update(
            "DELETE FROM sessao_chat WHERE usuario_whatsapp_id IN (SELECT id FROM usuario_whatsapp WHERE phone_number = ?)",
            PHONE,
        )
        val userIds = jdbc.queryForList(
            "SELECT usuario_id FROM usuario_whatsapp WHERE phone_number = ?",
            Long::class.java,
            PHONE,
        ) + jdbc.queryForList("SELECT id FROM usuario WHERE nome = ?", Long::class.java, PROPS_NOME)
        jdbc.update("DELETE FROM usuario_whatsapp WHERE phone_number = ?", PHONE)
        userIds.distinct().forEach { id ->
            jdbc.update("DELETE FROM meliponario WHERE owner_id = ?", id) // membro cascades
            jdbc.update("DELETE FROM meliponario_membro WHERE usuario_id = ?", id)
            jdbc.update("DELETE FROM usuario WHERE id = ?", id)
        }
    }

    protected fun count(sql: String, vararg args: Any): Int =
        jdbc.queryForObject(sql, Int::class.java, *args)!!

    protected fun usuarios() = count("SELECT COUNT(*) FROM usuario WHERE nome = ?", PROPS_NOME)
    protected fun links() = count("SELECT COUNT(*) FROM usuario_whatsapp WHERE phone_number = ?", PHONE)
    protected fun meliponarios() =
        count("SELECT COUNT(*) FROM meliponario WHERE name = ?", PROPS_MELIPONARIO)
    protected fun membros() = count(
        "SELECT COUNT(*) FROM meliponario_membro m JOIN meliponario p ON p.id = m.meliponario_id WHERE p.name = ?",
        PROPS_MELIPONARIO,
    )
    protected fun onboardingRows() =
        count("SELECT COUNT(*) FROM sessao_onboarding WHERE phone_number = ?", PHONE)
    protected fun chatSessions() = count(
        "SELECT COUNT(*) FROM sessao_chat s JOIN usuario_whatsapp w ON w.id = s.usuario_whatsapp_id WHERE w.phone_number = ?",
        PHONE,
    )

    protected fun assertNothingPersistedButOnboardingRow() {
        assertThat(usuarios()).isZero()
        assertThat(links()).isZero()
        assertThat(meliponarios()).isZero()
        assertThat(membros()).isZero()
        assertThat(chatSessions()).isZero()
        assertThat(onboardingRows()).isEqualTo(1)
    }

    companion object {
        const val PROP_FLYWAY = "spring.flyway.enabled=true"

        @Container
        @ServiceConnection
        @JvmStatic
        val postgres = PostgreSQLContainer("postgres:17")
    }
}

@SpringBootTest(
    classes = [BombusApplication::class],
    properties = [
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "twilio.auth-token=test-auth-token",
        "twilio.public-base-url=https://example.test",
        "openai.api-key=test-openai-key",
    ],
)
class RegisterWhatsAppAccountTransactionIntegrationTest : RegisterWhatsAppAccountTransactionTestBase() {

    @Test
    fun `(a) success writes account, yard, membership, removes onboarding row and seeds the session`() {
        val result = useCase.register(command)

        assertThat(count("SELECT COUNT(*) FROM usuario WHERE nome = ?", PROPS_NOME)).isEqualTo(1)
        assertThat(links()).isEqualTo(1)
        assertThat(meliponarios()).isEqualTo(1)
        val owner = jdbc.queryForObject(
            "SELECT owner_id FROM meliponario WHERE name = ?",
            Long::class.java,
            PROPS_MELIPONARIO,
        )
        assertThat(owner).isEqualTo(result.customer.userId)
        assertThat(
            jdbc.queryForObject(
                "SELECT address IS NULL FROM meliponario WHERE name = ?",
                Boolean::class.java,
                PROPS_MELIPONARIO,
            ),
        ).isTrue()
        assertThat(membros()).isEqualTo(1)
        assertThat(onboardingRows()).isZero()
        assertThat(chatSessions()).isEqualTo(1)
        val turns = jdbc.queryForObject(
            "SELECT jsonb_array_length(conversation_context) FROM sessao_chat WHERE usuario_whatsapp_id = ?",
            Int::class.java,
            result.customer.whatsappUserId,
        )
        assertThat(turns).isEqualTo(2)
    }

    @Test
    fun `(b) phone already linked throws PhoneAlreadyRegistered and leaves everything untouched`() {
        val existing = jdbc.queryForObject(
            "INSERT INTO usuario (nome) VALUES ('Outra') RETURNING id",
            Long::class.java,
        )!!
        jdbc.update("INSERT INTO usuario_whatsapp (usuario_id, phone_number) VALUES (?, ?)", existing, PHONE)
        try {
            val usuariosBefore = count("SELECT COUNT(*) FROM usuario")

            assertThatThrownBy { useCase.register(command) }
                .isInstanceOf(AccountRegistrationError.PhoneAlreadyRegistered::class.java)

            assertThat(count("SELECT COUNT(*) FROM usuario")).isEqualTo(usuariosBefore)
            assertThat(links()).isEqualTo(1)
            assertThat(meliponarios()).isZero()
            assertThat(chatSessions()).isZero()
            assertThat(onboardingRows()).isEqualTo(1)
        } finally {
            jdbc.update("DELETE FROM usuario_whatsapp WHERE phone_number = ?", PHONE)
            jdbc.update("DELETE FROM usuario WHERE id = ?", existing)
        }
    }
}

@SpringBootTest(
    classes = [BombusApplication::class, RegisterWhatsAppAccountColmeiaFailureIntegrationTest.Config::class],
    properties = [
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "twilio.auth-token=test-auth-token",
        "twilio.public-base-url=https://example.test",
        "openai.api-key=test-openai-key",
    ],
)
class RegisterWhatsAppAccountColmeiaFailureIntegrationTest : RegisterWhatsAppAccountTransactionTestBase() {

    @Test
    fun `(c) a checked ColmeiaCommandError rolls back the account and the onboarding delete`() {
        assertThatThrownBy { useCase.register(command) }
            .isInstanceOf(ColmeiaCommandError.InvalidMeliponarioName::class.java)

        assertNothingPersistedButOnboardingRow()
    }

    @TestConfiguration
    class Config {
        @Bean
        @Primary
        fun failingCreateMeliponario(): CreateMeliponarioUseCase = object : CreateMeliponarioUseCase {
            override fun create(command: CreateMeliponarioCommand): Long =
                throw ColmeiaCommandError.InvalidMeliponarioName()
        }
    }
}

@SpringBootTest(
    classes = [BombusApplication::class, RegisterWhatsAppAccountSeedFailureIntegrationTest.Config::class],
    properties = [
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "twilio.auth-token=test-auth-token",
        "twilio.public-base-url=https://example.test",
        "openai.api-key=test-openai-key",
    ],
)
class RegisterWhatsAppAccountSeedFailureIntegrationTest : RegisterWhatsAppAccountTransactionTestBase() {

    @Test
    fun `(d) a failing seed save rolls back everything`() {
        assertThatThrownBy { useCase.register(command) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("seed save failed")

        assertNothingPersistedButOnboardingRow()
    }

    @TestConfiguration
    class Config {
        @Bean
        @Primary
        fun failingChatSessionPort(): ChatSessionPort = object : ChatSessionPort {
            override fun load(whatsappUserId: Long): StoredSession? = null
            override fun save(command: SaveSessionCommand) = throw IllegalStateException("seed save failed")
        }
    }
}
