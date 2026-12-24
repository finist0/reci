package org.kostja.reci.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.kostja.reci.data.Crash
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Intro
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.TourLayout
import org.kostja.reci.data.Tours
import org.kostja.reci.data.WhatsNew
import org.kostja.reci.data.Word
import org.kostja.reci.data.t
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

// A tour over the real screen (data/Tours.kt): the screen dimmed, a white ring in a soft halo
// around each target, a thin white arrow to it from its tip, and the main tip with the buttons.
// The tips take the card, text and link colours of the theme. The screen under it takes no touch
// and is hidden from TalkBack; Back skips the tour.

// Set by the screens a tour may run over (AppActivity): the lock card, drawn by the same
// composables, marks nothing.
val LocalTour = staticCompositionLocalOf { false }

// The targets on screen: where each is, in the coordinates of the root, the way to scroll it into
// view, and the label it shows, for the texts that name it.
object TourAnchors {
    val rects = mutableStateMapOf<String, Rect>()
    // The whole size of each, of which `rects` may show a part when it is scrolled.
    val sizes = mutableStateMapOf<String, IntSize>()
    val labels = mutableStateMapOf<String, String>()
    val requesters = mutableStateMapOf<String, BringIntoViewRequester>()

    // Targets that are still being worked out (the word of an example waits for the cards the
    // words open): a step waits for them longer than for the others.
    val pending = mutableStateMapOf<String, Unit>()

    // The last layout of a step on screen, for the tests: the area and the placement in dp.
    var shown: Pair<TourLayout.Area, TourLayout.Placement>? = null
}

// Marks a target of the tours. Nothing is measured while no tour runs. `bring`: the tour may
// scroll it into view; not a row of chips in a sideways scroll, which would only lose its start.
@Composable
fun Modifier.tourAnchor(id: String, label: String? = null, bring: Boolean = true): Modifier {
    if (!LocalTour.current || Tours.running.value == null) return this
    val req = remember { BringIntoViewRequester() }
    DisposableEffect(id, req) {
        TourAnchors.requesters[id] = req
        onDispose {
            if (TourAnchors.requesters[id] === req) {
                TourAnchors.requesters.remove(id)
                TourAnchors.rects.remove(id)
                TourAnchors.sizes.remove(id)
                TourAnchors.labels.remove(id)
            }
        }
    }
    if (label != null) SideEffect { TourAnchors.labels[id] = label }
    return (if (bring) bringIntoViewRequester(req) else this).onGloballyPositioned {
        TourAnchors.rects[id] = it.boundsInRoot()
        TourAnchors.sizes[id] = it.size
    }
}

// Whether a tour runs over the screen being drawn.
@Composable
fun touring() = LocalTour.current && Tours.running.value != null

private val PAD_H = 14.dp
private val PAD_V = 10.dp
private val BETWEEN = 8.dp
private val TIP_SHAPE = RoundedCornerShape(16.dp)
private val SCRIM = Color(0xFF0C110E).copy(alpha = 0.58f)
private val GLOW = Color.White.copy(alpha = 0.28f)
private val tipStyle = TextStyle(fontSize = 15.sp, lineHeight = 20.sp)
private val buttonStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold)

// A text of tours.json with its **bold** parts in the accent colour.
fun tourText(s: String, accent: Color): AnnotatedString = buildAnnotatedString {
    s.split("**").forEachIndexed { i, part ->
        if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = accent)) { append(part) } else append(part)
    }
}

// The tip of a target as the screen shows it: the text for TalkBack where it has one, the
// label of the target put in where the text names it.
private fun tipText(tip: Tours.Tip, reader: Boolean): String {
    val raw = if (reader && tip.reader != null) tip.reader else tip.text
    return if ("%s" in raw) t(raw, TourAnchors.labels[tip.anchor] ?: "") else t(raw)
}

// The tour on screen, over the card or another screen. `word`: the card the tour speaks of, for
// the tips that depend on what it has; `extra`: what the screen under the tour has (a list with
// a word, a starred card...).
@Composable
fun TourOverlay(word: Word?, extra: Set<String> = emptySet()) {
    val run = Tours.running.value ?: return
    val tour = Tours.tour(run.id)
    val reader = screenReader()
    val steps = remember(run.id, word?.key, reader, extra, Prefs.version.intValue, Grammar.version.intValue) {
        tour?.let { Tours.steps(it, Tours.has(word, reader) + extra) } ?: emptyList()
    }
    // Nothing of it is left here: it goes, not done, and comes when there is something to show.
    if (steps.isEmpty() && !run.skipped) {
        LaunchedEffect(run) { Tours.close() }
        return
    }
    BackHandler { if (run.skipped) Tours.close() else Tours.skip() }
    val stepAt = run.step.coerceAtMost(steps.lastIndex.coerceAtLeast(0))
    val step = if (run.skipped) null else steps[stepAt]
    // After a skip the card points at the gear; another screen has none, and says the way in
    // words alone.
    val onCard = run.id == Tours.CARD || run.id == Tours.ARTICLE
    val ids = step?.tips?.map { it.anchor } ?: if (onCard) listOf("card.settings") else emptyList()

    // The step waits for its targets, a moment at most, scrolls them into view and measures them.
    // Targets too far apart to be seen together (an example and the flag at the end of a long
    // card) are shown in turns: each turn scrolls to the first target left and shows it with the
    // ones after it that are in view too. The targets of the turns before are kept with the run,
    // so that a turned screen goes on with the turn it was at.
    val before = run.seen
    var inView by remember(run.id, stepAt, run.group, run.skipped) { mutableStateOf<List<String>?>(null) }
    // Targets that never came (a row of a list out of its window, never composed): left out of
    // the step. A target scrolled out of view is there, of no size: it waits for another turn.
    var gone by remember(run.id, stepAt, run.group, run.skipped) { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(run.id, stepAt, run.group, run.skipped) {
        val left = ids.filter { it !in before }
        withTimeoutOrNull(10_000) { snapshotFlow { left.none { it in TourAnchors.pending } }.first { it } }
        withTimeoutOrNull(2000) { snapshotFlow { left.all { it in TourAnchors.requesters && it in TourAnchors.rects } }.first { it } }
        for (id in left.reversed()) TourAnchors.requesters[id]?.let { runCatching { it.bringIntoView() } }
        repeat(2) { withFrameNanos {} }
        gone = left.filter { it !in TourAnchors.rects }
        inView = (left - gone.toSet()).filterIndexed { i, id ->
            val r = TourAnchors.rects.getValue(id)
            val whole = TourAnchors.sizes[id]
            r.width >= 1f && r.height >= 1f &&
                (i == 0 || whole == null || (r.width >= whole.width - 1f && r.height >= whole.height - 1f))
        }
        // Not even the first target came into view: another turn would show nothing again.
        if (inView!!.isEmpty()) gone = left
    }
    val settled = inView != null
    // Targets left for another turn of this step.
    val more = inView?.let { v -> ids.any { it !in before && it !in v && it !in gone } } == true
    // None of the targets of the step came, and it has no text of its own: on to the next step,
    // or the tour goes, not done, if it showed nothing at all (Tours.miss).
    if (settled && step != null && inView!!.isEmpty() && step.main.isNullOrBlank()) {
        LaunchedEffect(run) {
            when {
                more -> Tours.next(1, steps.size, more = true)
                stepAt < steps.lastIndex -> Tours.next(1, steps.size)
                stepAt == 0 && run.group == 0 -> Tours.miss()
                else -> Tours.end()
            }
        }
        return
    }
    // The tips seen cover other tours (the tick of the lists, told in the favourites).
    LaunchedEffect(run.id, stepAt, inView) {
        val covers = step?.tips?.filter { it.anchor in inView.orEmpty() }?.flatMap { it.covers }.orEmpty()
        if (covers.isNotEmpty()) Tours.cover(covers)
    }

    val p = LocalPalette.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val measurer = rememberTextMeasurer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    val focus = remember { FocusRequester() }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .semantics { paneTitle = t("Тур по экрану") }
            .pointerInput(run.skipped) {
                // Every touch stops here; after a skip, one tap closes the tip.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val up = waitForUpOrCancellation()
                    up?.consume()
                    if (up != null && run.skipped) Tours.close()
                }
            }
            .testTag("tour"),
    ) {
        val d = density.density
        val insets = WindowInsets.safeDrawing
        val area = TourLayout.Area(
            maxWidth.value, maxHeight.value,
            top = insets.getTop(density) / d, bottom = insets.getBottom(density) / d,
            left = insets.getLeft(density, direction) / d, right = insets.getRight(density, direction) / d,
        )
        // The targets found on screen, in dp from the corner of the layer.
        val found = if (!settled) emptyList() else ids.indices.filter { i ->
            ids[i] in inView!! && TourAnchors.rects[ids[i]]?.let { it.width >= 1f && it.height >= 1f } == true
        }
        val boxes = found.map { i ->
            val r = TourAnchors.rects.getValue(ids[i]).translate(-origin)
            TourLayout.Box(r.left / d, r.top / d, r.right / d, r.bottom / d)
        }
        val skipText = t(Tours.content.skip)
        val tips = if (step == null) (if (onCard) listOf(skipText) else emptyList()) else found.map { tipText(step.tips[it], reader) }
        val tipAccent = p.link
        val tipTexts = tips.map { tourText(it, tipAccent) }
        val mainText = if (step == null && !onCard) tourText(skipText, tipAccent) else step?.main?.takeIf { it.isNotBlank() }?.let { tourText(t(it), tipAccent) }

        // `whole`: a tip of a target, which must not break a word; the main tip takes any width.
        fun size(text: AnnotatedString, maxW: Float, whole: Boolean = false): TourLayout.Size {
            val inner = maxW - 2 * PAD_H.value
            val r = measurer.measure(text, tipStyle, constraints = Constraints(maxWidth = (inner * d).toInt().coerceAtLeast(1)))
            // Too narrow for a word, which would break in the middle: no place for this tip.
            if (whole && (0 until r.lineCount - 1).any { brokenAt(text.text, r.getLineEnd(it)) }) return TourLayout.Size(maxW, 100_000f)
            return TourLayout.Size(min(maxW, ceil(r.size.width / d) + 2 * PAD_H.value), ceil(r.size.height / d) + 2 * PAD_V.value)
        }
        val buttonsH = max(44f, ceil(measurer.measure(t("Пропустить"), buttonStyle).size.height / d) + 20f)
        val paragraphs = { merged: List<Int> -> listOfNotNull(mainText) + merged.map { tipTexts[it] } }
        val placements = remember(area, boxes, tipTexts, mainText, d, density.fontScale, settled) {
            if (!settled) {
                emptyList()
            } else {
                TourLayout.place(
                    area, boxes,
                    tip = { i, w -> size(tipTexts[i], w, whole = true) },
                    main = { w, merged ->
                        val texts = paragraphs(merged).map { size(it, w).h - 2 * PAD_V.value }
                        TourLayout.Size(w, 2 * PAD_V.value + texts.sum() + BETWEEN.value * texts.size + buttonsH)
                    },
                    lone = mainText == null && boxes.size == 1,
                )
            }
        }
        // Scrim only, while the targets are measured.
        val shown = placements.getOrNull(run.part.coerceAtMost(placements.lastIndex))
        TourAnchors.shown = shown?.let { area to it }
        Scrim(shown)
        if (shown == null) return@BoxWithConstraints
        for ((n, target) in shown.targets.withIndex()) {
            val ring = shown.rings[n]
            Box(Modifier.place(ring).testTag("tour.frame:" + ids[found[target]]))
            val tip = shown.tips[n] ?: continue
            Text(
                tipTexts[target],
                style = tipStyle,
                color = p.text,
                modifier = Modifier
                    .place(tip)
                    .shadow(8.dp, TIP_SHAPE)
                    .background(p.card, TIP_SHAPE)
                    .border(1.dp, p.tourEdge, TIP_SHAPE)
                    .padding(horizontal = PAD_H, vertical = PAD_V)
                    // TalkBack hears it with the main tip, which says the whole step.
                    .semantics { hideFromAccessibility() }
                    .testTag("tour.tip:" + ids[found[target]]),
            )
        }
        val last = run.skipped || (stepAt == steps.lastIndex && run.part >= placements.lastIndex && !more)
        // The whole step as TalkBack says it: the main text, then the tips, those in the main tip
        // and those at their targets, in their order. A step of tips alone has no main text.
        val spoken = (paragraphs(shown.merged) + shown.tips.indices.filter { shown.tips[it] != null }.map { tipTexts[shown.targets[it]] })
            .joinToString("\n") { it.text }
        // A new node for each step and turn: TalkBack moves to the tip that takes the focus, where
        // the node it was on, «Дальше», would keep it and say nothing of the new text.
        key(run.id, stepAt, run.group, run.part, run.skipped) {
            Column(
                Modifier
                    .place(shown.main)
                    .shadow(10.dp, TIP_SHAPE)
                    .background(p.card, TIP_SHAPE)
                    .border(1.dp, p.tourEdge, TIP_SHAPE)
                    .padding(horizontal = PAD_H, vertical = PAD_V)
                    // Read out as soon as it changes: the next step is heard after «Дальше» even
                    // where the focus stays where it was. On the main tip, which is there and
                    // has a size on every step, also one whose text is all in tips at targets.
                    .semantics(mergeDescendants = true) {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = spoken
                    }
                    .testTag("tour.main")
                    .focusRequester(focus)
                    .focusable(),
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .then(if (shown.scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(BETWEEN),
                ) {
                    for (text in paragraphs(shown.merged)) Text(text, style = tipStyle, color = p.text)
                }
                Spacer(Modifier.height(BETWEEN))
                // Every tour may be skipped, one of a single tip too: a skip tells how to see the tours
                // again. The main button comes first: on a small phone with large letters the count
                // of the steps goes, then "Skip" gets less room, never the button.
                Buttons(Modifier.height(buttonsH.dp)) {
                    Button(
                        onClick = {
                            when {
                                run.skipped -> Tours.close()
                                !last -> {
                                    Tours.next(placements.size, steps.size, more, inView.orEmpty())
                                }
                                else -> Tours.end()
                            }
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = p.buttonFill, contentColor = p.buttonLabel),
                        modifier = Modifier.testTag("tour.next"),
                    ) {
                        Text(if (run.skipped) t("Понятно") else if (last) t("Готово") else t("Дальше"), style = buttonStyle, maxLines = 1)
                    }
                    if (!run.skipped) {
                        TextButton(onClick = Tours::skip, modifier = Modifier.testTag("tour.skip")) {
                            Text(t("Пропустить"), style = buttonStyle, color = p.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (!run.skipped && steps.size > 1) {
                        Text("${stepAt + 1} / ${steps.size}", fontSize = 13.sp, color = p.secondary, maxLines = 1, modifier = Modifier.testTag("tour.count"))
                    }
                }
            }
        }
        // TalkBack goes to the main tip on each step.
        LaunchedEffect(run, shown) { runCatching { focus.requestFocus() } }
    }
}

// The buttons of a tip: the main one (first) at the right end, "Skip" (second) at the left,
// the count of the steps (third) half way between them when it fits.
@Composable
private fun Buttons(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { items, c ->
        val loose = c.copy(minWidth = 0, minHeight = 0)
        val main = items[0].measure(loose)
        val skip = items.getOrNull(1)?.measure(loose.copy(maxWidth = (c.maxWidth - main.width).coerceAtLeast(0)))
        val gap = 8.dp.roundToPx()
        val count = items.getOrNull(2)?.measure(loose)?.takeIf { (skip?.width ?: 0) + main.width + it.width + 2 * gap <= c.maxWidth }
        val h = c.maxHeight.takeIf { it != Constraints.Infinity } ?: listOfNotNull(main, skip, count).maxOf { it.height }
        layout(c.maxWidth, h) {
            fun y(pl: Placeable) = (h - pl.height) / 2
            main.place(c.maxWidth - main.width, y(main))
            skip?.place(0, y(skip))
            if (count != null) {
                val l = skip?.width ?: 0
                count.place(l + (c.maxWidth - main.width - l - count.width) / 2, y(count))
            }
        }
    }
}

// Whether a line ending at `end` cuts a word in two.
private fun brokenAt(s: String, end: Int) = end in 1 until s.length && s[end - 1].isLetterOrDigit() && s[end].isLetterOrDigit()

private fun Modifier.place(b: TourLayout.Box): Modifier = offset(b.l.dp, b.t.dp).size(b.w.dp, b.h.dp)

// The dimmed screen with a hole at each target, a white ring in a soft halo round it, and the
// arrows with open heads.
@Composable
private fun Scrim(shown: TourLayout.Placement?) {
    Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        drawRect(SCRIM)
        if (shown == null) return@Canvas
        val px = density
        fun radius(b: TourLayout.Box) = CornerRadius(min(min(b.w, b.h) / 2, TourLayout.CORNER) * px)
        for (b in shown.rings) {
            drawRoundRect(Color.Transparent, Offset(b.l * px, b.t * px), Size(b.w * px, b.h * px), radius(b), blendMode = BlendMode.Clear)
        }
        val stroke = Stroke(2f * px, cap = StrokeCap.Round, join = StrokeJoin.Round)
        for (b in shown.rings) {
            drawRoundRect(GLOW, Offset(b.l * px, b.t * px), Size(b.w * px, b.h * px), radius(b), style = Stroke(7f * px))
            drawRoundRect(Color.White, Offset(b.l * px, b.t * px), Size(b.w * px, b.h * px), radius(b), style = stroke)
        }
        for (a in shown.arrows) {
            val path = Path().apply {
                moveTo(a.from.x * px, a.from.y * px)
                quadraticTo(a.via.x * px, a.via.y * px, a.to.x * px, a.to.y * px)
            }
            drawPath(path, Color.White, style = stroke)
            // The head points along the end of the curve.
            val dx = a.to.x - a.via.x
            val dy = a.to.y - a.via.y
            val len = hypot(dx, dy).takeIf { it > 0.01f } ?: continue
            val ux = dx / len
            val uy = dy / len
            val back = 8f
            val half = 5f
            val head = Path().apply {
                moveTo((a.to.x - ux * back - uy * half) * px, (a.to.y - uy * back + ux * half) * px)
                lineTo(a.to.x * px, a.to.y * px)
                lineTo((a.to.x - ux * back + uy * half) * px, (a.to.y - uy * back - ux * half) * px)
            }
            drawPath(head, Color.White, style = stroke)
        }
    }
}

// What a list of words under a tour has, for the needs of its tips: a word (a list of articles
// has no ticks), and in the favourites starred cards and words.
fun listHas(category: String): Set<String> {
    val cards = Repo.words.filter { Repo.inCategory(it, category) }
    val word = cards.any { !Repo.isArticle(it) }
    return buildSet {
        if (word) add("listWord")
        if (category == "M:fav" && cards.isNotEmpty()) add("favs")
        if (category == "M:fav" && word) add("favWord")
    }
}

// Starts a tour when its time comes (Tours.due): on the card at the top of the stack, with
// nothing else over it. `current`: the card the user is on.
@Composable
fun TourTrigger(onCard: Boolean, current: Word?, busy: Boolean) {
    val state = Prefs.tours
    if (state == null || Tours.off || Tours.running.value != null || busy) return
    val reader = screenReader()
    val article = current != null && Repo.isArticle(current)
    val shown = buildSet {
        if (Tours.CARD !in state.done && !Tours.isMissed(Tours.CARD) && Tours.tour(Tours.CARD)?.let { Tours.steps(it, Tours.has(Tours.demoWord() ?: current, reader)) }?.isNotEmpty() == true) add(Tours.CARD)
        if (article && Tours.ARTICLE !in state.done && !Tours.isMissed(Tours.ARTICLE) && Tours.tour(Tours.ARTICLE)?.let { Tours.steps(it, Tours.has(current, reader)) }?.isNotEmpty() == true) add(Tours.ARTICLE)
    }
    val due = Tours.due(
        state, Tours.off,
        Tours.Scene(
            choosing = Intro.loading.value,
            crash = Crash.waiting,
            news = WhatsNew.told || WhatsNew.pending.value.isNotEmpty(),
            onCard = onCard,
            ready = Repo.isLoaded && Grammar.settled(),
            article = article,
            shown = shown,
        ),
    )
    LaunchedEffect(due) { if (due != null && Tours.running.value == null) Tours.start(due) }
}
