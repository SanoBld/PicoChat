package com.picochat.app.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val brandCache = HashMap<String, ImageVector?>()

/** Name of a logo from a path like "assets/icons/github.svg" or from a plain name. */
private fun brandKey(asset: String): String =
    asset.substringAfterLast('/').substringBeforeLast('.').lowercase()

/** The logo in one colour, to be tinted, or null when the app has no logo with that name. */
internal fun brandVector(asset: String): ImageVector? {
    val key = brandKey(asset)
    return brandCache.getOrPut(key) { (BrandPaths.all["$key-mono"] ?: BrandPaths.all[key])?.toVector(key) { SolidColor(Color.Black) } }
}

/** The logo in its own colours. The parts that have none are black, or white on a [dark] background. */
private fun colorVector(key: String, svg: BrandSvg, dark: Boolean): ImageVector? =
    brandCache.getOrPut("$key/$dark") {
        svg.toVector(key) { layer ->
            val g = layer.gradient
            when {
                g != null -> Brush.linearGradient(
                    *g.stops.map { (at, color) -> at to Color(color) }.toTypedArray(),
                    start = Offset(g.x1, g.y1), end = Offset(g.x2, g.y2),
                )
                layer.color != null -> SolidColor(Color(layer.color))
                else -> SolidColor(if (dark) Color.White else Color.Black)
            }
        }
    }

private fun BrandSvg.toVector(name: String, fill: (BrandLayer) -> Brush): ImageVector {
    val b = ImageVector.Builder(name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = width, viewportHeight = height)
    b.addGroup(translationX = -minX, translationY = -minY)
    for (layer in layers) {
        b.addPath(
            pathData = PathParser().parsePathString(layer.d).toNodes(),
            pathFillType = if (layer.evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
            fill = fill(layer),
            fillAlpha = layer.alpha,
        )
    }
    b.clearGroup()
    return b.build()
}

private fun isDark(background: Color) = background.luminance() < 0.18f

private fun contrast(a: Color, b: Color): Float {
    val x = a.luminance() + 0.05f
    val y = b.luminance() + 0.05f
    return if (x > y) x / y else y / x
}

/**
 * True when the logo has colours of its own that can be seen on [background]: a lime logo on white, or a deep blue one
 * on black, is drawn in the colour of the text instead. Light backgrounds need less contrast for the same comfort.
 */
internal fun showsItsColors(asset: String, background: Color): Boolean {
    val colors = BrandPaths.all[brandKey(asset)]?.layers.orEmpty().flatMap { layer ->
        layer.gradient?.stops?.map { Color(it.second) }?.filter { it.alpha > 0.5f } ?: listOfNotNull(layer.color?.let { Color(it) })
    }
    return colors.isNotEmpty() && colors.maxOf { contrast(it, background) } >= if (isDark(background)) 3f else 2.2f
}

/**
 * Logo of an AI or a service (chatgpt, claude, gemini, mistral, huggingface, github…).
 * [asset] can be a file path or just the name. When it is null or unknown, [fallback] is drawn.
 *
 * Without [color], the logo keeps its own colours, as long as they can be read on the background [on].
 * On a filled or tinted background, give [color]: the logo is then drawn in that single colour.
 */
@Composable
fun BrandIcon(
    asset: String?,
    fallback: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color? = null,
    on: Color = MaterialTheme.colorScheme.surface,
) {
    val key = asset?.let(::brandKey)
    val svg = key?.let { BrandPaths.all[it] }
    if (key == null || svg == null) {
        Icon(fallback, contentDescription = null, tint = color ?: MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier.size(size))
        return
    }
    val own = color == null && remember(key, on) { showsItsColors(key, on) }
    val vector = (if (own) colorVector(key, svg, isDark(on)) else brandVector(key)) ?: fallback
    Icon(
        vector, contentDescription = null, modifier = modifier.size(size),
        tint = if (own) Color.Unspecified else color ?: MaterialTheme.colorScheme.onSurface,
    )
}

/** The logo in its own colours on a neutral cookie, as the picture of a line. */
@Composable
fun LogoBadge(asset: String, fallback: ImageVector, size: Dp = 44.dp, modifier: Modifier = Modifier) {
    val background = MaterialTheme.colorScheme.surfaceContainerHighest
    M3CookieBadge(background, modifier, size) { BrandIcon(asset, fallback, size = size * 0.55f, on = background) }
}

/** First match wins: "DeepSeek-R1-Distill-Qwen" is from DeepSeek, "Llama-3.1-Nemotron" from NVIDIA. */
private val makers: List<Pair<Regex, String>> = listOf(
    "deepseek" to "deepseek",
    "nemotron|nvidia" to "nvidia",
    "gemini" to "gemini",
    "gemma" to "google",
    "claude|anthropic" to "claude",
    "mistral|mixtral|ministral|devstral|codestral|magistral|pixtral|voxtral" to "mistral",
    "gpt-oss|chatgpt|\\bgpt-?[2-9](?!all)|\\bo[134]\\b|dall-e|openai" to "chatgpt",
    "\\bgrok" to "grok",
    "qwen|\\bqwq" to "qwen",
    "smollm|smolvlm|huggingface" to "huggingface",
    "llama" to "meta",
    "\\bphi[-_ ]?\\d|microsoft" to "microsoft",
    "granite" to "ibm",
    "command-[ra]|\\baya\\b|cohere" to "cohere",
    "\\b(chat)?glm" to "zai",
    "kimi|moonshot" to "kimi",
    "minimax" to "minimax",
    "\\bolmo|\\bmolmo" to "ai2",
    "\\blfm" to "liquid",
    "falcon" to "tii",
    "\\bernie" to "ernie",
    "hunyuan" to "hunyuan",
    "\\bseed-|bytedance" to "bytedance",
    "\\byi-" to "yi",
    "exaone" to "lg",
    "\\bmimo" to "xiaomi",
    "\\bstep-?\\d|stepfun" to "stepfun",
    "jamba|\\bai21" to "ai21",
    "\\barcee" to "arcee",
    "\\bsonar|perplexity" to "perplexity",
    "stablelm|stable-diffusion|stabilityai" to "stability",
    "\\bsolar-" to "upstage",
).map { (names, logo) -> Regex(names, RegexOption.IGNORE_CASE) to logo }

/** Logo of the maker of a model, from its name or its address, or null when the app does not have it. */
fun makerLogo(model: String): String? = makers.firstOrNull { it.first.containsMatchIn(model) }?.second
