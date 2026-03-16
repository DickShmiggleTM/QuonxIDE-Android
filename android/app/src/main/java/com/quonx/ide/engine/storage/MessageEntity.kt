package com.quonx.ide.engine.storage

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.quonx.ide.ui.chat.MessageStatus

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val id: String,
    val text: String,
    val isUser: Boolean,
    val diff: String?,
    val fileDiffsJson: String?, // Storing List<FileDiff> as JSON string
    val status: String, // String representation of MessageStatus
    val timestamp: Long
)
