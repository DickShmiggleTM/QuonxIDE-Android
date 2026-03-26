package com.quonx.ide.engine.patch

/**
 * PatchEngine — token-efficient, surgical file editing.
 *
 * Instead of rewriting entire files, CoderAgent can emit `<file_patch>` blocks:
 *
 * ```xml
 * <file_patch path="src/main/Foo.kt">
 * <<<SEARCH
 * fun oldMethod() {
 *     println("old")
 * }
 * ===REPLACE
 * fun oldMethod() {
 *     println("new")
 * }
 * >>>END
 * </file_patch>
 * ```
 *
 * Multiple SEARCH/REPLACE blocks are allowed inside one `<file_patch>`.
 */
object PatchEngine {

    private val PATCH_BLOCK_RE = Regex(
        """<file_patch\s+path="([^"]+)">(.*?)</file_patch>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )

    private val OP_RE = Regex(
        """<<<SEARCH\r?\n(.*?)\r?\n===REPLACE\r?\n(.*?)\r?\n>>>END""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )

    // ── Parsing ───────────────────────────────────────────────────────────────

    /**
     * Parse all `<file_patch>` blocks from the raw CoderAgent output.
     */
    fun parse(raw: String): List<FilePatch> =
        PATCH_BLOCK_RE.findAll(raw).map { m ->
            val path = m.groupValues[1].trim()
            val body = m.groupValues[2]
            val ops  = OP_RE.findAll(body).map { op ->
                PatchOperation(
                    search  = op.groupValues[1],
                    replace = op.groupValues[2],
                )
            }.toList()
            FilePatch(path, ops)
        }.toList()

    // ── Application ───────────────────────────────────────────────────────────

    /**
     * Apply a list of [PatchOperation]s to [content] sequentially.
     *
     * Matching strategy (most to least strict):
     *   1. Exact literal match
     *   2. Whitespace-normalized match (indentation differences ignored)
     */
    fun apply(content: String, ops: List<PatchOperation>): PatchResult {
        if (ops.isEmpty()) return PatchResult.Failure("No patch operations provided")

        var current = content
        var okCount = 0
        val failed  = mutableListOf<Int>()

        ops.forEachIndexed { idx, op ->
            val result = applyOne(current, op)
            if (result != null) {
                current = result
                okCount++
            } else {
                failed.add(idx)
            }
        }

        return when {
            failed.isEmpty()        -> PatchResult.Success(current, okCount)
            okCount > 0             -> PatchResult.Partial(current, okCount, failed)
            else                    -> PatchResult.Failure(
                "No operations matched. Searched for:\n${ops.first().search.take(200)}"
            )
        }
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun applyOne(content: String, op: PatchOperation): String? {
        // 1. Exact match
        if (content.contains(op.search)) {
            return content.replaceFirst(op.search, op.replace)
        }

        // 2. Whitespace-normalized match
        val normContent = normalizeIndent(content)
        val normSearch  = normalizeIndent(op.search)
        val normReplace = normalizeIndent(op.replace)
        if (normContent.contains(normSearch)) {
            return normContent.replaceFirst(normSearch, normReplace)
        }

        // 3. Trim-each-line match (handles CRLF / trailing spaces)
        val trimContent = trimLines(content)
        val trimSearch  = trimLines(op.search)
        if (trimContent.contains(trimSearch)) {
            val startIdx = trimContent.indexOf(trimSearch)
            val before   = content.substring(0, startIdx)
            val after    = content.substring(startIdx + trimSearch.length)
            return before + op.replace + after
        }

        return null
    }

    /** Strip common leading whitespace across all non-blank lines. */
    private fun normalizeIndent(s: String): String {
        val lines = s.lines()
        val nonBlank = lines.filter { it.isNotBlank() }
        if (nonBlank.isEmpty()) return s
        val minIndent = nonBlank.minOf { it.length - it.trimStart().length }
        return lines.joinToString("\n") { line ->
            if (line.length >= minIndent) line.substring(minIndent) else line.trim()
        }
    }

    /** Trim trailing whitespace from each line and normalize line endings. */
    private fun trimLines(s: String): String =
        s.replace("\r\n", "\n").lines().joinToString("\n") { it.trimEnd() }
}
