package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.HandleProspectMessageUseCase
import com.bombus.chatbot.application.port.inbound.IncomingMessage
import com.bombus.chatbot.application.port.outbound.OnboardingKnowledgePort
import com.bombus.chatbot.application.port.outbound.SaveOnboardingSessionCommand
import com.bombus.chatbot.domain.AgentProfile
import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.ConversationRole
import com.bombus.chatbot.domain.ConversationTurn
import com.bombus.chatbot.domain.PhoneNumber
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.LocalDate

/**
 * One turn for a number with no account. Deliberately NOT transactional: the model call runs with
 * no transaction open; every DB step is its own short transaction on [OnboardingTurnStore] or
 * [com.bombus.chatbot.application.port.inbound.RegisterWhatsAppAccountUseCase].
 */
@Service
class OnboardingConversationService(
    private val turnStore: OnboardingTurnStore,
    private val agentLoop: AgentLoop,
    private val toolExecutor: OnboardingToolExecutor,
    private val knowledge: OnboardingKnowledgePort,
    private val properties: ChatbotOnboardingProperties,
    private val sessionProperties: ChatSessionProperties,
    private val clock: Clock,
) : HandleProspectMessageUseCase {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun handle(phone: PhoneNumber, message: IncomingMessage): String {
        val now = clock.instant()
        val day = LocalDate.ofInstant(now, properties.capZone)
        val cap = properties.dailyMessageCap
        val start = turnStore.begin(phone, day)
        if (start.count > cap) {
            log.info("onboarding_cap_hit phone={} count={} cap={} day={}", phone.masked(), start.count, cap, day)
            return properties.capReachedReply
        }

        val stored = start.stored
        val live = stored?.expiresAt != null && stored.expiresAt.isAfter(now)
        val context = if (live) stored!!.context else ConversationContext()
        val draft = if (live) stored!!.draft else null

        val expiresAt = now.plus(sessionProperties.ttl)
        val turn = OnboardingTurn(phone, now, message.textForAgent(), expiresAt, draft)
        val toolsCalled = mutableListOf<String>()
        val reply = agentLoop.run(
            profile = AgentProfile.Prospect(knowledge.knowledgeDocument(), draft?.registration),
            history = context,
            userText = turn.userText,
            tools = toolExecutor.definitions(),
            fallbackReply = properties.fallbackReply,
        ) { call ->
            toolsCalled += call.name
            toolExecutor.execute(turn, call)
        }

        val registered = turn.registered
        if (registered != null) {
            val userId = registered.customer.userId
            try {
                log.info(
                    "onboarding_registered phone={} userId={} meliponarioId={}",
                    phone.masked(), userId, registered.meliponarioId,
                )
                logTurn(phone, start.count, cap, "registered", toolsCalled)
            } catch (ex: Exception) {
                log.error(
                    "onboarding_post_registration_failure phone={} userId={} error={}: {}",
                    phone.masked(), userId, ex::class.simpleName, ex.message,
                )
                throw ex
            }
            return reply
        }

        if (!turn.alreadyRegistered) {
            val turns = (
                context.recentTurns +
                    ConversationTurn(ConversationRole.USER, turn.userText) +
                    ConversationTurn(ConversationRole.ASSISTANT, reply)
                ).takeLast(sessionProperties.maxContextMessages)
            val saved = turnStore.saveTurn(
                SaveOnboardingSessionCommand(phone, ConversationContext(turns), now, expiresAt, turn.draft),
            )
            if (!saved) log.debug("onboarding row of {} was deleted meanwhile; turn not saved", phone.masked())
        }

        val outcome = when {
            turn.alreadyRegistered -> "already_registered"
            turn.registrationFailed -> "registration_failed"
            reply == properties.fallbackReply -> "fallback"
            turn.needsConfirmation -> "needs_confirmation"
            else -> "reply"
        }
        logTurn(phone, start.count, cap, outcome, toolsCalled)
        return reply
    }

    private fun logTurn(phone: PhoneNumber, count: Int, cap: Int, outcome: String, tools: List<String>) {
        log.info(
            "onboarding_turn phone={} count={}/{} outcome={} tools={}",
            phone.masked(), count, cap, outcome, tools.joinToString(","),
        )
    }
}
