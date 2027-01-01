package com.sunnyssh.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.sunnyssh.app.MainActivity
import com.sunnyssh.app.R
import com.sunnyssh.app.SunnySshApplication
import com.sunnyssh.app.core.ServerPhase
import com.sunnyssh.app.core.ServerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps the Tailscale-only API server alive while the
 * app is backgrounded. It reconciles the server with settings every 2 seconds
 * and exposes Stop server and Kill switch notification actions.
 */
class SunnySshService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null
    private var syncJob: Job? = null

    private val container by lazy { (application as SunnySshApplication).container }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startAsForeground(buildNotification(container.serverController.state.value))
        loopJob = scope.launch {
            while (isActive) {
                runCatching { container.serverController.sync() }
                updateNotification()
                delay(SYNC_INTERVAL_MS)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_KILL -> {
                runCatching { container.killSwitch() }
                stopSelf()
                return START_NOT_STICKY
            }
        }
        startAsForeground(buildNotification(container.serverController.state.value))
        syncJob?.cancel()
        syncJob = scope.launch {
            runCatching { container.serverController.sync() }
            updateNotification()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        loopJob?.cancel()
        syncJob?.cancel()
        scope.cancel()
        runCatching { container.serverController.stop() }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun startAsForeground(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun updateNotification() {
        runCatching {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification(container.serverController.state.value))
        }
    }

    private fun createChannel() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(state: ServerState): Notification {
        val settings = container.settingsStore.value
        val text = when (state.phase) {
            ServerPhase.RUNNING -> {
                val url = state.url ?: "http://${state.tailscaleIp}:${state.port}"
                "$url · ${settings.activeScopeCount} scopes · ${container.hosts.list().size} hosts · ${container.connectors.list().size} connectors"
            }
            ServerPhase.WAITING_FOR_TAILSCALE -> "Waiting for Tailscale 100.x — never binds 0.0.0.0/LAN"
            ServerPhase.ERROR -> state.error ?: "Server error"
            ServerPhase.STOPPED -> "Stopped"
        }
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, SunnySshService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val killIntent = PendingIntent.getService(
            this, 2,
            Intent(this, SunnySshService::class.java).setAction(ACTION_KILL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sunny)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .addAction(0, "Stop server", stopIntent)
            .addAction(0, "Kill switch", killIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "sunnyssh.api.v2"
        const val NOTIFICATION_ID = 0x5A18
        private const val ACTION_STOP = "com.sunnyssh.app.action.STOP_SERVER"
        private const val ACTION_KILL = "com.sunnyssh.app.action.KILL_SWITCH"
        private const val SYNC_INTERVAL_MS = 2_000L

        fun start(context: Context): Boolean {
            return try {
                ContextCompat.startForegroundService(context, Intent(context, SunnySshService::class.java))
                true
            } catch (_: Exception) {
                false
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, SunnySshService::class.java)) }
        }
    }
}
