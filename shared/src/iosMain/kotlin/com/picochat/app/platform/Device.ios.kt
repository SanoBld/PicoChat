@file:OptIn(ExperimentalForeignApi::class)

package com.picochat.app.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreLocation.CLGeocoder
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLPlacemark
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusDenied
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.CoreLocation.kCLAuthorizationStatusRestricted
import platform.CoreLocation.kCLLocationAccuracyHundredMeters
import platform.Foundation.NSError
import platform.Foundation.NSLocale
import platform.Foundation.NSProcessInfo
import platform.darwin.NSObject

/** iOS never lets an app read the messages or the notifications: like the Flutter app, nothing is offered here. */
actual object PhoneData {
    actual val supported = false
    actual fun granted(source: PhoneSource) = false
    actual suspend fun request(source: PhoneSource) = false
    actual suspend fun contacts(names: List<String>): List<String> = emptyList()
    actual suspend fun sms(limit: Int): List<String> = emptyList()
    actual suspend fun calendar(days: Int): List<String> = emptyList()
    actual fun notifications(): List<String> = emptyList()
}

actual object Geo {
    private var manager: CLLocationManager? = null // the system does not keep it alive
    private var delegate: Delegate? = null

    // The location manager calls back on the thread that made it, which needs a run loop: the main one.
    actual suspend fun current(): GeoPoint? = withContext(Dispatchers.Main) {
        val answer = CompletableDeferred<GeoPoint?>()
        val m = CLLocationManager()
        val d = Delegate(answer)
        manager = m
        delegate = d
        m.desiredAccuracy = kCLLocationAccuracyHundredMeters
        m.delegate = d // iOS answers with the current permission right away
        withTimeoutOrNull(30_000) { answer.await() }.also {
            m.delegate = null
            manager = null
            delegate = null
        }
    }

    actual suspend fun address(point: GeoPoint, language: String): GeoAddress? = withContext(Dispatchers.Main) {
        val answer = CompletableDeferred<GeoAddress?>()
        CLGeocoder().reverseGeocodeLocation(
            CLLocation(latitude = point.lat, longitude = point.lon),
            preferredLocale = NSLocale(localeIdentifier = language),
        ) { places, _ ->
            val place = places?.firstOrNull() as? CLPlacemark
            val city = place?.locality ?: place?.subAdministrativeArea
            answer.complete(
                city?.let {
                    val street = listOfNotNull(place?.subThoroughfare, place?.thoroughfare).joinToString(" ")
                    val town = listOfNotNull(place?.postalCode, it).joinToString(" ")
                    val full = listOfNotNull(street.ifEmpty { null }, town, place?.country).joinToString(", ")
                    GeoAddress(it, place?.country, full)
                },
            )
        }
        withTimeoutOrNull(6_000) { answer.await() }
    }

    private class Delegate(private val answer: CompletableDeferred<GeoPoint?>) : NSObject(), CLLocationManagerDelegateProtocol {
        override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
            when (manager.authorizationStatus) {
                kCLAuthorizationStatusNotDetermined -> manager.requestWhenInUseAuthorization()
                kCLAuthorizationStatusDenied, kCLAuthorizationStatusRestricted -> answer.complete(null)
                else -> manager.requestLocation()
            }
        }

        override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
            val place = didUpdateLocations.lastOrNull() as? CLLocation ?: return
            answer.complete(place.coordinate.useContents { GeoPoint(latitude, longitude) })
        }

        override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
            answer.complete(null)
        }
    }
}

actual fun totalRamGb(): Double? = NSProcessInfo.processInfo.physicalMemory.toDouble() / (1024.0 * 1024 * 1024)
