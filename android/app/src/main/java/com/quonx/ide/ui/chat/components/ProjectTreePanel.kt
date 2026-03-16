package com.quonx.ide.ui.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.engine.indexer.FileNode
import com.quonx.ide.ui.theme.QuonxBackground
import com.quonx.ide.ui.theme.QuonxPrimary
import com.quonx.ide.ui.theme.QuonxSurface

/**
 * Slide-in project file tree panel.
 * Renders the indexed [FileNode] tree as a collapsible list.
 */
@Composable
fun ProjectTreePanel(
    rootNode: FileNode?,
    modifier: Modifier = Modifier,
    onFileClick: (FileNode) -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(260.dp)
            .background(QuonxSurface)
            .padding(vertical = 8.dp),
    ) {
        Text(
            text     = "Project Files",
            style    = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
            color    = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        if (rootNode == null) {
            Text(
                text     = "No project open",
                style    = MaterialTheme.typography.bodySmall,
                color    = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        } else {
            LazyColumn {
                item {
                    FileNodeRow(
                        node       = rootNode,
                        depth      = 0,
                        onFileClick = onFileClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun FileNodeRow(
    node: FileNode,
    depth: Int,
    onFileClick: (FileNode) -> Unit,
) {
    var expanded by remember { mutableStateOf(depth == 0) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (node.isDirectory) expanded = !expanded
                else onFileClick(node)
            }
            .padding(
                start  = (16 + depth * 12).dp,
                end    = 16.dp,
                top    = 3.dp,
                bottom = 3.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (node.isDirectory) {
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                contentDescription = null,
                tint     = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                modifier = Modifier.size(14.dp),
            )
            Icon(
                imageVector = if (expanded) Icons.Default.FolderOpen else Icons.Default.Folder,
                contentDescription = null,
                tint     = QuonxPrimary.copy(alpha = 0.8f),
                modifier = Modifier.size(14.dp),
            )
        } else {
            Spacer(Modifier.width(14.dp))
            Icon(
                imageVector = Icons.Default.InsertDriveFile,
                contentDescription = null,
                tint     = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                modifier = Modifier.size(14.dp),
            )
        }

        Text(
            text     = node.name,
            style    = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize   = 11.sp,
            ),
            color    = if (node.isDirectory)
                MaterialTheme.colorScheme.onSurface
            else
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }

    if (node.isDirectory && expanded) {
        node.children.forEach { child ->
            FileNodeRow(
                node        = child,
                depth       = depth + 1,
                onFileClick = onFileClick,
            )
        }
    }
}
