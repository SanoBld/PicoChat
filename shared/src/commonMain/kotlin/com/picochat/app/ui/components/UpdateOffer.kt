// The update sheet of LastStats (ui/components/UpdateInstallSheet.kt), opened by itself when a version is found.
package com.picochat.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picochat.app.core.AppVisibility
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.ChatService
import com.picochat.app.domain.DownloadState
import com.picochat.app.domain.ModelManager
import com.picochat.app.domain.UpdateStep
import com.picochat.app.domain.Updates
import com.picochat.app.domain.VoiceInput
import com.picochat.app.domain.VoiceService
import com.picochat.app.l10n.tr
import com.picochat.app.platform.SystemNotifications
import com.picochat.app.platform.NotifId
import com.picochat.app.ui.screens.settings.AutoInstallRow
import com.picochat.app.ui.screens.settings.NewVersionCard
import com.picochat.app.util.platformName
import kotlinx.coroutines.delay

private const val COUNTDOWN = 10

/** Something the person would lose if the app closed now. */
private fun busy(): Boolean =
    ChatService.generatingChatId.value != null || VoiceInput.listening.value || VoiceService.speakingId.value != null ||
        ModelManager.tasks.value.values.any { it.state == DownloadState.RUNNING }

/** Proposes the new version, and counts down before an automatic installation. Put it once at the app root. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateOfferHost() {
    val offer by Updates.offer.collectAsState()
    val info by Updates.available.collectAsState()
    val visible by AppVisibility.visible.collectAsState()
    // Back from the page of Android where installing is allowed: goes on.
    LaunchedEffect(visible) { if (visible) Updates.permissionMayHaveChanged() }

    var shown by remember { mutableStateOf(false) }
    // Never appears in the middle of the introduction, of an answer or of a conversation out loud.
    LaunchedEffect(offer, visible) {
        if (!offer) shown = false
        while (offer && !shown) {
            if (visible && Prefs.introDone.value && !busy()) shown = true else delay(1000)
        }
    }
    val found = info ?: return
    if (!shown) return

    val step by Updates.step.collectAsState()
    val ready = (step as? UpdateStep.Ready)?.path
    val counting = ready != null && Updates.installsByItself(found)
    var left by remember { mutableIntStateOf(COUNTDOWN) }
    LaunchedEffect(counting, visible) {
        if (!counting || !visible) return@LaunchedEffect
        SystemNotifications.cancel(NotifId.of("update"))
        left = COUNTDOWN
        while (left > 0) {
            delay(1000)
            if (busy()) left = COUNTDOWN else left--
        }
        ready?.let(Updates::installNow)
    }

    ModalBottomSheet(onDismissRequest = Updates::later, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp, 0.dp, 20.dp, 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            NewVersionCard(found)
            if (counting && left > 0) {
                Text(
                    tr("upd_countdown", mapOf("s" to "$left")),
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                )
            }
            if (platformName != "ios" && found.file?.installer == true) AutoInstallRow()
            if (step != UpdateStep.Installing) {
                M3LabelButton(tr("upd_later"), onClick = Updates::later, kind = M3ButtonKind.Text, expand = true, height = 40.dp)
            }
        }
    }
}
