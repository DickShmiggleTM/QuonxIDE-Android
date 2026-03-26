package com.quonx.ide.engine.patch

/**
 * A single search-and-replace operation within a file.
 * [search] is the exact (whitespace-normalized) block to find.
 * [replace] is what it gets replaced with.
 */
data class PatchOperation(
    val search: String,
    val replace: String,
)

/**
 * A set of patch operations targeting a single file path.
 */
data class FilePatch(
    val path: String,
    val ops: List<PatchOperation>,
)

/**
 * Result of applying patches to file content.
 */
sealed class PatchResult {
    /** All patches applied successfully. [patched] is the final content. */
    data class Success(val patched: String, val count: Int) : PatchResult()

    /** Some patches applied, some did not. [failedIdx] lists the 0-based op indices that failed. */
    data class Partial(val patched: String, val ok: Int, val failedIdx: List<Int>) : PatchResult()

    /** No patches could be applied (e.g. file content missing). */
    data class Failure(val reason: String) : PatchResult()
}
