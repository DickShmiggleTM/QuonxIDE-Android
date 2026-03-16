package com.quonx.ide.engine.file

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.OutputStreamWriter

/**
 * Quonx File Engine
 * Manages SAF permissions, recursive indexing, and autonomous file modification.
 */
class FileManagementEngine(val contextRef: Context) {
    private val context get() = contextRef

    /**
     * Executes a parsed diff on the local file system.
     * Supports CREATE, UPDATE, DELETE operations via XML/JSON blocks.
     */
    fun applyDiff(rootUri: Uri, diff: FileDiff) {
        val rootDoc = DocumentFile.fromTreeUri(context, rootUri) ?: return
        
        when (diff.operation) {
            Operation.CREATE -> createFile(rootDoc, diff.path, diff.content)
            Operation.UPDATE -> updateFile(rootDoc, diff.path, diff.content)
            Operation.DELETE -> deleteFile(rootDoc, diff.path)
        }
    }

    private fun createFile(root: DocumentFile, path: String, content: String) {
        val segments = path.split("/")
        var currentDir = root
        
        // Traverse/Create directories
        for (i in 0 until segments.size - 1) {
            val dirName = segments[i]
            currentDir = currentDir.findFile(dirName) ?: currentDir.createDirectory(dirName)!!
        }
        
        // Create file
        val fileName = segments.last()
        val file = currentDir.createFile("text/plain", fileName) ?: return
        writeFileContent(file, content)
    }

    private fun updateFile(root: DocumentFile, path: String, content: String) {
        val file = findFileByPath(root, path)
        if (file == null) {
            createFile(root, path, content)
            return
        }
        writeFileContent(file, content)
    }

    private fun deleteFile(root: DocumentFile, path: String) {
        val file = findFileByPath(root, path) ?: return
        file.delete()
    }

    /** Read raw bytes of a file by SAF path segments. Returns null if not found. */
    fun readFile(rootUri: Uri, relativePath: String): String? {
        val root = DocumentFile.fromTreeUri(context, rootUri) ?: return null
        val file = findFileByPath(root, relativePath) ?: return null
        return try {
            context.contentResolver.openInputStream(file.uri)?.use { it.bufferedReader().readText() }
        } catch (e: Exception) {
            null
        }
    }

    private fun findFileByPath(root: DocumentFile, path: String): DocumentFile? {
        var current: DocumentFile? = root
        path.split("/").forEach { segment ->
            current = current?.findFile(segment)
        }
        return current
    }

    private fun writeFileContent(file: DocumentFile, content: String) {
        context.contentResolver.openOutputStream(file.uri)?.use { outputStream ->
            OutputStreamWriter(outputStream).use { writer ->
                writer.write(content)
            }
        }
    }
}

enum class Operation { CREATE, UPDATE, DELETE }
data class FileDiff(val operation: Operation, val path: String, val content: String)
