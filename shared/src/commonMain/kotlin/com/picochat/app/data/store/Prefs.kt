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

    /** The app chooses the value for the AI and the device in use (domain/Tuning.kt) until the person sets one. */
    var isAuto: Boolean by mutableStateOf(false)
        private set
    internal var canBeAuto = false

    internal abstract fun decode(e: JsonElement): T?
    internal abstract fun encode(v: T): JsonElement

    fun set(v: T) {
        value = v
        isAuto = false
        Prefs.put(key, encode(v))
    }

    fun resetToDefault() {
        if (!canBeAuto) return set(default)
        value = default
        isAuto = true
        Prefs.put(key, null)
    }

    internal fun loadFrom(m: Map<String, JsonElement>) {
        value = m[key]?.let { runCatching { decode(it) }.getOrNull() } ?: default
        isAuto = canBeAuto && key !in m
    }
}

class StringPref(key: String, default: String) : Pref<String>(key, default) {
    override fun decode(e: JsonElement) = e.jsonPrimitive.contentOrNull
    override fun encode(v: String): JsonElement = JsonPrimitive(v)
}

/** Accent colour: a key of the colour row ("purple") or "#RRGGBB". The first versions saved it as a number. */
class AccentPref(key: String, default: String) : Pref<String>(key, default) {
    override fun decode(e: JsonElement): String? {
        val p = e.jsonPrimitive
        if (p.isString) return p.contentOrNull
        return p.intOrNull?.let { "#" + (it and 0xFFFFFF).toString(16).padStart(6, '0').uppercase() }
    }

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

    /** A setting that is automatic until the person changes it. Read the value to use in domain/Tuning.kt, not here. */
    private fun <T : Pref<*>> auto(p: T): T {
        p.canBeAuto = true
        return reg(p)
    }

    /** "system", "light" or "dark". */
    val themeMode = reg(StringPref("themeMode", "system"))
    /** Named colour or "#RRGGBB". A random one is picked on the first launch. */
    val accent = reg(AccentPref("accent", "purple"))
    /** Language code, "" = follow the system. */
    val locale = reg(StringPref("locale", ""))
    val userName = reg(StringPref("userName", ""))
    val systemPrompt = reg(StringPref("systemPrompt", DEFAULT_SYSTEM_PROMPT))
    /** How much the AI works on an answer: "auto" or the id of an Effort (domain/Tuning.kt). */
    val effort = reg(StringPref("effort", "auto"))
    val temperature = auto(DoublePref("temperature", 0.7))
    val maxTokens = auto(IntPref("maxTokens", 1024))
    val contextSize = auto(IntPref("contextSize", 4096))

    // How the local models pick each word, for those who want to tune them.
    /** Keeps the words that share this part of the chances (1 = all). */
    val topP = auto(DoublePref("topP", 0.95))
    /** Keeps this many words (0 = all). */
    val topK = auto(IntPref("topK", 40))
    /** Drops the words this much less likely than the best one (0 = off). */
    val minP = auto(DoublePref("minP", 0.0))
    /** Above 1: avoids repeating the same words. */
    val repeatPenalty = auto(DoublePref("repeatPenalty", 1.0))
    /** The same seed gives the same answer to the same question. -1 = random. */
    val seed = reg(IntPref("seed", -1))
    /** Shows the settings above and those of the engine. */
    val advancedSettings = reg(BoolPref("advancedSettings", false))

    // Local engine, by hand. The default is always "the app chooses".
    /** Processor threads, 0 = automatic. */
    val engineThreads = reg(IntPref("engineThreads", 0))
    /** "auto" (a real graphics card), "on" (also the chip built into the processor) or "off". */
    val engineGpu = reg(StringPref("engineGpu", "auto"))
    /** Compresses the memory of the conversation: "auto", "on" or "off". */
    val engineKvCompress = reg(StringPref("engineKvCompress", "auto"))
    /** Minutes without a question after which the local model leaves the memory, 0 = never. */
    val engineIdleMinutes = auto(IntPref("engineIdleMinutes", 10))

    /** "auto", "short", "medium" or "long". */
    val answerLength = reg(StringPref("answerLength", "auto"))
    val autoTitle = reg(BoolPref("autoTitle", true))
    val activeModelId = reg(StringPref("activeModelId", ""))
    val hfEndpoint = reg(StringPref("hfEndpoint", DEFAULT_HF_ENDPOINT))
    val hfToken = reg(StringPref("hfToken", ""))
    /** Material You: colours taken from the wallpaper (Android 12+). */
    val dynamicColor = reg(BoolPref("dynamicColor", false))
    /** Pure black background in dark mode (OLED). */
    val pureBlack = reg(BoolPref("pureBlack", false))
    /** A key of FontCatalog (ui/theme), "" = the font of the system. */
    val appFont = reg(StringPref("appFont", "GoogleSansFlex"))
    /** Answers shown in a rounded card, code in boxes. */
    val boxedAnswers = reg(BoolPref("boxedAnswers", false))
    val introDone = reg(BoolPref("introDone", false))
    val memoryEnabled = reg(BoolPref("memoryEnabled", true))
    /** How many memories are sent to the model (0 = all). */
    val memoryLimit = auto(IntPref("memoryLimit", 30))

    // ── Same settings as the Flutter app: the name is the Flutter notifier's name ──

    // Appearance
    val colorHarmony = reg(StringPref("colorHarmony", "mono"))
    val textScale = reg(DoublePref("textScale", 1.0))
    val hapticFeedback = reg(BoolPref("hapticFeedback", true))
    /** Energy saving, switched on by hand. The other triggers are in "Style" below. */
    val ecoMode = reg(BoolPref("ecoMode", false))

    // ── Style, the same settings as LastStats ──
    /** Second accent for the dark theme or the night hours, "" = the same one. */
    val accentDark = reg(StringPref("accentDark", ""))
    val useDayNightAccent = reg(BoolPref("useDayNightAccent", false))
    val dayNightUseHours = reg(BoolPref("dayNightUseHours", false))
    val dayStartHour = reg(IntPref("dayStartHour", 7))
    val nightStartHour = reg(IntPref("nightStartHour", 20))
    /** Font file imported by the person, base64, so a backup carries it. */
    val customFontB64 = reg(StringPref("customFontB64", ""))
    val customFontName = reg(StringPref("customFontName", ""))
    /** mix, square, circle or shape:N. */
    val imageShape = reg(StringPref("imageShape", "mix"))
    val navLabels = reg(BoolPref("navLabels", true))
    /** Tab bar style (NavStyle): classic, floating, docked, pill or minimal. */
    val navStyle = reg(StringPref("navStyle", "classic"))
    /** "auto", "on" (side rail) or "off" (bottom bar). */
    val navLayout = reg(StringPref("navLayout", "auto"))
    val railCollapsed = reg(BoolPref("railCollapsed", true))
    /** What the menu becomes once reduced: "icons" or "hidden". */
    val railReduced = reg(StringPref("railReduced", "icons"))
    /** The list of chats beside the open one (wide windows). */
    val chatListCollapsed = reg(BoolPref("chatListCollapsed", false))
    /** What the list becomes once reduced: "strip" or "hidden". */
    val chatListReduced = reg(StringPref("chatListReduced", "strip"))
    /** Width of the list when open, in dp. */
    val chatListWidth = reg(IntPref("chatListWidth", 300))
    val motionBlur = reg(BoolPref("motionBlur", true))
    /** 0 full, 1 reduced, 2 none. */
    val animLevel = reg(IntPref("animLevel", 0))
    /** Mode for less powerful devices: "auto", "on" or "off". See LiteMode. */
    val liteMode = reg(StringPref("liteMode", "auto"))
    val ecoModeSystem = reg(BoolPref("ecoModeSystem", false))
    val ecoModeAuto = reg(BoolPref("ecoModeAuto", false))
    val ecoModeThreshold = reg(IntPref("ecoModeThreshold", 20))
    /** Tab opened at launch (AppTab.id): 0 is the main page, a new chat. */
    val startupTab = reg(IntPref("startupTab", 0))

    // Chat
    val streamResponses = reg(BoolPref("streamResponses", true))
    val sendOnEnter = reg(BoolPref("sendOnEnter", true))
    /** "auto", "on" or "off". */
    val reasoningMode = reg(StringPref("reasoningMode", "auto"))
    val showSteps = reg(BoolPref("showSteps", true))
    val stepsOpen = reg(BoolPref("stepsOpen", true))
    /** No limit on length, reasoning, memories and sources. */
    val unlimited = reg(BoolPref("unlimited", false))
    /** Proposes three questions after each answer: one more short text to write for the model. */
    val followUps = auto(BoolPref("followUps", false))
    /** Prompts written by the person, as JSON (see SavedPrompts). */
    val savedPrompts = reg(StringPref("savedPrompts", ""))
    /** Tokens per second and prompt viewer. */
    val devMode = reg(BoolPref("devMode", false))

    // Web and context
    /** "duckduckgo", "bing", "google" or "mojeek". */
    val searchEngine = reg(StringPref("searchEngine", "duckduckgo"))
    val webSearch = reg(BoolPref("webSearch", false))
    val webAuto = reg(BoolPref("webAuto", true))
    /** Ask before any internet use. */
    val webAsk = reg(BoolPref("webAsk", true))
    /** Web pages read for one answer (0 = no limit). */
    val webMaxSources = auto(IntPref("webMaxSources", 8))
    val autoCommands = reg(BoolPref("autoCommands", true))
    /** The chat says what the app changed for a message. The person can always ask. */
    val sayActions = reg(BoolPref("sayActions", true))
    val locationEnabled = reg(BoolPref("locationEnabled", false))
    val cityManual = reg(StringPref("cityManual", ""))
    val contextTime = reg(BoolPref("contextTime", true))

    // Voice and assistant
    /** "whisper" or "system". */
    val voiceEngine = reg(StringPref("voiceEngine", "whisper"))
    /** "tiny", "base" or "small". */
    val voiceModel = reg(StringPref("voiceModel", "base"))
    val voiceNeural = reg(BoolPref("voiceNeural", true))
    /** "slow", "normal" or "fast". */
    val voiceSpeed = reg(StringPref("voiceSpeed", "normal"))
    /** Number of the natural voice, see SherpaModels.VOICES. */
    val voiceName = reg(StringPref("voiceName", "0"))
    /** Voice mode: the person can speak over the answer to stop it. */
    val voiceBargeIn = reg(BoolPref("voiceBargeIn", false))
    val autoSpeak = reg(BoolPref("autoSpeak", false))
    /** Model of the Android assistant, "" = same as the app. */
    val assistModel = reg(StringPref("assistModel", ""))
    /** The Android assistant says its answers and listens again, like a conversation. */
    val assistTalk = reg(BoolPref("assistTalk", true))

    // Phone access (Android)
    val accContacts = reg(BoolPref("accContacts", false))
    val accSms = reg(BoolPref("accSms", false))
    val accNotif = reg(BoolPref("accNotif", false))
    val accCalendar = reg(BoolPref("accCalendar", false))

    // Notifications and background
    val notifProgress = reg(BoolPref("notifProgress", true))
    val notifDone = reg(BoolPref("notifDone", true))
    /** Tells when an answer is ready while the app is not on screen. */
    val notifAnswers = reg(BoolPref("notifAnswers", true))
    /** The system permission was asked once, at the first download. */
    val notifAsked = reg(BoolPref("notifAsked", false))
    val notifBackground = reg(BoolPref("notifBackground", true))
    val bgSync = reg(BoolPref("bgSync", false))
    val bgAnswers = reg(BoolPref("bgAnswers", true))
    /** Desktop: the computer does not go to sleep during an answer or a download. */
    val bgAwake = reg(BoolPref("bgAwake", true))
    /** Desktop: the close button hides the window. */
    val bgClose = reg(BoolPref("bgClose", false))
    /** Computers: Ctrl+Alt+Space brings PicoChat from any program. */
    val globalHotKey = reg(BoolPref("globalHotKey", false))

    // Updates of the app
    /** Looks for a new version when the app starts, then once a day. */
    val autoUpdateCheck = reg(BoolPref("autoUpdateCheck", true))
    /** Downloads a new version as soon as it is found, and installs it once the app is idle. */
    val autoInstallUpdates = reg(BoolPref("autoInstallUpdates", false))
    /** Version whose automatic installation was started: still not installed at the next start, it is only proposed. */
    val updateTried = reg(StringPref("updateTried", ""))
    /** "Later" on the proposal of an update: the version, and when (ms). */
    val updateLaterVersion = reg(StringPref("updateLaterVersion", ""))
    val updateLaterAt = reg(LongPref("updateLaterAt", 0L))
    /** Also proposes the versions published early. */
    val betaUpdates = reg(BoolPref("betaUpdates", false))
    /** Last check that worked (ms), 0 = never. */
    val lastUpdateCheck = reg(LongPref("lastUpdateCheck", 0L))

    // Cloud AI (off by default)
    val cloudEnabled = reg(BoolPref("cloudEnabled", false))
    /** "cloud:<account>/<model>" or "". */
    val activeCloud = reg(StringPref("activeCloud", ""))
    val cloudCtxMemory = reg(BoolPref("cloudCtxMemory", true))
    val cloudCtxTime = reg(BoolPref("cloudCtxTime", true))
    val cloudCtxLocation = reg(BoolPref("cloudCtxLocation", false))
    val cloudCtxFiles = reg(BoolPref("cloudCtxFiles", true))
    val cloudCtxWeb = reg(BoolPref("cloudCtxWeb", true))
    val cloudCtxDevice = reg(BoolPref("cloudCtxDevice", false))
    /** Messages sent to the cloud model (0 = all). */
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
            runCatching { AppJson.decodeFromString<Map<String, JsonElement>>(txt) }.getOrNull()?.let { raw = withoutOldPresets(it).toMutableMap() }
        }
        all.forEach { it.loadFrom(raw) }
    }

    /**
     * Before the automatic settings, a preset wrote its numbers over them, and the defaults could be saved too. Both become
     * automatic again, and only what the person really chose is kept.
     */
    internal fun withoutOldPresets(saved: Map<String, JsonElement>): Map<String, JsonElement> {
        if (effort.key in saved) return saved
        fun number(key: String) = saved[key]?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }
        val numbers = listOf(temperature.key, maxTokens.key, contextSize.key)
        val written = numbers.map(::number)
        val ultra = runCatching { saved["ultraMode"]?.jsonPrimitive?.booleanOrNull }.getOrNull() == true
        val preset = when {
            ultra -> "ultra"
            written == listOf(0.5, 512.0, 2048.0) -> "eco"
            written == listOf(0.8, 3072.0, 8192.0) -> "max"
            else -> null
        }
        val kept = saved.filter { (key, value) ->
            when {
                key == "ultraMode" -> false
                key in numbers && preset != null -> false
                key == unlimited.key && ultra -> false
                else -> all.none { it.key == key && it.canBeAuto && isDefault(it, value) }
            }
        }
        return kept + (effort.key to JsonPrimitive(preset ?: effort.default))
    }

    private fun <T> isDefault(p: Pref<T>, value: JsonElement) = runCatching { p.decode(value) }.getOrNull() == p.default

    fun resetAppearance() {
        val style = listOf<Pref<*>>(
            themeMode, accent, accentDark, useDayNightAccent, dayNightUseHours, dayStartHour, nightStartHour,
            dynamicColor, pureBlack, colorHarmony, appFont, textScale, imageShape, boxedAnswers,
            navLabels, navStyle, navLayout, railCollapsed, railReduced,
            chatListCollapsed, chatListReduced, chatListWidth, hapticFeedback, motionBlur, animLevel, liteMode,
        )
        style.forEach { it.resetToDefault() }
    }

    /** True when the person (or the first launch) has saved this setting. */
    fun contains(p: Pref<*>): Boolean = p.key in raw

    fun resetChatSettings() {
        listOf(systemPrompt, effort, temperature, memoryLimit, maxTokens, contextSize, answerLength).forEach { it.resetToDefault() }
        resetAdvanced()
        listOf(
            streamResponses, followUps, autoCommands, reasoningMode, unlimited, showSteps, stepsOpen, autoSpeak,
            webSearch, webAuto, webAsk, webMaxSources, sayActions, searchEngine, autoTitle, sendOnEnter, devMode, assistModel,
        ).forEach { it.resetToDefault() }
    }

    /** The app chooses again everything it can choose. */
    fun resetTuning() {
        all.filter { it.canBeAuto }.forEach { it.resetToDefault() }
        listOf(effort, reasoningMode, answerLength, engineThreads, engineGpu, engineKvCompress).forEach { it.resetToDefault() }
    }

    /** True when nothing that [resetTuning] resets was changed by hand. */
    val isAllAutomatic: Boolean
        get() = all.none { it.canBeAuto && !it.isAuto } &&
            listOf(effort, reasoningMode, answerLength, engineThreads, engineGpu, engineKvCompress).all { it.value == it.default }

    /** The settings of the "Advanced" part of the chat settings, and nothing else. */
    fun resetAdvanced() {
        listOf<Pref<*>>(temperature, maxTokens, contextSize, topP, topK, minP, repeatPenalty, seed, engineThreads, engineGpu, engineKvCompress, engineIdleMinutes).forEach { it.resetToDefault() }
    }

    fun resetAll() = all.forEach { it.resetToDefault() }

    /** [v] null: the setting is forgotten. */
    internal fun put(key: String, v: JsonElement?) {
        if (v == null) raw.remove(key) else raw[key] = v
        runCatching { Disk.writeAtomic(file(), AppJson.encodeToString(raw.toMap())) }
        onChange?.invoke(key)
    }

    private fun file() = Disk.dir("data") + "/prefs.json"
}
