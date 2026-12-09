package com.bombus.chatbot.application.port.outbound

/** Driven (outbound) port exposing the pt-BR onboarding knowledge document for prospects. */
interface OnboardingKnowledgePort {

    /** The cleaned (comments stripped, trimmed) knowledge document. */
    fun knowledgeDocument(): String
}
