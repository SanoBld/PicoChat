// Ported from LastStats: app/.../system/notifications (channels, builder, download service, buttons).
package com.picochat.app.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.picochat.app.core.AppVisibility
import com.picochat.app.domain.NotifService
import com.picochat.app.l10n.tr
import com.picochat.app.util.AndroidContext
import com.picochat.shared.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Names of the extras that travel with a tap or a button. */
object NotifIntents {
    const val ACTION = "pc_action"
    const val TARGET = "pc_target"
    const val ID = "pc_nid"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Runs the action of a tap that opened the app. False when [intent] does not come from a notification. */
    fun handle(intent: Intent): Boolean {
        val action = NotifAction.of(intent.getStringExtra(ACTION)) ?: return false
        val target = intent.getStringExtra(TARGET).orEmpty()
        SystemNotifications.cancel(intent.getIntExtra(ID, -1))
        scope.launch { NotifService.handle(action, target) }
        return true
    }
}

/** Creates the channels. Safe to call again: the system only updates the names. */
private object NotificationChannels {
    private fun importance(c: NotifChannel): Int = when (c) {
        NotifChannel.Download, NotifChannel.Background -> NotificationManager.IMPORTANCE_LOW
        NotifChannel.Done, NotifChannel.Answer -> NotificationManager.IMPORTANCE_DEFAULT
    }

    fun name(c: NotifChannel): String = when (c) {
        NotifChannel.Download -> tr("n_progress")
        NotifChannel.Done -> tr("n_downloads")
        NotifChannel.Answer -> tr("bg_answers")
        NotifChannel.Background -> tr("bg_title")
    }

    private fun description(c: NotifChannel): String = when (c) {
        NotifChannel.Download -> tr("n_ch_download_d")
        NotifChannel.Done -> tr("n_done_sub")
        NotifChannel.Answer -> tr("n_answers_sub")
        NotifChannel.Background -> tr("n_ch_background_d")
    }

    fun create(manager: NotificationManager) {
        for (c in NotifChannel.entries) {
            val channel = NotificationChannel(c.id, name(c), importance(c))
            channel.description = description(c)
            if (c == NotifChannel.Download || c == NotifChannel.Background) channel.setShowBadge(false)
            manager.createNotificationChannel(channel)
        }
    }
}

/** Builds the Android notification for one [NotificationSpec]. */
internal object NotificationBuilder {
    /** Red of the icon, the same as LastStats, where the system has no Material You colours. */
    private const val BRAND = 0xFFD51007.toInt()

    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun label(a: NotifAction): String = when (a) {
        NotifAction.Pause -> tr("pause")
        NotifAction.Resume -> tr("resume")
        NotifAction.Retry -> tr("retry")
        NotifAction.Cancel -> tr("cancel")
        NotifAction.Stop -> tr("stop")
        NotifAction.Chat, NotifAction.OpenChat -> tr("n_act_chat")
    }

    private fun icon(a: NotifAction): Int = when (a) {
        NotifAction.Pause -> R.drawable.ic_ntf_pause
        NotifAction.Resume -> R.drawable.ic_ntf_resume
        NotifAction.Retry -> R.drawable.ic_ntf_retry
        NotifAction.Cancel -> R.drawable.ic_ntf_cancel
        NotifAction.Stop -> R.drawable.ic_ntf_stop
        NotifAction.Chat, NotifAction.OpenChat -> R.drawable.ic_ntf_chat
    }

    /** What kind of notification it is, so the system sorts it and shows it well (lock screen, watch, car). */
    private fun category(c: NotifChannel): String = when (c) {
        NotifChannel.Download -> NotificationCompat.CATEGORY_PROGRESS
        NotifChannel.Done -> NotificationCompat.CATEGORY_STATUS
        NotifChannel.Answer -> NotificationCompat.CATEGORY_MESSAGE
        NotifChannel.Background -> NotificationCompat.CATEGORY_SERVICE
    }

    /** Accent of the wallpaper with Material You (Android 12+), like the system notifications. */
    private fun accent(context: Context): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return BRAND
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return context.getColor(if (night) android.R.color.system_accent1_200 else android.R.color.system_accent1_600)
    }

    private fun openApp(context: Context, spec: NotificationSpec, action: NotifAction?, code: Int): PendingIntent? {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        if (action != null) {
            // Not the launcher intent: Android would only bring the app back, without the extras.
            intent.setAction("$ACTION_PREFIX${action.id}").removeCategory(Intent.CATEGORY_LAUNCHER)
            intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtras(extras(spec, action))
        }
        return PendingIntent.getActivity(context, code, intent, FLAGS)
    }

    private fun broadcast(context: Context, spec: NotificationSpec, action: NotifAction, code: Int): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java)
            .setAction("$ACTION_PREFIX${action.id}")
            .putExtras(extras(spec, action))
        return PendingIntent.getBroadcast(context, code, intent, FLAGS)
    }

    private fun extras(spec: NotificationSpec, action: NotifAction) = Bundle().apply {
        putString(NotifIntents.ACTION, action.id)
        putString(NotifIntents.TARGET, spec.target)
        putInt(NotifIntents.ID, spec.id)
    }

    /** Buttons that show the app go straight to it: Android 12 blocks opening a window from a receiver. */
    private fun button(context: Context, spec: NotificationSpec, index: Int, a: NotifAction): PendingIntent? {
        val code = spec.id * 8 + 1 + index
        return if (a.opensApp) openApp(context, spec, a, code) else broadcast(context, spec, a, code)
    }

    fun build(context: Context, spec: NotificationSpec): Notification {
        // Android 16: the new native progress style (rounded, coloured bar, live chip in the status bar)
        if (Build.VERSION.SDK_INT >= 36 && spec.hasProgress) {
            runCatching { return buildProgress36(context, spec) } // else the classic bar below
        }
        val b = NotificationCompat.Builder(context, spec.channel.id)
            .setSmallIcon(R.drawable.ic_stat_picochat)
            .setColor(accent(context))
            .setCategory(category(spec.channel))
            // Header line: "PicoChat • Downloads" (the kind of message, as system apps do)
            .setSubText(NotificationChannels.name(spec.channel))
            .setShowWhen(!spec.ongoing)
            // What the AI wrote stays hidden on a locked screen that hides private content
            .setVisibility(if (spec.channel == NotifChannel.Answer) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
            .setContentTitle(spec.title)
            .setContentText(spec.body)
            .setAutoCancel(!spec.ongoing)
            .setOngoing(spec.ongoing)
            .setOnlyAlertOnce(spec.ongoing)
            .setContentIntent(openApp(context, spec, spec.tap, spec.id * 8))
        // Android 12 waits up to 10 seconds before it shows the notification of a service. Good for a short
        // answer, not for a download.
        if (spec.channel == NotifChannel.Download) b.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (!spec.ongoing) b.setStyle(NotificationCompat.BigTextStyle().bigText(spec.body))
        if (spec.hasProgress) b.setProgress(100, spec.progress.coerceAtLeast(0), spec.indeterminate)
        spec.actions.forEachIndexed { i, a ->
            // The icon shows on watches, in the car and on some phones; the label everywhere
            b.addAction(
                NotificationCompat.Action.Builder(icon(a), label(a), button(context, spec, i, a)).setShowsUserInterface(a.opensApp).build(),
            )
        }
        return b.build()
    }

    @RequiresApi(36)
    private fun buildProgress36(context: Context, spec: NotificationSpec): Notification {
        val color = accent(context)
        val style = Notification.ProgressStyle()
            .setStyledByProgress(true)
            .setProgressSegments(listOf(Notification.ProgressStyle.Segment(100).setColor(color)))
            // Pico rides along the bar, like the system downloads
            .setProgressTrackerIcon(Icon.createWithResource(context, R.drawable.ic_stat_picochat))
        if (spec.indeterminate) style.setProgressIndeterminate(true) else style.setProgress(spec.progress.coerceIn(0, 100))
        val b = Notification.Builder(context, spec.channel.id)
            .setSmallIcon(R.drawable.ic_stat_picochat)
            .setColor(color)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setSubText(NotificationChannels.name(spec.channel))
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentTitle(spec.title)
            .setContentText(spec.body)
            .setOngoing(spec.ongoing)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(context, spec, spec.tap, spec.id * 8))
            .setStyle(style)
            // Live update: the progress goes to the top of the shade and shows as a chip in the status bar
            // (Notification.EXTRA_REQUEST_PROMOTED_ONGOING)
            .addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
        if (!spec.indeterminate) b.setShortCriticalText("${spec.progress} %") // the text of the chip
        spec.actions.forEachIndexed { i, a ->
            b.addAction(Notification.Action.Builder(Icon.createWithResource(context, icon(a)), label(a), button(context, spec, i, a)).build())
        }
        return b.build()
    }

    private const val ACTION_PREFIX = "com.picochat.app.NOTIFICATION_"
}

actual object SystemNotifications {
    actual val supported = true
    actual val keepsAlive = true
    actual val showsProgress = true

    private enum class State { OFF, STARTING, ON }

    private val ctx get() = AndroidContext.app
    private val manager get() = ctx.getSystemService(NotificationManager::class.java)
    private var state = State.OFF
    private var stopWanted = false
    private var current: NotificationSpec? = null

    actual fun hasPermission(): Boolean = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    actual suspend fun requestPermission(): Boolean {
        if (!hasPermission() && Build.VERSION.SDK_INT >= 33) AndroidPlatform.request(Manifest.permission.POST_NOTIFICATIONS)
        return hasPermission()
    }

    actual fun openSettings(): Boolean = runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess

    @SuppressLint("MissingPermission")
    actual fun post(spec: NotificationSpec) {
        if (!hasPermission()) return
        NotificationChannels.create(manager)
        runCatching { manager.notify(spec.id, NotificationBuilder.build(ctx, spec)) }
    }

    actual fun cancel(id: Int) = manager.cancel(id)

    @Synchronized
    actual fun showRunning(spec: NotificationSpec) {
        current = spec
        stopWanted = false
        when (state) {
            State.ON -> post(spec)
            State.STARTING -> Unit // the service shows [current] when it starts
            State.OFF -> {
                state = State.STARTING
                // Android refuses to start it while the app is in the background: a plain notification then.
                // On screen, a plain start: startForegroundService kills the app when the phone is too busy to
                // run the service in time, which a model writing on every core can cause.
                val service = Intent(ctx, DownloadService::class.java)
                runCatching {
                    if (AppVisibility.visible.value) ctx.startService(service) else ContextCompat.startForegroundService(ctx, service)
                }
                    .onFailure {
                        state = State.OFF
                        post(spec)
                    }
            }
        }
    }

    @Synchronized
    actual fun stopRunning() {
        when (state) {
            State.OFF -> cancel(NotifId.RUNNING) // the plain one
            // Stopping before the service has shown its notification crashes the app: let it start first.
            State.STARTING -> stopWanted = true
            State.ON -> ctx.stopService(Intent(ctx, DownloadService::class.java))
        }
    }

    @Synchronized
    internal fun onServiceStarted(service: Service) {
        NotificationChannels.create(manager)
        val spec = current ?: NotificationSpec(NotifId.RUNNING, NotifChannel.Background, "PicoChat", "", ongoing = true)
        val started = runCatching {
            val n = NotificationBuilder.build(ctx, spec)
            if (Build.VERSION.SDK_INT >= 29) {
                service.startForeground(NotifId.RUNNING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                service.startForeground(NotifId.RUNNING, n)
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
}

/** Foreground service: keeps the app alive with the screen off (downloads, sync, answer being written). */
class DownloadService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        SystemNotifications.onServiceStarted(this)
        return START_NOT_STICKY
    }

    // Android 15 stops this kind of service after 6 hours a day, and crashes the app that does not obey.
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        SystemNotifications.onServiceStopped()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

/** Handles the buttons that do not need the screen: pause, resume, retry, cancel. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = NotifAction.of(intent.getStringExtra(NotifIntents.ACTION)) ?: return
        val target = intent.getStringExtra(NotifIntents.TARGET).orEmpty()
        val id = intent.getIntExtra(NotifIntents.ID, -1)
        // The system gives a receiver about ten seconds: keep it alive for the work.
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                withTimeoutOrNull(8_000) { NotifService.handle(action, target) }
            } finally {
                // The notification of the service leaves with the service.
                if (id != NotifId.RUNNING) SystemNotifications.cancel(id)
                pending.finish()
            }
        }
    }
}
