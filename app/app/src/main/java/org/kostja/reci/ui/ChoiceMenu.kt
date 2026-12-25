package org.kostja.reci.ui

import android.graphics.Rect as ScreenRect
import android.view.View
import android.view.ViewTreeObserver.OnGlobalLayoutListener
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.kostja.reci.R
import kotlin.math.max
import kotlin.math.roundToInt

// A choice: a field with the value in it that unfolds into the list of its entries, as on the web
// (web/v225/menu.js) and on the iPhone (ChoiceMenu.swift). Open, a box of its own lies over the
// field at the same place: its first line is the value as it stood, the others come under it, and
// the box grows down only.

// The arrow of a row that opens a page of its own.
@Composable
internal fun OpensArrow() =
    Icon(painterResource(R.drawable.ic_arrow_forward), null, tint = LocalPalette.current.faint, modifier = Modifier.size(18.dp))

private const val UNFOLD_MS = 150
private val EDGE = 8.dp
private val START = 14.dp
private val END = 10.dp
private val GAP = 8.dp
private val ICON = 20.dp
private val shape = RoundedCornerShape(10.dp)
// More entries than this, and the box of a menu is a list of the entries in sight, with at least
// this room for it.
private const val LONG = 40
private val LONG_ROOM = 320.dp
private val LINE = 44.dp

// The search in a long menu, a line under its first one: [label] names it, [none] is said when
// nothing is found, [kept] is an entry that stays at the end whatever is typed, and [find] gives
// the values of a text, the best first. It is called on any thread.
internal class MenuSearch<T>(val label: String, val none: String, val kept: T?, val find: (String) -> List<T>)

// The part of the window of a view that neither the keyboard nor a bar covers. The insets
// a view is handed do not tell it where the window itself keeps clear of the bars.
private fun View.uncovered(): ScreenRect {
    val seen = ScreenRect().also { getWindowVisibleDisplayFrame(it) }
    val screen = IntArray(2).also { getLocationOnScreen(it) }
    val window = IntArray(2).also { getLocationInWindow(it) }
    return seen.apply { offset(window[0] - screen[0], window[1] - screen[1]) }
}

// The first line of the box lies on the field, or [up] higher: Popup is told the place of the field.
private class OverTheField(private val up: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
        anchorBounds.topLeft - IntOffset(0, up)
}

// Measured, but neither drawn nor read out, and of no height.
private fun Modifier.unseen(measured: (Int) -> Unit = {}) = clearAndSetSemantics {}.layout { inside, limits ->
    val whole = inside.measure(limits.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    measured(whole.height)
    layout(whole.width, 0) {}
}

// The line of a field, and the first line of its box: the same drawing, so that both look alike.
// As wide as the longest of [widths], or with [fill] as all the room it has. A chip has [lead], and
// no [text] while it is closed.
@Composable
private fun ChoiceLine(text: String?, widths: List<String>, tag: String, turned: Boolean, modifier: Modifier, @DrawableRes lead: Int?, tint: Color = LocalPalette.current.secondary, fill: Boolean = false) {
    Row(
        modifier.heightIn(min = if (lead == null) 44.dp else 36.dp).padding(start = START, end = END, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GAP),
    ) {
        if (lead != null) Icon(painterResource(lead), null, tint = tint, modifier = Modifier.size(ICON))
        if (text != null) Box(Modifier.weight(1f, fill = fill)) {
            Column(Modifier.unseen()) { for (w in widths) ArrowText(w, fontSize = 16.sp, color = tint, fontWeight = FontWeight.SemiBold) }
            ArrowText(text, fontSize = 16.sp, color = LocalPalette.current.link, fontWeight = FontWeight.SemiBold)
        }
        Icon(painterResource(R.drawable.ic_expand_more), null, tint = tint, modifier = Modifier.testTag("$tag:chevron").size(ICON).rotate(if (turned) 180f else 0f))
    }
}

// The entries under the first line, their texts under its text.
@Composable
private fun <T> ChoiceRows(values: List<T>, label: (T) -> String, tag: String, chip: Boolean, pick: (T) -> Unit) = Column {
    ChoiceEdge()
    for (v in values) ChoiceRow(v, label, tag, chip, pick)
}

@Composable
private fun ChoiceEdge() = Box(Modifier.fillMaxWidth().height(1.dp).background(LocalPalette.current.divider))

@Composable
private fun <T> ChoiceRow(v: T, label: (T) -> String, tag: String, chip: Boolean, pick: (T) -> Unit) = Box(
    Modifier
        .fillMaxWidth()
        .clickable { pick(v) }
        .semantics { selected = false }
        .testTag("$tag:$v")
        .heightIn(min = 44.dp)
        .padding(start = if (chip) START + ICON + GAP else START, end = END + ICON + GAP, top = 6.dp, bottom = 6.dp),
    contentAlignment = Alignment.CenterStart,
) { ArrowText(label(v), fontSize = 16.sp, color = LocalPalette.current.text) }

@Composable
private fun SearchLine(typed: TextFieldState, label: String, tag: String, go: () -> Unit) {
    val p = LocalPalette.current
    val style = TextStyle(fontSize = 16.sp, color = p.text)
    ChoiceEdge()
    BasicTextField(
        state = typed,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = style,
        cursorBrush = SolidColor(p.accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Go),
        onKeyboardAction = { go() },
        modifier = Modifier.fillMaxWidth().testTag("$tag:search"),
        // The margins too are of the field, for the finger and TalkBack, which names an empty one by
        // the text inside.
        decorator = { field ->
            Box(Modifier.fillMaxWidth().heightIn(min = LINE).padding(horizontal = START, vertical = 6.dp), contentAlignment = Alignment.CenterStart) {
                if (typed.text.isEmpty()) Text(label, style = style.copy(color = p.secondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
        },
    )
}

// What a long menu has under its first line: the search, the entries in sight and the one kept,
// which with little room, [tight], is the last of the list.
@Composable
private fun <T> LongRows(others: List<T>, search: MenuSearch<T>?, value: T, label: (T) -> String, tag: String, tight: Boolean, modifier: Modifier, pick: (T) -> Unit) {
    val typed = remember { TextFieldState() }
    val query by remember { derivedStateOf { typed.text.trim().toString() } }
    val rows = rememberLazyListState()
    val found = remember(search, query) { if (query.isEmpty()) null else search?.find(query) }
    val seen = remember(others, found) { found?.let { all -> others.toSet().let { left -> all.filter { it in left } } } ?: others }
    LaunchedEffect(query) { rows.scrollToItem(0) }
    // The first search gathers the names of all languages: they are at hand before a letter is typed.
    if (search != null) LaunchedEffect(search) { withContext(Dispatchers.Default) { search.find("-") } }
    val kept = search?.kept?.takeIf { it != value }
    Column(modifier) {
        // The best match may be the value chosen, which is not among the others: the box only folds then.
        if (search != null) SearchLine(typed, search.label, tag) { found?.firstOrNull()?.let { best -> pick(if (best in others) best else value) } }
        LazyColumn(Modifier.weight(1f, fill = false).testTag("$tag:rows"), rows) {
            item { ChoiceEdge() }
            items(seen) { ChoiceRow(it, label, tag, false, pick) }
            // The value chosen is in the first line: found, it is not said to be missing.
            if (search != null && found?.isEmpty() == true) item {
                Text(
                    search.none, fontSize = 16.sp, color = LocalPalette.current.secondary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("$tag:none").padding(horizontal = START, vertical = 10.dp),
                )
            }
            if (tight && kept != null) item {
                ChoiceEdge()
                ChoiceRow(kept, label, tag, false, pick)
            }
        }
        if (!tight && kept != null) {
            ChoiceEdge()
            ChoiceRow(kept, label, tag, false, pick)
        }
    }
}

// Whether a choice is open, and what opens it.
private class Unfolding {
    var asked by mutableStateOf(false)
    // The box is drawn: the page has made room for it.
    var shown by mutableStateOf(false)
    // How much the page lacks below the field even at its end.
    var short by mutableIntStateOf(0)
}

// The field of a choice, tagged "<tag>:field"; its box "<tag>:menu" and each entry "<tag>:<value>".
// What opens it, the field itself or its row, sets [unfolding].asked.
@Composable
private fun <T> ChoiceField(
    unfolding: Unfolding,
    title: String,
    tag: String,
    values: List<T>,
    value: T,
    label: (T) -> String,
    widths: List<String> = values.map(label),
    @DrawableRes lead: Int? = null,
    on: Boolean = false,
    fill: Boolean = false,
    search: MenuSearch<T>? = null,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    val p = LocalPalette.current
    val density = LocalDensity.current
    val focus = LocalFocusManager.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val requester = remember { BringIntoViewRequester() }
    // Not a state: a scroll of the page would draw every field of it anew.
    val spot = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var rest by remember { mutableIntStateOf(0) }
    val others = values.filter { it != value }
    // Too many to compose at once: the box takes the room there is and draws the entries in sight.
    val long = lead == null && others.size > LONG
    val screen = LocalWindowInfo.current.containerSize
    var uncovered by remember { mutableStateOf<ScreenRect?>(null) }
    // The lowest the box may reach in the window.
    val bottom = with(density) { minOf(screen.height - WindowInsets.systemBars.getBottom(density), uncovered?.bottom ?: Int.MAX_VALUE) - EDGE.roundToPx() }
    // Where the field ends in the window; followed only while the box is open.
    var under by remember { mutableIntStateOf(0) }
    fun LayoutCoordinates.end() = positionInWindow().y.roundToInt() + size.height

    Box(modifier.onGloballyPositioned {
        spot[0] = it
        if (unfolding.asked) under = it.end()
    }.bringIntoViewRequester(requester)) {
        ChoiceLine(
            if (lead == null) label(value) else null, widths, tag, turned = false,
            (if (fill) Modifier.fillMaxWidth() else Modifier)
                .background(if (on) p.buttonFill else p.card, shape).border(1.dp, if (on) p.buttonFill else p.faint, shape).testTag("$tag:field"),
            lead, if (on) p.buttonLabel else p.secondary, fill,
        )
        val at = spot[0]
        if (!unfolding.asked || at == null) return@Box
        // A chip stands above its page: only an entry of a page is brought into view with its list.
        if (!unfolding.shown && !long) Box(Modifier.width(with(density) { at.size.width.toDp() }).unseen { rest = it }) {
            ChoiceRows(others, label, tag, lead != null) {}
        }
        // The keyboard of a search takes the room of the list.
        if (search != null) DisposableEffect(view) {
            val measure = OnGlobalLayoutListener { uncovered = view.uncovered() }
            view.viewTreeObserver.addOnGlobalLayoutListener(measure)
            onDispose {
                view.viewTreeObserver.removeOnGlobalLayoutListener(measure)
                uncovered = null
            }
        }
        val lowest by rememberUpdatedState(bottom)
        fun room() = lowest - under
        LaunchedEffect(Unit) {
            focus.clearFocus()
            under = at.end()
            if (search != null) uncovered = view.uncovered()
            withFrameNanos {}
            if (long) rest = with(density) { LONG_ROOM.roundToPx() }.coerceAtMost(bottom)
            val whole = Rect(0f, 0f, at.size.width.toFloat(), at.size.height + if (lead == null) rest + with(density) { EDGE.toPx() } else 0f)
            requester.bringIntoView(whole)
            withFrameNanos {}
            if (lead == null && rest > room()) {
                unfolding.short = (rest - room()).coerceAtMost(bottom)
                withFrameNanos {}
                requester.bringIntoView(whole)
                withFrameNanos {}
            }
            unfolding.shown = true
        }
        if (!unfolding.shown) return@Box
        // The field goes to the top of the page when the keyboard leaves the list too little room.
        if (search != null) LaunchedEffect(bottom) {
            fun enough() = rest <= room() + with(density) { EDGE.roundToPx() }
            if (enough()) return@LaunchedEffect
            val taller = Rect(0f, 0f, at.size.width.toFloat(), screen.height.toFloat())
            requester.bringIntoView(taller)
            withFrameNanos {}
            if (enough()) return@LaunchedEffect
            unfolding.short = screen.height
            withFrameNanos {}
            requester.bringIntoView(taller)
        }
        val open = remember { Animatable(0f) }
        LaunchedEffect(Unit) { open.animateTo(1f, tween(UNFOLD_MS)) }
        var head by remember { mutableStateOf(value) }
        var folding by remember { mutableStateOf(false) }
        // The entry picked moves to the first line; it counts once the box is folded.
        fun fold(picked: T) {
            if (folding) return
            folding = true
            head = picked
            scope.launch {
                open.animateTo(0f, tween(UNFOLD_MS))
                unfolding.asked = false
                unfolding.shown = false
                unfolding.short = 0
                if (picked != value) onSelect(picked)
            }
        }
        // On a phone on its side the keyboard leaves no room under the field: the box goes up over the
        // top of the page, as far as the search and one entry need.
        val line = LINE * density.fontScale.coerceAtLeast(1f)
        val lack = if (search == null) 0 else with(density) { (line * 2 + 1.dp).roundToPx() } - room()
        val up = lack.coerceAtMost(under - at.size.height - (uncovered?.top ?: 0)).coerceAtLeast(0)
        Popup(remember(up) { OverTheField(up) }, onDismissRequest = { fold(value) }, properties = PopupProperties(focusable = true)) {
            // A window of its own has the density of the device, not the larger one of the tablet layout.
            CompositionLocalProvider(LocalDensity provides density) {
                val keyboard = LocalSoftwareKeyboardController.current
                if (search != null) LaunchedEffect(folding) { if (folding) keyboard?.hide() }
                // The window keeps the size of the whole box while the box in it unfolds.
                val folded = remember { IntArray(1) }
                Box(Modifier.layout { box, limits ->
                    val drawn = box.measure(limits)
                    layout(drawn.width, drawn.height + folded[0]) { drawn.place(0, 0) }
                }) {
                    Surface(
                        Modifier.semantics { paneTitle = title }.selectableGroup().testTag("$tag:menu"),
                        shape = shape, color = p.card, contentColor = p.text, shadowElevation = 8.dp, border = BorderStroke(1.dp, p.faint),
                    ) {
                        val width = with(density) { at.size.width.toDp() }
                        // Wider than the room right of the chip, the system would move the window left off it.
                        val widest = with(density) { (screen.width - at.positionInWindow().x).toDp() } - EDGE
                        Column(if (lead == null) Modifier.width(width) else Modifier.widthIn(max = widest).width(IntrinsicSize.Max)) {
                            ChoiceLine(
                                label(head), widths, tag, turned = true,
                                Modifier.fillMaxWidth().clickable { fold(value) }.semantics { selected = true }.testTag("$tag:$head"), lead, fill = fill,
                            )
                            val unrolled = Modifier
                                .clipToBounds()
                                .layout { rows, limits ->
                                    val whole = rows.measure(limits)
                                    val seen = (whole.height * open.value).roundToInt()
                                    folded[0] = whole.height - seen
                                    layout(whole.width, seen) { whole.place(0, 0) }
                                }
                                .heightIn(max = with(density) { (room() + up).coerceAtLeast(0).toDp() })
                            if (long) LongRows(others, search, value, label, tag, tight = with(density) { room().toDp() } < line * 4, unrolled, ::fold)
                            else Column(unrolled.verticalScroll(rememberScrollState())) { ChoiceRows(others, label, tag, lead != null, ::fold) }
                        }
                    }
                }
            }
        }
    }
}

// Tells TalkBack that a tap unfolds a list, and whether it is unfolded.
private fun Modifier.opens(unfolding: Unfolding) = clickable(role = Role.DropdownList) { unfolding.asked = true }.semantics {
    if (unfolding.asked) collapse { false } else expand { unfolding.asked = true; true }
}

// The choice of a row of chips: its value shows only while it is open.
@Composable
internal fun <T> ChoiceChip(title: String, tag: String, values: List<T>, value: T, label: (T) -> String, @DrawableRes lead: Int, on: Boolean, modifier: Modifier, onSelect: (T) -> Unit) {
    val unfolding = remember { Unfolding() }
    ChoiceField(unfolding, title, tag, values, value, label, lead = lead, on = on, modifier = Modifier.clip(shape).opens(unfolding).then(modifier), onSelect = onSelect)
}

// A row with a title and its value; [end] is the drawing after the value. A long value goes over
// several lines and leaves the title its room.
@Composable
internal fun ValueRow(title: String, value: String, modifier: Modifier, end: @Composable () -> Unit) {
    val p = LocalPalette.current
    BoxWithConstraints(modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 14.dp)) {
        val widest = maxWidth * 0.6f
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 16.sp, color = p.text, modifier = Modifier.widthIn(max = widest).testTag("row:$title"))
            Row(Modifier.weight(1f).padding(start = 12.dp), Arrangement.End, Alignment.CenterVertically) {
                ArrowText(value, fontSize = 16.sp, color = p.secondary, modifier = Modifier.weight(1f, fill = false), textAlign = TextAlign.End)
                end()
            }
        }
    }
}

// A row with the title of a choice and its field, which goes below a title too long for one line.
// [widths] are the texts of all fields that are to be of one width with this one.
@Composable
internal fun <T> MenuChoice(title: String, tag: String, values: List<T>, value: T, label: (T) -> String, widths: List<String> = values.map(label), onSelect: (T) -> Unit) {
    val unfolding = remember { Unfolding() }
    Layout(
        listOf(
            { Text(title, fontSize = 16.sp, color = LocalPalette.current.text, modifier = Modifier.testTag("row:$title")) },
            { ChoiceField(unfolding, title, tag, values, value, label, widths, onSelect = onSelect) },
        ),
        Modifier.testTag(tag).opens(unfolding).fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
    ) { (titles, fields), limits ->
        val field = fields.first().measure(Constraints(maxWidth = limits.maxWidth))
        val left = limits.maxWidth - field.width - 12.dp.roundToPx()
        val beside = titles.first().maxIntrinsicWidth(Constraints.Infinity) <= left
        val name = titles.first().measure(Constraints(maxWidth = if (beside) left else limits.maxWidth))
        val top = if (beside) 0 else name.height + 4.dp.roundToPx()
        val height = if (beside) max(name.height, field.height) else top + field.height
        layout(limits.maxWidth, height) {
            name.placeRelative(0, if (beside) (height - name.height) / 2 else 0)
            field.placeRelative(limits.maxWidth - field.width, if (beside) (height - field.height) / 2 else top)
        }
    }
    // The end of a page is no lower than the box: it goes under the row while the box is open.
    if (unfolding.short > 0) Spacer(Modifier.height(with(LocalDensity.current) { unfolding.short.toDp() }))
}

// The title of a choice with its field under it, as wide as the place it is given: for choices that
// stand side by side.
@Composable
internal fun <T> MenuColumn(title: String, tag: String, values: List<T>, value: T, label: (T) -> String, modifier: Modifier, search: MenuSearch<T>? = null, onSelect: (T) -> Unit) {
    val unfolding = remember { Unfolding() }
    Column(modifier) {
        Column(Modifier.testTag(tag).opens(unfolding).fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 16.sp, color = LocalPalette.current.text, modifier = Modifier.testTag("row:$title"))
            ChoiceField(unfolding, title, tag, values, value, label, widths = emptyList(), fill = true, search = search, onSelect = onSelect)
        }
        // As under a MenuChoice.
        if (unfolding.short > 0) Spacer(Modifier.height(with(LocalDensity.current) { unfolding.short.toDp() }))
    }
}
