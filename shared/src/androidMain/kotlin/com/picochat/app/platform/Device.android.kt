package com.picochat.app.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.picochat.app.util.AndroidContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

actual object Geo {
    actual suspend fun current(): GeoPoint? {
        val lm = AndroidContext.app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!LocationManagerCompat.isLocationEnabled(lm)) return null
        if (!AndroidPlatform.request(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) return null
        // a city is enough: the network answers faster and uses less battery than the GPS
        val providers = listOfNotNull(
            if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER.takeIf { AndroidPlatform.granted(Manifest.permission.ACCESS_FINE_LOCATION) },
        ).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val found = withTimeoutOrNull(12_000) { providers.firstNotNullOfOrNull { ask(lm, it) } } ?: lastKnown(lm, providers)
        return found?.let { GeoPoint(it.latitude, it.longitude) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun ask(lm: LocationManager, provider: String): Location? = suspendCancellableCoroutine { cont ->
        val signal = android.os.CancellationSignal()
        cont.invokeOnCancellation { signal.cancel() }
        LocationManagerCompat.getCurrentLocation(lm, provider, signal, ContextCompat.getMainExecutor(AndroidContext.app)) {
            if (cont.isActive) cont.resume(it)
        }
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(lm: LocationManager, providers: List<String>): Location? =
        providers.mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
}

actual fun totalRamGb(): Double? {
    val info = ActivityManager.MemoryInfo()
    (AndroidContext.app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
    // the memory written on the box, when Android knows it: totalMem leaves out what the kernel keeps
    val bytes = if (Build.VERSION.SDK_INT >= 34 && info.advertisedMem > 0) info.advertisedMem else info.totalMem
    return bytes / (1024.0 * 1024 * 1024)
}
