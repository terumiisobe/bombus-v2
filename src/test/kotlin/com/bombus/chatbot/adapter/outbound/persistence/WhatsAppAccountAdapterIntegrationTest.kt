package com.bombus.chatbot.adapter.outbound.persistence

import com.bombus.chatbot.domain.AccountRegistrationError
import com.bombus.chatbot.domain.PhoneNumber
import com.bombus.config.BombusApplication
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Transactional
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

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
class WhatsAppAccountAdapterIntegrationTest {

    @Autowired
    private lateinit var adapter: WhatsAppAccountAdapter

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @Test
    fun `creates usuario and usuario_whatsapp rows`() {
        val customer = adapter.createAccount("Maria Silva", PhoneNumber("+5511999990001"))

        assertThat(customer.displayName).isNull()
        assertThat(
            jdbcTemplate.queryForObject("SELECT nome FROM usuario WHERE id = ?", String::class.java, customer.userId),
        ).isEqualTo("Maria Silva")
        val link = jdbcTemplate.queryForMap(
            "SELECT usuario_id, phone_number, display_name FROM usuario_whatsapp WHERE id = ?",
            customer.whatsappUserId,
        )
        assertThat(link["usuario_id"]).isEqualTo(customer.userId)
        assertThat(link["phone_number"]).isEqualTo("+5511999990001")
        assertThat(link["display_name"]).isNull()
    }

    @Test
    fun `existing phone throws PhoneAlreadyRegistered and keeps the original link`() {
        val first = adapter.createAccount("Maria", PhoneNumber("+5511999990002"))

        assertThatThrownBy { adapter.createAccount("Outra", PhoneNumber("+5511999990002")) }
            .isInstanceOf(AccountRegistrationError.PhoneAlreadyRegistered::class.java)

        assertThat(
            jdbcTemplate.queryForObject(
                "SELECT usuario_id FROM usuario_whatsapp WHERE phone_number = ?", Long::class.java, "+5511999990002",
            ),
        ).isEqualTo(first.userId)
    }

    companion object {
        @Container
        @ServiceConnection
        @JvmStatic
        val postgres = PostgreSQLContainer("postgres:17")
    }
}
