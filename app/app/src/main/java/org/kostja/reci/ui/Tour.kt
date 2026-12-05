package org.kostja.reci.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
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

// A tour over the real screen (data/Tours.kt): the screen dimmed, a white ring around each
// target, a white arrow to it from its tip, and the main tip with the buttons. The screen under
// it takes no touch and is hidden from TalkBack; Back skips the tour.

// Set by the screens a tour may run over (MainActivity): the lock card, drawn by the same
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

// Marks a target of the tours. Nothing is measured while no tour runs.
@Composable
fun Modifier.tourAnchor(id: String, label: String? = null): Modifier {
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
    return bringIntoViewRequester(req).onGloballyPositioned {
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
private val TIP_SHAPE = RoundedCornerShape(14.dp)
private val TIP_TEXT = Color(0xFF1F2420)
private val TIP_FAINT = Color(0xFF7A7F78)
private val SCRIM = Color(0xFF101410).copy(alpha = 0.5f)
private val tipStyle = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, color = TIP_TEXT)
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

// The tour on screen, over the card. `word`: the card the tour speaks of, for the tips that
// depend on what it has.
@Composable
fun TourOverlay(word: Word?) {
    val run = Tours.running.value ?: return
    val tour = Tours.tour(run.id)
    val reader = screenReader()
    val steps = remember(run.id, word?.key, reader, Prefs.version.intValue, Grammar.version.intValue) {
        tour?.let { Tours.steps(it, Tours.has(word, reader)) } ?: emptyList()
    }
    // Nothing of it is left here: it goes, not done, and comes when there is something to show.
    if (steps.isEmpty() && !run.skipped) {
        LaunchedEffect(run) { Tours.close() }
        return
    }
    BackHandler { if (run.skipped) Tours.close() else Tours.skip() }
    val stepAt = run.step.coerceAtMost(steps.lastIndex.coerceAtLeast(0))
    val step = if (run.skipped) null else steps[stepAt]
    val ids = step?.tips?.map { it.anchor } ?: listOf("card.settings")

    // The step waits for its targets, a moment at most, scrolls them into view and measures them.
    // Targets too far apart to be seen together (an example and the flag at the end of a long
    // card) are shown in turns: each turn scrolls to the first target left and shows it with the
    // ones after it that are in view too.
    val before = remember(run.id, stepAt, run.skipped) { mutableStateListOf<String>() }
    var inView by remember(run.id, stepAt, run.group, run.skipped) { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(run.id, stepAt, run.group, run.skipped) {
        val left = ids.filter { it !in before }
        withTimeoutOrNull(10_000) { snapshotFlow { left.none { it in TourAnchors.pending } }.first { it } }
        withTimeoutOrNull(2000) { snapshotFlow { left.all { it in TourAnchors.requesters && it in TourAnchors.rects } }.first { it } }
        for (id in left.reversed()) TourAnchors.requesters[id]?.let { runCatching { it.bringIntoView() } }
        repeat(2) { withFrameNanos {} }
        inView = left.filterIndexed { i, id ->
            val r = TourAnchors.rects[id]
            val whole = TourAnchors.sizes[id]
            r != null && r.width >= 1f && r.height >= 1f &&
                (i == 0 || whole == null || (r.width >= whole.width - 1f && r.height >= whole.height - 1f))
        }
    }
    val settled = inView != null
    // Targets left for another turn of this step.
    val more = inView?.let { v -> ids.any { it !in before && it !in v } } == true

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
        val tips = if (step == null) listOf(Tours.content.skip.let { t(it) }) else found.map { tipText(step.tips[it], reader) }
        val tipTexts = tips.map { tourText(it, p.link) }
        val mainText = step?.main?.takeIf { it.isNotBlank() }?.let { tourText(t(it), p.link) }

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
                modifier = Modifier
                    .place(tip)
                    .shadow(8.dp, TIP_SHAPE)
                    .background(Color.White, TIP_SHAPE)
                    .padding(horizontal = PAD_H, vertical = PAD_V)
                    .testTag("tour.tip:" + ids[found[target]]),
            )
        }
        val last = run.skipped || (stepAt == steps.lastIndex && run.part >= placements.lastIndex && !more)
        Column(
            Modifier
                .place(shown.main)
                .shadow(10.dp, TIP_SHAPE)
                .background(Color.White, TIP_SHAPE)
                .padding(horizontal = PAD_H, vertical = PAD_V)
                .testTag("tour.main")
                .focusRequester(focus)
                .focusable(),
        ) {
            Column(
                Modifier.weight(1f).then(if (shown.scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                verticalArrangement = Arrangement.spacedBy(BETWEEN),
            ) {
                for (text in paragraphs(shown.merged)) Text(text, style = tipStyle)
            }
            Spacer(Modifier.height(BETWEEN))
            Row(Modifier.height(buttonsH.dp), verticalAlignment = Alignment.CenterVertically) {
                val single = steps.size == 1 && placements.size == 1
                if (!run.skipped && !single) {
                    TextButton(onClick = Tours::skip, modifier = Modifier.testTag("tour.skip")) {
                        Text(t("Пропустить"), style = buttonStyle, color = TIP_FAINT)
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!run.skipped && steps.size > 1) {
                    Text("${stepAt + 1} / ${steps.size}", fontSize = 13.sp, color = TIP_FAINT, modifier = Modifier.testTag("tour.count"))
                    Spacer(Modifier.weight(1f))
                }
                Button(
                    onClick = {
                        when {
                            run.skipped -> Tours.close()
                            !last -> {
                                if (run.part + 1 >= placements.size && more) before += inView.orEmpty()
                                Tours.next(placements.size, steps.size, more)
                            }
                            else -> Tours.end()
                        }
                    },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = Color.White),
                    modifier = Modifier.testTag("tour.next"),
                ) {
                    Text(if (run.skipped) t("Понятно") else if (last) t("Готово") else t("Дальше"), style = buttonStyle)
                }
            }
        }
        // TalkBack goes to the main tip on each step.
        LaunchedEffect(run, shown) { runCatching { focus.requestFocus() } }
    }
}

// Whether a line ending at `end` cuts a word in two.
private fun brokenAt(s: String, end: Int) = end in 1 until s.length && s[end - 1].isLetterOrDigit() && s[end].isLetterOrDigit()

private fun Modifier.place(b: TourLayout.Box): Modifier = offset(b.l.dp, b.t.dp).size(b.w.dp, b.h.dp)

// The dimmed screen with a hole and a white ring at each target, and the arrows.
@Composable
private fun Scrim(shown: TourLayout.Placement?) {
    Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        drawRect(SCRIM)
        if (shown == null) return@Canvas
        val px = density
        fun radius(b: TourLayout.Box) = CornerRadius(min(min(b.w, b.h) / 2, 22f) * px)
        for (b in shown.rings) {
            drawRoundRect(Color.Transparent, Offset(b.l * px, b.t * px), Size(b.w * px, b.h * px), radius(b), blendMode = BlendMode.Clear)
        }
        val stroke = 2.5f * px
        for (b in shown.rings) {
            drawRoundRect(Color.White, Offset(b.l * px, b.t * px), Size(b.w * px, b.h * px), radius(b), style = Stroke(stroke))
        }
        for (a in shown.arrows) {
            val path = Path().apply {
                moveTo(a.from.x * px, a.from.y * px)
                quadraticTo(a.via.x * px, a.via.y * px, a.to.x * px, a.to.y * px)
            }
            drawPath(path, Color.White, style = Stroke(stroke, cap = StrokeCap.Round))
            // The head points along the end of the curve.
            val dx = a.to.x - a.via.x
            val dy = a.to.y - a.via.y
            val len = hypot(dx, dy).takeIf { it > 0.01f } ?: continue
            val ux = dx / len
            val uy = dy / len
            val back = 9f
            val half = 5f
            val head = Path().apply {
                moveTo(a.to.x * px, a.to.y * px)
                lineTo((a.to.x - ux * back - uy * half) * px, (a.to.y - uy * back + ux * half) * px)
                lineTo((a.to.x - ux * back + uy * half) * px, (a.to.y - uy * back - ux * half) * px)
                close()
            }
            drawPath(head, Color.White)
        }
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
        if (Tours.CARD !in state.done && Tours.tour(Tours.CARD)?.let { Tours.steps(it, Tours.has(Tours.demoWord() ?: current, reader)) }?.isNotEmpty() == true) add(Tours.CARD)
        if (article && Tours.ARTICLE !in state.done && Tours.tour(Tours.ARTICLE)?.let { Tours.steps(it, Tours.has(current, reader)) }?.isNotEmpty() == true) add(Tours.ARTICLE)
    }
    val due = Tours.due(
        state, Tours.off,
        Tours.Scene(
            choosing = Intro.loading.value,
            crash = Crash.waiting,
            news = WhatsNew.told || WhatsNew.pending.value.isNotEmpty(),
            onCard = onCard,
            ready = Repo.isLoaded && (!Grammar.available() || Grammar.topics.isNotEmpty()),
            article = article,
            shown = shown,
        ),
    )
    LaunchedEffect(due) { if (due != null && Tours.running.value == null) Tours.start(due) }
}
