package org.kostja.reci.data

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

// The word of a card as a snake in a small field of letters, without the screen: the letters lie in
// neighbouring cells, across or down, and the learner draws a line through them. How the field is
// filled, what the line takes as the finger moves, and what a lift of the finger means. The words
// and their wrong letters are those of LetterTiles, the way through the field that of the exercise
// «Змейка из букв» (SchoolExercises). The port of web/v226/letter-snake.js; tests/letter-snake.json
// holds the cases of all ports.
object LetterSnake {
    // A field with the line found so far, a right beginning of the word. word: the state of the
    // word, its mistakes with it; laid: where the word lies; first: the marked cell, where alone the
    // line may start.
    class State internal constructor(
        internal val word: LetterTiles.State, val cols: Int, val rows: Int, val cells: List<String>, val laid: List<Int>,
        val first: Int, val trail: List<Int> = emptyList(),
    ) {
        val done: Boolean get() = word.done
        val slips: Int get() = word.slips

        // The cells that were a mistake where the word stands now.
        val tried: Set<Int> get() = word.tried
    }

    // What a lift of the finger was.
    enum class Lift { RIGHT, WRONG, AGAIN, ELSEWHERE }

    // A line as the finger draws it; x, y: where the finger is, counted in cells from the corner of
    // the field; near: how near it came to the cells since the last one taken; again: the finger
    // went down on the last cell of the line and took no other.
    class Line internal constructor(
        val trail: List<Int>, internal val x: Double, internal val y: Double, internal val near: Map<Int, Double>, internal val again: Boolean,
    )

    // --- The field ---

    // The letters of the word one by one, where they have room, else a word in pieces of two or
    // three. Null for a phrase without that room, and for a word too long in pieces too.
    private fun pieces(s: LetterTiles.State, rows: Int, longest: Int, phrase: Boolean): List<Int>? {
        val most = SchoolExercises.longestWord(rows)
        s.card.single = s.card.word.units.size <= most
        if (s.card.single) return LetterTiles.split(s.card.word) { 1 }
        if (phrase) return null
        repeat(8) {
            val ends = LetterTiles.split(s.card.word) { minOf(LetterTiles.oneOf(s, listOf(2, 2, 3)), longest) }
            if (ends.size <= most) return ends
        }
        return LetterTiles.split(s.card.word) { longest }.takeIf { it.size <= most }
    }

    private fun around(cell: Int, cols: Int, size: Int) =
        listOf(cell - cols, cell + 1, cell + cols, cell - 1).filter { it in 0 until size && SchoolExercises.neighbours(it, cell, cols) }

    // The letters of the other cells: mostly a slip for the letter that comes next beside them. None
    // goes on with the word where it stands, so they never lead a line of right letters away. The
    // first letter may be there again: the line starts at the marked cell only. None is a space or a
    // hyphen, and beside the letter before one none is the letter after it: a line that forgets the
    // space finds nothing to go on with.
    private fun fill(s: LetterTiles.State, cols: Int, cells: MutableList<String?>, laid: List<Int>): Boolean {
        val card = s.card
        val ends = card.ends
        val units = card.word.units
        for (cell in cells.indices) {
            if (cells[cell] != null) continue
            val beside = around(cell, cols, cells.size).map(laid::indexOf).filter { it >= 0 }
            val places = beside.map { ends[it] }.flatMap { if (it < units.size && LetterTiles.isGap(units[it])) listOf(it, it + 1) else listOf(it) }
            val ok = { text: String ->
                !LetterTiles.rude(text) && cells.count { it != null && LetterTiles.same(it) == LetterTiles.same(text) } < 2 &&
                    places.all { it == units.size || !LetterTiles.fits(card, it, text) && !LetterTiles.elsewhere(card, it, text) }
            }
            val next = beside.map { it + 1 }.filter { it < ends.size }
            var i = if (next.isNotEmpty()) LetterTiles.oneOf(s, next) else LetterTiles.below(s, ends.size)
            if (LetterTiles.isGap(units[ends[i] - 1])) i++
            val piece = LetterTiles.Piece(if (i > 0) ends[i - 1] else 0, ends[i])
            val slip = if (LetterTiles.below(s, 4) != 0) LetterTiles.lookalike(s, piece, ok) else null
            cells[cell] = slip ?: LetterTiles.filler(s, piece.to - piece.from, ok) ?: return false
        }
        return true
    }

    // The rest of the word after a right beginning of it, as the cells of a line through the field,
    // or null where the line leads nowhere: a letter the word has twice can take it to the wrong
    // place. dead is told of each beginning tried that leads nowhere.
    private fun onward(s: State, trail: List<Int>, at: Int, dead: (List<Int>) -> Unit = {}): List<Int>? {
        val card = s.word.card
        if (at == card.word.units.size) return trail
        var way: List<Int>? = null
        for (c in if (trail.isEmpty()) listOf(s.first) else around(trail.last(), s.cols, s.cells.size)) {
            if (c in trail || !LetterTiles.fits(card, at, s.cells[c])) continue
            way = onward(s, trail + c, card.line.starts.indexOf(card.line.starts[at] + s.cells[c].length), dead) ?: way
        }
        if (way == null) dead(trail)
        return way
    }

    private fun misleads(s: State): Boolean {
        var found = false
        onward(s, emptyList(), 0) { found = true }
        return found
    }

    // Whether a line through the field can spell the text.
    private fun spells(s: State, text: String): Boolean {
        fun from(cell: Int, rest: String, way: List<Int>): Boolean {
            val here = s.cells[cell]
            if (here.startsWith(rest)) return true
            return rest.startsWith(here) && around(cell, s.cols, s.cells.size).any { it !in way && from(it, rest.substring(here.length), way + it) }
        }
        return s.cells.indices.any { from(it, text, listOf(it)) }
    }

    // A phrase with more signs than this is too long whatever stands in brackets, and its variants
    // take long to make.
    private const val TEXT = 100

    // The word of a card laid in a field, or null where the tiles do better: fewer than four
    // letters, as the first is given, a word too long, or no letters to take the wrong ones from.
    // The arguments are those of LetterTiles.start, but for rows, the most rows there is place for,
    // longest, the most letters in a cell, and phrase. A space and a hyphen have cells of their own;
    // a phrase is laid letter by letter or not at all.
    fun start(
        answer: String, lang: String, seed: Int, meanings: List<String> = emptyList(), native: String = "", latin: Boolean = false,
        others: List<String> = emptyList(), pool: List<String> = emptyList(), rows: Int = 5, longest: Int = 3,
        phrase: Boolean = false,
    ): State? {
        if (phrase && answer.length > TEXT) return null
        val card = LetterTiles.cardOf(answer, lang, meanings, native, latin, others, pool, 14, phrase, gaps = true) ?: return null
        if (card.word.units.count { !LetterTiles.isGap(it) } < 4) return null
        val word = LetterTiles.State(card, seed, 0)
        val ends = pieces(word, rows, longest, phrase) ?: return null
        card.ends = ends
        val (cols, high) = checkNotNull(SchoolExercises.fieldFor(ends.size, rows))
        var s: State? = null
        repeat(8) {
            val laid = SchoolExercises.trail(ends.size, cols, high) { LetterTiles.below(word, it) }
            val cells = arrayOfNulls<String>(cols * high).toMutableList()
            laid.forEachIndexed { k, cell -> cells[cell] = card.word.units.subList(if (k > 0) ends[k - 1] else 0, ends[k]).joinToString("") }
            if (!fill(word, cols, cells, laid)) return null
            val field = State(word, cols, high, cells.filterNotNull(), laid, laid[0])
            s = field
            if (!misleads(field) && LetterTiles.RUDE.none { spells(field, it) }) return field
        }
        return s
    }

    // The field of a question of the exercise «Змейка из букв»: made there, drawn as that of a card.
    internal fun fromField(q: SchoolExercises.Snake, lang: String): State {
        val word = LetterTiles.Letters(q.letters, q.letters, q.letters.map { "" }, "")
        val card = LetterTiles.Card(TypedAnswer.primary(lang), false, word, q.letters, emptyList(), emptyList(), emptyMap(), emptyList(), emptyList())
        return State(LetterTiles.State(card, 0, 0), q.cols, q.rows, q.cells, q.path, q.start)
    }

    // --- The line ---

    // How near the middle of a cell the line has to come, in cells: a finger that cuts a corner does
    // not take the cell it only touches.
    private const val HIT = 0.36

    private fun cellAt(s: State, x: Double, y: Double) =
        if (x < 0 || y < 0 || x >= s.cols || y >= s.rows) null else floor(y).toInt() * s.cols + floor(x).toInt()

    // A finger down at x, y, counted in cells from the corner of the field: the line goes on from its
    // last cell or into the next one, is cut at a cell it has, or starts anew. Null beside the field.
    fun press(s: State, x: Double, y: Double): Line? = cellAt(s, x, y)?.let { pressCell(s, it, x, y) }

    // The same without a finger: a stroke of one cell.
    fun pressCell(s: State, cell: Int, x: Double = 0.0, y: Double = 0.0): Line {
        val at = s.trail.indexOf(cell)
        val last = s.trail.lastOrNull()
        val trail = if (at >= 0) s.trail.take(at + 1) else if (last != null && SchoolExercises.neighbours(last, cell, s.cols)) s.trail + cell else listOf(cell)
        return Line(trail, x, y, emptyMap(), cell == last)
    }

    // The line after one more cell: back over the one before the last takes the last off.
    private fun step(s: State, trail: List<Int>, cell: Int): List<Int> =
        if (trail.getOrNull(trail.size - 2) == cell) trail.dropLast(1)
        else if (cell in trail || !SchoolExercises.neighbours(trail.last(), cell, s.cols)) trail
        else trail + cell

    // The line after the finger moved straight to x, y.
    fun follow(s: State, line: Line, x: Double, y: Double): Line {
        val count = maxOf(1, ceil(hypot(x - line.x, y - line.y) * 8).toInt())
        var trail = line.trail
        var again = line.again
        val near = line.near.toMutableMap()
        for (i in 1..count) {
            val px = line.x + (x - line.x) * i / count
            val py = line.y + (y - line.y) * i / count
            val cell = cellAt(s, px, py) ?: continue
            val d = hypot(px - cell % s.cols - 0.5, py - cell / s.cols - 0.5)
            val last = trail.last()
            near[cell] = minOf(d, near[cell] ?: 1.0)
            if (d > HIT || cell == last) continue
            var next = step(s, trail, cell)
            // A corner cut: of the two cells between, the one the finger came clearly nearer to.
            if (next == trail && abs(cell % s.cols - last % s.cols) == 1 && abs(cell / s.cols - last / s.cols) == 1) {
                val (a, b) = around(last, s.cols, s.cells.size).filter { SchoolExercises.neighbours(it, cell, s.cols) }.sortedBy { near[it] ?: 1.0 }
                if ((near[b] ?: 1.0) - (near[a] ?: 1.0) > 0.1) next = step(s, step(s, trail, a), cell)
            }
            if (next == trail) continue
            trail = next
            again = false
            near.clear()
        }
        return Line(trail, x, y, near, again)
    }

    // How far a line is the word: how many of its cells, and how many letters those are.
    private fun begins(s: State, trail: List<Int>): Pair<Int, Int> {
        val card = s.word.card
        var cells = 0
        var at = 0
        if (trail.isNotEmpty() && trail[0] != s.first) return 0 to 0
        while (cells < trail.size && at < card.word.units.size && LetterTiles.fits(card, at, s.cells[trail[cells]])) {
            at = card.line.starts.indexOf(card.line.starts[at] + s.cells[trail[cells++]].length)
        }
        return cells to at
    }

    // Whether the line is the whole word already, before the finger is lifted.
    fun complete(s: State, trail: List<Int>) = begins(s, trail).second == s.word.card.word.units.size

    // The state with another line, a right beginning of [at] letters.
    private fun moved(s: State, trail: List<Int>, at: Int, change: (LetterTiles.State) -> Unit = {}): State {
        val word = s.word.copy()
        if (at != word.at) word.tried = emptySet()
        word.at = at
        change(word)
        return State(word, s.cols, s.rows, s.cells, s.laid, s.first, trail)
    }

    // What the finger leaves of its line: lifted at once from the last cell, it takes that one off.
    fun lifted(line: Line) = if (line.again) line.trail.dropLast(1) else line.trail

    // The finger lifted: the state after it and how. A right beginning of the word stays, and the
    // word goes on from there: RIGHT. The first letter that is not is a mistake, WRONG, and goes off
    // with all after it; AGAIN is one made before at the same place, or no mistake: another
    // right answer of the card, and any letter after a right beginning that leads nowhere, where
    // none could be right. A line that starts beside the marked cell takes nothing: ELSEWHERE.
    fun lift(s: State, line: Line) = lift(s, lifted(line))

    fun lift(s: State, trail: List<Int>): Pair<State, Lift> {
        if (trail.isNotEmpty() && trail[0] != s.first) return s to Lift.ELSEWHERE
        val (cells, at) = begins(s, trail)
        if (cells == trail.size) return moved(s, trail, at) to Lift.RIGHT
        val text = s.cells[trail[cells]]
        val drawn = LetterTiles.same(trail.joinToString("") { s.cells[it] })
        val kept = moved(s, trail.take(cells), at)
        if (onward(s, kept.trail, at) == null) return kept to Lift.AGAIN
        if (s.word.card.also.any { it.flat == drawn }) return s to Lift.AGAIN
        val made = s.word.misses.any { it.at == at && it.text == text }
        val after = moved(kept, kept.trail, at) { word ->
            word.tried += trail[cells]
            if (!made) word.misses = (word.misses + LetterTiles.Miss(at, text)).sortedBy { it.at }
        }
        return after to if (made) Lift.AGAIN else Lift.WRONG
    }

    // The letters of a line: the word as far as it is found, then those drawn since.
    fun built(s: State, trail: List<Int> = s.trail): String {
        val rest = { from: Int -> trail.drop(from).joinToString("") { s.cells[it] } }
        if (trail.take(s.trail.size) != s.trail) return s.word.card.word.before[0] + rest(0)
        return LetterTiles.built(s.word) + rest(s.trail.size)
    }

    fun verdict(s: State) = LetterTiles.verdict(s.word)
}
