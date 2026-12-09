package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.HandleProspectMessageUseCase
import com.bombus.chatbot.application.port.inbound.IncomingMessage
import com.bombus.chatbot.application.port.inbound.ResolveCustomerUseCase
import com.bombus.chatbot.application.port.outbound.ChatSessionPort
import com.bombus.chatbot.application.port.outbound.ConversationAiPort
import com.bombus.chatbot.application.port.outbound.SaveSessionCommand
import com.bombus.chatbot.application.port.outbound.StoredSession
import com.bombus.chatbot.domain.AgentCompletion
import com.bombus.chatbot.domain.AgentMessage
import com.bombus.chatbot.domain.AgentProfile
import com.bombus.chatbot.domain.AssistantToolCall
import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.ConversationRole
import com.bombus.chatbot.domain.ConversationTurn
import com.bombus.chatbot.domain.Customer
import com.bombus.chatbot.domain.CustomerResolution
import com.bombus.chatbot.domain.PhoneNumber
import com.bombus.chatbot.domain.ToolDefinition
import com.bombus.colmeia.application.port.inbound.CountColmeiasQuery
import com.bombus.colmeia.application.port.inbound.CountColmeiasUseCase
import com.bombus.colmeia.application.port.inbound.CountDimension
import com.bombus.colmeia.application.port.inbound.CreateColmeiaCommand
import com.bombus.colmeia.application.port.inbound.CreateColmeiaUseCase
import com.bombus.colmeia.application.port.inbound.ListColmeiaHistoryQuery
import com.bombus.colmeia.application.port.inbound.ListColmeiaHistoryUseCase
import com.bombus.colmeia.application.port.inbound.ListColmeiaVocabularyUseCase
import com.bombus.colmeia.application.port.inbound.ListOwnedColmeiasQuery
import com.bombus.colmeia.application.port.inbound.ListOwnedColmeiasUseCase
import com.bombus.colmeia.application.port.inbound.DetailColmeiaQuery
import com.bombus.colmeia.application.port.inbound.DetailColmeiaUseCase
import com.bombus.colmeia.application.port.inbound.ResolveColmeiaIdUseCase
import com.bombus.colmeia.application.port.inbound.ResolveColmeiaQuery
import com.bombus.colmeia.application.port.inbound.ResolvedColmeia
import com.bombus.colmeia.domain.ColmeiaDetail
import com.bombus.colmeia.application.port.inbound.DeleteColmeiaCommand
import com.bombus.colmeia.application.port.inbound.DeleteColmeiaUseCase
import com.bombus.colmeia.application.port.inbound.DeletedColmeia
import com.bombus.colmeia.application.port.inbound.RecordColmeiaLocationCommand
import com.bombus.colmeia.application.port.inbound.RecordColmeiaLocationUseCase
import com.bombus.colmeia.application.port.inbound.RecordColmeiaStatusCommand
import com.bombus.colmeia.application.port.inbound.RecordColmeiaStatusUseCase
import com.bombus.colmeia.application.port.inbound.ReleaseColmeiaCodeCommand
import com.bombus.colmeia.application.port.inbound.ReleaseColmeiaCodeUseCase
import com.bombus.colmeia.domain.LocalizacaoReading
import com.bombus.colmeia.domain.ColmeiaCount
import com.bombus.colmeia.domain.ColmeiaStatusHistoryEntry
import com.bombus.colmeia.domain.ColmeiaSummary
import com.bombus.colmeia.domain.ColmeiaVocabulary
import com.bombus.colmeia.domain.SpeciesCount
import com.bombus.colmeia.domain.SpeciesRef
import com.bombus.colmeia.domain.StatusRef
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HandleIncomingWhatsAppMessageServiceTest {

    private val now = Instant.parse("2026-07-03T12:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val objectMapper = jacksonObjectMapper()
    private val agentProperties = ChatbotAgentProperties(
        maxToolRounds = 3,
        fallbackReply = FALLBACK,
    )

    @Test
    fun `not-linked sender is handed to onboarding`() {
        val session = RecordingSessionPort()
        val prospect = RecordingProspect("resposta do onboarding")
        val ai = FakeConversationAi(emptyList())
        val service = service(
            resolution = CustomerResolution.NotLinked,
            session = session,
            ai = ai,
            prospect = prospect,
        )
        val message = IncomingMessage(PHONE, "oi")

        val reply = service.handle(message)

        assertEquals("resposta do onboarding", reply)
        assertEquals(PhoneNumber(PHONE), prospect.phone)
        assertEquals(message, prospect.message)
        assertNull(session.saved)
        assertEquals(0, ai.completeCalls)
    }

    @Test
    fun `plain count tool then final reply uses the tool total`() {
        val count = RecordingCount(result = ColmeiaCount(total = 7))
        val ai = FakeConversationAi(
            listOf(
                AgentCompletion.ToolCalls(
                    listOf(
                        AssistantToolCall(
                            id = "call_1",
                            name = ChatToolNames.COUNT_COLMEIAS,
                            argumentsJson = """{"species":null,"status":null,"groupBy":[]}""",
                        ),
                    ),
                ),
                AgentCompletion.FinalReply("Você tem 7 colmeias."),
            ),
        )
        val service = service(ai = ai, count = count)

        val reply = service.handle(IncomingMessage(PHONE, "quantas colmeias eu tenho?"))

        assertEquals("Você tem 7 colmeias.", reply)
        assertEquals(CountColmeiasQuery(userId = USER_ID), count.lastQuery)
        assertEquals(2, ai.completeCalls)
        assertEquals(AgentProfile.Customer, ai.lastProfile)
        val toolMsg = ai.lastMessages.filterIsInstance<AgentMessage.Tool>().single()
        assertTrue(toolMsg.result.contentJson.contains("\"total\":7"))
    }

    @Test
    fun `groupBy SPECIES with status filter returns breakdown then final reply`() {
        val count = RecordingCount(
            result = ColmeiaCount(
                total = 0,
                perSpecies = listOf(
                    SpeciesCount(speciesId = 1, abbreviation = "JT", commonName = "Jataí", count = 0),
                ),
            ),
        )
        val ai = FakeConversationAi(
            listOf(
                AgentCompletion.ToolCalls(
                    listOf(
                        AssistantToolCall(
                            id = "call_gb",
                            name = ChatToolNames.COUNT_COLMEIAS,
                            argumentsJson = """{"species":null,"status":"estavel","groupBy":["SPECIES"]}""",
                        ),
                    ),
                ),
                AgentCompletion.FinalReply("Você tem 0 colmeias estáveis por espécie."),
            ),
        )
        val service = service(ai = ai, count = count)

        val reply = service.handle(IncomingMessage(PHONE, "quantas estaveis por especie"))

        assertEquals("Você tem 0 colmeias estáveis por espécie.", reply)
        assertEquals(
            CountColmeiasQuery(
                userId = USER_ID,
                statusId = 3,
                groupBy = setOf(CountDimension.SPECIES),
            ),
            count.lastQuery,
        )
        val toolJson = ai.lastMessages.filterIsInstance<AgentMessage.Tool>().single().result.contentJson
        assertTrue(toolJson.contains("\"status\":\"estavel\""))
        assertTrue(toolJson.contains("perSpecies"))
        assertTrue(!toolJson.contains("statusId"))
    }

    @Test
    fun `model final reply with no tools answers help`() {
        val count = RecordingCount()
        val ai = FakeConversationAi(
            listOf(AgentCompletion.FinalReply("Posso contar suas colmeias por espécie ou status.")),
        )
        val service = service(ai = ai, count = count)

        val reply = service.handle(IncomingMessage(PHONE, "o que você faz?"))

        assertEquals("Posso contar suas colmeias por espécie ou status.", reply)
        assertNull(count.lastQuery)
        assertEquals(1, ai.completeCalls)
    }

    @Test
    fun `expired session is treated as a fresh conversation`() {
        val expired = StoredSession(
            context = ConversationContext(listOf(ConversationTurn(ConversationRole.USER, "antigo"))),
            expiresAt = now.minusSeconds(1),
        )
        val ai = FakeConversationAi(listOf(AgentCompletion.FinalReply("ajuda")))
        val service = service(ai = ai, session = RecordingSessionPort(stored = expired))

        service.handle(IncomingMessage(PHONE, "oi"))

        assertEquals(listOf("oi"), ai.lastMessages.filterIsInstance<AgentMessage.User>().map { it.text })
    }

    @Test
    fun `a live session context is forwarded as prior agent messages`() {
        val live = StoredSession(
            context = ConversationContext(listOf(ConversationTurn(ConversationRole.USER, "quantas jataí?"))),
            expiresAt = now.plusSeconds(60),
        )
        val ai = FakeConversationAi(listOf(AgentCompletion.FinalReply("ajuda")))
        val service = service(ai = ai, session = RecordingSessionPort(stored = live))

        service.handle(IncomingMessage(PHONE, "e as estáveis?"))

        assertEquals(
            listOf("quantas jataí?", "e as estáveis?"),
            ai.lastMessages.filterIsInstance<AgentMessage.User>().map { it.text },
        )
    }

    @Test
    fun `persisted context appends the turns, stays bounded, and slides the expiry`() {
        val priorTurns = (1..5).map { ConversationTurn(ConversationRole.USER, "t$it") }
        val session = RecordingSessionPort(
            stored = StoredSession(ConversationContext(priorTurns), expiresAt = now.plusSeconds(60)),
        )
        val ai = FakeConversationAi(listOf(AgentCompletion.FinalReply("ajuda")))
        val service = service(ai = ai, session = session)

        service.handle(IncomingMessage(PHONE, "oi"))

        val saved = session.saved!!
        assertEquals(WHATSAPP_USER_ID, saved.whatsappUserId)
        assertEquals(5, saved.context.recentTurns.size)
        val last = saved.context.recentTurns.takeLast(2)
        assertEquals(ConversationTurn(ConversationRole.USER, "oi"), last[0])
        assertEquals(ConversationRole.ASSISTANT, last[1].role)
        assertEquals(now, saved.lastMessageAt)
        assertEquals(now.plus(Duration.ofMinutes(15)), saved.expiresAt)
    }

    @Test
    fun `WhatsApp location pin enriches empty Body for the agent and session`() {
        val session = RecordingSessionPort()
        val ai = FakeConversationAi(listOf(AgentCompletion.FinalReply("Localização anotada")))
        val service = service(ai = ai, session = session)

        val reply = service.handle(
            IncomingMessage(
                phoneNumber = PHONE,
                text = "",
                latitude = -23.55052,
                longitude = -46.633308,
                label = "Apiário",
            ),
        )

        assertEquals("Localização anotada", reply)
        val userText = (ai.lastMessages.last { it is AgentMessage.User } as AgentMessage.User).text
        assertTrue(userText.contains("[localização WhatsApp]"))
        assertTrue(userText.contains("latitude=-23.55052"))
        assertTrue(userText.contains("longitude=-46.633308"))
        assertTrue(userText.contains("label=Apiário"))
        assertEquals(userText, session.saved!!.context.recentTurns.first { it.role == ConversationRole.USER }.text)
    }

    private fun service(
        resolution: CustomerResolution = CustomerResolution.Resolved(
            Customer(whatsappUserId = WHATSAPP_USER_ID, userId = USER_ID, displayName = "Ana"),
        ),
        session: ChatSessionPort = RecordingSessionPort(),
        ai: ConversationAiPort = FakeConversationAi(listOf(AgentCompletion.FinalReply("ok"))),
        count: CountColmeiasUseCase = RecordingCount(),
        prospect: HandleProspectMessageUseCase = RecordingProspect("prospect"),
    ): HandleIncomingWhatsAppMessageService {
        val toolExecutor = ChatToolExecutor(
            countColmeias = count,
            listOwnedColmeias = NoopListOwned,
            vocabularyUseCase = FakeVocabulary,
            resolveColmeiaId = NoopResolve,
            detailColmeia = NoopDetail,
            listColmeiaHistory = NoopListHistory,
            createColmeia = NoopCreate,
            recordColmeiaStatus = NoopRecordStatus,
            deleteColmeia = NoopDelete,
            recordColmeiaLocation = NoopRecordLocation,
            releaseColmeiaCode = NoopReleaseCode,
            objectMapper = objectMapper,
        )
        val linkedTurn = LinkedCustomerTurnService(
            chatSessionPort = session,
            agentLoop = AgentLoop(agentProperties, ai),
            toolExecutor = toolExecutor,
            sessionProperties = ChatSessionProperties(ttl = Duration.ofMinutes(15), maxContextMessages = 5),
            agentProperties = agentProperties,
            clock = clock,
        )
        return HandleIncomingWhatsAppMessageService(
            resolveCustomer = FakeResolveCustomer(resolution),
            linkedTurn = linkedTurn,
            prospectHandler = prospect,
        )
    }

    private class RecordingProspect(private val reply: String) : HandleProspectMessageUseCase {
        var phone: PhoneNumber? = null
        var message: IncomingMessage? = null

        override fun handle(phone: PhoneNumber, message: IncomingMessage): String {
            this.phone = phone
            this.message = message
            return reply
        }
    }

    private class FakeResolveCustomer(private val resolution: CustomerResolution) : ResolveCustomerUseCase {
        override fun resolve(phoneNumber: String): CustomerResolution = resolution
    }

    private class RecordingSessionPort(private val stored: StoredSession? = null) : ChatSessionPort {
        var saved: SaveSessionCommand? = null
            private set

        override fun load(whatsappUserId: Long): StoredSession? = stored

        override fun save(command: SaveSessionCommand) {
            saved = command
        }
    }

    private class RecordingCount(private val result: ColmeiaCount = ColmeiaCount(total = 0)) : CountColmeiasUseCase {
        var lastQuery: CountColmeiasQuery? = null
            private set

        override fun count(query: CountColmeiasQuery): ColmeiaCount {
            lastQuery = query
            return result
        }
    }

    private class FakeConversationAi(
        private val scripted: List<AgentCompletion>,
    ) : ConversationAiPort {
        var completeCalls = 0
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
            val index = completeCalls
            completeCalls++
            return scripted.getOrElse(index) { AgentCompletion.Failed("no_scripted_completion") }
        }
    }

    private object FakeVocabulary : ListColmeiaVocabularyUseCase {
        override fun list(): ColmeiaVocabulary = ColmeiaVocabulary(
            species = listOf(SpeciesRef(id = 1, abbreviation = "JT", commonName = "Jataí", scientificName = "Tetragonisca angustula")),
            statuses = listOf(StatusRef(id = 3, name = "estavel")),
        )
    }

    private object NoopResolve : ResolveColmeiaIdUseCase {
        override fun resolve(query: ResolveColmeiaQuery): ResolvedColmeia =
            ResolvedColmeia(colmeiaId = 1L, inactive = false, statusName = "estavel")
    }

    private object NoopDetail : DetailColmeiaUseCase {
        override fun detail(query: DetailColmeiaQuery): ColmeiaDetail =
            ColmeiaDetail(code = 1, speciesCommonName = "Jataí", statusName = "estavel", lastVisit = null)
    }

    private object NoopListHistory : ListColmeiaHistoryUseCase {
        override fun list(query: ListColmeiaHistoryQuery): List<ColmeiaStatusHistoryEntry> = emptyList()
    }

    private object NoopListOwned : ListOwnedColmeiasUseCase {
        override fun list(query: ListOwnedColmeiasQuery): List<ColmeiaSummary> = emptyList()
    }

    private object NoopCreate : CreateColmeiaUseCase {
        override fun create(command: CreateColmeiaCommand): ColmeiaSummary =
            error("create not used in this test")
    }

    private object NoopRecordStatus : RecordColmeiaStatusUseCase {
        override fun record(command: RecordColmeiaStatusCommand): ColmeiaSummary =
            error("record status not used in this test")
    }

    private object NoopDelete : DeleteColmeiaUseCase {
        override fun delete(command: DeleteColmeiaCommand): DeletedColmeia =
            error("delete not used in this test")
    }

    private object NoopRecordLocation : RecordColmeiaLocationUseCase {
        override fun record(command: RecordColmeiaLocationCommand): LocalizacaoReading =
            error("record location not used in this test")
    }

    private object NoopReleaseCode : ReleaseColmeiaCodeUseCase {
        override fun release(command: ReleaseColmeiaCodeCommand): LocalizacaoReading =
            error("release code not used in this test")
    }

    private companion object {
        const val PHONE = "+5511999999999"
        const val WHATSAPP_USER_ID = 7L
        const val USER_ID = 42L
        const val FALLBACK = "fallback-capability-blurb"
    }
}
