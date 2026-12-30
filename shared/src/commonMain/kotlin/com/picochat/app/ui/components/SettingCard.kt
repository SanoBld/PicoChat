package com.picochat.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.domain.AppSettings
import com.picochat.app.l10n.tr
import com.picochat.app.ui.navigation.currentNav
import com.picochat.app.ui.screens.settings.SettingsPages

/** A setting under an answer: its switch when it has one (which also undoes a change), and the way to its page. */
@Composable
internal fun SettingCard(id: String) {
    val setting = AppSettings.find(id) ?: return
    val nav = currentNav()
    val s = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(s.surfaceContainerHigh).padding(start = 16.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Settings, null, tint = s.primary)
        Column(Modifier.weight(1f)) {
            Text(setting.title(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = s.onSurface)
            Text(SettingsPages.path(setting.page, setting.tab), style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
        }
        TextButton(onClick = { SettingsPages.open(nav, setting.page, setting.tab) }) { Text(tr("set_ai_open")) }
        val get = setting.get
        val set = setting.set
        if (get != null && set != null) Switch(checked = get(), onCheckedChange = set)
    }
}
