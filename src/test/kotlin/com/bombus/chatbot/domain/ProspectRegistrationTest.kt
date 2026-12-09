package com.bombus.chatbot.domain

import com.bombus.chatbot.domain.AccountRegistrationError.Field
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProspectRegistrationTest {

    @Test
    fun `trims and collapses whitespace`() {
        val r = ProspectRegistration.of("  Maria   da \t Silva ", " Sítio  Boa   Vista ")

        assertEquals("Maria da Silva", r.nome)
        assertEquals("Sítio Boa Vista", r.meliponarioNome)
    }

    @Test
    fun `nome accepts 100 and rejects 101 characters`() {
        ProspectRegistration.of("a".repeat(100), "x")
        val e = assertFailsWith<AccountRegistrationError.InvalidField> {
            ProspectRegistration.of("a".repeat(101), "x")
        }
        assertEquals(Field.NOME, e.field)
        assertEquals(100, e.maxLength)
    }

    @Test
    fun `meliponario nome accepts 50 and rejects 51 characters`() {
        ProspectRegistration.of("x", "a".repeat(50))
        val e = assertFailsWith<AccountRegistrationError.InvalidField> {
            ProspectRegistration.of("x", "a".repeat(51))
        }
        assertEquals(Field.MELIPONARIO_NOME, e.field)
        assertEquals(50, e.maxLength)
    }

    @Test
    fun `length is checked after normalisation`() {
        ProspectRegistration.of("  " + "a".repeat(100) + "  ", "x")
    }

    @Test
    fun `blank values are rejected`() {
        assertEquals(
            Field.NOME,
            assertFailsWith<AccountRegistrationError.InvalidField> { ProspectRegistration.of("   ", "x") }.field,
        )
        assertEquals(
            Field.MELIPONARIO_NOME,
            assertFailsWith<AccountRegistrationError.InvalidField> { ProspectRegistration.of("x", " \t ") }.field,
        )
    }

    @Test
    fun `sameAs ignores case`() {
        val a = ProspectRegistration.of("Maria Silva", "Sítio Boa Vista")
        assertTrue(a.sameAs(ProspectRegistration.of("MARIA silva", "sítio BOA vista")))
        assertFalse(a.sameAs(ProspectRegistration.of("Maria Silva", "Outro")))
    }
}
