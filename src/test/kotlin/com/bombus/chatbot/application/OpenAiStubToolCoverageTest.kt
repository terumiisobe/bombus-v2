package com.bombus.chatbot.application

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Drift guard: the verify-bombus OpenAI stub must be able to emit a tool call for every chat tool
 * the real agent exposes, otherwise end-to-end recipes silently cannot exercise new tools.
 * Pure file/reflection test: no Spring context, no Docker.
 */
class OpenAiStubToolCoverageTest {

    /** Tools deliberately not driven by the stub. Empty today; add an entry with a reason if one is excluded. */
    private val documentedExclusions: Map<String, String> = emptyMap()

    private val toolNames: Set<String> = ChatToolNames::class.java
        .declaredFields
        .filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == String::class.java }
        .map { it.apply { isAccessible = true }.get(null) as String }
        .toSet()

    private val stubPath: Path =
        Path.of(".cursor", "skills", "verify-bombus", "scripts", "openai-stub.py")

    @Test
    fun stubEmitsToolCall_forEveryChatToolName() {
        val stubText = Files.readString(stubPath)

        assertTrue(toolNames.isNotEmpty(), "No tool names found via reflection on ChatToolNames")

        val missing = (toolNames - documentedExclusions.keys)
            .filterNot { Regex("""tool_call\(\s*"${Regex.escape(it)}"""").containsMatchIn(stubText) }
            .sorted()

        assertEquals(
            emptyList(),
            missing,
            "openai-stub.py has no tool_call(\"<name>\", ...) for: $missing. " +
                "Extend $stubPath or list the tool in documentedExclusions with a reason.",
        )
    }

    @Test
    fun documentedExclusions_onlyNameExistingTools() {


        val stale = documentedExclusions.keys - toolNames

        assertEquals(emptySet(), stale, "documentedExclusions lists unknown tools: $stale")
    }
}
