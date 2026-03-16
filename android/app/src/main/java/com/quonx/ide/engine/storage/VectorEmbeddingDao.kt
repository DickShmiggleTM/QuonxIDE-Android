package com.quonx.ide.engine.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface VectorEmbeddingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(embedding: VectorEmbeddingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(embeddings: List<VectorEmbeddingEntity>)

    @Query("SELECT * FROM vector_embeddings WHERE sessionId = :sessionId")
    suspend fun getForSession(sessionId: String): List<VectorEmbeddingEntity>

    @Query("SELECT * FROM vector_embeddings WHERE filePath = :filePath AND sessionId = :sessionId")
    suspend fun getForFile(sessionId: String, filePath: String): List<VectorEmbeddingEntity>

    @Query("DELETE FROM vector_embeddings WHERE sessionId = :sessionId")
    suspend fun deleteForSession(sessionId: String)
}
