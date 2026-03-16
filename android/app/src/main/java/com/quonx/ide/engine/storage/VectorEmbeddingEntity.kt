package com.quonx.ide.engine.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Stores a localised vector embedding for a code chunk.
 * Embeddings are computed lazily and used for RAG-style retrieval
 * to find the most relevant file snippets for a given prompt.
 *
 * The embedding is stored as a comma-separated float string.
 * A proper vector index (e.g. FAISS) can replace this in a future release.
 */
@Entity(tableName = "vector_embeddings")
data class VectorEmbeddingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val filePath: String,
    val chunkIndex: Int,
    val chunkText: String,
    /** Comma-separated float values representing the embedding vector. */
    val embeddingCsv: String,
    val createdAt: Long = System.currentTimeMillis(),
)
