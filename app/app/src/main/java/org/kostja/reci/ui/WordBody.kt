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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.kostja.reci.R
import org.kostja.reci.data.Accents
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Labels
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Speaker
import org.kostja.reci.data.Word
import org.kostja.reci.data.t

// "[x]" marks the headword inside an example sentence.
fun highlighted(text: String, color: Color): AnnotatedString = buildAnnotatedString {
    var rest = text
    while (true) {
        val open = rest.indexOf('[')
        val close = if (open >= 0) rest.indexOf(']', open) else -1
        if (open < 0 || close < 0) {
            append(rest)
            break
        }
        append(rest.substring(0, open))
        withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)) { append(rest.substring(open + 1, close)) }
        rest = rest.substring(close + 1)
    }
}

fun plain(text: String) = Accents.strip(text.replace("[", "").replace("]", ""))

@Composable
fun WordBody(
    w: Word,
    slide: Boolean,
    onGrammar: ((String) -> Unit)? = null,
    // The Serbian side is hidden until onReveal, so the user can recall it from the translation.
    hideWord: Boolean = false,
    onReveal: () -> Unit = {},
    // Off on the lock screen card: a dialog over the keyguard would lead into the locked app.
    explainMarks: Boolean = true,
) {
    if (w.pos == "compare" || w.pos == "note") {
        ArticleBody(w, onGrammar)
        return
    }
    val p = LocalPalette.current
    // Saveable: a visit to a topic or another card must not cover the translation again. The key
    // names both, as a state restored on the way back would otherwise outlive a change of the mode.
    var covered by rememberSaveable(w.key, slide, key = "covered:${w.key}:$slide") { mutableStateOf(slide) }
    // Phrases are several words long and would wrap badly at the headword size.
    val size = if (w.pos == "phrase") (Prefs.wordSize * 0.72f).toInt() else Prefs.wordSize

    if (hideWord) {
        RecallBody(w, onReveal)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        Prefs.secondary(w.cyr)?.let {
            Text(it, fontSize = 15.sp, color = p.secondary, modifier = Modifier.padding(end = 40.dp))
        }
        // With full accentuation the marks need a key: a tap on the word opens the article on them,
        // or a short key in the decks without the reference.
        var legend by remember { mutableStateOf(false) }
        val withLegend = explainMarks && onGrammar != null && Decks.current.target == "sr" && Prefs.accentMode == 0 && Prefs.accentKey && w.acc.isNotEmpty()
        val toArticle = onGrammar?.takeIf { Grammar.topic("stress") != null }
        Text(
            Prefs.headword(w),
            fontFamily = Serif,
            fontSize = size.sp,
            lineHeight = (size * 1.2f).sp,
            fontWeight = FontWeight.SemiBold,
            color = p.word,
            modifier = Modifier.padding(end = 40.dp).then(if (withLegend) Modifier.clickable { if (toArticle != null) toArticle("stress") else legend = true } else Modifier),
        )
        if (legend) AccentLegend { legend = false }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(p.highlight)
                    .clickable { Speaker.speak(w.cyr) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_volume), t("Произнести"), tint = p.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Grammar(w, onGrammar)
                if (w.forms.isNotBlank()) {
                    Text(Prefs.primary(w.forms), fontSize = 14.sp, color = p.secondary, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        if (onGrammar != null) GrammarLinks(w, onGrammar)

        Spacer(Modifier.height(18.dp))
        Box(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                w.meanings.forEachIndexed { i, m -> Meaning(i + 1, Prefs.native(m)) }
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
                    Text(t("Показать перевод"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                }
            }
        }
        Details(w, onGrammar)
    }
}

@Composable
private fun Meaning(n: Int, text: String) {
    val p = LocalPalette.current
    // The circle is sized in sp so it grows with the system font and stays centred on the first line.
    val circle = with(LocalDensity.current) { 22.sp.toDp() }
    val top = with(LocalDensity.current) { 1.5.sp.toDp() }
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .padding(top = top)
                .size(circle)
                .clip(CircleShape)
                .background(p.highlight),
            contentAlignment = Alignment.Center,
        ) {
            // The theme's taller line would push the digit below the centre of the circle.
            Text("$n", fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = p.accent)
        }
        Spacer(Modifier.width(12.dp))
        Text(text, fontSize = 19.sp, color = p.meaning, lineHeight = 25.sp)
    }
}

@Composable
private fun Grammar(w: Word, onGrammar: ((String) -> Unit)?) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(Labels.pos(w.pos), fontSize = 14.sp, color = p.secondary)
        GramMark(w)
        val link = Grammar.inlineLinkFor(w)
        if (onGrammar != null && link != null) {
            Spacer(Modifier.width(8.dp))
            TopicChip(link, onGrammar)
        }
        // The way to the table of forms of a noun: a button with a touch target of 48dp, as small as
        // the chip looks.
        if (onGrammar != null && Forms.of(w) != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                t("склонение") + " ›",
                fontSize = 12.sp,
                color = p.accent,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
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
    val p = LocalPalette.current
    if (w.gram.isBlank()) return
    Spacer(Modifier.width(8.dp))
    // The gender in Russian is a hint for those who read Russian translations only.
    if (w.ruGram.isBlank() || Decks.current.native != "ru") {
        Text(
            Prefs.native(w.gram),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (w.pos == "noun") p.word else p.secondary,
        )
    } else {
        val strong = w.ruNoun.isNotBlank()
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(w.gram) }
                if (strong) append(t("  ≠ рус. «%s» %s", w.ruNoun, w.ruGram)) else append(t("  · в рус. %s", w.ruGram))
            },
            fontSize = 13.sp,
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
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = Color.White),
                ) { Text(t("Понятно")) }
            }
        },
    )
}

// A link to a topic of the grammar reference. Its callers offer only the topics the reference has,
// but on a switch to another deck the card on screen may be drawn once more with the new deck's
// reference, which may lack the topic.
@Composable
fun TopicChip(id: String, onGrammar: (String) -> Unit) {
    val p = LocalPalette.current
    val topic = Grammar.topic(id) ?: return
    Text(
        "§ " + topic.title,
        fontSize = 12.sp,
        color = p.accent,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .border(1.dp, p.accent.copy(alpha = 0.35f), RoundedCornerShape(50))
            .clickable { onGrammar(id) }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GrammarLinks(w: Word, onGrammar: (String) -> Unit) {
    val p = LocalPalette.current
    val links = Grammar.linksFor(w)
    val compares = Repo.comparesFor(w)
    if (links.isEmpty() && compares.isEmpty()) return
    FlowRow(
        Modifier.padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (c in compares) {
            Text(
                "≈ " + Prefs.native(c.meanings.firstOrNull().orEmpty()).ifBlank { Prefs.primary(c.cyr) },
                fontSize = 12.sp,
                color = p.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(p.highlight)
                    .clickable { onGrammar(c.key) }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        for (id in links) TopicChip(id, onGrammar)
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        color = LocalPalette.current.accent,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

private const val SPEAKER = "speaker"

// The card a Serbian word a card mentions opens; a word's own card is no link from itself. Both
// the look of the word and its tap go by it.
private fun cardOf(word: String, self: String = "") = Repo.wordByCyr(word)?.takeIf { it.key != self }

// A word with a card of its own reads as a link, in the link colour with a "›", and a tap opens
// that card; any other only says itself aloud, and a speaker says so.
private fun AnnotatedString.Builder.appendWord(word: String, acc: String, p: Palette, self: String = "") {
    if (cardOf(word, self) != null) {
        withStyle(SpanStyle(color = p.link)) { append(Prefs.linked(word, acc) + " ›") }
    } else {
        withStyle(SpanStyle(color = p.word)) { append(Prefs.linked(word, acc) + " ") }
        // What a screen reader says for the icon: the tap's action, not the name of an emoji.
        appendInlineContent(SPEAKER, t("Произнести"))
    }
}

@Composable
private fun speakerContent(size: TextUnit): Map<String, InlineTextContent> {
    val p = LocalPalette.current
    return mapOf(
        SPEAKER to InlineTextContent(Placeholder(size, size, PlaceholderVerticalAlign.TextCenter)) {
            Icon(painterResource(R.drawable.ic_volume), null, tint = p.secondary, modifier = Modifier.fillMaxSize())
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Details(w: Word, onGrammar: ((String) -> Unit)?) {
    // "w:" marks a word key for the same navigation callback that opens grammar topics.
    val open = { sr: String ->
        val target = cardOf(sr, w.key)
        if (target != null && onGrammar != null) onGrammar("w:" + target.key) else Speaker.speak(sr)
    }
    val p = LocalPalette.current
    if (w.examples.isNotEmpty()) {
        HorizontalDivider(Modifier.padding(vertical = 20.dp), color = p.divider)
        SectionLabel(t("Примеры"))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for (e in w.examples) {
                Row(
                    Modifier
                        .height(IntrinsicSize.Min)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { Speaker.speak(plain(e.text)) }
                ) {
                    Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(p.highlight))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(highlighted(Prefs.primary(Prefs.marked(e.text)), p.accent), fontFamily = Serif, fontSize = 17.sp, color = p.text, lineHeight = 24.sp)
                        Text(Prefs.native(e.tr), fontSize = 14.sp, color = p.secondary, lineHeight = 19.sp)
                    }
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
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { appendWord(r.word, r.acc, p, w.key) }
                        withStyle(SpanStyle(color = p.faint)) { append("  —  ") }
                        append(Prefs.native(r.tr))
                    },
                    fontSize = 15.sp,
                    color = p.text,
                    inlineContent = speakerContent(15.sp),
                    modifier = Modifier.clickable { open(r.word) },
                )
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
            Text(t("Полезно знать"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.secondary)
            for (t in listOfNotNull(w.note.takeIf { it.isNotBlank() }) + w.tips) {
                Row {
                    Text("•", fontSize = 15.sp, color = p.accent, modifier = Modifier.width(14.dp))
                    Text(Prefs.native(Prefs.marked(t)), fontSize = 15.sp, color = p.text, lineHeight = 21.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(items: List<String>, accs: List<String>, bg: Color, self: String, open: (String) -> Unit) {
    val p = LocalPalette.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((i, s) in items.withIndex()) {
            Text(
                buildAnnotatedString { appendWord(s, accs.getOrElse(i) { "" }, p, self) },
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                inlineContent = speakerContent(15.sp),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(bg)
                    .clickable { open(s) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

// Comparisons ("compare") and short notes ("note") share the card but not the word layout.
@Composable
private fun ArticleBody(w: Word, onGrammar: ((String) -> Unit)?) {
    val p = LocalPalette.current
    val open = { sr: String ->
        val target = cardOf(sr)
        if (target != null && onGrammar != null) onGrammar("w:" + target.key) else Speaker.speak(sr)
    }
    val compare = w.pos == "compare"
    Column(Modifier.fillMaxWidth()) {
        SectionLabel(if (compare) t("Похожие слова") else t("Заметка"))
        Text(
            if (compare) Prefs.native(w.meanings.firstOrNull().orEmpty()).ifBlank { Prefs.primary(w.cyr) } else Prefs.native(w.cyr),
            fontFamily = Serif,
            fontSize = 26.sp,
            lineHeight = 32.sp,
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
                            .clickable { open(r.word) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column {
                            Text(
                                buildAnnotatedString { appendWord(r.word, r.acc, p) },
                                fontFamily = Serif,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                inlineContent = speakerContent(19.sp),
                            )
                            Text(Prefs.native(r.tr), fontSize = 14.sp, color = p.text, lineHeight = 19.sp)
                        }
                    }
                }
            }
            if (w.note.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Text(Prefs.native(Prefs.marked(w.note)), fontSize = 16.sp, color = p.text, lineHeight = 23.sp)
            }
        } else {
            if (w.note.isNotBlank()) Text(Prefs.native(Prefs.marked(w.note)), fontSize = 16.sp, color = p.text, lineHeight = 23.sp)
            if (w.related.isNotEmpty()) {
                if (w.note.isNotBlank()) Spacer(Modifier.height(16.dp))
                SectionLabel(t("Слова"))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (r in w.related) {
                        Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { appendWord(r.word, r.acc, p) }
                                withStyle(SpanStyle(color = p.faint)) { append("  —  ") }
                                append(Prefs.native(r.tr))
                            },
                            fontSize = 15.sp,
                            color = p.text,
                            inlineContent = speakerContent(15.sp),
                            modifier = Modifier.clickable { open(r.word) },
                        )
                    }
                }
            }
        }
        if (w.examples.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 20.dp), color = p.divider)
            SectionLabel(t("Примеры"))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (e in w.examples) {
                    Column(Modifier.clickable { Speaker.speak(plain(e.text)) }) {
                        Text(highlighted(Prefs.primary(Prefs.marked(e.text)), p.accent), fontFamily = Serif, fontSize = 17.sp, color = p.text)
                        Text(Prefs.native(e.tr), fontSize = 14.sp, color = p.secondary)
                    }
                }
            }
        }
    }
}

// The translation side only: meanings and grammar, with a button that shows the word.
@Composable
private fun RecallBody(w: Word, onReveal: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth()) {
        Text(
            "· · ·",
            fontFamily = Serif,
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            color = p.faint,
            modifier = Modifier.padding(end = 40.dp),
        )
        Spacer(Modifier.height(8.dp))
        Grammar(w, null)
        Spacer(Modifier.height(18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            w.recall.ifEmpty { w.meanings }.forEachIndexed { i, m -> Meaning(i + 1, Prefs.native(m)) }
        }
        // The Russian side of the examples as a hint; the Serbian sentences would give the word away.
        if (w.examples.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 20.dp), color = p.divider)
            SectionLabel(Decks.howToSay())
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (e in w.examples) Text("«${Prefs.native(e.tr)}»", fontSize = 16.sp, color = p.text, lineHeight = 22.sp)
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(
            t("Показать слово"),
            fontSize = 16.sp,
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
