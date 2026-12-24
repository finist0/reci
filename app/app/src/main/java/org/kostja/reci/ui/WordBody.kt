package org.kostja.reci.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.kostja.reci.R
import org.kostja.reci.data.Accents
import org.kostja.reci.data.AnkiMarkup
import org.kostja.reci.data.ImportedIndex
import org.kostja.reci.data.Decks
import org.kostja.reci.data.FontSize
import org.kostja.reci.data.Tours
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Labels
import org.kostja.reci.data.LemmaCache
import org.kostja.reci.data.Lemmas
import org.kostja.reci.data.markedParts
import org.kostja.reci.data.OtherDecks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.plainExample
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Speaker
import org.kostja.reci.data.Word
import org.kostja.reci.data.spokenHeadword
import org.kostja.reci.data.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// "[x]" marks the headword inside an example sentence.
fun highlighted(text: String, color: Color): AnnotatedString = buildAnnotatedString {
    for ((part, marked) in markedParts(text)) {
        if (marked) withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)) { append(part) } else append(part)
    }
}

fun plain(text: String) = Accents.strip(plainExample(text))

// The text of a card, in the size the settings ask for (CardTextScale): wherever a card is shown,
// on the card screen, on the lock card and on a card opened from the search, a link or the
// reference.
@Composable
fun WordBody(
    w: Word,
    slide: Boolean,
    onGrammar: ((String) -> Unit)? = null,
    // The Serbian side is hidden until onReveal, so the user can recall it from the translation.
    hideWord: Boolean = false,
    onReveal: () -> Unit = {},
    // Off on the lock screen card: a dialog over the keyguard would lead into the locked app. The
    // notes on the examples are off there with it.
    explainMarks: Boolean = true,
    // The field that asks for the hidden word, in place of the button that shows it.
    typing: (@Composable () -> Unit)? = null,
) {
    CompositionLocalProvider(LocalExampleNotes provides explainMarks) {
        CardTextScale { WordText(w, slide, onGrammar, hideWord, onReveal, explainMarks, typing) }
    }
}

// The speaker under the headword, which says it; it grows with the text beside it.
@Composable
private fun WordSpeaker(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val k = LocalCardScale.current
    Box(
        modifier
            .size(38.dp * k)
            .clip(CircleShape)
            .background(p.highlight)
            .clickable(onClick = onClick)
            .testTag("word-speaker"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_volume), t("Произнести"), tint = p.accent, modifier = Modifier.size(20.dp * k))
    }
}

// An imported card has the speaker only where a voice of the device speaks the language of its
// deck (Speaker.onDevice), which the engine tells once bound.
@Composable
private fun ImportedSpeaker(w: Word) {
    LaunchedEffect(Unit) { Speaker.connect() }
    if (spokenHeadword(w.cyr).isEmpty() || Speaker.onDevice(w.importedLearned!!) == null) return
    WordSpeaker(Modifier.padding(top = 10.dp)) { Speaker.speakImported(w) }
}

@Composable
private fun WordText(
    w: Word,
    slide: Boolean,
    onGrammar: ((String) -> Unit)?,
    hideWord: Boolean,
    onReveal: () -> Unit,
    explainMarks: Boolean,
    typing: (@Composable () -> Unit)?,
) {
    if (w.imported) {
        var covered by rememberSaveable(w.key, slide) { mutableStateOf(slide) }
        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides LocalPalette.current.text) {
            Column {
                if (hideWord && typing != null) typing()
                else if (hideWord) Text(t("Показать слово"), Modifier.clickable(onClick = onReveal))
                else Unscaled {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val words = remember(w.cyr) { w.cyr.trim().split(Regex("\\s+")) }
                        val phrase = w.cyr.trimEnd().endsWith("?") || words.size >= 6
                        val size = if (phrase) (Prefs.wordSize * FontSize.PHRASE).toInt() else Prefs.wordSize
                        val measure = rememberTextMeasurer()
                        val style = TextStyle(fontFamily=Serif,fontWeight=FontWeight.SemiBold,fontSize=size.sp)
                        val widest = remember(w.cyr,size,measure) {
                            words.maxOf { measure.measure(it,style,softWrap=false,maxLines=1).size.width }
                        }
                        val span = measure.measure(w.cyr,style,softWrap=false,maxLines=1).size.width / 3f
                        val fit = FontSize.head(size.toFloat(),maxOf(widest.toFloat(),span),constraints.maxWidth.toFloat())
                        Text(w.cyr,style=style.copy(fontSize=fit.sp,lineHeight=(fit * 1.35f).sp),modifier=Modifier.testTag("headword"))
                    }
                }
                if (!hideWord) ImportedSpeaker(w)
                if (covered && !hideWord) Text(t("Показать перевод"), Modifier.clickable { covered = false })
                else Column(Modifier.padding(top=16.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    w.senses.forEachIndexed { index,sense ->
                        if (sense.label.isNotEmpty()) SectionLabel(sense.label)
                        // While the word is hidden its links open nothing, as on the cards of the app.
                        Meaning(if (w.senses.size > 1) index+1 else 0,sense.text,onGrammar=onGrammar.takeIf { !hideWord },imported=w)
                        // The note of a dictionary entry stays hidden with the word.
                        if (!hideWord && sense.note.isNotEmpty()) ImportedText(w,sense.note,onGrammar,14.sp,modifier=Modifier.padding(start=32.dp),color=LocalPalette.current.secondary)
                    }
                }
                if (!hideWord && !covered) {
                    Details(w,onGrammar,null)
                }
            }
        }
        return
    }
    val sh = LocalShown.current
    // Words of the language learned open their cards; not on the lock card, which has no way in.
    val links = wordLinks(w, onGrammar != null)
    if (w.pos == "compare" || w.pos == "note") {
        ArticleBody(w, onGrammar, links)
        return
    }
    val p = LocalPalette.current
    // Saveable: a visit to a topic or another card must not cover the translation again. The key
    // names both, as a state restored on the way back would otherwise outlive a change of the mode.
    var covered by rememberSaveable(w.key, slide, key = "covered:${w.key}:$slide") { mutableStateOf(slide) }
    // Phrases are several words long and would wrap badly at the headword size.
    val size = if (w.pos == "phrase") (Prefs.wordSize * FontSize.PHRASE).toInt() else Prefs.wordSize

    if (hideWord) {
        RecallBody(w, onReveal, typing)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        sh.secondary(w.cyr)?.let {
            Text(it, fontSize = 15.sp.card(), color = p.secondary, modifier = Modifier.padding(end = 40.dp))
        }
        // With full accentuation the marks need a key: a tap on the word opens the article on them,
        // or a short key in the decks without the reference.
        var legend by remember { mutableStateOf(false) }
        val withLegend = explainMarks && onGrammar != null && sh.deck.target == "sr" && Prefs.accentMode == 0 && Prefs.accentKey && w.acc.isNotEmpty()
        val toArticle = onGrammar?.takeIf { sh.topic("stress") != null }
        // The headword is in the size of the setting itself, whatever the rest of the card; smaller
        // where its widest word would not fit its line (FontSize.head), rather than broken inside.
        Unscaled {
            BoxWithConstraints(Modifier.padding(end = 40.dp)) {
                val head = sh.headword(w)
                val measurer = rememberTextMeasurer()
                val room = constraints.maxWidth
                // As the Text below draws it: over the style it inherits.
                val base = LocalTextStyle.current
                val widest = remember(head, size, measurer, base) {
                    val style = base.merge(TextStyle(fontFamily = Serif, fontSize = size.sp, fontWeight = FontWeight.SemiBold))
                    val words = head.split(Regex("\\s+"))
                    val longest = words.maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }
                    val phrase = measurer.measure(head, style, softWrap = false, maxLines = 1).size.width
                    maxOf(longest, phrase / 3)
                }
                val fit = FontSize.head(size.toFloat(), widest.toFloat(), if (constraints.hasBoundedWidth) room.toFloat() else 0f)
                Text(
                    found(head, if (w.pos == "note") sh.deck.native else sh.deck.target, head = true) { sh.headword(w, true) },
                    fontFamily = Serif,
                    fontSize = fit.sp,
                    lineHeight = (fit * 1.35f).sp,
                    fontWeight = FontWeight.SemiBold,
                    color = p.word,
                    modifier = Modifier.testTag("headword").tourAnchor("card.headword")
                        .then(if (withLegend) Modifier.clickable { if (toArticle != null) toArticle("stress") else legend = true } else Modifier),
                )
            }
            if (legend) AccentLegend { legend = false }
        }
        Spacer(Modifier.height(10.dp))
        // The speaker keeps to the top of the grammar beside it, right under the word: with a large
        // font the grammar and the forms take several lines, and in their middle it was far from
        // the word it says.
        // The speaker grows with the text beside it.
        Row(verticalAlignment = Alignment.Top) {
            WordSpeaker { sh.speak(w.cyr) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.testTag("word-grammar")) {
                Grammar(w, onGrammar)
                if (w.forms.isNotBlank()) {
                    Text(sh.primary(Prefs.marked(Accents.withForms(w.forms, w.formsAcc))), fontSize = 14.sp.card(), color = p.secondary, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        if (onGrammar != null) GrammarLinks(w, onGrammar)

        Spacer(Modifier.height(18.dp))
        Box(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                w.meanings.forEachIndexed { i, m -> Meaning(i + 1, m, links, onGrammar) }
            }
            if (covered) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.highlight)
                        .clickable { covered = false },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(t("Показать перевод"), fontSize = 15.sp.card(), fontWeight = FontWeight.SemiBold, color = p.accent)
                }
            }
        }
        Details(w, onGrammar, links)
    }
}

// A meaning, in the user's language: its words open cards of the deck of that language, as those
// of a note do (LinkedText); none on the side that hides the word.
@Composable
private fun Meaning(n: Int, text: String, links: Map<String, List<String>>? = null, onGrammar: ((String) -> Unit)? = null, imported: Word? = null) {
    val p = LocalPalette.current
    // The circle is sized in sp so it grows with the system font and the card text and stays
    // centred on the first line.
    val circle = with(LocalDensity.current) { 22.sp.card().toDp() }
    val top = with(LocalDensity.current) { 1.5.sp.card().toDp() }
    Row(verticalAlignment = Alignment.Top) {
        if (n > 0) Box(
            Modifier
                .padding(top = top)
                .size(circle)
                .clip(CircleShape)
                .background(p.highlight),
            contentAlignment = Alignment.Center,
        ) {
            // The theme's taller line would push the digit below the centre of the circle.
            Text("$n", fontSize = 12.sp.card(), lineHeight = 12.sp.card(), fontWeight = FontWeight.Bold, color = p.accent)
        }
        if (n > 0) Spacer(Modifier.width(12.dp))
        if (imported != null) ImportedText(imported, text, onGrammar, 19.sp, 25.sp, p.meaning)
        else LinkedText(text, false, links, onGrammar, fontSize = 19.sp, lineHeight = 25.sp, color = p.meaning)
    }
}

// The name of the way from a card to its table of forms, by the part of speech.
private val FORMS_LINK = mapOf("noun" to "склонение", "adj" to "формы", "verb" to "спряжение", "pron" to "склонение", "num" to "склонение")

// The line wraps, so a verb's aspect chip and the way to its forms fit a narrow screen or a large
// font.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Grammar(w: Word, onGrammar: ((String) -> Unit)?) {
    val sh = LocalShown.current
    val p = LocalPalette.current
    FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
        Text(Labels.pos(w.pos), fontSize = 14.sp.card(), color = p.secondary)
        GramMark(w)
        val link = sh.inlineLinkFor(w)
        if (onGrammar != null && link != null) {
            Spacer(Modifier.width(8.dp))
            TopicChip(link, onGrammar, anchor = "card.topic")
        }
        // The way to the table of forms of a word: a button with a touch target of 48dp, as small as
        // the chip looks. The tour points at it on a noun only, as its tip names the declension,
        // the same as on the web and the iPhone. The row puts it on a line of its own whole; only
        // where even that line is too narrow, at the largest sizes, does its text wrap, not get cut.
        if (onGrammar != null && sh.hasTable(w)) {
            Spacer(Modifier.width(8.dp))
            Text(
                t(FORMS_LINK.getValue(w.pos)) + " ›",
                fontSize = 12.sp.card(),
                color = p.accent,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .then(if (w.pos == "noun") Modifier.tourAnchor("card.forms") else Modifier)
                    .clip(RoundedCornerShape(50))
                    .border(1.dp, p.accent.copy(alpha = 0.35f), RoundedCornerShape(50))
                    .clickable(role = Role.Button) { onGrammar("forms:" + w.key) }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("forms-link"),
            )
        }
    }
}

@Composable
private fun GramMark(w: Word) {
    val sh = LocalShown.current
    val p = LocalPalette.current
    if (w.gram.isBlank()) return
    Spacer(Modifier.width(8.dp))
    // The gender of the translation is a hint for those who read the translations only.
    val hint = Labels.genderHint(w, sh.deck)
    if (hint == null) {
        Text(
            sh.native(w.gram),
            fontSize = 14.sp.card(),
            fontWeight = FontWeight.SemiBold,
            color = if (w.pos == "noun") p.word else p.secondary,
        )
    } else {
        val strong = w.ruNoun.isNotBlank()
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(sh.native(w.gram)) }
                append(hint)
            },
            fontSize = 13.sp.card(),
            color = if (strong) Color.White else MarkDontKnow,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MarkDontKnow.copy(alpha = if (strong) 1f else 0.12f))
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun AccentLegend(onDismiss: () -> Unit) {
    val p = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.dialogFrame(),
        title = { Text(t("Знаки ударения")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((mark, name) in Accents.legend) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(mark, fontFamily = Serif, fontSize = 22.sp, color = p.word, modifier = Modifier.width(36.dp))
                        Text(t(name), fontSize = 16.sp, color = p.text)
                    }
                }
            }
        },
        confirmButton = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.buttonFill, contentColor = p.buttonLabel),
                ) { Text(t("Понятно")) }
            }
        },
    )
}

// A link to a topic of the grammar reference. Its callers offer only the topics the reference has,
// but on a switch to another deck the card on screen may be drawn once more with the new deck's
// reference, which may lack the topic.
@Composable
fun TopicChip(id: String, onGrammar: (String) -> Unit, anchor: String? = null) {
    val sh = LocalShown.current
    val p = LocalPalette.current
    val topic = sh.topic(id) ?: return
    Text(
        "§ " + Grammar.shownTitle(topic),
        fontSize = 12.sp.card(),
        color = p.accent,
        modifier = Modifier
            .then(if (anchor != null) Modifier.tourAnchor(anchor) else Modifier)
            .clip(RoundedCornerShape(50))
            .border(1.dp, p.accent.copy(alpha = 0.35f), RoundedCornerShape(50))
            .clickable { onGrammar(id) }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GrammarLinks(w: Word, onGrammar: (String) -> Unit) {
    val sh = LocalShown.current
    val p = LocalPalette.current
    val links = sh.linksFor(w)
    val compares = sh.comparesFor(w)
    if (links.isEmpty() && compares.isEmpty()) return
    FlowRow(
        Modifier.padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for ((i, c) in compares.withIndex()) {
            Text(
                "≈ " + sh.native(c.meanings.firstOrNull().orEmpty()).ifBlank { sh.primary(c.cyr) },
                fontSize = 12.sp.card(),
                color = p.accent,
                modifier = Modifier
                    .then(if (i == 0) Modifier.tourAnchor("card.compare") else Modifier)
                    .clip(RoundedCornerShape(50))
                    .background(p.highlight)
                    .clickable { onGrammar(c.key) }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        // The first chip of a topic is the target of the tour, unless the line above has one.
        val chipAbove = sh.inlineLinkFor(w) != null
        for ((i, id) in links.withIndex()) TopicChip(id, onGrammar, anchor = if (i == 0 && !chipAbove) "card.topic" else null)
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        fontSize = 11.sp.card(),
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp.card(),
        color = LocalPalette.current.accent,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

// The card a Serbian word a card mentions opens; a word's own card is no link from itself. Both
// the look of the word and its tap go by it.
private fun cardOf(sh: Shown, word: String, self: String = "") = sh.wordByCyr(word)?.takeIf { it.key != self }

// What a tap on a word a card mentions does, for a screen reader: a word without a card of its own
// says itself aloud.
private fun tapLabel(sh: Shown, word: String, self: String = "") = if (cardOf(sh, word, self) == null) t("Произнести") else null

// A Serbian word a card mentions, with what follows it on its row. A word with a card of its own
// reads as a link, in the link colour with a "›", and a tap opens that card; any other only says
// itself aloud, and a speaker says so. The speaker is an icon beside the text, not a character in
// it: a selection of the text never takes it in, nor copies a label of it. The word and its speaker
// keep together, and the rest of the row (after) follows them, on the next line if it does not
// fit. A row with more after its word is no button as a whole: only the word and its speaker are.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MentionedWord(
    word: String,
    acc: String,
    self: String,
    fontSize: TextUnit,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    fontFamily: FontFamily? = null,
    after: (@Composable () -> Unit)? = null,
) {
    val sh = LocalShown.current
    val p = LocalPalette.current
    val linked = cardOf(sh, word, self) != null
    val size = fontSize.card()
    val tap = if (onClick != null) Modifier.clickable(onClickLabel = tapLabel(sh, word, self), onClick = onClick) else Modifier
    FlowRow((if (after == null) modifier.then(tap) else modifier).padding(contentPadding)) {
        Row(if (after == null) Modifier else tap) {
            Text(
                found(sh.linked(word, acc) + if (linked) " ›" else "", sh.deck.target),
                fontFamily = fontFamily,
                fontSize = size,
                fontWeight = FontWeight.SemiBold,
                color = if (linked) p.link else p.word,
                modifier = Modifier.weight(1f, fill = false).alignBy(LastBaseline),
            )
            if (!linked) {
                Icon(
                    painterResource(R.drawable.ic_volume),
                    null,
                    tint = p.secondary,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(with(LocalDensity.current) { size.toDp() })
                        .alignBy { it.measuredHeight * 9 / 10 }
                        .testTag("speaker"),
                )
            }
        }
        after?.invoke()
    }
}

// The translation after a word on its row, set off by a dash: a text of the user's language,
// whose words open cards as those of a note do (LinkedText). A tap on it never opens the word.
@Composable
private fun Gloss(tr: String, links: Map<String, List<String>>?, onGrammar: ((String) -> Unit)?) {
    val dash = buildAnnotatedString { withStyle(SpanStyle(color = LocalPalette.current.faint)) { append("  —  ") } }
    LinkedText(tr, false, links, onGrammar, fontSize = 15.sp, lead = dash)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Details(w: Word, onGrammar: ((String) -> Unit)?, links: Map<String, List<String>>?) {
    val sh = LocalShown.current
    // "w:" marks a word key for the same navigation callback that opens grammar topics.
    val open = { sr: String ->
        val target = cardOf(sh, sr, w.key)
        if (target != null && onGrammar != null) onGrammar("w:" + target.key) else sh.speak(sr)
    }
    val p = LocalPalette.current
    // The word the tour points at: one that opens another card.
    val d = sh.deck
    val tourWord = if (touring() && links != null) {
        remember(w.key, links) { Tours.wordToOpen(w.examples.map { it.text }, d.target, d.native, links) }
    } else {
        null
    }
    if (touring() && onGrammar != null && !w.imported && w.examples.isNotEmpty()) {
        val busy = links == null
        DisposableEffect(busy) {
            if (busy) TourAnchors.pending["card.word"] = Unit
            onDispose { TourAnchors.pending.remove("card.word") }
        }
    }
    if (w.examples.isNotEmpty()) {
        HorizontalDivider(Modifier.padding(vertical = 20.dp), color = p.divider)
        SectionLabel(t("Примеры"))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for ((i, e) in w.examples.withIndex()) {
                val note = rememberExampleNote(w, e)
                Row {
                    if (!w.imported) {
                        ExampleSpeaker(e.text)
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        // The headword in it is this card's own: no link. The words of a phrase
                        // are its parts, and open their cards.
                        if (w.imported) ImportedText(w,e.text,onGrammar,17.sp,24.sp,fontFamily=Serif,example=true) else LinkedText(
                            e.text, true, links, onGrammar, heads = w.pos == "phrase", fontFamily = Serif, fontSize = 17.sp, lineHeight = 24.sp,
                            anchor = tourWord?.takeIf { it.first == i }?.second,
                        )
                        if (w.imported) Text(e.tr,fontSize=14.sp.card(),lineHeight=19.sp.card(),color=p.secondary) else LinkedText(e.tr, false, links, onGrammar, fontSize = 14.sp, lineHeight = 19.sp, color = p.secondary)
                        if (note != null) ExampleNoteText(w, note, onGrammar)
                    }
                    if (note != null) ExampleNoteButton(note)
                }
            }
        }
    }

    if (w.syn.isNotEmpty() || w.ant.isNotEmpty()) {
        HorizontalDivider(Modifier.padding(vertical = 20.dp), color = p.divider)
        if (w.syn.isNotEmpty()) {
            SectionLabel(t("Синонимы"))
            Chips(w.syn, w.synAcc, p.panel, w.key, open)
        }
        if (w.syn.isNotEmpty() && w.ant.isNotEmpty()) Spacer(Modifier.height(14.dp))
        if (w.ant.isNotEmpty()) {
            SectionLabel(t("Антонимы"))
            Chips(w.ant, w.antAcc, p.highlight, w.key, open)
        }
    }

    if (w.related.isNotEmpty()) {
        HorizontalDivider(Modifier.padding(vertical = 20.dp), color = p.divider)
        SectionLabel(t("Ещё по теме"))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (r in w.related) {
                MentionedWord(r.word, r.acc, w.key, 15.sp, { open(r.word) }) { Gloss(r.tr, links, onGrammar) }
            }
        }
    }

    if (w.note.isNotBlank() || w.tips.isNotEmpty()) {
        Spacer(Modifier.height(20.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.panel)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(t("Полезно знать"), fontSize = 12.sp.card(), fontWeight = FontWeight.Bold, color = p.secondary)
            for (t in listOfNotNull(w.note.takeIf { it.isNotBlank() }) + w.tips) {
                Row {
                    Text("•", fontSize = 15.sp.card(), color = p.accent, modifier = Modifier.width(14.dp * LocalCardScale.current))
                    if (w.imported) ImportedText(w,AnkiMarkup.listed(w.richNote),onGrammar,15.sp,21.sp) else LinkedText(t, false, links, onGrammar, fontSize = 15.sp, lineHeight = 21.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(items: List<String>, accs: List<String>, bg: Color, self: String, open: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((i, s) in items.withIndex()) {
            MentionedWord(
                s,
                accs.getOrElse(i) { "" },
                self,
                15.sp,
                { open(s) },
                Modifier.clip(RoundedCornerShape(50)).background(bg),
                PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

// --- Words of the language learned that open their cards ---

// The texts of a card whose words may open cards: its examples, in the language learned, and its
// meanings, the translations of its examples, its notes and the translations of the words it
// lists (Gloss), in the user's. The words a comparison lists are panels of their own, which open
// them.
private fun linkTexts(w: Word): List<Pair<String, Boolean>> =
    w.examples.map { it.text to true } +
        (w.meanings + w.examples.map { it.tr } + listOf(w.note) + w.tips + if (w.pos == "compare") emptyList() else w.related.map { it.tr })
            .filter { it.isNotBlank() }.map { it to false }

// The cards the words of a card open, by Lemmas.lookupKey, in the deck of the card; null until
// they are found, off the main thread, and where words open nothing. A word card's own headword in
// its examples opens none; the words of a phrase in its examples are its parts and open theirs.
// note: the cards of the words of a note on an example instead (ExampleNote).
@Composable
internal fun wordLinks(w: Word, on: Boolean, note: String? = null): Map<String, List<String>>? {
    val sh = LocalShown.current
    val other = sh.other
    val words = other?.words ?: Repo.words
    val d = sh.deck
    // The links of a card stay until those looked up anew are in, for the same card, its texts
    // included, and the same deck only: on a card only looked at its deck comes in under it, and a
    // tap in the moment without links would be lost.
    val found by key(w, d, on, note) { produceState<Map<String, List<String>>?>(null, words) {
        if (!on || words.isEmpty()) return@produceState
        // A card of another deck is looked up in the index of its deck; without one, in its cards
        // once the whole deck is in: the few cards read alone before it would open next to none.
        val whole = other == null || OtherDecks.held(d.id) === other
        // The card first: its words are looked up once it is drawn.
        withFrameNanos { }
        value = withContext(Dispatchers.Default) {
            val look = if (other == null) LemmaCache.of(d, words) else LemmaCache.shipped(d) ?: if (whole) LemmaCache.of(d, words) else null
            val heads = Repo.isArticle(w) || w.pos == "phrase"
            val asked = (if (note == null) linkTexts(w) else listOf(note to false)).flatMap { (text, own) ->
                Lemmas.pieces(text, own, d.target, d.native).filter { it.learned && (heads || !it.head) }.map { it.text }
            }.toSet()
            look?.resolve(asked, w.key)
        }
        LemmaCache.readAhead()
    } }
    return found
}

// A text of a card as the settings show it: in the language learned (own, an example) or in the
// user's (a note), the words of the other language in their own script, with the stress marks
// the setting wants.
private fun shown(sh: Shown, p: Lemmas.Piece, own: Boolean) = Prefs.marked(p.text).let { if (p.other == own) sh.native(it) else sh.primary(it) }

// A text of a card whose words of the language learned open their cards. The words are not marked:
// a tap on one with a card opens it, or offers the cards to choose from under it where it has
// several; a tap on any other does nothing. heads: the words in [ ] may open cards too; on a word
// card they are its own headword and are shown in the accent colour. A word of the user's
// language on a card of the current deck opens its card in the deck of that language
// (Lemmas.otherDeck) the same way, for a look: that deck is loaded on the tap and let go with the
// card, so it is not known before the tap which of these words have a card. On a card only looked
// at, the words of its deck's language open cards of that deck, and those of the other language
// cards of the current deck, if it teaches that language: a ru-sr card looked at from sr-ru opens
// a Russian word in ru-sr and a Serbian one in sr-ru, as a card of the deck learned.
//
// The words are no LinkAnnotations: Compose puts a clickable box over each, which takes the press
// from the selection, so a long press on such a word selects nothing and its release opens the
// card. The text itself watches for taps instead and takes nothing from a press; a screen reader
// gets an action for each card the text opens, and for each word of the other language that has
// a card, which does what a tap on that word does.
@Composable
internal fun LinkedText(
    text: String,
    own: Boolean,
    links: Map<String, List<String>>?,
    onGrammar: ((String) -> Unit)?,
    heads: Boolean = true,
    fontFamily: FontFamily? = null,
    fontSize: TextUnit,
    lineHeight: TextUnit = TextUnit.Unspecified,
    // The word of the text a tour points at.
    anchor: String? = null,
    // Before the text, and no part of its words: the dash before a translation.
    lead: AnnotatedString? = null,
    color: Color = Color.Unspecified,
) {
    val sh = LocalShown.current
    val p = LocalPalette.current
    val d = sh.deck
    val found = LocalFound.current
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // The cards a word of several offers, and on a card only looked at before its deck is in,
    // those cards read alone: the few cards read for the card itself have none of them.
    var choice by remember(text) { mutableStateOf<Triple<Rect, List<String>, OtherDecks.Held?>?>(null) }
    val words = ArrayList<Pair<IntRange, List<String>>>()
    // The words of the other language of the card and the deck they open cards of, and the cards
    // of that deck a word of several offers, with the deck held for them; none held for the
    // current deck.
    val other = when {
        onGrammar == null -> null
        sh.looking -> Decks.current.takeIf { it.target == d.native }?.id
        else -> Lemmas.otherDeck(d, Decks.all)?.id
    }
    val foreign = ArrayList<Pair<IntRange, List<String>>>()
    var otherChoice by remember { mutableStateOf<Triple<Rect, List<String>, OtherDecks.Held?>?>(null) }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { otherChoice?.third?.let { OtherDecks.releaseSoon(it.deck.id, TAP_HOLDER) } } }
    var anchorAt: IntRange? = null
    // The text with its parts in the other language in { }, for the marks.
    val braced = StringBuilder()
    val annotated = buildAnnotatedString {
        if (lead != null) {
            append(lead)
            braced.append(lead.text)
        }
        for (piece in Lemmas.pieces(text, own, d.target, d.native)) {
            val s = shown(sh, piece, own)
            braced.append(if (piece.other) "{$s}" else s)
            val head = own && piece.head
            val keys = if (onGrammar != null && piece.learned && (heads || !piece.head)) links?.get(Lemmas.lookupKey(piece.text, d.target)) else null
            val add = { if (head) withStyle(SpanStyle(color = p.accent, fontWeight = FontWeight.SemiBold)) { append(s) } else append(s) }
            if (keys == null) {
                if (other != null && piece.foreign) foreign += (length until length + s.length) to listOf(piece.text)
                add()
                continue
            }
            words += (length until length + s.length) to keys
            if (anchorAt == null && piece.text == anchor) anchorAt = length until length + s.length
            add()
        }
        markFound(found, d.langsOf(if (own) d.target else d.native), p.highlight, braced = braced.toString())
    }
    val tapped by rememberUpdatedState { at: Offset ->
        val hit = layout?.let { wordAt(it, words, at) }
        val away = if (hit == null && other != null) layout?.let { wordAt(it, foreign, at) } else null
        if (hit != null || away != null) wordTaps++
        if (hit != null && onGrammar != null) {
            val (keys, under) = hit
            val looked = sh.other
            when {
                keys.size == 1 -> onGrammar("w:" + keys[0])
                looked == null || keys.all { looked.byKey[it] != null } -> choice = Triple(under, keys, null)
                else -> {
                    val tap = wordTaps
                    scope.launch {
                        val id = looked.deck.id
                        val read = OtherDecks.held(id) ?: withContext(Dispatchers.IO) { OtherDecks.peek(id, keys) } ?: return@launch
                        if (wordTaps == tap) choice = Triple(under, keys, read)
                    }
                }
            }
        } else if (away != null && other != null && onGrammar != null) {
            val (word, under) = away
            val tap = wordTaps
            scope.launch { openOther(other, word[0], tap, onGrammar) { keys, held -> otherChoice = Triple(under, keys, held) } }
        }
    }
    val cards = words.flatMap { it.second }.distinct()
    val reader = screenReader()
    // The names of the actions: on a card only looked at before its deck is in, the cards the words
    // open are read alone too.
    val nameless = if (reader) cards.filter { sh.word(it) == null } else emptyList()
    val named by produceState<OtherDecks.Held?>(null, d.id, nameless) {
        value = if (nameless.isEmpty()) null else withContext(Dispatchers.IO) { OtherDecks.peek(d.id, nameless) }
    }
    // The words of the other language that have a card, by its index alone: its deck is not loaded.
    // After the links, so that the first card is not held up by it.
    val asked = if (reader && links != null) foreign.map { it.second[0] }.distinct() else emptyList()
    val known by produceState(emptyList<String>(), other, asked) {
        val od = Decks.all.firstOrNull { it.id == other }
        value = if (od == null || asked.isEmpty()) emptyList() else withContext(Dispatchers.Default) {
            val look = if (od.id == Decks.current.id) LemmaCache.of(od, Repo.words) else LemmaCache.shipped(od)
            val found = look?.resolve(asked).orEmpty()
            asked.filter { Lemmas.lookupKey(it, od.target) in found }.distinctBy { Lemmas.lookupKey(it, od.target) }
        }
    }
    val opens = if (onGrammar == null || cards.isEmpty() && foreign.isEmpty()) Modifier else Modifier
        .onPlaced { placed[0] = it }
        .pointerInput(Unit) { awaitTaps({ placed[0]!!.localToRoot(it) }) { tapped(it) } }
        .semantics {
            cardActions(cards.mapNotNull { k ->
                (sh.word(k) ?: named?.byKey?.get(k))?.let { w -> CustomAccessibilityAction(t("Открыть карточку: %s", sh.headword(w))) { onGrammar("w:$k"); true } }
            } + known.mapNotNull { word ->
                val at = foreign.firstOrNull { it.second[0] == word }?.first ?: return@mapNotNull null
                CustomAccessibilityAction(t("Открыть карточку: %s", annotated.text.substring(at))) {
                    val tap = ++wordTaps
                    val under = layout?.getBoundingBox(at.first) ?: Rect.Zero
                    scope.launch { openOther(other!!, word, tap, onGrammar) { keys, held -> otherChoice = Triple(under, keys, held) } }
                    true
                }
            })
        }
    Box {
        Text(annotated, fontFamily = fontFamily, fontSize = fontSize.card(), lineHeight = lineHeight.card(), color = color.takeOrElse { p.text }, onTextLayout = { layout = it },
            modifier = opens.semantics { this[WordCards] = words.map { (r, keys) -> AnnotatedString.Range(keys.joinToString(" "), r.first, r.last + 1) } })
        val at = anchorAt
        val l = layout
        if (at != null && l != null && at.last < l.layoutInput.text.length) {
            val b = l.getPathForRange(at.first, at.last + 1).getBounds()
            val density = LocalDensity.current
            Box(
                Modifier
                    .offset { IntOffset(b.left.roundToInt(), b.top.roundToInt()) }
                    .size(with(density) { b.width.toDp() }, with(density) { b.height.toDp() })
                    .tourAnchor("card.word"),
            )
        }
        // The menus over a card are in the sizes of the rest of the app.
        choice?.let { (at, keys, read) ->
            CompositionLocalProvider(LocalShown provides if (read == null) sh else Shown(read.deck, read)) {
                Unscaled {
                    CardChoice(at, keys, { choice = null }) {
                        choice = null
                        onGrammar?.invoke("w:$it")
                    }
                }
            }
        }
        otherChoice?.let { (at, keys, held) ->
            val close = {
                otherChoice = null
                if (held != null) OtherDecks.releaseSoon(held.deck.id, TAP_HOLDER)
            }
            CompositionLocalProvider(LocalShown provides if (held == null) Shown() else Shown(held.deck, held)) {
                Unscaled {
                    CardChoice(at, keys, close) {
                        close()
                        onGrammar?.invoke("o:${held?.deck?.id ?: Decks.current.id}:$it")
                    }
                }
            }
        }
    }
}

// What holds the deck of the user's language for a tap on a word of it.
private const val TAP_HOLDER = "tap"

// The taps on words so far, on the main thread: a tap whose cards take a while to find or read
// opens nothing once another word was tapped.
private var wordTaps = 0

// The last tap that held the deck: an earlier one leaves it to that one to let the deck go.
private var holdingTap = 0

// The cards of the imported decks by their headwords (ImportedIndex), made off the main thread;
// null until then and where nothing opens cards. A card only looked at has them in its own deck.
@Composable
private fun importedIndex(on: Boolean): ImportedIndex? {
    val sh = LocalShown.current
    val words = sh.other?.words ?: Repo.words
    val lang = sh.deck.target
    val found by produceState<ImportedIndex?>(null, words, lang, on) {
        value = if (on && words.isNotEmpty()) withContext(Dispatchers.Default) { ImportedIndex.of(words, lang) } else null
    }
    return found
}

// A text of an imported card with the formatting of its deck (AnkiMarkup): bold, italic and line
// breaks, and its links to the cards of the deck, in the link colour, which open them where
// onGrammar opens cards. A link to a word the deck has no card of is text. In an example
// (example) a word opens the card of the deck it is the headword of, unmarked, as the words of
// the built-in examples do, and the studied word is highlighted. The taps are watched as in
// LinkedText, so a press still selects.
@Composable
private fun ImportedText(
    w: Word,
    text: String,
    onGrammar: ((String) -> Unit)?,
    fontSize: TextUnit,
    lineHeight: TextUnit = TextUnit.Unspecified,
    color: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    fontFamily: FontFamily? = null,
    example: Boolean = false,
) {
    val p = LocalPalette.current
    val sh = LocalShown.current
    val index = importedIndex(onGrammar != null)
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val words = ArrayList<Pair<IntRange, List<String>>>()
    val annotated = buildAnnotatedString {
        if (example) for ((part, marked) in markedParts(text)) {
            withStyle(if (marked) SpanStyle(color = p.accent, fontWeight = FontWeight.SemiBold) else SpanStyle()) {
                var at = 0
                for (token in AnkiMarkup.words(part)) {
                    val key = index?.open(w.importedFamily, token.word, w.key) ?: continue
                    append(part, at, token.start)
                    words += (length until length + token.word.length) to listOf(key)
                    append(token.word)
                    at = token.end
                }
                append(part, at, part.length)
            }
        } else text.split('\n').forEachIndexed { i, line ->
            if (i > 0) append('\n')
            for (r in AnkiMarkup.runs(line)) {
                val key = r.link?.let { index?.open(w.importedFamily, it, w.key) }
                if (key != null) words += (length until length + r.text.length) to listOf(key)
                withStyle(SpanStyle(fontWeight = if (r.bold) FontWeight.Bold else null, fontStyle = if (r.italic) FontStyle.Italic else null,
                    color = if (key != null) p.link else Color.Unspecified)) { append(r.text) }
            }
        }
    }
    val tapped by rememberUpdatedState { at: Offset ->
        val hit = layout?.let { wordAt(it, words, at) }
        if (hit != null) onGrammar?.invoke("w:" + hit.first[0])
    }
    val opens = if (onGrammar == null || words.isEmpty()) Modifier else Modifier
        .onPlaced { placed[0] = it }
        .pointerInput(Unit) { awaitTaps({ placed[0]!!.localToRoot(it) }) { tapped(it) } }
        .semantics {
            cardActions(words.map { it.second[0] }.distinct().mapNotNull { k ->
                sh.word(k)?.let { c -> CustomAccessibilityAction(t("Открыть карточку: %s", c.cyr)) { onGrammar("w:$k"); true } }
            })
        }
    Text(annotated, modifier.then(opens).semantics { this[WordCards] = words.map { (r, keys) -> AnnotatedString.Range(keys.joinToString(" "), r.first, r.last + 1) } },
        fontFamily = fontFamily, fontSize = fontSize.card(), lineHeight = lineHeight.card(), color = color.takeOrElse { p.text }, onTextLayout = { layout = it })
}

// The card a word of the user's language opens in the deck of that language (id), the word looked
// up as a word of the language learned is in the deck learned (LemmaCache). The index the app
// carries finds the cards without the cards of the deck: one card opens at once, its screen showing
// it read alone until the deck it holds is in. Several cards are offered, read alone too (choose,
// which holds the deck till a choice is made); none: nothing happens, and the deck is not loaded.
// A deck whose patch of the dictionary came without its index is held for the tap and looked up
// once its cards are in, as before there were indexes. The card opened holds the deck while it is on screen.
// A word of the current deck's language on a card only looked at is looked up in the current deck,
// and its card opens as any of that deck; choose gets no deck then.
private suspend fun openOther(id: String, word: String, tap: Int, onGrammar: (String) -> Unit, choose: (List<String>, OtherDecks.Held?) -> Unit) {
    val d = Decks.all.firstOrNull { it.id == id } ?: return
    val key = Lemmas.lookupKey(word, d.target)
    if (id == Decks.current.id) {
        val words = Repo.words
        val keys = withContext(Dispatchers.Default) { LemmaCache.of(d, words).resolve(listOf(word))[key] } ?: return
        if (wordTaps != tap) return
        if (keys.size == 1) onGrammar("o:$id:${keys[0]}") else choose(keys, null)
        return
    }
    val shipped = withContext(Dispatchers.Default) { LemmaCache.shipped(d) }
    val found = if (shipped == null) null else withContext(Dispatchers.Default) { shipped.resolve(listOf(word))[key] } ?: return
    if (wordTaps != tap) return
    if (found?.size == 1) {
        onGrammar("o:$id:${found[0]}")
        return
    }
    OtherDecks.hold(id, TAP_HOLDER)
    holdingTap = tap
    var chosen = false
    try {
        // The cards offered, read alone: the deck, loaded meanwhile, is for the card picked.
        if (found != null) {
            val alone = OtherDecks.held(id) ?: withContext(Dispatchers.IO) { OtherDecks.peek(id, found) } ?: return
            if (wordTaps != tap) return
            choose(found, alone)
            chosen = true
            return
        }
        val held = snapshotFlow { OtherDecks.held(id) to OtherDecks.loading(id) }.first { it.first != null || !it.second }.first ?: return
        val keys = withContext(Dispatchers.Default) { LemmaCache.of(d, held.words).resolve(listOf(word))[key] } ?: return
        if (wordTaps != tap) return
        if (keys.size == 1) {
            onGrammar("o:$id:${keys[0]}")
        } else {
            choose(keys, held)
            chosen = true
        }
    } finally {
        // At once after a later tap, which opens nothing of this one and may hold the deck next.
        if (!chosen && holdingTap == tap) {
            if (wordTaps == tap) OtherDecks.releaseSoon(id, TAP_HOLDER) else OtherDecks.release(id, TAP_HOLDER)
        }
    }
}

// The word of a text under a finger at `at`, of `words`, the places of the words that open cards
// in it: the keys of their cards and where the word stands, for the cards to choose from under it.
// A finger is on a word when it is on one of its letters: a word broken over two lines at its
// hyphen has no box over both, and the cards stand under its part on the line tapped.
internal fun wordAt(l: TextLayoutResult, words: List<Pair<IntRange, List<String>>>, at: Offset): Pair<List<String>, Rect>? {
    for ((r, keys) in words) {
        val hit = r.firstOrNull { l.getBoundingBox(it).contains(at) } ?: continue
        val line = l.getLineForOffset(hit)
        val boxes = r.filter { l.getLineForOffset(it) == line }.map { l.getBoundingBox(it) }
        return keys to Rect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
    }
    return null
}

// The actions of a text for a screen reader, one for each card it opens. Compose has ids for 32
// actions of one element and throws when it is asked for one with as many: a text has the first of
// them, one fewer, and the words after those open their cards by a tap alone.
private const val MAX_ACTIONS = 31

private fun SemanticsPropertyReceiver.cardActions(actions: List<CustomAccessibilityAction>) {
    customActions = actions.take(MAX_ACTIONS)
}

// The words of a text that open cards, each with their keys, space separated. Not annotations of
// the text itself: the links come a moment after the text, and a text that changes drops the
// selection in it, Select all on the whole card included.
internal val WordCards = SemanticsPropertyKey<List<AnnotatedString.Range<String>>>("WordCards")

// Each tap: a press let go before it is long and before it moves. Nothing of it is consumed, so
// the selection and the scroll see the press as on any other text. The text may move under a still
// finger, as a row comes in above it: the finger is followed on the screen, and the tap is where
// it went down.
private suspend fun PointerInputScope.awaitTaps(onScreen: (Offset) -> Offset, onTap: (Offset) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val start = onScreen(down.position)
    while (true) {
        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
        if ((onScreen(c.position) - start).getDistance() > viewConfiguration.touchSlop) break
        if (!c.pressed) {
            if (c.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) onTap(down.position)
            break
        }
    }
}

// The cards a word of several opens, under it: each with its headword, its part of speech and
// its first meaning, the most frequent first.
@Composable
private fun CardChoice(at: Rect, keys: List<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val sh = LocalShown.current
    val p = LocalPalette.current
    Box(Modifier.offset { IntOffset(at.left.roundToInt(), at.bottom.roundToInt()) }) {
        DropdownMenu(expanded = true, onDismissRequest = onDismiss, modifier = Modifier.testTag("card-choice")) {
            for (k in keys) {
                val c = sh.word(k) ?: continue
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(sh.headword(c), fontWeight = FontWeight.SemiBold, color = p.word)
                            val about = listOf(Labels.pos(c.pos), sh.native(c.meanings.firstOrNull().orEmpty())).filter { it.isNotBlank() }
                            Text(about.joinToString(" · "), fontSize = 13.sp, color = p.secondary)
                        }
                    },
                    onClick = { onPick(k) },
                )
            }
        }
    }
}

// The speaker before an example, which says it: a tap on the example itself opens the cards of
// its words. The examples of the reference have it too. On a card it grows with the text.
@Composable
fun ExampleSpeaker(text: String) {
    val sh = LocalShown.current
    val p = LocalPalette.current
    val k = LocalCardScale.current
    Box(
        Modifier
            .size(30.dp * k)
            .clip(CircleShape)
            .background(p.highlight)
            .clickable(role = Role.Button) { sh.speak(plain(text)) }
            .testTag("example-speaker"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_volume), t("Произнести пример"), tint = p.accent, modifier = Modifier.size(16.dp * k))
    }
}

// Comparisons ("compare") and short notes ("note") share the card but not the word layout.
@Composable
private fun ArticleBody(w: Word, onGrammar: ((String) -> Unit)?, links: Map<String, List<String>>?) {
    val sh = LocalShown.current
    val p = LocalPalette.current
    val open = { sr: String ->
        val target = cardOf(sh, sr)
        if (target != null && onGrammar != null) onGrammar("w:" + target.key) else sh.speak(sr)
    }
    val compare = w.pos == "compare"
    Column(Modifier.fillMaxWidth()) {
        SectionLabel(if (compare) t("Похожие слова") else t("Заметка"))
        Text(
            w.meanings.firstOrNull().orEmpty().let { m ->
                if (!compare) foundNative(w.cyr, head = true) else if (sh.native(m).isNotBlank()) foundNative(m, head = true) else foundPrimary(w.cyr, head = true)
            },
            fontFamily = Serif,
            fontSize = 26.sp.card(),
            lineHeight = 32.sp.card(),
            fontWeight = FontWeight.SemiBold,
            color = p.word,
            modifier = Modifier.padding(end = 40.dp),
        )
        Spacer(Modifier.height(16.dp))
        if (compare) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (r in w.related) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(p.panel)
                            .clickable(onClickLabel = tapLabel(sh, r.word)) { open(r.word) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column {
                            MentionedWord(r.word, r.acc, "", 19.sp, null, fontFamily = Serif)
                            Text(foundNative(r.tr), fontSize = 14.sp.card(), color = p.text, lineHeight = 19.sp.card())
                        }
                    }
                }
            }
            if (w.note.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                LinkedText(w.note, false, links, onGrammar, fontSize = 16.sp, lineHeight = 23.sp)
            }
        } else {
            if (w.note.isNotBlank()) LinkedText(w.note, false, links, onGrammar, fontSize = 16.sp, lineHeight = 23.sp)
            if (w.related.isNotEmpty()) {
                if (w.note.isNotBlank()) Spacer(Modifier.height(16.dp))
                SectionLabel(t("Слова"))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (r in w.related) {
                        MentionedWord(r.word, r.acc, "", 15.sp, { open(r.word) }) { Gloss(r.tr, links, onGrammar) }
                    }
                }
            }
        }
        if (w.examples.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 20.dp), color = p.divider)
            SectionLabel(t("Примеры"))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (e in w.examples) {
                    val note = rememberExampleNote(w, e)
                    Row {
                        ExampleSpeaker(e.text)
                        Spacer(Modifier.width(10.dp))
                        // The words in [ ] are those the article compares: links to their cards.
                        Column(Modifier.weight(1f)) {
                            LinkedText(e.text, true, links, onGrammar, fontFamily = Serif, fontSize = 17.sp)
                            LinkedText(e.tr, false, links, onGrammar, fontSize = 14.sp, color = p.secondary)
                            if (note != null) ExampleNoteText(w, note, onGrammar)
                        }
                        if (note != null) ExampleNoteButton(note)
                    }
                }
            }
        }
    }
}

// The translation side only: meanings and grammar, with a button that shows the word.
@Composable
private fun RecallBody(w: Word, onReveal: () -> Unit, typing: (@Composable () -> Unit)?) {
    val sh = LocalShown.current
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth()) {
        if (typing != null) typing() else Text(
            "· · ·",
            fontFamily = Serif,
            fontSize = 26.sp.card(),
            fontWeight = FontWeight.SemiBold,
            color = p.faint,
            modifier = Modifier.padding(end = 40.dp),
        )
        Spacer(Modifier.height(8.dp))
        Grammar(w, null)
        Spacer(Modifier.height(18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            w.recall.ifEmpty { w.meanings }.forEachIndexed { i, m -> Meaning(i + 1, m) }
        }
        // The Russian side of the examples as a hint; the Serbian sentences would give the word away.
        if (w.examples.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 20.dp), color = p.divider)
            SectionLabel(Decks.howToSay())
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (e in w.examples) Text("«${sh.native(e.tr)}»", fontSize = 16.sp.card(), color = p.text, lineHeight = 22.sp.card())
            }
        }
        if (typing != null) return@Column
        Spacer(Modifier.height(24.dp))
        Text(
            t("Показать слово"),
            fontSize = 16.sp.card(),
            fontWeight = FontWeight.SemiBold,
            color = p.accent,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(p.highlight)
                .clickable(onClick = onReveal)
                .padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}
