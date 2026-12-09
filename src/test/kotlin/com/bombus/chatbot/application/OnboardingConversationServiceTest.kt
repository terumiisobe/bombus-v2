package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.IncomingMessage
import com.bombus.chatbot.application.port.inbound.RegisterWhatsAppAccountCommand
import com.bombus.chatbot.application.port.inbound.RegisterWhatsAppAccountUseCase
import com.bombus.chatbot.application.port.inbound.RegisteredAccount
import com.bombus.chatbot.application.port.outbound.ConversationAiPort
import com.bombus.chatbot.application.port.outbound.OnboardingKnowledgePort
import com.bombus.chatbot.application.port.outbound.OnboardingSessionPort
import com.bombus.chatbot.application.port.outbound.SaveOnboardingSessionCommand
import com.bombus.chatbot.application.port.outbound.StoredOnboardingSession
import com.bombus.chatbot.domain.AccountRegistrationError
import com.bombus.chatbot.domain.AgentCompletion
import com.bombus.chatbot.domain.AgentMessage
import com.bombus.chatbot.domain.AgentProfile
import com.bombus.chatbot.domain.AssistantToolCall
import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.ConversationRole
import com.bombus.chatbot.domain.ConversationTurn
import com.bombus.chatbot.domain.Customer
import com.bombus.chatbot.domain.PhoneNumber
import com.bombus.chatbot.domain.ProspectRegistration
import com.bombus.chatbot.domain.RegistrationDraft
import com.bombus.chatbot.domain.ToolDefinition
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mockito
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@ExtendWith(OutputCaptureExtension::class)
class OnboardingConversationServiceTest {

    private val phone = PhoneNumber("+5511987654321")
    private val ttl = Duration.ofMinutes(15)
    private val sessionProps = ChatSessionProperties(ttl = ttl, maxContextMessages = 5)
    private var now = Instant.parse("2026-12-09T15:00:00Z")
    private val sessions = FakeSessions()
    private val register = FakeRegister()
    private val ai = FakeAi()
    private var props = ChatbotOnboardingProperties(dailyMessageCap = 3)

    private fun service(): OnboardingConversationService {
        val store = OnboardingTurnStore(sessions)
        return OnboardingConversationService(
            turnStore = store,
            agentLoop = AgentLoop(ChatbotAgentProperties(maxToolRounds = 3), ai),
            toolExecutor = OnboardingToolExecutor(register, store, jacksonObjectMapper()),
            knowledge = object : OnboardingKnowledgePort {
                override fun knowledgeDocument() = "DOC"
            },
            properties = props,
            sessionProperties = sessionProps,
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )
    }

    private fun msg(text: String = "oi, quero conhecer") = IncomingMessage(phone.value, text)

    private fun registerCall(confirmed: Boolean) = AgentCompletion.ToolCalls(
        listOf(
            AssistantToolCall(
                "c1",
                ChatToolNames.REGISTER_ACCOUNT,
                """{"name":"Maria","meliponarioName":"Flor","confirmed":$confirmed}""",
            ),
        ),
    )

    private fun liveDraft() = StoredOnboardingSession(
        ConversationContext(listOf(ConversationTurn(ConversationRole.USER, "antes"))),
        now.plusSeconds(60),
        RegistrationDraft(ProspectRegistration("Maria", "Flor"), now.minusSeconds(30)),
    )

    @Test
    fun `first message uses the prospect profile with the doc and saves two turns`() {
        ai.script += AgentCompletion.FinalReply("Olá!")

        val reply = service().handle(phone, msg())

        assertThat(reply).isEqualTo("Olá!")
        assertThat(ai.profiles.single()).isEqualTo(AgentProfile.Prospect("DOC", null))
        assertThat(ai.tools.single().map { it.name }).containsExactly("register_account")
        val saved = sessions.saved.single()
        assertThat(saved.context.recentTurns).hasSize(2)
        assertThat(saved.expiresAt).isEqualTo(now.plus(ttl))
        assertThat(saved.lastMessageAt).isEqualTo(now)
    }

    @Test
    fun `count equal to the cap still calls the model and one past it does not`(output: CapturedOutput) {
        ai.script += AgentCompletion.FinalReply("a")
        sessions.count = 3
        service().handle(phone, msg())
        assertThat(ai.calls).isEqualTo(1)

        sessions.count = 4
        sessions.saved.clear()
        val reply = service().handle(phone, msg("segredo-texto"))

        assertThat(reply).isEqualTo(OnboardingReplies.CAP_REACHED)
        assertThat(ai.calls).isEqualTo(1)
        assertThat(sessions.saved).isEmpty()
        assertThat(output.all).contains("onboarding_cap_hit phone=***4321 count=4 cap=3 day=2026-12-09")
    }

    @Test
    fun `cap day rolls over at 03 00 UTC in Sao Paulo`() {
        ai.script += AgentCompletion.FinalReply("a")
        now = Instant.parse("2026-12-10T02:59:59Z")
        service().handle(phone, msg())
        now = Instant.parse("2026-12-10T03:00:00Z")
        ai.script += AgentCompletion.FinalReply("b")
        service().handle(phone, msg())

        assertThat(sessions.days).containsExactly(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 10))
    }

    @Test
    fun `expired session drops context and draft`() {
        sessions.stored = liveDraft().copy(expiresAt = now.minusSeconds(1))
        ai.script += AgentCompletion.FinalReply("a")

        service().handle(phone, msg())

        assertThat(ai.messages.single().filterIsInstance<AgentMessage.User>().map { it.text })
            .containsExactly("oi, quero conhecer")
        assertThat(ai.profiles.single()).isEqualTo(AgentProfile.Prospect("DOC", null))
    }

    @Test
    fun `live draft and context are passed through`() {
        sessions.stored = liveDraft()
        ai.script += AgentCompletion.FinalReply("a")

        service().handle(phone, msg())

        assertThat(ai.profiles.single()).isEqualTo(AgentProfile.Prospect("DOC", ProspectRegistration("Maria", "Flor")))
        assertThat(ai.messages.single().filterIsInstance<AgentMessage.User>().map { it.text })
            .containsExactly("antes", "oi, quero conhecer")
        assertThat(sessions.saved.single().draft).isEqualTo(liveDraft().draft)
    }

    @Test
    fun `needs_confirmation saves the new draft and logs the outcome`(output: CapturedOutput) {
        ai.script += registerCall(false)
        ai.script += AgentCompletion.FinalReply("Confirma?")

        service().handle(phone, msg("Maria, Flor"))

        assertThat(sessions.saved.single().draft).isEqualTo(RegistrationDraft(ProspectRegistration("Maria", "Flor"), now))
        assertThat(output.all).contains("onboarding_turn phone=***4321 count=1/3 outcome=needs_confirmation tools=register_account")
    }

    @Test
    fun `registration returns the welcome with one completion and no saveTurn`(output: CapturedOutput) {
        sessions.stored = liveDraft()
        ai.script += registerCall(true)

        val reply = service().handle(phone, msg("sim"))

        assertThat(reply).isEqualTo(OnboardingReplies.welcome("Maria", "Flor"))
        assertThat(ai.calls).isEqualTo(1)
        assertThat(sessions.saved).isEmpty()
        assertThat(output.all)
            .contains("onboarding_registered phone=***4321 userId=2 meliponarioId=3")
            .contains("outcome=registered")
    }

    @Test
    fun `already registered does not save the turn`(output: CapturedOutput) {
        sessions.stored = liveDraft()
        register.failure = AccountRegistrationError.PhoneAlreadyRegistered()
        ai.script += registerCall(true)

        val reply = service().handle(phone, msg("sim"))

        assertThat(reply).isEqualTo(OnboardingReplies.ALREADY_REGISTERED)
        assertThat(sessions.saved).isEmpty()
        assertThat(sessions.deleted).containsExactly(phone)
        assertThat(output.all).contains("outcome=already_registered")
    }

    @Test
    fun `registration failure is reported to the model and logged`(output: CapturedOutput) {
        sessions.stored = liveDraft()
        register.failure = IllegalStateException("db down")
        ai.script += registerCall(true)
        ai.script += AgentCompletion.FinalReply("Não consegui")

        service().handle(phone, msg("sim"))

        assertThat(output.all).contains("outcome=registration_failed")
    }

    @Test
    fun `AI failure gives the onboarding fallback and still saves the turn`(output: CapturedOutput) {
        ai.script += AgentCompletion.Failed("boom")

        val reply = service().handle(phone, msg())

        assertThat(reply).isEqualTo(OnboardingReplies.PROSPECT_FALLBACK)
        assertThat(sessions.saved).hasSize(1)
        assertThat(output.all).contains("outcome=fallback")
    }

    @Test
    fun `a failure after registration logs the masked phone and user id then rethrows`(output: CapturedOutput) {
        sessions.stored = liveDraft()
        val broken = Mockito.mock(RegisteredAccount::class.java)
        Mockito.`when`(broken.customer).thenReturn(Customer(1, 2, "x"))
        Mockito.`when`(broken.meliponarioId).thenThrow(IllegalStateException("boom"))
        register.result = broken
        ai.script += registerCall(true)

        assertThatThrownBy { service().handle(phone, msg("sim")) }.isInstanceOf(IllegalStateException::class.java)

        assertThat(output.all).contains("onboarding_post_registration_failure phone=***4321 userId=2 error=IllegalStateException: boom")
    }

    @Test
    fun `no log line contains the full phone or the message text`(output: CapturedOutput) {
        ai.script += AgentCompletion.FinalReply("a")
        service().handle(phone, msg("texto-sigiloso-123"))
        sessions.count = 9
        service().handle(phone, msg("texto-sigiloso-123"))

        assertThat(output.all).contains("onboarding_turn").contains("onboarding_cap_hit")
        assertThat(output.all).doesNotContain(phone.value).doesNotContain("987654321").doesNotContain("texto-sigiloso-123")
    }

    private class FakeSessions : OnboardingSessionPort {
        var count = 1
        var stored: StoredOnboardingSession? = null
        val days = mutableListOf<LocalDate>()
        val saved = mutableListOf<SaveOnboardingSessionCommand>()
        val deleted = mutableListOf<PhoneNumber>()
        override fun incrementDailyCount(phone: PhoneNumber, day: LocalDate): Int {
            days += day
            return count
        }
        override fun load(phone: PhoneNumber) = stored
        override fun updateTurn(command: SaveOnboardingSessionCommand): Boolean {
            saved += command
            return true
        }
        override fun delete(phone: PhoneNumber) {
            deleted += phone
        }
    }

    private class FakeRegister : RegisterWhatsAppAccountUseCase {
        var failure: Exception? = null
        var result: RegisteredAccount = RegisteredAccount(Customer(1, 2, "x"), 3)
        override fun register(command: RegisterWhatsAppAccountCommand): RegisteredAccount {
            failure?.let { throw it }
            return result
        }
    }

    private class FakeAi : ConversationAiPort {
        val script = mutableListOf<AgentCompletion>()
        val profiles = mutableListOf<AgentProfile>()
        val messages = mutableListOf<List<AgentMessage>>()
        val tools = mutableListOf<List<ToolDefinition>>()
        var calls = 0
        override fun complete(profile: AgentProfile, messages: List<AgentMessage>, tools: List<ToolDefinition>): AgentCompletion {
            profiles += profile
            this.messages += messages.toList()
            this.tools += tools
            return script.getOrElse(calls++) { AgentCompletion.Failed("none") }
        }
    }
}
