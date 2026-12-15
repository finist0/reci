package org.kostja.reci.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import org.kostja.reci.data.FontSize
import org.kostja.reci.data.Prefs

// The text of a card follows "Размер шрифта" (FontSize.scale), on top of the font scale of the
// system: every sp in it is the system's size times the factor. The headword has the setting for
// its size already and keeps the density outside (Unscaled), as do the menus and dialogs a card
// opens. A dp size that goes with the text, such as a speaker beside it, is times LocalCardScale.
val LocalCardScale = compositionLocalOf { 1f }

private val LocalOuterDensity = compositionLocalOf<Density?> { null }

// Linear on top of the system's conversion: a density of fontScale × k of its own would take the
// non-linear curve of Android 14 for that scale, and the text would not grow by k.
private class ScaledText(private val outer: Density, private val k: Float) : Density {
    override val density: Float get() = outer.density
    override val fontScale: Float get() = outer.fontScale * k
    override fun TextUnit.toDp(): Dp = with(outer) { this@toDp.toDp() } * k
    override fun Dp.toSp(): TextUnit = with(outer) { (this@toSp / k).toSp() }
}

@Composable
fun CardTextScale(content: @Composable () -> Unit) {
    val outer = LocalDensity.current
    val k = FontSize.scale(Prefs.wordSize)
    // At the default size the density is the system's own, so the card is as it was.
    val inner = remember(outer, k) { if (k == 1f) outer else ScaledText(outer, k) }
    CompositionLocalProvider(LocalDensity provides inner, LocalOuterDensity provides outer, LocalCardScale provides k, content = content)
}

// What keeps the sizes of the system inside a card: the headword and the menus over the card.
@Composable
fun Unscaled(content: @Composable () -> Unit) {
    val outer = LocalOuterDensity.current ?: LocalDensity.current
    CompositionLocalProvider(LocalDensity provides outer, LocalCardScale provides 1f, content = content)
}
