package com.picochat.app.platform

import com.picochat.app.util.Downsampler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.util.Base64
import java.util.Locale
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine
import kotlin.concurrent.thread

private val regions = mapOf("en" to "US", "fr" to "FR", "es" to "ES", "de" to "DE")

/** The region of the computer when it speaks [lang] ("fr-CA"), else the main one ("fr-FR"). */
private fun regionFor(lang: String): String {
    val device = Locale.getDefault()
    return if (device.language == lang && device.country.isNotEmpty()) device.country else regions[lang] ?: "US"
}

/** Uses the speech command that comes with each system. The text goes through the standard input, never the command line. */
actual object SystemTts {
    @Volatile
    private var running: Process? = null

    @Volatile
    private var stopped = false

    actual suspend fun speak(text: String, lang: String, speed: Float): Boolean = withContext(Dispatchers.IO) {
        stopped = false
        for (command in commands(lang, speed)) {
            if (runInterruptible { run(command, text) }) return@withContext true
            if (stopped) return@withContext true
        }
        false
    }

    private fun run(command: List<String>, text: String): Boolean {
        val p = runCatching {
            ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        }.getOrNull() ?: return false // command not installed
        running = p
        return try {
            runCatching { p.outputStream.use { it.write(text.encodeToByteArray()) } }
            p.waitFor() == 0
        } finally {
            p.destroy()
            running = null
        }
    }

    private fun commands(lang: String, speed: Float): List<List<String>> = when (desktopOs) {
        DesktopOs.MAC -> listOf(listOf("say") + macVoice(lang)?.let { listOf("-v", it) }.orEmpty() + rate(speed, "-r", 175 * speed) + listOf("-f", "-"))
        DesktopOs.WINDOWS -> listOf(windowsCommand(lang, speed))
        DesktopOs.LINUX -> listOf(
            listOf("spd-say", "-w", "-e", "-l", lang) + rate(speed, "-r", (speed - 1) * 100), // the voice chosen in the system settings
            listOf("espeak-ng", "-v", lang, "--stdin") + rate(speed, "-s", 175 * speed),
            listOf("espeak", "-v", lang, "--stdin") + rate(speed, "-s", 175 * speed),
        )
    }

    /** At the normal speed, the one chosen in the system settings stays. */
    private fun rate(speed: Float, option: String, value: Float) = if (speed == 1f) emptyList() else listOf(option, "${value.toInt()}")

    private fun windowsCommand(lang: String, speed: Float): List<String> {
        val script = """
            Add-Type -AssemblyName System.Speech
            ${'$'}s = New-Object System.Speech.Synthesis.SpeechSynthesizer
            try { ${'$'}s.SelectVoiceByHints('NotSet', 'NotSet', 0, [Globalization.CultureInfo]'$lang-${regionFor(lang)}') } catch {}
            ${'$'}s.Rate = ${((speed - 1) * 10).toInt()}
            ${'$'}r = New-Object IO.StreamReader([Console]::OpenStandardInput(), [Text.Encoding]::UTF8)
            ${'$'}s.Speak(${'$'}r.ReadToEnd())
        """.trimIndent()
        return listOf(
            "powershell", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
            "-EncodedCommand", Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE)),
        )
    }

    /** "Thomas              fr_FR    # Bonjour" : the voice of the region first, then of the language. */
    private fun macVoice(lang: String): String? = runCatching {
        val p = ProcessBuilder("say", "-v", "?").start()
        val lines = p.inputStream.bufferedReader().readLines()
        val voice = Regex("^(.+?)\\s+([a-z]{2,3})[_-](\\w+)\\s+#")
        val all = lines.mapNotNull { voice.find(it)?.destructured }.filter { (_, l, _) -> l == lang }
        val region = regionFor(lang)
        (all.firstOrNull { (_, _, r) -> r == region } ?: all.firstOrNull())?.component1()
    }.getOrNull()

    actual fun stop() {
        stopped = true
        val p = running ?: return
        p.destroy()
        // the speech service of Linux goes on after the command: tell it to be quiet
        if (desktopOs == DesktopOs.LINUX) runCatching { ProcessBuilder("spd-say", "-S").start() }
    }
}

/** Desktop systems have no speech recognizer that an app can use: the offline model does the work. */
actual object MicAccess {
    actual fun denied() = false
    actual fun openSettings() = Unit
}

actual object SystemStt {
    actual suspend fun start(lang: String, listener: SystemSttListener) = false
    actual fun stop() = Unit
    actual fun cancel() = Unit
}

private fun pcm(rate: Int) = AudioFormat(rate.toFloat(), 16, 1, true, false)

actual class MicRecorder {
    @Volatile
    private var running = false

    actual suspend fun start(cancelEcho: Boolean, onAudio: (FloatArray) -> Unit): Boolean = withContext(Dispatchers.IO) {
        // some sound cards only record at 48 or 44.1 kHz
        val line = listOf(MIC_SAMPLE_RATE, 48_000, 44_100).firstNotNullOfOrNull(::openLine) ?: return@withContext false
        val rate = line.format.sampleRate.toDouble()
        val downsampler = Downsampler(rate, MIC_SAMPLE_RATE.toDouble())
        running = true
        thread(name = "pico-mic", isDaemon = true) {
            val buf = ByteArray(rate.toInt() / 16 * 2)
            line.start()
            while (running) {
                val n = line.read(buf, 0, buf.size)
                if (n <= 0) break
                onAudio(downsampler.process(toFloats(buf, n)))
            }
            line.stop()
            line.close()
        }
        true
    }

    private fun openLine(rate: Int): TargetDataLine? = runCatching {
        val format = pcm(rate)
        val line = AudioSystem.getLine(DataLine.Info(TargetDataLine::class.java, format)) as TargetDataLine
        line.open(format, rate / 2 * 2)
        line
    }.getOrNull()

    actual fun stop() {
        running = false
    }
}

/** 16-bit little endian samples to -1..1. */
internal fun toFloats(bytes: ByteArray, length: Int): FloatArray =
    FloatArray(length / 2) { ((bytes[it * 2 + 1].toInt() shl 8) or (bytes[it * 2].toInt() and 0xFF)) / 32768f }

actual object AudioOut {
    @Volatile
    private var playing: SourceDataLine? = null

    actual suspend fun play(samples: FloatArray, sampleRate: Int) = runInterruptible(Dispatchers.IO) {
        val bytes = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = (samples[i].coerceIn(-1f, 1f) * 32767).toInt()
            bytes[i * 2] = v.toByte()
            bytes[i * 2 + 1] = (v shr 8).toByte()
        }
        val format = pcm(sampleRate)
        val line = runCatching {
            (AudioSystem.getLine(DataLine.Info(SourceDataLine::class.java, format)) as SourceDataLine).apply { open(format, sampleRate / 5 * 2) }
        }.getOrNull() ?: return@runInterruptible // no speaker
        playing = line
        try {
            line.start()
            var at = 0
            while (playing === line && at < bytes.size) at += line.write(bytes, at, minOf(sampleRate / 10 * 2, bytes.size - at))
            if (playing === line) line.drain()
        } finally {
            if (playing === line) playing = null
            line.close()
        }
    }

    actual fun stop() {
        val line = playing
        playing = null
        line?.stop()
        line?.flush()
    }
}
