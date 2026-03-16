package com.quonx.ide.ui.project

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.engine.project.ProjectContext
import com.quonx.ide.engine.project.ProjectManager
import com.quonx.ide.engine.storage.ProjectEntity
import com.quonx.ide.ui.theme.QuonxBackground
import com.quonx.ide.ui.theme.QuonxError
import com.quonx.ide.ui.theme.QuonxOutline
import com.quonx.ide.ui.theme.QuonxPrimary
import com.quonx.ide.ui.theme.QuonxSurface
import com.quonx.ide.ui.theme.QuonxSurfaceVariant
import com.quonx.ide.ui.theme.QuonxTertiary
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ProjectSwitcherSheet
 *
 * A Material3 ModalBottomSheet that lets the user:
 *  - View all persisted projects (sorted by last active)
 *  - Switch the active workspace with a tap
 *  - Add a new project via SAF folder picker
 *  - Delete a project from the list (does NOT delete files)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectSwitcherSheet(
    projectManager: ProjectManager,
    activeProjectId: String?,
    onDismiss: () -> Unit,
    onProjectActivated: (Uri) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope      = rememberCoroutineScope()
    val projects   by projectManager.allProjects.collectAsState(initial = emptyList())

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let { picked ->
            scope.launch {
                val id = projectManager.addProject(picked)
                projectManager.activateProject(id)
                onProjectActivated(picked)
                sheetState.hide()
                onDismiss()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest   = onDismiss,
        sheetState         = sheetState,
        containerColor     = QuonxSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 32.dp),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment     = Alignment.CenterVertically,
            ) {
                Text(
                    "Projects",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = QuonxPrimary,
                )
                IconButton(onClick = { folderPicker.launch(null) }) {
                    Icon(Icons.Default.Add, "Add project", tint = QuonxTertiary)
                }
            }
            Divider(color = QuonxOutline)
            Spacer(Modifier.height(8.dp))

            if (projects.isEmpty()) {
                Text(
                    "No projects yet. Tap + to add a folder.",
                    style    = MaterialTheme.typography.bodyMedium,
                    color    = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(projects, key = { it.id }) { project ->
                        ProjectRow(
                            project    = project,
                            isActive   = project.id == activeProjectId,
                            onClick    = {
                                scope.launch {
                                    projectManager.activateProject(project.id)
                                    onProjectActivated(Uri.parse(project.uri))
                                    sheetState.hide()
                                    onDismiss()
                                }
                            },
                            onDelete   = {
                                scope.launch { projectManager.removeProject(project.id) }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectRow(
    project: ProjectEntity,
    isActive: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val dateStr = remember(project.lastActive) {
        SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault())
            .format(Date(project.lastActive))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (isActive) QuonxPrimary.copy(alpha = 0.08f) else QuonxBackground.copy(alpha = 0f))
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.Default.FolderOpen,
            contentDescription = null,
            tint     = if (isActive) QuonxPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
            modifier = Modifier.size(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                project.name,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (isActive) QuonxPrimary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                dateStr,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
            )
            if (project.totalTokens > 0) {
                Text(
                    "${formatTokens(project.totalTokens)} tokens",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                )
            }
        }
        if (isActive) {
            Text(
                "ACTIVE",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = QuonxTertiary,
            )
            Spacer(Modifier.width(4.dp))
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
            Icon(
                Icons.Default.Delete,
                contentDescription = "Remove project",
                tint     = QuonxError.copy(alpha = 0.5f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private fun formatTokens(tokens: Long): String = when {
    tokens >= 1_000_000 -> "%.1fM".format(tokens / 1_000_000.0)
    tokens >= 1_000     -> "%.1fK".format(tokens / 1_000.0)
    else                -> tokens.toString()
}
