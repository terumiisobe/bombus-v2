package com.bombus.chatbot.adapter.outbound.persistence

import com.bombus.chatbot.application.port.outbound.SaveOnboardingSessionCommand
import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.ConversationRole
import com.bombus.chatbot.domain.ConversationTurn
import com.bombus.chatbot.domain.PhoneNumber
import com.bombus.chatbot.domain.ProspectRegistration
import com.bombus.chatbot.domain.RegistrationDraft
import com.bombus.config.BombusApplication
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Transactional
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Testcontainers
@Transactional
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
class SessaoOnboardingAdapterIntegrationTest {

    @Autowired
    private lateinit var adapter: SessaoOnboardingAdapter

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    private val phone = PhoneNumber("+5511999999999")
    private val day = LocalDate.of(2026, 7, 3)
    private val now: Instant = Instant.parse("2026-07-03T12:00:00Z").truncatedTo(ChronoUnit.MILLIS)
    private val context = ConversationContext(
        listOf(
            ConversationTurn(ConversationRole.USER, "oi"),
            ConversationTurn(ConversationRole.ASSISTANT, "Qual é o seu nome?"),
        ),
    )
    private val draft = RegistrationDraft(ProspectRegistration("Maria Silva", "Sítio Boa Vista"), now)

    private fun command(ctx: ConversationContext = context, draft: RegistrationDraft? = null) =
        SaveOnboardingSessionCommand(phone, ctx, now, now.plusSeconds(900), draft)

    private fun rows(): Long =
        jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sessao_onboarding", Long::class.java)!!

    @Test
    fun `increments 1 2 3 on the same day`() {
        assertThat(adapter.incrementDailyCount(phone, day)).isEqualTo(1)
        assertThat(adapter.incrementDailyCount(phone, day)).isEqualTo(2)
        assertThat(adapter.incrementDailyCount(phone, day)).isEqualTo(3)
        assertThat(rows()).isEqualTo(1L)
    }

    @Test
    fun `a new day resets the count to 1`() {
        adapter.incrementDailyCount(phone, day)
        adapter.incrementDailyCount(phone, day)

        assertThat(adapter.incrementDailyCount(phone, day.plusDays(1))).isEqualTo(1)
        assertThat(adapter.incrementDailyCount(phone, day.plusDays(1))).isEqualTo(2)
    }

    @Test
    fun `updateTurn and load round-trip context and draft`() {
        adapter.incrementDailyCount(phone, day)

        assertThat(adapter.updateTurn(command(draft = draft))).isTrue()

        val loaded = adapter.load(phone)!!
        assertThat(loaded.context).isEqualTo(context)
        assertThat(loaded.expiresAt).isEqualTo(now.plusSeconds(900))
        assertThat(loaded.draft).isEqualTo(draft)
    }

    @Test
    fun `updateTurn with null draft clears it`() {
        adapter.incrementDailyCount(phone, day)
        adapter.updateTurn(command(draft = draft))

        adapter.updateTurn(command(draft = null))

        assertThat(adapter.load(phone)!!.draft).isNull()
    }

    @Test
    fun `updateTurn on an unknown phone returns false and creates no row`() {
        assertThat(adapter.updateTurn(command())).isFalse()
        assertThat(rows()).isZero()
    }

    @Test
    fun `load returns null for an unknown phone`() {
        assertThat(adapter.load(phone)).isNull()
    }

    @Test
    fun `delete removes the row`() {
        adapter.incrementDailyCount(phone, day)

        adapter.delete(phone)

        assertThat(adapter.load(phone)).isNull()
        assertThat(rows()).isZero()
    }

    @Test
    fun `a row created only by increment loads with empty context and null expiry`() {
        adapter.incrementDailyCount(phone, day)

        val loaded = adapter.load(phone)!!

        assertThat(loaded.context).isEqualTo(ConversationContext())
        assertThat(loaded.expiresAt).isNull()
        assertThat(loaded.draft).isNull()
    }

    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val postgres = PostgreSQLContainer("postgres:17")
    }
}
