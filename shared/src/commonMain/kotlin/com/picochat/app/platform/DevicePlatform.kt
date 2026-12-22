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

/** Android foreground service: keeps the app alive with a notification. Does nothing elsewhere. */
expect object KeepAlive {
    val supported: Boolean

    /** Android 13+ asks before showing notifications. True when allowed. */
    suspend fun requestNotifications(): Boolean

    /** [percent]: 0 to 100 = bar, [PERCENT_UNKNOWN] = moving bar, [PERCENT_NO_BAR] = no bar. Starts or updates. */
    fun show(title: String, text: String, percent: Int)
    fun stop()

    /** Separate notification that stays: "finished" or "failed". */
    fun done(title: String, text: String)
}

const val PERCENT_UNKNOWN = -1
const val PERCENT_NO_BAR = -2

data class GeoPoint(val lat: Double, val lon: Double)

/** Position of the device (GPS or network). */
expect object Geo {
    /** Asks the permission. Null when refused, turned off, too slow or not available. */
    suspend fun current(): GeoPoint?
}

/** Total memory in GB, null when the system does not tell. */
expect fun totalRamGb(): Double?
