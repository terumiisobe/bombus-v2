package com.bombus.config

import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.flywaydb.core.api.MigrationVersion
import org.junit.jupiter.api.Test
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.sql.Connection
import java.sql.DriverManager

/**
 * Runs outside Spring so Flyway stops at V9, the old-schema rows are seeded, and only then V10 runs.
 */
@Testcontainers
class PhoneOnlyAccountsMigrationTest {

    @Test
    fun `V10 drops inactive links, keeps active ones and relaxes the schema`() {
        fun flyway(target: String?): Flyway {
            val config = Flyway.configure()
                .dataSource(postgres.jdbcUrl, postgres.username, postgres.password)
            if (target != null) {
                config.target(MigrationVersion.fromVersion(target))
            }
            return config.load()
        }

        flyway(target = "9").migrate()

        connection().use { c ->
            c.createStatement().use { s ->
                s.execute("INSERT INTO usuario (id, email, password_hash) VALUES (1, 'a@x.test', 'h')")
                s.execute("INSERT INTO usuario (id, email, password_hash) VALUES (2, 'b@x.test', 'h')")
                s.execute("INSERT INTO usuario_whatsapp (id, usuario_id, phone_number, active) VALUES (1, 1, '+5511111111111', TRUE)")
                s.execute("INSERT INTO usuario_whatsapp (id, usuario_id, phone_number, active) VALUES (2, 2, '+5522222222222', FALSE)")
                s.execute(
                    "INSERT INTO sessao_chat (id, usuario_whatsapp_id, conversation_context, last_message_at, expires_at) " +
                        "VALUES (1, 1, '[]'::jsonb, NOW(), NOW() + INTERVAL '1 hour')",
                )
                s.execute(
                    "INSERT INTO sessao_chat (id, usuario_whatsapp_id, conversation_context, last_message_at, expires_at) " +
                        "VALUES (2, 2, '[]'::jsonb, NOW(), NOW() + INTERVAL '1 hour')",
                )
                s.execute("INSERT INTO meliponario (id, name, address, owner_id) VALUES (1, 'Yard 1', 'Rua A, 1', 1)")
            }
        }

        flyway(target = null).migrate()

        connection().use { c ->
            assertThat(longs(c, "SELECT id FROM usuario ORDER BY id")).containsExactly(1L, 2L)
            assertThat(longs(c, "SELECT id FROM usuario WHERE nome IS NULL ORDER BY id")).containsExactly(1L, 2L)
            assertThat(longs(c, "SELECT id FROM usuario_whatsapp ORDER BY id")).containsExactly(1L)
            assertThat(longs(c, "SELECT id FROM sessao_chat ORDER BY id")).containsExactly(1L)
            c.createStatement().use { s ->
                s.executeQuery("SELECT address FROM meliponario WHERE id = 1").use { rs ->
                    assertThat(rs.next()).isTrue()
                    assertThat(rs.getString(1)).isEqualTo("Rua A, 1")
                }
                s.execute("INSERT INTO meliponario (id, name, address, owner_id) VALUES (2, 'Yard 2', NULL, 1)")
                s.execute("INSERT INTO usuario (id, nome) VALUES (3, 'Carla')")
            }
            assertThat(longs(c, "SELECT id FROM meliponario WHERE address IS NULL")).containsExactly(2L)
            assertThat(longs(c, "SELECT id FROM usuario WHERE nome = 'Carla'")).containsExactly(3L)
        }
    }

    private fun connection(): Connection =
        DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password)

    private fun longs(connection: Connection, sql: String): List<Long> =
        connection.createStatement().use { s ->
            s.executeQuery(sql).use { rs ->
                buildList {
                    while (rs.next()) add(rs.getLong(1))
                }
            }
        }

    companion object {
        @Container
        @JvmStatic
        val postgres = PostgreSQLContainer("postgres:17")
    }
}
