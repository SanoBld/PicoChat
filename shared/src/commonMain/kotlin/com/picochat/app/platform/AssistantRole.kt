package com.picochat.app.platform

/** The assistant of the phone: the app that answers the long press on the power button. Android only. */
expect object AssistantRole {
    val supported: Boolean

    /** PicoChat is the assistant of this phone. */
    fun held(): Boolean

    /** Opens the system page where the person chooses the assistant: Android lets no app change it by itself. */
    fun openSettings()
}
