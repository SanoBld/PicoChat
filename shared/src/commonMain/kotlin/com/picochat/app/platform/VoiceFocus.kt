package com.picochat.app.platform

/** While the app listens or speaks, the music and videos of the other apps pause, as with any assistant. */
expect object VoiceFocus {
    fun take()
    /** Waits a moment: between two turns of a conversation the music must not come back. */
    fun drop()
}
