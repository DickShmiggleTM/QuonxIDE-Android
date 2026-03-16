package com.quonx.ide.engine.storage

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String = "default",
    val text: String,
    val isUser: Boolean,
    val diff: String?,
    val fileDiffsJson: String?,
    val status: String,
    val timestamp: Long,
)
