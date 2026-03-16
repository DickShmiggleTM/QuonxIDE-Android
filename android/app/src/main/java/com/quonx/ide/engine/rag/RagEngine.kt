package com.quonx.ide.engine.rag

import android.net.Uri
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.TaskComplexity
import com.quonx.ide.engine.storage.VectorEmbeddingDao
import com.quonx.ide.engine.storage.VectorEmbeddingEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * RagEngine  –  Persistent Context / "Infinite Memory"
 *
 * Provides retrieval-augmented generation (RAG) over the entire codebase
 * without needing a GPU or an external embedding model. The approach:
 *
 *  Indexing (offline, called once after project open):
 *   1. Chunk every source file into [CHUNK_LINES]-line windows.
 *   2. Compute a lightweight TF-IDF-inspired embedding for each chunk using
 *      the 512 most common code tokens as the vocabulary.
 *   3. Persist embeddings as comma-separated floats in Room
 *      [VectorEmbeddingEntity] (no FAISS/HNSW needed for ≤ 50K chunks).
 *
 *  Retrieval (per prompt):
 *   1. Compute the same embedding for the query string.
 *   2. Cosine-similarity against all stored embeddings for the session.
 *   3. Return the top-K chunks sorted by similarity.
 *
 *  Benefits over plain directory-tree context:
 *   - The agent sees the *content* of relevant files even when they aren't
 *     explicitly listed in the Planner's output.
 *   - Token budget is spent on semantically similar code, not file names.
 *
 * Limitations:
 *   - The TF-IDF vocabulary is fixed and code-domain-specific. It does not
 *     capture semantic similarity as well as a proper embedding model.
 *   - For large codebases (> 500 files) consider chunking only .kt/.java files.
 *   - Upgrade path: replace [embed] with a call to a local embedding endpoint
 *     (e.g. nomic-embed-text via Ollama) for production quality.
 */
class RagEngine(
    private val indexer: CodebaseIndexer,
    private val embeddingDao: VectorEmbeddingDao,
    private val router: MultiAgentRouter,
) {
    companion object {
        private const val CHUNK_LINES    = 40
        private const val CHUNK_OVERLAP  = 8
        private const val VOCAB_SIZE     = 512
        private const val TOP_K          = 5

        /** Code-domain vocabulary: common Kotlin/Java/XML tokens. */
        private val CODE_VOCAB: List<String> by lazy {
            listOf(
                // Kotlin/Java keywords
                "fun", "val", "var", "class", "object", "interface", "data", "sealed",
                "enum", "when", "if", "else", "for", "while", "return", "override",
                "suspend", "launch", "async", "flow", "collect", "emit", "state",
                "private", "public", "protected", "internal", "companion", "init",
                "import", "package", "null", "true", "false", "is", "as", "in",
                // Android
                "Activity", "Fragment", "ViewModel", "Composable", "remember",
                "LaunchedEffect", "StateFlow", "MutableStateFlow", "coroutine",
                "Context", "Intent", "Bundle", "Modifier", "Column", "Row", "Box",
                "Text", "Button", "Icon", "Image", "LazyColumn", "Scaffold", "NavHost",
                "Room", "Database", "Entity", "Dao", "Query", "Insert", "Update", "Delete",
                "Repository", "Service", "BroadcastReceiver", "ContentProvider",
                // Common patterns
                "catch", "try", "finally", "throw", "Exception", "Error", "Result",
                "List", "Map", "Set", "String", "Int", "Long", "Boolean", "Float",
                "Unit", "Any", "Nothing", "Pair", "Triple", "lambda", "callback",
                "interface", "abstract", "open", "final", "static", "this", "super",
                // XML/Gradle
                "android", "xmlns", "layout", "constraint", "linear", "relative",
                "implementation", "dependencies", "plugins", "apply", "buildscript",
                // Symbols
                "=", "->", "=>", "!!", "?.", "?:", "::", ".", ",", ";", "(", ")",
                "{", "}", "[", "]", "<", ">", "@", "#", "//", "/*", "*/",
            ).distinct().take(VOCAB_SIZE)
        }
    }

    // ── Public API ─────────────────────────────────────────────────────────────

    /**
     * Index all files in the project at [rootUri] for a given [sessionId].
     * Existing embeddings for this session are replaced.
     */
    suspend fun indexProject(rootUri: Uri, sessionId: String) = withContext(Dispatchers.IO) {
        embeddingDao.deleteForSession(sessionId)

        val rootNode = indexer.indexProject(rootUri) ?: return@withContext

        // Collect all non-directory files
        val allPaths = mutableListOf<String>()
        fun flatten(node: com.quonx.ide.engine.indexer.FileNode) {
            if (node.isDirectory) node.children.forEach { flatten(it) }
            else if (isIndexable(node.name)) allPaths.add(node.path)
        }
        flatten(rootNode)

        coroutineScope {
            allPaths.chunked(12).forEach { batch ->
                val jobs = batch.mapIndexed { _, path ->
                    async {
                        val content = indexer.readFileContent(rootUri, path) ?: return@async
                        val chunks  = chunkText(content)
                        val entities = chunks.mapIndexed { chunkIdx, chunk ->
                            val vector = embed(chunk)
                            VectorEmbeddingEntity(
                                sessionId  = sessionId,
                                filePath   = path,
                                chunkIndex = chunkIdx,
                                chunkText  = chunk,
                                embeddingCsv = vectorToCsv(vector),
                            )
                        }
                        embeddingDao.insertAll(entities)
                    }
                }
                jobs.awaitAll()
            }
        }
    }

    /**
     * Retrieve the top-K most relevant code chunks for [query] in [sessionId].
     * Returns a formatted context string ready for injection into a prompt.
     */
    suspend fun retrieve(query: String, sessionId: String, k: Int = TOP_K): String =
        withContext(Dispatchers.IO) {
            val allEmbeddings = embeddingDao.getForSession(sessionId)
            if (allEmbeddings.isEmpty()) return@withContext ""

            val queryVector = embed(query)
            val ranked = allEmbeddings
                .map { entity ->
                    val vec = csvToVector(entity.embeddingCsv)
                    entity to cosineSimilarity(queryVector, vec)
                }
                .filter { (_, score) -> score > 0.05f }
                .sortedByDescending { (_, score) -> score }
                .take(k)

            if (ranked.isEmpty()) return@withContext ""

            buildString {
                appendLine("## RAG Context (${ranked.size} relevant chunks)")
                ranked.forEachIndexed { i, (entity, score) ->
                    appendLine()
                    appendLine("### [${i + 1}] ${entity.filePath} (chunk ${entity.chunkIndex}, score=%.2f)".format(score))
                    appendLine("```")
                    appendLine(entity.chunkText.trim())
                    appendLine("```")
                }
            }
        }

    /**
     * Retrieve relevant chunks for [query] and ask the AI to summarise them
     * into a targeted context for a specific [task].
     */
    suspend fun retrieveAndSummarise(
        query: String,
        task: String,
        sessionId: String,
    ): String = withContext(Dispatchers.IO) {
        val rawContext = retrieve(query, sessionId)
        if (rawContext.isBlank()) return@withContext ""

        val prompt = """
            |Given the following code context retrieved from the codebase,
            |extract only the information relevant to the task below.
            |Be concise — output 3-10 sentences maximum.
            |
            |Task: $task
            |
            |$rawContext
        """.trimMargin()

        runCatching { router.routeTask(prompt, TaskComplexity.SIMPLE) }
            .getOrDefault(rawContext)
    }

    // ── Embedding (TF-IDF inspired) ────────────────────────────────────────────

    /**
     * Compute a sparse TF-like embedding vector over [CODE_VOCAB].
     * Each dimension = normalised count of that token in [text].
     */
    private fun embed(text: String): FloatArray {
        val lower  = text.lowercase()
        val vector = FloatArray(VOCAB_SIZE)
        var total  = 0f

        CODE_VOCAB.forEachIndexed { i, token ->
            val count = countOccurrences(lower, token).toFloat()
            vector[i] = count
            total     += count
        }

        // L1 normalise
        if (total > 0f) {
            for (i in vector.indices) vector[i] /= total
        }
        return vector
    }

    private fun countOccurrences(text: String, token: String): Int {
        if (token.isBlank()) return 0
        var count  = 0
        var idx    = 0
        while (true) {
            idx = text.indexOf(token, idx)
            if (idx == -1) break
            count++
            idx += token.length
        }
        return count
    }

    // ── Similarity ────────────────────────────────────────────────────────────

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return 0f
        var dot  = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            dot   += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom == 0f) 0f else dot / denom
    }

    // ── Chunking ──────────────────────────────────────────────────────────────

    private fun chunkText(text: String): List<String> {
        val lines  = text.lines()
        val chunks = mutableListOf<String>()
        var start  = 0
        while (start < lines.size) {
            val end   = minOf(start + CHUNK_LINES, lines.size)
            val chunk = lines.subList(start, end).joinToString("\n")
            if (chunk.isNotBlank()) chunks.add(chunk)
            start += CHUNK_LINES - CHUNK_OVERLAP
            if (start < 0) break
        }
        return chunks
    }

    // ── Serialisation ─────────────────────────────────────────────────────────

    private fun vectorToCsv(v: FloatArray): String =
        v.joinToString(",") { "%.5f".format(it) }

    private fun csvToVector(csv: String): FloatArray =
        csv.split(',').map { it.trim().toFloatOrNull() ?: 0f }.toFloatArray()

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun isIndexable(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("kt", "kts", "java", "py", "js", "ts", "tsx", "xml",
            "gradle", "json", "yaml", "yml", "md", "txt", "sh", "cpp", "c", "h")
    }
}
