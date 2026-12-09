package com.bombus.colmeia.application

import com.bombus.colmeia.application.port.inbound.CreateMeliponarioCommand
import com.bombus.colmeia.application.port.inbound.CreateMeliponarioUseCase
import com.bombus.colmeia.application.port.outbound.SaveMeliponarioPort
import com.bombus.colmeia.domain.ColmeiaCommandError
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class CreateMeliponarioService(
    private val saveMeliponarioPort: SaveMeliponarioPort,
) : CreateMeliponarioUseCase {

    @Transactional
    override fun create(command: CreateMeliponarioCommand): Long {
        val name = command.name.trim().replace(WHITESPACE, " ")
        if (name.length !in 1..MAX_NAME_LENGTH) throw ColmeiaCommandError.InvalidMeliponarioName()
        return saveMeliponarioPort.insertWithCreatorMembership(command.ownerUserId, name)
    }

    private companion object {
        const val MAX_NAME_LENGTH = 50
        val WHITESPACE = Regex("\\s+")
    }
}
