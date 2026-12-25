package org.kostja.reci.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import org.kostja.reci.R
import org.kostja.reci.data.Prefs

data class Palette(
    val name: String,
    val bg: Color,
    val card: Color,
    val accent: Color,
    val word: Color,
    val highlight: Color,
    val dark: Boolean,
    // The accent of a word that is a link: in some light themes the accent itself reads too faint
    // as text on their light backgrounds, so those darken it to 4.5:1 at least on every one.
    val link: Color = accent,
    val winter: Boolean = false,
) {
    // What is filled with the colour of the theme and has a label on it: a button, a chip that is
    // on, a tick. The label reads at 4.5:1. It is dark on the pale accents of the dark palettes and
    // white elsewhere, on the link shade where the accent is too light, on a deeper blue in winter.
    val buttonFill get() = when {
        winter -> Color(0xFF2879AF)
        dark || 1.05f / (accent.luminance() + 0.05f) >= 4.5f -> accent
        else -> link
    }
    val buttonLabel get() = if (dark && !winter) bg else Color.White
    // On the green of Know, and on the grey of an article to read later.
    val markLabel get() = if (dark) bg else Color.White
    // The edge of a tip of a tour: the divider of a dark theme is lost on the dimmed screen.
    val tourEdge get() = if (dark) faint else divider
    val band get() = bg
    val content get() = bg
    val text get() = if (dark) Color(0xFFF1EFEC) else Color(0xFF1E1F24)
    val meaning get() = text
    val secondary get() = if (dark) Color(0xFFA3A7AF) else Color(0xFF6E6A64)
    val faint get() = if (dark) Color(0xFF6F737B) else Color(0xFFA8A29A)
    val clock get() = text
    val divider get() = if (dark) Color(0xFF2B2E35) else Color(0xFFEAE3D8)
    // The grey panel of the dark base stands out in the blue of the winter card.
    val panel get() = if (winter) Color(0xFF142B44) else if (dark) Color(0xFF262A32) else Color(0xFFF3EDE3)
    val track get() = panel
    val chipText get() = secondary
    val markOff get() = faint
}

val MarkDontKnow = Color(0xFFD64545)
val MarkUnsure = Color(0xFFE0A526)

val Palettes = listOf(
    Palette("Кајмак", Color(0xFFF5EFE6), Color(0xFFFFFCF7), Color(0xFFC2502D), Color(0xFF2B2D42), Color(0xFFF6DDD2), false, Color(0xFFA54426)),
    Palette("Дунав", Color(0xFFEAF1F2), Color(0xFFFFFFFF), Color(0xFF1F7A8C), Color(0xFF103B52), Color(0xFFD3E9EE), false, Color(0xFF1B6B7B)),
    Palette("Липа", Color(0xFFEEF2E6), Color(0xFFFFFFFB), Color(0xFF4F7F34), Color(0xFF263D1A), Color(0xFFDCE9CF), false, Color(0xFF446D2D)),
    Palette("Шљива", Color(0xFFF3EDF2), Color(0xFFFFFCFE), Color(0xFF8A3D6E), Color(0xFF3E1834), Color(0xFFEFDCE9), false),
    Palette("Сунцокрет", Color(0xFFFAF4E3), Color(0xFFFFFDF6), Color(0xFFB87A00), Color(0xFF4A3400), Color(0xFFF6E6B8), false, Color(0xFF8A5C00)),
    Palette("Ноћ", Color(0xFF14161B), Color(0xFF1D2027), Color(0xFFD48F4E), Color(0xFFF3E7D9), Color(0xFF3A2C20), true),
    Palette("Мастило", Color(0xFF0E1626), Color(0xFF172238), Color(0xFF66AAC9), Color(0xFFE2EEF7), Color(0xFF1E3A4D), true),
    Palette("Шума", Color(0xFF111612), Color(0xFF1A211B), Color(0xFF7EAF63), Color(0xFFE6F0E0), Color(0xFF26382A), true),
)

val Serif = FontFamily(
    Font(R.font.literata, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.literata, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.literata, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.literata, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

val Display = FontFamily(Font(R.font.ruslan_display))

// The Know mark is always green: the accent where it is green itself, the Lipa green elsewhere.
val Palette.known get() = when {
    accent.green > accent.red && accent.green > accent.blue -> accent
    dark -> Color(0xFF5B9440)
    else -> Color(0xFF4F7F34)
}

// The edges of a chosen cell of the letter snake and of a finished one: the fill, taken three fifths
// of the way to the colour of words, so darker than the fill in a light theme and lighter in a dark one.
val Palette.chosenEdge get() = edge(buttonFill, word)
val Palette.finishedEdge get() = edge(known, word)

// By channel, as on the web: lerp of Compose mixes in another colour space.
private fun edge(fill: Color, word: Color): Color {
    fun mix(a: Float, b: Float) = (2 * a + 3 * b) / 5
    return Color(mix(fill.red, word.red), mix(fill.green, word.green), mix(fill.blue, word.blue))
}

val Palette.titleRed get() = if (dark) Color(0xFFE5574A) else Color(0xFFB8322A)

val LocalPalette =staticCompositionLocalOf { Palettes[2] }

// The palette on screen: Авто is Липа or Шума as the system is light or dark, any other mode the
// palette of theme (Prefs.themeMode).
fun themePalette(systemDark: Boolean): Palette {
    if (WinterTheme.from(Prefs.themeMode) != null) return WinterPalette
    if (Prefs.themeMode == "auto") return Palettes[if (systemDark) 7 else 2]
    return Palettes.getOrElse(Prefs.theme) { Palettes[2] }
}

// Dialogs, fields and menus take the surface containers and outlines; left out, they come in the
// default lavender of Material 3. The primary colour is the ground of a button and also the text of
// one without a ground: on a dark card that stays the accent.
internal fun Palette.scheme() = if (dark) {
    darkColorScheme(
        primary = accent,
        onPrimary = bg,
        background = bg,
        surface = card,
        onSurface = text,
        onSurfaceVariant = secondary,
        surfaceVariant = panel,
        surfaceContainerLowest = card,
        surfaceContainerLow = card,
        surfaceContainer = card,
        surfaceContainerHigh = card,
        surfaceContainerHighest = panel,
        outline = faint,
        outlineVariant = divider,
    )
} else {
    lightColorScheme(
        primary = buttonFill,
        onPrimary = buttonLabel,
        background = bg,
        surface = card,
        onSurface = text,
        onSurfaceVariant = secondary,
        surfaceVariant = panel,
        surfaceContainerLowest = card,
        surfaceContainerLow = card,
        surfaceContainer = card,
        surfaceContainerHigh = card,
        surfaceContainerHighest = panel,
        outline = faint,
        outlineVariant = divider,
    )
}

// A change of the system theme recreates the activities, the lock card's too, and they read it
// again here. `overlay` is drawn over the whole window, on a tablet too, where the content takes
// a column in the middle.
@Composable
fun ReciTheme(overlay: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    val p = themePalette(isSystemInDarkTheme())
    // enableEdgeToEdge() follows the system theme; the bar icons must follow ours.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !p.dark
                isAppearanceLightNavigationBars = !p.dark
            }
        }
    }
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = p.scheme()) { Adaptive(p, content, overlay) }
    }
}

// A tablet gets the phone layout a size larger, in a column of reading width in the middle of
// the screen: stretched to the full width, lines grow too long and the buttons drift apart.
@Composable
private fun Adaptive(p: Palette, content: @Composable () -> Unit, overlay: @Composable () -> Unit) {
    val cfg = LocalConfiguration.current
    if (cfg.smallestScreenWidthDp < 600) {
        content()
        overlay()
        return
    }
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density * 1.15f, d.fontScale)) {
        Box(Modifier.fillMaxSize().background(p.bg), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 680.dp).fillMaxSize()) { content() }
            overlay()
        }
    }
}

// The manifest keeps both activities upright, so a phone starts in portrait with no relaunch. A
// tablet has room for a card either way and gets its freedom back here. The request outlives a
// relaunch, so a phone sets portrait again: a folding phone opened up turns, folded again it
// does not.
fun Activity.uprightOnPhonesOnly() {
    requestedOrientation = if (resources.configuration.smallestScreenWidthDp < 600) {
        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    } else {
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}
