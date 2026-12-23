package com.picochat.app.platform

/**
 * Prepares a sentence for the speech recognition. The voice detector notices a voice a little late, so the first sound of a sentence was
 * lost: it is taken back from the last seconds of audio, kept here. Not thread safe.
 */
internal class SpeechFrame(whisper: Boolean) {
    private val tailShare = if (whisper) 0.3f else 0f

    private val recent = FloatArray(MIC_SAMPLE_RATE * 30)
    private var total = 0 // samples given since the last [reset], as the detector counts them

    fun add(samples: FloatArray) {
        for (v in samples) recent[total++ % recent.size] = v
    }

    fun reset() {
        total = 0
    }

    /**
     * [speech] starts at the sample [start]. A silence follows it, longer for Whisper: sherpa-onnx only lets
     * it write 6 pieces of words per second of sound, and the end of a short or fast sentence was missing.
     */
    fun around(start: Int, speech: FloatArray): FloatArray {
        val from = maxOf(0, start - LEAD, total - recent.size)
        val lead = (start - from).coerceIn(0, LEAD)
        val out = FloatArray(MARGIN + lead + speech.size + (speech.size * tailShare).toInt() + TAIL)
        for (i in 0 until lead) out[MARGIN + i] = recent[(from + i) % recent.size]
        speech.copyInto(out, MARGIN + lead)
        return out
    }

    private companion object {
        const val LEAD = MIC_SAMPLE_RATE * 3 / 10
        const val MARGIN = MIC_SAMPLE_RATE / 10
        const val TAIL = MIC_SAMPLE_RATE / 2
    }
}
