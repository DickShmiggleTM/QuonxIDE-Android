package com.quonx.ide.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quonx.ide.engine.agents.InspectorAgent
import com.quonx.ide.engine.apk.ApkLabEngine
import com.quonx.ide.engine.apk.ApkSigner
import com.quonx.ide.engine.bridge.InferenceRouter
import com.quonx.ide.engine.bridge.TermuxSocketBridge
import com.quonx.ide.engine.file.FileManagementEngine
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.indexer.TreeSitterEngine
import com.quonx.ide.engine.project.ProjectManager
import com.quonx.ide.engine.router.CloudModelProviderImpl
import com.quonx.ide.engine.router.LocalModelProviderImpl
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.shell.TermuxEngine
import com.quonx.ide.engine.storage.QuonxDatabase
import com.quonx.ide.ui.chat.QuonxChatScreen
import com.quonx.ide.ui.chat.QuonxViewModel
import com.quonx.ide.ui.theme.QuonxIDETheme

class MainActivity : ComponentActivity() {

    private lateinit var quonxViewModel: QuonxViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ── Core dependencies ─────────────────────────────────────────────────
        val cloudProvider    = CloudModelProviderImpl()
        val localProvider    = LocalModelProviderImpl()
        val termuxEngine     = TermuxEngine(this)

        // Legacy router (still used by InspectorAgent for AI review calls)
        val legacyRouter     = MultiAgentRouter(cloudProvider, localProvider, termuxEngine)

        // ── Module 1: InferenceRouter (hot-swappable local/cloud) ─────────────
        val socketBridge     = TermuxSocketBridge(port = 8080)
        val inferenceRouter  = InferenceRouter(
            cloudProvider  = cloudProvider,
            localProvider  = localProvider,
            socketBridge   = socketBridge,
            termuxEngine   = termuxEngine,
        )

        // ── Core engines ──────────────────────────────────────────────────────
        val fileEngine       = FileManagementEngine(this)
        val indexer          = CodebaseIndexer(this)
        val treeSitter       = TreeSitterEngine()

        // ── Module 2: Project Manager ─────────────────────────────────────────
        val database         = QuonxDatabase.getDatabase(this)
        val projectManager   = ProjectManager(database.projectDao())

        // ── Module 3: APK Lab ─────────────────────────────────────────────────
        val apkLabEngine     = ApkLabEngine(applicationContext)
        val apkSigner        = ApkSigner(applicationContext)

        // ── Inspector Agent ───────────────────────────────────────────────────
        val inspectorAgent   = InspectorAgent(treeSitter, legacyRouter)

        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return QuonxViewModel(
                    router          = legacyRouter,
                    inferenceRouter = inferenceRouter,
                    fileEngine      = fileEngine,
                    indexer         = indexer,
                    messageDao      = database.messageDao(),
                    projectManager  = projectManager,
                    apkLabEngine    = apkLabEngine,
                    apkSigner       = apkSigner,
                    inspectorAgent  = inspectorAgent,
                    appContext       = applicationContext,
                ) as T
            }
        }

        setContent {
            QuonxIDETheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color    = androidx.compose.ui.graphics.Color.Transparent,
                ) {
                    quonxViewModel = viewModel(factory = factory)
                    QuonxChatScreen(quonxViewModel)
                }
            }
        }

        // Handle launch intent (e.g. from external tools via QUONX action)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == "com.quonx.ide.action.QUONX") {
            val prompt = intent.getStringExtra("prompt") ?: return
            if (::quonxViewModel.isInitialized) {
                quonxViewModel.processQuonx(prompt)
            }
        }
    }
}
