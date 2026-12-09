package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.RegisterWhatsAppAccountCommand
import com.bombus.chatbot.application.port.inbound.RegisterWhatsAppAccountUseCase
import com.bombus.chatbot.application.port.inbound.RegisteredAccount
import com.bombus.chatbot.application.port.outbound.ChatSessionPort
import com.bombus.chatbot.application.port.outbound.OnboardingSessionPort
import com.bombus.chatbot.application.port.outbound.SaveSessionCommand
import com.bombus.chatbot.application.port.outbound.WhatsAppAccountPort
import com.bombus.colmeia.application.port.inbound.CreateMeliponarioCommand
import com.bombus.colmeia.application.port.inbound.CreateMeliponarioUseCase
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional

/**
 * Registers a prospect in one short transaction (opened here: callers run outside any tx).
 * rollbackFor = Exception is required because ColmeiaCommandError is a Kotlin Exception, which
 * Spring treats as checked and would otherwise commit.
 */
@Service
@Transactional(propagation = Propagation.REQUIRED, rollbackFor = [Exception::class])
class RegisterWhatsAppAccountService(
    private val whatsAppAccountPort: WhatsAppAccountPort,
    private val createMeliponarioUseCase: CreateMeliponarioUseCase,
    private val onboardingSessionPort: OnboardingSessionPort,
    private val chatSessionPort: ChatSessionPort,
) : RegisterWhatsAppAccountUseCase {

    override fun register(command: RegisterWhatsAppAccountCommand): RegisteredAccount {
        val customer = whatsAppAccountPort.createAccount(command.registration.nome, command.phone)
        val meliponarioId = createMeliponarioUseCase.create(
            CreateMeliponarioCommand(customer.userId, command.registration.meliponarioNome),
        )
        onboardingSessionPort.delete(command.phone)
        chatSessionPort.save(
            SaveSessionCommand(
                whatsappUserId = customer.whatsappUserId,
                context = command.seedContext,
                lastMessageAt = command.now,
                expiresAt = command.sessionExpiresAt,
            ),
        )
        return RegisteredAccount(customer, meliponarioId)
    }
}
