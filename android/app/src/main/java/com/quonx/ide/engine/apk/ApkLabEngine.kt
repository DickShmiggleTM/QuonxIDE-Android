package com.quonx.ide.engine.apk

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * ApkLabEngine
 *
 * APKs are valid ZIP archives.  This engine uses the standard
 * [java.util.zip] API (built into Android's SDK – no external deps needed)
 * to:
 *   • List all entries in an APK
 *   • Read text-based entries (manifests, XMLs, smali, assets)
 *   • Repackage an APK with modified entries
 *   • Extract the full APK to a SAF directory tree
 *
 * Note: Binary resource XMLs (compiled res/*.xml) are stored in a binary
 * format by aapt2.  Reading them as UTF-8 will yield garbled output.
 * Only the root AndroidManifest.xml, assets, and META-INF files are
 * reliably text-readable without additional tooling.
 */
class ApkLabEngine(private val context: Context) {

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Returns every entry in the APK at [apkUri], ordered by path.
     */
    suspend fun listEntries(apkUri: Uri): List<ApkEntry> = withContext(Dispatchers.IO) {
        val entries = mutableListOf<ApkEntry>()
        openZip(apkUri) { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries.add(
                    ApkEntry(
                        path           = entry.name,
                        size           = entry.size,
                        compressedSize = entry.compressedSize,
                        isDirectory    = entry.isDirectory,
                    )
                )
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        entries.sortedBy { it.path }
    }

    /**
     * Read [entryPath] inside [apkUri] as a UTF-8 string.
     * Returns null if the entry does not exist or cannot be decoded.
     */
    suspend fun readEntry(apkUri: Uri, entryPath: String): String? =
        withContext(Dispatchers.IO) {
            var result: String? = null
            openZip(apkUri) { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name == entryPath) {
                        result = try {
                            zip.readBytes().toString(Charsets.UTF_8)
                        } catch (e: Exception) {
                            "(binary content – not text-readable)\n\nEntry: ${entry.name}\nSize: ${entry.size} bytes"
                        }
                        break
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            result
        }

    /**
     * Repackage [sourceUri] to [outputUri], replacing the entries specified
     * in [modifications] with their new UTF-8 content.
     *
     * Algorithm:
     *   1. Buffer all entries from the source ZIP into memory
     *   2. For modified entries, substitute the new content bytes
     *   3. Write a new ZIP to [outputUri]
     *
     * Returns [Result.success] on completion or [Result.failure] with the
     * underlying exception.
     */
    suspend fun repackage(
        sourceUri: Uri,
        outputUri: Uri,
        modifications: List<ApkModification>,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val modMap = modifications.associateBy { it.entryPath }

            // 1. Read all entries from source
            data class BufferedEntry(val zipEntry: ZipEntry, val data: ByteArray)
            val buffered = mutableListOf<BufferedEntry>()

            openZip(sourceUri) { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val data = if (modMap.containsKey(entry.name)) {
                        // Replace with new content
                        modMap[entry.name]!!.newContent.toByteArray(Charsets.UTF_8)
                    } else {
                        zip.readBytes()
                    }
                    // Create a fresh ZipEntry (some fields like compressed size must be reset)
                    buffered.add(BufferedEntry(ZipEntry(entry.name), data))
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }

            // 2. Write to output
            context.contentResolver.openOutputStream(outputUri)?.use { out ->
                ZipOutputStream(out.buffered()).use { zos ->
                    for (item in buffered) {
                        zos.putNextEntry(item.zipEntry)
                        zos.write(item.data)
                        zos.closeEntry()
                    }
                }
            } ?: error("Cannot open output stream for $outputUri")
        }
    }

    /**
     * Extract every entry from [apkUri] to files inside [destDirUri] (SAF tree).
     * Returns the number of entries extracted, or a failure.
     */
    suspend fun extractAll(apkUri: Uri, destDirUri: Uri): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                var count = 0
                val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(
                    context, destDirUri
                ) ?: error("Cannot access destination directory")

                openZip(apkUri) { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val segments = entry.name.split("/")
                            var dir = root
                            for (i in 0 until segments.size - 1) {
                                dir = dir.findFile(segments[i])
                                    ?: dir.createDirectory(segments[i])!!
                            }
                            val fileName = segments.last()
                            val file = dir.createFile("application/octet-stream", fileName)
                            file?.let {
                                context.contentResolver.openOutputStream(it.uri)?.use { os ->
                                    zip.copyTo(os)
                                }
                            }
                            count++
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
                count
            }
        }

    // ── Private helpers ───────────────────────────────────────────────────────

    private inline fun openZip(uri: Uri, block: (ZipInputStream) -> Unit) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                block(zip)
            }
        }
    }

    /** Read all bytes from the current ZipInputStream entry (does not close entry). */
    private fun ZipInputStream.readBytes(): ByteArray {
        val buf = ByteArrayOutputStream()
        val tmp = ByteArray(8192)
        var n: Int
        while (read(tmp).also { n = it } != -1) buf.write(tmp, 0, n)
        return buf.toByteArray()
    }
}
