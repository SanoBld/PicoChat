package com.picochat.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.picochat.app.data.store.Prefs
import com.picochat.app.resources.Res
import com.picochat.app.resources.google_sans_flex_24pt_bold
import com.picochat.app.resources.google_sans_flex_24pt_light
import com.picochat.app.resources.google_sans_flex_24pt_medium
import com.picochat.app.resources.google_sans_flex_24pt_regular
import com.picochat.app.resources.google_sans_flex_24pt_semi_bold
import com.picochat.app.resources.inter_24pt_bold
import com.picochat.app.resources.inter_24pt_semi_bold
import com.picochat.app.resources.inter_light
import com.picochat.app.resources.inter_medium
import com.picochat.app.resources.inter_regular
import com.picochat.app.resources.open_sans_bold
import com.picochat.app.resources.open_sans_light
import com.picochat.app.resources.open_sans_medium
import com.picochat.app.resources.open_sans_regular
import com.picochat.app.resources.open_sans_semi_bold
import com.picochat.app.resources.roboto_bold
import com.picochat.app.resources.roboto_light
import com.picochat.app.resources.roboto_medium
import com.picochat.app.resources.roboto_regular
import com.picochat.app.resources.space_grotesk_regular
import org.jetbrains.compose.resources.Font

/** Accent choices (seed colours): translation key to colour. */
val accentChoices: List<Pair<String, Int>> = listOf(
    "accent_teal" to 0xFF0F766E.toInt(),
    "accent_blue" to 0xFF1E5FD1.toInt(),
    "accent_purple" to 0xFF6750A4.toInt(),
    "accent_green" to 0xFF2E7D32.toInt(),
    "accent_red" to 0xFFC62828.toInt(),
    "accent_orange" to 0xFFEF6C00.toInt(),
    "accent_pink" to 0xFFD81B60.toInt(),
    "accent_neutral" to 0xFF5F6368.toInt(),
)

/** Colour algorithms: pref value to translation key. */
val paletteChoices: List<Pair<String, String>> = listOf(
    "tonalSpot" to "pal_tonal_spot",
    "vibrant" to "pal_vibrant",
    "expressive" to "pal_expressive",
    "neutral" to "pal_neutral",
    "rainbow" to "pal_rainbow",
    "fruitSalad" to "pal_fruit_salad",
    "monochrome" to "pal_monochrome",
)

/** Fonts of the original app: pref value to display name. Google Sans Flex is the default. */
val fontChoices: List<Pair<String, String>> = listOf(
    "GoogleSansFlex" to "Google Sans Flex",
    "Inter" to "Inter",
    "Roboto" to "Roboto",
    "OpenSans" to "Open Sans",
    "SpaceGrotesk" to "Space Grotesk",
)

private fun paletteStyleOf(key: String): PaletteStyle = when (key) {
    "vibrant" -> PaletteStyle.Vibrant
    "expressive" -> PaletteStyle.Expressive
    "neutral" -> PaletteStyle.Neutral
    "rainbow" -> PaletteStyle.Rainbow
    "fruitSalad" -> PaletteStyle.FruitSalad
    "monochrome" -> PaletteStyle.Monochrome
    else -> PaletteStyle.TonalSpot
}

@Composable
private fun fontFamilyOf(key: String): FontFamily = when (key) {
    "Inter" -> FontFamily(
        Font(Res.font.inter_light, FontWeight.Light),
        Font(Res.font.inter_regular, FontWeight.Normal),
        Font(Res.font.inter_medium, FontWeight.Medium),
        Font(Res.font.inter_24pt_semi_bold, FontWeight.SemiBold),
        Font(Res.font.inter_24pt_bold, FontWeight.Bold),
    )
    "Roboto" -> FontFamily(
        Font(Res.font.roboto_light, FontWeight.Light),
        Font(Res.font.roboto_regular, FontWeight.Normal),
        Font(Res.font.roboto_medium, FontWeight.Medium),
        Font(Res.font.roboto_bold, FontWeight.Bold),
    )
    "OpenSans" -> FontFamily(
        Font(Res.font.open_sans_light, FontWeight.Light),
        Font(Res.font.open_sans_regular, FontWeight.Normal),
        Font(Res.font.open_sans_medium, FontWeight.Medium),
        Font(Res.font.open_sans_semi_bold, FontWeight.SemiBold),
        Font(Res.font.open_sans_bold, FontWeight.Bold),
    )
    "SpaceGrotesk" -> FontFamily(Font(Res.font.space_grotesk_regular, FontWeight.Normal))
    else -> FontFamily(
        Font(Res.font.google_sans_flex_24pt_light, FontWeight.Light),
        Font(Res.font.google_sans_flex_24pt_regular, FontWeight.Normal),
        Font(Res.font.google_sans_flex_24pt_medium, FontWeight.Medium),
        Font(Res.font.google_sans_flex_24pt_semi_bold, FontWeight.SemiBold),
        Font(Res.font.google_sans_flex_24pt_bold, FontWeight.Bold),
    )
}

/** The Material 3 type scale set in the chosen font, with the emphasised weights of the expressive style. */
@Composable
private fun picoTypography(): Typography {
    val family = fontFamilyOf(Prefs.appFont.value)
    fun TextStyle.f() = copy(fontFamily = family)
    val d = Typography()
    return d.copy(
        displayLarge = d.displayLarge.f().copy(fontWeight = FontWeight.Bold),
        displayMedium = d.displayMedium.f().copy(fontWeight = FontWeight.Bold),
        displaySmall = d.displaySmall.f().copy(fontWeight = FontWeight.SemiBold),
        headlineLarge = d.headlineLarge.f().copy(fontWeight = FontWeight.Bold),
        headlineMedium = d.headlineMedium.f().copy(fontWeight = FontWeight.Bold),
        headlineSmall = d.headlineSmall.f().copy(fontWeight = FontWeight.SemiBold),
        titleLarge = d.titleLarge.f().copy(fontWeight = FontWeight.SemiBold),
        titleMedium = d.titleMedium.f().copy(fontWeight = FontWeight.SemiBold),
        titleSmall = d.titleSmall.f().copy(fontWeight = FontWeight.Medium),
        bodyLarge = d.bodyLarge.f(),
        bodyMedium = d.bodyMedium.f(),
        bodySmall = d.bodySmall.f(),
        labelLarge = d.labelLarge.f().copy(fontWeight = FontWeight.SemiBold),
        labelMedium = d.labelMedium.f().copy(fontWeight = FontWeight.Medium),
        labelSmall = d.labelSmall.f().copy(fontWeight = FontWeight.Medium),
    )
}

/** True when the device offers Material You colours from the wallpaper (Android 12+). */
fun isDynamicColorSupported(): Boolean = systemColorScheme(false) != null

/** Darkest surfaces for OLED screens; containers keep a hint of the tint so layers stay readable. */
private fun ColorScheme.pureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = lerp(Color.Black, surfaceContainerLow, 0.45f),
    surfaceContainer = lerp(Color.Black, surfaceContainer, 0.55f),
    surfaceContainerHigh = lerp(Color.Black, surfaceContainerHigh, 0.65f),
    surfaceContainerHighest = lerp(Color.Black, surfaceContainerHighest, 0.75f),
)

/** Every role fades to its new value (theme, wallpaper or accent change) instead of jumping. */
@Composable
private fun ColorScheme.animated(): ColorScheme {
    val spec = spring<Color>(dampingRatio = 1f, stiffness = 380f)
    @Composable
    fun c(color: Color): Color = animateColorAsState(color, spec, label = "scheme").value
    return copy(
        background = c(background),
        error = c(error),
        errorContainer = c(errorContainer),
        inverseOnSurface = c(inverseOnSurface),
        inversePrimary = c(inversePrimary),
        inverseSurface = c(inverseSurface),
        onBackground = c(onBackground),
        onError = c(onError),
        onErrorContainer = c(onErrorContainer),
        onPrimary = c(onPrimary),
        onPrimaryContainer = c(onPrimaryContainer),
        onPrimaryFixed = c(onPrimaryFixed),
        onPrimaryFixedVariant = c(onPrimaryFixedVariant),
        onSecondary = c(onSecondary),
        onSecondaryContainer = c(onSecondaryContainer),
        onSecondaryFixed = c(onSecondaryFixed),
        onSecondaryFixedVariant = c(onSecondaryFixedVariant),
        onSurface = c(onSurface),
        onSurfaceVariant = c(onSurfaceVariant),
        onTertiary = c(onTertiary),
        onTertiaryContainer = c(onTertiaryContainer),
        onTertiaryFixed = c(onTertiaryFixed),
        onTertiaryFixedVariant = c(onTertiaryFixedVariant),
        outline = c(outline),
        outlineVariant = c(outlineVariant),
        primary = c(primary),
        primaryContainer = c(primaryContainer),
        primaryFixed = c(primaryFixed),
        primaryFixedDim = c(primaryFixedDim),
        scrim = c(scrim),
        secondary = c(secondary),
        secondaryContainer = c(secondaryContainer),
        secondaryFixed = c(secondaryFixed),
        secondaryFixedDim = c(secondaryFixedDim),
        surface = c(surface),
        surfaceBright = c(surfaceBright),
        surfaceContainer = c(surfaceContainer),
        surfaceContainerHigh = c(surfaceContainerHigh),
        surfaceContainerHighest = c(surfaceContainerHighest),
        surfaceContainerLow = c(surfaceContainerLow),
        surfaceContainerLowest = c(surfaceContainerLowest),
        surfaceDim = c(surfaceDim),
        surfaceTint = c(surfaceTint),
        surfaceVariant = c(surfaceVariant),
        tertiary = c(tertiary),
        tertiaryContainer = c(tertiaryContainer),
        tertiaryFixed = c(tertiaryFixed),
        tertiaryFixedDim = c(tertiaryFixedDim),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PicoTheme(content: @Composable () -> Unit) {
    val dark = when (Prefs.themeMode.value) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val seed = Color(Prefs.accent.value)
    val style = paletteStyleOf(Prefs.paletteStyle.value)
    val system = if (Prefs.dynamicColor.value) systemColorScheme(dark) else null
    val base = system ?: remember(seed, dark, style) { dynamicColorScheme(seedColor = seed, isDark = dark, style = style) }
    val scheme = (if (dark && Prefs.pureBlack.value) base.pureBlack() else base).animated()
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        shapes = PicoShapes,
        typography = picoTypography(),
        content = content,
    )
}
