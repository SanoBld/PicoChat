package com.picochat.app.domain

import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.Strings
import com.picochat.app.l10n.tr
import com.picochat.app.platform.VoiceFocus
import com.picochat.app.util.nowMillis
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/**
 * A conversation out loud in one chat, for the voice mode and for the Android assistant: [listen], [answer], and again.
 * One user of the microphone at a time.
 */
class VoiceTalk(private val chatId: String, private val model: () -> String = { "" }) {
    enum class Phase { Idle, Listening, Thinking, Speaking }

    sealed interface Heard {
        /** "" when nothing could be understood. */
        data class Words(val text: String) : Heard
        /** Nobody spoke for a while: the microphone is closed. */
        data object Silence : Heard
        /** No microphone, or no speech recognition on this device. */
        data object Unavailable : Heard
    }

    private val _phase = MutableStateFlow(Phase.Idle)
    val phase: StateFlow<Phase> = _phase
    private val _heard = MutableStateFlow("")
    /** What the person is saying, then the question being answered. */
    val heard: StateFlow<String> = _heard
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    /** The answer, sentence by sentence, as it is read. */
    val lines: StateFlow<List<String>> = _lines
    private val _line = MutableStateFlow(-1)
    /** Number of the sentence being read, -1 when none is. */
    val line: StateFlow<Int> = _line
    private val _hasVoice = MutableStateFlow(true)
    /** False once this device turned out to have no voice: the answers can only be read. */
    val hasVoice: StateFlow<Boolean> = _hasVoice

    @Volatile
    private var interrupted = false

    @Volatile
    private var sendNow = false
    private var micOpen = false // left open while the app was speaking

    private fun move(to: Phase) {
        _phase.value = to
        if (to == Phase.Idle) VoiceFocus.drop() else VoiceFocus.take()
    }

    /** Loads what the conversation needs while the person is still speaking. */
    suspend fun prepare() {
        ChatService.prepare(model())
        VoiceService.prepare()
    }

    /** Waits for the person to say something. Their turn ends after a silence that depends on what was said (see [TurnEnd]). */
    suspend fun listen(patienceMs: Long): Heard {
        sendNow = false
        move(Phase.Listening)
        if (!micOpen && !VoiceInput.start()) return unavailable()
        micOpen = false
        val began = nowMillis()
        while (true) {
            delay(POLL_MS)
            val now = VoiceInput.transcript.value.trim()
            if (now.isNotEmpty()) _heard.value = now
            if (sendNow || (now.isNotEmpty() && VoiceInput.silenceMs() >= TurnEnd.wait(now))) break
            if (now.isNotEmpty()) continue
            if (!VoiceInput.listening.value) return unavailable() // the system gave up
            if (nowMillis() - began > patienceMs && VoiceInput.silenceMs() > 0) {
                VoiceInput.cancel()
                move(Phase.Idle)
                return Heard.Silence
            }
        }
        move(Phase.Thinking)
        val text = VoiceInput.stop().trim() // the last words arrive while it closes
        if (text.isNotEmpty()) _heard.value = text
        return Heard.Words(text)
    }

    private fun unavailable(): Heard {
        move(Phase.Idle)
        return Heard.Unavailable
    }

    /** Ends the turn of the person without waiting for the silence. */
    fun finishTurn() {
        sendNow = true
    }

    /** Asks [text] and reads the answer while it is written. Returns at its end. False when nothing could be asked. */
    suspend fun answer(text: String, files: List<Attachment> = emptyList()): Boolean = coroutineScope {
        interrupted = false
        _heard.value = text
        _lines.value = emptyList()
        _line.value = -1
        move(Phase.Thinking)
        val before = ChatStore.get(chatId)?.messages?.size ?: 0
        ChatService.send(chatId, text, files, model(), spoken = true)
        fun messages() = ChatStore.get(chatId)?.messages.orEmpty().drop(before)
        if (messages().isEmpty()) {
            move(Phase.Idle)
            return@coroutineScope false
        }
        fun writing() = ChatService.generatingChatId.value == chatId
        val parts = Channel<String>(Channel.UNLIMITED)
        val voice = launch {
            val spoke = VoiceService.speakParts(VOICE_ID, parts) {
                _line.value = it
                move(Phase.Speaking)
            }
            if (!spoke) _hasVoice.value = false
        }
        fun say(part: String) {
            _lines.value += SpokenText.clean(part, Strings.lang).ifEmpty { return }
            parts.trySend(part)
        }
        val bargeIn = Prefs.voiceBargeIn.value && VoiceInput.start(spokenByApp = { _lines.value.joinToString(" ") })
        micOpen = bargeIn
        var said = 0
        var written = false
        while (!interrupted) {
            if (!written) {
                val finished = !writing() // read before the text: nothing can be added after it
                val message = messages().lastOrNull { it.role == ChatRole.ASSISTANT }
                val reply = speakable(message?.text.orEmpty())
                said = minOf(said, reply.length)
                val next = nextSentence(reply.substring(said), finished, first = said == 0)
                if (next != null) {
                    said += next.length
                    say(next)
                    continue
                }
                if (finished) {
                    if (message?.failed == true) say(tr("vm_failed"))
                    written = true
                    parts.close()
                }
            } else if (!voice.isActive) {
                break
            }
            if (bargeIn && VoiceInput.transcript.value.isNotBlank()) interrupt()
            delay(POLL_MS)
        }
        voice.cancel()
        _line.value = -1
        while (writing()) delay(POLL_MS) // stopped: the engine must be free before the next question
        move(Phase.Idle)
        true
    }

    /** Stops the answer, written and spoken. */
    fun interrupt() {
        interrupted = true
        ChatService.stop()
        VoiceService.stop()
    }

    /** Closes the microphone and stops the voice. The conversation can go on with [listen]. */
    suspend fun close() {
        micOpen = false
        VoiceInput.cancel()
        move(Phase.Idle)
    }

    private companion object {
        const val VOICE_ID = "voice-talk"
        const val POLL_MS = 60L
    }
}
