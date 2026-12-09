package com.bombus.chatbot.adapter.outbound.resource

import com.bombus.chatbot.application.port.outbound.OnboardingKnowledgePort

/**
 * Loads the onboarding knowledge document from the classpath once (lazily), strips HTML
 * comment blocks (authoring notes), trims it, and fails fast if it is missing, blank or too long.
 */
class ClasspathOnboardingKnowledgeAdapter(
    private val resourcePath: String,
) : OnboardingKnowledgePort {

    private val document: String by lazy { load() }

    override fun knowledgeDocument(): String = document

    private fun load(): String {
        val stream = javaClass.classLoader.getResourceAsStream(resourcePath)
            ?: throw IllegalStateException("Onboarding knowledge resource not found: $resourcePath")
        val raw = stream.use { String(it.readBytes(), Charsets.UTF_8) }
        val cleaned = COMMENT.replace(raw, "").trim()
        check(cleaned.isNotBlank()) { "Onboarding knowledge resource is blank: $resourcePath" }
        check(cleaned.length <= MAX_CHARS) {
            "Onboarding knowledge resource exceeds $MAX_CHARS chars (${cleaned.length}): $resourcePath"
        }
        return cleaned
    }

    private companion object {
        const val MAX_CHARS = 16_000
        val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    }
}
