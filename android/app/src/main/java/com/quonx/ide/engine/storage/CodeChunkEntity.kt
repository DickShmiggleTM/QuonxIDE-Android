package com.quonx.ide.engine.storage

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A single semantic chunk of source code, stored for RAG retrieval.
 *
 * Embedding is stored as a space-separated float string.
 * For pure on-device operation we use a lightweight TF-IDF hash embedding;
 * for higher quality, the embedding can be generated via a cloud API and
 * stored here once.
 */
@Entity(
    tableName  = "code_chunks",
    indices    = [Index("projectId"), Index("filePath")],
)
data class CodeChunkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: String,
    val filePath: String,
    val chunkIndex: Int,
    /** Actual source text of this chunk (max ~512 tokens ≈ 2000 chars) */
    val content: String,
    /** Space-separated float embedding vector */
    val embeddingRaw: String = "",
    /** Pre-computed keyword hash for fast BM25-style retrieval */
    val keywordHash: String = "",
    val startLine: Int = 0,
    val endLine: Int = 0,
    val language: String = "kotlin",
    val updatedAt: Long = System.currentTimeMillis(),
)
