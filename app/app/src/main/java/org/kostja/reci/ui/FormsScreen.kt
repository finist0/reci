package org.kostja.reci.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Labels
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.t

private val CASE_NAMES = mapOf(
    "nom" to "именительный", "gen" to "родительный", "dat" to "дательный", "acc" to "винительный",
    "voc" to "звательный", "ins" to "творительный", "loc" to "местный",
)

// The forms of a noun: its cases in both numbers with нов in agreement, the question of each case
// and the word that typically governs it, the forms after the numbers, and the topics of the
// reference that explain them (FormsScreen.swift, formsScreen in web/js/ui.js). Each row puts the
// name of the case on a line of its own, so a large font does not break it.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FormsScreen(key: String, open: (String) -> Unit, back: () -> Unit) {
    Prefs.version.intValue
    Grammar.version.intValue
    val p = LocalPalette.current
    val w = Repo.word(key)
    val forms = w?.let { Forms.of(it) }
    Column(Modifier.fillMaxSize().background(p.card).systemBarsPadding()) {
        Header(if (w != null && forms != null) Prefs.primary(w.cyr) else "", back)
        if (w == null || forms == null) return@Column
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            Text(Labels.pos(w.pos) + "  " + Prefs.native(w.gram), fontSize = 14.sp, color = p.secondary)
            if (forms.irregular) {
                Text(
                    t("особое склонение") + special(forms), fontSize = 14.sp, color = p.secondary,
                    modifier = Modifier.padding(top = 4.dp).testTag("forms-irregular"),
                )
            }
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(p.highlight.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row {
                    val plural = if (forms.pluralCollective) t("мн. ч.") + " (" + t("собир.") + ")" else t("мн. ч.")
                    if (forms.sg != null) Text(t("ед. ч."), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.weight(1f))
                    if (forms.pl != null) Text(plural, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.weight(1f))
                }
                for (r in Forms.tableOf(forms)) {
                    Column(Modifier.testTag("forms-" + r.case).semantics(mergeDescendants = true) {}) {
                        Text(
                            t(CASE_NAMES.getValue(r.case)) + if (r.question.isEmpty()) "" else "  " + Prefs.primary(r.question),
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.secondary,
                        )
                        Row {
                            if (forms.sg != null) Phrase(r.sg, Modifier.weight(1f))
                            if (forms.pl != null) Phrase(r.pl, Modifier.weight(1f))
                        }
                    }
                }
            }
            forms.count?.let { c ->
                Spacer(Modifier.height(16.dp))
                SectionLabel(t("Счёт"))
                Spacer(Modifier.height(6.dp))
                CountRow("1", c.one)
                if (c.collective) CountRow("2 / 3 / 4", "двојица / тројица / четворица " + c.few) else CountRow("2–4", c.few)
                CountRow("5+", c.many)
            }
            val links = Grammar.formsLinksFor(w)
            if (links.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (id in links) TopicChip(id, open)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// What makes an irregular word irregular: its special cell, as ": мн. ч. браћа".
private fun special(forms: Forms.Paradigm): String {
    val (c, num) = forms.special?.split(".") ?: return ""
    val row = (if (num == "sg") forms.sg else forms.pl)!!
    val label = if (c == "nom" && num == "pl") t("мн. ч.") else t(CASE_NAMES.getValue(c)) + if (num == "pl") " " + t("мн. ч.") else ""
    return ": " + label + " " + Prefs.primary(row.getValue(c).joinToString(" / "))
}

// The noun stands out; the word before it and нов are there to show the case and the agreement.
@Composable
private fun Phrase(x: Forms.Phrase?, modifier: Modifier) {
    val p = LocalPalette.current
    val text = buildAnnotatedString {
        if (x != null) {
            withStyle(SpanStyle(color = p.secondary)) {
                for (s in listOf(x.before, x.adj)) if (s.isNotEmpty()) append(Prefs.primary(s) + " ")
            }
            withStyle(SpanStyle(color = p.text, fontWeight = FontWeight.SemiBold)) { append(Prefs.primary(x.noun)) }
        }
    }
    Text(text, fontFamily = Serif, fontSize = 16.sp, color = p.text, modifier = modifier)
}

@Composable
private fun CountRow(n: String, form: String) {
    val p = LocalPalette.current
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(n, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.secondary, modifier = Modifier.widthIn(min = 44.dp).padding(end = 8.dp))
        Text(Prefs.primary(form), fontFamily = Serif, fontSize = 16.sp, color = p.text)
    }
}
