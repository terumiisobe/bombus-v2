package com.bombus.chatbot.adapter.outbound.persistence

import com.bombus.chatbot.application.port.outbound.WhatsAppAccountPort
import com.bombus.chatbot.domain.AccountRegistrationError
import com.bombus.chatbot.domain.Customer
import com.bombus.chatbot.domain.PhoneNumber
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Component

/** JDBC adapter creating the usuario + usuario_whatsapp rows; relies on the caller's transaction. */
@Component
class WhatsAppAccountAdapter(
    private val jdbc: NamedParameterJdbcTemplate,
) : WhatsAppAccountPort {

    override fun createAccount(nome: String, phone: PhoneNumber): Customer {
        val userId = jdbc.queryForObject(
            INSERT_USUARIO_SQL, MapSqlParameterSource("nome", nome), Long::class.java,
        )!!
        val params = MapSqlParameterSource().addValue("usuarioId", userId).addValue("phone", phone.value)
        val whatsappUserId = jdbc.query(INSERT_WHATSAPP_SQL, params) { rs, _ -> rs.getLong(1) }.firstOrNull()
            ?: throw AccountRegistrationError.PhoneAlreadyRegistered()
        return Customer(whatsappUserId = whatsappUserId, userId = userId, displayName = null)
    }

    private companion object {
        const val INSERT_USUARIO_SQL = "INSERT INTO usuario (nome) VALUES (:nome) RETURNING id"
        const val INSERT_WHATSAPP_SQL =
            "INSERT INTO usuario_whatsapp (usuario_id, phone_number, display_name) " +
                "VALUES (:usuarioId, :phone, NULL) ON CONFLICT (phone_number) DO NOTHING RETURNING id"
    }
}
