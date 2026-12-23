package org.kostja.reci.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SchoolList
import org.kostja.reci.data.t

// The name and the cards of a private deck of the pair learned, or null while the library has no
// such deck: one just saved is there once the cards are loaded again.
@Composable
private fun privateDeck(family: String): Pair<String, List<SchoolList.ColumnRow>>? {
    val version = Repo.version.intValue
    return remember(version, family) {
        val sections = Repo.deckSections.filter { it.family == family }
        val ids = sections.mapTo(HashSet()) { it.id }
        sections.firstOrNull()?.let { s ->
            s.familyName to SchoolList.columnRows(Repo.words.filter { w -> w.importedSections.any { it in ids } })
        }
    }
}

private val SIDES = listOf("" to "Оба столбика", "word" to "Скрыть слова", "meaning" to "Скрыть переводы")

// A private deck as two columns, the word and its translations. A tap shows or hides the hidden
// half of a row; a long press opens the full card.
@Composable
fun ColumnsScreen(family: String, open: (String) -> Unit, back: () -> Unit) {
    Prefs.version.intValue
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val (name, rows) = privateDeck(family) ?: ("" to emptyList<SchoolList.ColumnRow>())
    var hide by rememberSaveable { mutableStateOf("") }
    var shown by rememberSaveable { mutableStateOf<Set<String>>(HashSet()) }
    // Kept as an array: a big deck would not fit the saved state as a list of objects.
    var shuffled by rememberSaveable { mutableStateOf<IntArray?>(null) }
    val order = shuffled?.takeIf { it.size == rows.size }?.asList() ?: rows.indices.toList()
    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Header(name, back)
        ChipFlow(Modifier.selectableGroup()) {
            for ((side, label) in SIDES) SelectChip(t(label), hide == side) {
                hide = side
                shown = HashSet()
            }
        }
        Spacer(Modifier.height(8.dp))
        ChipFlow {
            SelectChip(t("Перемешать"), false, role = Role.Button) {
                shuffled = SchoolList.shuffled(order).toIntArray()
                shown = HashSet()
            }
        }
        LazyColumn(Modifier.weight(1f).padding(top = 6.dp)) {
            items(order, key = { rows[it].key }) { i ->
                val row = rows[i]
                val word = Prefs.primary(row.word)
                val meaning = Prefs.native(row.meanings.joinToString("; "))
                val closed = row.key !in shown
                Row(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onLongClickLabel = t("Открыть карточку: %s", if (hide == "word" && closed) meaning else word),
                            onLongClick = {
                                val lang = Decks.current.target
                                val words = Repo.words
                                scope.launch { open(withContext(Dispatchers.Default) { SchoolList.cardKey(row, SchoolList.dictionaryIndex(words, lang), lang) }) }
                            },
                        ) { if (hide.isNotEmpty()) shown = if (closed) shown + row.key else shown - row.key }
                        .testTag("column:${row.word}")
                        .padding(horizontal = 26.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // A hidden half is not there at all until it is shown, so a screen reader does
                    // not read it out.
                    Box(Modifier.weight(1f)) {
                        if (hide == "word" && closed) HiddenHalf()
                        else Text(word, fontFamily = Serif, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = p.word)
                    }
                    Box(Modifier.weight(1f)) {
                        if (hide == "meaning" && closed) HiddenHalf()
                        else Text(meaning, fontSize = 15.sp, color = p.secondary)
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 26.dp), color = p.divider)
            }
        }
    }
}

@Composable
private fun HiddenHalf() = Box(Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(6.dp)).background(LocalPalette.current.divider))
