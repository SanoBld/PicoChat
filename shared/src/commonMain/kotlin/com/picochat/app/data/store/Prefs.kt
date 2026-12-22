package com.picochat.app.data.store

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.picochat.app.data.model.AppJson
import com.picochat.app.util.Disk
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** One saved setting. Reading [value] inside a composable makes the UI follow changes. */
abstract class Pref<T>(val key: String, val default: T) {
    var value: T by mutableStateOf(default)
        private set

    internal abstract fun decode(e: JsonElement): T?
    internal abstract fun encode(v: T): JsonElement

    fun set(v: T) {
        value = v
        Prefs.put(key, encode(v))
    }

    fun resetToDefault() = set(default)

    internal fun loadFrom(m: Map<String, JsonElement>) {
        value = m[key]?.let { runCatching { decode(it) }.getOrNull() } ?: default
    }
}

class StringPref(key: String, default: String) : Pref<String>(key, default) {
    override fun decode(e: JsonElement) = e.jsonPrimitive.contentOrNull
    override fun encode(v: String): JsonElement = JsonPrimitive(v)
}

class BoolPref(key: String, default: Boolean) : Pref<Boolean>(key, default) {
    override fun decode(e: JsonElement) = e.jsonPrimitive.booleanOrNull
    override fun encode(v: Boolean): JsonElement = JsonPrimitive(v)
}

class IntPref(key: String, default: Int) : Pref<Int>(key, default) {
    override fun decode(e: JsonElement) = e.jsonPrimitive.intOrNull
    override fun encode(v: Int): JsonElement = JsonPrimitive(v)
}

class LongPref(key: String, default: Long) : Pref<Long>(key, default) {
    override fun decode(e: JsonElement) = e.jsonPrimitive.longOrNull
    override fun encode(v: Long): JsonElement = JsonPrimitive(v)
}

class DoublePref(key: String, default: Double) : Pref<Double>(key, default) {
    override fun decode(e: JsonElement) = e.jsonPrimitive.doubleOrNull
    override fun encode(v: Double): JsonElement = JsonPrimitive(v)
}

const val DEFAULT_HF_ENDPOINT = "https://huggingface.co"
const val DEFAULT_SYSTEM_PROMPT =
    "You are Pico, the helpful, concise and friendly assistant of the PicoChat app, running entirely on the user's device."

/** All app settings, stored in prefs.json. Call [load] once at startup. */
object Prefs {
    private val all = mutableListOf<Pref<*>>()
    private var raw = mutableMapOf<String, JsonElement>()

    private fun <T : Pref<*>> reg(p: T): T {
        all += p
        return p
    }

    /** "system", "light" or "dark". */
    val themeMode = reg(StringPref("themeMode", "system"))
    val accent = reg(IntPref("accent", 0xFF0F766E.toInt()))
    /** Language code, "" = follow the system. */
    val locale = reg(StringPref("locale", ""))
    val userName = reg(StringPref("userName", ""))
    val systemPrompt = reg(StringPref("systemPrompt", DEFAULT_SYSTEM_PROMPT))
    val temperature = reg(DoublePref("temperature", 0.7))
    val maxTokens = reg(IntPref("maxTokens", 1024))
    val contextSize = reg(IntPref("contextSize", 4096))
    /** "auto", "short", "medium" or "long". */
    val answerLength = reg(StringPref("answerLength", "auto"))
    val autoTitle = reg(BoolPref("autoTitle", true))
    val activeModelId = reg(StringPref("activeModelId", ""))
    val hfEndpoint = reg(StringPref("hfEndpoint", DEFAULT_HF_ENDPOINT))
    val hfToken = reg(StringPref("hfToken", ""))
    /** Material You: colours taken from the wallpaper (Android 12+). */
    val dynamicColor = reg(BoolPref("dynamicColor", true))
    /** Colour algorithm for the accent colour: tonalSpot, vibrant, expressive, neutral, rainbow, fruitSalad, monochrome. */
    val paletteStyle = reg(StringPref("paletteStyle", "tonalSpot"))
    /** Pure black background in dark mode (OLED). */
    val pureBlack = reg(BoolPref("pureBlack", false))
    /** GoogleSansFlex, Inter, Roboto, OpenSans or SpaceGrotesk. */
    val appFont = reg(StringPref("appFont", "GoogleSansFlex"))
    /** Answers shown in a rounded card, code in boxes. */
    val boxedAnswers = reg(BoolPref("boxedAnswers", true))
    val introDone = reg(BoolPref("introDone", false))
    val memoryEnabled = reg(BoolPref("memoryEnabled", true))
    /** How many memories are sent to the model (0 = all). */
    val memoryLimit = reg(IntPref("memoryLimit", 25))

    // ---- How the AI answers
    val streamResponses = reg(BoolPref("streamResponses", true))
    val sendOnEnter = reg(BoolPref("sendOnEnter", true))
    /** Understand "go to max", "turn off web search"... typed in a message. */
    val autoCommands = reg(BoolPref("autoCommands", true))
    /** "auto", "on" or "off": a private analysis pass before the answer. */
    val reasoningMode = reg(StringPref("reasoningMode", "auto"))
    val ultraMode = reg(BoolPref("ultraMode", false))
    /** No limit on length, reasoning, memories and sources. */
    val unlimited = reg(BoolPref("unlimited", false))
    val showSteps = reg(BoolPref("showSteps", true))
    val stepsOpen = reg(BoolPref("stepsOpen", true))
    val autoSpeak = reg(BoolPref("autoSpeak", false))
    /** Tokens per second, timings and the full prompt under each answer. */
    val devMode = reg(BoolPref("devMode", false))

    // ---- Web search
    /** Globe button: search the web for every message. */
    val webSearch = reg(BoolPref("webSearch", false))
    /** The model may decide by itself to search. */
    val webAuto = reg(BoolPref("webAuto", true))
    /** Ask before any internet use (web, weather, scores, maps). */
    val webAsk = reg(BoolPref("webAsk", true))
    /** 0 = no limit. */
    val webMaxSources = reg(IntPref("webMaxSources", 8))
    /** duckduckgo, bing, google or mojeek. */
    val searchEngine = reg(StringPref("searchEngine", "duckduckgo"))

    // ---- Context given to the AI
    val contextTime = reg(BoolPref("contextTime", true))
    val locationEnabled = reg(BoolPref("locationEnabled", false))
    /** City typed by hand, "" = use the device position. */
    val cityManual = reg(StringPref("cityManual", ""))

    // ---- Cloud AI (optional, off by default): accounts are in CloudStore
    val cloudEnabled = reg(BoolPref("cloudEnabled", false))
    /** "cloud:<account>/<model>", "" = local model. */
    val activeCloud = reg(StringPref("activeCloud", ""))
    val cloudCtxMemory = reg(BoolPref("cloudCtxMemory", true))
    val cloudCtxTime = reg(BoolPref("cloudCtxTime", true))
    val cloudCtxLocation = reg(BoolPref("cloudCtxLocation", false))
    val cloudCtxFiles = reg(BoolPref("cloudCtxFiles", true))
    val cloudCtxWeb = reg(BoolPref("cloudCtxWeb", true))
    val cloudCtxDevice = reg(BoolPref("cloudCtxDevice", false))
    /** Messages of history sent to the cloud (0 = all). */
    val cloudHistory = reg(IntPref("cloudHistory", 40))

    /** When the memory list last changed on any device (ms): the newest list wins in a sync. */
    internal val memoryModifiedAt = reg(LongPref("memoryModifiedAt", 0L))

    /** Called after a setting changed (device sync listens here). */
    internal var onChange: ((key: String) -> Unit)? = null

    /** A setting by its key, null when this version does not have it. */
    fun find(key: String): Pref<*>? = all.firstOrNull { it.key == key }

    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        Disk.readText(file())?.let { txt ->
            runCatching { AppJson.decodeFromString<Map<String, JsonElement>>(txt) }.getOrNull()?.let { raw = it.toMutableMap() }
        }
        all.forEach { it.loadFrom(raw) }
    }

    fun resetAppearance() {
        listOf(themeMode, accent, dynamicColor, boxedAnswers).forEach { it.resetToDefault() }
        paletteStyle.resetToDefault()
        pureBlack.resetToDefault()
        appFont.resetToDefault()
    }

    fun resetChatSettings() {
        listOf(systemPrompt, temperature, maxTokens, contextSize, answerLength).forEach { it.resetToDefault() }
        listOf(
            streamResponses, autoCommands, reasoningMode, ultraMode, unlimited, showSteps, stepsOpen, autoSpeak,
            webSearch, webAuto, webAsk, webMaxSources, searchEngine,
        ).forEach { it.resetToDefault() }
    }

    fun resetAll() = all.forEach { it.resetToDefault() }

    internal fun put(key: String, v: JsonElement) {
        raw[key] = v
        runCatching { Disk.writeAtomic(file(), AppJson.encodeToString(raw.toMap())) }
        onChange?.invoke(key)
    }

    private fun file() = Disk.dir("data") + "/prefs.json"
}
