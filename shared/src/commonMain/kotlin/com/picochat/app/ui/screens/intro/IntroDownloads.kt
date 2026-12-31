// The steps of the introduction that download something (models, voices), and the last one, which follows them.
package com.picochat.app.ui.screens.intro

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.picochat.app.data.model.RecommendedModel
import com.picochat.app.data.model.formatBytes
import com.picochat.app.data.model.recommendedModels
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.DeviceMemory
import com.picochat.app.domain.DeviceSpecs
import com.picochat.app.domain.DownloadState
import com.picochat.app.domain.Fit
import com.picochat.app.domain.ModelFit
import com.picochat.app.domain.ModelFit.weights
import com.picochat.app.domain.ModelManager
import com.picochat.app.domain.SherpaModels
import com.picochat.app.domain.VoiceDownloads
import com.picochat.app.domain.VoiceService
import com.picochat.app.l10n.Strings
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.LogoBadge
import com.picochat.app.ui.components.M3ButtonKind
import com.picochat.app.ui.components.M3Chip
import com.picochat.app.ui.components.M3CookieBadge
import com.picochat.app.ui.components.M3LabelButton
import com.picochat.app.ui.components.M3LoadingIndicator
import com.picochat.app.ui.components.M3PressCard
import com.picochat.app.ui.components.M3WavyProgress
import com.picochat.app.ui.components.makerLogo
import com.picochat.app.ui.screens.models.TaskProgress
import com.picochat.app.ui.screens.models.errorText
import com.picochat.app.ui.screens.settings.SettingsSection
import com.picochat.app.ui.screens.settings.VoiceModelsState
import com.picochat.app.ui.screens.settings.rememberVoiceModels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** How many downloads are under way, models and voices together. */
@Composable
private fun runningDownloads(): Int {
    val models by ModelManager.tasks.collectAsState()
    val voices by VoiceDownloads.tasks.collectAsState()
    return models.values.count { it.state == DownloadState.RUNNING } + voices.values.count { it.state != VoiceDownloads.State.FAILED }
}

/** Shown on top of every step while something downloads behind the tour. */
@Composable
internal fun DownloadsPill() {
    val count = runningDownloads()
    val scheme = MaterialTheme.colorScheme
    AnimatedVisibility(visible = count > 0) {
        Row(
            Modifier.clip(CircleShape).background(scheme.surfaceContainerHigh).padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            M3LoadingIndicator(size = 22.dp)
            Text(
                tr("intro_dl_n", mapOf("n" to "$count")),
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ── First model ──────────────────────────────────────────────────────────────

/** Shown first: the lightest model, a balanced one, and the best this device can run. */
private fun firstModels(): List<RecommendedModel> {
    val memory = DeviceMemory.ofThisDevice()
    val balanced = recommendedModels.firstOrNull { it.blurbKey == "rec_balanced" && (memory == null || ModelFit.judge(it.weights, memory) == Fit.GOOD) }
    return listOfNotNull(recommendedModels.filterNot { it.specialist }.minBy { it.approxMb }, balanced, memory?.let(DeviceSpecs::bestFor)).distinct()
}

/** Every other suggestion that fits in the memory, from the lightest. */
private fun otherModels(shown: List<RecommendedModel>, memory: DeviceMemory?): List<RecommendedModel> = (recommendedModels - shown.toSet())
    .filter { memory == null || ModelFit.judge(it.weights, memory) in listOf(Fit.GOOD, Fit.TIGHT) }
    .sortedBy { it.approxMb }

/** Offers models to download and online services, so a first chat works right away. */
@Composable
internal fun ModelStep() {
    val memory = remember { DeviceMemory.ofThisDevice() }
    val models = remember { firstModels() }
    val others = remember { otherModels(models, memory) }
    var all by rememberSaveable { mutableStateOf(false) }
    Step(Icons.Rounded.CloudDownload, tr("intro3_t"), tr("intro3_s")) {
        Label(tr("intro_ai_local"))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (m in if (all) models + others else models) ModelCard(m, memory)
            if (!all && others.isNotEmpty()) {
                M3LabelButton(
                    tr("intro_ai_more", mapOf("n" to "${others.size}")), { all = true },
                    kind = M3ButtonKind.Tonal, icon = Icons.Rounded.ExpandMore, expand = true, height = 48.dp,
                )
            }
        }
        Hint(tr("intro3_later"))
        Spacer(Modifier.height(24.dp))
        Label(tr("intro_ai_online"))
        ProviderPills()
        Hint(tr("intro_ai_online_s"))
    }
}

@Composable
private fun ModelCard(model: RecommendedModel, memory: DeviceMemory?) {
    val scheme = MaterialTheme.colorScheme
    val installed by ModelManager.installed.collectAsState()
    val tasks by ModelManager.tasks.collectAsState()
    val scope = rememberCoroutineScope()
    val all = tasks.values.filter { it.repo == model.repo }
    val task = all.firstOrNull { it.state != DownloadState.FAILED }
    val done = installed.any { it.repo == model.repo }
    val best = memory != null && DeviceSpecs.bestFor(memory) == model
    var error by remember { mutableStateOf<String?>(null) }
    var starting by remember { mutableStateOf(false) }

    fun get() {
        if (starting) return
        error = null
        starting = true
        scope.launch {
            try {
                if (ModelManager.downloadDefault(model.repo) == null) error = errorText("notFound")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = errorText(e)
            } finally {
                starting = false
            }
        }
    }

    M3PressCard(color = if (best) scheme.secondaryContainer else scheme.surfaceContainer) {
        Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                makerLogo(model.title)?.let { LogoBadge(it, Icons.Rounded.Download) }
                Column(Modifier.weight(1f)) {
                    if (best) Text(tr("store_for_you"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = scheme.primary)
                    Text(model.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("${model.maker} · ${tr(model.blurbKey)}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    val fit = memory?.let { ModelFit.judge(model.weights, it) } ?: Fit.GOOD
                    if (fit != Fit.GOOD) {
                        Text(tr(fit.key), style = MaterialTheme.typography.bodySmall, color = scheme.error)
                    }
                }
                Text("~${formatBytes(model.approxMb * 1024L * 1024L)}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            when {
                done -> M3Chip(tr("intro3_done"), selected = true, onSelected = null, icon = Icons.Rounded.Check)
                task != null -> {
                    TaskProgress(task)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (task.state == DownloadState.PAUSED) {
                            M3LabelButton(tr("resume"), { ModelManager.resume(task.key) }, kind = M3ButtonKind.Tonal, height = 40.dp)
                        }
                        M3LabelButton(tr("cancel"), { ModelManager.cancel(task.key) }, kind = M3ButtonKind.Text, height = 40.dp)
                    }
                }
                else -> M3LabelButton(
                    tr("intro3_download"), ::get,
                    kind = if (best) M3ButtonKind.Filled else M3ButtonKind.Tonal, // tonal would melt into the card
                    icon = Icons.Rounded.Download, expand = true, loading = starting, height = 48.dp,
                )
            }
            val problem = error ?: all.firstOrNull()?.takeIf { task == null && !done }?.let { errorText(it.error) }
            if (problem != null) Text(problem, color = scheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ── Voices ───────────────────────────────────────────────────────────────────

private const val SAMPLE_ID = "intro-sample"

/** Offline dictation and the natural voice of the current language, with a sample to hear once it is there. */
@Composable
internal fun VoiceStep() {
    val state = rememberVoiceModels()
    val scope = rememberCoroutineScope()
    val speaking by VoiceService.speakingId.collectAsState()
    DisposableEffect(Unit) { onDispose { if (VoiceService.speakingId.value == SAMPLE_ID) VoiceService.stop() } }
    val keys = listOf(VoiceDownloads.ASR, state.lang)
    Step(Icons.Rounded.RecordVoiceOver, tr("intro_voice_t"), tr("intro_voice_s")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (keys.all { state.ready(it) == false && it !in state.tasks }) {
                M3LabelButton(tr("intro_voice_all"), { keys.forEach(VoiceDownloads::start) }, icon = Icons.Rounded.Download, expand = true)
            }
            VoiceCard(state, VoiceDownloads.ASR, Icons.Rounded.Mic, tr("vm_dl_asr"), tr("vm_dl_asr_sub"))
            VoiceCard(state, state.lang, Icons.Rounded.GraphicEq, tr("vm_dl_voice"), tr("vm_dl_voice_sub")) {
                val on = speaking == SAMPLE_ID
                M3LabelButton(
                    tr(if (on) "voice_stop" else "intro_voice_try"),
                    { scope.launch { VoiceService.speak(SAMPLE_ID, tr("intro_voice_sample")) } },
                    kind = M3ButtonKind.Tonal, icon = if (on) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, height = 40.dp,
                )
            }
            OnbSwitch(tr("tools_auto_speak"), Prefs.autoSpeak.value, { Prefs.autoSpeak.set(it) }, icon = Icons.AutoMirrored.Rounded.VolumeUp)
        }
        Hint(tr("intro_voice_later"))
    }
}

@Composable
private fun VoiceCard(
    state: VoiceModelsState,
    key: String,
    icon: ImageVector,
    title: String,
    text: String,
    /** Shown next to "ready". */
    extra: @Composable () -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val task = state.tasks[key]
    M3PressCard {
        Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = scheme.primary)
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(text, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            when {
                state.ready(key) == null -> Unit
                state.ready(key) == true -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    M3Chip(tr("store_installed"), selected = true, onSelected = null, icon = Icons.Rounded.Check)
                    extra()
                }
                task != null && task.state != VoiceDownloads.State.FAILED -> {
                    VoiceProgress(task)
                    M3LabelButton(tr("cancel"), { VoiceDownloads.cancel(key) }, kind = M3ButtonKind.Text, height = 40.dp)
                }
                else -> {
                    if (task != null) {
                        Text("${tr("vm_dl_fail")}: ${task.error}", color = scheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    M3LabelButton(
                        tr(if (task != null) "retry" else "vm_dl_btn"), { VoiceDownloads.start(key) },
                        kind = M3ButtonKind.Tonal, icon = Icons.Rounded.Download, expand = true, height = 48.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceProgress(task: VoiceDownloads.Task) {
    val progress by SherpaModels.progress.collectAsState()
    val running = task.state == VoiceDownloads.State.RUNNING
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (running) M3WavyProgress(progress, Modifier.fillMaxWidth())
        Text(
            if (running) "${((progress ?: 0f) * 100).toInt()} %" else tr("intro_wait"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ── Ready ────────────────────────────────────────────────────────────────────

/** Last step: what is still downloading, and tips for the first chat. Same layout as LastStats. */
@Composable
internal fun ReadyStep() {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        OnbReveal {
            M3CookieBadge(color = scheme.primary, size = 120.dp, lobes = 9) {
                Icon(Icons.Rounded.Check, null, tint = scheme.onPrimary, modifier = Modifier.size(56.dp))
            }
        }
        Spacer(Modifier.height(22.dp))
        OnbReveal(delayMs = 60) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("intro4_t"), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
                Text(tr("intro4_s"), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
        Spacer(Modifier.height(18.dp))
        if (runningDownloads() > 0) {
            OnbReveal(delayMs = 120) { RunningDownloads() }
            Spacer(Modifier.height(12.dp))
        }
        OnbReveal(delayMs = 180) {
            SettingsSection("") {
                point(Icons.Rounded.ChatBubble, "intro4_a_t", "intro4_a_s")
                point(Icons.Rounded.Mic, "intro4_c_t", "intro4_c_s")
                point(Icons.Rounded.Tune, "intro4_b_t", "intro4_b_s")
            }
        }
    }
}

@Composable
private fun RunningDownloads() {
    val models by ModelManager.tasks.collectAsState()
    val voices by VoiceDownloads.tasks.collectAsState()
    M3PressCard {
        Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for (t in models.values.filter { it.state == DownloadState.RUNNING }) {
                DownloadLine(recommendedModels.firstOrNull { it.repo == t.repo }?.title ?: t.fileName) { TaskProgress(t) }
            }
            for ((key, t) in voices) {
                if (t.state == VoiceDownloads.State.FAILED) continue
                DownloadLine(tr(if (key == VoiceDownloads.ASR) "vm_dl_asr" else "vm_dl_voice")) { VoiceProgress(t) }
            }
            Text(tr("intro_dl_bg"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DownloadLine(title: String, progress: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        progress()
    }
}
