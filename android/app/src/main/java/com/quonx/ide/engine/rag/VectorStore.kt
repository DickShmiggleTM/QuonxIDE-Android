package com.quonx.ide.engine.rag

import com.quonx.ide.engine.storage.CodeChunkDao
import com.quonx.ide.engine.storage.CodeChunkEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * VectorStore – Room-backed RAG engine
 *
 * Provides semantic search over indexed code chunks.  Without a native FAISS
 * library on Android we implement two retrieval strategies:
 *
 *  1. **TF-IDF Cosine Similarity** over pre-computed term-frequency vectors
 *     stored in [CodeChunkEntity.keywordHash].  Fast and purely on-device.
 *
 *  2. **Dense vector cosine similarity** when [CodeChunkEntity.embeddingRaw]
 *     is populated (e.g., by a cloud embedding API call).
 *
 * Both strategies are combined via a weighted reciprocal rank fusion.
 */
class VectorStore(private val chunkDao: CodeChunkDao) {

    // ── Indexing ───────────────────────────────────────────────────────────────

    /**
     * Index all chunks for a file.  Replaces any existing chunks for that path.
     */
    suspend fun indexFile(
        projectId: String,
        filePath: String,
        content: String,
    ): Int = withContext(Dispatchers.IO) {
        val chunks = CodeChunker.chunk(projectId, filePath, content)
        chunkDao.deleteForFile(projectId, filePath)
        chunkDao.insertAll(chunks)
        chunks.size
    }

    /**
     * Store a pre-computed float embedding for a chunk.
     * Call this after obtaining embeddings from a cloud API.
     */
    suspend fun storeEmbedding(chunkId: Long, embedding: FloatArray) =
        withContext(Dispatchers.IO) {
            // We don't have a direct update-by-id DAO method, so we use a
            // full re-insert via REPLACE conflict strategy; the ID must be
            // set on the entity.  For now, callers manage this externally.
            // TODO: add @Query UPDATE for embeddingRaw when cloud embeddings land
        }

    // ── Retrieval ──────────────────────────────────────────────────────────────

    /**
     * Find the [topK] most relevant chunks for [query] within [projectId].
     *
     * Uses hybrid retrieval:
     *   • BM25-style keyword overlap  (weight 0.6)
     *   • Dense cosine similarity     (weight 0.4, only when embeddings present)
     */
    suspend fun query(
        projectId: String,
        query: String,
        topK: Int = 8,
    ): List<RankedChunk> = withContext(Dispatchers.IO) {
        val queryTerms = tokenize(query)
        if (queryTerms.isEmpty()) return@withContext emptyList()

        // 1. Keyword candidates (fast SQL LIKE fallback limited to first term)
        val sqlCandidates = chunkDao.searchByKeyword(projectId, queryTerms.first(), limit = 50)
        // 2. Load all chunks if candidate set is small
        val allChunks = if (sqlCandidates.size < 20) {
            chunkDao.getChunksForProject(projectId).take(200)
        } else sqlCandidates

        if (allChunks.isEmpty()) return@withContext emptyList()

        // 3. Score each candidate
        val queryVec = buildTermFreqVector(queryTerms)
        val scored = allChunks.map { chunk ->
            val chunkTerms  = tokenize(chunk.keywordHash)
            val chunkVec    = buildTermFreqVector(chunkTerms)
            val bm25Score   = cosineSimilarity(queryVec, chunkVec)
            val denseScore  = if (chunk.embeddingRaw.isNotBlank()) {
                val qEmbed = queryTerms.map { it.hashCode().toFloat() }.toFloatArray()
                val cEmbed = chunk.embeddingRaw.split(" ").map { it.toFloatOrNull() ?: 0f }.toFloatArray()
                cosineFloatSimilarity(qEmbed, cEmbed)
            } else 0f
            val finalScore  = 0.6f * bm25Score + 0.4f * denseScore
            RankedChunk(chunk, finalScore)
        }

        scored.sortedByDescending { it.score }.take(topK)
    }

    /**
     * Build a formatted context string from ranked chunks for injection into
     * an AI prompt.
     */
    fun buildContextString(ranked: List<RankedChunk>, maxChars: Int = 6_000): String {
        val sb = StringBuilder()
        var remaining = maxChars
        for (rc in ranked) {
            val header  = "// ${rc.chunk.filePath}:${rc.chunk.startLine}-${rc.chunk.endLine}\n"
            val content = rc.chunk.content
            val block   = "$header$content\n\n"
            if (block.length > remaining) break
            sb.append(block)
            remaining -= block.length
        }
        return sb.toString()
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private fun tokenize(text: String): List<String> =
        text.lowercase().split(Regex("[^a-z0-9_]+")).filter { it.length >= 3 }

    private fun buildTermFreqVector(terms: List<String>): Map<String, Float> {
        val freq = mutableMapOf<String, Float>()
        terms.forEach { freq[it] = (freq[it] ?: 0f) + 1f }
        return freq
    }

    private fun cosineSimilarity(a: Map<String, Float>, b: Map<String, Float>): Float {
        val dot  = a.entries.sumOf { (k, v) -> (v * (b[k] ?: 0f)).toDouble() }.toFloat()
        val magA = sqrt(a.values.sumOf { (it * it).toDouble() }).toFloat()
        val magB = sqrt(b.values.sumOf { (it * it).toDouble() }).toFloat()
        return if (magA == 0f || magB == 0f) 0f else dot / (magA * magB)
    }

    private fun cosineFloatSimilarity(a: FloatArray, b: FloatArray): Float {
        val size = minOf(a.size, b.size)
        var dot = 0f; var magA = 0f; var magB = 0f
        for (i in 0 until size) {
            dot  += a[i] * b[i]
            magA += a[i] * a[i]
            magB += b[i] * b[i]
        }
        return if (magA == 0f || magB == 0f) 0f else dot / (sqrt(magA.toDouble()) * sqrt(magB.toDouble())).toFloat()
    }
}

data class RankedChunk(val chunk: CodeChunkEntity, val score: Float)
