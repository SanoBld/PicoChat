package com.picochat.app.platform

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.picochat.app.util.AndroidContext

actual object VoiceFocus {
    private const val LINGER_MS = 1_500L
    private val main = Handler(Looper.getMainLooper())
    private var held: AudioFocusRequest? = null // main thread only

    private val audio get() = AndroidContext.app.getSystemService(AudioManager::class.java)

    private val release = Runnable {
        held?.let { audio.abandonAudioFocusRequest(it) }
        held = null
    }

    actual fun take() {
        main.post {
            main.removeCallbacks(release)
            if (held != null) return@post
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                // Another app takes the sound back (a call, a video): the next turn asks again.
                .setOnAudioFocusChangeListener({ if (it == AudioManager.AUDIOFOCUS_LOSS) held = null }, main)
                .build()
            if (audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) held = request
        }
    }

    actual fun drop() {
        main.post {
            main.removeCallbacks(release)
            main.postDelayed(release, LINGER_MS)
        }
    }
}
