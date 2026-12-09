package com.bombus.chatbot.adapter.outbound.persistence

import com.bombus.chatbot.application.port.outbound.OnboardingSessionPort
import com.bombus.chatbot.application.port.outbound.SaveOnboardingSessionCommand
import com.bombus.chatbot.application.port.outbound.StoredOnboardingSession
import com.bombus.chatbot.domain.PhoneNumber
import com.bombus.chatbot.domain.ProspectRegistration
import com.bombus.chatbot.domain.RegistrationDraft
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Component
import java.sql.Timestamp
import java.time.LocalDate

/**
 * Driven adapter over sessao_onboarding: the conversation, pending registration draft and daily
 * message counter of a number that has no usuario_whatsapp row yet. The row is created only by
 * [incrementDailyCount]; [updateTurn] never inserts.
 */
@Component
class SessaoOnboardingAdapter(
    private val jdbc: NamedParameterJdbcTemplate,
    objectMapper: ObjectMapper,
) : OnboardingSessionPort {

    private val contextJson = ConversationContextJson(objectMapper)

    override fun incrementDailyCount(phone: PhoneNumber, day: LocalDate): Int {
        val params = MapSqlParameterSource()
            .addValue("phone", phone.value)
            .addValue("day", java.sql.Date.valueOf(day))
        return jdbc.queryForObject(INCREMENT_SQL, params, Int::class.java)!!
    }

    override fun load(phone: PhoneNumber): StoredOnboardingSession? =
        jdbc.query(LOAD_SQL, MapSqlParameterSource("phone", phone.value), SESSION_MAPPER).firstOrNull()

    override fun updateTurn(command: SaveOnboardingSessionCommand): Boolean {
        val draft = command.draft
        val params = MapSqlParameterSource()
            .addValue("phone", command.phone.value)
            .addValue("context", contextJson.serialize(command.context))
            .addValue("lastMessageAt", Timestamp.from(command.lastMessageAt))
            .addValue("expiresAt", Timestamp.from(command.expiresAt))
            .addValue("draftNome", draft?.registration?.nome)
            .addValue("draftMeliponarioNome", draft?.registration?.meliponarioNome)
            .addValue("draftProposedAt", draft?.let { Timestamp.from(it.proposedAt) })
        return jdbc.update(UPDATE_SQL, params) > 0
    }

    override fun delete(phone: PhoneNumber) {
        jdbc.update(DELETE_SQL, MapSqlParameterSource("phone", phone.value))
    }

    private val SESSION_MAPPER = RowMapper { rs, _ ->
        val nome = rs.getString("draft_nome")
        val draft = nome?.let {
            RegistrationDraft(
                registration = ProspectRegistration(it, rs.getString("draft_meliponario_nome")),
                proposedAt = rs.getTimestamp("draft_proposed_at").toInstant(),
            )
        }
        StoredOnboardingSession(
            context = contextJson.deserialize(rs.getString("conversation_context")),
            expiresAt = rs.getTimestamp("expires_at")?.toInstant(),
            draft = draft,
        )
    }

    private companion object {
        val INCREMENT_SQL = """
            INSERT INTO sessao_onboarding (phone_number, counter_day, message_count)
            VALUES (:phone, :day, 1)
            ON CONFLICT (phone_number) DO UPDATE SET
                message_count = CASE WHEN sessao_onboarding.counter_day = EXCLUDED.counter_day
                    THEN sessao_onboarding.message_count + 1 ELSE 1 END,
                counter_day = EXCLUDED.counter_day
            RETURNING message_count
        """.trimIndent()

        val LOAD_SQL = """
            SELECT conversation_context, expires_at, draft_nome, draft_meliponario_nome, draft_proposed_at
            FROM sessao_onboarding
            WHERE phone_number = :phone
        """.trimIndent()

        val UPDATE_SQL = """
            UPDATE sessao_onboarding SET
                conversation_context = CAST(:context AS jsonb),
                last_message_at = :lastMessageAt,
                expires_at = :expiresAt,
                draft_nome = :draftNome,
                draft_meliponario_nome = :draftMeliponarioNome,
                draft_proposed_at = :draftProposedAt
            WHERE phone_number = :phone
        """.trimIndent()

        val DELETE_SQL = "DELETE FROM sessao_onboarding WHERE phone_number = :phone"
    }
}
