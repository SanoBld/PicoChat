package com.picochat.app.platform

import com.sun.management.OperatingSystemMXBean
import java.lang.management.ManagementFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

internal enum class DesktopOs { WINDOWS, MAC, LINUX }

internal val desktopOs: DesktopOs = System.getProperty("os.name").orEmpty().lowercase().let {
    when {
        "win" in it -> DesktopOs.WINDOWS
        "mac" in it -> DesktopOs.MAC
        else -> DesktopOs.LINUX
    }
}

actual object PhoneData {
    actual val supported = false
    actual fun granted(source: PhoneSource) = false
    actual suspend fun request(source: PhoneSource) = false
    actual suspend fun contacts(names: List<String>): List<String> = emptyList()
    actual suspend fun sms(limit: Int): List<String> = emptyList()
    actual suspend fun calendar(days: Int): List<String> = emptyList()
    actual fun notifications(): List<String> = emptyList()
}

/**
 * The location service of the computer: Windows location, Core Location on macOS, GeoClue on Linux. None of them
 * names the place, LocationService asks OpenStreetMap for that.
 */
actual object Geo {
    actual suspend fun current(): GeoPoint? = withContext(Dispatchers.IO) {
        runCatching {
            when (desktopOs) {
                DesktopOs.WINDOWS -> WindowsLocation.current()
                DesktopOs.MAC -> MacLocation.current()
                DesktopOs.LINUX -> LinuxLocation.current()
            }
        }.getOrNull()
    }

    actual suspend fun address(point: GeoPoint, language: String): GeoAddress? = null
}

actual fun totalRamGb(): Double? =
    (ManagementFactory.getOperatingSystemMXBean() as? OperatingSystemMXBean)?.let { it.totalMemorySize / (1024.0 * 1024 * 1024) }
