package com.bombus.colmeia.application

import com.bombus.colmeia.application.port.inbound.CreateMeliponarioCommand
import com.bombus.colmeia.application.port.outbound.SaveMeliponarioPort
import com.bombus.colmeia.domain.ColmeiaCommandError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CreateMeliponarioServiceTest {

    private class FakePort : SaveMeliponarioPort {
        val calls = mutableListOf<Pair<Long, String>>()
        override fun insertWithCreatorMembership(ownerUserId: Long, name: String): Long {
            calls += ownerUserId to name
            return 42L
        }
    }

    @Test
    fun `trims and collapses whitespace then returns the new id`() {
        val port = FakePort()
        val id = CreateMeliponarioService(port).create(CreateMeliponarioCommand(7, "  Sítio   Boa \t Vista  "))

        assertEquals(42L, id)
        assertEquals(listOf(7L to "Sítio Boa Vista"), port.calls)
    }

    @Test
    fun `accepts exactly 50 characters`() {
        val port = FakePort()
        CreateMeliponarioService(port).create(CreateMeliponarioCommand(1, "a".repeat(50)))
        assertEquals(1, port.calls.size)
    }

    @Test
    fun `rejects empty, blank and over-long names without saving`() {
        val port = FakePort()
        val service = CreateMeliponarioService(port)
        listOf("", "   ", "a".repeat(51)).forEach { name ->
            assertFailsWith<ColmeiaCommandError.InvalidMeliponarioName> {
                service.create(CreateMeliponarioCommand(1, name))
            }
        }
        assertTrue(port.calls.isEmpty())
    }
}
