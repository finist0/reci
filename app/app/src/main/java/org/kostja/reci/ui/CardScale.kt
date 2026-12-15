package org.kostja.reci.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import org.kostja.reci.data.FontSize
import org.kostja.reci.data.Prefs

// The text of a card follows "Размер шрифта" (FontSize.scale), on top of the font scale of the
// system: every text in it is the size the system gives its sp, times the factor. Each size of the
// card text goes through card(), and the default style of the card is scaled the same way. The
// headword has the setting for its size already and keeps the sizes outside (Unscaled), as do the
// menus and dialogs a card opens. A dp size that goes with the text, such as a speaker beside it,
// is times LocalCardScale.
//
// Not a density of the card's own: a text lays itself out in the density of its measure scope,
// which carries only the density and the font scale, so its own conversion of sp never reaches the
// text, and a font scale of the system times the factor takes the non-linear curve of large fonts.
val LocalCardScale = compositionLocalOf { 1f }

private val LocalOuterTextStyle = compositionLocalOf<TextStyle?> { null }

// [this] in sp of the card text: the size the system gives it, times k, back in sp of the system.
// The curve of large fonts maps sp to dp and back the same way, so the text is drawn exactly k
// times the size it had.
fun TextUnit.scaled(d: Density, k: Float): TextUnit = if (k == 1f || !isSp) this else with(d) { (toDp() * k).toSp() }

@Composable
@ReadOnlyComposable
fun TextUnit.card(): TextUnit = scaled(LocalDensity.current, LocalCardScale.current)

@Composable
fun CardTextScale(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    val k = FontSize.scale(Prefs.wordSize)
    val outer = LocalTextStyle.current
    // At the default size the style is the theme's own, so the card is as it was.
    val style = remember(outer, d, k) {
        if (k == 1f) outer else outer.copy(fontSize = outer.fontSize.scaled(d, k), lineHeight = outer.lineHeight.scaled(d, k), letterSpacing = outer.letterSpacing.scaled(d, k))
    }
    CompositionLocalProvider(LocalTextStyle provides style, LocalOuterTextStyle provides outer, LocalCardScale provides k, content = content)
}

// What keeps the sizes of the system inside a card: the headword and the menus over the card.
@Composable
fun Unscaled(content: @Composable () -> Unit) {
    val outer = LocalOuterTextStyle.current ?: LocalTextStyle.current
    CompositionLocalProvider(LocalTextStyle provides outer, LocalCardScale provides 1f, content = content)
}
