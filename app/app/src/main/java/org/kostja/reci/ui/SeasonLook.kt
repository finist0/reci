package org.kostja.reci.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.kostja.reci.data.Season
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// The seasonal look around the card (data/Season.kt), drawn as web/js/season.js draws it: a
// drift of snow on the top edge of the card, a garland over it at New Year, a low hill of snow
// under the left half and three small snowflakes beside it. It lies only in the gaps around the
// card and in the top padding of the card, takes no taps and is hidden from screen readers.

// The drift on the top edge of a card w wide: `above` over the edge, the lower edge 3.5 under it
// with drips of at most 8 onto the card, whose text starts 16 or more below and whose star 10
// below. The ends lie on the rounded corners. In dp, from the top of the drift.
internal fun driftPath(w: Float, above: Float): Path {
    var seed = 11L
    val rnd = { seed = seed * 16807 % 2147483647; seed / 2147483647f }
    val e = above
    val t = { x: Float -> 2.5f + (above - 3f) * sin(PI * x / w).toFloat().pow(0.6f) }
    val p = Path()
    var x = 14f
    p.moveTo(12f, e + 5)
    p.quadraticTo(12f, e - 2, x, e - t(x))
    while (x < w - 40) {
        val nx = min(x + 26 + rnd() * 26, w - 16)
        val mx = (x + nx) / 2
        p.quadraticTo(mx, max(0.3f, e - t(mx) - 1.5f - rnd() * 2), nx, e - t(nx))
        x = nx
    }
    p.quadraticTo(w - 12, e - 2, w - 12, e + 5)
    var bx = w - 16
    while (bx > 18) {
        val drip = rnd() < 0.3f
        val nx = max(bx - (if (drip) 8f else 14 + rnd() * 10), 16f)
        p.quadraticTo((bx + nx) / 2, e + (if (drip) 7 + rnd() else 5f), nx, e + 3.5f)
        bx = nx
    }
    p.close()
    return p
}

// The hill under a card, w wide and h high, from the bottom edge of the card.
internal fun hillPath(w: Float, h: Float): Path {
    val p = Path()
    p.moveTo(0f, 0f)
    var x = 0
    while (x < w - 30) {
        p.quadraticTo(x + 13f, h - (if (x % 52 != 0) 1.5f else 0f), x + 26f, h - 2.5f)
        x += 26
    }
    p.quadraticTo(w - 8, h - 2.5f, w, 0f)
    p.close()
    return p
}

// A six-armed snowflake of size s in a box of that size.
internal fun flakePath(s: Float): Path {
    val p = Path()
    val r = s / 2
    for (k in 0 until 6) {
        val a = PI / 3 * k + PI / 2
        p.moveTo(r, r)
        p.lineTo(r + r * cos(a).toFloat(), r - r * sin(a).toFloat())
        if (s >= 6) {
            val bx = r + r * 0.55f * cos(a).toFloat()
            val by = r - r * 0.55f * sin(a).toFloat()
            for (side in listOf(-1, 1)) {
                val b = a + side * PI / 4
                p.moveTo(bx, by)
                p.lineTo(bx + r * 0.4f * cos(b).toFloat(), by - r * 0.4f * sin(b).toFloat())
            }
        }
    }
    return p
}

private class SeasonColors(dark: Boolean) {
    val top = Color(if (dark) 0xFFF4F8FC else 0xFFFFFFFF)
    val low = Color(if (dark) 0xFFBFD1E1 else 0xFFC9DCEB)
    val edge = Color(if (dark) 0xFF8FA7BC else 0xFF7E9CB6)
    val shadow = if (dark) Color(0x8C000000) else Color(0x4D28465F)
    val flake = Color(if (dark) 0xFFB4D2EC else 0xFF5F8DB8)
    val wire = Color(if (dark) 0xFF8A939C else 0xFF6E7780)
    val lights = if (dark) listOf(0xFFFF7A6E, 0xFFFFD866, 0xFF7CC4FF, 0xFF8FE08F).map(::Color)
    else listOf(0xFFE5483D, 0xFFE8B020, 0xFF3C8FE0, 0xFF3FA34D).map(::Color)
}

// Draws in dp: the paths above are in dp.
private fun DrawScope.inDp(block: DrawScope.() -> Unit) = scale(density, density, Offset.Zero, block)

// Each part is a node of its own, hidden from screen readers, so that the tests find where it
// lies.
private fun Modifier.part(tag: String) = semantics { testTag = tag; hideFromAccessibility() }

// Laid over the box that holds the card: `pad` above and below the card, 14 at its sides.
// `above` is the room under the top bar, `below` the gap under the card down to what comes next.
@Composable
fun BoxScope.SeasonLook(season: String, pad: Dp, above: Dp, below: Dp) {
    if (season == Season.NONE) return
    val c = SeasonColors(LocalPalette.current.dark)
    // The card casts its shadow from 3dp up, and Android draws what is raised over what is not,
    // whatever comes first: the look is raised a little more, with no shadow of its own, to lie
    // on the card.
    BoxWithConstraints(
        Modifier.matchParentSize().graphicsLayer {
            shadowElevation = 4.dp.toPx()
            ambientShadowColor = Color.Transparent
            spotShadowColor = Color.Transparent
        },
    ) {
        val cardW = maxWidth - 28.dp
        val w = cardW.value
        val up = above.value.coerceIn(3f, 12f)
        val cardBottom = maxHeight - pad
        Canvas(Modifier.offset(14.dp, pad - up.dp).size(cardW, (up + 8.75f).dp).part("season.drift")) {
            inDp {
                val drift = driftPath(w, up)
                translate(0f, 1f) { drawPath(drift, c.shadow) }
                drawPath(drift, Brush.verticalGradient(listOf(c.top, c.low), 0f, up + 8.75f))
                drawPath(drift, c.edge, style = Stroke(1.5f))
            }
        }
        if (season == Season.GARLAND) {
            // From the left corner to short of the star: the wire on the edge, the lights on the
            // top padding of the card, no lower than 13.
            val gw = w - 86
            Canvas(Modifier.offset(38.dp, pad - 3.dp).size(gw.dp, 16.dp).part("season.garland")) {
                inDp {
                    val n = max(3, (gw / 38).roundToInt())
                    val step = gw / n
                    val wire = Path().apply {
                        moveTo(0f, 2f)
                        for (i in 0 until n) quadraticTo(i * step + step / 2, 9f, (i + 1) * step, 2f)
                    }
                    drawPath(wire, c.wire, style = Stroke(1f))
                    for (i in 0 until n) {
                        val mx = i * step + step / 2
                        val color = c.lights[i % 4]
                        drawRect(c.wire, Offset(mx - 1.6f, 4.6f), Size(3.2f, 2.4f))
                        drawOval(color.copy(alpha = 0.35f), Offset(mx - 4.4f, 4.9f), Size(8.8f, 10.2f))
                        drawOval(color, Offset(mx - 2.9f, 6.4f), Size(5.8f, 7.2f))
                    }
                }
            }
        }
        val gap = below.value
        val hh = min(10f, gap - 2)
        if (hh >= 3) {
            val hw = (w * 0.55f).roundToInt().toFloat()
            Canvas(Modifier.offset(32.dp, cardBottom + 1.dp).size(hw.dp, hh.dp).part("season.hill")) {
                inDp {
                    val hill = hillPath(hw, hh)
                    drawPath(hill, Brush.verticalGradient(listOf(c.top, c.low), 0f, hh))
                    drawPath(hill, c.edge, style = Stroke(1.3f))
                }
            }
        }
        // Three snowflakes to the right of the hill, in the middle of the gap, 4dp at least.
        val s = min(10f, gap - 4)
        if (s >= 4) {
            for ((f, z) in listOf(0.68f to s, 0.79f to max(4f, s - 2), 0.9f to max(4f, s - 1))) {
                Canvas(Modifier.offset((14 + w * f - z / 2).dp, cardBottom + (gap / 2 - z / 2).dp).size(z.dp).part("season.flake")) {
                    inDp { drawPath(flakePath(z), c.flake, style = Stroke(1.3f, cap = StrokeCap.Round)) }
                }
            }
        }
    }
}
