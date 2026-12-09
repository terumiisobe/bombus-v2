package com.bombus.chatbot.application.port.inbound

import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.Customer
import com.bombus.chatbot.domain.PhoneNumber
import com.bombus.chatbot.domain.ProspectRegistration
import java.time.Instant

interface RegisterWhatsAppAccountUseCase {
    /**
     * Creates the account, first meliponário and membership, removes the onboarding row and seeds
     * the chat session, all in one transaction.
     *
     * @throws com.bombus.chatbot.domain.AccountRegistrationError.PhoneAlreadyRegistered
     */
    fun register(command: RegisterWhatsAppAccountCommand): RegisteredAccount
}

data class RegisterWhatsAppAccountCommand(
    val phone: PhoneNumber,
    val registration: ProspectRegistration,
    /** [USER confirmation text, ASSISTANT welcome]. */
    val seedContext: ConversationContext,
    val now: Instant,
    val sessionExpiresAt: Instant,
)

data class RegisteredAccount(val customer: Customer, val meliponarioId: Long)
