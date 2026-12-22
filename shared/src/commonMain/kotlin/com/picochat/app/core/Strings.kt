package com.picochat.app.core

private fun s(key: String): String = StringTable.get(key)

private val lfmKeep = Regex(
    "^(svc_|lfm_|faq_lfm_|faq_lb_|conn_|sw_|key_|img_src_lastfm|ui_to_last_fm|ui_view_on_last_fm|" +
        "ui_source_last_fm|ui_original_text|wl_|about_legal_marks|acct_switch|merge_|yr_world_|yr_song_|yr_gem_)"
)

private val nonKeyChars = Regex("[^a-z0-9_]")

/** Keyed UI string with optional {name} arguments. Falls back to the key itself. */
fun tx(key: String, args: Map<String, String>? = null): String {
    val table = "tx_" + key.lowercase().replace(nonKeyChars, "_")
    var out = StringTable.getOrNull(table) ?: key
    if (DataSource.lb && out.contains("Last.fm") && !lfmKeep.containsMatchIn(key)) {
        out = out.replace("Last.fm", "ListenBrainz")
    }
    args?.forEach { (k, v) -> out = out.replace("{$k}", v) }
    return out
}

/** Current app strings. Read it like `L.settingsTitle`. */
object L {
    val navSettings: String get() = s("nav_settings")
    val commonRetry: String get() = s("common_retry")
    val commonCancel: String get() = s("common_cancel")
    val commonApply: String get() = s("common_apply")
    val settingsTitle: String get() = s("settings_title")
    val settingsAppearance: String get() = s("settings_appearance")
    val settingsTheme: String get() = s("settings_theme")
    val settingsThemeAuto: String get() = s("settings_theme_auto")
    val settingsThemeLight: String get() = s("settings_theme_light")
    val settingsThemeDark: String get() = s("settings_theme_dark")
    val settingsAccentColor: String get() = s("settings_accent_color")
    val settingsAccentAuto: String get() = s("settings_accent_auto")
    val settingsCustomColorEdit: String get() = s("settings_custom_color_edit")
    val settingsDynamicColor: String get() = s("settings_dynamic_color")
    val settingsDayNightAccent: String get() = s("settings_day_night_accent")
    val settingsDayNightAccentToggle: String get() = s("settings_day_night_accent_toggle")
    val settingsDayNightAccentToggleSub: String get() = s("settings_day_night_accent_toggle_sub")
    val settingsDayNightAccentDark: String get() = s("settings_day_night_accent_dark")
    val settingsDayNightUseHours: String get() = s("settings_day_night_use_hours")
    val settingsDayNightUseHoursSub: String get() = s("settings_day_night_use_hours_sub")
    val settingsDayNightDayStart: String get() = s("settings_day_night_day_start")
    val settingsDayNightNightStart: String get() = s("settings_day_night_night_start")
    val settingsMaterialYou: String get() = s("settings_material_you")
    val settingsMaterialYouSub: String get() = s("settings_material_you_sub")
    val settingsStartupPage: String get() = s("settings_startup_page")
    val settingsStartupTab: String get() = s("settings_startup_tab")
    val settingsLanguage: String get() = s("settings_language")
    val colorPickerTitle: String get() = s("color_picker_title")
    val colorPickerHue: String get() = s("color_picker_hue")
    val colorPickerSaturation: String get() = s("color_picker_saturation")
    val colorPickerBrightness: String get() = s("color_picker_brightness")
    val colorPickerQuickColors: String get() = s("color_picker_quick_colors")
    val colorPickerInvalid: String get() = s("color_picker_invalid")
    val exportTitle: String get() = s("export_title")
    val exportFilename: String get() = s("export_filename")
    val exportJsonContent: String get() = s("export_json_content")
    val exportInfo: String get() = s("export_info")
    val exportCopy: String get() = s("export_copy")
    val exportCopied: String get() = s("export_copied")
    val onboardOledTitle: String get() = s("onboard_oled_title")
    val onboardOledSub: String get() = s("onboard_oled_sub")
    val onboardHapticTitle: String get() = s("onboard_haptic_title")
    val onboardDynamicColorSub: String get() = s("onboard_dynamic_color_sub")
    val settingsCardAppearanceSub: String get() = s("settings_card_appearance_sub")
    val pcModeLayout: String get() = s("pc_mode_layout")
    val pcModeNavLayout: String get() = s("pc_mode_nav_layout")
    val pcModeAuto: String get() = s("pc_mode_auto")
    val pcModeSideRail: String get() = s("pc_mode_side_rail")
    val pcModeBottomBar: String get() = s("pc_mode_bottom_bar")
    val pcModeHintAuto: String get() = s("pc_mode_hint_auto")
    val pcModeHintOn: String get() = s("pc_mode_hint_on")
    val pcModeHintOff: String get() = s("pc_mode_hint_off")
    val restartHintFeatures: String get() = s("restart_hint_features")
    val commonSave: String get() = s("common_save")
    val aboutOpenSourceLibs: String get() = s("about_open_source_libs")
    val aboutOpenSourceLibsSub: String get() = s("about_open_source_libs_sub")
    val aboutLicenseSection: String get() = s("about_license_section")
    val aboutLicenseText: String get() = s("about_license_text")
    val aboutLicenseLink: String get() = s("about_license_link")
    val languageAiNote: String get() = s("language_ai_note")
    val apOledTitle: String get() = s("ap_oled_title")
    val apOledPureBlack: String get() = s("ap_oled_pure_black")
    val apCustomColorTooltip: String get() = s("ap_custom_color_tooltip")
    val apNavBarSection: String get() = s("ap_nav_bar_section")
    val apShowTabLabels: String get() = s("ap_show_tab_labels")
    val apShowTabLabelsSub: String get() = s("ap_show_tab_labels_sub")
    val apInteractionsSection: String get() = s("ap_interactions_section")
    val apHapticFeedbackSub: String get() = s("ap_haptic_feedback_sub")
    val languageChangeNote: String get() = s("language_change_note")
    val dashSortButton: String get() = s("dash_sort_button")
    val dashSortDone: String get() = s("dash_sort_done")
    val dashSortHint: String get() = s("dash_sort_hint")
    val dashSeparateRow: String get() = s("dash_separate_row")
}
