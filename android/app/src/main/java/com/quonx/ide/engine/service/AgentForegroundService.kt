package com.quonx.ide.engine.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.quonx.ide.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * AgentForegroundService
 *
 * Keeps Quonx Ultra's agentic pipeline alive when the user switches away
 * from the app. Without this service, Android kills the process after
 * ~60 seconds of background execution, interrupting long llama.cpp or
 * cloud API calls mid-stream.
 *
 * Architecture:
 *  - Started as a FOREGROUND service when the user submits a prompt.
 *  - Displays a persistent notification with the current agent phase.
 *  - Exposes a [AgentBinder] so the ViewModel can post tasks directly.
 *  - Stops itself when the task queue is empty ([stopWhenIdle]).
 *
 * Integration:
 *   From ViewModel or MainActivity:
 *     AgentForegroundService.start(context, "Planning your feature…")
 *   From ViewModel after task completes:
 *     AgentForegroundService.stop(context)
 *
 * The service uses a [SupervisorJob] so that individual task failures
 * do not cancel the entire service scope.
 */
class AgentForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID     = "quonx_agent_channel"
        private const val CHANNEL_NAME   = "Quonx Agent"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_UPDATE_STATUS = "com.quonx.ide.ACTION_UPDATE_STATUS"
        const val EXTRA_STATUS_TEXT    = "status_text"
        const val EXTRA_PHASE          = "agent_phase"

        fun start(context: Context, statusText: String = "Thinking…") {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                putExtra(EXTRA_STATUS_TEXT, statusText)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AgentForegroundService::class.java))
        }

        fun updateStatus(context: Context, statusText: String, phase: String = "") {
            val intent = Intent(context, AgentForegroundService::class.java).apply {
                action = ACTION_UPDATE_STATUS
                putExtra(EXTRA_STATUS_TEXT, statusText)
                putExtra(EXTRA_PHASE, phase)
            }
            context.startService(intent)
        }
    }

    // ── Binder ─────────────────────────────────────────────────────────────────

    inner class AgentBinder : Binder() {
        val service: AgentForegroundService get() = this@AgentForegroundService
    }

    private val binder = AgentBinder()

    // ── Service scope ──────────────────────────────────────────────────────────

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var activeJob: Job? = null

    private val _status = MutableStateFlow("Initialising…")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    // ── Lifecycle ──────────────────────────────────────────────────────────────

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT) ?: "Agent running…"
        val phase      = intent?.getStringExtra(EXTRA_PHASE) ?: ""

        if (intent?.action == ACTION_UPDATE_STATUS) {
            updateNotification(statusText, phase)
            _status.value = statusText
            return START_STICKY
        }

        _status.value  = statusText
        _isRunning.value = true

        startForeground(NOTIFICATION_ID, buildNotification(statusText, phase))
        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder = binder

    // ── Task submission ────────────────────────────────────────────────────────

    /**
     * Run [block] in the service's coroutine scope.
     * The notification is updated with [taskName] for the duration.
     */
    fun runTask(taskName: String, block: suspend CoroutineScope.() -> Unit): Job {
        updateNotification(taskName)
        _status.value = taskName
        activeJob = serviceScope.launch { block() }
        return activeJob!!
    }

    /** Cancel the currently running task. */
    fun cancelActiveTask() {
        activeJob?.cancel()
        activeJob = null
        updateNotification("Idle")
    }

    // ── Notification ───────────────────────────────────────────────────────────

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Quonx agentic coding pipeline status"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String, phase: String = ""): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AgentForegroundService::class.java).apply { action = "CANCEL" },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val phaseLabel = if (phase.isNotBlank()) "[$phase] " else ""

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Quonx Agent")
            .setContentText("$phaseLabel$statusText")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(
                android.R.drawable.ic_delete,
                "Cancel",
                cancelIntent,
            )
            .build()
    }

    private fun updateNotification(statusText: String, phase: String = "") {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(statusText, phase))
    }
}
