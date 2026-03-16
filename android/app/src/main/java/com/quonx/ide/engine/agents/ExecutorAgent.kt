package com.quonx.ide.engine.agents

import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.TaskComplexity

/**
 * ExecutorAgent – Architex Phase 3 (replaces/extends CoderAgent)
 *
 * Generates token-efficient **Search-and-Replace patches** rather than full
 * file rewrites.  This is the canonical output format for all code edits:
 *
 * ```
 * <search_replace path="src/Foo.kt">
 * <search>
 * val x = 1
 * </search>
 * <replace>
 * val x = 42 // updated by Quonx
 * </replace>
 * </search_replace>
 * ```
 *
 * For new files or deletions it falls back to `<file_edit>` / `<file_delete>`.
 *
 * The advantage over full-file rewrites:
 *  • 90–98% fewer tokens for small changes
 *  • Preserves code the agent didn't see in context
 *  • Can be applied in parallel to multiple files
 */
class ExecutorAgent(private val router: MultiAgentRouter) {

    companion object {
        private val SYSTEM_PROMPT = """
            You are the Executor Agent in the Quonx IDE pipeline.
            Your job: generate precise, minimal Search-and-Replace patches.

            Output contract – STRICT:
            ┌─────────────────────────────────────────────────────────────┐
            │ For modifying EXISTING files, use:                          │
            │   <search_replace path="relative/path/File.kt">             │
            │   <search>                                                  │
            │   // exact verbatim text to find (5-30 lines ideal)        │
            │   </search>                                                 │
            │   <replace>                                                 │
            │   // complete replacement for that block                   │
            │   </replace>                                                │
            │   </search_replace>                                         │
            │                                                             │
            │ For NEW files:                                              │
            │   <file_edit path="path/to/NewFile.kt">                     │
            │   // full file content                                      │
            │   </file_edit>                                              │
            │                                                             │
            │ For DELETIONS: <file_delete path="path/to/File.kt"/>        │
            │ For SHELL:     <shell_run>./gradlew build</shell_run>        │
            └─────────────────────────────────────────────────────────────┘

            Rules:
            1. One <search_replace> per logical change – don't batch unrelated edits.
            2. The <search> block MUST exactly match the source (whitespace matters).
            3. Never emit prose outside the XML tags.
            4. Prefer the smallest possible <search> that uniquely identifies the change.
            5. If you must create a new file, use <file_edit> with COMPLETE content.
        """.trimIndent()
    }

    /**
     * Generate patches for the given [plan] with [context].
     * Returns the raw XML block string for [PatchEngine.parse].
     */
    suspend fun execute(plan: String, context: String, userPrompt: String): String {
        val fullPrompt = """
            $SYSTEM_PROMPT

            === USER REQUEST ===
            $userPrompt

            === EXECUTION PLAN ===
            $plan

            === RELEVANT SOURCE FILES ===
            $context
        """.trimIndent()
        return router.routeTask(fullPrompt, TaskComplexity.ARCHITECTURAL)
    }

    /**
     * Stream execution output, accumulating the full string and calling
     * [onChunk] for live UI updates.
     */
    suspend fun executeStream(
        plan: String,
        context: String,
        userPrompt: String,
        onChunk: (String) -> Unit,
    ): String {
        val sb = StringBuilder()
        val fullPrompt = """
            $SYSTEM_PROMPT

            === USER REQUEST ===
            $userPrompt

            === EXECUTION PLAN ===
            $plan

            === RELEVANT SOURCE FILES ===
            $context
        """.trimIndent()
        router.streamTask(fullPrompt, TaskComplexity.ARCHITECTURAL) { chunk ->
            sb.append(chunk)
            onChunk(chunk)
        }
        return sb.toString()
    }
}
