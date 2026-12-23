package org.kostja.reci.data

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

// Where the tips of a step of a tour go, on any screen and with any font size: the main tip with
// the buttons, a tip for each target with an arrow to the ring around it. No tip covers another
// tip, a ring or an arrow, and no arrow crosses another or runs over a tip or a ring.
//
// A pure function in dp, with the sizes of the texts asked through `tip` and `main`, so that the
// unit test runs it on tests/tour-layout.json, the fixture the iPhone app and the web will share.
// What does not fit on one screen is split: targets go to further screens of the step, and a
// target whose tip fits nowhere has its text told in the main tip, with the arrow from there.
object TourLayout {
    // From the edges of the safe area.
    const val MARGIN = 16f
    // The ring around a target, outside it.
    const val RING = 6f
    // Between a tip and the ring of its target: room for the arrow.
    const val GAP = 24f
    // Between any two things placed.
    const val SPACE = 8f
    // The main tip on a wide screen keeps a reading width.
    const val MAIN_MAX = 480f
    // A tip beside its target takes at most this share of the width.
    const val SIDE = 0.6f
    const val MIN_ARROW = 16f
    // The largest corner radius of a ring as drawn: an arrow ends on the straight part of its edge.
    const val CORNER = 22f
    // How far the middle of a finished arrow leaves the straight line: a share of its length, at
    // most a few dp.
    private const val BEND = 0.06f
    private const val BULGE = 5f
    private const val STEP = 8f
    private const val SEGMENTS = 12
    // The widths of a tip under or over its target, as shares of the inner width.
    private val WIDTHS = listOf(0.8f, 0.6f, 1f)
    // The places tried for each tip, and the arrows an attempt may try in all.
    private const val TRIES = 4
    private const val BUDGET = 20000

    data class Pt(val x: Float, val y: Float)

    data class Size(val w: Float, val h: Float)

    data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
        val w get() = r - l
        val h get() = b - t
        val cx get() = (l + r) / 2
        val cy get() = (t + b) / 2
        fun grow(d: Float) = Box(l - d, t - d, r + d, b + d)
        fun meets(o: Box, gap: Float = 0f) = l < o.r + gap && o.l < r + gap && t < o.b + gap && o.t < b + gap
        fun within(o: Box) = l >= o.l - EPS && t >= o.t - EPS && r <= o.r + EPS && b <= o.b + EPS
    }

    // A quadratic curve from a tip to the ring of its target.
    data class Arrow(val from: Pt, val via: Pt, val to: Pt) {
        fun at(s: Float): Pt {
            val u = 1 - s
            return Pt(u * u * from.x + 2 * u * s * via.x + s * s * to.x, u * u * from.y + 2 * u * s * via.y + s * s * to.y)
        }

        val points: List<Pt> get() = (0..SEGMENTS).map { at(it / SEGMENTS.toFloat()) }

        val length: Float get() = points.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }.sum()
    }

    // The screen and its safe area: what the bars and the cutouts leave.
    data class Area(val w: Float, val h: Float, val top: Float = 0f, val bottom: Float = 0f, val left: Float = 0f, val right: Float = 0f) {
        val safe get() = Box(left, top, w - right, h - bottom)
    }

    // One screen of a step: its targets (indices of the anchors), the ring, the tip and the arrow of
    // each, and the main tip. A target told in the main tip has no tip of its own, and its arrow
    // starts at the main tip. `scroll`: the main tip is shorter than its text, which scrolls.
    data class Placement(
        val targets: List<Int>,
        val rings: List<Box>,
        val tips: List<Box?>,
        val arrows: List<Arrow>,
        val main: Box,
        val merged: List<Int> = emptyList(),
        val scroll: Boolean = false,
    )

    private const val EPS = 0.5f

    // The screens of a step. `tip(i, maxWidth)`: the size of the tip of anchor i, at most that wide;
    // `main(maxWidth, merged)`: the size of the main tip with the texts of the targets merged into
    // it. `lone`: the step has no text of its own, so its only tip is best told in the main tip.
    fun place(
        area: Area,
        anchors: List<Box>,
        tip: (Int, Float) -> Size,
        main: (Float, List<Int>) -> Size,
        lone: Boolean = false,
    ): List<Placement> {
        val p = Planner(area, anchors, tip, main)
        return screens(p, anchors, lone).map(p::tidy)
    }

    private fun screens(p: Planner, anchors: List<Box>, lone: Boolean): List<Placement> {
        val order = anchors.indices.sortedWith(compareBy({ anchors[it].t }, { anchors[it].l }))
        if (lone && order.size == 1) return listOf(p.merged(order[0]))
        p.attempt(order)?.let { return listOf(it) }
        // One target told in the main tip, the lowest first: the main tip sits low.
        for (i in order.reversed()) p.attempt(order, merge = i)?.let { return listOf(it) }
        // Split: as many targets on a screen as fit, in their order.
        val out = mutableListOf<Placement>()
        var group = listOf<Int>()
        var last: Placement? = null
        for (i in order) {
            val more = p.attempt(group + i)
            if (more != null) {
                group = group + i
                last = more
                continue
            }
            last?.let { out += it }
            val single = p.attempt(listOf(i))
            if (single != null) {
                group = listOf(i)
                last = single
            } else {
                out += p.merged(i)
                group = emptyList()
                last = null
            }
        }
        last?.let { out += it }
        return out
    }

    private class Planner(
        val area: Area,
        val anchors: List<Box>,
        val tip: (Int, Float) -> Size,
        val main: (Float, List<Int>) -> Size,
    ) {
        val inner = area.safe.let { Box(it.l + MARGIN, it.t + MARGIN, it.r - MARGIN, it.b - MARGIN) }
        val mainWidth = min(inner.w, MAIN_MAX)

        // The ring around a target, narrower where another target is near: two rings never meet.
        fun ring(i: Int): Box {
            val a = anchors[i]
            val near = anchors.indices.filter { it != i }.minOfOrNull { j ->
                val o = anchors[j]
                max(max(o.l - a.r, a.l - o.r), max(o.t - a.b, a.t - o.b))
            } ?: Float.MAX_VALUE
            return a.grow((near / 2 - 1).coerceIn(-4f, RING))
        }

        // A row of targets over the middle of the screen, as the buttons of a top bar: the tips in
        // a column under them, the leftmost target's at the top, each tip short of the next
        // target, so that the arrows of the targets further right pass beside the tips above.
        fun stack(targets: List<Int>): Placement? {
            if (targets.size < 2) return null
            val rings = targets.map(::ring)
            val mid = (inner.t + inner.b) / 2
            if (rings.any { it.b > mid } || rings.maxOf { it.t } >= rings.minOf { it.b }) return null
            val order = targets.indices.sortedBy { rings[it].cx }
            val ms = main(mainWidth, emptyList())
            val tips = arrayOfNulls<Box>(targets.size)
            val arrows = arrayOfNulls<Arrow>(targets.size)
            var y = rings.maxOf { it.b } + GAP
            for ((k, n) in order.withIndex()) {
                val ring = rings[n]
                val cap = order.getOrNull(k + 1)?.let { rings[it].l - SPACE - inner.l } ?: inner.w
                if (cap < 120f) return null
                val s = tip(targets[n], min(cap, inner.w * WIDTHS[0]).coerceAtLeast(min(cap, 160f)))
                val b = Box(inner.l, y, inner.l + s.w, y + s.h)
                val placed = tips.filterNotNull()
                val a = arrowsFor(b, ring).firstOrNull { a ->
                    clear(a, b, ring, rings.filter { it !== ring } + placed, arrows.filterNotNull())
                } ?: return null
                tips[n] = b
                arrows[n] = a
                y = b.b + SPACE
            }
            val mainBox = slide(ms, inner.b - ms.h, y + SPACE, -STEP).firstOrNull() ?: return null
            if (arrows.any { crosses(it!!, mainBox) }) return null
            // A tip placed later may still lie across the arrow of one above it, as when the row
            // is far from the edge the tips start at: then the stack is no way.
            return Placement(targets, rings, tips.toList(), arrows.map { it!! }, mainBox).takeIf { problems(area, it).isEmpty() }
        }

        // How many arrows an attempt may try before it gives up: a screen too small for the step
        // is split without a long search.
        var budget = 0

        // All the targets on one screen; `merge`, one of them, told in the main tip.
        fun attempt(targets: List<Int>, merge: Int? = null): Placement? {
            if (merge == null) stack(targets)?.let { return it }
            val rings = targets.map(::ring)
            val m = targets.indexOf(merge)
            val ms = main(mainWidth, listOfNotNull(merge))
            budget = BUDGET
            var mainArrow: Arrow? = null
            val mainBox = slide(ms, inner.b - ms.h, inner.t, -STEP).firstOrNull { b ->
                if (rings.withIndex().any { (k, r) -> r.meets(b, if (k == m) GAP - EPS else SPACE) }) return@firstOrNull false
                if (m < 0) return@firstOrNull true
                mainArrow = arrowsFor(b, rings[m]).firstOrNull { clear(it, b, rings[m], rings.filterIndexed { k, _ -> k != m }, emptyList()) }
                mainArrow != null
            } ?: return null
            val tips = arrayOfNulls<Box>(targets.size)
            val arrows = arrayOfNulls<Arrow>(targets.size)
            if (m >= 0) arrows[m] = mainArrow
            // Each tip in its first places that fit, nearest first; a later tip that fits nowhere
            // moves an earlier one to its next place.
            fun next(n: Int): Boolean {
                if (n == targets.size) return true
                if (n == m) return next(n + 1)
                val ring = rings[n]
                val others = rings.filterIndexed { k, _ -> k != n }
                var tried = 0
                for (family in families(targets[n], ring)) {
                    if (budget <= 0) return false
                    val placed = tips.filterNotNull()
                    val drawn = arrows.filterNotNull()
                    val hit = family.firstNotNullOfOrNull { b -> fit(b, ring, rings, others, mainBox, placed, drawn)?.let { b to it } } ?: continue
                    tips[n] = hit.first
                    arrows[n] = hit.second
                    if (next(n + 1)) return true
                    tips[n] = null
                    arrows[n] = null
                    if (++tried == TRIES) break
                }
                return false
            }
            if (!next(0)) return null
            return Placement(targets, rings, tips.toList(), arrows.map { it!! }, mainBox, merged = listOfNotNull(merge))
        }

        // The arrow of a tip at b, if the tip fits there among what is placed.
        fun fit(b: Box, ring: Box, rings: List<Box>, others: List<Box>, mainBox: Box, tips: List<Box>, arrows: List<Arrow>): Arrow? {
            if (rings.any { it.meets(b, if (it === ring) GAP - EPS else SPACE) }) return null
            if (b.meets(mainBox, SPACE) || tips.any { it.meets(b, SPACE) }) return null
            if (arrows.any { a -> crosses(a, b.grow(SPACE / 2)) }) return null
            return arrowsFor(b, ring).firstOrNull { a -> budget-- > 0 && clear(a, b, ring, others + tips + mainBox, arrows) }
        }

        // The last way: the text of the target in the main tip, which fits in the band away from
        // the target and scrolls when it is longer.
        fun merged(i: Int): Placement {
            val ring = ring(i)
            val ms = main(mainWidth, listOf(i))
            val above = Box(inner.l, inner.t, inner.r, ring.t - GAP)
            val below = Box(inner.l, ring.b + GAP, inner.r, inner.b)
            // Nearest the bottom first, as the main tip of any other step.
            val fits = slide(ms, inner.b - ms.h, inner.t, -STEP).filter { b -> !b.meets(ring, GAP - EPS) }
            for (b in fits) {
                val a = arrowsFor(b, ring).firstOrNull { clear(it, b, ring, emptyList(), emptyList()) } ?: continue
                return Placement(listOf(i), listOf(ring), listOf(null), listOf(a), b, merged = listOf(i))
            }
            val band = if (above.h >= below.h) above else below
            val h = min(ms.h, max(band.h, 48f))
            val y = if (band === above) band.b - h else band.t
            val x = inner.cx - ms.w / 2
            val b = Box(x, y, x + ms.w, y + h)
            val a = arrowsFor(b, ring).firstOrNull { clear(it, b, ring, emptyList(), emptyList()) } ?: straight(b, ring)
            return Placement(listOf(i), listOf(ring), listOf(null), listOf(a), b, merged = listOf(i), scroll = ms.h > h + EPS)
        }

        // Boxes of a size centred across the inner area, from y0 to y1 by dy.
        fun slide(s: Size, y0: Float, y1: Float, dy: Float): Sequence<Box> = sequence {
            val x = inner.cx - s.w / 2
            var y = y0
            while (if (dy < 0) y >= y1 - EPS else y <= y1 + EPS) {
                yield(Box(x, y, x + s.w, y + s.h))
                y += dy
            }
        }

        // The places for the tip of anchor i, in families that differ in more than a few dp: under
        // or over the target, whichever side has more room first, then beside it, then the other
        // way; in each, a few widths and alignments, and the places nearest the target first.
        fun families(i: Int, ring: Box): Sequence<Sequence<Box>> = sequence {
            val upper = ring.cy < (inner.t + inner.b) / 2
            for ((k, down) in listOf(upper, !upper).withIndex()) {
                if (k == 1) for (left in listOf(true, false)) yield(beside(i, ring, left))
                val sizes = WIDTHS.map { tip(i, inner.w * it) }.distinct()
                for (s in sizes) {
                    val xs = listOf(ring.cx - s.w / 2, inner.l, inner.r - s.w).map { it.coerceIn(inner.l, max(inner.l, inner.r - s.w)) }.distinct()
                    for (x in xs) yield(sequence {
                        if (down) {
                            var y = ring.b + GAP
                            while (y + s.h <= inner.b + EPS) {
                                yield(Box(x, y, x + s.w, y + s.h))
                                y += STEP
                            }
                        } else {
                            var y = ring.t - GAP - s.h
                            while (y >= inner.t - EPS) {
                                yield(Box(x, y, x + s.w, y + s.h))
                                y -= STEP
                            }
                        }
                    })
                }
            }
        }

        fun beside(i: Int, ring: Box, left: Boolean): Sequence<Box> = sequence {
            val room = if (left) ring.l - GAP - inner.l else inner.r - ring.r - GAP
            val maxW = min(room, inner.w * SIDE)
            if (maxW < 96f) return@sequence
            val s = tip(i, maxW)
            if (s.h > inner.h) return@sequence
            val x = if (left) ring.l - GAP - s.w else ring.r + GAP
            val y0 = (ring.cy - s.h / 2).coerceIn(inner.t, inner.b - s.h)
            yield(Box(x, y0, x + s.w, y0 + s.h))
            var d = STEP
            while (y0 - d >= inner.t - EPS || y0 + d + s.h <= inner.b + EPS) {
                if (y0 + d + s.h <= inner.b + EPS) yield(Box(x, y0 + d, x + s.w, y0 + d + s.h))
                if (y0 - d >= inner.t - EPS) yield(Box(x, y0 - d, x + s.w, y0 - d + s.h))
                d += STEP
            }
        }

        // Arrows from a tip to the ring, the gentle bends first.
        fun arrowsFor(b: Box, ring: Box): Sequence<Arrow> = sequence {
            val ends: List<Pair<Pt, Pt>> = when {
                b.t >= ring.b -> pairs(b.l, b.r, ring.l, ring.r, ring.cx).map { (f, t) -> Pt(f, b.t) to Pt(t, ring.b) } +
                    sideways(b, ring, b.t + min(18f, b.h / 2), ring.b)
                b.b <= ring.t -> pairs(b.l, b.r, ring.l, ring.r, ring.cx).map { (f, t) -> Pt(f, b.b) to Pt(t, ring.t) } +
                    sideways(b, ring, b.b - min(18f, b.h / 2), ring.t)
                b.r <= ring.l -> pairs(b.t, b.b, ring.t, ring.b, ring.cy).let { ys ->
                    ys.map { (f, t) -> Pt(b.r, f) to Pt(ring.l, t) }
                }
                b.l >= ring.r -> pairs(b.t, b.b, ring.t, ring.b, ring.cy).let { ys ->
                    ys.map { (f, t) -> Pt(b.l, f) to Pt(ring.r, t) }
                }
                else -> emptyList()
            }
            for ((from, to) in ends) {
                for (k in listOf(0.2f, -0.2f, 0f)) {
                    val mx = (from.x + to.x) / 2
                    val my = (from.y + to.y) / 2
                    val dx = to.x - from.x
                    val dy = to.y - from.y
                    yield(Arrow(from, Pt(mx - dy * k, my + dx * k), to))
                }
            }
        }

        // From the side of a tip under or over a ring that lies beyond that side: past the tips
        // stacked above it, as in a column of tips under a row of buttons.
        fun sideways(b: Box, ring: Box, y: Float, ry: Float): List<Pair<Pt, Pt>> {
            val ri = min(8f, ring.w / 2)
            return when {
                ring.cx > b.r -> listOf(Pt(b.r, y) to Pt(ring.cx.coerceIn(ring.l + ri, ring.r - ri), ry))
                ring.cx < b.l -> listOf(Pt(b.l, y) to Pt(ring.cx.coerceIn(ring.l + ri, ring.r - ri), ry))
                else -> emptyList()
            }
        }

        // Where an arrow leaves the edge [a0, a1] of a tip and meets the edge [r0, r1] of a ring,
        // along one axis: towards the middle of the ring, then near the ends of the tip's edge.
        fun pairs(a0: Float, a1: Float, r0: Float, r1: Float, rc: Float): List<Pair<Float, Float>> {
            val inset = min(18f, (a1 - a0) / 2)
            val ri = min(8f, (r1 - r0) / 2)
            val starts = listOf(rc.coerceIn(a0 + inset, a1 - inset), a0 + inset, a1 - inset).distinct()
            return starts.flatMap { f -> listOf(f.coerceIn(r0 + ri, r1 - ri), rc).distinct().map { f to it } }
        }

        fun straight(b: Box, ring: Box): Arrow {
            val from = Pt(ring.cx.coerceIn(b.l, b.r), if (b.b <= ring.t) b.b else b.t)
            val to = Pt(ring.cx, if (b.b <= ring.t) ring.t else ring.b)
            return Arrow(from, Pt((from.x + to.x) / 2, (from.y + to.y) / 2), to)
        }

        // A screen as it is drawn: a lone tip told in the main tip goes next to its target, under
        // it or else over it; each arrow goes nearly straight between the edges that face each
        // other, where it is clear. The search above keeps its bends for the ways only they find.
        fun tidy(placed: Placement): Placement {
            var mainBox = placed.main
            var docked = false
            if (placed.rings.size == 1 && placed.tips[0] == null) {
                val ring = placed.rings[0]
                listOf(ring.b + GAP, ring.t - GAP - mainBox.h).firstOrNull { it >= inner.t - EPS && it + mainBox.h <= inner.b + EPS }?.let {
                    mainBox = Box(mainBox.l, it, mainBox.r, it + mainBox.h)
                    docked = true
                }
            }
            val arrows = placed.arrows.toMutableList()
            for ((n, ring) in placed.rings.withIndex()) {
                val own = placed.tips[n] ?: mainBox
                val others = placed.tips.filterIndexed { k, _ -> k != n }.filterNotNull() +
                    (if (placed.tips[n] != null) listOf(mainBox) else emptyList()) + placed.rings.filterIndexed { k, _ -> k != n }
                val a = direct(own, ring).firstOrNull { clear(it, own, ring, others, arrows.filterIndexed { k, _ -> k != n }) }
                if (a != null) {
                    arrows[n] = a
                } else if (docked) {
                    // The arrow from where the main tip was does not reach it here.
                    return placed
                }
            }
            return placed.copy(main = mainBox, arrows = arrows)
        }

        fun clear(a: Arrow, own: Box, ring: Box, boxes: List<Box>, arrows: List<Arrow>): Boolean {
            if (a.length < MIN_ARROW) return false
            val screen = Box(0f, 0f, area.w, area.h)
            if (a.points.any { it.x < screen.l || it.x > screen.r || it.y < screen.t || it.y > screen.b }) return false
            return problem(a, own, ring, boxes.map { it.grow(2f) }, arrows) == null
        }
    }

    private fun clamp(v: Float, lo: Float, hi: Float) = min(max(v, lo), hi)

    // Arrows from a tip to the edge of the ring that faces it, past the rounded corners of the
    // ring: the shortest first, each bent a little to either side, then straight.
    private fun direct(b: Box, ring: Box): List<Arrow> {
        val inset = minOf(CORNER, ring.w / 2, ring.h / 2)
        // Along one axis: from the edge [a0, a1] of the tip, at the middle of the ring or near
        // either end, to the nearest point of the flat part of the ring's edge [r0, r1].
        fun along(a0: Float, a1: Float, r0: Float, r1: Float, rc: Float): List<Pair<Float, Float>> {
            val end = min(16f, (a1 - a0) / 2)
            return listOf(clamp(rc, a0 + end, a1 - end), a0 + end, a1 - end).distinct().map { it to clamp(it, r0 + inset, r1 - inset) }
        }
        val ends = mutableListOf<Pair<Pt, Pt>>()
        if (b.b <= ring.t || b.t >= ring.b) {
            val over = b.b <= ring.t
            val y = if (over) b.b else b.t
            val ry = if (over) ring.t else ring.b
            for ((f, t) in along(b.l, b.r, ring.l, ring.r, ring.cx)) ends += Pt(f, y) to Pt(t, ry)
            // Past the tips stacked above it, from the side that the ring lies beyond.
            if (ring.cx > b.r || ring.cx < b.l) {
                val sy = if (over) b.b - min(16f, b.h / 2) else b.t + min(16f, b.h / 2)
                ends += Pt(if (ring.cx > b.r) b.r else b.l, sy) to Pt(clamp(ring.cx, ring.l + inset, ring.r - inset), ry)
            }
        }
        if (b.r <= ring.l || b.l >= ring.r) {
            val left = b.r <= ring.l
            val x = if (left) b.r else b.l
            val rx = if (left) ring.l else ring.r
            for ((f, t) in along(b.t, b.b, ring.t, ring.b, ring.cy)) ends += Pt(x, f) to Pt(rx, t)
        }
        return ends.sortedBy { (f, t) -> hypot(t.x - f.x, t.y - f.y) }.flatMap { (f, t) ->
            val k = min(BEND, BULGE / hypot(t.x - f.x, t.y - f.y))
            val mx = (f.x + t.x) / 2
            val my = (f.y + t.y) / 2
            val dx = t.x - f.x
            val dy = t.y - f.y
            listOf(2 * k, -2 * k, 0f).map { c -> Arrow(f, Pt(mx - dy * c, my + dx * c), t) }
        }
    }

    // What is wrong with an arrow from `own` to `ring` among the other boxes and arrows, if anything.
    private fun problem(a: Arrow, own: Box, ring: Box, boxes: List<Box>, arrows: List<Arrow>): String? {
        val segs = a.points.zipWithNext()
        for ((k, s) in segs.withIndex()) {
            if (k > 0 && cuts(s.first, s.second, own)) return "runs over its own tip"
            if (k < segs.lastIndex && cuts(s.first, s.second, ring)) return "runs over its own ring"
            if (boxes.any { cuts(s.first, s.second, it) }) return "runs over a tip or a ring"
        }
        for (o in arrows) {
            if (segs.any { s -> o.points.zipWithNext().any { t -> intersect(s.first, s.second, t.first, t.second) } }) return "crosses another arrow"
        }
        return null
    }

    private fun crosses(a: Arrow, b: Box) = a.points.zipWithNext().any { cuts(it.first, it.second, b) }

    // Whether the segment p-q runs through the inside of the box (touching an edge does not count).
    fun cuts(p: Pt, q: Pt, b: Box): Boolean {
        val r = b.grow(-EPS)
        if (r.w <= 0 || r.h <= 0) return false
        var t0 = 0f
        var t1 = 1f
        val dx = q.x - p.x
        val dy = q.y - p.y
        for ((pp, qq) in listOf(-dx to p.x - r.l, dx to r.r - p.x, -dy to p.y - r.t, dy to r.b - p.y)) {
            if (abs(pp) < 1e-6f) {
                if (qq < 0) return false
            } else {
                val t = qq / pp
                if (pp < 0) { if (t > t1) return false; if (t > t0) t0 = t } else { if (t < t0) return false; if (t < t1) t1 = t }
            }
        }
        return t0 < t1
    }

    private fun intersect(a: Pt, b: Pt, c: Pt, d: Pt): Boolean {
        fun cross(o: Pt, p: Pt, q: Pt) = (p.x - o.x) * (q.y - o.y) - (p.y - o.y) * (q.x - o.x)
        val d1 = cross(c, d, a)
        val d2 = cross(c, d, b)
        val d3 = cross(a, b, c)
        val d4 = cross(a, b, d)
        return (d1 > 0 && d2 < 0 || d1 < 0 && d2 > 0) && (d3 > 0 && d4 < 0 || d3 < 0 && d4 > 0)
    }

    // What breaks the rules in a placement, for the tests and for a check on a real screen: a tip
    // outside the safe area, two things over each other, an arrow over a tip, a ring or another
    // arrow, a target without an arrow.
    fun problems(area: Area, p: Placement): List<String> {
        val out = mutableListOf<String>()
        val safe = area.safe
        val tips = p.tips.filterNotNull()
        if (!p.main.within(safe)) out += "main tip outside the safe area"
        for ((n, b) in p.tips.withIndex()) if (b != null && !b.within(safe)) out += "tip ${p.targets[n]} outside the safe area"
        val boxes = tips + p.main
        for (i in boxes.indices) for (j in i + 1 until boxes.size) if (boxes[i].meets(boxes[j])) out += "tips over each other"
        for (b in boxes) for (r in p.rings) if (b.meets(r)) out += "a tip over a ring"
        if (p.arrows.size != p.targets.size) out += "a target without an arrow"
        for ((n, a) in p.arrows.withIndex()) {
            val own = p.tips[n] ?: p.main
            val ring = p.rings[n]
            val others = boxes.filter { it !== own } + p.rings.filterIndexed { k, _ -> k != n }
            problem(a, own, ring, others, p.arrows.drop(n + 1))?.let { out += "arrow to ${p.targets[n]}: $it" }
            if (a.length < MIN_ARROW) out += "arrow to ${p.targets[n]} too short"
        }
        return out
    }
}
