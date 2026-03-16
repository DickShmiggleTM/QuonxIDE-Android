package com.quonx.ide.ui.project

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
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Divider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.engine.storage.ProjectEntity
import com.quonx.ide.ui.theme.QuonxPrimary
import com.quonx.ide.ui.theme.QuonxSurface
import com.quonx.ide.ui.theme.QuonxSurfaceVariant
import com.quonx.ide.ui.theme.QuonxTertiary

/**
 * Project Switcher drawer panel.
 * Shows all persisted projects with open/switch/delete actions.
 */
@Composable
fun ProjectSwitcherPanel(
    projects: List<ProjectEntity>,
    activeProjectId: String?,
    onOpenProject: () -> Unit,
    onSwitchProject: (String) -> Unit,
    onDeleteProject: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(QuonxSurface)
            .padding(vertical = 8.dp),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text  = "Projects",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = QuonxPrimary,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick  = onOpenProject,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "Open new project",
                    tint     = QuonxPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Divider(color = MaterialTheme.colorScheme.outline.copy(0.2f))
        Spacer(Modifier.height(4.dp))

        if (projects.isEmpty()) {
            Text(
                text     = "No projects yet.\nTap + to open a folder.",
                style    = MaterialTheme.typography.bodySmall,
                color    = MaterialTheme.colorScheme.onSurface.copy(0.4f),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        } else {
            LazyColumn {
                items(projects, key = { it.id }) { project ->
                    ProjectRow(
                        project        = project,
                        isActive       = project.id == activeProjectId,
                        onSwitch       = { onSwitchProject(project.id) },
                        onDelete       = { onDeleteProject(project.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProjectRow(
    project: ProjectEntity,
    isActive: Boolean,
    onSwitch: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSwitch)
            .background(if (isActive) QuonxSurfaceVariant else QuonxSurface)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Default.FolderOpen,
            contentDescription = null,
            tint     = if (isActive) QuonxPrimary else MaterialTheme.colorScheme.onSurface.copy(0.5f),
            modifier = Modifier.size(16.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text  = project.name,
                style = MaterialTheme.typography.bodySmall,
                color = if (isActive) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurface.copy(0.8f),
                maxLines = 1,
            )
            if (project.isIndexed) {
                Text(
                    text  = "${project.chunkCount} chunks indexed",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = QuonxTertiary.copy(alpha = 0.7f),
                )
            }
        }
        if (isActive) {
            Icon(
                Icons.Default.Circle,
                contentDescription = null,
                tint     = QuonxTertiary,
                modifier = Modifier.size(6.dp),
            )
        }
        IconButton(
            onClick  = onDelete,
            modifier = Modifier.size(24.dp),
        ) {
            Icon(
                Icons.Default.Delete,
                contentDescription = "Delete project",
                tint     = MaterialTheme.colorScheme.error.copy(0.5f),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}
