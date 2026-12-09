package com.bombus.colmeia.adapter.outbound.persistence

import com.bombus.colmeia.application.port.outbound.SaveMeliponarioPort
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Component

@Component
class MeliponarioWriteAdapter(
    private val jdbc: NamedParameterJdbcTemplate,
) : SaveMeliponarioPort {

    override fun insertWithCreatorMembership(ownerUserId: Long, name: String): Long {
        val params = MapSqlParameterSource()
            .addValue("ownerId", ownerUserId)
            .addValue("name", name)
        val id = jdbc.queryForObject(INSERT_MELIPONARIO_SQL, params, Long::class.java)!!
        jdbc.update(INSERT_MEMBRO_SQL, params.addValue("meliponarioId", id))
        return id
    }

    private companion object {
        const val INSERT_MELIPONARIO_SQL =
            "INSERT INTO meliponario (name, address, owner_id) VALUES (:name, NULL, :ownerId) RETURNING id"
        const val INSERT_MEMBRO_SQL =
            "INSERT INTO meliponario_membro (usuario_id, meliponario_id) VALUES (:ownerId, :meliponarioId)"
    }
}
