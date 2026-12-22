package com.picochat.app.platform

import android.Manifest
import android.app.Notification
import android.content.ContentUris
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.CalendarContract.Instances
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.picochat.app.util.AndroidContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

actual object PhoneData {
    actual val supported = true

    private val ctx get() = AndroidContext.app

    private fun permission(source: PhoneSource) = when (source) {
        PhoneSource.CONTACTS -> Manifest.permission.READ_CONTACTS
        PhoneSource.SMS -> Manifest.permission.READ_SMS
        PhoneSource.CALENDAR -> Manifest.permission.READ_CALENDAR
        PhoneSource.NOTIFICATIONS -> null // given in the Android settings, not by a dialog
    }

    actual fun granted(source: PhoneSource): Boolean {
        val p = permission(source) ?: return ctx.packageName in NotificationManagerCompat.getEnabledListenerPackages(ctx)
        return AndroidPlatform.granted(p)
    }

    actual suspend fun request(source: PhoneSource): Boolean {
        val p = permission(source)
        if (p != null) return AndroidPlatform.request(p)
        if (granted(source)) return true
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return false
    }

    private suspend fun rows(uri: Uri, columns: Array<String>, order: String, read: (Cursor) -> Unit) = withContext(Dispatchers.IO) {
        ctx.contentResolver.query(uri, columns, null, null, order)?.use(read)
    }

    actual suspend fun contacts(names: List<String>): List<String> {
        val out = linkedSetOf<String>()
        rows(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), "${Phone.DISPLAY_NAME} ASC") { c ->
            while (c.moveToNext() && out.size < 15) {
                val name = c.getString(0) ?: continue
                if (names.isEmpty() || names.any { name.contains(it, ignoreCase = true) }) out += "$name: ${c.getString(1).orEmpty()}"
            }
        }
        return out.toList()
    }

    private fun day(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ms))

    actual suspend fun sms(limit: Int): List<String> {
        val out = mutableListOf<String>()
        rows(Uri.parse("content://sms/inbox"), arrayOf("address", "body", "date"), "date DESC") { c ->
            while (c.moveToNext() && out.size < limit) out += "${day(c.getLong(2))} — ${c.getString(0)}: ${c.getString(1).orEmpty().take(300)}"
        }
        return out
    }

    actual suspend fun calendar(days: Int): List<String> {
        // from midnight: the events of this morning count
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
        }.timeInMillis
        val uri = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, start)
            ContentUris.appendId(it, start + days * 86_400_000L)
        }.build()
        val out = mutableListOf<String>()
        rows(uri, arrayOf(Instances.TITLE, Instances.BEGIN, Instances.EVENT_LOCATION), "${Instances.BEGIN} ASC") { c ->
            while (c.moveToNext() && out.size < 25) {
                val place = c.getString(2)?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                out += "${day(c.getLong(1))} — ${c.getString(0).orEmpty()}$place"
            }
        }
        return out
    }

    actual fun notifications(): List<String> = PicoNotificationListener.recent()
}

/** Keeps the last notifications in memory so the AI can answer "what are my notifications?". Only runs once allowed. */
class PicoNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val app = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault(sbn.packageName)
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(sbn.postTime))
        synchronized(items) {
            items.addFirst("$time — $app: $title ${text.take(200)}".trim())
            while (items.size > 30) items.removeLast()
        }
    }

    companion object {
        private val items = ArrayDeque<String>()
        fun recent(): List<String> = synchronized(items) { items.toList() }
    }
}
