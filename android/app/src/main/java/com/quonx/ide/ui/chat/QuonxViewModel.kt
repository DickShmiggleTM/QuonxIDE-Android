package com.quonx.ide.ui.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.quonx.ide.engine.agents.CoderAgent
import com.quonx.ide.engine.agents.IndexerAgent
import com.quonx.ide.engine.agents.InspectorAgent
import com.quonx.ide.engine.agents.PlanAction
import com.quonx.ide.engine.agents.PlannerAgent
import com.quonx.ide.engine.apk.ApkEntry
import com.quonx.ide.engine.apk.ApkLabEngine
import com.quonx.ide.engine.apk.ApkModification
import com.quonx.ide.engine.apk.ApkSigner
import com.quonx.ide.engine.bridge.InferenceRouter
import com.quonx.ide.engine.context.RollingContextBuffer
import com.quonx.ide.engine.file.FileDiff
import com.quonx.ide.engine.file.FileManagementEngine
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.indexer.FileNode
import com.quonx.ide.engine.patch.PatchResult
import com.quonx.ide.engine.project.ProjectManager
import com.quonx.ide.engine.router.ModelProviderType
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.RoutingStrategy
import com.quonx.ide.engine.router.TaskComplexity
import com.quonx.ide.engine.storage.MessageDao
import com.quonx.ide.engine.storage.MessageEntity
import com.quonx.ide.engine.storage.ProjectEntity
import com.quonx.ide.ui.chat.components.AgentPhase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class MessageStatus { PENDING, APPROVED, REJECTED, NONE }

data class Message(
    val id: String               = UUID.randomUUID().toString(),
    val text: String,
    val isUser: Boolean,
    val diff: String?            = null,
    val fileDiffs: List<FileDiff>? = null,
    val status: MessageStatus    = MessageStatus.NONE,
    val timestamp: Long          = System.currentTimeMillis(),
    val agentPhase: String       = "",
)

class QuonxViewModel(
    /** Legacy router kept for backward compatibility; InferenceRouter is preferred. */
    private val router: MultiAgentRouter,
    private val inferenceRouter: InferenceRouter,
    private val fileEngine: FileManagementEngine,
    private val indexer: CodebaseIndexer,
    private val messageDao: MessageDao,
    private val projectManager: ProjectManager,
    private val apkLabEngine: ApkLabEngine,
    private val apkSigner: ApkSigner,
    private val inspectorAgent: InspectorAgent,
    private val appContext: Context,
) : ViewModel() {

    private val gson    = Gson()
    private val planner = PlannerAgent(inferenceRouter)
    private val coder   = CoderAgent(inferenceRouter)
    private val ctxBuf  = RollingContextBuffer()

    // ── Observable state ──────────────────────────────────────────────────────

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    private val _projectRootUri = MutableStateFlow<Uri?>(null)
    val projectRootUri: StateFlow<Uri?> = _projectRootUri.asStateFlow()

    private val _projectTree = MutableStateFlow<FileNode?>(null)
    val projectTree: StateFlow<FileNode?> = _projectTree.asStateFlow()

    private val _agentPhase = MutableStateFlow(AgentPhase.IDLE)
    val agentPhase: StateFlow<AgentPhase> = _agentPhase.asStateFlow()

    private val _streamBuffer = MutableStateFlow("")
    val streamBuffer: StateFlow<String> = _streamBuffer.asStateFlow()

    private val _settings = MutableStateFlow(QuonxSettings())
    val settings: StateFlow<QuonxSettings> = _settings.asStateFlow()

    // ── APK Lab state ─────────────────────────────────────────────────────────

    private val _openApkUri = MutableStateFlow<Uri?>(null)
    val openApkUri: StateFlow<Uri?> = _openApkUri.asStateFlow()

    private val _apkEntries = MutableStateFlow<List<ApkEntry>>(emptyList())
    val apkEntries: StateFlow<List<ApkEntry>> = _apkEntries.asStateFlow()

    private val _activeApkEntry = MutableStateFlow<Pair<String, String>?>(null)
    val activeApkEntry: StateFlow<Pair<String, String>?> = _activeApkEntry.asStateFlow()

    private val _apkStatus = MutableStateFlow("")
    val apkStatus: StateFlow<String> = _apkStatus.asStateFlow()

    // ── Project management state ──────────────────────────────────────────────

    val allProjects: StateFlow<List<ProjectEntity>> = projectManager.observeProjects()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // ── Init ──────────────────────────────────────────────────────────────────

    init {
        viewModelScope.launch {
            messageDao.getAllMessages().collect { entities ->
                val type = object : TypeToken<List<FileDiff>>() {}.type
                _messages.value = entities.map { it.toMessage(gson, type) }
            }
        }
    }

    // ── Project management ────────────────────────────────────────────────────

    fun setProjectRoot(uri: Uri) {
        _projectRootUri.value = uri
        viewModelScope.launch {
            val rootNode = indexer.indexProject(uri)
            _projectTree.value = rootNode
            rootNode?.let {
                val tree = indexer.getTreeStructure(it)
                ctxBuf.updateDirectoryTree(tree)
            }
        }
    }

    fun addProject(uri: Uri, name: String) {
        viewModelScope.launch {
            val entity = projectManager.addProject(uri, name)
            switchProject(entity.id)
        }
    }

    fun switchProject(id: String) {
        viewModelScope.launch {
            val entity = projectManager.getProject(id) ?: return@launch
            projectManager.touchProject(id)
            val uri = Uri.parse(entity.rootUri)
            setProjectRoot(uri)
        }
    }

    fun deleteProject(entity: ProjectEntity) {
        viewModelScope.launch {
            projectManager.removeProject(entity)
            if (_projectRootUri.value?.toString() == entity.rootUri) {
                _projectRootUri.value = null
                _projectTree.value    = null
            }
        }
    }

    // ── Core pipeline ─────────────────────────────────────────────────────────

    fun processQuonx(userPrompt: String) {
        viewModelScope.launch {
            _isProcessing.value = true
            _streamBuffer.value = ""

            addMessage(Message(text = userPrompt, isUser = true))

            try {
                // Shell shortcut
                if (userPrompt.startsWith("!") || userPrompt.startsWith("shell:")) {
                    val cmd    = userPrompt.removePrefix("!").removePrefix("shell:").trim()
                    val result = inferenceRouter.routeTask(cmd, TaskComplexity.SHELL_COMMAND)
                    addMessage(Message(text = "```\n$result\n```", isUser = false))
                    return@launch
                }

                val rootUri = _projectRootUri.value

                // ── Phase 1: Planner ──────────────────────────────────────────
                _agentPhase.value = AgentPhase.PLANNING
                val projectContext = buildProjectContext(rootUri)
                val planText  = planner.plan(userPrompt, projectContext)
                val planSteps = planner.parsePlan(planText)

                addMessage(
                    Message(
                        text       = "**Architex Plan**\n\n$planText",
                        isUser     = false,
                        agentPhase = "PLANNING",
                    )
                )

                // Handle EXPLAIN-only responses
                if (planSteps.all { it.action == PlanAction.EXPLAIN }) {
                    val explanation = inferenceRouter.routeTask(userPrompt, TaskComplexity.SIMPLE)
                    addMessage(Message(text = explanation, isUser = false))
                    return@launch
                }

                // ── Phase 2: Indexer ──────────────────────────────────────────
                _agentPhase.value = AgentPhase.INDEXING
                val indexAgent   = IndexerAgent(appContext, indexer, inferenceRouter)
                val indexContext = if (rootUri != null) {
                    indexAgent.buildContext(rootUri, planSteps)
                } else ""

                val fullContext = ctxBuf.buildContext(
                    messages = _messages.value,
                    summary  = indexContext,
                )

                // ── Phase 3: Coder (streaming) ────────────────────────────────
                _agentPhase.value = AgentPhase.CODING
                val rawOutput = buildString {
                    coder.implementStream(
                        plan       = planText,
                        context    = fullContext,
                        userPrompt = userPrompt,
                    ) { chunk ->
                        append(chunk)
                        _streamBuffer.update { it + chunk }
                    }
                }

                _streamBuffer.value = ""

                // ── Phase 4: Parse & present diffs ────────────────────────────
                val parsed = coder.parseOutput(rawOutput)

                val hasEdits   = parsed.fileDiffs.isNotEmpty()
                val hasPatches = parsed.filePatches.isNotEmpty()
                val hasShell   = parsed.shellCommands.isNotEmpty()

                if (!hasEdits && !hasPatches && !hasShell) {
                    addMessage(Message(text = rawOutput.ifBlank { "No output from coder agent." }, isUser = false))
                } else {
                    if (hasEdits) {
                        addMessage(
                            Message(
                                text      = "Coder generated ${parsed.fileDiffs.size} file change(s). Review below:",
                                isUser    = false,
                                fileDiffs = parsed.fileDiffs,
                                status    = MessageStatus.PENDING,
                            )
                        )
                    }
                    if (hasPatches) {
                        // Auto-apply patches (they are surgical, low-risk)
                        _agentPhase.value = AgentPhase.APPLYING
                        val patchResults = mutableListOf<String>()
                        if (rootUri != null) {
                            parsed.filePatches.forEach { patch ->
                                val result = fileEngine.applyPatch(rootUri, patch)
                                when (result) {
                                    is PatchResult.Success -> patchResults.add("Patched ${patch.path} (${result.count} ops)")
                                    is PatchResult.Partial -> patchResults.add("Partially patched ${patch.path} (${result.ok} ok, ${result.failedIdx.size} failed)")
                                    is PatchResult.Failure -> patchResults.add("Failed to patch ${patch.path}: ${result.reason}")
                                }
                            }
                        }
                        addMessage(Message(
                            text   = patchResults.joinToString("\n") { "✓ $it" },
                            isUser = false,
                            status = MessageStatus.APPROVED,
                        ))
                    }
                    parsed.shellCommands.forEach { cmd ->
                        _agentPhase.value = AgentPhase.APPLYING
                        val result = inferenceRouter.routeTask(cmd, TaskComplexity.SHELL_COMMAND)
                        addMessage(Message(text = "```shell\n$ $cmd\n$result\n```", isUser = false))
                    }
                }

            } catch (e: Exception) {
                addMessage(Message(text = "Error: ${e.message}", isUser = false))
                _agentPhase.value = AgentPhase.ERROR
            } finally {
                _isProcessing.value = false
                _agentPhase.value   = AgentPhase.IDLE
            }
        }
    }

    // ── Diff application ──────────────────────────────────────────────────────

    fun applyChanges(messageId: String) {
        val rootUri = _projectRootUri.value ?: run {
            viewModelScope.launch {
                addMessage(Message(text = "No project folder open. Tap the folder icon to select one.", isUser = false))
            }
            return
        }
        val message = _messages.value.find { it.id == messageId } ?: return
        val diffs   = message.fileDiffs ?: return

        viewModelScope.launch {
            _agentPhase.value = AgentPhase.APPLYING
            try {
                diffs.forEach { fileEngine.applyDiff(rootUri, it) }
                updateMessageStatus(messageId, MessageStatus.APPROVED)
                addMessage(Message(text = "${diffs.size} file(s) written successfully.", isUser = false))

                // Re-index
                val rootNode = indexer.indexProject(rootUri)
                _projectTree.value = rootNode
                rootNode?.let { ctxBuf.updateDirectoryTree(indexer.getTreeStructure(it)) }

                // ── Phase 5: Inspector (background) ───────────────────────────
                launch {
                    val fileContents = diffs.associate { diff ->
                        diff.path to (fileEngine.readFile(rootUri, diff.path) ?: diff.content)
                    }
                    val inspection = inspectorAgent.inspect(fileContents)
                    if (inspection.score < 80 || inspection.warnings.isNotEmpty()) {
                        val report = buildString {
                            appendLine("**Inspector Report** (score: ${inspection.score}/100)")
                            if (inspection.warnings.isNotEmpty()) {
                                appendLine("\n**Warnings:**")
                                inspection.warnings.forEach { appendLine("• $it") }
                            }
                            if (inspection.suggestions.isNotEmpty()) {
                                appendLine("\n**Suggestions:**")
                                inspection.suggestions.forEach { appendLine("• $it") }
                            }
                        }
                        addMessage(Message(text = report.trim(), isUser = false, agentPhase = "INSPECTING"))
                    }
                }
            } catch (e: Exception) {
                addMessage(Message(text = "Apply error: ${e.message}", isUser = false))
            } finally {
                _agentPhase.value = AgentPhase.IDLE
            }
        }
    }

    fun rejectChanges(messageId: String) {
        updateMessageStatus(messageId, MessageStatus.REJECTED)
    }

    // ── APK Lab methods ───────────────────────────────────────────────────────

    fun openApk(uri: Uri) {
        _openApkUri.value  = uri
        _apkEntries.value  = emptyList()
        _activeApkEntry.value = null
        _apkStatus.value   = "Loading APK entries…"
        viewModelScope.launch {
            try {
                val entries = apkLabEngine.listEntries(uri)
                _apkEntries.value = entries
                _apkStatus.value  = "${entries.size} entries in ${uri.lastPathSegment}"
            } catch (e: Exception) {
                _apkStatus.value = "Error loading APK: ${e.message}"
            }
        }
    }

    fun loadApkEntry(path: String) {
        val uri = _openApkUri.value ?: return
        _apkStatus.value = "Reading $path…"
        viewModelScope.launch {
            val content = apkLabEngine.readEntry(uri, path) ?: "(entry not found)"
            _activeApkEntry.value = path to content
            _apkStatus.value = ""
        }
    }

    fun closeApkEntry() {
        _activeApkEntry.value = null
    }

    fun repackageAndSign(modifications: List<ApkModification> = emptyList()) {
        val sourceUri = _openApkUri.value ?: return
        _apkStatus.value = "Repackaging APK…"
        _isProcessing.value = true
        viewModelScope.launch {
            try {
                val unsignedUri = createCacheUri("quonx_unsigned.apk")
                val signedUri   = createCacheUri("quonx_signed.apk")

                apkLabEngine.repackage(sourceUri, unsignedUri, modifications)
                    .getOrThrow()

                _apkStatus.value = "Signing APK…"
                apkSigner.signApk(unsignedUri, signedUri).getOrThrow()

                _apkStatus.value = "APK signed successfully → quonx_signed.apk"
                addMessage(Message(
                    text   = "APK repackaged and debug-signed. Tap Install to sideload.",
                    isUser = false,
                ))
            } catch (e: Exception) {
                _apkStatus.value = "APK operation failed: ${e.message}"
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun getSignedApkShareUri(): Uri? {
        val signedFile = java.io.File(appContext.cacheDir, "quonx_signed.apk")
        return if (signedFile.exists()) apkSigner.getShareableUri(
            Uri.fromFile(signedFile)
        ) else null
    }

    // ── Settings management ───────────────────────────────────────────────────

    fun saveApiKey(provider: ModelProviderType, key: String) {
        _settings.update { s ->
            when (provider) {
                ModelProviderType.OPENROUTER -> s.copy(openRouterKey = key)
                ModelProviderType.GEMINI     -> s.copy(geminiKey = key)
                ModelProviderType.MISTRAL    -> s.copy(mistralKey = key)
                ModelProviderType.COHERE     -> s.copy(cohereKey = key)
                else                         -> s
            }
        }
    }

    fun updateRoutingStrategy(strategy: RoutingStrategy) {
        _settings.update { it.copy(routingStrategy = strategy) }
        router.strategy          = strategy
        inferenceRouter.strategy = strategy
    }

    fun updateOllamaUrl(url: String)           { _settings.update { it.copy(ollamaUrl = url) } }
    fun updateOllamaModel(model: String)       { _settings.update { it.copy(ollamaModel = model) } }
    fun updateLlamaModelPath(path: String)     { _settings.update { it.copy(llamaModelPath = path) } }
    fun updateRollingContext(enabled: Boolean) { _settings.update { it.copy(rollingContextEnabled = enabled) } }
    fun updateIncludeTree(enabled: Boolean)    { _settings.update { it.copy(includeTreeInContext = enabled) } }

    fun clearHistory() {
        viewModelScope.launch {
            messageDao.clearAll()
            _messages.value = emptyList()
            ctxBuf.clear()
        }
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private suspend fun addMessage(message: Message) {
        _messages.update { it + message }
        messageDao.insertMessage(message.toEntity(gson))
    }

    private fun updateMessageStatus(id: String, status: MessageStatus) {
        viewModelScope.launch {
            _messages.update { list ->
                list.map { msg ->
                    if (msg.id == id) {
                        val updated = msg.copy(status = status)
                        messageDao.updateMessage(updated.toEntity(gson))
                        updated
                    } else msg
                }
            }
        }
    }

    private suspend fun buildProjectContext(rootUri: Uri?): String {
        if (rootUri == null) return "(no project open)"
        val rootNode = indexer.indexProject(rootUri) ?: return "(could not index project)"
        return indexer.getTreeStructure(rootNode)
    }

    private fun createCacheUri(filename: String): Uri {
        val file = java.io.File(appContext.cacheDir, filename)
        if (!file.exists()) file.createNewFile()
        return Uri.fromFile(file)
    }

    // ── Entity conversion ─────────────────────────────────────────────────────

    private fun Message.toEntity(gson: Gson) = MessageEntity(
        id            = id,
        sessionId     = "default",
        text          = text,
        isUser        = isUser,
        diff          = diff,
        fileDiffsJson = fileDiffs?.let { gson.toJson(it) },
        status        = status.name,
        timestamp     = timestamp,
    )

    private fun MessageEntity.toMessage(gson: Gson, type: java.lang.reflect.Type): Message =
        Message(
            id        = id,
            text      = text,
            isUser    = isUser,
            diff      = diff,
            fileDiffs = fileDiffsJson?.let { gson.fromJson(it, type) },
            status    = MessageStatus.valueOf(status),
            timestamp = timestamp,
        )
}
