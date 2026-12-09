package com.bombus.chatbot.domain

/** Which assistant persona a completion is for; the AI adapter maps it to a system prompt. */
sealed interface AgentProfile {
    data object Customer : AgentProfile
}
