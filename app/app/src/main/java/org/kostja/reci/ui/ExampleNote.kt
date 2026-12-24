package org.kostja.reci.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.kostja.reci.data.Deck
import org.kostja.reci.data.Example
import org.kostja.reci.data.ExampleNotes
import org.kostja.reci.data.Word
import org.kostja.reci.data.t

// Whether the examples of a card offer their notes: not on the lock card.
val LocalExampleNotes = staticCompositionLocalOf { false }

// Goes up when the index of the notes changes, for the cards on screen to look again which
// examples have one.
private var changes by mutableIntStateOf(0)

// The note on one example of a card (ExampleNotes): opened by the "?" after the example, in its
// place under the translation. It belongs to the sentence it was made for, so an answer that
// comes after the card has changed shows on no other one.
class ExampleNote(private val deck: Deck, private val key: String, private val sentence: String, opened: Boolean = false) {
    var open by mutableStateOf(opened)
        private set
    var text by mutableStateOf<String?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    private var loading = false

    fun toggle() {
        open = !open
    }

    fun load() {
        if (loading) return
        loading = true
        failed = false
        ExampleNotes.note(deck, key, sentence) { got ->
            loading = false
            text = got
            failed = got == null
            // The site has other notes now, and none on this example: its "?" goes.
            if (!ExampleNotes.has(deck, key, sentence)) changes++
        }
    }
}

// The note on the example of the card, or null when it has none.
@Composable
fun rememberExampleNote(w: Word, e: Example): ExampleNote? {
    if (!LocalExampleNotes.current || w.imported) return null
    val d = LocalShown.current.deck
    LaunchedEffect(d.id, w.key) { ExampleNotes.check(d) { if (it) changes++ } }
    val now = changes
    val has = remember(d.id, w.key, e.text, now) { ExampleNotes.has(d, w.key, e.text) }
    // An open note stays open when the screen is made anew, by a rotation, if it still shows the
    // example: what is saved names it.
    val id = d.id + "\n" + w.key + "\n" + e.text
    val saver = Saver<ExampleNote, String>(save = { if (it.open) id else "" }, restore = { ExampleNote(d, w.key, e.text, opened = it == id) })
    val note = rememberSaveable(id, saver = saver) { ExampleNote(d, w.key, e.text) }
    return note.takeIf { has }
}

// The "?" after an example, the size of the speaker before it.
@Composable
fun ExampleNoteButton(note: ExampleNote) {
    val p = LocalPalette.current
    val k = LocalCardScale.current
    val label = t("Пояснение к примеру")
    // In dp: the circle does not grow with the font scale of the system.
    val size = with(LocalDensity.current) { (16.dp * k).toSp() }
    Spacer(Modifier.width(10.dp))
    Box(
        Modifier
            .size(30.dp * k)
            .clip(CircleShape)
            .background(if (note.open) p.buttonFill else p.highlight)
            .clickable(role = Role.Button) { note.toggle() }
            .semantics {
                contentDescription = label
                if (note.open) collapse { note.toggle(); true } else expand { note.toggle(); true }
            }
            .testTag("example-note-button"),
        contentAlignment = Alignment.Center,
    ) {
        DisableSelection {
            Text("?", Modifier.clearAndSetSemantics {}, fontSize = size, lineHeight = size, fontWeight = FontWeight.Bold, color = if (note.open) p.buttonLabel else p.accent)
        }
    }
}

// The note under its example: its text once it is in, or that it did not come, with a retry.
@Composable
fun ExampleNoteText(w: Word, note: ExampleNote, onGrammar: ((String) -> Unit)?) {
    if (!note.open) return
    // Asked for once it shows, by a tap or on a screen made anew.
    LaunchedEffect(note) { if (note.text == null) note.load() }
    val p = LocalPalette.current
    Spacer(Modifier.height(8.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(p.panel)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("example-note")
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        val text = note.text
        when {
            text != null -> LinkedText(text, false, wordLinks(w, onGrammar != null, text), onGrammar, fontSize = 14.sp, lineHeight = 20.sp)
            note.failed -> {
                Text(t("Не удалось загрузить пояснение"), fontSize = 14.sp.card(), lineHeight = 20.sp.card(), color = p.text)
                Text(
                    t("Повторить"),
                    Modifier.clickable(role = Role.Button) { note.load() }.testTag("example-note-retry").padding(vertical = 8.dp),
                    fontSize = 14.sp.card(), fontWeight = FontWeight.SemiBold, color = p.accent,
                )
            }
            else -> Text("…", fontSize = 14.sp.card(), lineHeight = 20.sp.card(), color = p.text)
        }
    }
}
