// The carousels of the model store: LastStats' "Discover" rows, with models instead of albums.
package com.picochat.app.ui.screens.models

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.picochat.app.data.hf.HfException
import com.picochat.app.data.hf.HfService
import com.picochat.app.data.model.HfModelSummary
import com.picochat.app.data.model.RecommendedModel
import com.picochat.app.data.model.formatBytes
import com.picochat.app.domain.DownloadState
import com.picochat.app.domain.DownloadTask
import com.picochat.app.domain.ModelManager
import com.picochat.app.l10n.tr
import com.picochat.app.ui.components.BrandIcon
import com.picochat.app.ui.components.CarouselCorner
import com.picochat.app.ui.components.M3CarouselRow
import com.picochat.app.ui.components.M3WavyCircle
import com.picochat.app.ui.components.carouselIsStrip
import com.picochat.app.ui.components.coverSize
import com.picochat.app.ui.theme.MaterialShapes
import com.picochat.app.ui.theme.m3Clickable
import com.picochat.app.ui.theme.toShape
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** A row of the store filled by Hugging Face. */
internal enum class Shelf(val title: String, private val query: String = "", private val sort: String = "downloads", private val task: String = "") {
    TRENDING("store_trending", sort = "trendingScore"),
    VISION("store_vision", task = "image-text-to-text"),
    CODE("store_code", query = "coder");

    suspend fun load(): List<HfModelSummary> = HfService.search(query, limit = 12, sort = sort, task = task)
}

/** The shelves already loaded, kept while the app runs: changing tab does not ask Hugging Face again. */
internal object Shelves {
    private val found = mutableStateMapOf<Pair<String, Shelf>, List<HfModelSummary>>()

    /** Null while it loads. Empty when nothing came: the row is then left out, the list below tells what went wrong. */
    operator fun get(shelf: Shelf): List<HfModelSummary>? = found[HfService.endpoint() to shelf]

    suspend fun load(shelf: Shelf) {
        val key = HfService.endpoint() to shelf
        if (!found[key].isNullOrEmpty()) return
        found.remove(key)
        found[key] = try {
            shelf.load()
        } catch (_: HfException) {
            emptyList()
        }
    }
}

/** Logo of the maker, for the families whose logo ships with the app. */
internal fun makerLogo(model: String): String? {
    val name = model.lowercase()
    return when {
        "gemma" in name -> "google"
        "deepseek" in name -> "deepseek"
        listOf("mistral", "mixtral", "ministral", "devstral", "codestral", "magistral").any { it in name } -> "mistral"
        "gpt-oss" in name -> "chatgpt"
        else -> null
    }
}

/** Drawn cover of a model: its logo or first letter in a Material shape, always the same for one repo. */
@Composable
private fun BoxScope.ModelCover(repo: String, name: String) {
    val tint = tintOf(repo, MaterialTheme.colorScheme)
    val shapes = remember {
        with(MaterialShapes) { listOf(Cookie9, Clover4, Sunny, Cookie6, Flower, Clover8, Cookie12, SoftBurst) }.map { it.toShape() }
    }
    val shape = shapes[repo.fold(3) { h, c -> (h * 17 + c.code) and 0xFFFFF } % shapes.size]
    BoxWithConstraints(Modifier.fillMaxSize().background(tint.container), contentAlignment = Alignment.Center) {
        val side = maxWidth
        Box(Modifier.size(side * 0.86f).background(tint.accent.copy(alpha = 0.14f), shape))
        Box(Modifier.size(side * 0.5f).background(tint.accent, shape), contentAlignment = Alignment.Center) {
            val logo = makerLogo(name)
            if (logo != null) BrandIcon(logo, Icons.Rounded.Memory, size = side * 0.22f, color = tint.onAccent)
            else Text(
                name.firstOrNull()?.uppercase() ?: "?", color = tint.onAccent, fontWeight = FontWeight.Black,
                style = MaterialTheme.typography.displaySmall,
            )
        }
    }
}

/** Name without the "-GGUF" that every model of the store ends with. */
internal val HfModelSummary.shortName: String get() = name.replace(Regex("[-_.]gguf$", RegexOption.IGNORE_CASE), "")

/** Small label in the corner of a cover, as the play count on LastStats' covers. */
@Composable
private fun BoxScope.CoverPill(text: String, icon: ImageVector? = null) {
    val s = MaterialTheme.colorScheme
    Row(
        Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(16.dp)).background(s.surface).padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = 3.dp).size(12.dp), tint = s.primary)
        Text(text, color = s.onSurface, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
    }
}

/** Share done in a wavy circle. A tap does nothing: the "Downloads" tab has the buttons. */
@Composable
internal fun DownloadCircle(task: DownloadTask, size: Dp) {
    val s = MaterialTheme.colorScheme
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        M3WavyCircle(value = task.shownProgress, size = size)
        if (task.totalBytes > 0) {
            Text("${(task.progress * 100).roundToInt()}", color = s.onSurface, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        }
    }
}

/** Corner button of a cover: get, then the wave of the download, then a tick. */
@Composable
private fun BoxScope.CoverAction(repo: String, busy: Boolean, onGet: () -> Unit) {
    val s = MaterialTheme.colorScheme
    val installed by ModelManager.installed.collectAsState()
    val tasks by ModelManager.tasks.collectAsState()
    val here = installed.any { it.repo == repo }
    val task = tasks.values.firstOrNull { it.repo == repo && it.state != DownloadState.FAILED }
    val place = Modifier.align(Alignment.BottomEnd).padding(8.dp).size(44.dp).clip(CircleShape)
    when {
        task != null -> Box(place.background(s.surface), contentAlignment = Alignment.Center) { DownloadCircle(task, 38.dp) }
        here -> Box(place.background(s.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Check, tr("store_installed"), tint = s.onPrimary)
        }
        busy -> Box(place.background(s.surface), contentAlignment = Alignment.Center) { M3WavyCircle(size = 38.dp) }
        else -> Box(place.background(s.surface).m3Clickable(onGet, shape = CircleShape, role = Role.Button), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Download, tr("store_get"), tint = s.primary)
        }
    }
}

@Composable
private fun CoverCaption(title: String, subtitle: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The suggestions of the app. The corner button downloads the usual file, a tap opens the details. */
@Composable
internal fun FeaturedCarousel(models: List<RecommendedModel>, group: Any, onOpen: (RecommendedModel) -> Unit) {
    val scope = rememberCoroutineScope()
    var starting by remember { mutableStateOf(emptySet<String>()) }
    M3CarouselRow(
        models, onOpen, Modifier.padding(top = 12.dp), group, itemKey = { it.repo },
        cover = { ModelCover(it.repo, it.title) },
        badges = { m ->
            CoverPill(m.params, if (m.vision) Icons.Rounded.Visibility else null)
            CoverAction(m.repo, m.repo in starting) {
                if (m.repo !in starting) scope.launch {
                    starting = starting + m.repo
                    try {
                        installRecommended(m, vision = false)
                    } finally {
                        starting = starting - m.repo
                    }
                }
            }
        },
        caption = { CoverCaption(it.title, "${it.maker} · ~${formatBytes(it.approxMb * 1024L * 1024L)}") },
    )
}

/** One [shelf] with its title. Both the button and a tap open the files of the model: their size is only known there. */
@Composable
internal fun ShelfCarousel(shelf: Shelf, onOpen: (String) -> Unit) {
    val models = Shelves[shelf]
    if (models != null && models.isEmpty()) return
    Column {
        SectionTitle(tr(shelf.title), Modifier.padding(horizontal = 14.dp))
        if (models == null) {
            // Loading: one rounded card the size of a cover, the wave in the middle.
            BoxWithConstraints(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 56.dp)) {
                Box(
                    Modifier.size(coverSize(maxWidth, carouselIsStrip(maxWidth))).clip(RoundedCornerShape(CarouselCorner))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) { M3WavyCircle(size = 56.dp) }
            }
        } else {
            M3CarouselRow(
                models, { onOpen(it.id) }, Modifier.padding(top = 8.dp), itemKey = { it.id },
                cover = { ModelCover(it.id, it.name) },
                badges = {
                    CoverPill(compactCount(it.downloads), Icons.Rounded.Download)
                    CoverAction(it.id, busy = false) { onOpen(it.id) }
                },
                caption = { CoverCaption(it.shortName, if (it.gated) "${it.author} · ${tr("gated")}" else it.author) },
            )
        }
    }
}

/** Fills the shelves, all at once. A new [attempt] asks again for those that failed. */
@Composable
internal fun LoadShelves(attempt: Int) {
    val endpoint = HfService.endpoint()
    Shelf.entries.forEach { shelf -> LaunchedEffect(shelf, endpoint, attempt) { Shelves.load(shelf) } }
}
