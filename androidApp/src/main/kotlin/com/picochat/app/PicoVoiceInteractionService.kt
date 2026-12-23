package com.picochat.app

import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession

/** Android keeps this service running while PicoChat is the assistant of the phone. */
class PicoVoiceInteractionService : VoiceInteractionService() {
    /** Assistant shortcut of the lock screen: the same card, over the lock screen. */
    override fun onLaunchVoiceAssistFromKeyguard() = showSession(Bundle(), VoiceInteractionSession.SHOW_WITH_ASSIST)
}
