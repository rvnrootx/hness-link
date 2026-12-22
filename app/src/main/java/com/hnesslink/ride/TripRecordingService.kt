package com.hnesslink.ride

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
import com.hnesslink.HnessLinkApp
import com.hnesslink.MainActivity
import com.hnesslink.R
import com.hnesslink.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Small foreground service that keeps the GPS trip recorder alive with the
 * screen off. It shows one low-priority notification while a trip records.
 */
class TripRecordingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null
    private var lastText = ""

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification("Recording trip")
        val started = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            Logger.error("Trip recording service could not start: ${e.message}.")
            false
        }
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        Logger.info("Trip recording foreground service started.")
        collectJob?.cancel()
        collectJob = scope.launch {
            HnessLinkApp.from(this@TripRecordingService).rideStats.state.collectLatest { state ->
                val active = state.active
                if (active == null || !active.isActive) {
                    stopSelf()
                    return@collectLatest
                }
                val now = System.currentTimeMillis()
                val text = String.format(
                    Locale.US,
                    "%.1f km · %s",
                    active.distanceMeters / 1000f,
                    formatDurationUi((now - active.startedAt).coerceAtLeast(0L)),
                )
                if (text != lastText) {
                    lastText = text
                    val manager = getSystemService(NotificationManager::class.java)
                    manager?.notify(NOTIFICATION_ID, buildNotification(text))
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        collectJob?.cancel()
        scope.cancel()
        Logger.info("Trip recording foreground service stopped.")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Trip recording",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows while HnessLink records a trip."
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            1,
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hness)
            .setContentTitle("HnessLink trip")
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "hnesslink_trip_recording"
        private const val NOTIFICATION_ID = 42

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, TripRecordingService::class.java),
                )
            } catch (e: Exception) {
                Logger.error("Trip recording service start failed: ${e.message}.")
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, TripRecordingService::class.java))
            } catch (_: Exception) {
                // Service may already be stopped.
            }
        }
    }
}
