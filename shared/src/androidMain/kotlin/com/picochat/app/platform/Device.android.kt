package com.picochat.app.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.picochat.app.util.AndroidContext
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

actual object Geo {
    actual suspend fun current(): GeoPoint? {
        val lm = AndroidContext.app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!LocationManagerCompat.isLocationEnabled(lm)) return null
        if (!AndroidPlatform.request(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)) return null
        // The fused provider mixes GPS, Wi-Fi and cells. Before Android 12: the network first, faster than the GPS.
        val providers = listOfNotNull(
            if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER.takeIf { AndroidPlatform.granted(Manifest.permission.ACCESS_FINE_LOCATION) },
        ).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        // Each one gets its own time: a provider that never answers must not keep the next ones from being asked.
        val found = providers.firstNotNullOfOrNull { provider -> withTimeoutOrNull(8_000) { ask(lm, provider) } }
            ?: lastKnown(lm, providers)
        return found?.let { GeoPoint(it.latitude, it.longitude) }
    }

    actual suspend fun address(point: GeoPoint, language: String): GeoAddress? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(AndroidContext.app, Locale.forLanguageTag(language))
        val found = withTimeoutOrNull(6_000) {
            if (Build.VERSION.SDK_INT >= 33) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(point.lat, point.lon, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    })
                }
            } else {
                @Suppress("DEPRECATION")
                runInterruptible(Dispatchers.IO) { geocoder.getFromLocation(point.lat, point.lon, 1)?.firstOrNull() }
            }
        } ?: return null
        val city = found.locality ?: found.subAdminArea ?: return null
        return GeoAddress(city, found.countryName, found.getAddressLine(0))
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
