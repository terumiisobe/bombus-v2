package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.RegisterWhatsAppAccountCommand
import com.bombus.chatbot.application.port.outbound.ChatSessionPort
import com.bombus.chatbot.application.port.outbound.OnboardingSessionPort
import com.bombus.chatbot.application.port.outbound.SaveOnboardingSessionCommand
import com.bombus.chatbot.application.port.outbound.SaveSessionCommand
import com.bombus.chatbot.application.port.outbound.StoredOnboardingSession
import com.bombus.chatbot.application.port.outbound.StoredSession
import com.bombus.chatbot.application.port.outbound.WhatsAppAccountPort
import com.bombus.chatbot.domain.AccountRegistrationError
import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.ConversationRole
import com.bombus.chatbot.domain.ConversationTurn
import com.bombus.chatbot.domain.Customer
import com.bombus.chatbot.domain.PhoneNumber
import com.bombus.chatbot.domain.ProspectRegistration
import com.bombus.colmeia.application.port.inbound.CreateMeliponarioCommand
import com.bombus.colmeia.application.port.inbound.CreateMeliponarioUseCase
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RegisterWhatsAppAccountServiceTest {

    private val calls = mutableListOf<String>()
    private val phone = PhoneNumber("+5511999990000")
    private val now = Instant.parse("2026-01-01T10:00:00Z")
    private val expires = Instant.parse("2026-01-01T11:00:00Z")
    private val seed = ConversationContext(
        listOf(ConversationTurn(ConversationRole.USER, "sim"), ConversationTurn(ConversationRole.ASSISTANT, "bem-vinda")),
    )
    private val command = RegisterWhatsAppAccountCommand(
        phone = phone,
        registration = ProspectRegistration("Ana", "Sítio"),
        seedContext = seed,
        now = now,
        sessionExpiresAt = expires,
    )
    private val customer = Customer(whatsappUserId = 7, userId = 42, displayName = null)

    private val accounts = object : WhatsAppAccountPort {
        var failWith: RuntimeException? = null
        override fun createAccount(nome: String, phone: PhoneNumber): Customer {
            calls += "createAccount($nome,${phone.value})"
            failWith?.let { throw it }
            return customer
        }
    }
    private val meliponarios = object : CreateMeliponarioUseCase {
        override fun create(command: CreateMeliponarioCommand): Long {
            calls += "create(${command.ownerUserId},${command.name})"
            return 99
        }
    }
    private val onboarding = object : OnboardingSessionPort {
        override fun incrementDailyCount(phone: PhoneNumber, day: LocalDate): Int = error("unused")
        override fun load(phone: PhoneNumber): StoredOnboardingSession? = error("unused")
        override fun updateTurn(command: SaveOnboardingSessionCommand): Boolean = error("unused")
        override fun delete(phone: PhoneNumber) {
            calls += "delete(${phone.value})"
        }
    }
    private val sessions = object : ChatSessionPort {
        override fun load(whatsappUserId: Long): StoredSession? = error("unused")
        override fun save(command: SaveSessionCommand) {
            calls += "save($command)"
        }
    }
    private val service = RegisterWhatsAppAccountService(accounts, meliponarios, onboarding, sessions)

    @Test
    fun `runs account, meliponario, delete, save in order with the right arguments`() {
        val result = service.register(command)

        assertEquals(
            listOf(
                "createAccount(Ana,+5511999990000)",
                "create(42,Sítio)",
                "delete(+5511999990000)",
                "save(${SaveSessionCommand(7, seed, now, expires)})",
            ),
            calls,
        )
        assertEquals(customer, result.customer)
        assertEquals(99L, result.meliponarioId)
    }

    @Test
    fun `PhoneAlreadyRegistered propagates and nothing else is called`() {
        accounts.failWith = AccountRegistrationError.PhoneAlreadyRegistered()

        assertFailsWith<AccountRegistrationError.PhoneAlreadyRegistered> { service.register(command) }

        assertEquals(listOf("createAccount(Ana,+5511999990000)"), calls)
    }
}
