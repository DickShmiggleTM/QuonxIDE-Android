package com.quonx.ide.engine.project

import android.net.Uri
import com.quonx.ide.engine.storage.ProjectEntity

/**
 * In-memory state for a single open project workspace.
 * Held by [ProjectManager] and referenced by the ViewModel.
 */
data class ProjectContext(
    val entity: ProjectEntity,
    val rootUri: Uri,
    /** Flat map of relative path → last-known content (lazy-loaded) */
    val fileCache: MutableMap<String, String> = mutableMapOf(),
    /** Active agent session ID for this project */
    var activeSessionId: String = "default_${entity.id}",
    /** Timestamp of last full re-index */
    var lastIndexedAt: Long = 0L,
) {
    val id: String   get() = entity.id
    val name: String get() = entity.name
}
