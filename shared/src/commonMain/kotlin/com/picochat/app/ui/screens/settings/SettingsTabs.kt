package com.picochat.app.ui.screens.settings

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf

/**
 * The sub-tabs of the big settings pages: the one place that says which page has which.
 * The ids are what [SettingsPages.open] and the search take; a tab's name is the string "stab_<id>".
 */
object SettingsTabs {
    val pages: Map<String, List<String>> = mapOf(
        "chat" to listOf("answers", "talk", "advanced"),
        "appearance" to listOf("colors", "text", "interface"),
        "sync" to listOf("devices", "content", "network"),
        "cloud" to listOf("accounts", "context"),
        "battery" to listOf("triggers", "display"),
        "storage" to listOf("contents", "clean"),
        "assistant" to listOf("assistant", "voice"),
    )

    /** The tab a page opens on: [tab] when the page has it, its first one otherwise. */
    fun start(page: String, tab: String? = null): MutableState<String> {
        val ids = pages.getValue(page)
        return mutableStateOf(tab?.takeIf { it in ids } ?: ids.first())
    }
}
