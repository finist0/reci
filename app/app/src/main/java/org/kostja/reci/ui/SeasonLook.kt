package org.kostja.reci.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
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
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// The seasonal look of the card screen (data/Season.kt), drawn as web/js/season.js draws it: a
// drift of snow on the top edge of the card, a garland under it at New Year, three small
// snowflakes under the card and small piles of snow on the top edges of the chip of the words,
// of the buttons beside it and of the answers. It lies only in the gaps between them and in the
// top padding of the card, takes no taps and is hidden from screen readers.

// The drift on the top edge of a card w wide: `above` over the edge, the lower edge 3.5 under it
// with drips of at most 8 onto the card, whose text starts 16 or more below and whose star 10
// below. The ends lie on the rounded corners. In dp, from the top of the drift. With a garland the
// drips give way to small lumps at the points where its wire hangs (`pins`, from the left of the
// card): there and at its ends the drift comes down to PINNED under the edge, and no lower.
internal const val PINNED = 5f

internal fun driftPath(w: Float, above: Float, pins: List<Float>? = null): Path {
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
    if (pins != null) {
        // Shallow scallops, at most 24 wide, between the lumps that hold the wire.
        fun edge(from: Float, to: Float) {
            val k = max(1, ceil((from - to) / 24).toInt())
            val s = (from - to) / k
            for (i in 1..k) p.quadraticTo(from - (i - 0.5f) * s, e + 5, from - i * s, e + 3.5f)
        }
        var at = w - 16
        for (pin in pins.reversed()) {
            edge(at, pin + 4)
            p.quadraticTo(pin, e + 2 * PINNED - 3.5f, pin - 4, e + 3.5f)
            at = pin - 4
        }
        edge(at, 16f)
        p.close()
        return p
    }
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

// A pile of snow w wide and at most h high lying on a flat top edge, from the left end of the
// pile: thicker to the left and tapering to the right, with a lump here and there, unlike from
// pile to pile (`seed`). The bottom lies on the edge at y = h. The first path is the whole pile,
// the second its top outline only, so no line runs along the surface it lies on.
internal fun capPath(w: Float, h: Float, seed: Long): Pair<Path, Path> {
    var r = seed
    val rnd = { r = r * 16807 % 2147483647; r / 2147483647f }
    val n = max(4, (w / 9).roundToInt())
    val xs = FloatArray(n + 1)
    val ys = FloatArray(n + 1) { h }
    for (i in 1 until n) {
        val u = i.toFloat() / n
        val f = sin(PI * u.pow(0.6f)).toFloat().pow(0.6f)
        xs[i] = w * u
        ys[i] = h - min(h, h * f * (0.75f + 0.12f * rnd() + (if (rnd() < 0.3f) 0.2f else 0f)))
    }
    xs[n] = w
    fun build(close: Boolean) = Path().apply {
        moveTo(0f, h)
        for (i in 1 until n) {
            if (i + 1 < n) quadraticTo(xs[i], ys[i], (xs[i] + xs[i + 1]) / 2, (ys[i] + ys[i + 1]) / 2) else quadraticTo(xs[i], ys[i], w, h)
        }
        if (close) close()
    }
    return build(true) to build(false)
}

// The garland from the left corner of a card w wide to short of its star: the points where its
// wire hangs, from the left of the card. A light hangs in the middle of each span.
internal fun garlandPins(w: Float): List<Float> {
    val x0 = 24f
    val x1 = w - 62
    val n = max(3, ((x1 - x0) / 38).roundToInt())
    return (0..n).map { x0 + it * (x1 - x0) / n }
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
        val pins = if (season == Season.GARLAND) garlandPins(w) else null
        // Down to the drips, or to the lumps that hold the garland, and the half of the outline.
        val deep = (if (pins != null) PINNED else 8f) + 0.75f
        Canvas(Modifier.offset(14.dp, pad - up.dp).size(cardW, (up + deep).dp).part("season.drift")) {
            inDp {
                val drift = driftPath(w, up, pins)
                translate(0f, 1f) { drawPath(drift, c.shadow) }
                drawPath(drift, Brush.verticalGradient(listOf(c.top, c.low), 0f, up + deep))
                drawPath(drift, c.edge, style = Stroke(1.5f))
            }
        }
        if (pins != null) {
            // The wire hangs from the lumps of the drift, its top on their outline; the lights
            // hang below it over the top padding of the card, a quarter larger where that is 22:
            // their bottom is 0.5 + 7.9k under the wire's top, and so is the box of the garland.
            val k = if (pad >= 8.dp) 1.25f else 1f
            val y = { v: Float -> 0.5f + v * k }
            val x0 = pins.first()
            Canvas(Modifier.offset((14 + x0).dp, pad + deep.dp).size((pins.last() - x0).dp, y(7.9f).dp).part("season.garland")) {
                inDp {
                    val wire = Path().apply {
                        moveTo(0f, 0.5f)
                        for (i in 0 until pins.size - 1) quadraticTo((pins[i] + pins[i + 1]) / 2 - x0, y(3.5f), pins[i + 1] - x0, 0.5f)
                    }
                    drawPath(wire, c.wire, style = Stroke(1f))
                    for (i in 0 until pins.size - 1) {
                        val mx = (pins[i] + pins[i + 1]) / 2 - x0
                        val color = c.lights[i % 4]
                        drawRect(c.wire, Offset(mx - 1.4f * k, y(1.2f)), Size(2.8f * k, 1.8f * k))
                        drawOval(color.copy(alpha = 0.35f), Offset(mx - 3.3f * k, y(5.2f) - 3.6f * k), Size(6.6f * k, 7.2f * k))
                        drawOval(color, Offset(mx - 2.3f * k, y(5.2f) - 2.7f * k), Size(4.6f * k, 5.4f * k))
                    }
                }
            }
        }
        val gap = below.value
        // Three snowflakes in the right part of the gap under the card, in its middle, 4dp at least.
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

// Where the surfaces of the card screen lie that snow may lie on, and what lies over them: set
// by Modifier.seasonHost as they are laid out, in pixels from the root.
class SeasonHosts {
    val rects = mutableStateMapOf<String, Rect>()
}

val LocalSeasonHosts = staticCompositionLocalOf<SeasonHosts?> { null }

// Marks a surface for the snow of the season, and names it to the UI tests.
fun Modifier.seasonHost(id: String): Modifier = composed {
    val hosts = LocalSeasonHosts.current ?: return@composed this
    DisposableEffect(hosts, id) { onDispose { hosts.rects.remove(id) } }
    onGloballyPositioned { hosts.rects[id] = it.boundsInRoot() }.semantics { testTag = "season.host.$id" }
}

// Where snow lies besides the card: on what, from where and how far along the straight part of
// its top edge, how high at most, and the seed that makes each pile unlike the others.
private data class Cap(val on: String, val from: Float, val len: Float, val most: Float, val seed: Long)

private val CAPS = listOf(
    Cap("deck", 0.06f, 0.62f, 8f, 3),
    Cap("icons", 0f, 0.45f, 7f, 5),
    Cap("icons", 0.66f, 0.25f, 4.5f, 9),
    Cap("marks", 0f, 0.45f, 9f, 13),
)

// The piles of snow on the top edges of the chip of the words, of the buttons beside it and of
// the answers: on the straight part of each edge, within the room over it (to the top of the
// top bar, or 3dp short of the card or the notice over the answers), left of the snowflakes.
// Laid over the whole card screen; each pile's bottom lies on its edge to the pixel.
@Composable
fun BoxScope.SeasonCaps(season: String, hosts: SeasonHosts) {
    if (season == Season.NONE) return
    val c = SeasonColors(LocalPalette.current.dark)
    val density = LocalDensity.current.density
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.matchParentSize().onGloballyPositioned { origin = it.positionInRoot() }.graphicsLayer {
            shadowElevation = 4.dp.toPx()
            ambientShadowColor = Color.Transparent
            spotShadowColor = Color.Transparent
        },
    ) {
        val r = hosts.rects
        val card = r["card"]
        for (cap in CAPS) {
            val b = r[cap.on] ?: continue
            val rad = min(if (cap.on == "marks") 18 * density else b.height / 2, b.height / 2)
            val straight = b.width - 2 * rad
            val x0 = b.left + rad + cap.from * straight
            var x1 = x0 + cap.len * straight
            if (cap.on == "marks" && card != null) x1 = min(x1, card.left + card.width * 0.68f - 13 * density)
            val over = if (cap.on == "marks") {
                listOfNotNull(card, r["notice"]).filter { it.bottom <= b.top + 0.5f }.maxOfOrNull { it.bottom }
            } else {
                r["bar"]?.top
            } ?: continue
            val h = min(cap.most, (b.top - over) / density - if (cap.on == "marks") 3 else 1)
            if ((x1 - x0) / density < 8 || h < 2.5f) continue
            val wPx = (x1 - x0).roundToInt()
            val hPx = (h * density).roundToInt()
            Canvas(
                Modifier
                    .offset { IntOffset((x0 - origin.x).roundToInt(), (b.top - origin.y).roundToInt() - hPx) }
                    .layout { m, _ ->
                        val pl = m.measure(Constraints.fixed(wPx, hPx))
                        layout(wPx, hPx) { pl.place(0, 0) }
                    }
                    .part("season.cap"),
            ) {
                inDp {
                    val (fill, edge) = capPath(wPx / density, hPx / density, cap.seed)
                    drawPath(fill, Brush.verticalGradient(listOf(c.top, c.low), 0f, hPx / density))
                    drawPath(edge, c.edge, style = Stroke(1.3f, cap = StrokeCap.Round))
                }
            }
        }
    }
}
