package com.quonx.ide.engine.apk

/**
 * Represents one entry inside an APK (ZIP) archive.
 */
data class ApkEntry(
    val path: String,
    val size: Long,
    val compressedSize: Long,
    val isDirectory: Boolean,
) {
    /** Broad category inferred from the entry path for UI grouping / icons. */
    val category: ApkEntryCategory
        get() = when {
            path == "AndroidManifest.xml"               -> ApkEntryCategory.MANIFEST
            path.endsWith(".dex")                       -> ApkEntryCategory.DEX
            path.startsWith("res/")                     -> ApkEntryCategory.RESOURCE
            path.startsWith("assets/")                  -> ApkEntryCategory.ASSET
            path.startsWith("lib/")                     -> ApkEntryCategory.NATIVE_LIB
            path.startsWith("META-INF/")                -> ApkEntryCategory.SIGNATURE
            path.endsWith(".xml")                       -> ApkEntryCategory.XML
            else                                        -> ApkEntryCategory.OTHER
        }

    /** True if the entry content can be read as UTF-8 text. */
    val isTextReadable: Boolean
        get() = category in setOf(
            ApkEntryCategory.MANIFEST,
            ApkEntryCategory.XML,
            ApkEntryCategory.ASSET,
            ApkEntryCategory.SIGNATURE,
        ) || path.endsWith(".txt") || path.endsWith(".json") || path.endsWith(".smali")
}

enum class ApkEntryCategory {
    MANIFEST, DEX, RESOURCE, ASSET, NATIVE_LIB, SIGNATURE, XML, OTHER
}

/**
 * A requested text modification to a single APK entry.
 */
data class ApkModification(
    /** Entry path inside the APK, e.g. "AndroidManifest.xml" */
    val entryPath: String,
    /** New UTF-8 text content that replaces the original. */
    val newContent: String,
)

enum class ApkSigningStatus { UNSIGNED, DEBUG_SIGNED, ERROR }
