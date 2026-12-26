package org.kostja.reci.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.kostja.reci.data.Decks
import org.kostja.reci.data.LetterSnake
import org.kostja.reci.data.LetterTiles
import org.kostja.reci.data.Repo
import org.kostja.reci.data.TypedAnswer
import org.kostja.reci.data.Word
import org.kostja.reci.data.t

// The word drawn through a field of letters, LetterSnake: «Змейкой из букв» of a card and «Змейка
// из букв» of the exercises.

// How long the whole line is seen before the card opens, and a wrong letter red.
const val LANDED_MS = 800
private const val MISSED_MS = 600

// A field on the screen. tag: the language of the letters; letter: how one is shown; keep: told of
// each stroke.
class SnakeBoard(
    start: LetterSnake.State, val tag: String, val letter: (String) -> String = { it }, private val keep: (SnakeBoard) -> Unit,
) : LetterGame {
    var state by mutableStateOf(start)
        private set

    // The line under the finger.
    private var stroke by mutableStateOf<LetterSnake.Line?>(null)
    val trail: List<Int> get() = stroke?.trail ?: state.trail

    // The cells the last stroke lost, till they were seen, and whether it began beside the first.
    class Miss(val cells: Set<Int>)

    var miss by mutableStateOf<Miss?>(null)
    var astray by mutableStateOf(false)
        private set

    override val text get() = LetterSnake.built(state, trail)
    override val done get() = state.done
    override val slips get() = state.slips
    override val landing get() = LANDED_MS
    override fun verdict() = LetterSnake.verdict(state)

    // The finger down at a place counted in cells, on its way and lifted. The last letter ends the
    // line without a lift; a finger the system took away gave no answer.
    fun press(x: Double, y: Double): Boolean {
        val line = if (done) null else LetterSnake.press(state, x, y)
        stroke = line
        ended()
        return line != null
    }

    fun follow(x: Double, y: Double) {
        stroke = LetterSnake.follow(state, stroke ?: return, x, y)
        ended()
    }

    fun lift() {
        lift(LetterSnake.lifted(stroke ?: return))
    }

    fun cancel() {
        stroke = null
    }

    // A tap of a screen reader.
    fun pressCell(cell: Int) {
        if (!done) lift(LetterSnake.lifted(LetterSnake.pressCell(state, cell)))
    }

    private fun ended() {
        val line = stroke ?: return
        if (LetterSnake.complete(state, line.trail)) lift(line.trail)
    }

    private fun lift(cells: List<Int>) {
        val (after, how) = LetterSnake.lift(state, cells)
        stroke = null
        astray = how == LetterSnake.Lift.ELSEWHERE
        if (astray) return
        state = after
        if (how != LetterSnake.Lift.RIGHT) miss = Miss(cells.toSet() - after.trail.toSet())
        keep(this)
    }
}

const val MOST_ROWS = 5

// Fewer rows on a small screen, in large letters and lying down.
@Composable
fun snakeRoom(): LetterRoom {
    val scale = letterScale()
    val height = LocalConfiguration.current.screenHeightDp
    return LetterRoom(
        if (lying()) (if (height < 350) 3 else 4) else if (scale > 1.25f || height < 700) 4 else MOST_ROWS,
        if (scale > 1.1f) 2 else 3,
    )
}

// The field of a card; null where the word gets none. What no other way takes is a phrase here too: a
// card of an own deck does not say that it is one.
fun snakeOf(w: Word, showing: String, room: LetterRoom, keep: (SnakeBoard) -> Unit): SnakeBoard? {
    val state = LetterSnake.start(
        w.cyr, w.learnedTag, LetterTiles.seedOf(showing), w.meanings, w.importedTranslation ?: Decks.current.native, asksLatin(w),
        TypedAnswer.synonyms(w, Repo.words), poolOfTiles(), room.count, room.longest,
        phrase = !typeable(w),
    )
    return state?.let { SnakeBoard(it, w.learnedTag, keep = keep) }
}

// The side of a cell where the field has this much room. Five rows of four and more have smaller
// cells, so that the card above keeps its lines.
fun snakeSide(board: SnakeBoard, width: Dp, height: Dp): Dp {
    val s = board.state
    return minOf(if (s.cols > 3 && s.rows > 4) 62.dp else 70.dp, width / s.cols, height / s.rows)
}

val SMALLEST_CELL = 40.dp

@Composable
fun SnakeField(board: SnakeBoard, side: Dp, modifier: Modifier = Modifier) {
    val s = board.state
    val line = board.trail
    val color = if (s.done) LocalPalette.current.known else LocalPalette.current.buttonFill
    // The board outlives a turn of the phone, the finger on it does not.
    DisposableEffect(board) { onDispose(board::cancel) }
    val shake = remember(board) { Animatable(0f) }
    LaunchedEffect(board, board.miss) {
        if (board.miss == null) return@LaunchedEffect
        shake.snapTo(0f)
        shake.animateTo(0f, keyframes {
            durationMillis = MISSED_MS
            -6f at 86
            6f at 171
            -4f at 257
            4f at 343
            0f at 429
        })
        board.miss = null
    }
    val label = t("Проведите по буквам слова")
    val first = cellName(board, s.first)
    Column(
        modifier
            .size(side * s.cols, side * s.rows)
            .pointerInput(board) { draws(board) }
            .drawBehind {
                val cell = size.width / s.cols
                val way = Path()
                line.forEachIndexed { i, c ->
                    val x = (c % s.cols + 0.5f) * cell
                    val y = (c / s.cols + 0.5f) * cell
                    if (i == 0) way.moveTo(x, y) else way.lineTo(x, y)
                }
                drawPath(way, color, style = Stroke(cell / 2, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            .semantics {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
                if (board.astray) stateDescription = first
            }
            .testTag("letterSnake"),
    ) {
        for (row in s.cells.indices.chunked(s.cols)) Row { for (c in row) SnakeCell(board, c, side, color) { shake.value } }
    }
}

private suspend fun PointerInputScope.draws(board: SnakeBoard) = awaitEachGesture {
    fun cells(at: Offset) = at.x.toDouble() / size.width * board.state.cols to at.y.toDouble() / size.height * board.state.rows
    val down = awaitFirstDown()
    val (x, y) = cells(down.position)
    if (!board.press(x, y)) return@awaitEachGesture
    down.consume()
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
        if (change == null || change.isConsumed) return@awaitEachGesture board.cancel()
        for (at in change.historical.map { it.position } + change.position) cells(at).let { (x, y) -> board.follow(x, y) }
        change.consume()
        if (!change.pressed) return@awaitEachGesture board.lift()
    }
}

@Composable
private fun cellName(board: SnakeBoard, cell: Int): String {
    val s = board.state
    val name = when (val text = s.cells[cell]) {
        " " -> t("Пробел")
        "-" -> t("Дефис")
        else -> tileName(board.letter(text), board.tag)
    }
    return name + (if (cell == s.first) ", " + t("Начало слова") else "") +
        if (cell in s.tried) ": " + t("не подходит") else ""
}

@Composable
private fun SnakeCell(board: SnakeBoard, cell: Int, side: Dp, color: Color, shake: () -> Float) {
    val p = LocalPalette.current
    val s = board.state
    val on = cell in board.trail
    val tried = cell in s.tried
    val missed = board.miss?.cells?.contains(cell) == true
    val name = cellName(board, cell)
    val text = board.letter(s.cells[cell])
    val k = minOf(letterScale(), 1.35f)
    Box(
        Modifier
            .size(side)
            .padding(3.dp)
            .graphicsLayer {
                alpha = if (tried && !on && !missed) 0.5f else 1f
                translationX = if (missed) shake() * density else 0f
            }
            .then(if (on || missed) Modifier.clip(TILE).background(if (on) color else MarkDontKnow) else Modifier.tileFace())
            .then(
                if (on) Modifier.border(1.5.dp, if (s.done) p.finishedEdge else p.chosenEdge, TILE)
                else if (cell == s.first) Modifier.border(3.dp, p.buttonFill, TILE) else Modifier
            )
            .semantics {
                contentDescription = name
                role = Role.Button
                selected = on
                if (tried) liveRegion = LiveRegionMode.Polite
                if (s.done) disabled() else onClick { board.pressCell(cell); true }
            }
            .testTag("cell:$cell"),
        contentAlignment = Alignment.Center,
    ) {
        // Never wider than the cell of the smallest screen.
        val size = if (text.length > 2) minOf(17f * k, side.value * 0.3f) else minOf(22f * k, side.value * 0.42f)
        val ink = if (on) (if (s.done) p.markLabel else p.buttonLabel) else if (missed) Color.White else if (tried) MarkDontKnow else p.word
        if (text == " ") OpenBox(ink, Modifier.size((size * 0.9f).dp, (size * 0.4f).dp).testTag("openBox"))
        else Text(
            text, Modifier.clearAndSetSemantics {}, fontFamily = Serif, fontSize = fixed(size), fontWeight = FontWeight.SemiBold,
            color = ink, maxLines = 1, softWrap = false,
        )
    }
}

// A space has to be seen as one: a box without its top. Drawn, as not every font has the sign.
@Composable
internal fun OpenBox(color: Color, modifier: Modifier) = Box(
    modifier.drawBehind {
        val line = 2.dp.toPx()
        val way = Path().apply {
            moveTo(line / 2, 0f)
            lineTo(line / 2, size.height - line / 2)
            lineTo(size.width - line / 2, size.height - line / 2)
            lineTo(size.width - line / 2, 0f)
        }
        drawPath(way, color, style = Stroke(line))
    }
)
