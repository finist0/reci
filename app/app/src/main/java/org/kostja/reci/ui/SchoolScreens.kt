package org.kostja.reci.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.kostja.reci.data.Decks
import org.kostja.reci.data.LetterSnake
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SchoolExercises
import org.kostja.reci.data.SchoolList
import org.kostja.reci.data.Word
import org.kostja.reci.data.t
import kotlin.random.Random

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
fun ColumnsScreen(family: String, open: (String) -> Unit, drills: () -> Unit, back: () -> Unit) {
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
            SelectChip(t("Задания"), false, role = Role.Button, onClick = drills)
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

// The private deck opened last as the exercises read it, with the pair's dictionary, made again when
// the cards change.
private object DrillDeck {
    private var pool: Pair<List<Word>, SchoolExercises.Pool>? = null
    private var deck: Pair<List<SchoolList.ColumnRow>, SchoolExercises.Deck>? = null

    @Synchronized
    fun of(rows: List<SchoolList.ColumnRow>, words: List<Word>, lang: String): SchoolExercises.Deck {
        val known = pool?.takeIf { it.first === words }?.second
            ?: SchoolExercises.Pool(words.filter(SchoolList::inDictionary).map { it.cyr to it.meanings }, lang, Decks.current.native).also { pool = words to it }
        return deck?.takeIf { it.second.pool === known && it.first == rows }?.second
            ?: SchoolExercises.Deck(rows, lang, known).also { deck = rows to it }
    }
}

private fun drillName(type: String) = t(when (type) {
    "meaning" -> "Слово → перевод"
    "word" -> "Перевод → слово"
    "spelling" -> "Как пишется"
    "snake" -> "Змейка из букв"
    else -> "Пропущенное слово"
})

// The exercises, each with the number of questions this list gives it.
@Composable
fun DrillsScreen(family: String, open: (String) -> Unit, back: () -> Unit) {
    Prefs.version.intValue
    val p = LocalPalette.current
    val rows = privateDeck(family)?.second
    val words = Repo.words
    val counts by produceState<Map<String, Int>?>(null, rows, words) {
        val lang = Decks.current.target
        value = withContext(Dispatchers.Default) {
            rows?.let { DrillDeck.of(it, words, lang) }?.let { deck -> SchoolExercises.TYPES.associateWith { deck.asked(it).size } }
        }
    }
    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Header(t("Задания"), back)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            for ((type, n) in counts.orEmpty()) Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = n > 0) { open(type) }
                    .testTag("drill:$type")
                    .padding(horizontal = 26.dp, vertical = 10.dp),
            ) {
                Text(drillName(type), fontFamily = Serif, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = if (n > 0) p.word else p.faint)
                Text(if (n > 0) t("Вопросов: %d", n) else t("Не подходит для этого списка"), fontSize = 14.sp, color = p.secondary)
            }
        }
    }
}

// One pass over the questions of an exercise, which its seed makes again in an activity made
// again. only: the rows asked, those answered wrong, or all. ok is null until the question is
// answered. The answers stay here: the schedule of ordinary study does not change.
private data class DrillRun(
    val seed: Int = Random.nextInt(),
    val only: List<String>? = null,
    val at: Int = 0,
    val right: Int = 0,
    val wrong: List<String> = emptyList(),
    val ok: Boolean? = null,
    val picked: Int? = null,
) {
    fun settled(key: String, ok: Boolean) = copy(ok = ok, right = if (ok) right + 1 else right, wrong = if (ok) wrong else wrong + key)
    fun next() = DrillRun(seed, only, at + 1, right, wrong)

    companion object {
        @Suppress("UNCHECKED_CAST")
        val Saver = listSaver<DrillRun, Any?>(
            save = { listOf(it.seed, it.only?.let { keys -> ArrayList(keys) }, it.at, it.right, ArrayList(it.wrong), it.ok, it.picked) },
            restore = {
                DrillRun(it[0] as Int, it[1] as List<String>?, it[2] as Int, it[3] as Int, it[4] as List<String>, it[5] as Boolean?,
                    it[6] as Int?)
            },
        )
    }
}

@Composable
fun DrillScreen(type: String, family: String, back: () -> Unit) {
    Prefs.version.intValue
    val p = LocalPalette.current
    val rows = privateDeck(family)?.second
    val words = Repo.words
    var run by rememberSaveable(stateSaver = DrillRun.Saver) { mutableStateOf(DrillRun()) }
    // The rows the field of a snake has: those of the start, or a turn of the phone would change the
    // questions of the pass.
    val room = snakeRoom().count
    val high = rememberSaveable(run.seed, run.only) { room }
    // A new pass starts without the questions of the one before.
    val pass = key(run.seed, run.only) {
        val start = run
        produceState<SchoolExercises.Pass?>(null, rows, words) {
            val lang = Decks.current.target
            value = withContext(Dispatchers.Default) {
                // An activity made again asks for a later question at once: those before it are
                // made here.
                rows?.let { SchoolExercises.Pass(DrillDeck.of(it, words, lang), type, start.seed, start.only, high) }?.also { if (start.at < it.total) it[start.at] }
            }
        }.value
    }
    val q = remember(pass, run.at) { pass?.takeIf { run.at < it.total }?.get(run.at) }
    val second = remember { SecondTap() }
    Column(Modifier.fillMaxSize().background(p.bg).drops(second).systemBarsPadding()) {
        Header(drillName(type), back, action = if (q == null) null else ({
            Text("${run.at + 1} / ${pass?.total}", Modifier.testTag("drillCount"), fontSize = 14.sp, color = p.secondary)
        }))
        Column(
            // As wide as its button from the start, or that would move the field as it comes.
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 26.dp, end = 26.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (q != null) {
                Question(type, q, run) { run = it }
                if (run.ok != null) PrimaryButton(t("Дальше")) {
                    run = run.next()
                    second.stepped()
                }
            } else if (pass != null) {
                Text(t("Правильно: %d из %d", run.right, pass.total), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    fontSize = 19.sp, color = p.text)
                if (run.wrong.isNotEmpty()) PrimaryButton(t("Повторить ошибки")) { run = DrillRun(only = run.wrong) }
                PrimaryButton(t("Ещё раз")) { run = DrillRun() }
            }
        }
    }
}

@Composable
private fun Question(type: String, q: SchoolExercises.Question, run: DrillRun, update: (DrillRun) -> Unit) {
    val p = LocalPalette.current
    val learned = type == "meaning" || type == "blank"
    val prompt = if (q is SchoolExercises.Choice && type == "blank" && run.ok != null) q.sentence else q.prompt
    Text(
        if (learned) Prefs.primary(prompt) else Prefs.native(prompt),
        Modifier.padding(vertical = 8.dp).testTag("drillPrompt"),
        fontFamily = if (learned) Serif else null,
        fontSize = if (learned) 24.sp else 19.sp,
        fontWeight = if (learned) FontWeight.SemiBold else null,
        color = if (learned) p.word else p.text,
        textAlign = TextAlign.Center,
    )
    if (q is SchoolExercises.Choice && type == "blank")
        Text(Prefs.native(q.translation), Modifier.testTag("drillTranslation"), color = p.secondary, textAlign = TextAlign.Center)
    when (q) {
        is SchoolExercises.Choice -> q.options.forEachIndexed { i, option ->
            // Once answered, the right option and a wrong pick are told by colour and in words.
            val right = if (run.ok == null) null else if (i == q.answer) true else if (i == run.picked) false else null
            Text(
                if (type == "meaning") Prefs.native(option) else Prefs.primary(option),
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .drillCell(p, right, RoundedCornerShape(12.dp))
                    .clickable(enabled = run.ok == null, role = Role.Button) { update(run.copy(picked = i).settled(q.key, i == q.answer)) }
                    .semantics { if (right != null) stateDescription = t(if (right) "Верно" else "Ошибка") }
                    .testTag("drillOption:$i")
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                fontSize = 17.sp,
                color = when (right) { true -> p.markLabel; false -> Color.White; null -> p.text },
            )
        }
        is SchoolExercises.Snake -> SnakeGrid(q, run, update)
    }
    run.ok?.let { ok ->
        val answer = if (q is SchoolExercises.Snake) ": " + Prefs.primary(q.letters.joinToString("")) else ""
        Text(t(if (ok) "Верно" else "Ошибка") + answer, Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("drillVerdict"),
            fontWeight = FontWeight.SemiBold, color = if (ok) p.link else MarkDontKnow, textAlign = TextAlign.Center)
    }
}

// The field of letters, as that of a card. A wrong cell marks the answer wrong, but the walk goes on.
@Composable
private fun SnakeGrid(q: SchoolExercises.Snake, run: DrillRun, update: (DrillRun) -> Unit) {
    Text(
        t("Найдите слово: начните с выделенной буквы и идите по соседним клеткам"),
        fontSize = 14.sp, color = LocalPalette.current.secondary, textAlign = TextAlign.Center,
    )
    val keep = letterKeep()
    val board = remember(q, run.seed, run.at) {
        val lang = Decks.current.target
        val id = listOf(q, run.seed, run.at)
        keep.drill?.takeIf { it.first == id }?.second ?: SnakeBoard(LetterSnake.fromField(q, lang), lang, Prefs::primary) { keep.drill = id to it }
    }
    val screen = LocalConfiguration.current
    SnakeField(board, snakeSide(board, screen.screenWidthDp.dp - 52.dp, screen.screenHeightDp.dp - 200.dp).coerceAtLeast(SMALLEST_CELL))
    // The verdict and the button come under the field at once; the word stays green in it.
    if (board.done && run.ok == null) LaunchedEffect(board) { update(run.settled(q.key, board.slips == 0)) }
}

// An option: right, wrong, or neither.
private fun Modifier.drillCell(p: Palette, right: Boolean?, shape: Shape): Modifier {
    val fill = when (right) {
        true -> p.known
        false -> MarkDontKnow
        null -> p.card
    }
    return clip(shape).background(fill).border(1.dp, if (right == null) p.divider else fill, shape)
}
