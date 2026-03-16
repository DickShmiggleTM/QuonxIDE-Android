package com.quonx.ide.engine.project

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.quonx.ide.engine.context.RollingContextBuffer
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.indexer.FileNode
import com.quonx.ide.engine.router.ModelProviderType
import com.quonx.ide.engine.storage.ProjectDao
import com.quonx.ide.engine.storage.ProjectEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * ProjectManager  –  Module 2: The Project Engine
 *
 * Manages the full lifecycle of multiple workspace projects:
 *
 *  • Persists project metadata (URI, name, last-active, token usage) in Room.
 *  • Maintains a dedicated [RollingContextBuffer] per project so the agent
 *    never cross-contaminates context from one project into another.
 *  • Keeps the active project's file tree indexed in memory and refreshes it
 *    after every applied diff.
 *  • Provides a hot-swappable [activeProject] StateFlow so the UI reacts
 *    immediately when the user switches workspaces.
 *
 * Architecture:
 *   ProjectManager
 *     ├── ProjectDao           – Room persistence
 *     ├── CodebaseIndexer      – SAF recursive directory walker
 *     ├── Map<id, ProjectContext> – per-project in-memory state
 *     └── _activeProject       – currently focused workspace
 */
class ProjectManager(
    private val context: Context,
    private val projectDao: ProjectDao,
    private val indexer: CodebaseIndexer,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ── Per-project runtime state ──────────────────────────────────────────────

    private val projectContexts = mutableMapOf<String, ProjectContext>()

    // ── Observable state ───────────────────────────────────────────────────────

    private val _activeProject = MutableStateFlow<ProjectContext?>(null)
    val activeProject: StateFlow<ProjectContext?> = _activeProject.asStateFlow()

    private val _activeTree = MutableStateFlow<FileNode?>(null)
    val activeTree: StateFlow<FileNode?> = _activeTree.asStateFlow()

    // ── Room flow (all projects, always up-to-date) ────────────────────────────

    val allProjects: Flow<List<ProjectEntity>> = projectDao.getAllProjects()

    // ── Project CRUD ───────────────────────────────────────────────────────────

    /**
     * Register a new project from a SAF URI obtained via ACTION_OPEN_DOCUMENT_TREE.
     * The URI permission must already be persisted by the caller via
     * [contentResolver.takePersistableUriPermission].
     *
     * @return the new project's [ProjectEntity.id].
     */
    suspend fun addProject(uri: Uri, name: String? = null): String =
        withContext(Dispatchers.IO) {
            val id          = UUID.randomUUID().toString()
            val displayName = name ?: deriveName(uri)
            val entity      = ProjectEntity(id = id, name = displayName, uri = uri.toString())
            projectDao.insertProject(entity)
            ensureContext(entity)
            id
        }

    /**
     * Rename an existing project.
     */
    suspend fun renameProject(id: String, newName: String) = withContext(Dispatchers.IO) {
        val entity = projectDao.getProjectById(id) ?: return@withContext
        projectDao.updateProject(entity.copy(name = newName))
    }

    /**
     * Remove a project (does NOT delete files on disk).
     */
    suspend fun removeProject(id: String) = withContext(Dispatchers.IO) {
        projectDao.deleteProject(id)
        projectContexts.remove(id)
        if (_activeProject.value?.entity?.id == id) {
            _activeProject.value = null
            _activeTree.value = null
        }
    }

    // ── Project activation ─────────────────────────────────────────────────────

    /**
     * Switch the active workspace.  Re-indexes the file tree and warms the
     * context buffer with the directory structure.
     */
    suspend fun activateProject(id: String) = withContext(Dispatchers.IO) {
        val entity  = projectDao.getProjectById(id) ?: return@withContext
        val ctx     = ensureContext(entity)
        _activeProject.value = ctx
        projectDao.touchProject(id)
        refreshTree(ctx)
    }

    // ── Tree indexing ──────────────────────────────────────────────────────────

    /**
     * Re-index the active project's file tree (call after applying a diff).
     */
    suspend fun refreshActiveTree() = withContext(Dispatchers.IO) {
        _activeProject.value?.let { refreshTree(it) }
    }

    private suspend fun refreshTree(ctx: ProjectContext) {
        val uri  = Uri.parse(ctx.entity.uri)
        val root = indexer.indexProject(uri)
        ctx.fileTree = root
        _activeTree.value = root
        root?.let {
            ctx.contextBuffer.updateDirectoryTree(indexer.getTreeStructure(it))
        }
    }

    // ── Context access ─────────────────────────────────────────────────────────

    /** Get the [RollingContextBuffer] for a specific project. */
    fun contextFor(id: String): RollingContextBuffer? = projectContexts[id]?.contextBuffer

    /** Get the active project's context buffer. */
    val activeContextBuffer: RollingContextBuffer?
        get() = _activeProject.value?.contextBuffer

    // ── Provider override management ───────────────────────────────────────────

    /**
     * Store a per-project cloud provider preference override.
     */
    suspend fun setProviderOverride(id: String, provider: ModelProviderType) =
        withContext(Dispatchers.IO) {
            val entity = projectDao.getProjectById(id) ?: return@withContext
            projectDao.updateProject(entity.copy(providerOverride = provider.name))
            projectContexts[id]?.providerOverride = provider
        }

    /**
     * Record token usage for a project (e.g. after each API call).
     */
    suspend fun recordTokenUsage(id: String, tokens: Long) = withContext(Dispatchers.IO) {
        projectDao.addTokens(id, tokens)
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private suspend fun ensureContext(entity: ProjectEntity): ProjectContext =
        projectContexts.getOrPut(entity.id) {
            ProjectContext(
                entity          = entity,
                contextBuffer   = RollingContextBuffer(),
                providerOverride = entity.providerOverride
                    ?.let { runCatching { ModelProviderType.valueOf(it) }.getOrNull() },
            )
        }.also { it.entity = entity }

    private fun deriveName(uri: Uri): String {
        return try {
            DocumentFile.fromTreeUri(context, uri)?.name
                ?: uri.lastPathSegment?.substringAfterLast('/')
                ?: "Project ${System.currentTimeMillis()}"
        } catch (_: Exception) {
            "Project"
        }
    }
}

// ── Per-project runtime context ────────────────────────────────────────────────

data class ProjectContext(
    var entity: ProjectEntity,
    val contextBuffer: RollingContextBuffer,
    var fileTree: FileNode? = null,
    var providerOverride: ModelProviderType? = null,
) {
    val id: String   get() = entity.id
    val name: String get() = entity.name
    val uri: Uri     get() = Uri.parse(entity.uri)
}
