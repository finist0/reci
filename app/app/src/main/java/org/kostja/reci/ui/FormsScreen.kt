package org.kostja.reci.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Labels
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Word
import org.kostja.reci.data.t

private val CASE_NAMES = mapOf(
    "nom" to "именительный", "gen" to "родительный", "dat" to "дательный", "acc" to "винительный",
    "voc" to "звательный", "ins" to "творительный", "loc" to "местный", "prep" to "предложный",
)

// The table of forms of a word, by its part of speech: the cases of a noun, the cases, comparison
// and adverb of an adjective, the tenses and moods of a verb, each with the topics of the reference
// that explain them (FormsScreen.swift, formsScreen in web/js/ui.js).
@Composable
fun FormsScreen(key: String, open: (String) -> Unit, back: () -> Unit) {
    Prefs.version.intValue
    Grammar.version.intValue
    val p = LocalPalette.current
    val w = Repo.word(key)
    val adj = w?.let { Forms.adjOf(it) }
    val verb = if (adj == null) w?.let { Forms.verbOf(it) } else null
    val stored = if (adj == null && verb == null) w?.let { Forms.storedOf(it) } else null
    val noun = if (adj == null && verb == null && stored == null) w?.let { Forms.of(it) } else null
    // The table of a Russian word opened before the tables are in.
    val waiting = stored == null && w != null && Decks.current.target == "ru" && Forms.hasTable(w)
    Column(Modifier.fillMaxSize().background(p.card).systemBarsPadding()) {
        Header(if (w != null && (adj != null || verb != null || stored != null || noun != null || waiting)) Prefs.primary(w.cyr) else "", back)
        if (w == null) return@Column
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp)
                .widthIn(max = 640.dp),
        ) {
            when {
                adj != null -> AdjForms(w, adj, open)
                verb != null -> VerbForms(w, verb, open)
                stored != null -> StoredForms(w, stored, open)
                noun != null -> NounForms(w, noun, open)
                waiting -> {
                    LaunchedEffect(key) { Forms.loadTables() }
                    Text(Labels.pos(w.pos), fontSize = 14.sp, color = p.secondary)
                    Text(
                        if (Forms.tablesPending) t("Таблица загружается…") else t("Не удалось загрузить таблицу. Откройте её снова."),
                        fontSize = 15.sp, color = p.secondary,
                        modifier = Modifier.padding(top = 16.dp).testTag("forms-wait").semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// The forms of a noun: its cases in both numbers with нов in agreement, the question of each case
// and the word that typically governs it, the forms after the numbers, and the topics of the
// reference that explain them.
@Composable
private fun NounForms(w: Word, forms: Forms.Paradigm, open: (String) -> Unit) {
    val p = LocalPalette.current
    Text(Labels.pos(w.pos) + "  " + Prefs.native(w.gram), fontSize = 14.sp, color = p.secondary)
    if (forms.irregular) {
        Text(
            t("особое склонение") + special(forms), fontSize = 14.sp, color = p.secondary,
            modifier = Modifier.padding(top = 4.dp).testTag("forms-irregular"),
        )
    }
    Spacer(Modifier.height(12.dp))
    FormsTable(w.key, forms, open)
    forms.count?.let { c ->
        Spacer(Modifier.height(16.dp))
        SectionLabel(t("Счёт"))
        Spacer(Modifier.height(6.dp))
        CountRow("1", c.one)
        if (c.collective) CountRow("2 / 3 / 4", "двојица / тројица / четворица " + c.few) else CountRow("2–4", c.few)
        CountRow("5+", c.many)
    }
    TopicLinks(Grammar.formsLinksFor(w), open)
}

// The topics of the reference under a whole table.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopicLinks(links: List<String>, open: (String) -> Unit) {
    if (links.isEmpty()) return
    Spacer(Modifier.height(16.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (id in links) Box(Modifier.testTag("forms-topic-$id")) { TopicChip(id, open) }
    }
}

private val GENDER_NAMES = mapOf("m" to "м. р.", "n" to "ср. р.", "f" to "ж. р.")

private fun variants(forms: List<String>) = Prefs.primary(forms.joinToString(" / "))

// A topic of the reference under a part of the table, where the deck's reference has it.
@Composable
private fun TableLink(id: String?, open: (String) -> Unit) {
    if (id == null || Grammar.topic(id) == null) return
    Spacer(Modifier.height(10.dp))
    Box(Modifier.testTag("forms-topic-$id")) { TopicChip(id, open) }
}

// The forms of an adjective: its two aspects, the cases of each number with the forms that repeat
// shown once, the agreement with a noun of each gender, the comparison and the adverb, each part
// with the topic of the reference that explains it.
@Composable
private fun AdjForms(w: Word, a: Forms.Adjective, open: (String) -> Unit) {
    val p = LocalPalette.current
    val tb = Forms.adjTableOf(a)
    val thing = tb.agreeSg[0].second
    Text(Labels.pos(w.pos), fontSize = 14.sp, color = p.secondary)
    Spacer(Modifier.height(10.dp))
    a.short?.let { AspectLine(it, "$thing је $it", t("краткая форма"), "forms-short") }
    a.long?.let { AspectLine(it, "$it $thing", t("полная форма"), "forms-long") }
    Spacer(Modifier.height(16.dp))
    AdjNumber("sg", t("Единственное число"), tb.sg, thing to tb.living)
    Spacer(Modifier.height(16.dp))
    AdjNumber("pl", t("Множественное число"), tb.pl, thing to tb.living)
    Spacer(Modifier.height(16.dp))
    SectionLabel(t("Согласование"))
    for ((tag, pairs) in listOf("forms-agree-sg" to tb.agreeSg, "forms-agree-pl" to tb.agreePl)) {
        Text(
            buildAnnotatedString {
                pairs.forEachIndexed { i, (adj, noun) ->
                    if (i > 0) withStyle(SpanStyle(color = p.secondary)) { append(" · ") }
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(Prefs.primary(adj)) }
                    withStyle(SpanStyle(color = p.secondary)) { append(" " + Prefs.primary(noun)) }
                }
            },
            fontFamily = Serif, fontSize = 16.sp, color = p.text,
            modifier = Modifier.padding(vertical = 2.dp).testTag(tag),
        )
    }
    TableLink("adjectives", open)
    if (a.comp != null && a.sup != null) {
        Spacer(Modifier.height(16.dp))
        SectionLabel(t("Степени сравнения"))
        FormsLine(variants(a.comp) + " — " + variants(a.sup), "forms-comp")
    }
    if (a.adverb != null) {
        Spacer(Modifier.height(16.dp))
        SectionLabel(t("Наречие"))
        val comp = a.adverbComp?.let { c -> " — " + variants(c) + " — " + variants(c.map { "нај$it" }) } ?: ""
        FormsLine(variants(a.adverb) + comp, "forms-adverb")
    }
    if (a.comp != null || a.adverb != null) TableLink("comparison", open)
}

// An aspect of an adjective: its form, an example and its name (нов  град је нов  краткая форма).
@Composable
private fun AspectLine(form: String, example: String, name: String, tag: String) {
    val p = LocalPalette.current
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(Prefs.primary(form)) }
            withStyle(SpanStyle(color = p.secondary)) { append("  " + Prefs.primary(example)) }
            withStyle(SpanStyle(color = p.secondary, fontFamily = FontFamily.Default, fontSize = 13.sp)) { append("  " + name) }
        },
        fontFamily = Serif, fontSize = 16.sp, color = p.text,
        modifier = Modifier.padding(vertical = 2.dp).testTag(tag),
    )
}

@Composable
private fun FormsLine(text: String, tag: String) {
    Text(text, fontFamily = Serif, fontSize = 16.sp, color = LocalPalette.current.text, modifier = Modifier.testTag(tag))
}

// One number of an adjective: the names of the cases of a row on a line of their own, so the forms
// below them have the width of the table; a cell spans the genders that share it, and the
// masculine accusative has its form for a thing and for a living being (нови (град), новог
// (брата)). Each row is read whole by TalkBack; a line over it, never between its names and its
// forms, keeps a row together.
@Composable
private fun AdjNumber(num: String, title: String, rows: List<Forms.AdjRow>, nouns: Pair<String, String>) {
    val p = LocalPalette.current
    SectionLabel(title)
    Column(
        Modifier
            .fillMaxWidth()
            .background(p.highlight.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (g in listOf("m", "n", "f")) {
                Text(t(GENDER_NAMES.getValue(g)), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.weight(1f).padding(horizontal = 6.dp))
            }
        }
        for (r in rows) {
            val id = r.cases.joinToString("-")
            RowLine("forms-$num-line-$id")
            Column(Modifier.testTag("forms-$num-$id").semantics(mergeDescendants = true) {}) {
                Text(r.cases.joinToString(" · ") { t(CASE_NAMES.getValue(it)) }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.secondary)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (c in r.cells) {
                        val label = c.genders.joinToString(", ") { t(GENDER_NAMES.getValue(it)) }
                        val text = buildAnnotatedString {
                            append(variants(c.forms))
                            c.living?.let { l ->
                                withStyle(SpanStyle(color = p.secondary)) { append(" (" + Prefs.primary(nouns.first) + ")") }
                                append("\n" + variants(l))
                                withStyle(SpanStyle(color = p.secondary)) { append(" (" + Prefs.primary(nouns.second) + ")") }
                            }
                        }
                        Text(
                            text, fontFamily = Serif, fontSize = 16.sp, color = p.text,
                            modifier = Modifier
                                .weight(c.genders.size.toFloat())
                                .fillMaxHeight()
                                .background(p.card, RoundedCornerShape(8.dp))
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                .semantics { contentDescription = label + ": " + text.text.replace("\n", ", ") },
                        )
                    }
                }
            }
        }
    }
}

// --- Stored tables of a pronoun and a numeral (storedScreen in web/v222/ui.js) ---

// The remarks under a stored table, by the id its entry gives; an example in the language learned
// follows each.
private val STORED_NOTES = mapOf(
    "clitics" to "Краткие формы не ставят после предлога и в начале фразы:",
    "negative" to "С предлогом отрицательное местоимение распадается:",
    "numerals" to "Падежные формы книжные; после предлога обычно говорят без них:",
    "prepositions" to "После предлога местоимение начинается с «н»:",
    "living" to "О живых винительный падеж как родительный:",
)

// The forms of a word stored whole (a Serbian pronoun or numeral, a Russian word): its sections,
// the remark under them and the topics its card would link.
@Composable
private fun StoredForms(w: Word, tb: Forms.StoredTable, open: (String) -> Unit) {
    val p = LocalPalette.current
    Text(Labels.pos(w.pos), fontSize = 14.sp, color = p.secondary)
    for (s in tb.sections) {
        Spacer(Modifier.height(16.dp))
        s.title?.let {
            SectionLabel(t(it))
            Spacer(Modifier.height(6.dp))
        }
        StoredSection(s)
    }
    tb.note?.let { n ->
        Spacer(Modifier.height(12.dp))
        Text(
            buildAnnotatedString {
                append(t(STORED_NOTES.getValue(n.id)) + " ")
                withStyle(SpanStyle(fontFamily = Serif)) { append(Prefs.primary(Prefs.marked(n.example))) }
            },
            fontSize = 15.sp, color = p.secondary, modifier = Modifier.testTag("forms-stored-note"),
        )
    }
    TopicLinks(Grammar.storedLinksFor(w), open)
}

private const val STORED_SP = 16f
private val STORED_GAP = 4.dp
private val STORED_PAD = 6.dp
private const val NBSP = "\u00a0"

// The forms of a line of a cell as they stand in it, each but the last with its "/".
private fun pieces(l: Forms.StoredLine): List<String> {
    val forms = Prefs.primary(Prefs.marked(l.text)).split(" / ")
    return forms.mapIndexed { i, f -> if (i < forms.lastIndex) "$f /" else f }
}

// A section of a stored table: with the three genders, the name of the case on a line of its own
// above its forms, as in an adjective's table; with one or two columns, its short name before
// them, the full one for TalkBack. The rows of the other sections have the name their label gives, a
// UI string or a word of the language, or none. Each row is read whole. A form longer than its cell
// makes the forms of the section smaller, as in the table of a noun.
@Composable
private fun StoredSection(s: Forms.StoredSection) {
    val p = LocalPalette.current
    val wide = s.head.size > 2
    val names = s.rows.map {
        when (s.labels) {
            "cases" -> t(CASE_SHORT.getValue(it.label))
            "ui" -> if (it.label.isEmpty()) "" else t(it.label)
            else -> it.label
        }
    }
    val label = nameColumnWidth(names, rememberTextMeasurer())
    val density = LocalDensity.current
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .background(p.highlight.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(10.dp)
            .testTag("forms-stored-${s.id}"),
    ) {
        val style = LocalTextStyle.current.merge(TextStyle(fontFamily = Serif, fontSize = STORED_SP.sp))
        val forms = s.rows.flatMap { r ->
            val row = maxWidth - (if (wide || r.label.isEmpty()) 0.dp else label) - STORED_GAP * (r.cells.size - 1)
            val columns = r.cells.sumOf { it.span }
            r.cells.flatMap { c ->
                // A row shares its width in whole pixels, so a cell may get one less.
                val room = with(density) { (row * c.span / columns - STORED_PAD * 2).toPx() } - 1
                c.lines.flatMap { l -> pieces(l) }.map { it to room }
            }
        }
        val (size, tight) = fitForms(forms, style)
        // Lines of one and a half of the letters, as the theme has them at the full size.
        val fitted = style.copy(fontSize = size.sp, lineHeight = (size * 1.5f).sp, letterSpacing = if (tight) 0.sp else style.letterSpacing)
        StoredRows(s, names, label, fitted, tight)
    }
}

@Composable
private fun StoredRows(s: Forms.StoredSection, names: List<String>, label: Dp, style: TextStyle, tight: Boolean) {
    val p = LocalPalette.current
    val wide = s.head.size > 2
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (s.head.isNotEmpty()) {
            Row {
                if (!wide) Spacer(Modifier.width(label))
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(STORED_GAP)) {
                    for (h in s.head) {
                        Text(t(h), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.weight(1f).padding(horizontal = STORED_PAD))
                    }
                }
            }
        }
        s.rows.forEachIndexed { i, r ->
            val tag = "forms-stored-${s.id}-${r.label}"
            val full = if (s.labels == "cases") t(CASE_NAMES.getValue(r.label)) else names[i]
            RowLine("$tag-line")
            if (wide) {
                Column(Modifier.testTag(tag).semantics(mergeDescendants = true) {}) {
                    if (r.label.isNotEmpty()) {
                        Text(full, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.secondary)
                        Spacer(Modifier.height(4.dp))
                    }
                    StoredCells(r, s.head, style, tight, Modifier)
                }
            } else {
                Row(Modifier.testTag(tag).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                    if (r.label.isNotEmpty()) {
                        Text(
                            names[i], fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.secondary,
                            maxLines = 1, softWrap = false,
                            modifier = Modifier.width(label).semantics { contentDescription = full },
                        )
                    }
                    StoredCells(r, s.head, style, tight, Modifier.weight(1f))
                }
            }
        }
    }
}

// The cells of a row, each as wide as the columns it spans, its lines one under another with the
// note after the forms; TalkBack hears the heads of its columns first. Two forms part only after
// their "/"; one of several words may part at its spaces only where it fits no line whole (tight).
@Composable
private fun StoredCells(r: Forms.StoredRow, head: List<String>, style: TextStyle, tight: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    Row(modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(STORED_GAP)) {
        var at = 0
        for (c in r.cells) {
            val heads = head.drop(at).take(c.span).joinToString(", ") { t(it) }
            at += c.span
            val whole = mutableListOf<IntRange>()
            val shown = buildAnnotatedString {
                c.lines.forEachIndexed { i, l ->
                    if (i > 0) append("\n")
                    pieces(l).forEachIndexed { k, f ->
                        if (k > 0) append(" ")
                        whole += length until length + f.length
                        append(if (tight) f.replace(" /", NBSP + "/") else f.replace(" ", NBSP))
                    }
                    if (l.note.isNotEmpty()) withStyle(SpanStyle(color = p.secondary)) { append(" " + Prefs.primary(l.note)) }
                }
            }
            var breaks by remember(shown) { mutableStateOf(emptyList<String>()) }
            Text(
                shown, style = style, color = p.text,
                onTextLayout = { l -> breaks = whole.filter { l.parts(it) }.map { shown.text.substring(it) } },
                modifier = Modifier
                    .weight(c.span.toFloat())
                    .fillMaxHeight()
                    .background(p.card, RoundedCornerShape(8.dp))
                    .padding(horizontal = STORED_PAD, vertical = 4.dp)
                    .clearAndSetSemantics {
                        val plain = shown.text.replace(NBSP, " ")
                        text = AnnotatedString(plain)
                        contentDescription = (if (heads.isEmpty()) "" else "$heads: ") + plain.replace("\n", ", ")
                        formBreaks = breaks
                    },
            )
        }
    }
}

private val VERB_SECTIONS = mapOf(
    "present" to "Настоящее время", "presPf" to "Настоящее время сов. вида", "neg" to "Отрицание", "perfect" to "Прошедшее время",
    "future" to "Будущее время", "conditional" to "Условное наклонение", "imperative" to "Повелительное наклонение",
    "adverb" to "Деепричастие", "aorist" to "Аорист (книжная форма)",
)

// The forms of a verb: its sections, each with the topic of the reference that explains it after
// the last section of that topic; the aorist, a bookish form, folded.
@Composable
private fun VerbForms(w: Word, v: Forms.Verb, open: (String) -> Unit) {
    val p = LocalPalette.current
    val sections = Forms.verbTableOf(v, w)
    // One column of pronouns for all the sections, as wide as the widest of them, so the forms of
    // every section start on one line.
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val pronouns = remember(sections, density) {
        val w = sections.flatMap { s -> s.rows.filterNotNull().flatMap { pronounsOf(it) } }
            .maxOfOrNull { measurer.measure(it, PRONOUN_STYLE, softWrap = false, maxLines = 1).size.width } ?: 0
        with(density) { w.toDp() }
    }
    Text(Labels.pos(w.pos) + "  " + Prefs.native(w.gram), fontSize = 14.sp, color = p.secondary)
    if (v.irregular) {
        Text(t("неправильный глагол"), fontSize = 14.sp, color = p.secondary, modifier = Modifier.padding(top = 4.dp).testTag("forms-irregular"))
    }
    sections.forEachIndexed { i, s ->
        Spacer(Modifier.height(16.dp))
        if (s.id == "aorist") {
            var shown by rememberSaveable(w.key) { mutableStateOf(false) }
            val title = t(VERB_SECTIONS.getValue(s.id))
            Text(
                title + if (shown) "  ⌄" else "  ›",
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clickable(role = Role.Button) { shown = !shown }
                    .semantics { stateDescription = if (shown) t("развёрнуто") else t("свёрнуто") }
                    .wrapContentHeight(Alignment.CenterVertically)
                    .testTag("forms-aorist-toggle"),
            )
            if (shown) VerbRows(s, pronouns)
        } else {
            SectionLabel(t(VERB_SECTIONS.getValue(s.id)))
            VerbRows(s, pronouns)
        }
        if (s.topic != sections.getOrNull(i + 1)?.topic) TableLink(s.topic, open)
    }
}

private val PRONOUN_STYLE = TextStyle(fontSize = 13.sp)
private val PRONOUN_GAP = 8.dp

// The pronouns of a row, one a line: он, она, оно stand one under the other.
private fun pronounsOf(r: Forms.VerbRow): List<String> =
    if (r.label.isEmpty()) emptyList() else Prefs.primary(r.label).split(" / ")

// One person: its pronouns in a column of their own and its forms beside them, on the line of the
// pronoun. Where the forms are one for each pronoun (је радио / радила / радило after он / она /
// оно) each stands on the line of its pronoun, the auxiliary once before the first and its room
// kept before the others; one form for three pronouns stands across their middle.
@Composable
private fun VerbCell(r: Forms.VerbRow, pronouns: Dp, modifier: Modifier) {
    val p = LocalPalette.current
    val names = pronounsOf(r)
    val text = Prefs.primary(r.text)
    val parts = text.split(" / ")
    val formStyle = TextStyle(fontFamily = Serif, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = p.text)
    @Composable
    fun name(s: String, m: Modifier = Modifier) = Text(s, style = PRONOUN_STYLE, color = p.secondary, modifier = m.width(pronouns))
    val gap = if (names.isEmpty()) 0.dp else PRONOUN_GAP
    if (names.size > 1 && parts.size == names.size && parts.drop(1).none { " " in it }) {
        val lead = if (" " in parts[0]) parts[0].substringBeforeLast(" ") + " " else ""
        Column(modifier) {
            names.forEachIndexed { i, n ->
                Row {
                    name(n, Modifier.alignByBaseline())
                    Spacer(Modifier.width(gap))
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = if (i == 0) Color.Unspecified else Color.Transparent)) { append(lead) }
                            append(parts[i].removePrefix(lead))
                        },
                        style = formStyle, modifier = Modifier.alignByBaseline(),
                    )
                }
            }
        }
    } else if (names.size > 1) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            Column { for (n in names) name(n) }
            Spacer(Modifier.width(gap))
            Text(text, style = formStyle)
        }
    } else {
        Row(modifier) {
            if (names.isNotEmpty()) name(names[0], Modifier.alignByBaseline())
            Spacer(Modifier.width(gap))
            Text(text, style = formStyle, modifier = Modifier.alignByBaseline())
        }
    }
}

// The rows of a section: a grid pairs a person of the singular with the same of the plural (ја
// радим | ми радимо), a list has a row a person; a row the verb has no person in is left out. Each
// row is read whole by TalkBack, a line between the rows, and the note under them follows.
@Composable
private fun VerbRows(s: Forms.VerbSection, pronouns: Dp) {
    val p = LocalPalette.current
    val pairs = if (s.grid) (0..2).map { listOf(s.rows[it], s.rows[it + 3]) } else s.rows.map { listOf(it) }
    Column(
        Modifier
            .fillMaxWidth()
            .background(p.highlight.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("forms-${s.id}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        var first = true
        pairs.forEachIndexed { i, pair ->
            if (pair.all { it == null }) return@forEachIndexed
            if (!first) RowLine("forms-${s.id}-line-$i")
            first = false
            Row(Modifier.testTag("forms-${s.id}-$i").semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (r in pair) {
                    if (r != null) VerbCell(r, pronouns, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    s.note?.let {
        Text(Prefs.primary(it), fontFamily = Serif, fontSize = 15.sp, color = p.secondary, modifier = Modifier.padding(top = 6.dp).testTag("forms-${s.id}-note"))
    }
}

// What makes an irregular word irregular: its special cell, as ": мн. ч. браћа".
private fun special(forms: Forms.Paradigm): String {
    val (c, num) = forms.special?.split(".") ?: return ""
    val row = (if (num == "sg") forms.sg else forms.pl)!!
    val label = if (c == "nom" && num == "pl") t("мн. ч.") else t(CASE_NAMES.getValue(c)) + if (num == "pl") " " + t("мн. ч.") else ""
    return ": " + label + " " + Prefs.primary(row.getValue(c).joinToString(" / "))
}

// The table names a case short; a tap on the name opens its full name, its question in Serbian
// and in the user's language and the article on the cases. A screen reader hears the full name.
private val CASE_SHORT = mapOf(
    "nom" to "им.", "gen" to "род.", "dat" to "дат.", "acc" to "вин.", "voc" to "зв.", "ins" to "твор.", "loc" to "местн.",
    "prep" to "предл.",
)
private val CASE_TITLES = mapOf(
    "nom" to "Именительный падеж", "gen" to "Родительный падеж", "dat" to "Дательный падеж", "acc" to "Винительный падеж",
    "voc" to "Звательный падеж", "ins" to "Творительный падеж", "loc" to "Местный падеж",
)

// The question of the table in Russian, which ui.json gives in the other languages; the vocative
// asks none and says what it is for.
private val CASE_QUESTIONS = mapOf(
    "ко? шта?" to "кто? что?", "кога? чега?" to "кого? чего?", "коме? чему?" to "кому? чему?",
    "кога? шта?" to "кого? что?", "чиме?" to "чем?", "с ким?" to "с кем?", "о коме? о чему?" to "о ком? о чём?",
)
private const val CASE_TOPIC = "cases"

private val CASE_COLUMN = 56.dp
private val CELL_PAD = 5.dp
private val CASE_STYLE = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline)
private const val FORM_SP = 17f
private const val FORM_MIN_SP = 12f

// The yellow of the row of the case open: the colour of «не уверен» mixed into the card, so that
// the words keep their contrast in a dark theme too.
@Composable
private fun caseLit() = lerp(LocalPalette.current.card, MarkUnsure, 0.3f)

// The line between the rows of a table: the secondary text faint over whatever is under it, so it
// reads alike on the tint of the table in the light themes, the dark ones and the winter ones; the
// divider of the theme hardly shows on that tint.
@Composable
private fun rowLine() = LocalPalette.current.secondary.copy(alpha = 0.18f)

@Composable
private fun RowLine(tag: String) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(rowLine()).testTag(tag))
}

// The questions line of a case: the Serbian one, then the user's, once where they are the same
// (a Serbian interface).
fun caseQuestions(q: String): String {
    if (q.isEmpty()) return t("обращение")
    val own = CASE_QUESTIONS[q]?.let { t(it) }
    return if (own == null || own == q) Prefs.primary(q) else Prefs.primary(q) + " — " + own
}

// The width of the column of the names of the rows: that of the widest, at least CASE_COLUMN; the
// names grow with the font of the system, a column in dp does not.
@Composable
private fun nameColumnWidth(names: List<String>, measurer: TextMeasurer): Dp {
    val density = LocalDensity.current
    return remember(names, density) {
        val w = names.maxOfOrNull { measurer.measure(it, CASE_STYLE, softWrap = false, maxLines = 1).size.width } ?: 0
        maxOf(CASE_COLUMN, with(density) { w.toDp() } + CELL_PAD * 2 + 1.dp)
    }
}

// The size in sp at which each of the forms fits its room, in pixels: the one of the style, or less
// where one is too wide, down to FORM_MIN_SP. The letter spacing does not shrink with the font, so
// the size the widths suggest is checked, and lowered further where a form still does not fit.
// True beside it: one is too wide even at FORM_MIN_SP, and the forms drop that spacing before it
// breaks: the longest nouns need it on an ordinary phone with the wider letters of Android 9.
@Composable
private fun fitForms(forms: List<Pair<String, Float>>, style: TextStyle): Pair<Float, Boolean> {
    val measurer = rememberTextMeasurer()
    return remember(forms, style, LocalDensity.current) {
        // The width of the form that fills its room the most, as a part of that room.
        fun fill(sp: Float) = forms.maxOfOrNull { (form, room) ->
            measurer.measure(form, style.copy(fontSize = sp.sp), softWrap = false, maxLines = 1).size.width / maxOf(room, 1f)
        } ?: 0f
        val full = style.fontSize.value
        val f = fill(full)
        var s = if (f <= 1) full else maxOf(FORM_MIN_SP, kotlin.math.floor(full / f * 2) / 2)
        while (s > FORM_MIN_SP && fill(s) > 1) s -= 0.5f
        s to (fill(s) > 1)
    }
}

// The cases in both numbers. The noun stands out on a line of its own, each of its variants
// unbroken: a form longer than its column, such as градовима on a small phone, makes the forms of
// the table smaller, all alike, down to FORM_MIN_SP; one too long even then breaks where it must.
// The word before it and нов, small above it, show the case and the agreement.
@Composable
private fun FormsTable(key: String, forms: Forms.Paradigm, open: (String) -> Unit) {
    val p = LocalPalette.current
    val rows = Forms.tableOf(forms)
    var shown by rememberSaveable(key) { mutableStateOf<String?>(null) }
    BackHandler(enabled = shown != null) { shown = null }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .background(p.highlight.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(vertical = 8.dp, horizontal = 6.dp),
    ) {
        val numbers = listOfNotNull(forms.sg, forms.pl).size
        val caseColumn = nameColumnWidth(rows.map { t(CASE_SHORT.getValue(it.case)) }, measurer)
        val room = with(density) { ((maxWidth - caseColumn) / numbers - CELL_PAD * 2).toPx() }
        // Measured as Text draws it: over the style of the theme, whose letter spacing widens a form.
        val style = LocalTextStyle.current.merge(TextStyle(fontFamily = Serif, fontSize = FORM_SP.sp, fontWeight = FontWeight.SemiBold))
        val variants = rows.flatMap { listOfNotNull(it.sg, it.pl) }.flatMap { Prefs.primary(it.noun).split(" / ") }
        val (size, tight) = fitForms(variants.map { it to room }, style)
        val cuts = remember(style, size, density) { hintCuts(measurer, style, size, density) }
        Column(Modifier.testTag("forms-table")) {
            Row(Modifier.padding(start = caseColumn, bottom = 6.dp)) {
                val plural = if (forms.pluralCollective) t("мн. ч.") + " (" + t("собир.") + ")" else t("мн. ч.")
                if (forms.sg != null) Text(t("ед. ч."), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.weight(1f).padding(horizontal = CELL_PAD))
                if (forms.pl != null) Text(plural, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.weight(1f).padding(horizontal = CELL_PAD))
            }
            // A line over each row, the first one under the names of the numbers, so the eye
            // follows a case across.
            for ((i, r) in rows.withIndex()) {
                val on = shown == r.case
                RowLine("forms-line-" + r.case)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (on) caseLit() else Color.Transparent)
                        .testTag("forms-" + r.case)
                        .semantics(mergeDescendants = true) { if (on) selected = true },
                    verticalAlignment = Alignment.Bottom,
                ) {
                    CaseName(r, on, caseColumn, first = i == 0, toggle = { shown = if (shown == r.case) null else r.case }, close = { shown = null }, open = open)
                    if (forms.sg != null) Phrase(r.sg, size, tight, cuts, Modifier.weight(1f))
                    if (forms.pl != null) Phrase(r.pl, size, tight, cuts, Modifier.weight(1f))
                }
            }
        }
    }
}

// The short name of a case, the full one for a screen reader, and its popup when open: under the
// name, or over it where the screen ends; a tap outside it or Back closes it.
@Composable
private fun CaseName(r: Forms.TableRow, on: Boolean, width: Dp, first: Boolean, toggle: () -> Unit, close: () -> Unit, open: (String) -> Unit) {
    val p = LocalPalette.current
    val full = t(CASE_NAMES.getValue(r.case))
    Box(
        Modifier
            .width(width)
            .heightIn(min = 44.dp)
            .then(if (first) Modifier.tourAnchor("forms.case") else Modifier)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = toggle)
            .semantics { contentDescription = full }
            .testTag("forms-case-" + r.case)
            .padding(horizontal = CELL_PAD, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(t(CASE_SHORT.getValue(r.case)), color = p.secondary, style = CASE_STYLE, maxLines = 1, softWrap = false)
        if (on) Popup(popupPositionProvider = BelowOrAbove, onDismissRequest = close, properties = PopupProperties(focusable = true)) {
            CasePopup(r, close, open)
        }
    }
}

@Composable
private fun CasePopup(r: Forms.TableRow, close: () -> Unit, open: (String) -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier
            .widthIn(max = 280.dp)
            .shadow(10.dp, RoundedCornerShape(12.dp))
            .background(p.card, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("forms-popup"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(t(CASE_TITLES.getValue(r.case)), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.text, modifier = Modifier.semantics { heading() })
        Text(caseQuestions(r.question), fontSize = 14.sp, color = p.secondary)
        if (LocalShown.current.topic(CASE_TOPIC) != null) {
            Spacer(Modifier.height(6.dp))
            TopicChip(CASE_TOPIC, { close(); open(it) })
        }
    }
}

// Under the anchor, from its left edge, kept on the screen; over it where there is no room below.
private object BelowOrAbove : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.left.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val below = anchorBounds.bottom
        val y = if (below + popupContentSize.height <= windowSize.height) below else maxOf(0, anchorBounds.top - popupContentSize.height)
        return IntOffset(x, y)
    }
}

// Whether the characters of a range stand on more than one line.
private fun TextLayoutResult.parts(r: IntRange) = getLineForOffset(r.first) != getLineForOffset(r.last)

// The variants of a form that do not fit their line, for the tests: none but on the smallest
// screens with the longest words.
val FormBreaks = SemanticsPropertyKey<List<String>>("FormBreaks")
var SemanticsPropertyReceiver.formBreaks by FormBreaks

// What the tests get of a phrase: from the baseline of the hint words to that of the form, over
// the size of the form; null without hint words.
val HintGap = SemanticsPropertyKey<Float?>("HintGap")
var SemanticsPropertyReceiver.hintGap by HintGap

// The hint words and the form in Literata's own lines, which are far taller than its letters:
// left so, the hint words stand a good way above their form. A line height below the font's own
// changes nothing in Compose, trimmed or not, so the lines are cut instead, the hint words' under
// their baseline and the form's over it, to what lines of 1.1 and 1.2 of their sizes would leave,
// each shared above and below the baseline as the font shares its height. The letters stay whole:
// a cut only lets the next line come closer.
private val HINT_STYLE = TextStyle(fontFamily = Serif, fontSize = 12.sp, lineHeight = TextUnit.Unspecified)

private fun hintCuts(measurer: TextMeasurer, form: TextStyle, size: Float, density: Density): Pair<Int, Int> {
    val h = measurer.measure("Ај", HINT_STYLE, maxLines = 1)
    val f = measurer.measure("Ај", form.copy(fontSize = size.sp, lineHeight = TextUnit.Unspecified), maxLines = 1)
    val (hLine, fLine) = with(density) { (12.sp * 1.1f).toPx() to (size.sp * 1.2f).toPx() }
    val under = h.size.height - h.lastBaseline
    return maxOf(0f, under - hLine * under / h.size.height).roundToInt() to maxOf(0f, f.firstBaseline - fLine * f.firstBaseline / f.size.height).roundToInt()
}

// Lays the content out `top` pixels higher and `bottom` pixels shorter than it is.
private fun Modifier.cut(top: Int = 0, bottom: Int = 0) = layout { m, c ->
    val p = m.measure(c)
    layout(p.width, maxOf(0, p.height - top - bottom)) { p.place(0, -top) }
}

// The hint words small above, the noun under them, as one phrase for a screen reader and the
// tests: без нове куће.
@Composable
private fun Phrase(x: Forms.Phrase?, size: Float, tight: Boolean, cuts: Pair<Int, Int>, modifier: Modifier) {
    val p = LocalPalette.current
    val ctx = if (x == null) "" else listOf(x.before, x.adj).filter { it.isNotEmpty() }.joinToString(" ") { Prefs.primary(it) }
    val noun = if (x == null) "" else Prefs.primary(x.noun)
    var breaks by remember(noun) { mutableStateOf(emptyList<String>()) }
    // Where in the phrase the hint words and the form are, and their baselines, for the tests.
    var hintTop by remember { mutableStateOf<Float?>(null) }
    var hintBase by remember(ctx) { mutableStateOf<Float?>(null) }
    var formTop by remember { mutableStateOf<Float?>(null) }
    var formBase by remember(noun) { mutableStateOf<Float?>(null) }
    val px = with(LocalDensity.current) { size.sp.toPx() }
    Column(
        modifier
            .padding(horizontal = CELL_PAD, vertical = 6.dp)
            .clearAndSetSemantics {
                if (x != null) text = AnnotatedString(listOf(ctx, noun).filter { it.isNotEmpty() }.joinToString(" "))
                formBreaks = breaks
                val h = hintTop?.let { t -> hintBase?.let { t + it } }
                val f = formTop?.let { t -> formBase?.let { t + it } }
                hintGap = if (ctx.isEmpty() || h == null || f == null) null else (f - h) / px
            },
    ) {
        if (ctx.isNotEmpty()) {
            Text(
                ctx, color = p.secondary, style = LocalTextStyle.current.merge(HINT_STYLE).copy(lineHeight = TextUnit.Unspecified),
                onTextLayout = { l -> hintBase = l.getLineBaseline(l.lineCount - 1) },
                modifier = Modifier.cut(bottom = cuts.first).onGloballyPositioned { hintTop = it.positionInParent().y },
            )
        }
        if (noun.isNotEmpty()) {
            Text(
                noun, fontFamily = Serif, fontSize = size.sp, fontWeight = FontWeight.SemiBold, color = p.text,
                letterSpacing = if (tight) 0.sp else TextUnit.Unspecified,
                style = LocalTextStyle.current.copy(lineHeight = TextUnit.Unspecified),
                modifier = Modifier.cut(top = if (ctx.isEmpty()) 0 else cuts.second).onGloballyPositioned { formTop = it.positionInParent().y },
                onTextLayout = { l ->
                    formBase = l.getLineBaseline(0)
                    var at = 0
                    breaks = noun.split(" / ").filter { v ->
                        val split = l.parts(at until at + v.length)
                        at += v.length + 3
                        split
                    }
                },
            )
        }
    }
}

@Composable
private fun CountRow(n: String, form: String) {
    val p = LocalPalette.current
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(n, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.widthIn(min = 44.dp).padding(end = 8.dp))
        Text(Prefs.primary(form), fontFamily = Serif, fontSize = 16.sp, color = p.text)
    }
}
