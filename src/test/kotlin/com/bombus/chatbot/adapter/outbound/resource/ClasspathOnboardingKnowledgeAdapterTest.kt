package com.bombus.chatbot.adapter.outbound.resource

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClasspathOnboardingKnowledgeAdapterTest {

    private fun adapter(path: String) = ClasspathOnboardingKnowledgeAdapter(path)

    @Test
    fun `real resource loads cleaned and keeps required content`() {
        val doc = adapter("onboarding/conhecimento-bombus.md").knowledgeDocument()

        assertTrue(doc.contains("## Planos e preços"))
        assertTrue(doc.contains("contatobombus@gmail.com"))
        assertFalse(doc.contains("<!--"))
        assertFalse(doc.contains("-->"))
        assertFalse(doc.contains("PREENCHER"))
        assertFalse(doc.contains("localiza", ignoreCase = true))
        assertFalse(doc.contains("pin", ignoreCase = true))
        assertEquals(doc, doc.trim())
    }

    @Test
    fun `result is cached across calls`() {
        val a = adapter("onboarding/conhecimento-bombus.md")

        assertTrue(a.knowledgeDocument() === a.knowledgeDocument())
    }

    @Test
    fun `comment-only fixture fails as blank`() {
        val a = adapter("onboarding/comment-only.md")

        val e = assertFailsWith<IllegalStateException> { a.knowledgeDocument() }
        assertTrue(e.message!!.contains("blank"))
    }

    @Test
    fun `missing resource fails`() {
        val a = adapter("onboarding/does-not-exist.md")

        val e = assertFailsWith<IllegalStateException> { a.knowledgeDocument() }
        assertTrue(e.message!!.contains("not found"))
    }

    @Test
    fun `16001 char fixture fails`() {
        val a = adapter("onboarding/too-long.md")

        assertFailsWith<IllegalStateException> { a.knowledgeDocument() }
    }

    @Test
    fun `16000 char fixture is accepted`() {
        assertEquals(16_000, adapter("onboarding/max-length.md").knowledgeDocument().length)
    }
}
