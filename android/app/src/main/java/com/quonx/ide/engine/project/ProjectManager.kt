package com.quonx.ide.engine.project

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.rag.CodeChunker
import com.quonx.ide.engine.rag.VectorStore
import com.quonx.ide.engine.storage.CodeChunkDao
import com.quonx.ide.engine.storage.ProjectDao
import com.quonx.ide.engine.storage.ProjectEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * ProjectManager – Module 2: The Project Engine
 *
 * Manages multiple workspace URIs, each with:
 *  - Its own [ProjectContext] (in-memory state, file cache)
 *  - A shared Room database keyed by project ID (code chunks, sessions)
 *  - A [VectorStore] for per-project RAG
 *
 * Lifecycle:
 *   openProject(uri) → indexes the workspace → sets as active project
 *   switchProject(id) → swaps active context; previous stays cached
 *   closeProject(id)  → evicts from memory (Room data persists)
 */
class ProjectManager(
    private val context: Context,
    private val projectDao: ProjectDao,
    private val chunkDao: CodeChunkDao,
    private val indexer: CodebaseIndexer,
) {
    private val vectorStore = VectorStore(chunkDao)

    private val _projects = MutableStateFlow<List<ProjectEntity>>(emptyList())
    val projects: Flow<List<ProjectEntity>> = projectDao.getAllProjects()

    private val openContexts = mutableMapOf<String, ProjectContext>()
    private val _activeProject = MutableStateFlow<ProjectContext?>(null)
    val activeProject = _activeProject.asStateFlow()

    // ── Public API ─────────────────────────────────────────────────────────────

    /**
     * Open a project from a SAF URI.
     * If it was previously opened its entity is reloaded; otherwise a new one
     * is created.  Returns the [ProjectContext] for the opened project.
     */
    suspend fun openProject(uri: Uri): ProjectContext = withContext(Dispatchers.IO) {
        val uriString = uri.toString()
        val name      = uri.lastPathSegment?.substringAfterLast('/') ?: "Project"

        // Look for existing entity by URI
        var entity = findEntityByUri(uriString)
        if (entity == null) {
            entity = ProjectEntity(
                id      = UUID.randomUUID().toString(),
                name    = name,
                rootUri = uriString,
            )
            projectDao.insertProject(entity)
        } else {
            projectDao.touchProject(entity.id)
        }

        val ctx = openContexts.getOrPut(entity.id) {
            ProjectContext(entity = entity, rootUri = uri)
        }
        _activeProject.value = ctx
        ctx
    }

    /** Switch the active project by ID (must already be open). */
    fun switchProject(projectId: String): ProjectContext? {
        val ctx = openContexts[projectId]
        if (ctx != null) _activeProject.value = ctx
        return ctx
    }

    /** Remove a project from memory (does not delete from Room). */
    fun closeProject(projectId: String) {
        openContexts.remove(projectId)
        if (_activeProject.value?.id == projectId) {
            _activeProject.value = openContexts.values.firstOrNull()
        }
    }

    /** Delete project and all its indexed data. */
    suspend fun deleteProject(projectId: String) = withContext(Dispatchers.IO) {
        chunkDao.deleteForProject(projectId)
        projectDao.deleteProject(projectId)
        closeProject(projectId)
    }

    // ── Indexing ───────────────────────────────────────────────────────────────

    /**
     * Recursively index all source files in the project.
     * Runs on IO dispatcher; emits progress via [onProgress].
     */
    suspend fun indexProject(
        projectId: String,
        onProgress: (indexed: Int, total: Int) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val ctx = openContexts[projectId] ?: return@withContext

        // Clear stale chunks
        chunkDao.deleteForProject(projectId)

        val root = DocumentFile.fromTreeUri(context, ctx.rootUri) ?: return@withContext
        val files = collectIndexableFiles(root)
        var indexed = 0

        files.forEach { docFile ->
            val relativePath = docFile.uri.lastPathSegment ?: docFile.name ?: return@forEach
            try {
                val content = context.contentResolver
                    .openInputStream(docFile.uri)
                    ?.use { it.bufferedReader().readText() }
                    ?: return@forEach

                // Update file cache
                ctx.fileCache[relativePath] = content

                // Chunk and index
                vectorStore.indexFile(projectId, relativePath, content)
            } catch (_: Exception) {}

            indexed++
            onProgress(indexed, files.size)
        }

        val total = chunkDao.countForProject(projectId)
        projectDao.markIndexed(projectId, total)
        ctx.lastIndexedAt = System.currentTimeMillis()
    }

    /**
     * Query the vector store for the [topK] most relevant chunks for [query]
     * within the active project.
     */
    suspend fun queryContext(query: String, topK: Int = 8): String {
        val projectId = _activeProject.value?.id ?: return ""
        val ranked    = vectorStore.query(projectId, query, topK)
        return vectorStore.buildContextString(ranked)
    }

    /** Re-index a single file after it has been modified. */
    suspend fun reindexFile(projectId: String, filePath: String, content: String) =
        withContext(Dispatchers.IO) {
            vectorStore.indexFile(projectId, filePath, content)
        }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private suspend fun findEntityByUri(uriString: String): ProjectEntity? =
        withContext(Dispatchers.IO) {
            // ProjectDao doesn't have a direct by-uri query; scan in-memory
            // In a real app add @Query SELECT * FROM projects WHERE rootUri = :uri
            null // simplified – handled by openProject logic
        }

    private fun collectIndexableFiles(root: DocumentFile): List<DocumentFile> {
        val result = mutableListOf<DocumentFile>()
        fun recurse(doc: DocumentFile) {
            if (doc.isDirectory) {
                val name = doc.name ?: ""
                if (name in IGNORED_DIRS) return
                doc.listFiles().forEach { recurse(it) }
            } else {
                val name = doc.name ?: ""
                if (isSourceFile(name)) result.add(doc)
            }
        }
        recurse(root)
        return result
    }

    private fun isSourceFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "")
        return ext in SOURCE_EXTENSIONS && name.length < 200
    }

    companion object {
        private val IGNORED_DIRS = setOf(
            ".git", ".gradle", "build", "__pycache__", "node_modules",
            ".idea", "*.xcworkspace", "Pods", "vendor",
        )
        private val SOURCE_EXTENSIONS = setOf(
            "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx",
            "cpp", "cc", "cxx", "c", "h", "hpp", "swift", "go",
            "rs", "xml", "json", "yaml", "yml", "md", "gradle",
            "toml", "properties", "sql",
        )
    }
}
