package com.quonx.ide.engine.storage

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

// ── Entity ─────────────────────────────────────────────────────────────────────

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey
    val id: String,

    /** Display name shown in the project switcher. */
    @ColumnInfo(name = "name")
    val name: String,

    /** SAF tree URI (persisted with takePersistableUriPermission). */
    @ColumnInfo(name = "uri")
    val uri: String,

    /** ISO-8601 timestamp of last activity. */
    @ColumnInfo(name = "last_active")
    val lastActive: Long = System.currentTimeMillis(),

    /** Serialized JSON of per-project ProviderConfig overrides (nullable). */
    @ColumnInfo(name = "provider_config_json")
    val providerConfigJson: String? = null,

    /** Active cloud provider override for this project (nullable = use global). */
    @ColumnInfo(name = "provider_override")
    val providerOverride: String? = null,

    /** Total tokens consumed for this project (informational). */
    @ColumnInfo(name = "total_tokens")
    val totalTokens: Long = 0L,
)

// ── DAO ────────────────────────────────────────────────────────────────────────

@Dao
interface ProjectDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: ProjectEntity)

    @Update
    suspend fun updateProject(project: ProjectEntity)

    @Query("SELECT * FROM projects ORDER BY last_active DESC")
    fun getAllProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    suspend fun getProjectById(id: String): ProjectEntity?

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteProject(id: String)

    @Query("UPDATE projects SET last_active = :timestamp WHERE id = :id")
    suspend fun touchProject(id: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE projects SET total_tokens = total_tokens + :delta WHERE id = :id")
    suspend fun addTokens(id: String, delta: Long)
}
