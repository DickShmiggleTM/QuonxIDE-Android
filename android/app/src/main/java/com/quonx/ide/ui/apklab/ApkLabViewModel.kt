package com.quonx.ide.ui.apklab

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quonx.ide.engine.apk.ApkKeystore
import com.quonx.ide.engine.apk.ApkLabEngine
import com.quonx.ide.engine.apk.ApkRepackResult
import com.quonx.ide.engine.apk.ApkWorkspace
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.TaskComplexity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ApkLabState(
    val workspace: ApkWorkspace? = null,
    val log: List<String> = emptyList(),
    val isProcessing: Boolean = false,
    val result: ApkRepackResult? = null,
    val error: String? = null,
    val pendingPatch: PendingPatch? = null,
)

data class PendingPatch(
    val entryPath: String,
    val originalText: String,
    val proposedText: String,
)

class ApkLabViewModel(
    private val apkLab: ApkLabEngine,
    private val router: MultiAgentRouter,
    private val appContext: Context,
) : ViewModel() {

    private val _state = MutableStateFlow(ApkLabState())
    val state: StateFlow<ApkLabState> = _state.asStateFlow()

    // ── APK operations ─────────────────────────────────────────────────────────

    fun loadApk(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(isProcessing = true, error = null, log = emptyList()) }
            runCatching {
                log("Unpacking APK from ${uri.lastPathSegment}…")
                val workspace = apkLab.unpack(uri)
                log("Extracted ${workspace.entries.size} entries")
                workspace.entries.keys.sorted().forEach { log("  $it") }
                _state.update { it.copy(workspace = workspace, isProcessing = false) }
            }.onFailure { e ->
                _state.update { it.copy(isProcessing = false, error = e.message) }
            }
        }
    }

    /**
     * Ask the AI agent to propose a patch for [entryPath] given a [userRequest].
     */
    fun aiPatchEntry(entryPath: String, userRequest: String) {
        val ws = _state.value.workspace ?: run { error("No APK loaded"); return }
        viewModelScope.launch {
            _state.update { it.copy(isProcessing = true, error = null) }
            runCatching {
                val originalText = ws.readText(entryPath)
                    ?: error("Entry $entryPath is binary or missing")
                log("Asking agent to patch $entryPath…")
                val prompt = """
                    |You are an Android APK modification expert.
                    |The following is the content of '$entryPath' from an APK:
                    |
                    |```
                    |$originalText
                    |```
                    |
                    |User request: $userRequest
                    |
                    |Reply with ONLY the complete modified file content, no explanation.
                """.trimMargin()

                val proposed = router.routeTask(prompt, TaskComplexity.ARCHITECTURAL)
                _state.update {
                    it.copy(
                        isProcessing = false,
                        pendingPatch = PendingPatch(
                            entryPath    = entryPath,
                            originalText = originalText,
                            proposedText = proposed,
                        ),
                    )
                }
            }.onFailure { e ->
                _state.update { it.copy(isProcessing = false, error = e.message) }
            }
        }
    }

    /** Apply the pending AI-proposed patch. */
    fun applyPendingPatch() {
        val ws    = _state.value.workspace ?: return
        val patch = _state.value.pendingPatch ?: return
        apkLab.patchEntry(ws, patch.entryPath, patch.proposedText.toByteArray(Charsets.UTF_8))
        log("Applied patch to ${patch.entryPath}")
        _state.update { it.copy(pendingPatch = null) }
    }

    /** Reject the pending AI-proposed patch. */
    fun rejectPendingPatch() {
        _state.update { it.copy(pendingPatch = null) }
        log("Patch rejected by user")
    }

    /** Apply a manual search-and-replace patch to a text entry. */
    fun manualPatchXml(entryPath: String, search: String, replace: String) {
        val ws = _state.value.workspace ?: return
        runCatching {
            apkLab.patchXmlText(ws, entryPath, search to replace)
            log("Patched $entryPath: replaced '${search.take(40)}'")
        }.onFailure { log("Patch error: ${it.message}") }
    }

    /** Delete an entry from the workspace. */
    fun deleteEntry(entryPath: String) {
        val ws = _state.value.workspace ?: return
        apkLab.deleteEntry(ws, entryPath)
        log("Deleted entry: $entryPath")
    }

    /** Repack and sign the APK, writing to [outputUri]. */
    fun repackApk(outputUri: Uri, keystore: ApkKeystore? = null) {
        val ws = _state.value.workspace ?: run { error("No APK loaded"); return }
        viewModelScope.launch {
            _state.update { it.copy(isProcessing = true, error = null) }
            runCatching {
                log("Repacking and signing APK…")
                val result = apkLab.repack(ws, outputUri, keystore)
                log("Done! Patched: ${result.patchedPaths.joinToString()}")
                log("Signed with: ${result.signedWith}")
                _state.update { it.copy(isProcessing = false, result = result) }
            }.onFailure { e ->
                _state.update { it.copy(isProcessing = false, error = e.message) }
                log("Repack error: ${e.message}")
            }
        }
    }

    /** Clean up scratch files for the current workspace. */
    fun cleanup() {
        _state.value.workspace?.cleanup()
        _state.update { ApkLabState() }
        log("Workspace cleared")
    }

    private fun log(msg: String) {
        _state.update { it.copy(log = it.log + msg) }
    }
}
