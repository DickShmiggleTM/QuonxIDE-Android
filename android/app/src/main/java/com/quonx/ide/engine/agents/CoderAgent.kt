package com.quonx.ide.engine.agents

import com.quonx.ide.engine.file.FileDiff
import com.quonx.ide.engine.file.Operation
import com.quonx.ide.engine.patch.FilePatch
import com.quonx.ide.engine.patch.PatchEngine
import com.quonx.ide.engine.router.ModelRouter
import com.quonx.ide.engine.router.TaskComplexity

/**
 * Coder Agent – Architex Phase 3
 *
 * Takes the planner's blueprint + the indexed context and generates
 * concrete file edits using either:
 *   • <file_edit>   – full file replacement (new files or large rewrites)
 *   • <file_patch>  – surgical search-and-replace (small changes, saves tokens)
 *   • <file_delete> – deletion marker
 *   • <shell_run>   – Termux shell command
 */
class CoderAgent(private val router: ModelRouter) {

    companion object {
        private val SYSTEM_PROMPT = """
            You are the Coder Agent in the Quonx IDE Architex pipeline.
            You receive a plan and relevant source files, then output ONLY
            well-formed edit blocks – nothing else.

            ── Full-file replacement (new files or large rewrites) ────────────
            <file_edit path="path/to/File.kt">
            // COMPLETE file contents – never a partial snippet
            </file_edit>

            ── Surgical patch (existing file, < 50 lines changed) ─────────────
            PREFER this format for small changes to existing files – it saves tokens.
            <file_patch path="path/to/File.kt">
            <<<SEARCH
            // exact block to find (must be unique in the file)
            ===REPLACE
            // replacement block
            >>>END
            </file_patch>
            Multiple SEARCH/REPLACE blocks are allowed inside one <file_patch>.

            ── Deletion ───────────────────────────────────────────────────────
            <file_delete path="path/to/File.kt"/>

            ── Shell command ──────────────────────────────────────────────────
            <shell_run>command here</shell_run>

            Rules:
            1. Use <file_patch> for changes to existing files where < 50 lines change.
            2. Use <file_edit> for new files or when rewriting > 50% of a file.
            3. One block per file – no duplicate paths.
            4. NEVER include prose outside of the tags.
            5. Preserve existing code that is not part of the change.
            6. Write idiomatic Kotlin / Jetpack Compose when targeting Android.
        """.trimIndent()
    }

    /**
     * Generate implementation for the given [plan] with [context].
     */
    suspend fun implement(plan: String, context: String, userPrompt: String): String {
        val fullPrompt = buildPrompt(plan, context, userPrompt)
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
        val fullPrompt = buildPrompt(plan, context, userPrompt)
        router.streamTask(fullPrompt, TaskComplexity.ARCHITECTURAL, onChunk)
    }

    /**
     * Parse the coder's raw output into actionable [FileDiff] and [FilePatch] objects.
     */
    fun parseOutput(raw: String): ParsedCoderOutput {
        val fileDiffs   = mutableListOf<FileDiff>()
        val shellCmds   = mutableListOf<String>()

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
            fileDiffs.add(FileDiff(Operation.DELETE, match.groupValues[1].trim(), ""))
        }

        // <shell_run>...</shell_run>
        val shellRegex = Regex("""<shell_run>(.*?)</shell_run>""", RegexOption.DOT_MATCHES_ALL)
        shellRegex.findAll(raw).forEach { match ->
            shellCmds.add(match.groupValues[1].trim())
        }

        // <file_patch path="...">...</file_patch>
        val filePatches = PatchEngine.parse(raw)

        return ParsedCoderOutput(fileDiffs, shellCmds, filePatches, raw)
    }

    // ── Private ───────────────────────────────────────────────────────────────

    private fun buildPrompt(plan: String, context: String, userPrompt: String) = """
        $SYSTEM_PROMPT

        === ORIGINAL USER REQUEST ===
        $userPrompt

        === PLAN TO EXECUTE ===
        $plan

        === PROJECT CONTEXT ===
        $context
    """.trimIndent()
}

data class ParsedCoderOutput(
    val fileDiffs: List<FileDiff>,
    val shellCommands: List<String>,
    val filePatches: List<FilePatch>,
    val rawResponse: String,
)
