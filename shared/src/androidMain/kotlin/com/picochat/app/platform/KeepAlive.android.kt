package com.picochat.app.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.picochat.app.l10n.tr
import com.picochat.app.util.AndroidContext

actual object KeepAlive {
    actual val supported = true

    private const val ID_PROGRESS = 4001
    private const val ID_DONE = 4002
    private const val CHANNEL_PROGRESS = "pc_download"
    private const val CHANNEL_DONE = "pc_download_done"

    private enum class State { OFF, STARTING, ON }

    private val ctx get() = AndroidContext.app
    private val manager get() = ctx.getSystemService(NotificationManager::class.java)
    private var state = State.OFF
    private var stopWanted = false
    private var current: Notification? = null

    actual suspend fun requestNotifications(): Boolean =
        Build.VERSION.SDK_INT < 33 || AndroidPlatform.request(Manifest.permission.POST_NOTIFICATIONS)

    @Synchronized
    actual fun show(title: String, text: String, percent: Int) {
        val n = progress(title, text, percent)
        current = n
        stopWanted = false
        when (state) {
            State.ON -> manager.notify(ID_PROGRESS, n)
            State.STARTING -> Unit // the service shows [current] when it starts
            State.OFF -> {
                state = State.STARTING
                // Android refuses to start it while the app is in the background: the task goes on without it
                runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java)) }
                    .onFailure { state = State.OFF }
            }
        }
    }

    @Synchronized
    actual fun stop() {
        // Stopping before the service has shown its notification crashes the app: let it start first.
        if (state == State.STARTING) stopWanted = true
        if (state != State.ON) return
        ctx.stopService(Intent(ctx, DownloadService::class.java))
    }

    actual fun done(title: String, text: String) {
        channels()
        manager.notify(
            ID_DONE,
            NotificationCompat.Builder(ctx, CHANNEL_DONE)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(openApp())
                .build(),
        )
    }

    @Synchronized
    internal fun onServiceStarted(service: Service) {
        val n = current ?: progress("PicoChat", "", PERCENT_NO_BAR)
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                service.startForeground(ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                service.startForeground(ID_PROGRESS, n)
            }
        }.isSuccess
        state = State.ON
        if (stopWanted || !started) service.stopSelf()
    }

    @Synchronized
    internal fun onServiceStopped() {
        state = State.OFF
        stopWanted = false
        current = null
    }

    private fun channels() {
        manager.createNotificationChannel(NotificationChannel(CHANNEL_PROGRESS, tr("bg_title"), NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(NotificationChannel(CHANNEL_DONE, tr("n_downloads"), NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun openApp(): PendingIntent? {
        val intent = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return null
        return PendingIntent.getActivity(ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun progress(title: String, text: String, percent: Int): Notification {
        channels()
        val b = NotificationCompat.Builder(ctx, CHANNEL_PROGRESS)
            .setSmallIcon(if (percent == PERCENT_NO_BAR) android.R.drawable.stat_notify_chat else android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(openApp())
        when {
            percent >= 0 -> b.setProgress(100, percent, false)
            percent == PERCENT_UNKNOWN -> b.setProgress(0, 0, true)
        }
        return b.build()
    }
}

/** Foreground service: keeps the app alive with the screen off (downloads, sync, answer being written). */
class DownloadService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        KeepAlive.onServiceStarted(this)
        return START_NOT_STICKY
    }

    // Android 15 stops this kind of service after 6 hours a day, and crashes the app that does not obey.
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        KeepAlive.onServiceStopped()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
