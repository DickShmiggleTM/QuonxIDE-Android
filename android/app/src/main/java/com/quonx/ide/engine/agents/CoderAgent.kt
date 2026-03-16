package com.quonx.ide.engine.agents

import com.quonx.ide.engine.file.FileDiff
import com.quonx.ide.engine.file.Operation
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.TaskComplexity

/**
 * Coder Agent – Architex Phase 3
 *
 * Takes the planner's blueprint + the indexed context and generates
 * concrete file edits using the canonical <file_edit> block format.
 *
 * Output contract:
 *   <file_edit path="relative/path/to/File.kt">
 *   // complete new file contents
 *   </file_edit>
 *
 * Multiple blocks may appear in a single response for multi-file changes.
 * The [parseOutput] method extracts them into [FileDiff] objects ready for
 * review in the DiffViewer UI component.
 */
class CoderAgent(private val router: MultiAgentRouter) {

    companion object {
        private val SYSTEM_PROMPT = """
            You are the Coder Agent in the Quonx IDE Architex pipeline.
            You receive a plan and relevant source files, then output ONLY
            well-formed <file_edit> blocks – nothing else.

            Output format (strict):
            <file_edit path="path/to/File.kt">
            // COMPLETE file contents here – never a partial patch
            </file_edit>

            Rules:
            1. Always emit the COMPLETE file content, not diffs or snippets.
            2. One <file_edit> block per file – no duplicate paths.
            3. For DELETE operations emit: <file_delete path="path/to/File.kt"/>
            4. For shell commands emit:   <shell_run>command here</shell_run>
            5. NEVER include prose outside of the tags.
            6. Preserve existing code that is not part of the change.
            7. Write idiomatic Kotlin / Jetpack Compose when targeting Android.
        """.trimIndent()
    }

    /**
     * Generate implementation for the given [plan] with [context].
     * Returns the raw model output containing <file_edit> blocks.
     */
    suspend fun implement(plan: String, context: String, userPrompt: String): String {
        val fullPrompt = """
            $SYSTEM_PROMPT

            === ORIGINAL USER REQUEST ===
            $userPrompt

            === PLAN TO EXECUTE ===
            $plan

            === PROJECT CONTEXT ===
            $context
        """.trimIndent()

        return router.routeTask(fullPrompt, TaskComplexity.ARCHITECTURAL)
    }

    /**
     * Stream implementation tokens back to the caller via [onChunk].
     */
    suspend fun implementStream(
        plan: String,
        context: String,
        userPrompt: String,
        onChunk: (String) -> Unit,
    ) {
        val fullPrompt = """
            $SYSTEM_PROMPT

            === ORIGINAL USER REQUEST ===
            $userPrompt

            === PLAN TO EXECUTE ===
            $plan

            === PROJECT CONTEXT ===
            $context
        """.trimIndent()

        router.streamTask(fullPrompt, TaskComplexity.ARCHITECTURAL, onChunk)
    }

    /**
     * Parse the coder's raw output into actionable [FileDiff] objects.
     */
    fun parseOutput(raw: String): ParsedCoderOutput {
        val fileDiffs   = mutableListOf<FileDiff>()
        val shellCmds   = mutableListOf<String>()
        val deleteFiles = mutableListOf<String>()

        // <file_edit path="...">...</file_edit>
        val editRegex = Regex(
            """<file_edit\s+path="([^"]+)">(.*?)</file_edit>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        editRegex.findAll(raw).forEach { match ->
            val path    = match.groupValues[1].trim()
            val content = match.groupValues[2].trim()
            fileDiffs.add(FileDiff(Operation.UPDATE, path, content))
        }

        // <file_delete path="..."/>
        val deleteRegex = Regex("""<file_delete\s+path="([^"]+)"\s*/?>""", RegexOption.IGNORE_CASE)
        deleteRegex.findAll(raw).forEach { match ->
            deleteFiles.add(match.groupValues[1].trim())
            fileDiffs.add(FileDiff(Operation.DELETE, match.groupValues[1].trim(), ""))
        }

        // <shell_run>...</shell_run>
        val shellRegex = Regex("""<shell_run>(.*?)</shell_run>""", RegexOption.DOT_MATCHES_ALL)
        shellRegex.findAll(raw).forEach { match ->
            shellCmds.add(match.groupValues[1].trim())
        }

        return ParsedCoderOutput(fileDiffs, shellCmds, raw)
    }
}

data class ParsedCoderOutput(
    val fileDiffs: List<FileDiff>,
    val shellCommands: List<String>,
    val rawResponse: String,
)
