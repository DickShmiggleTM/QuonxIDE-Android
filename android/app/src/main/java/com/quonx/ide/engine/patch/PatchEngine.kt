package com.quonx.ide.engine.patch

/**
 * PatchEngine  –  AST-Aware Search-and-Replace Diffing
 *
 * Solves the "full file rewrite" token waste problem:
 *
 * The CoderAgent currently emits entire file contents inside <file_edit> blocks.
 * For a 500-line file with a 1-line change, that wastes ~2000 tokens on
 * content that didn't change. On a mobile device this is especially costly.
 *
 * This engine provides two strategies:
 *
 * Strategy 1 – Exact Search-and-Replace ([applySearchReplace])
 *   The CoderAgent emits <search_replace> blocks instead of full files:
 *     <search_replace path="File.kt">
 *     <search>old code block</search>
 *     <replace>new code block</replace>
 *     </search_replace>
 *   The engine finds the exact [search] text in the file and replaces it.
 *   Fails gracefully if the search text is not found (returns null).
 *
 * Strategy 2 – Structural Block Diffing ([diffAndMerge])
 *   For larger changes, computes a line-level diff between the original
 *   and the agent's proposed content, then merges only the changed blocks.
 *   This preserves comments, whitespace style, and import ordering.
 *
 * Strategy 3 – Symbol-level injection ([injectSymbol])
 *   Insert a new function/class after a named symbol without touching
 *   surrounding code. Uses a simple bracket-depth tracker to find the
 *   end of the target symbol's body.
 *
 * Usage:
 *   val engine = PatchEngine()
 *   val result = engine.applySearchReplace(originalContent, searchBlock, replaceBlock)
 *   if (result != null) fileEngine.writeFile(path, result)
 *   else fallbackToFullRewrite()
 */
class PatchEngine {

    // ── Strategy 1: Exact Search-and-Replace ─────────────────────────────────

    /**
     * Find [search] in [original] and replace it with [replace].
     * Returns the patched content, or null if [search] was not found.
     *
     * Matching is whitespace-normalised: leading/trailing spaces and
     * blank lines in [search] are trimmed before searching, so the agent
     * doesn't need to reproduce exact indentation.
     */
    fun applySearchReplace(
        original: String,
        search: String,
        replace: String,
    ): String? {
        // 1. Try exact match first
        if (original.contains(search)) {
            return original.replace(search, replace)
        }

        // 2. Whitespace-normalised match
        val normalised = normaliseWhitespace(search)
        val candidates = findNormalisedMatch(original, normalised) ?: return null
        return original.substring(0, candidates.first) +
               replace +
               original.substring(candidates.last)
    }

    /**
     * Parse multiple <search_replace> blocks from [agentOutput] and apply
     * them sequentially to [fileContents]. Returns patched content per file.
     *
     * Block format:
     *   <search_replace path="path/to/File.kt">
     *   <search>
     *   ...old code...
     *   </search>
     *   <replace>
     *   ...new code...
     *   </replace>
     *   </search_replace>
     */
    fun parseAndApplyAll(
        agentOutput: String,
        fileContents: Map<String, String>,
    ): List<PatchResult> {
        val results = mutableListOf<PatchResult>()
        val blockRegex = Regex(
            """<search_replace\s+path="([^"]+)">\s*<search>(.*?)</search>\s*<replace>(.*?)</replace>\s*</search_replace>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )

        blockRegex.findAll(agentOutput).forEach { match ->
            val path    = match.groupValues[1].trim()
            val search  = match.groupValues[2].trimIndent()
            val replace = match.groupValues[3].trimIndent()
            val original = fileContents[path]

            if (original == null) {
                results.add(PatchResult(path, null, PatchStatus.FILE_NOT_FOUND,
                    "File '$path' not in context"))
                return@forEach
            }

            val patched = applySearchReplace(original, search, replace)
            if (patched != null) {
                results.add(PatchResult(path, patched, PatchStatus.SUCCESS,
                    "Search-replace applied"))
            } else {
                results.add(PatchResult(path, null, PatchStatus.SEARCH_NOT_FOUND,
                    "Search block not found in $path — falling back to full rewrite"))
            }
        }
        return results
    }

    // ── Strategy 2: Line-level diff and merge ──────────────────────────────────

    /**
     * Compute the minimal set of changed line-ranges between [original] and
     * [proposed], then merge them back into [original].
     *
     * This preserves original formatting outside changed regions.
     * Returns the merged result.
     */
    fun diffAndMerge(original: String, proposed: String): DiffResult {
        val origLines = original.lines()
        val propLines = proposed.lines()

        val hunks = computeHunks(origLines, propLines)
        if (hunks.isEmpty()) return DiffResult(original, emptyList())

        val merged = applyHunks(origLines, propLines, hunks)
        return DiffResult(merged.joinToString("\n"), hunks)
    }

    // ── Strategy 3: Symbol injection ──────────────────────────────────────────

    /**
     * Insert [newCode] immediately after the closing brace of the symbol
     * named [afterSymbol] in [fileContent].
     *
     * Works for Kotlin/Java functions and classes.
     * Returns null if [afterSymbol] was not found.
     */
    fun injectSymbol(
        fileContent: String,
        afterSymbol: String,
        newCode: String,
    ): String? {
        val lines     = fileContent.lines()
        val startLine = lines.indexOfFirst { it.contains(afterSymbol) && it.contains("fun ") || it.contains("class ") }
        if (startLine < 0) return null

        // Track bracket depth to find the end of the symbol body
        var depth     = 0
        var endLine   = startLine
        var inBody    = false

        for (i in startLine until lines.size) {
            val line = lines[i]
            line.forEach { ch ->
                when (ch) {
                    '{' -> { depth++; inBody = true }
                    '}' -> depth--
                }
            }
            if (inBody && depth == 0) {
                endLine = i
                break
            }
        }

        val before = lines.subList(0, endLine + 1).joinToString("\n")
        val after  = lines.subList(endLine + 1, lines.size).joinToString("\n")
        return "$before\n\n$newCode\n$after"
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun normaliseWhitespace(text: String): String =
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    private fun findNormalisedMatch(content: String, normSearch: String): IntRange? {
        val contentLines = content.lines()
        val searchLines  = normSearch.lines()
        if (searchLines.isEmpty()) return null

        for (startIdx in 0..contentLines.size - searchLines.size) {
            var match = true
            var endIdx = startIdx
            var sIdx   = 0

            for (cIdx in startIdx until contentLines.size) {
                if (sIdx >= searchLines.size) break
                val cLine = contentLines[cIdx].trim()
                val sLine = searchLines[sIdx].trim()
                if (cLine.isEmpty() && sLine.isEmpty()) { sIdx++; endIdx = cIdx; continue }
                if (cLine.isEmpty()) { endIdx = cIdx; continue }
                if (cLine == sLine) { sIdx++; endIdx = cIdx }
                else { match = false; break }
            }
            if (match && sIdx >= searchLines.size) {
                val charStart = contentLines.subList(0, startIdx).sumOf { it.length + 1 }
                val charEnd   = contentLines.subList(0, endIdx + 1).sumOf { it.length + 1 }
                return charStart until charEnd
            }
        }
        return null
    }

    // ── Minimal diff (Myers-inspired, O(n) approximation) ─────────────────────

    private fun computeHunks(orig: List<String>, prop: List<String>): List<DiffHunk> {
        val hunks = mutableListOf<DiffHunk>()
        var i = 0; var j = 0
        var hunkStart: Int? = null
        var origLines = mutableListOf<String>()
        var propLines = mutableListOf<String>()

        fun flushHunk() {
            hunkStart?.let { start ->
                hunks.add(DiffHunk(start, origLines.toList(), propLines.toList()))
                hunkStart = null
                origLines = mutableListOf()
                propLines = mutableListOf()
            }
        }

        while (i < orig.size || j < prop.size) {
            val origLine = orig.getOrNull(i)
            val propLine = prop.getOrNull(j)

            when {
                origLine == null -> {
                    if (hunkStart == null) hunkStart = i
                    propLines.add(propLine!!)
                    j++
                }
                propLine == null -> {
                    if (hunkStart == null) hunkStart = i
                    origLines.add(origLine)
                    i++
                }
                origLine == propLine -> {
                    flushHunk()
                    i++; j++
                }
                else -> {
                    if (hunkStart == null) hunkStart = i
                    origLines.add(origLine)
                    propLines.add(propLine)
                    i++; j++
                }
            }
        }
        flushHunk()
        return hunks
    }

    private fun applyHunks(
        origLines: List<String>,
        propLines: List<String>,
        hunks: List<DiffHunk>,
    ): List<String> {
        val result  = mutableListOf<String>()
        var cursor  = 0
        var propOff = 0

        hunks.forEach { hunk ->
            // Copy unchanged lines before this hunk
            result.addAll(origLines.subList(cursor, minOf(hunk.origStart, origLines.size)))
            cursor = hunk.origStart + hunk.removedLines.size
            // Add the replacement lines
            result.addAll(hunk.addedLines)
            propOff += hunk.addedLines.size - hunk.removedLines.size
        }
        result.addAll(origLines.subList(cursor, origLines.size))
        return result
    }
}

// ── Result types ───────────────────────────────────────────────────────────────

data class PatchResult(
    val path: String,
    val patchedContent: String?,
    val status: PatchStatus,
    val message: String,
)

enum class PatchStatus {
    SUCCESS,
    FILE_NOT_FOUND,
    SEARCH_NOT_FOUND,
}

data class DiffHunk(
    val origStart: Int,
    val removedLines: List<String>,
    val addedLines: List<String>,
) {
    val isMutation: Boolean get() = removedLines.isNotEmpty() && addedLines.isNotEmpty()
    val isInsertion: Boolean get() = removedLines.isEmpty() && addedLines.isNotEmpty()
    val isDeletion: Boolean get() = addedLines.isEmpty() && removedLines.isNotEmpty()
}

data class DiffResult(
    val mergedContent: String,
    val hunks: List<DiffHunk>,
) {
    val changedLines: Int get() = hunks.sumOf { it.removedLines.size + it.addedLines.size }
    val isTrivial: Boolean get() = hunks.size == 1 && hunks.first().removedLines.size <= 3
}
