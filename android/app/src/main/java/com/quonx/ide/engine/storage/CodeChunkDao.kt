package com.quonx.ide.engine.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface CodeChunkDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(chunks: List<CodeChunkEntity>)

    @Query("SELECT * FROM code_chunks WHERE projectId = :projectId ORDER BY filePath, chunkIndex")
    suspend fun getChunksForProject(projectId: String): List<CodeChunkEntity>

    @Query("SELECT * FROM code_chunks WHERE projectId = :projectId AND filePath = :filePath ORDER BY chunkIndex")
    suspend fun getChunksForFile(projectId: String, filePath: String): List<CodeChunkEntity>

    /**
     * Keyword search: simple LIKE on content for fallback retrieval
     * when embeddings are not available.
     */
    @Query("""
        SELECT * FROM code_chunks
        WHERE projectId = :projectId AND content LIKE '%' || :keyword || '%'
        LIMIT :limit
    """)
    suspend fun searchByKeyword(projectId: String, keyword: String, limit: Int = 10): List<CodeChunkEntity>

    @Query("DELETE FROM code_chunks WHERE projectId = :projectId")
    suspend fun deleteForProject(projectId: String)

    @Query("DELETE FROM code_chunks WHERE projectId = :projectId AND filePath = :filePath")
    suspend fun deleteForFile(projectId: String, filePath: String)

    @Query("SELECT COUNT(*) FROM code_chunks WHERE projectId = :projectId")
    suspend fun countForProject(projectId: String): Int
}
