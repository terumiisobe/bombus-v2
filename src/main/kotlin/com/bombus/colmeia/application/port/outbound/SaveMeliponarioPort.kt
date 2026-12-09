package com.bombus.colmeia.application.port.outbound

interface SaveMeliponarioPort {
    /**
     * Inserts meliponario(name, address NULL, owner_id) and
     * meliponario_membro(ownerUserId, newId); returns newId.
     */
    fun insertWithCreatorMembership(ownerUserId: Long, name: String): Long
}
