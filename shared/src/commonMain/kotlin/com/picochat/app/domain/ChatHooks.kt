package com.picochat.app.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where the person is, as precise as the source allows. */
data class Place(
    /** "Mulhouse, France" */
    val label: String,
    val city: String = "",
    /** Street address of the device position. */
    val address: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
)

/** Something read on the device for the AI. [step] is the translation key of the timeline step. */
data class DeviceNote(val text: String, val step: String, val detail: String)

/** What the chat needs from the device services (location, phone data, voice). They set these at startup. */
object ChatHooks {
    /** Last known place, null when unknown. */
    var place: () -> Place? = { null }
    /** Looks for the position again. */
    var refreshPlace: suspend () -> Place? = { null }
    /** Contacts, messages, calendar... when the question is about them and access is allowed. */
    var deviceData: suspend (question: String) -> DeviceNote? = { null }
    /** Reads an answer aloud (setting "read answers"). */
    var speak: (messageId: String, text: String) -> Unit = { _, _ -> }
    var stopSpeaking: () -> Unit = {}
}

/**
 * "PicoChat wants to use the internet: allow?" The UI collects [request], shows it and calls [answer].
 * Nobody listening = refused, so the app stays offline.
 */
object NetGate {
    private val _request = MutableStateFlow<String?>(null)
    /** What would be sent, or null when nothing is asked. */
    val request: StateFlow<String?> = _request

    private val reply = MutableStateFlow<Boolean?>(null)
    private val one = Mutex()

    suspend fun ask(what: String): Boolean = one.withLock {
        if (_request.subscriptionCount.value == 0) return@withLock false
        reply.value = null
        _request.value = what
        try {
            reply.first { it != null } == true
        } finally {
            _request.value = null
        }
    }

    fun answer(allow: Boolean) {
        reply.value = allow
    }
}
