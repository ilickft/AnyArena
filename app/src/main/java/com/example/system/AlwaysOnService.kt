package com.example.system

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
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the process alive while the always-on sidebar is enabled and drives [com.example.ui.overlay.AlwaysOnSidebarController].
 * Starts from the app (when the setting is on) and on boot; stops itself when the setting is turned off.
 */
class AlwaysOnService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        val graph = ArenaRuntimeGraph.get(applicationContext)
        graph.overlayController.ensureObservingSession()
        graph.alwaysOnController.start()
        scope.launch {
            graph.preferences.settingsFlow
                .map { it.alwaysOnSidebarEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    if (!enabled) {
                        graph.alwaysOnController.stop()
                        stopSelf()
                    }
                }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        ArenaRuntimeGraph.get(applicationContext).alwaysOnController.stop()
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "anyarena_always_on_channel"
        nm.createNotificationChannel(
            NotificationChannel(channelId, "Always-on sidebar", NotificationManager.IMPORTANCE_MIN)
        )
        val open = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_stat_arena)
            .setContentTitle("AnyArena toolbox is on")
            .setContentText("Swipe in from the screen edge handle to open it.")
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val NOTIFICATION_ID = 4107

        fun start(context: Context) {
            runCatching {
                context.startForegroundService(Intent(context, AlwaysOnService::class.java))
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, AlwaysOnService::class.java)) }
        }
    }
}
