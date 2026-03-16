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
import com.quonx.ide.engine.apk.ApkEngine
import com.quonx.ide.engine.file.FileManagementEngine
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.inference.InferenceRouter
import com.quonx.ide.engine.inference.LocalRestBridge
import com.quonx.ide.engine.inference.TermuxSocketBridge
import com.quonx.ide.engine.project.ProjectManager
import com.quonx.ide.engine.router.CloudModelProviderImpl
import com.quonx.ide.engine.router.LocalModelProviderImpl
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.shell.TermuxEngine
import com.quonx.ide.engine.storage.QuonxDatabase
import com.quonx.ide.ui.chat.QuonxUltraChatScreen
import com.quonx.ide.ui.chat.QuonxUltraViewModel
import com.quonx.ide.ui.terminal.TerminalViewModel
import com.quonx.ide.ui.theme.QuonxIDETheme

class MainActivity : ComponentActivity() {

    private lateinit var ultraViewModel: QuonxUltraViewModel
    private lateinit var terminalViewModel: TerminalViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ── Dependency wiring ──────────────────────────────────────────────────
        val db            = QuonxDatabase.getDatabase(this)
        val cloudProvider = CloudModelProviderImpl()
        val localProvider = LocalModelProviderImpl()
        val termuxEngine  = TermuxEngine(this)
        val router        = MultiAgentRouter(cloudProvider, localProvider, termuxEngine)
        val fileEngine    = FileManagementEngine(this)
        val indexer       = CodebaseIndexer(this)
        val apkEngine     = ApkEngine(this)
        val appContext    = applicationContext

        // InferenceRouter: UDS → REST → Cloud
        val socketBridge  = TermuxSocketBridge()
        val restBridge    = LocalRestBridge()
        val inferenceRouter = InferenceRouter(socketBridge, restBridge, cloudProvider)

        // ProjectManager with shared Room DAOs
        val projectManager = ProjectManager(
            context    = this,
            projectDao = db.projectDao(),
            chunkDao   = db.codeChunkDao(),
            indexer    = indexer,
        )

        val ultraFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(QuonxUltraViewModel::class.java) ->
                    QuonxUltraViewModel(
                        router         = router,
                        inferenceRouter = inferenceRouter,
                        fileEngine     = fileEngine,
                        indexer        = indexer,
                        messageDao     = db.messageDao(),
                        projectManager = projectManager,
                        apkEngine      = apkEngine,
                        appContext      = appContext,
                    ) as T
                modelClass.isAssignableFrom(TerminalViewModel::class.java) ->
                    TerminalViewModel(termuxEngine, inferenceRouter) as T
                else -> throw IllegalArgumentException("Unknown ViewModel: ${modelClass.name}")
            }
        }

        setContent {
            QuonxIDETheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color    = androidx.compose.ui.graphics.Color.Transparent,
                ) {
                    ultraViewModel   = viewModel(factory = ultraFactory)
                    terminalViewModel = viewModel(factory = ultraFactory)
                    QuonxUltraChatScreen(ultraViewModel, terminalViewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == "com.quonx.ide.action.QUONX") {
            val prompt = intent.getStringExtra("prompt") ?: return
            if (::ultraViewModel.isInitialized) {
                ultraViewModel.processQuonx(prompt)
            }
        }
    }
}
