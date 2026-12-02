package org.kostja.reci.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.kostja.reci.data.Prefs
import kotlin.math.floor
import kotlin.math.pow

// Своя тема: a light or dark base and four colours, each from the swatches of that base; the
// rest of a palette follows from them. web/js/theme.js and ReciCore/Themes.swift derive the same
// colours, all three checked against tests/themes.json. Colours are 0xRRGGBB.
data class CustomTheme(val dark: Boolean, val bg: Int, val card: Int, val accent: Int, val word: Int) {
    val highlight get() = mix(card, accent, if (dark) 0.15 else 0.2)

    // What the editor warns about: "word" reads poorly on the card, "accent" hardly shows on it.
    // The text colours of the base read on every surface swatch.
    val warnings get() = listOfNotNull("word".takeIf { contrast(word, card) < 4.5 }, "accent".takeIf { contrast(accent, card) < 3.0 })

    // The palette of the same base closest in its four colours: the one stored as the theme for
    // the versions without Своя.
    val nearest get() = Palettes.indices.filter { Palettes[it].dark == dark }.minBy { i ->
        val p = Palettes[i]
        listOf(bg to p.bg, card to p.card, accent to p.accent, word to p.word).sumOf { (a, b) -> distance(a, b.rgb) }
    }

    // The link goes toward black, or white on a dark base, as the light palettes darken theirs by
    // hand, until it reads at 4.5:1 on every background it may sit on.
    val palette: Palette
        get() {
            val p = Palette(NAME, color(bg), color(card), color(accent), color(word), color(highlight), dark)
            val backs = listOf(bg, card, p.panel.rgb, highlight)
            val steps = (0..20).map { mix(accent, if (dark) 0xFFFFFF else 0, it / 20.0) }
            return p.copy(link = color(steps.firstOrNull { l -> backs.all { contrast(l, it) >= 4.5 } } ?: steps.last()))
        }

    val hex get() = listOf(bg, card, accent, word).map { "#%06X".format(it) }

    companion object {
        const val NAME = "Своя"

        // The colours as Prefs keeps them, "#RRGGBB"; null while any of them is missing or broken.
        fun of(dark: Boolean, hex: List<String?>): CustomTheme? {
            val c = hex.map { h -> h?.takeIf { HEX.matches(it) }?.drop(1)?.toInt(16) ?: return null }
            return CustomTheme(dark, c[0], c[1], c[2], c[3])
        }

        val stored get() = of(Prefs.customDark, Prefs.customColors)

        // Opening the editor on a palette starts from its colours: each one is among the swatches.
        fun from(p: Palette) = CustomTheme(p.dark, p.bg.rgb, p.card.rgb, p.accent.rgb, p.word.rgb)

        private val HEX = Regex("#[0-9A-Fa-f]{6}")
    }
}

class Swatches(val surface: List<Int>, val accent: List<Int>, val word: List<Int>)

val LightSwatches = Swatches(
    listOf(
        0xF5EFE6, 0xFFFCF7, 0xEAF1F2, 0xFFFFFF, 0xEEF2E6, 0xFFFFFB, 0xF3EDF2, 0xFFFCFE, 0xFAF4E3, 0xFFFDF6,
        0xF2F2EF, 0xE9EEF6, 0xF7ECEB, 0xEFEAF6, 0xE6F2EC, 0xF4EEDD, 0xFCF3EA, 0xEBEBE4, 0xF0F5F9, 0xFAF0F4,
    ),
    listOf(
        0xC2502D, 0x1F7A8C, 0x4F7F34, 0x8A3D6E, 0xB87A00, 0xB23A3A, 0xC8611E, 0x7A7A1F, 0x2E8A4E, 0x0E7C7B,
        0x0A72A0, 0x2F5DA8, 0x4B4FB5, 0x7445A8, 0xA63D8C, 0xC23A6E, 0x8C5A2B, 0x4E6378, 0x555A63, 0xD99A1E,
    ),
    listOf(
        0x2B2D42, 0x103B52, 0x263D1A, 0x3E1834, 0x4A3400, 0x1E1F24, 0x3A2A1E, 0x1F3A5F, 0x4A1C1C, 0x2E2A4F,
        0x0F3D3A, 0x3B3B3B, 0x5A2D0C, 0x2D4A2B, 0x45304A, 0x5C4033, 0x5C6B7A, 0x7B6F63, 0x6E5A8A, 0x8A6A3C,
    ),
)

val DarkSwatches = Swatches(
    listOf(
        0x14161B, 0x1D2027, 0x0E1626, 0x172238, 0x111612, 0x1A211B, 0x000000, 0x121212, 0x1E1E1E, 0x1B1726,
        0x241A1F, 0x1F1A14, 0x101C1C, 0x202428, 0x0F1419, 0x1A1410, 0x151B24, 0x1C2420, 0x221E2A, 0x2A2522,
    ),
    listOf(
        0xE59A55, 0x6CB4D4, 0x8DC26F, 0xF07B6A, 0xF2B84B, 0xE8D25A, 0xB7D86B, 0x5CC8A8, 0x4FC3D9, 0x7AA7F0,
        0x9C8CF0, 0xC58AE8, 0xE88AC4, 0xE06C75, 0xD4A373, 0xA8B4C4, 0xFFB4A2, 0xC9A0DC, 0x5E7F4A, 0x8A4E7A,
    ),
    listOf(
        0xF3E7D9, 0xE2EEF7, 0xE6F0E0, 0xF1EFEC, 0xFFFFFF, 0xF5E6C8, 0xE8DDF5, 0xF7DCE0, 0xDDF3EE, 0xE0E6FF,
        0xFFE9B3, 0xD7E3C7, 0xF0D9C0, 0xC9D6E3, 0xBFD9C2, 0xE5C8A8, 0xA9B4C2, 0x9FB89A, 0xB89F8F, 0x7D8594,
    ),
)

val Color.rgb get() = toArgb() and 0xFFFFFF

private fun color(rgb: Int) = Color(0xFF000000.toInt() or rgb)

private fun channels(c: Int) = listOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF)

// Rounded half up on every platform, so the three apps derive the same colours.
fun mix(a: Int, b: Int, t: Double): Int = channels(a).zip(channels(b))
    .map { (x, y) -> floor(x + (y - x) * t + 0.5).toInt() }
    .fold(0) { c, x -> c shl 8 or x }

// WCAG 2 relative luminance and contrast ratio.
fun luminance(c: Int): Double {
    val (r, g, b) = channels(c).map { it / 255.0 }.map { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

fun contrast(a: Int, b: Int): Double {
    val (x, y) = listOf(luminance(a), luminance(b)).sortedDescending()
    return (x + 0.05) / (y + 0.05)
}

private fun distance(a: Int, b: Int) = channels(a).zip(channels(b)).sumOf { (x, y) -> (x - y) * (x - y) }
