package com.picochat.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.AppContainer
import com.picochat.app.core.L
import com.picochat.app.core.LocaleManager
import com.picochat.app.core.SupportedLocale
import com.picochat.app.core.SupportedLocales
import com.picochat.app.core.supportedLocaleFor
import com.picochat.app.data.store.Prefs
import com.picochat.app.data.store.collectAsState
import com.picochat.app.l10n.tr
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.util.systemLanguage

/** Pick the language of the app. */
@Composable
fun LanguagePage(nav: NavController) {
    val scheme = MaterialTheme.colorScheme
    val settings = AppContainer.instance.settings
    val saved by settings.collectAsState(Prefs.locale)
    // "" = follow the system
    val choices = listOf(SupportedLocale("", "🌐", tr("lang_follow_system"), supportedLocaleFor(systemLanguage()).nativeName)) + SupportedLocales
    SettingsPageFrame(nav, L.settingsLanguage) {
        SettingsSection(L.settingsLanguage) {
            for (lang in choices) {
                row {
                    val sel = saved == lang.code
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .m3Clickable(
                                onClick = { LocaleManager.apply(lang.code) },
                                shape = RoundedCornerShape(28.dp),
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(lang.flag, style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                lang.nativeName,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            )
                            Text(lang.englishName, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                        if (sel) {
                            Box(Modifier.size(24.dp).background(scheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Check, null, tint = scheme.onPrimary, modifier = Modifier.size(16.dp))
                            }
                        } else {
                            Box(Modifier.size(24.dp).border(1.5.dp, scheme.outlineVariant, CircleShape))
                        }
                    }
                }
            }
        }
        SettingsNote(Icons.Rounded.Translate, L.languageChangeNote, tone = 0)
        SettingsNote(Icons.Rounded.AutoAwesome, L.languageAiNote, tone = 1)
    }
}
