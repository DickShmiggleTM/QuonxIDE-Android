package com.quonx.ide.engine.rag

import com.quonx.ide.engine.storage.CodeChunkEntity

/**
 * CodeChunker
 *
 * Splits source files into overlapping semantic chunks suitable for
 * embedding and RAG retrieval.
 *
 * Strategy:
 *  1. Try to split on top-level declaration boundaries (class/fun/def) –
 *     this keeps semantic units together.
 *  2. If a declaration is still too large, hard-split at [MAX_CHARS] with
 *     [OVERLAP_CHARS] overlap to preserve context across boundaries.
 *  3. Very short files (<= [MIN_CHARS]) are kept as a single chunk.
 */
object CodeChunker {

    private const val MAX_CHARS     = 2_000
    private const val OVERLAP_CHARS = 200
    private const val MIN_CHARS     = 100

    /** Top-level declaration boundary patterns by language. */
    private val SPLIT_PATTERNS = mapOf(
        "kotlin" to Regex("""^(fun |class |object |interface |data class |sealed |enum |@)""", RegexOption.MULTILINE),
        "java"   to Regex("""^(public |private |protected |class |interface |enum )""", RegexOption.MULTILINE),
        "python" to Regex("""^(def |class |async def )""", RegexOption.MULTILINE),
        "js"     to Regex("""^(function |class |const |export |module\.)""", RegexOption.MULTILINE),
        "ts"     to Regex("""^(function |class |const |interface |type |export )""", RegexOption.MULTILINE),
        "cpp"    to Regex("""^[\w:*&<>]+ \w+\s*\(""", RegexOption.MULTILINE),
    )

    fun chunk(
        projectId: String,
        filePath: String,
        content: String,
        language: String = inferLanguage(filePath),
    ): List<CodeChunkEntity> {
        if (content.length <= MIN_CHARS) {
            return listOf(makeChunk(projectId, filePath, content, 0, language, 1, content.lines().size))
        }

        val semanticChunks = splitSemantically(content, language)
        val result = mutableListOf<CodeChunkEntity>()
        var chunkIdx = 0

        for ((text, startLine, endLine) in semanticChunks) {
            if (text.length <= MAX_CHARS) {
                result.add(makeChunk(projectId, filePath, text, chunkIdx++, language, startLine, endLine))
            } else {
                // Hard-split oversized semantic units
                var pos = 0
                while (pos < text.length) {
                    val end     = minOf(pos + MAX_CHARS, text.length)
                    val segment = text.substring(pos, end)
                    val segStart = startLine + text.substring(0, pos).count { it == '\n' }
                    val segEnd   = segStart + segment.count { it == '\n' }
                    result.add(makeChunk(projectId, filePath, segment, chunkIdx++, language, segStart, segEnd))
                    pos += MAX_CHARS - OVERLAP_CHARS
                }
            }
        }
        return result
    }

    private data class SemanticChunk(val text: String, val startLine: Int, val endLine: Int)

    private fun splitSemantically(content: String, language: String): List<SemanticChunk> {
        val pattern = SPLIT_PATTERNS[language] ?: return listOf(
            SemanticChunk(content, 1, content.lines().size)
        )

        val lines   = content.lines()
        val splits  = mutableListOf<Int>() // line indices where a new declaration starts

        lines.forEachIndexed { idx, line ->
            if (pattern.containsMatchIn(line)) splits.add(idx)
        }

        if (splits.isEmpty()) return listOf(SemanticChunk(content, 1, lines.size))

        val chunks = mutableListOf<SemanticChunk>()
        val boundaries = (listOf(0) + splits + listOf(lines.size)).distinct().sorted()

        for (i in 0 until boundaries.size - 1) {
            val from = boundaries[i]
            val to   = minOf(boundaries[i + 1], lines.size)
            val text = lines.subList(from, to).joinToString("\n")
            if (text.isNotBlank()) chunks.add(SemanticChunk(text, from + 1, to))
        }
        return chunks
    }

    private fun makeChunk(
        projectId: String,
        filePath: String,
        content: String,
        idx: Int,
        language: String,
        startLine: Int,
        endLine: Int,
    ) = CodeChunkEntity(
        projectId   = projectId,
        filePath    = filePath,
        chunkIndex  = idx,
        content     = content,
        keywordHash = buildKeywordHash(content),
        startLine   = startLine,
        endLine     = endLine,
        language    = language,
    )

    /** Build a lightweight keyword hash for BM25-style retrieval. */
    private fun buildKeywordHash(text: String): String {
        return text.lowercase()
            .split(Regex("[^a-z0-9_]+"))
            .filter { it.length >= 3 }
            .groupBy { it }
            .mapValues { it.value.size }
            .entries.sortedByDescending { it.value }
            .take(30)
            .joinToString(" ") { it.key }
    }

    fun inferLanguage(filePath: String): String = when {
        filePath.endsWith(".kt")  || filePath.endsWith(".kts") -> "kotlin"
        filePath.endsWith(".java")                             -> "java"
        filePath.endsWith(".py")                               -> "python"
        filePath.endsWith(".ts")  || filePath.endsWith(".tsx") -> "ts"
        filePath.endsWith(".js")  || filePath.endsWith(".jsx") -> "js"
        filePath.endsWith(".cpp") || filePath.endsWith(".cc")
                                  || filePath.endsWith(".cxx") -> "cpp"
        filePath.endsWith(".c")                                -> "c"
        filePath.endsWith(".swift")                            -> "swift"
        filePath.endsWith(".go")                               -> "go"
        filePath.endsWith(".rs")                               -> "rust"
        else                                                   -> "text"
    }
}
