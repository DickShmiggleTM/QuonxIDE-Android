package com.quonx.ide.engine.project

import android.net.Uri
import com.quonx.ide.engine.storage.ProjectDao
import com.quonx.ide.engine.storage.ProjectEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * ProjectManager
 *
 * Manages multiple Quonx workspaces.  Each workspace is backed by a SAF tree
 * URI and stored as a [ProjectEntity] in the Room database.
 *
 * The ViewModel observes [observeProjects] as a Flow and reacts to changes.
 */
class ProjectManager(private val dao: ProjectDao) {

    /** Live list of all projects, most-recently-active first. */
    fun observeProjects(): Flow<List<ProjectEntity>> = dao.getAllProjects()

    /** Register a new workspace.  Returns the persisted entity. */
    suspend fun addProject(uri: Uri, name: String): ProjectEntity {
        val entity = ProjectEntity(
            id           = UUID.randomUUID().toString(),
            name         = name.ifBlank { uri.lastPathSegment ?: "Untitled Project" },
            rootUri      = uri.toString(),
            lastActiveAt = System.currentTimeMillis(),
        )
        dao.upsert(entity)
        return entity
    }

    /** Remove a workspace (does not delete files on disk). */
    suspend fun removeProject(entity: ProjectEntity) {
        dao.delete(entity)
    }

    /** Look up a project by id. */
    suspend fun getProject(id: String): ProjectEntity? = dao.getById(id)

    /** Update the lastActiveAt timestamp so the project bubbles to the top of the list. */
    suspend fun touchProject(id: String) {
        dao.touch(id, System.currentTimeMillis())
    }

    /** Rename a project. */
    suspend fun renameProject(id: String, newName: String) {
        val existing = dao.getById(id) ?: return
        dao.upsert(existing.copy(name = newName))
    }
}
