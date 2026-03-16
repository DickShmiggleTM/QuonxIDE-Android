package com.quonx.ide.engine.indexer

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * CodebaseIndexer
 *
 * Uses Android's Storage Access Framework DocumentFile API to recursively
 * traverse the workspace tree granted via ACTION_OPEN_DOCUMENT_TREE.
 * Builds an in-memory [FileNode] tree and provides utilities for:
 *  - Directory-tree text representation (for context windows)
 *  - Targeted file content reads
 *  - Symbol extraction via [TreeSitterEngine]
 */
class CodebaseIndexer(private val context: Context) {

    private val treeSitter = TreeSitterEngine()

    /** Recursively index the project starting at [rootUri]. */
    suspend fun indexProject(rootUri: Uri): FileNode? = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: return@withContext null
        buildNode(root, "")
    }

    private fun buildNode(doc: DocumentFile, relativePath: String): FileNode {
        val name = doc.name ?: "unknown"
        val path = if (relativePath.isEmpty()) name else "$relativePath/$name"

        return if (doc.isDirectory) {
            val children = doc.listFiles()
                .filter { shouldIndex(it.name ?: "") }
                .sortedWith(compareBy({ !it.isDirectory }, { it.name }))
                .map { buildNode(it, path) }
            FileNode(name = name, path = path, isDirectory = true, children = children)
        } else {
            FileNode(name = name, path = path, isDirectory = false)
        }
    }

    /** Generate an ASCII tree string suitable for a context window. */
    fun getTreeStructure(node: FileNode, indent: String = "", isLast: Boolean = true): String {
        val connector = if (isLast) "└── " else "├── "
        val sb = StringBuilder()
        sb.appendLine("$indent$connector${node.name}")
        if (node.isDirectory) {
            val childIndent = indent + if (isLast) "    " else "│   "
            node.children.forEachIndexed { i, child ->
                sb.append(getTreeStructure(child, childIndent, i == node.children.lastIndex))
            }
        }
        return sb.toString()
    }

    /**
     * Read the raw content of a file at [relativePath] within the SAF tree at [rootUri].
     * Returns null if the file cannot be found or read.
     */
    suspend fun readFileContent(rootUri: Uri, relativePath: String): String? =
        withContext(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(context, rootUri) ?: return@withContext null
            val file = findDocumentFile(root, relativePath.split("/").filter { it.isNotEmpty() })
                ?: return@withContext null
            if (!file.isFile) return@withContext null
            try {
                context.contentResolver.openInputStream(file.uri)?.use { stream ->
                    stream.bufferedReader().readText()
                }
            } catch (e: Exception) {
                null
            }
        }

    /** Find a DocumentFile by navigating a path segment list. */
    private fun findDocumentFile(root: DocumentFile, segments: List<String>): DocumentFile? {
        var current: DocumentFile = root
        for (segment in segments) {
            current = current.findFile(segment) ?: return null
        }
        return current
    }

    /**
     * Extract symbols (functions, classes, etc.) from [content] for [language].
     * Delegates to [TreeSitterEngine] for syntax-aware parsing.
     */
    fun extractSymbols(content: String, language: String): List<CodeSymbol> =
        treeSitter.parseSymbols(content, language)

    /**
     * Files / directories to skip during indexing.
     */
    private fun shouldIndex(name: String): Boolean {
        val ignored = setOf(
            ".git", ".gradle", "build", "__pycache__", "node_modules",
            ".idea", ".DS_Store", "*.class", "*.apk", "*.aar",
        )
        return ignored.none { name == it || name.endsWith(it.removePrefix("*")) }
    }
}

// ── Data Models ────────────────────────────────────────────────────────────────

data class FileNode(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val children: List<FileNode> = emptyList(),
)

data class CodeSymbol(
    val name: String,
    val type: String,  // "class", "function", "property", etc.
    val startLine: Int,
    val endLine: Int,
)
