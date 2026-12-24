package org.kostja.reci.ui

import androidx.compose.foundation.background
import org.kostja.reci.data.State
import org.kostja.reci.data.Repo
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import org.kostja.reci.data.Translit
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.LocalTextStyle
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.GrammarBlock
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Tours
import org.kostja.reci.data.t

// A text of the reference as the deck and the settings show it (Grammar.segments): the language
// learned in the word color, an ending in the accent color, **x** bold. keep: the topic on the
// stress marks shows its marks whatever the setting.
fun grammarText(s: String, p: Palette, keep: Boolean = false): AnnotatedString = buildAnnotatedString {
    for (seg in Grammar.shown(s, keep)) {
        val style = when (seg.kind) {
            't' -> SpanStyle(color = p.word, fontWeight = FontWeight.SemiBold)
            'e' -> SpanStyle(color = p.accent, fontWeight = FontWeight.Bold)
            else -> SpanStyle(fontWeight = if (seg.bold) FontWeight.Bold else null)
        }
        withStyle(style) { append(seg.text) }
    }
}

// A text of the reference with its words of the language learned in { }, as SearchCore.marks
// takes it: the rest is in the deck's own language.
private fun bracedGrammar(s: String, keep: Boolean) =
    Grammar.shown(s, keep).joinToString("") { if (it.kind == 'p') it.text else "{${it.text}}" }

// A text of the reference shown with what the search looked for marked; head for a title.
internal fun markedGrammar(a: AnnotatedString, s: String, keep: Boolean, q: String?, color: Color, head: Boolean = false) =
    if (q.isNullOrEmpty()) a
    else buildAnnotatedString { append(a); markFound(q, Decks.current.langsOf(Decks.current.native), color, head, bracedGrammar(s, keep)) }

private val REFERENCE_CARDS = listOf("compare", "note", "phrase")

@Composable
fun GrammarIndexScreen(open: (String) -> Unit, openCard: (String) -> Unit, back: () -> Unit) {
    Prefs.version.intValue
    Repo.version.intValue
    // The phrases have ticks.
    TicksOpened()
    val p = LocalPalette.current
    val all = Grammar.topics
    // A deck without a reference has the comparisons and the notes only. Known before the
    // reference is parsed, so the index does not open on another tab and jump.
    val withGrammar = Grammar.available()
    var chosen by rememberSaveable { mutableIntStateOf(-1) }
    val field = rememberTextFieldState()
    // The text alone: a move of the cursor changes nothing below.
    val query by remember { derivedStateOf { field.text.toString() } }
    val focus = remember { FocusRequester() }
    val refocus = rememberFocusLater(focus)
    val q = query.trim().lowercase()
    // Comparisons, notes and phrases are cards in the dictionary; the reference lists them for
    // browsing, a tab each after the grammar.
    val articles = remember(Repo.version.intValue) {
        Repo.words.filter { it.pos in REFERENCE_CARDS }.groupBy { it.pos }
    }
    val counts = listOf(all.size) + REFERENCE_CARDS.map { articles[it].orEmpty().size }
    // A deck may have no phrases: no empty tab for them.
    val shown = { i: Int -> if (i == 0) withGrammar else i < 3 || counts[i] > 0 }
    // A tab chosen in another deck may have no place in this one.
    val tab = chosen.takeIf { it >= 0 && shown(it) } ?: if (withGrammar) 0 else 1
    val cards = if (tab == 0) emptyList() else articles[REFERENCE_CARDS[tab - 1]].orEmpty().filter { w ->
        val cyr = Translit.plain(w.cyr).lowercase()
        q.isEmpty() || cyr.contains(q) || Translit.toLatin(cyr).contains(q) ||
            w.meanings.any { Translit.plain(it).lowercase().contains(q) } || w.related.any { it.word.contains(q) }
    }

    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Header(t("Справочник"), back)
        val tabs = rememberScrollState()
        Row(Modifier.edgeFade(tabs).horizontalScroll(tabs).padding(horizontal = 14.dp).testTag("refTabs")) {
            Row(Modifier.tourAnchor("ref.tabs", bring = false), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(t("Грамматика"), t("Похожие"), t("Заметки"), t("Выражения")).forEachIndexed { i, name ->
                    if (shown(i)) SelectChip(if (i == 0) name else "$name · ${counts[i]}", tab == i, role = Role.Tab) { chosen = i; field.clearText() }
                }
            }
        }
        if (tab != 0) {
            // The pill stands 2dp inside its 48dp row: the paddings around it give that up.
            Row(
                Modifier
                    .padding(start = 14.dp, end = 14.dp, top = 8.dp)
                    .fillMaxWidth()
                    .searchPill(p.card, 44.dp, query.isEmpty()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(t("найти по слову или названию"), color = p.faint, fontSize = 15.sp)
                    BasicTextField(
                        state = field,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        textStyle = TextStyle(fontSize = 15.sp, color = p.text),
                        cursorBrush = SolidColor(p.accent),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                if (query.isNotEmpty()) {
                    ClearButton {
                        field.clearText()
                        refocus()
                    }
                }
            }
        }
        LazyColumn(
            Modifier.weight(1f), state = rememberLazyListState(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = if (tab != 0) 8.dp else 10.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (tab != 0) {
                items(cards, key = { it.key }) { w ->
                    val state = Repo.progress(w).state
                    // Of the reference cards only a phrase is learnt: it has a tick, while a
                    // comparison or a note has no mark, as for it «learnt» means «Не показывать».
                    val phrase = w.pos == "phrase"
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(p.card)
                            .clickable { openCard(w.key) }
                            .padding(start = 18.dp, end = if (phrase) 4.dp else 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(vertical = 14.dp)) {
                            Text(
                                when (w.pos) {
                                    "compare" -> Prefs.native(w.meanings.firstOrNull().orEmpty()).ifBlank { Prefs.primary(w.cyr) }
                                    "phrase" -> Prefs.primary(w.cyr)
                                    else -> Prefs.native(w.cyr)
                                },
                                fontSize = 16.sp,
                                color = p.text,
                            )
                            if (w.pos == "phrase") {
                                Text(Prefs.native(w.meanings.firstOrNull().orEmpty()), fontSize = 14.sp, color = p.secondary)
                            }
                        }
                        if (phrase) {
                            if (state == State.DONT_KNOW || state == State.UNSURE) StateMark(state, Modifier.padding(start = 10.dp))
                            LearnedTick(w, Prefs.primary(w.cyr))
                        }
                    }
                }
            }
            // A group's topics are not contiguous in the file, so group them before listing.
            for ((group, topics) in (if (tab == 0) all else emptyList()).groupBy { it.group })
            for (t in topics) {
                if (t === topics.first()) item(key = "g:$group") { GroupTitle(Grammar.shownTitle(group)) }
                item(key = t.id) {
                    Text(
                        Grammar.shownTitle(t),
                        fontSize = 16.sp,
                        color = p.text,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(p.card)
                            .clickable { open(t.id) }
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun GrammarTopicScreen(id: String, open: (String) -> Unit, back: () -> Unit, found: String? = null) {
    Prefs.version.intValue
    val p = LocalPalette.current
    val t = Grammar.topic(id)
    val keep = id == Grammar.STRESS
    // The first table wider than the screen, by its block: the tour of an article points at it.
    var wideAt by remember(id) { mutableIntStateOf(-1) }
    LaunchedEffect(wideAt) { if (wideAt >= 0) Tours.wideTable() }
    Column(Modifier.fillMaxSize().background(p.card).systemBarsPadding()) {
        // The title is marked as a headword of a card: by any number of letters.
        Header(t?.let { markedGrammar(AnnotatedString(Grammar.shownTitle(it)), it.title, false, found, p.highlight, head = true) } ?: AnnotatedString(""), back)
        if (t == null) return@Column
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            // What the search that opened the topic looked for is marked in its text.
            CompositionLocalProvider(LocalFound provides found) {
                for ((i, b) in t.blocks.withIndex()) {
                    Block(b, keep, wide = i == wideAt) { if (wideAt < 0 || i < wideAt) wideAt = i }
                    Spacer(Modifier.height(12.dp))
                }
            }
            val i = Grammar.topics.indexOfFirst { it.id == id }
            Grammar.topics.getOrNull(i + 1)?.let { next ->
                Text(
                    t("Дальше: %s ›", Grammar.shownTitle(next)),
                    fontSize = 15.sp,
                    color = p.accent,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { open(next.id) }
                        .padding(vertical = 16.dp),
                )
            }
        }
    }
}

@Composable
// `wide`: this is the first table wider than the screen; `onWide`: the table is wider.
private fun Block(b: GrammarBlock, keep: Boolean, wide: Boolean = false, onWide: () -> Unit = {}) {
    val p = LocalPalette.current
    val q = LocalFound.current
    val shownText = { text: String, p: Palette, keep: Boolean -> markedGrammar(grammarText(text, p, keep), text, keep, q, p.highlight) }
    when (b.type) {
        "p" -> Text(shownText(b.text, p, keep), fontSize = 16.sp, color = p.text, lineHeight = 23.sp)
        "tip" -> Text(
            shownText(b.text, p, keep),
            fontSize = 15.sp,
            color = p.text,
            lineHeight = 22.sp,
            modifier = Modifier
                .fillMaxWidth()
                .background(p.highlight.copy(alpha = if (p.dark) 1f else 0.6f), RoundedCornerShape(8.dp))
                .padding(12.dp),
        )
        "list" -> Column {
            for (item in b.items) {
                Row(Modifier.padding(vertical = 3.dp)) {
                    Text("•", fontSize = 16.sp, color = p.accent, modifier = Modifier.width(16.dp))
                    Text(shownText(item, p, keep), fontSize = 16.sp, color = p.text, lineHeight = 22.sp)
                }
            }
        }
        "ex" -> Row(
            Modifier
                .fillMaxWidth()
                .background(p.panel, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            // The speaker says the example in the language learned, as on a card.
            val say = Grammar.say(b, Decks.current.target)
            if (say.isNotBlank()) {
                ExampleSpeaker(say)
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                // The language learned first, the deck's own language under it.
                val (first, second) = Grammar.shownEx(b, keep)
                val d = Decks.current
                Text(highlighted(first, p.accent).let { a -> if (q.isNullOrEmpty()) a else buildAnnotatedString { append(a); markFound(q, d.langsOf(d.target), p.highlight) } }, fontSize = 16.sp, color = p.text)
                if (second.isNotEmpty()) Text(found(second, d.native), fontSize = 14.sp, color = p.secondary)
            }
        }
        "table" -> Table(b.head, b.rows, keep, wide, onWide)
    }
}

// How long a table must stay wider than the screen before its tour comes.
const val WIDE_SETTLED_MS = 500L

@Composable
private fun Table(head: List<String>, rows: List<List<String>>, keep: Boolean, wide: Boolean, onWide: () -> Unit) {
    val p = LocalPalette.current
    val q = LocalFound.current
    val all = listOf(head) + rows
    val base = LocalTextStyle.current.merge(TextStyle(fontSize = 14.sp))
    val measurer = rememberTextMeasurer()
    // Per column: the widest word and the whole widest cell, in px.
    val bounds = remember(all, base, keep, Prefs.latinFirst, Prefs.accentMode) {
        List(head.size) { c ->
            var lo = 0
            var hi = 0
            for ((r, row) in all.withIndex()) {
                val text = grammarText(row.getOrElse(c) { "" }, p, keep)
                val style = base.copy(fontWeight = if (r == 0) FontWeight.Bold else FontWeight.Normal)
                fun width(t: AnnotatedString) = measurer.measure(t, style, softWrap = false).size.width
                hi = maxOf(hi, width(text))
                for (m in Regex("""\S+""").findAll(text.text)) {
                    lo = maxOf(lo, width(text.subSequence(m.range.first, m.range.last + 1)))
                }
            }
            lo to hi
        }
    }
    BoxWithConstraints {
        val density = LocalDensity.current
        val pad = with(density) { 17.dp.roundToPx() }
        val avail = constraints.maxWidth - pad * head.size
        val loSum = bounds.sumOf { it.first }
        val hiSum = bounds.sumOf { it.second }
        // As in HTML tables: no column is narrower than its longest word, so words never
        // break; the spare width goes to the columns with the most text.
        val widths = bounds.map { (lo, hi) ->
            when {
                hiSum <= avail -> hi + (avail - hiSum) * hi / maxOf(hiSum, 1)
                loSum >= avail -> lo
                else -> lo + ((avail - loSum).toLong() * (hi - lo) / (hiSum - loSum)).toInt()
            }
        }.map { with(density) { (it + 1).toDp() } + 16.dp }
        // A table its longest words make wider than the screen scrolls sideways. The rounding of
        // the widths may leave a few pixels to scroll: less than the padding of a cell hides no
        // text, and brings no tour. Nor does a table that scrolls only for a moment as the article
        // opens: the tour waits for the table to keep its width.
        val scroll = rememberScrollState()
        val hides = scroll.maxValue > pad / 2
        LaunchedEffect(hides) {
            if (hides) {
                delay(WIDE_SETTLED_MS)
                onWide()
            }
        }
        Column(
            Modifier
                .horizontalScroll(scroll)
                .border(1.dp, p.divider, RoundedCornerShape(8.dp))
        ) {
            for ((r, row) in all.withIndex()) {
                // The tour rings the head of the table: a whole table can be taller than a
                // small phone, with no room left for the tip.
                Row(
                    Modifier
                        .then(if (wide && r == 0) Modifier.tourAnchor("topic.table") else Modifier)
                        .height(IntrinsicSize.Min)
                        .background(if (r == 0) p.panel else p.card)
                ) {
                    row.forEachIndexed { c, cell ->
                        Text(
                            markedGrammar(grammarText(cell, p, keep), cell, keep, q, p.highlight),
                            fontSize = 14.sp,
                            fontWeight = if (r == 0) FontWeight.Bold else FontWeight.Normal,
                            color = if (r == 0) p.chipText else p.text,
                            modifier = Modifier
                                .width(widths.getOrElse(c) { 88.dp })
                                .fillMaxHeight()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                        if (c < row.size - 1) Spacer(Modifier.width(1.dp).fillMaxHeight().background(p.divider))
                    }
                }
                if (r < rows.size) HorizontalDivider(color = p.divider)
            }
        }
    }
}
