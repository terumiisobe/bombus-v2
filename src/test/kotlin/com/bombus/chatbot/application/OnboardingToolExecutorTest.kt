package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.RegisterWhatsAppAccountCommand
import com.bombus.chatbot.application.port.inbound.RegisterWhatsAppAccountUseCase
import com.bombus.chatbot.application.port.inbound.RegisteredAccount
import com.bombus.chatbot.domain.AccountRegistrationError
import com.bombus.chatbot.domain.AssistantToolCall
import com.bombus.chatbot.domain.ConversationRole
import com.bombus.chatbot.domain.Customer
import com.bombus.chatbot.domain.PhoneNumber
import com.bombus.chatbot.domain.ProspectRegistration
import com.bombus.chatbot.domain.RegistrationDraft
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OnboardingToolExecutorTest {

    private val objectMapper = jacksonObjectMapper()
    private val phone = PhoneNumber("+5511999990001")
    private val now = Instant.parse("2026-03-10T12:00:00Z")
    private val earlier = now.minusSeconds(60)
    private val expiresAt = now.plusSeconds(3600)

    private class FakeRegister(var failure: Exception? = null) : RegisterWhatsAppAccountUseCase {
        val commands = mutableListOf<RegisterWhatsAppAccountCommand>()
        override fun register(command: RegisterWhatsAppAccountCommand): RegisteredAccount {
            commands += command
            failure?.let { throw it }
            return RegisteredAccount(Customer(1, 2, "x"), 3)
        }
    }

    private val register = FakeRegister()
    private val discarded = mutableListOf<PhoneNumber>()
    private val executor = OnboardingToolExecutor(register, { discarded += it }, objectMapper)

    private fun turn(loaded: RegistrationDraft? = null, text: String = "confirmo") =
        OnboardingTurn(phone, now, text, expiresAt, loaded)

    private fun call(args: String, name: String = ChatToolNames.REGISTER_ACCOUNT) =
        AssistantToolCall("c1", name, args)

    private fun draft(at: Instant = earlier) = RegistrationDraft(ProspectRegistration("Maria Silva", "Flor do Mato"), at)

    private fun json(step: ToolStep) = objectMapper.readTree((step as ToolStep.Continue).result.contentJson)

    private fun welcome() = OnboardingReplies.welcome("Maria Silva", "Flor do Mato")

    @Test
    fun `definitions are exactly register_account`() {
        val defs = executor.definitions()
        assertEquals(listOf("register_account"), defs.map { it.name })
        assertEquals(listOf("name", "meliponarioName"), defs.single().parametersJsonSchema["required"])
    }

    @Test
    fun `unknown tool yields unknown_tool`() {
        val step = executor.execute(turn(), call("{}", "count_colmeias"))
        assertEquals("unknown_tool", json(step).path("error").asText())
    }

    @Test
    fun `without confirmed sets draft and does not register`() {
        val t = turn()
        val step = executor.execute(t, call("""{"name":"  Maria   Silva ","meliponarioName":"Flor do Mato"}"""))
        val j = json(step)
        assertEquals("needs_confirmation", j.path("status").asText())
        assertEquals("Maria Silva", j.path("name").asText())
        assertEquals("Flor do Mato", j.path("meliponarioName").asText())
        assertEquals(RegistrationDraft(ProspectRegistration("Maria Silva", "Flor do Mato"), now), t.draft)
        assertTrue(register.commands.isEmpty())
    }

    @Test
    fun `confirmed with no loaded draft needs confirmation`() {
        val t = turn(loaded = null)
        val step = executor.execute(t, call("""{"name":"Maria Silva","meliponarioName":"Flor do Mato","confirmed":true}"""))
        assertEquals("needs_confirmation", json(step).path("status").asText())
        assertNotNull(t.draft)
        assertTrue(register.commands.isEmpty())
    }

    @Test
    fun `confirmed with draft proposed at now needs confirmation`() {
        val step = executor.execute(
            turn(loaded = draft(now)),
            call("""{"name":"Maria Silva","meliponarioName":"Flor do Mato","confirmed":true}"""),
        )
        assertEquals("needs_confirmation", json(step).path("status").asText())
        assertTrue(register.commands.isEmpty())
    }

    @Test
    fun `confirmed with earlier matching draft registers the draft values`() {
        val t = turn(loaded = draft(), text = "sim, confirmo")
        val step = executor.execute(
            t,
            call("""{"name":" maria  SILVA","meliponarioName":"flor do mato","confirmed":true}"""),
        )
        assertEquals(ToolStep.Finish(welcome()), step)
        val cmd = register.commands.single()
        assertEquals(ProspectRegistration("Maria Silva", "Flor do Mato"), cmd.registration)
        assertEquals(phone, cmd.phone)
        assertEquals(now, cmd.now)
        assertEquals(expiresAt, cmd.sessionExpiresAt)
        assertEquals(
            listOf(ConversationRole.USER to "sim, confirmo", ConversationRole.ASSISTANT to welcome()),
            cmd.seedContext.recentTurns.map { it.role to it.text },
        )
        assertNotNull(t.registered)
        assertNull(t.draft)
    }

    @Test
    fun `confirmed with differing values creates a new draft`() {
        val t = turn(loaded = draft())
        val step = executor.execute(t, call("""{"name":"Maria Silva","meliponarioName":"Outro","confirmed":true}"""))
        assertEquals("needs_confirmation", json(step).path("status").asText())
        assertEquals("Outro", t.draft?.registration?.meliponarioNome)
        assertEquals(now, t.draft?.proposedAt)
        assertTrue(register.commands.isEmpty())
    }

    @Test
    fun `invalid fields report field and max length and keep the draft`() {
        val loaded = draft()
        val t = turn(loaded = loaded)
        val blank = json(executor.execute(t, call("""{"name":"   ","meliponarioName":"X"}""")))
        assertEquals("invalid_field", blank.path("error").asText())
        assertEquals("name", blank.path("field").asText())
        assertEquals(100, blank.path("maxLength").asInt())

        val missing = json(executor.execute(t, call("""{"name":"Ana"}""")))
        assertEquals("meliponarioName", missing.path("field").asText())
        assertEquals(50, missing.path("maxLength").asInt())

        val long = json(executor.execute(t, call("""{"name":"Ana","meliponarioName":"${"x".repeat(51)}"}""")))
        assertEquals("meliponarioName", long.path("field").asText())

        val longName = json(executor.execute(t, call("""{"name":"${"x".repeat(101)}","meliponarioName":"X"}""")))
        assertEquals("name", longName.path("field").asText())
        assertEquals(loaded, t.draft)
        assertTrue(register.commands.isEmpty())
    }

    @Test
    fun `phone already registered discards the row and finishes`() {
        register.failure = AccountRegistrationError.PhoneAlreadyRegistered()
        val t = turn(loaded = draft())
        val step = executor.execute(t, call("""{"name":"Maria Silva","meliponarioName":"Flor do Mato","confirmed":true}"""))
        assertEquals(ToolStep.Finish(OnboardingReplies.ALREADY_REGISTERED), step)
        assertEquals(listOf(phone), discarded)
        assertTrue(t.alreadyRegistered)
        assertNull(t.registered)
    }

    @Test
    fun `other exception yields registration_failed and keeps the draft`() {
        register.failure = RuntimeException("boom")
        val loaded = draft()
        val t = turn(loaded = loaded)
        val step = executor.execute(t, call("""{"name":"Maria Silva","meliponarioName":"Flor do Mato","confirmed":true}"""))
        assertEquals("registration_failed", json(step).path("error").asText())
        assertEquals(loaded, t.draft)
        assertNull(t.registered)
        assertTrue(discarded.isEmpty())
    }

    @Test
    fun `welcome has no location or pin mention`() {
        val text = welcome().lowercase()
        assertFalse(text.contains("localiza"))
        assertFalse(text.contains("pin"))
    }
}
