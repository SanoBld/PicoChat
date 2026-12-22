// Interactive OpenStreetMap card: long press adds a point, a tap on a point removes it, and the car, foot and bike
// buttons draw the way through the points in order. The AI can add points and routes too.
// Ported from Flutter: lib/widgets/map_card.dart
package com.picochat.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.picochat.app.l10n.tr
import com.picochat.app.ui.theme.m3Clickable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

// ── Map projection (Web Mercator, the whole world is 0..1 on both axes) ──────

internal data class MapPoint(val lat: Double, val lon: Double) {
    val x: Double get() = (lon + 180) / 360
    val y: Double get() = (1 - asinh(tan(lat.coerceIn(-85.05, 85.05) * PI / 180)) / PI) / 2

    companion object {
        fun at(x: Double, y: Double) = MapPoint(atan(sinh(PI * (1 - 2 * y))) * 180 / PI, x * 360 - 180)
    }
}

private const val TILE_DP = 256
private const val MIN_ZOOM = 2.0
private const val MAX_ZOOM = 19.0

/** What the window shows: its centre (world coordinates) and the zoom. */
internal data class MapView(val x: Double, val y: Double, val zoom: Double)

/** The view that shows every point of [points] with a margin, in a window of [w] x [h] dp. */
internal fun fitView(points: List<MapPoint>, w: Double, h: Double, margin: Double = 36.0): MapView {
    val x0 = points.minOf { it.x }
    val x1 = points.maxOf { it.x }
    val y0 = points.minOf { it.y }
    val y1 = points.maxOf { it.y }
    fun zoomFor(span: Double, room: Double) = if (span <= 0) 16.0 else log2((room - 2 * margin).coerceAtLeast(32.0) / (span * TILE_DP))
    val zoom = min(min(zoomFor(x1 - x0, w), zoomFor(y1 - y0, h)), 16.0).coerceIn(MIN_ZOOM, MAX_ZOOM)
    return MapView((x0 + x1) / 2, (y0 + y1) / 2, zoom)
}

// ── Data of the card ─────────────────────────────────────────────────────────

private fun JsonArray.point(): MapPoint? {
    val a = (getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return null
    val b = (getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return null
    return MapPoint(a, b)
}

internal class Mark(val at: MapPoint, val label: String) {
    fun toJson() = JsonObject(mapOf("lat" to JsonPrimitive(at.lat), "lon" to JsonPrimitive(at.lon), "label" to JsonPrimitive(label)))
}

internal fun lineOf(d: JsonObject): List<MapPoint> = (d["pts"] as? JsonArray)?.mapNotNull { (it as? JsonArray)?.point() }.orEmpty()

/** Cards saved by an old version have no marks: they come from the ends of the line. */
internal fun marksOf(d: JsonObject): List<Mark> {
    if (d["marks"] is JsonArray) {
        return d.items("marks").mapNotNull { m -> Mark(MapPoint(m.number("lat") ?: return@mapNotNull null, m.number("lon") ?: return@mapNotNull null), m.text("label")) }
    }
    val line = lineOf(d)
    return listOfNotNull(
        line.firstOrNull()?.let { Mark(it, d.text("from").ifEmpty { d.text("title") }) },
        if (line.size > 1) Mark(line.last(), d.text("to")) else null,
    )
}

/** The card with other points: the old way no longer fits, so it goes. */
internal fun withMarks(d: JsonObject, marks: List<Mark>): JsonObject = JsonObject(
    d - setOf("pts", "km", "min") + mapOf(
        "marks" to JsonArray(marks.map { it.toJson() }),
        "mode" to JsonPrimitive(d.text("mode").let { if (it == "here") "marks" else it }),
    ),
)

private fun duration(minutes: Double): String {
    val m = minutes.roundToInt()
    return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}

/** Dark theme: the light tiles inverted. Lazy, so that the map maths work without a screen (unit tests). */
private val darkTiles by lazy {
    ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                -0.8f, 0f, 0f, 0f, 255f,
                0f, -0.8f, 0f, 0f, 255f,
                0f, 0f, -0.8f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )
}

@Composable
internal fun MapCard(
    data: JsonObject,
    onChange: (JsonObject) -> Unit,
    onRoute: suspend (List<Pair<Double, Double>>, String) -> JsonObject?,
) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val scope = rememberCoroutineScope()
    var d by remember(data) { mutableStateOf(data) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var fit by remember { mutableIntStateOf(0) }

    val marks = marksOf(d)
    val line = lineOf(d)
    val all = line + marks.map { it.at }
    // The place where the map opens stays known when every point is removed.
    val start = remember { all.ifEmpty { null } } ?: return

    fun save(next: JsonObject) {
        d = next
        error = null
        onChange(next)
    }

    fun route(mode: String) {
        if (marks.size < 2) {
            error = tr("map_need_two")
            return
        }
        busy = true
        error = null
        scope.launch {
            val r = try {
                onRoute(marks.map { it.at.lat to it.at.lon }, mode)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            busy = false
            if (r == null) {
                error = tr("map_no_route")
            } else {
                val more = mapOf<String, JsonElement>(
                    "mode" to JsonPrimitive(mode),
                    "from" to JsonPrimitive(marks.first().label),
                    "to" to JsonPrimitive(marks.last().label),
                )
                save(JsonObject(d + r.filterKeys { it == "pts" || it == "km" || it == "min" } + more))
                fit++
            }
        }
    }

    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(s.surfaceContainerHigh)) {
        SlippyMap(
            start = start, all = all, line = line, marks = marks, here = d.text("mode") == "here", fit = fit,
            onAdd = { p -> save(withMarks(d, marks + Mark(p, "${tr("map_point")} ${marks.size + 1}"))) },
            onRemove = { i -> save(withMarks(d, marks.filterIndexed { j, _ -> j != i })) },
            modifier = Modifier.fillMaxWidth().height(240.dp),
        )
        val km = d.number("km")
        Column(Modifier.padding(start = 18.dp, top = 14.dp, end = 18.dp, bottom = 6.dp)) {
            if (line.size > 1 && km != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val icon = when (d.text("mode")) {
                        "foot" -> Icons.AutoMirrored.Rounded.DirectionsWalk
                        "bike" -> Icons.AutoMirrored.Rounded.DirectionsBike
                        else -> Icons.Rounded.DirectionsCar
                    }
                    Icon(icon, null, tint = s.primary)
                    Column(Modifier.weight(1f)) {
                        Text("${duration(d.number("min") ?: 0.0)}  ·  ${round(km * 10) / 10} km", style = t.titleMedium, fontWeight = FontWeight.ExtraBold)
                        Text(
                            "${d.text("from")} → ${d.text("to")}", maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = t.bodySmall, color = s.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Text(d.text("title").ifEmpty { marks.joinToString(" · ") { it.label } }, style = t.titleMedium, fontWeight = FontWeight.ExtraBold)
                val sub = d.text("sub")
                if (sub.isNotEmpty()) Text(sub, Modifier.padding(top = 2.dp), style = t.bodySmall, color = s.onSurfaceVariant)
            }
        }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { M3Spinner(Modifier.size(20.dp), s.primary) }
            } else {
                CardTool(Icons.Rounded.DirectionsCar, tr("map_car")) { route("car") }
                CardTool(Icons.AutoMirrored.Rounded.DirectionsWalk, tr("map_foot")) { route("foot") }
                CardTool(Icons.AutoMirrored.Rounded.DirectionsBike, tr("map_bike")) { route("bike") }
            }
            CardTool(Icons.Rounded.LayersClear, tr("map_clear"), enabled = !busy) { save(withMarks(d, emptyList())) }
            if (all.size > 1) CardTool(Icons.Rounded.CenterFocusStrong, tr("map_fit")) { fit++ }
        }
        Text(
            error ?: tr("map_hint"), Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp),
            style = t.bodySmall, color = if (error == null) s.onSurfaceVariant else s.error,
        )
    }
}

/** OpenStreetMap tiles with drag, pinch, wheel and double-tap zoom. A change of [fit] shows every point again. */
@Composable
private fun SlippyMap(
    start: List<MapPoint>,
    all: List<MapPoint>,
    line: List<MapPoint>,
    marks: List<Mark>,
    here: Boolean,
    fit: Int,
    onAdd: (MapPoint) -> Unit,
    onRemove: (Int) -> Unit,
    modifier: Modifier,
) {
    val s = MaterialTheme.colorScheme
    val dark = s.surface.luminance() < 0.5f
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    var box by remember { mutableStateOf(IntSize.Zero) }
    var view by remember { mutableStateOf<MapView?>(null) }
    val add by rememberUpdatedState(onAdd)

    fun fitted(points: List<MapPoint>) = fitView(points, (box.width / density).toDouble(), (box.height / density).toDouble())

    /** Zooms by [by] levels and keeps the place under [at] where it is; [pan] moves the map with the finger. */
    fun move(by: Double, at: Offset, pan: Offset = Offset.Zero) {
        val v = view ?: return
        val zoom = (v.zoom + by).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val old = TILE_DP * density * 2.0.pow(v.zoom)
        val new = TILE_DP * density * 2.0.pow(zoom)
        val dx = at.x - box.width / 2.0
        val dy = at.y - box.height / 2.0
        view = MapView(
            (v.x + dx / old - (dx + pan.x) / new).coerceIn(0.0, 1.0),
            (v.y + dy / old - (dy + pan.y) / new).coerceIn(0.0, 1.0),
            zoom,
        )
    }

    LaunchedEffect(box) { if (box != IntSize.Zero && view == null) view = fitted(start) }
    LaunchedEffect(fit) { if (fit > 0 && all.isNotEmpty() && box != IntSize.Zero) view = fitted(all) }

    Box(
        modifier
            .clipToBounds()
            .background(s.surfaceContainerHighest)
            .onSizeChanged { box = it }
            .pointerInput(Unit) { detectTransformGestures { at, pan, zoom, _ -> move(ln(zoom.toDouble()) / ln(2.0), at, pan) } }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull() ?: continue
                        if (e.type == PointerEventType.Scroll && c.scrollDelta.y != 0f) {
                            move(-c.scrollDelta.y.coerceIn(-1f, 1f) * 0.4, c.position)
                            c.consume()
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { at ->
                        scope.launch {
                            var done = 0f
                            Animatable(0f).animateTo(1f) {
                                move((value - done).toDouble(), at)
                                done = value
                            }
                        }
                    },
                    onLongPress = { at ->
                        view?.let { v ->
                            val world = TILE_DP * density * 2.0.pow(v.zoom)
                            add(MapPoint.at(v.x + (at.x - box.width / 2.0) / world, v.y + (at.y - box.height / 2.0) / world))
                        }
                    },
                )
            },
    ) {
        val v = view ?: return@Box
        val world = TILE_DP * density * 2.0.pow(v.zoom)
        fun screenX(x: Double) = (x - v.x) * world + box.width / 2.0
        fun screenY(y: Double) = (y - v.y) * world + box.height / 2.0

        // Tiles of the nearest whole zoom, stretched to the current one.
        val z = round(v.zoom).toInt().coerceIn(0, 19)
        val n = 1 shl z
        val tile = world / n
        val xs = floor((v.x - box.width / 2.0 / world) * n).toInt()..floor((v.x + box.width / 2.0 / world) * n).toInt()
        val ys = floor((v.y - box.height / 2.0 / world) * n).toInt()..floor((v.y + box.height / 2.0 / world) * n).toInt()
        for (ty in ys) for (tx in xs) {
            if (ty !in 0 until n) continue
            key(z, tx, ty) {
                val left = floor(screenX(tx.toDouble() / n)).toInt()
                val top = floor(screenY(ty.toDouble() / n)).toInt()
                AsyncImage(
                    "https://tile.openstreetmap.org/$z/${tx.mod(n)}/$ty.png", null,
                    Modifier.offset { IntOffset(left, top) }.size(((tile + 1) / density).dp),
                    contentScale = ContentScale.FillBounds,
                    colorFilter = if (dark) darkTiles else null,
                )
            }
        }

        if (line.size > 1) {
            val color = s.primary
            Canvas(Modifier.fillMaxSize()) {
                val path = Path()
                line.forEachIndexed { i, p ->
                    val x = screenX(p.x).toFloat()
                    val y = screenY(p.y).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, Color.White, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(path, color, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }

        marks.forEachIndexed { i, m ->
            val alone = here && marks.size == 1
            val color = when {
                alone -> s.primary
                i == 0 -> s.tertiary
                i == marks.lastIndex -> s.error
                else -> s.primary
            }
            val on = when (color) {
                s.tertiary -> s.onTertiary
                s.error -> s.onError
                else -> s.onPrimary
            }
            val half = 17 * density
            val x = screenX(m.at.x)
            val y = screenY(m.at.y)
            if (abs(x) < 1e6 && abs(y) < 1e6) {
                Box(
                    Modifier
                        .offset { IntOffset((x - half).roundToInt(), (y - half).roundToInt()) }
                        .size(34.dp)
                        .shadow(6.dp, CircleShape)
                        .background(color, CircleShape)
                        .border(3.dp, Color.White, CircleShape)
                        .m3Clickable(onClick = { onRemove(i) }, shape = CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (alone) Icon(Icons.Rounded.MyLocation, m.label, Modifier.size(18.dp), tint = on)
                    else Text("${i + 1}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold, color = on)
                }
            }
        }

        Text(
            "© OpenStreetMap",
            Modifier.align(Alignment.BottomStart).background(s.surface.copy(alpha = 0.75f), RoundedCornerShape(topEnd = 8.dp))
                .m3Clickable(onClick = { M3Overlay.openUrl("https://www.openstreetmap.org/copyright") }, shape = RoundedCornerShape(topEnd = 8.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = s.onSurface,
        )
    }
}
