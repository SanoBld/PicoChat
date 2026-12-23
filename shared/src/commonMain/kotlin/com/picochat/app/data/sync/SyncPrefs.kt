package com.picochat.app.data.sync

import com.picochat.app.data.store.Pref
import com.picochat.app.data.store.Prefs
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/** What can travel between devices and into a backup. */
object SyncCategory {
    const val CHATS = "chats"
    const val MEMORY = "memory"
    const val APPEARANCE = "appearance"
    const val BEHAVIOR = "behavior"
    val all: List<String> = listOf(CHATS, MEMORY, APPEARANCE, BEHAVIOR)
}

/**
 * A setting that can travel. [key] is its name in the Flutter app, so that both versions of PicoChat can sync
 * and read each other's backups.
 */
class SyncPref internal constructor(val key: String, val category: String, private val pref: Pref<*>) {
    val localKey: String get() = pref.key

    /** Null when the setting is automatic: each device then chooses its own value. */
    fun read(): JsonElement = if (pref.isAuto) JsonNull else encode(pref)

    private fun <T> encode(p: Pref<T>): JsonElement = p.encode(p.value).let { if (p === Prefs.accent) colorToHex(it) else it }

    /** Ignores a value of the wrong type. */
    fun write(v: JsonElement) = if (v is JsonNull && pref.canBeAuto) pref.resetToDefault() else decode(pref, v)

    private fun <T> decode(p: Pref<T>, v: JsonElement) {
        val local = if (p === Prefs.accent) hexToColor(v) else v
        runCatching { p.decode(local) }.getOrNull()?.let(p::set)
    }
}

/** 0xFF0F766E -> "#0F766E" */
private fun colorToHex(e: JsonElement): JsonElement =
    JsonPrimitive("#" + ((e.jsonPrimitive.intOrNull ?: 0) and 0xFFFFFF).toString(16).padStart(6, '0').uppercase())

private fun hexToColor(e: JsonElement): JsonElement {
    val rgb = e.jsonPrimitive.contentOrNull?.removePrefix("#")?.takeIf { it.length == 6 }?.toIntOrNull(16) ?: return JsonPrimitive("")
    return JsonPrimitive(rgb or (0xFF shl 24))
}

/**
 * The settings that travel. Nothing private is listed: no API key, no Hugging Face token, no permission,
 * nothing that depends on the device (models on disk, layout, location).
 */
object SyncPrefs {
    private val appearance = mapOf(
        "pc_theme" to "themeMode",
        "pc_accent" to "accent",
        "pc_use_dynamic_color" to "dynamicColor",
        "pc_color_harmony" to "colorHarmony",
        "pc_palette_style" to "paletteStyle",
        "pc_oled_mode" to "pureBlack",
        "pc_text_scale" to "textScale",
        "pc_app_font" to "appFont",
        "pc_image_shape" to "imageShape",
        "pc_haptic_feedback" to "hapticFeedback",
        "pc_shapes" to "materialShapes",
        "pc_opening_anim" to "openingAnim",
        "pc_eco_mode" to "ecoMode",
        "pc_boxed_answers" to "boxedAnswers",
        "pc_locale" to "locale",
    )
    private val memory = mapOf(
        "pc_display_name" to "userName",
        "pc_memory" to "memoryEnabled",
        "pc_memory_limit" to "memoryLimit",
    )
    private val behavior = mapOf(
        "pc_system_prompt" to "systemPrompt",
        "pc_temperature" to "temperature",
        "pc_max_tokens" to "maxTokens",
        "pc_stream" to "streamResponses",
        "pc_auto_title" to "autoTitle",
        "pc_auto_cmd" to "autoCommands",
        "pc_search_engine" to "searchEngine",
        "pc_reasoning" to "reasoningMode",
        "pc_show_steps" to "showSteps",
        "pc_steps_open" to "stepsOpen",
        "pc_effort" to "effort",
        "pc_web_auto" to "webAuto",
        "pc_web_ask" to "webAsk",
        "pc_web_max" to "webMaxSources",
        "pc_unlimited" to "unlimited",
        "pc_answer_len" to "answerLength",
        "pc_auto_speak" to "autoSpeak",
        "pc_ctx_time" to "contextTime",
        "pc_city" to "cityManual",
        "pc_follow_ups" to "followUps",
        "pc_saved_prompts" to "savedPrompts",
    )

    /** Settings that do not exist in this version are left out. */
    val all: List<SyncPref> by lazy {
        listOf(SyncCategory.APPEARANCE to appearance, SyncCategory.MEMORY to memory, SyncCategory.BEHAVIOR to behavior)
            .flatMap { (category, keys) -> keys.mapNotNull { (key, local) -> Prefs.find(local)?.let { SyncPref(key, category, it) } } }
    }

    fun byKey(key: String): SyncPref? = all.firstOrNull { it.key == key }
    internal fun byLocalKey(key: String): SyncPref? = all.firstOrNull { it.localKey == key }
}
