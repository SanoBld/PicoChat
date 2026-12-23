package com.picochat.app.platform

import android.annotation.SuppressLint
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.core.net.toUri
import com.picochat.app.util.AndroidContext

actual object KeepAwake {
    /** A foreground service keeps the app in memory, but the processor still sleeps with the screen off. */
    private val lock by lazy { power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PicoChat:work").apply { setReferenceCounted(false) } }
    private val power get() = AndroidContext.app.getSystemService(PowerManager::class.java)

    /** Longest time without a new request, in case the end of the work is missed. */
    private const val MAX_MS = 6 * 60 * 60 * 1000L

    actual val optional = false

    @Synchronized
    actual fun set(on: Boolean) {
        if (on) lock.acquire(MAX_MS) else if (lock.isHeld) lock.release()
    }

    actual fun batteryRestricted(): Boolean = !power.isIgnoringBatteryOptimizations(AndroidContext.app.packageName)

    @SuppressLint("BatteryLife") // long downloads and local answers are what the app is for, and only on a tap
    actual fun askUnrestricted() {
        val app = AndroidContext.app
        val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${app.packageName}".toUri())
        // Some phones have no such question: the list of the apps then
        for (intent in listOf(ask, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) {
            if (runCatching { app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }
}
