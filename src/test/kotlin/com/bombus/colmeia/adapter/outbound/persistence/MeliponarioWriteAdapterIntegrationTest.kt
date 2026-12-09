package com.bombus.colmeia.adapter.outbound.persistence

import com.bombus.config.BombusApplication
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.dao.DataIntegrityViolationException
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
class MeliponarioWriteAdapterIntegrationTest {

    @Autowired
    private lateinit var adapter: MeliponarioWriteAdapter

    @Autowired
    private lateinit var ownedAdapter: OwnedColmeiaAdapter

    @Autowired
    private lateinit var jdbcTemplate: JdbcTemplate

    @BeforeEach
    fun seed() {
        jdbcTemplate.update("INSERT INTO usuario (id, nome) VALUES (?, ?)", OWNER, "Dona")
    }

    @Test
    fun `inserts yard with null address, owner and creator membership`() {
        val id = adapter.insertWithCreatorMembership(OWNER, "Sítio Boa Vista")

        val row = jdbcTemplate.queryForMap("SELECT name, address, owner_id FROM meliponario WHERE id = ?", id)
        assertThat(row["name"]).isEqualTo("Sítio Boa Vista")
        assertThat(row["address"]).isNull()
        assertThat(row["owner_id"]).isEqualTo(OWNER)
        assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM meliponario_membro WHERE usuario_id = ? AND meliponario_id = ?",
                Long::class.java, OWNER, id,
            ),
        ).isEqualTo(1L)
    }

    @Test
    fun `new yard is visible through the owned colmeia adapter`() {
        val id = adapter.insertWithCreatorMembership(OWNER, "Sítio")

        assertThat(ownedAdapter.listMeliponarioIdsByOwner(OWNER)).contains(id)
    }

    @Test
    fun `unknown owner violates the foreign key`() {
        assertThatThrownBy { adapter.insertWithCreatorMembership(999L, "Sítio") }
            .isInstanceOf(DataIntegrityViolationException::class.java)
    }

    companion object {
        private const val OWNER = 1L

        @Container
        @ServiceConnection
        @JvmStatic
        val postgres = PostgreSQLContainer("postgres:17")
    }
}
