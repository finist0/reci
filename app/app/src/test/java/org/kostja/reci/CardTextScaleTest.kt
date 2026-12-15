package org.kostja.reci

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.FontSize
import org.kostja.reci.ui.scaled
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The card text is the size the system gives its sp, times the factor of "Размер шрифта" (CardScale.kt),
// also where the system scales large fonts along a curve. A text lays itself out in the density
// of its measure scope, which has only the density and the font scale of the screen, so the size
// is checked as such a density draws it: ./gradlew testDebugUnitTest --tests org.kostja.reci.CardTextScaleTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CardTextScaleTest {
    // What a text measures itself in: the default conversion of sp, by the font scale alone.
    private fun measureScope(density: Float, fontScale: Float) = object : Density {
        override val density = density
        override val fontScale = fontScale
    }

    @Test
    fun theCardTextIsTheSystemsSizeTimesTheFactor() {
        for (density in listOf(2f, 2.625f, 2.75f)) for (fontScale in listOf(0.85f, 1f, 1.3f, 1.5f, 2f)) {
            val screen = Density(density, fontScale)
            val text = measureScope(density, fontScale)
            for (size in listOf(FontSize.MIN, 35, FontSize.DEFAULT, 56, FontSize.MAX)) {
                val k = FontSize.scale(size)
                for (v in listOf(1.2f, 11f, 12f, 14f, 15f, 17f, 19f, 22f, 24f, 26f, 32f)) {
                    val want = with(screen) { v.sp.toPx() } * k
                    val drawn = with(text) { v.sp.scaled(screen, k).toPx() }
                    assertEquals("$v sp at $size, ×$fontScale, $density", want, drawn, want * 1e-4f)
                }
            }
        }
    }

    // At the default size every size is the one given, exactly.
    @Test
    fun theDefaultSizeKeepsEverySize() {
        val screen = Density(2.625f, 1.3f)
        for (v in listOf(11f, 19f, 26f)) assertEquals(v.sp, v.sp.scaled(screen, FontSize.scale(FontSize.DEFAULT)))
    }
}
