package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.IncomingMessage
import com.bombus.chatbot.application.port.outbound.ChatSessionPort
import com.bombus.chatbot.application.port.outbound.SaveSessionCommand
import com.bombus.chatbot.domain.AgentProfile
import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.ConversationRole
import com.bombus.chatbot.domain.ConversationTurn
import com.bombus.chatbot.domain.Customer
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

/**
 * One turn for a linked customer: load session context → bounded tool-calling loop →
 * persist sliding-window session → reply. Runs in a single transaction; it is its own bean
 * so the router can call it through the Spring proxy (no self-invocation).
 *
 * Numbers come only from tool execution ([ChatToolExecutor] → [com.bombus.colmeia]
 * use cases). The model phrases the final pt-BR reply from trusted tool JSON.
 */
@Service
@Transactional
class LinkedCustomerTurnService(
    private val chatSessionPort: ChatSessionPort,
    private val agentLoop: AgentLoop,
    private val toolExecutor: ChatToolExecutor,
    private val sessionProperties: ChatSessionProperties,
    private val agentProperties: ChatbotAgentProperties,
    private val clock: Clock,
) {

    fun handle(customer: Customer, command: IncomingMessage): String {
        val now = clock.instant()
        val context = loadContext(customer.whatsappUserId, now)
        val text = command.textForAgent()
        val reply = agentLoop.run(
            profile = AgentProfile.Customer,
            history = context,
            userText = text,
            tools = toolExecutor.definitions(),
            fallbackReply = agentProperties.fallbackReply,
        ) { call -> ToolStep.Continue(toolExecutor.execute(customer.userId, call)) }
        persist(customer.whatsappUserId, context, text, reply, now)
        return reply
    }

    // An expired or missing session reads as a fresh conversation (empty context).
    private fun loadContext(whatsappUserId: Long, now: Instant): ConversationContext {
        val stored = chatSessionPort.load(whatsappUserId) ?: return ConversationContext()
        return if (stored.expiresAt.isAfter(now)) stored.context else ConversationContext()
    }

    private fun persist(
        whatsappUserId: Long,
        context: ConversationContext,
        message: String,
        reply: String,
        now: Instant,
    ) {
        val turns = (
            context.recentTurns +
                ConversationTurn(ConversationRole.USER, message) +
                ConversationTurn(ConversationRole.ASSISTANT, reply)
            ).takeLast(sessionProperties.maxContextMessages)
        chatSessionPort.save(
            SaveSessionCommand(
                whatsappUserId = whatsappUserId,
                context = ConversationContext(turns),
                lastMessageAt = now,
                expiresAt = now.plus(sessionProperties.ttl),
            ),
        )
    }
}
