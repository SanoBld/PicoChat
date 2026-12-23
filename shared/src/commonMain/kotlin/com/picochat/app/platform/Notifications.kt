// The notifications of LastStats (system/SystemHost.kt), with the kinds and buttons PicoChat needs.
package com.picochat.app.platform

/** Kinds of notifications. The person can switch each one off in the Android settings. */
enum class NotifChannel(val id: String) {
    /** Progress of a download. */
    Download("pc_download"),
    /** A download is over: ready, failed or paused. */
    Done("pc_download_done"),
    Answer("pc_answer"),
    /** The sync or an answer keeps the app alive. */
    Background("pc_background"),
}

object NotifId {
    /** The one that keeps the app alive. */
    const val RUNNING = 4001
    /** The window was closed during some work. */
    const val FINISHING = 4002
    const val TEST = 4099

    /** Stable id: the notifications of two downloads or two chats never replace each other. */
    fun of(target: String): Int = 10_000 + (target.hashCode() and 0x7FFFFFF)
}

/** Buttons under a notification. [target] of the notification says what they act on. */
enum class NotifAction(val id: String) {
    Pause("pause"),
    Resume("resume"),
    Retry("retry"),
    Cancel("cancel"),
    /** Stops the answer being written. */
    Stop("stop"),
    /** Chat with the model that was downloaded. */
    Chat("chat"),
    /** Tap on the notification of an answer. */
    OpenChat("open_chat");

    /** The button shows the app. The others work without opening it. */
    val opensApp: Boolean get() = this == Chat || this == OpenChat

    companion object {
        fun of(id: String?): NotifAction? = entries.firstOrNull { it.id == id }
    }
}

/** Everything a platform needs to show one notification. */
data class NotificationSpec(
    val id: Int,
    val channel: NotifChannel,
    val title: String,
    val body: String,
    val actions: List<NotifAction> = emptyList(),
    /** What a tap does, besides opening the app. */
    val tap: NotifAction? = null,
    /** Download or chat it is about. */
    val target: String = "",
    val ongoing: Boolean = false,
    /** 0 to 100, -1 = no progress bar. */
    val progress: Int = -1,
    /** Moving bar: the end is not known. */
    val indeterminate: Boolean = false,
) {
    val hasProgress: Boolean get() = progress >= 0 || indeterminate
}

/** The notifications of the system: Android, iPhone, Windows, macOS and Linux each show them their own way. */
expect object SystemNotifications {
    val supported: Boolean

    /** [showRunning] keeps the app alive as long as needed (Android foreground service). */
    val keepsAlive: Boolean

    /** The system can show the progress of a download outside the app (notification, taskbar, Dock). */
    val showsProgress: Boolean

    fun hasPermission(): Boolean

    /** Asks the person when the system still allows it. True when notifications are allowed at the end. */
    suspend fun requestPermission(): Boolean

    /** Opens the notification settings of the app, for the person who refused. False when there is no such page. */
    fun openSettings(): Boolean

    fun post(spec: NotificationSpec)
    fun cancel(id: Int)

    /** Starts or updates what shows that something is running. One at a time. */
    fun showRunning(spec: NotificationSpec)
    fun stopRunning()
}
