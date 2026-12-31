package com.picochat.app.platform

/** What the AI can read on the phone, when the person allows it. */
enum class PhoneSource { CONTACTS, SMS, CALENDAR, NOTIFICATIONS }

/** Contacts, text messages, calendar and notifications. Android only: elsewhere [supported] is false. */
expect object PhoneData {
    val supported: Boolean

    /** Real state of the system permission. */
    fun granted(source: PhoneSource): Boolean

    /**
     * Asks the permission. For [PhoneSource.NOTIFICATIONS] it opens the Android settings page and returns
     * false: the person comes back once it is granted.
     */
    suspend fun request(source: PhoneSource): Boolean

    /** Name and number, for names that contain one of [names] (all when empty). */
    suspend fun contacts(names: List<String>): List<String>
    suspend fun sms(limit: Int): List<String>
    suspend fun calendar(days: Int): List<String>
    /** Newest first. Kept in memory only, never written to disk. */
    fun notifications(): List<String>
}

data class GeoPoint(val lat: Double, val lon: Double)

/** A position turned into words. */
data class GeoAddress(val city: String, val country: String?, val address: String?)

/** Position of the device, from the location service of the system (GPS, Wi-Fi, cell network). */
expect object Geo {
    /** Asks the permission. Null when refused, turned off, too slow or not available. */
    suspend fun current(): GeoPoint?

    /** The address found by the system itself (phones). Null when it has no such service or finds nothing. */
    suspend fun address(point: GeoPoint, language: String): GeoAddress?
}

/** Total memory in GB, null when the system does not tell. */
expect fun totalRamGb(): Double?
