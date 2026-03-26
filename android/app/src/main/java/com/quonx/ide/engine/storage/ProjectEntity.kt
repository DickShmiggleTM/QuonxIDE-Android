package com.quonx.ide.engine.storage

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Persistent record of a Quonx workspace.
 * Each project maps to a single SAF tree URI and has its own provider config.
 */
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    /** String-form of the SAF Uri granted for this workspace. */
    val rootUri: String,
    val lastActiveAt: Long = System.currentTimeMillis(),
    val activeProvider: String = "OPENROUTER",
    val routingStrategy: String = "CLOUD_FIRST",
)
