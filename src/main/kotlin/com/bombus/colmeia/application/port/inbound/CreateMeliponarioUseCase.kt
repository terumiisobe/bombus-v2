package com.bombus.colmeia.application.port.inbound

interface CreateMeliponarioUseCase {
    /** Creates a meliponário and the creator's membership; returns the new meliponário id. */
    fun create(command: CreateMeliponarioCommand): Long
}

/**
 * - name: trimmed, inner whitespace collapsed, 1..50 chars, else InvalidMeliponarioName
 * - ownerUserId: the caller guarantees the user exists (the FK enforces it)
 */
data class CreateMeliponarioCommand(
    val ownerUserId: Long,
    val name: String,
)
