package com.bombus.chatbot.adapter.outbound.persistence

import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.ConversationRole
import com.bombus.chatbot.domain.ConversationTurn
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue

/** Shared JSONB shape of a conversation context (list of {role, text}) for sessao_chat and sessao_onboarding. */
internal class ConversationContextJson(private val objectMapper: ObjectMapper) {

    fun serialize(context: ConversationContext): String =
        objectMapper.writeValueAsString(context.recentTurns.map { TurnDto(it.role.name, it.text) })

    fun deserialize(json: String): ConversationContext {
        val turns = objectMapper.readValue<List<TurnDto>>(json)
            .map { ConversationTurn(ConversationRole.valueOf(it.role), it.text) }
        return ConversationContext(turns)
    }

    private data class TurnDto(val role: String = "", val text: String = "")
}
