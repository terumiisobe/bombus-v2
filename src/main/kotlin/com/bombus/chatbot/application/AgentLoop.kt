package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.outbound.ConversationAiPort
import com.bombus.chatbot.domain.AgentCompletion
import com.bombus.chatbot.domain.AgentMessage
import com.bombus.chatbot.domain.AgentProfile
import com.bombus.chatbot.domain.AssistantToolCall
import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.ConversationRole
import com.bombus.chatbot.domain.ToolDefinition
import com.bombus.chatbot.domain.ToolResultMessage
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/** Outcome of executing one tool call: feed the result back, or end the turn with a reply. */
sealed interface ToolStep {
    data class Continue(val result: ToolResultMessage) : ToolStep
    data class Finish(val reply: String) : ToolStep
}

/**
 * Bounded tool-calling loop shared by every agent profile. The caller supplies the tool
 * executor; a [ToolStep.Finish] from any call ends the turn immediately.
 */
@Component
class AgentLoop(
    private val agentProperties: ChatbotAgentProperties,
    private val conversationAi: ConversationAiPort,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun run(
        profile: AgentProfile,
        history: ConversationContext,
        userText: String,
        tools: List<ToolDefinition>,
        fallbackReply: String,
        executeTool: (AssistantToolCall) -> ToolStep,
    ): String {
        val messages = mutableListOf<AgentMessage>().apply {
            history.recentTurns.forEach { turn ->
                add(
                    when (turn.role) {
                        ConversationRole.USER -> AgentMessage.User(turn.text)
                        ConversationRole.ASSISTANT -> AgentMessage.Assistant(text = turn.text)
                    },
                )
            }
            add(AgentMessage.User(userText))
        }

        repeat(agentProperties.maxToolRounds) { round ->
            when (val completion = conversationAi.complete(profile, messages, tools)) {
                is AgentCompletion.FinalReply -> {
                    val reply = completion.text.trim()
                    if (reply.isEmpty()) {
                        log.warn("Agent returned blank final reply on round {}", round + 1)
                        return fallbackReply
                    }
                    return reply
                }
                is AgentCompletion.ToolCalls -> {
                    if (completion.calls.isEmpty()) {
                        log.warn("Agent returned empty tool_calls on round {}", round + 1)
                        return fallbackReply
                    }
                    messages.add(AgentMessage.Assistant(toolCalls = completion.calls))
                    completion.calls.forEach { call ->
                        when (val step = executeTool(call)) {
                            is ToolStep.Continue -> messages.add(AgentMessage.Tool(step.result))
                            is ToolStep.Finish -> return step.reply
                        }
                    }
                }
                is AgentCompletion.Failed -> {
                    log.warn("Agent completion failed on round {}: {}", round + 1, completion.reason)
                    return fallbackReply
                }
            }
        }

        log.warn("Agent exceeded max tool rounds ({})", agentProperties.maxToolRounds)
        return fallbackReply
    }
}
