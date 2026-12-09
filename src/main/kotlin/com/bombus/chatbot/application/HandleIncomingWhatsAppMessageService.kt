package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.HandleIncomingWhatsAppMessageUseCase
import com.bombus.chatbot.application.port.inbound.IncomingMessage
import com.bombus.chatbot.application.port.inbound.ResolveCustomerUseCase
import com.bombus.chatbot.domain.CustomerResolution
import org.springframework.stereotype.Service

/**
 * Routes a WhatsApp turn: resolve the sender, then hand a linked customer to
 * [LinkedCustomerTurnService]. Deliberately not transactional: the linked turn's
 * transaction lives on that other bean.
 */
@Service
class HandleIncomingWhatsAppMessageService(
    private val resolveCustomer: ResolveCustomerUseCase,
    private val linkedTurn: LinkedCustomerTurnService,
) : HandleIncomingWhatsAppMessageUseCase {

    override fun handle(command: IncomingMessage): String =
        when (val resolution = resolveCustomer.resolve(command.phoneNumber)) {
            CustomerResolution.NotLinked -> NOT_LINKED_MESSAGE
            is CustomerResolution.Resolved -> linkedTurn.handle(resolution.customer, command)
        }

    private companion object {
        const val NOT_LINKED_MESSAGE =
            "Não encontrei uma conta vinculada a este número. Por favor, entre em contato com o suporte."
    }
}
