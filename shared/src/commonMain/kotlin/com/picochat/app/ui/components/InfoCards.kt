// Cards the app draws from real data (weather, scores, calculator, generated picture), and the timeline of what the AI did.
// Ported from Flutter: lib/widgets/info_cards.dart
package com.picochat.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NightlightRound
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Thunderstorm
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbCloudy
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.Strings
import com.picochat.app.domain.GeoPoint
import com.picochat.app.domain.MapService
import com.picochat.app.domain.Pictures
import com.picochat.app.l10n.tr
import com.picochat.app.ui.theme.LocalReducedMotion
import com.picochat.app.ui.theme.M3Motion
import com.picochat.app.ui.theme.M3PopIn
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.ui.theme.rememberLoop
import com.picochat.app.util.localHourMinute
import com.picochat.app.util.weekdayOf
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

private val cardShape = RoundedCornerShape(32.dp)

internal fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
internal fun JsonObject.items(key: String): List<JsonObject> = (this[key] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
private fun JsonObject.obj(key: String): JsonObject = this[key] as? JsonObject ?: JsonObject(emptyMap())
private fun JsonObject.int(key: String): Int = number(key)?.roundToInt() ?: 0

/**
 * One card of an answer. A type this version does not know is left out.
 * [onChange] saves a card the person edited (points of a map), [onRetryImage] paints a failed picture again,
 * [onRoute] finds the way through points (latitude, longitude) by "car", "foot" or "bike".
 */
@Composable
fun InfoCard(
    data: JsonObject,
    modifier: Modifier = Modifier,
    onChange: (JsonObject) -> Unit = {},
    onRetryImage: (JsonObject) -> Unit = {},
    onRoute: suspend (points: List<Pair<Double, Double>>, mode: String) -> JsonObject? = ::routeThrough,
) {
    val type = data.text("type")
    if (type !in setOf("weather", "score", "calc", "map", "genimg", "photo", "audio", "setting")) return
    FadeSlideIn(modifier.padding(bottom = 10.dp)) {
        when (type) {
            "weather" -> WeatherCard(data)
            "score" -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { data.items("matches").forEach { ScoreCard(it) } }
            "calc" -> CalcCard(data)
            "map" -> MapCard(data, onChange, onRoute)
            "genimg" -> GeneratedImageCard(data) { onRetryImage(data) }
            "photo" -> PhotoCard(data) { onRetryImage(data) }
            "audio" -> AudioCard(data) { onRetryImage(data) }
            "setting" -> SettingCard(data.text("id"))
        }
    }
}

/** The way through [points], with the fields a map card holds. */
private suspend fun routeThrough(points: List<Pair<Double, Double>>, mode: String): JsonObject? {
    val route = MapService.routeVia(points.map { (lat, lon) -> GeoPoint(lat, lon) }, mode) ?: return null
    return buildJsonObject {
        put("pts", JsonArray(route.points.map { JsonArray(listOf(JsonPrimitive(it.lat), JsonPrimitive(it.lon))) }))
        put("km", route.km)
        put("min", route.minutes)
    }
}

/** Counts from 0 to [value] the first time it shows. */
@Composable
private fun rememberCountUp(value: Double, ms: Int): Int {
    val still = LocalReducedMotion.current
    val a = remember { Animatable(if (still) value.toFloat() else 0f) }
    LaunchedEffect(value) { if (still) a.snapTo(value.toFloat()) else a.animateTo(value.toFloat(), tween(ms, easing = M3Motion.EaseOutCubic)) }
    return a.value.roundToInt()
}

// ── Calculator ───────────────────────────────────────────────────────────────

@Composable
private fun CalcCard(d: JsonObject) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    Row(
        Modifier.fillMaxWidth().clip(cardShape).background(s.primaryContainer).padding(start = 14.dp, top = 14.dp, end = 20.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        M3CookieBadge(s.primary, size = 48.dp) { Icon(Icons.Rounded.Calculate, null, tint = s.onPrimary) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(d.text("expr"), style = t.bodyMedium, color = s.onPrimaryContainer.copy(alpha = 0.75f))
            Text("= ${d.text("result")}", style = t.headlineMedium, fontWeight = FontWeight.ExtraBold, color = s.onPrimaryContainer)
        }
    }
}

// ── Weather ──────────────────────────────────────────────────────────────────

/** WMO weather code to icon. */
private fun weatherIcon(code: Int, day: Boolean): ImageVector = when (code) {
    0 -> if (day) Icons.Rounded.WbSunny else Icons.Rounded.NightlightRound
    1, 2 -> if (day) Icons.Rounded.WbCloudy else Icons.Rounded.NightsStay
    45, 48 -> Icons.Rounded.BlurOn
    in 51..57 -> Icons.Rounded.Grain
    in 61..67, in 80..82 -> Icons.Rounded.WaterDrop
    in 71..77, 85, 86 -> Icons.Rounded.AcUnit
    in 95..Int.MAX_VALUE -> Icons.Rounded.Thunderstorm
    else -> Icons.Rounded.Cloud
}

/** WMO weather code to the end of its translation key. */
internal fun weatherKey(code: Int): String = when (code) {
    0 -> "clear"
    1, 2 -> "partly"
    3 -> "cloudy"
    45, 48 -> "fog"
    in 51..57 -> "drizzle"
    in 61..67 -> "rain"
    in 71..77, 85, 86 -> "snow"
    in 80..82 -> "showers"
    else -> "storm"
}

private val dayNames = mapOf(
    "en" to listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"),
    "fr" to listOf("Lun", "Mar", "Mer", "Jeu", "Ven", "Sam", "Dim"),
    "es" to listOf("Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom"),
    "de" to listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"),
)

@Composable
private fun WeatherCard(d: JsonObject) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val code = d.int("code")
    val names = dayNames[Strings.lang] ?: dayNames.getValue("en")
    Column(
        Modifier.fillMaxWidth().clip(cardShape)
            .background(Brush.linearGradient(listOf(s.primaryContainer, s.tertiaryContainer)))
            .padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LocationOn, null, Modifier.size(16.dp), tint = s.onPrimaryContainer)
            Text(
                d.text("place"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = t.titleSmall, fontWeight = FontWeight.ExtraBold, color = s.onPrimaryContainer,
            )
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            M3PopIn { Icon(weatherIcon(code, (d["day"] as? JsonPrimitive)?.booleanOrNull != false), null, Modifier.size(64.dp), tint = s.primary) }
            Column {
                Text(
                    "${rememberCountUp(d.number("temp") ?: 0.0, 800)}°",
                    style = t.displayMedium, fontWeight = FontWeight.ExtraBold, color = s.onPrimaryContainer,
                )
                Text(tr("wx_${weatherKey(code)}"), style = t.titleMedium, color = s.onPrimaryContainer)
            }
        }
        FlowRow(
            Modifier.padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WeatherChip(Icons.Rounded.Thermostat, "${tr("wx_feels")} ${d.text("feels")}°")
            WeatherChip(Icons.Rounded.Air, "${d.text("wind")} km/h")
            WeatherChip(Icons.Outlined.WaterDrop, "${d.text("hum")}%")
        }
        Row(Modifier.padding(top = 14.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            d.items("days").forEachIndexed { i, e ->
                FadeSlideIn(Modifier.weight(1f).fillMaxHeight(), delayMs = 120 + i * 70) {
                    Column(
                        Modifier.fillMaxWidth().fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(s.surface.copy(alpha = 0.55f)).padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val name = if (i == 0) tr("wx_today") else weekdayOf(e.text("d"))?.let { names[it - 1] }.orEmpty()
                        Text(name, maxLines = 1, style = t.labelSmall, fontWeight = FontWeight.Bold, color = s.onSurfaceVariant)
                        Icon(weatherIcon(e.int("code"), true), null, Modifier.size(22.dp), tint = s.primary)
                        Text("${e.text("max")}°", style = t.labelLarge, fontWeight = FontWeight.ExtraBold, color = s.onSurface)
                        Text("${e.text("min")}°", style = t.labelSmall, color = s.onSurfaceVariant)
                        if (e.int("rain") >= 30) {
                            Text("${e.int("rain")}%", style = t.labelSmall, fontWeight = FontWeight.Bold, color = s.tertiary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeatherChip(icon: ImageVector, text: String) {
    val s = MaterialTheme.colorScheme
    Row(
        Modifier.clip(CircleShape).background(s.surface.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = s.primary)
        Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = s.onSurface)
    }
}

// ── Scores ───────────────────────────────────────────────────────────────────

@Composable
private fun ScoreCard(m: JsonObject) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val live = m.text("state") == "in"
    val before = m.text("state") == "pre"
    val home = m.obj("home")
    val away = m.obj("away")
    val status = when {
        live -> m.text("clock").takeIf { it.isNotEmpty() && it != "0:00" } ?: m.text("detail")
        before -> localHourMinute(m.text("date")) ?: m.text("detail")
        else -> tr("score_final")
    }
    val onCard = if (live) s.onErrorContainer else s.onSecondaryContainer
    Column(
        Modifier.fillMaxWidth().clip(cardShape).background(if (live) s.errorContainer else s.secondaryContainer)
            .padding(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(m.text("league"), Modifier.weight(1f), style = t.labelMedium, fontWeight = FontWeight.ExtraBold, color = onCard.copy(alpha = 0.8f))
            Row(
                Modifier.clip(CircleShape).background(if (live) s.error else s.surface).padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (live) PulseScale(true) { Box(Modifier.size(8.dp).background(s.onError, CircleShape)) }
                Text(
                    if (live) "${tr("score_live")} · $status" else status,
                    style = t.labelMedium, fontWeight = FontWeight.ExtraBold, color = if (live) s.onError else s.onSurface,
                )
            }
        }
        Row {
            Team(home, onCard, Modifier.weight(1f))
            Row(Modifier.width(112.dp).padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
                if (before) {
                    Text("VS", style = t.headlineMedium, fontWeight = FontWeight.ExtraBold, color = onCard)
                } else {
                    val big = t.displaySmall
                    Text("${rememberCountUp(home.number("score") ?: 0.0, 700)}", style = big, fontWeight = FontWeight.ExtraBold, color = onCard)
                    Text(" – ", style = big, color = onCard)
                    Text("${rememberCountUp(away.number("score") ?: 0.0, 700)}", style = big, fontWeight = FontWeight.ExtraBold, color = onCard)
                }
            }
            Team(away, onCard, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Team(team: JsonObject, color: Color, modifier: Modifier) {
    val s = MaterialTheme.colorScheme
    val shield = @Composable { Icon(Icons.Rounded.Shield, null, tint = s.primary) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(56.dp).background(s.surface, CircleShape).padding(8.dp), contentAlignment = Alignment.Center) {
            val logo = team.text("logo")
            if (logo.isEmpty()) shield()
            else SubcomposeAsyncImage(logo, null, contentScale = ContentScale.Fit, error = { shield() })
        }
        Text(
            team.text("name"), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = color,
        )
    }
}

// ── Timeline: what the AI did ────────────────────────────────────────────────

/** "Analyse", "write" and "load the model" are not worth showing: only real work is. */
private val trivialSteps = setOf("step_analyze", "step_write", "step_load")

/** Each step has a "title" (translation key) and a "detail". Open while it runs if the option is on. */
@Composable
fun StepsTimeline(steps: List<JsonObject>, running: Boolean, modifier: Modifier = Modifier) {
    val shown = steps.filter { it.text("title") !in trivialSteps }
    if (shown.isEmpty()) return
    val s = MaterialTheme.colorScheme
    var choice by remember { mutableStateOf<Boolean?>(null) }
    val open = choice ?: (running && Prefs.stepsOpen.value)
    val turn by animateFloatAsState(if (open) 180f else 0f, M3Motion.spatialFast(), label = "steps")
    FadeSlideIn(modifier.padding(bottom = 10.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(s.surfaceContainerHigh)) {
            Row(
                Modifier.fillMaxWidth().m3Clickable(onClick = { choice = !open }, shape = RoundedCornerShape(24.dp))
                    .padding(start = 14.dp, top = 10.dp, end = 10.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (running) M3Spinner(Modifier.size(18.dp), s.primary)
                else Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp), tint = s.primary)
                Text(
                    if (running) tr("steps_running") else "${tr("steps_title")} · ${shown.size}",
                    Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold,
                )
                Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.rotate(turn), tint = s.onSurfaceVariant)
            }
            AnimatedVisibility(open) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
                    shown.forEachIndexed { i, st ->
                        val last = i == shown.lastIndex
                        StepRow(st, last, running && last)
                    }
                }
            }
        }
    }
}

@Composable
private fun StepRow(step: JsonObject, last: Boolean, running: Boolean) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val title = step.text("title")
    val detail = step.text("detail")
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.width(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PulseScale(running) {
                if (running) M3CookieBadge(s.tertiary, size = 24.dp) { Icon(Icons.Rounded.MoreHoriz, null, Modifier.size(14.dp), tint = s.onTertiary) }
                else M3CookieBadge(s.primary, size = 24.dp) { Icon(Icons.Rounded.Check, null, Modifier.size(14.dp), tint = s.onPrimary) }
            }
            if (!last) Box(Modifier.weight(1f).padding(vertical = 3.dp).width(2.dp).background(s.primary.copy(alpha = 0.35f)))
        }
        Column(Modifier.weight(1f).padding(top = 1.dp, bottom = if (last) 0.dp else 8.dp)) {
            Text(tr(title), style = t.labelLarge, fontWeight = FontWeight.ExtraBold)
            when {
                detail.isEmpty() -> Unit
                // Searches: small chips side by side
                title == "step_search" || title == "step_plan" -> FlowRow(
                    Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    detail.lines().filter { it.isNotBlank() }.forEach { q ->
                        Text(
                            q,
                            Modifier.widthIn(max = 240.dp).clip(RoundedCornerShape(8.dp)).background(s.secondaryContainer).padding(horizontal = 8.dp, vertical = 2.dp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = t.labelSmall, color = s.onSecondaryContainer,
                        )
                    }
                }
                // Anything else: two lines, tap for more
                else -> {
                    var full by remember { mutableStateOf(false) }
                    val more = if (detail.length > 90) Modifier.m3Clickable(onClick = { full = !full }, shape = RoundedCornerShape(8.dp), bounce = false) else Modifier
                    Text(
                        detail, more.animateContentSize(),
                        maxLines = if (full) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                        style = t.bodySmall, color = s.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ── Generated picture ────────────────────────────────────────────────────────

@Composable
private fun GeneratedImageCard(d: JsonObject, onRetry: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val prompt = d.text("prompt")
    when (d.text("state")) {
        "done" -> {
            val path = remember(d) { Pictures.pathOf(d) }.orEmpty()
            val scope = rememberCoroutineScope()
            var viewing by remember { mutableStateOf(false) }
            Column(Modifier.widthIn(max = 560.dp)) {
                PicoImage(
                    path, prompt.ifEmpty { null },
                    Modifier.heightIn(max = 400.dp).clip(RoundedCornerShape(22.dp)).m3Clickable(onClick = { viewing = true }, shape = RoundedCornerShape(22.dp)),
                )
                Row(Modifier.padding(start = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(14.dp), tint = s.primary)
                    Text(
                        prompt.ifEmpty { "Pico AI" }, Modifier.weight(1f).padding(start = 4.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = t.labelSmall, fontWeight = FontWeight.SemiBold, color = s.onSurfaceVariant,
                    )
                    CardTool(Icons.Rounded.ContentCopy, tr("img_copy")) { scope.launch { ImageTools.copy(path) } }
                    CardTool(Icons.Rounded.Download, tr("img_save")) { scope.launch { ImageTools.save(path) } }
                    CardTool(Icons.Rounded.Fullscreen, tr("img_open_source")) { viewing = true }
                }
            }
            if (viewing) ImageViewer(path, source = "Pico AI", alt = prompt) { viewing = false }
        }
        "error" -> Row(
            Modifier.widthIn(max = 540.dp).fillMaxWidth().clip(cardShape).background(s.errorContainer).padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.BrokenImage, null, Modifier.size(28.dp), tint = s.onErrorContainer)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr("img_failed"), style = t.titleSmall, fontWeight = FontWeight.Bold, color = s.onErrorContainer)
                val error = d.text("error")
                if (error.isNotEmpty()) Text(error, style = t.bodySmall, color = s.onErrorContainer.copy(alpha = 0.85f))
                Spacer(Modifier.height(6.dp))
                TintPill(tr("img_retry"), Icons.Rounded.Refresh, s.error, s.onError, onRetry)
            }
        }
        else -> {
            val loop = rememberLoop(3600)
            val glow = 1 - abs(2 * loop.value - 1)
            Row(
                Modifier.widthIn(max = 540.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(s.surfaceContainerLow)
                    .border(1.5.dp, s.primary.copy(alpha = 0.35f + 0.35f * glow), RoundedCornerShape(28.dp))
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                M3CookieBadge(s.primaryContainer, size = 52.dp) { PicoFace(34.dp, s.onPrimaryContainer, mood = PicoMood.Curious) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("img_painting"), style = t.titleSmall, fontWeight = FontWeight.ExtraBold, color = s.onSurface)
                        M3Spinner(Modifier.size(14.dp), s.primary)
                    }
                    if (prompt.isNotEmpty()) {
                        Text(
                            "“$prompt”", maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = t.bodySmall, fontStyle = FontStyle.Italic, color = s.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** Small round icon button under a card. */
@Composable
internal fun CardTool(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    com.picochat.app.ui.theme.AppTooltip(label) {
        Box(Modifier.size(40.dp).m3Clickable(onClick = onClick, shape = CircleShape, enabled = enabled), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
