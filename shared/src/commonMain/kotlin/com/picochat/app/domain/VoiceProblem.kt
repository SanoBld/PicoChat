package com.picochat.app.domain

import com.picochat.app.l10n.tr
import com.picochat.app.platform.MicAccess

/** Why PicoChat cannot hear the person, and so what would help. */
enum class VoiceProblem(private val key: String) {
    /** The app is not allowed to use the microphone. */
    Microphone("vm_err_mic"),
    /** The recognizer of the phone does not answer and PicoChat's own is not downloaded. */
    Recognition("vm_err_asr"),
    /** Something else holds the microphone, or the recognizer failed. */
    Listening("vm_err_listen"),
    /** No AI to answer. */
    Model("no_model_title"),
    ;

    /** With the code of the system when there is one: it is what tells the cause on a phone we cannot see. */
    val message: String
        get() = tr(key) + VoiceInput.lastError.takeIf { it != 0 && this != Model && this != Microphone }?.let { " (code $it)" }.orEmpty()

    companion object {
        /** Called right after the microphone could not be used. */
        fun ofFailure(): VoiceProblem = when {
            MicAccess.denied() -> Microphone
            SherpaModels.supported && !SherpaModels.hasAsr() -> Recognition
            else -> Listening
        }
    }
}
