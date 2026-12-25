package ir.zirnevis.app.engine.service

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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ir.zirnevis.app.MainActivity
import ir.zirnevis.app.R
import ir.zirnevis.app.ZirnevisApp
import ir.zirnevis.app.ui.theme.formatPersianPercent

/**
 * Foreground Service keeping Persian offline transcription and 1080p video rendering alive
 * smoothly in the background even when the user switches apps or locks the screen.
 */
class ZirnevisProcessingService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // If startForegroundService() was called right before a rapid cancel/stop, satisfy Android's
        // foreground contract first so Android 12-15 NEVER throws ForegroundServiceDidNotStartInTimeException!
        val wasStartForegroundPending = startForegroundPending
        startForegroundPending = false
        when (intent?.action) {
            ACTION_CANCEL -> {
                if (wasStartForegroundPending && !isServiceRunning) {
                    promoteToForegroundQuietly("در حال لغو پردازش...", "", 0, false)
                }
                val app = application as? ZirnevisApp
                app?.jobCoordinator?.cancelAllActiveJobs()
                stopSelfCleanly()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                if (wasStartForegroundPending && !isServiceRunning) {
                    promoteToForegroundQuietly("تکمیل شد", "", 100, false)
                }
                stopSelfCleanly()
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "در حال پردازش زیرنویس فارسی"
                val text = intent?.getStringExtra(EXTRA_TEXT) ?: "پردازش آفلاین در پس‌زمینه فعال است..."
                val progress = intent?.getIntExtra(EXTRA_PROGRESS, 0) ?: 0
                val indeterminate = intent?.getBooleanExtra(EXTRA_INDETERMINATE, false) ?: false

                // If stop() was already called while this startForegroundService() Intent was queued in Binder,
                // fulfill startForeground() once and stop immediately so the notification never sticks!
                if (cancelPendingBeforeStart) {
                    cancelPendingBeforeStart = false
                    promoteToForegroundQuietly(title, text, progress, indeterminate)
                    stopSelfCleanly()
                    return START_NOT_STICKY
                }

                acquireWakeLock()
                promoteToForegroundQuietly(title, text, progress, indeterminate)
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteToForegroundQuietly(
        title: String,
        text: String,
        progress: Int,
        indeterminate: Boolean
    ) {
        val notification = buildProgressNotification(this, title, text, progress, indeterminate)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID_PROGRESS,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID_PROGRESS, notification)
            }
            isServiceRunning = true
        } catch (_: Exception) {
            try {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID_PROGRESS, notification)
            } catch (_: Exception) {
            }
        }
    }

    override fun onDestroy() {
        isServiceRunning = false
        releaseWakeLock()
        super.onDestroy()
    }

    private fun stopSelfCleanly() {
        isServiceRunning = false
        releaseWakeLock()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Zirnevis::OfflineProcessing").apply {
                setReferenceCounted(false)
                acquire(20 * 60 * 1000L) // safety cap: 20 minutes
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    companion object {
        const val CHANNEL_PROGRESS = "zirnevis_bg_progress"
        const val CHANNEL_DONE = "zirnevis_bg_done"
        const val NOTIFICATION_ID_PROGRESS = 4101
        const val NOTIFICATION_ID_DONE = 4102

        @Volatile
        private var isServiceRunning: Boolean = false
        @Volatile
        private var startForegroundPending: Boolean = false
        @Volatile
        private var cancelPendingBeforeStart: Boolean = false

        private const val ACTION_START_OR_UPDATE = "ir.zirnevis.app.action.UPDATE"
        private const val ACTION_STOP = "ir.zirnevis.app.action.STOP"
        private const val ACTION_CANCEL = "ir.zirnevis.app.action.CANCEL"

        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_TEXT = "extra_text"
        private const val EXTRA_PROGRESS = "extra_progress"
        private const val EXTRA_INDETERMINATE = "extra_indeterminate"

        private fun buildProgressNotification(
            context: Context,
            title: String,
            text: String,
            progress: Int,
            indeterminate: Boolean
        ): Notification {
            val openIntent = PendingIntent.getActivity(
                context,
                100,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val cancelIntent = PendingIntent.getService(
                context,
                101,
                Intent(context, ZirnevisProcessingService::class.java).apply { action = ACTION_CANCEL },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val suffix = if (!indeterminate && progress > 0) " (${formatPersianPercent(progress)})" else ""

            return NotificationCompat.Builder(context, CHANNEL_PROGRESS)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("$title$suffix")
                .setContentText(text)
                .setContentIntent(openIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setProgress(100, progress.coerceIn(0, 100), indeterminate)
                .addAction(0, "لغو", cancelIntent)
                .build()
        }

        fun ensureNotificationChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_PROGRESS) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_PROGRESS,
                        "پردازش در پس‌زمینه",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "نمایش پیشرفت ساخت زیرنویس و خروجی ویدیو در پس‌زمینه"
                        setShowBadge(false)
                    }
                )
            }
            if (nm.getNotificationChannel(CHANNEL_DONE) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_DONE,
                        "اتمام پردازش",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "اطلاع‌رسانی هنگام آماده شدن زیرنویس یا ویدیوی خروجی"
                    }
                )
            }
        }

        fun startOrUpdate(
            context: Context,
            title: String,
            text: String,
            progressPercent: Int,
            indeterminate: Boolean
        ) {
            try {
                // If already running as Foreground Service, update notification directly without re-calling startForegroundService()
                // (avoids Android 14/15 ForegroundServiceStartNotAllowedException when user has minimized the app!)
                if (isServiceRunning) {
                    ensureNotificationChannels(context)
                    val notif = buildProgressNotification(context, title, text, progressPercent, indeterminate)
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(NOTIFICATION_ID_PROGRESS, notif)
                    return
                }
                cancelPendingBeforeStart = false
                startForegroundPending = true
                val intent = Intent(context, ZirnevisProcessingService::class.java).apply {
                    action = ACTION_START_OR_UPDATE
                    putExtra(EXTRA_TITLE, title)
                    putExtra(EXTRA_TEXT, text)
                    putExtra(EXTRA_PROGRESS, progressPercent)
                    putExtra(EXTRA_INDETERMINATE, indeterminate)
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                startForegroundPending = false
            }
        }

        fun stop(context: Context) {
            val wasPending = startForegroundPending
            isServiceRunning = false
            if (wasPending) {
                // Let the queued startForegroundService() deliver onStartCommand(), satisfy startForeground(),
                // and immediately stop itself cleanly — avoids Android 12+ ForegroundServiceDidNotStartInTimeException!
                cancelPendingBeforeStart = true
            } else {
                try {
                    context.stopService(Intent(context, ZirnevisProcessingService::class.java))
                } catch (_: Exception) {
                }
            }
            try {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(NOTIFICATION_ID_PROGRESS)
            } catch (_: Exception) {
            }
        }

        fun notifyCompleted(context: Context, title: String, message: String) {
            try {
                ensureNotificationChannels(context)
                val openIntent = PendingIntent.getActivity(
                    context,
                    102,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notif = NotificationCompat.Builder(context, CHANNEL_DONE)
                    .setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setContentTitle(title)
                    .setContentText(message)
                    .setContentIntent(openIntent)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build()
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID_DONE, notif)
            } catch (_: Exception) {
            }
        }
    }
}
