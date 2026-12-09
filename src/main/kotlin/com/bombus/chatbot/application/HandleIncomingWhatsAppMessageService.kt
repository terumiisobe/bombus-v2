package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.HandleIncomingWhatsAppMessageUseCase
import com.bombus.chatbot.application.port.inbound.HandleProspectMessageUseCase
import com.bombus.chatbot.application.port.inbound.IncomingMessage
import com.bombus.chatbot.application.port.inbound.ResolveCustomerUseCase
import com.bombus.chatbot.domain.CustomerResolution
import com.bombus.chatbot.domain.PhoneNumber
import org.springframework.stereotype.Service

/**
 * Routes a WhatsApp turn: resolve the sender, then hand a linked customer to
 * [LinkedCustomerTurnService] and an unknown number to onboarding. Deliberately not transactional: the linked turn's
 * transaction lives on that other bean.
 */
@Service
class HandleIncomingWhatsAppMessageService(
    private val resolveCustomer: ResolveCustomerUseCase,
    private val linkedTurn: LinkedCustomerTurnService,
    private val prospectHandler: HandleProspectMessageUseCase,
) : HandleIncomingWhatsAppMessageUseCase {

    override fun handle(command: IncomingMessage): String =
        when (val resolution = resolveCustomer.resolve(command.phoneNumber)) {
            CustomerResolution.NotLinked -> prospectHandler.handle(PhoneNumber(command.phoneNumber), command)
            is CustomerResolution.Resolved -> linkedTurn.handle(resolution.customer, command)
        }
}
