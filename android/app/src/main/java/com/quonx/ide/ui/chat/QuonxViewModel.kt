package com.quonx.ide.ui.chat

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.quonx.ide.engine.file.FileDiff
import com.quonx.ide.engine.file.FileManagementEngine
import com.quonx.ide.engine.file.Operation
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.TaskComplexity
import com.quonx.ide.engine.storage.MessageDao
import com.quonx.ide.engine.storage.MessageEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.*

enum class MessageStatus { PENDING, APPROVED, REJECTED, NONE }

data class Message(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val isUser: Boolean,
    val diff: String? = null,
    val fileDiffs: List<FileDiff>? = null,
    val status: MessageStatus = MessageStatus.NONE,
    val timestamp: Long = System.currentTimeMillis()
)

class QuonxViewModel(
    private val router: MultiAgentRouter,
    private val fileEngine: FileManagementEngine,
    private val indexer: CodebaseIndexer,
    private val messageDao: MessageDao
) : ViewModel() {

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing

    private val _projectRootUri = MutableStateFlow<Uri?>(null)
    val projectRootUri: StateFlow<Uri?> = _projectRootUri

    init {
        viewModelScope.launch {
            messageDao.getAllMessages().collect { entities ->
                val gson = Gson()
                val type = object : TypeToken<List<FileDiff>>() {}.type
                _messages.value = entities.map { entity ->
                    Message(
                        id = entity.id,
                        text = entity.text,
                        isUser = entity.isUser,
                        diff = entity.diff,
                        fileDiffs = entity.fileDiffsJson?.let { gson.fromJson(it, type) },
                        status = MessageStatus.valueOf(entity.status),
                        timestamp = entity.timestamp
                    )
                }
            }
        }
    }

    fun setProjectRoot(uri: Uri) {
        _projectRootUri.value = uri
    }

    private suspend fun addMessage(message: Message) {
        // Add to local state
        _messages.value += message
        
        // Persist to Room Database
        val gson = Gson()
        val entity = MessageEntity(
            id = message.id,
            text = message.text,
            isUser = message.isUser,
            diff = message.diff,
            fileDiffsJson = message.fileDiffs?.let { gson.toJson(it) },
            status = message.status.name,
            timestamp = message.timestamp
        )
        messageDao.insertMessage(entity)
    }

    fun processQuonx(quonx: String) {
        viewModelScope.launch {
            _isProcessing.value = true
            
            // 1. Add user message
            addMessage(Message(text = quonx, isUser = true))

            try {
                // Check if it's a direct shell command
                if (quonx.startsWith("!") || quonx.startsWith("shell:")) {
                    val command = if (quonx.startsWith("!")) quonx.substring(1) else quonx.substring(6)
                    val shellResult = router.routeTask(command.trim(), TaskComplexity.SHELL_COMMAND)
                    addMessage(Message(text = "Shell: $shellResult", isUser = false))
                    return@launch
                }

                // 2. Planner Agent: Conceptualize changes
                val plan = router.routeTask("Plan for: $quonx", TaskComplexity.ARCHITECTURAL)
                addMessage(Message(text = "Planner: $plan", isUser = false))

                // 3. Indexer Agent: Retrieve current codebase context
                val contextPrompt = projectRootUri.value?.let { uri ->
                    val rootNode = indexer.indexProject(uri)
                    rootNode?.let {
                        val tree = indexer.getTreeStructure(it)
                        "\n\nCurrent Project Structure:\n$tree"
                    }
                } ?: ""

                // 3.5 Rolling Context Buffer: Get recent chat history
                val recentMessages = _messages.value.takeLast(10).joinToString("\n") { 
                    val role = if (it.isUser) "User" else "AI"
                    "$role: ${it.text}"
                }
                val historyPrompt = if (recentMessages.isNotEmpty()) "\n\nRecent Conversation History:\n$recentMessages" else ""

                // 4. Coder Agent: Generate implementation with context
                val coderPrompt = "Implement the following plan: $plan$contextPrompt$historyPrompt"
                val implementation = router.routeTask(coderPrompt, TaskComplexity.ARCHITECTURAL)
                
                // 5. Check if the implementation suggests a shell command
                if (implementation.contains("RUN_SHELL:")) {
                    val command = implementation.substringAfter("RUN_SHELL:").trim()
                    val shellResult = router.routeTask(command, TaskComplexity.SHELL_COMMAND)
                    addMessage(Message(text = "Shell: $shellResult", isUser = false))
                }

                // 6. Parse diff from implementation (simplified for now)
                val diff = extractDiff(implementation)
                val fileDiffs = parseFileDiffs(diff)
                
                addMessage(Message(
                    text = "Coder: Implementation generated.",
                    isUser = false,
                    diff = diff,
                    fileDiffs = fileDiffs,
                    status = if (fileDiffs != null) MessageStatus.PENDING else MessageStatus.NONE
                ))

            } catch (e: Exception) {
                addMessage(Message(text = "Error: ${e.message}", isUser = false))
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun applyChanges(messageId: String) {
        val rootUri = projectRootUri.value ?: return
        val message = _messages.value.find { it.id == messageId } ?: return
        val diffs = message.fileDiffs ?: return

        viewModelScope.launch {
            try {
                diffs.forEach { fileEngine.applyDiff(rootUri, it) }
                updateMessageStatus(messageId, MessageStatus.APPROVED)
            } catch (e: Exception) {
                addMessage(Message(text = "Error applying changes: ${e.message}", isUser = false))
            }
        }
    }

    fun rejectChanges(messageId: String) {
        updateMessageStatus(messageId, MessageStatus.REJECTED)
    }

    private fun updateMessageStatus(id: String, status: MessageStatus) {
        viewModelScope.launch {
            _messages.value = _messages.value.map {
                if (it.id == id) {
                    val updated = it.copy(status = status)
                    // Update Room Database
                    val gson = Gson()
                    val entity = MessageEntity(
                        id = updated.id,
                        text = updated.text,
                        isUser = updated.isUser,
                        diff = updated.diff,
                        fileDiffsJson = updated.fileDiffs?.let { diffs -> gson.toJson(diffs) },
                        status = updated.status.name,
                        timestamp = updated.timestamp
                    )
                    messageDao.updateMessage(entity)
                    updated
                } else {
                    it
                }
            }
        }
    }

    private fun extractDiff(response: String): String? {
        // Look for <file_edit path="..."> blocks as specified in the architecture
        val regex = Regex("<file_edit\\s+path=\"([^\"]+)\">(.*?)</file_edit>", RegexOption.DOT_MATCHES_ALL)
        val matches = regex.findAll(response)
        
        if (matches.none()) return null
        
        // Return the full response containing the blocks so parseFileDiffs can process them
        return response
    }

    private fun parseFileDiffs(diff: String?): List<FileDiff>? {
        if (diff == null) return null
        
        val fileDiffs = mutableListOf<FileDiff>()
        val regex = Regex("<file_edit\\s+path=\"([^\"]+)\">(.*?)</file_edit>", RegexOption.DOT_MATCHES_ALL)
        val matches = regex.findAll(diff)
        
        for (match in matches) {
            val path = match.groupValues[1]
            val content = match.groupValues[2].trim()
            
            // Default to UPDATE, but if the file doesn't exist, FileManagementEngine should handle it
            // We can infer CREATE if the path is new, but for now, UPDATE handles both if implemented correctly
            fileDiffs.add(FileDiff(Operation.UPDATE, path, content))
        }
        
        if (fileDiffs.isNotEmpty()) return fileDiffs
        
        // Fallback to older JSON or simple formats if needed
        val gson = Gson()
        try {
            val type = object : TypeToken<List<FileDiff>>() {}.type
            val parsedDiffs: List<FileDiff> = gson.fromJson(diff, type)
            if (parsedDiffs.isNotEmpty()) return parsedDiffs
        } catch (e: Exception) {
            // Not a JSON array
        }

        return null
    }
}
