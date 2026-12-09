package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.RegisterWhatsAppAccountCommand
import com.bombus.chatbot.application.port.inbound.RegisterWhatsAppAccountUseCase
import com.bombus.chatbot.domain.AccountRegistrationError
import com.bombus.chatbot.domain.AssistantToolCall
import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.ConversationRole
import com.bombus.chatbot.domain.ConversationTurn
import com.bombus.chatbot.domain.ProspectRegistration
import com.bombus.chatbot.domain.RegistrationDraft
import com.bombus.chatbot.domain.ToolDefinition
import com.bombus.chatbot.domain.ToolResultMessage
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * The prospect's only tool, register_account. Creating the account requires a draft proposed in
 * an earlier turn that matches the confirmed values (D-6); the model's flag alone is not enough.
 */
@Component
class OnboardingToolExecutor(
    private val registerAccount: RegisterWhatsAppAccountUseCase,
    private val discarder: OnboardingRowDiscarder,
    private val objectMapper: ObjectMapper,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    fun definitions(): List<ToolDefinition> = listOf(REGISTER_ACCOUNT_DEF)

    fun execute(turn: OnboardingTurn, call: AssistantToolCall): ToolStep {
        if (call.name != ChatToolNames.REGISTER_ACCOUNT) {
            return continueWith(call, mapOf("error" to "unknown_tool"))
        }
        val args = parseArgs(call.argumentsJson)
        val registration = try {
            ProspectRegistration.of(args.text("name"), args.text("meliponarioName"))
        } catch (ex: AccountRegistrationError.InvalidField) {
            val field = when (ex.field) {
                AccountRegistrationError.Field.NOME -> "name"
                AccountRegistrationError.Field.MELIPONARIO_NOME -> "meliponarioName"
            }
            return continueWith(
                call,
                mapOf("error" to "invalid_field", "field" to field, "maxLength" to ex.maxLength),
            )
        }

        val confirmed = args.path("confirmed").asBoolean(false)
        val loaded = turn.loadedDraft
        if (confirmed && loaded != null && loaded.proposedAt.isBefore(turn.now) &&
            loaded.registration.sameAs(registration)
        ) {
            return register(turn, call, loaded.registration)
        }

        turn.draft = RegistrationDraft(registration, turn.now)
        turn.needsConfirmation = true
        return continueWith(
            call,
            mapOf(
                "status" to "needs_confirmation",
                "name" to registration.nome,
                "meliponarioName" to registration.meliponarioNome,
            ),
        )
    }

    private fun register(turn: OnboardingTurn, call: AssistantToolCall, values: ProspectRegistration): ToolStep {
        val welcome = OnboardingReplies.welcome(values.nome, values.meliponarioNome)
        return try {
            val result = registerAccount.register(
                RegisterWhatsAppAccountCommand(
                    phone = turn.phone,
                    registration = values,
                    seedContext = ConversationContext(
                        listOf(
                            ConversationTurn(ConversationRole.USER, turn.userText),
                            ConversationTurn(ConversationRole.ASSISTANT, welcome),
                        ),
                    ),
                    now = turn.now,
                    sessionExpiresAt = turn.sessionExpiresAt,
                ),
            )
            turn.registered = result
            turn.draft = null
            ToolStep.Finish(welcome)
        } catch (ex: AccountRegistrationError.PhoneAlreadyRegistered) {
            discarder.discard(turn.phone)
            turn.alreadyRegistered = true
            ToolStep.Finish(OnboardingReplies.ALREADY_REGISTERED)
        } catch (ex: Exception) {
            log.warn("register_account failed phone={} error={}", turn.phone.masked(), ex::class.simpleName)
            turn.registrationFailed = true
            continueWith(call, mapOf("error" to "registration_failed"))
        }
    }

    private fun continueWith(call: AssistantToolCall, payload: Map<String, Any?>): ToolStep.Continue =
        ToolStep.Continue(
            ToolResultMessage(
                toolCallId = call.id,
                name = call.name,
                contentJson = objectMapper.writeValueAsString(payload),
            ),
        )

    private fun parseArgs(argumentsJson: String): JsonNode =
        try {
            objectMapper.readTree(argumentsJson.ifBlank { "{}" })
        } catch (ex: Exception) {
            objectMapper.createObjectNode()
        }

    private fun JsonNode.text(field: String): String {
        val node = path(field)
        return if (node.isTextual) node.asText() else ""
    }

    private companion object {
        val REGISTER_ACCOUNT_DEF = ToolDefinition(
            name = ChatToolNames.REGISTER_ACCOUNT,
            description =
                "Cria a conta Bombus deste número de WhatsApp com o nome da pessoa e o nome do " +
                    "meliponário. Primeiro chame sem confirmed: os valores ficam pendentes e a resposta " +
                    "é needs_confirmation. Mostre os dois valores e pergunte se estão corretos. Só depois " +
                    "que o usuário confirmar em uma nova mensagem, chame com confirmed=true e os mesmos " +
                    "valores.",
            parametersJsonSchema = mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "name" to mapOf(
                        "type" to "string",
                        "maxLength" to 100,
                        "description" to "Nome da pessoa, como ela quer ser chamada",
                    ),
                    "meliponarioName" to mapOf(
                        "type" to "string",
                        "maxLength" to 50,
                        "description" to "Nome do meliponário",
                    ),
                    "confirmed" to mapOf(
                        "type" to "boolean",
                        "description" to "true só depois que o usuário confirmou os dois valores",
                    ),
                ),
                "required" to listOf("name", "meliponarioName"),
                "additionalProperties" to false,
            ),
        )
    }
}
