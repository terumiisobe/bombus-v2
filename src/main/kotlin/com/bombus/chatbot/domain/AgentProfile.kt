package com.bombus.chatbot.domain

/** Which assistant persona a completion is for; the AI adapter maps it to a system prompt. */
sealed interface AgentProfile {
    data object Customer : AgentProfile

    /**
     * A person without an account. [knowledgeDocument] is the only source of facts about Bombus;
     * [pendingRegistration] is a draft awaiting the user's confirmation, if any.
     */
    data class Prospect(
        val knowledgeDocument: String,
        val pendingRegistration: ProspectRegistration?,
    ) : AgentProfile
}
