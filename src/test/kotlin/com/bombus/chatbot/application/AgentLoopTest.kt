package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.outbound.ConversationAiPort
import com.bombus.chatbot.domain.AgentCompletion
import com.bombus.chatbot.domain.AgentMessage
import com.bombus.chatbot.domain.AgentProfile
import com.bombus.chatbot.domain.AssistantToolCall
import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.ConversationRole
import com.bombus.chatbot.domain.ConversationTurn
import com.bombus.chatbot.domain.ToolDefinition
import com.bombus.chatbot.domain.ToolResultMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AgentLoopTest {

    private val properties = ChatbotAgentProperties(maxToolRounds = 3, fallbackReply = FALLBACK)

    @Test
    fun `plain final reply is trimmed and returned after one completion`() {
        val ai = FakeAi(listOf(AgentCompletion.FinalReply("  oi  ")))

        val reply = run(ai)

        assertEquals("oi", reply)
        assertEquals(1, ai.calls)
        assertEquals(AgentProfile.Customer, ai.lastProfile)
    }

    @Test
    fun `history is mapped to messages followed by the user text`() {
        val ai = FakeAi(listOf(AgentCompletion.FinalReply("ok")))
        val history = ConversationContext(
            listOf(
                ConversationTurn(ConversationRole.USER, "u1"),
                ConversationTurn(ConversationRole.ASSISTANT, "a1"),
            ),
        )

        run(ai, history = history, userText = "u2")

        assertEquals(
            listOf(AgentMessage.User("u1"), AgentMessage.Assistant(text = "a1"), AgentMessage.User("u2")),
            ai.lastMessages,
        )
    }

    @Test
    fun `tool round feeds the result back then returns the final reply`() {
        val ai = FakeAi(listOf(toolCalls("c1"), AgentCompletion.FinalReply("pronto")))

        val reply = run(ai) { ToolStep.Continue(ToolResultMessage(it.id, it.name, """{"total":7}""")) }

        assertEquals("pronto", reply)
        assertEquals(2, ai.calls)
        val tool = ai.lastMessages.filterIsInstance<AgentMessage.Tool>().single()
        assertEquals("""{"total":7}""", tool.result.contentJson)
    }

    @Test
    fun `max tool rounds exhausted returns the fallback`() {
        val ai = FakeAi(listOf(toolCalls("c1"), toolCalls("c2"), toolCalls("c3")))

        val reply = run(ai)

        assertEquals(FALLBACK, reply)
        assertEquals(3, ai.calls)
    }

    @Test
    fun `failed completion returns the fallback`() {
        assertEquals(FALLBACK, run(FakeAi(listOf(AgentCompletion.Failed("timeout")))))
    }

    @Test
    fun `blank final reply returns the fallback`() {
        assertEquals(FALLBACK, run(FakeAi(listOf(AgentCompletion.FinalReply("   ")))))
    }

    @Test
    fun `empty tool calls return the fallback`() {
        assertEquals(FALLBACK, run(FakeAi(listOf(AgentCompletion.ToolCalls(emptyList())))))
    }

    @Test
    fun `finish short-circuits remaining calls and rounds`() {
        val ai = FakeAi(listOf(toolCalls("c1", "c2"), AgentCompletion.FinalReply("never")))
        val executed = mutableListOf<String>()

        val reply = run(ai) { call ->
            executed += call.id
            ToolStep.Finish("encerrado")
        }

        assertEquals("encerrado", reply)
        assertEquals(listOf("c1"), executed)
        assertEquals(1, ai.calls)
        assertTrue(ai.lastMessages.none { it is AgentMessage.Tool })
    }

    private fun run(
        ai: FakeAi,
        history: ConversationContext = ConversationContext(),
        userText: String = "oi",
        executeTool: (AssistantToolCall) -> ToolStep = { ToolStep.Continue(ToolResultMessage(it.id, it.name, "{}")) },
    ): String = AgentLoop(properties, ai).run(
        profile = AgentProfile.Customer,
        history = history,
        userText = userText,
        tools = emptyList(),
        fallbackReply = FALLBACK,
        executeTool = executeTool,
    )

    private fun toolCalls(vararg ids: String) =
        AgentCompletion.ToolCalls(ids.map { AssistantToolCall(it, "count_colmeias", "{}") })

    private class FakeAi(private val scripted: List<AgentCompletion>) : ConversationAiPort {
        var calls = 0
            private set
        var lastMessages: List<AgentMessage> = emptyList()
            private set
        var lastProfile: AgentProfile? = null
            private set

        override fun complete(
            profile: AgentProfile,
            messages: List<AgentMessage>,
            tools: List<ToolDefinition>,
        ): AgentCompletion {
            lastProfile = profile
            lastMessages = messages.toList()
            return scripted.getOrElse(calls++) { AgentCompletion.Failed("no_scripted_completion") }
        }
    }

    private companion object {
        const val FALLBACK = "fallback-reply"
    }
}
