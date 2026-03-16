package com.quonx.ide.engine.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Persisted project workspace record.
 * Each entry maps to a SAF URI tree root granted by the user.
 */
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val rootUri: String,
    val language: String = "kotlin",
    val description: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = System.currentTimeMillis(),
    /** JSON serialised Map<String,String> of project-scoped settings */
    val settingsJson: String? = null,
    val chunkCount: Int = 0,
    val isIndexed: Boolean = false,
)
