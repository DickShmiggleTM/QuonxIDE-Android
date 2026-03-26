package com.quonx.ide.engine.agents

import com.quonx.ide.engine.indexer.TreeSitterEngine
import com.quonx.ide.engine.router.ModelRouter
import com.quonx.ide.engine.router.TaskComplexity

/**
 * Inspector Agent – Architex Phase 5 (background, post-apply)
 *
 * Validates recently-modified source files for structural correctness.
 * Runs asynchronously after [applyChanges] and posts a warning message
 * in the chat if the health score falls below a threshold.
 *
 * Checks performed:
 *  1. Bracket / brace balance  ({}, (), [])
 *  2. Symbol continuity – symbols expected from plan steps still exist
 *  3. If score < 70, asks the AI for a quick sanity review
 */
class InspectorAgent(
    private val treeSitter: TreeSitterEngine,
    private val router: ModelRouter,
) {

    data class Inspection(
        val warnings: List<String>,
        val suggestions: List<String>,
        /** Structural health 0–100.  < 70 triggers an AI review. */
        val score: Int,
    )

    /**
     * Inspect [fileContents] – a map of relative path → file content.
     * Returns an [Inspection] with any detected issues.
     */
    suspend fun inspect(fileContents: Map<String, String>): Inspection {
        val warnings     = mutableListOf<String>()
        val suggestions  = mutableListOf<String>()
        var deductions   = 0

        fileContents.forEach { (path, content) ->
            // 1. Bracket balance
            if (!bracketBalance(content)) {
                warnings.add("[$path] Unbalanced brackets detected – check for missing `{`, `}`, `(`, or `)`.")
                deductions += 20
            }

            // 2. Detect obviously empty files
            if (content.isBlank()) {
                warnings.add("[$path] File appears empty after edit.")
                deductions += 15
            }

            // 3. Symbol extraction sanity check
            val ext      = path.substringAfterLast('.', "")
            val symbols  = treeSitter.parseSymbols(content, ext)
            if (symbols.isEmpty() && content.lines().size > 10) {
                suggestions.add("[$path] No recognisable symbols found – verify the file structure.")
                deductions += 5
            }

            // 4. Kotlin-specific: missing package declaration
            if (ext in listOf("kt", "kts") && !content.trimStart().startsWith("package ")) {
                suggestions.add("[$path] Missing `package` declaration at top of Kotlin file.")
                deductions += 5
            }
        }

        val score = (100 - deductions).coerceIn(0, 100)

        // 5. If score is low, ask the AI for a high-level review
        if (score < 70 && fileContents.isNotEmpty()) {
            val preview = fileContents.entries.take(2).joinToString("\n\n") { (path, content) ->
                "--- $path ---\n${content.take(800)}"
            }
            val aiSuggestion = try {
                router.routeTask(
                    """
                    Quick code review – identify any obvious bugs or compilation errors in these files.
                    Output at most 3 bullet points. Be concise.

                    $preview
                    """.trimIndent(),
                    TaskComplexity.SIMPLE,
                )
            } catch (e: Exception) {
                "(AI review unavailable: ${e.message})"
            }
            suggestions.add("AI Review:\n$aiSuggestion")
        }

        return Inspection(warnings, suggestions, score)
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    /**
     * Returns true if curly braces, parentheses, and square brackets are
     * balanced throughout [code] (excluding content inside string literals).
     */
    private fun bracketBalance(code: String): Boolean {
        var curly  = 0
        var paren  = 0
        var square = 0
        var inStr  = false
        var strChar = ' '

        for (i in code.indices) {
            val c = code[i]
            val prev = if (i > 0) code[i - 1] else ' '

            // Naive string tracking (handles " and ' delimiters, not triple-quotes)
            if (!inStr && (c == '"' || c == '\'')) {
                inStr   = true
                strChar = c
            } else if (inStr && c == strChar && prev != '\\') {
                inStr = false
                continue
            }
            if (inStr) continue

            when (c) {
                '{'  -> curly++
                '}'  -> curly--
                '('  -> paren++
                ')'  -> paren--
                '['  -> square++
                ']'  -> square--
            }

            // Early exit on obviously unbalanced state
            if (curly < 0 || paren < 0 || square < 0) return false
        }

        return curly == 0 && paren == 0 && square == 0
    }
}
