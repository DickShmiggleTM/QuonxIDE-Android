package com.quonx.ide.engine.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Represents a single chat / project session.
 * Each session groups a set of [MessageEntity] rows and stores the last-known
 * SAF URI for the project root so it can be re-opened automatically.
 */
@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val projectRootUri: String?,
    val createdAt: Long,
    val updatedAt: Long,
    /** JSON-serialised Map<ModelProviderType, ProviderConfig> */
    val providerConfigJson: String? = null,
    val activeProvider: String = "OPENROUTER",
    val routingStrategy: String = "CLOUD_FIRST",
)
