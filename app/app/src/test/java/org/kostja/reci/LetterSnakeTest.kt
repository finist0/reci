package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.LetterSnake
import org.kostja.reci.data.LetterSnake.Lift
import org.kostja.reci.data.LetterTiles
import org.kostja.reci.data.SchoolExercises
import org.kostja.reci.data.TypedAnswer
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The word of a card drawn through a field of letters: the cases all three ports run, then words
// of the decks:
// ./gradlew testDebugUnitTest --tests org.kostja.reci.LetterSnakeTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LetterSnakeTest {
    private val fx = JSONObject(File("../../tests/letter-snake.json").readText())
    private val pools = JSONObject(File("../../tests/letter-tiles.json").readText()).getJSONObject("decks")

    private fun strings(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) { a.getString(it) }

    private fun ints(a: JSONArray) = List(a.length()) { a.getInt(it) }

    private fun arrays(a: JSONArray) = List(a.length()) { a.getJSONArray(it) }

    private fun objects(a: JSONArray) = List(a.length()) { a.getJSONObject(it) }

    private fun begin(o: JSONObject) = LetterSnake.start(
        o.getString("answer"), o.getString("lang"), o.getInt("seed"), strings(o.optJSONArray("meanings")), o.optString("native"),
        o.optBoolean("latin"), strings(o.optJSONArray("others")),
        if (o.has("deck")) arrays(pools.getJSONArray(o.getString("deck"))).map { it.getString(0) } else strings(o.optJSONArray("pool")),
        o.optInt("rows", 5), o.optInt("longest", 3), o.optBoolean("phrase"),
    )

    private fun middle(s: LetterSnake.State, c: Int) = c % s.cols + 0.5 to c / s.cols + 0.5

    private fun drag(s: LetterSnake.State, points: List<Pair<Double, Double>>) =
        points.drop(1).fold(LetterSnake.press(s, points[0].first, points[0].second)!!) { line, (x, y) -> LetterSnake.follow(s, line, x, y) }

    private fun through(s: LetterSnake.State, vararg cells: Int) = drag(s, cells.map { middle(s, it) })

    private fun tap(s: LetterSnake.State, cell: Int) = LetterSnake.lift(s, LetterSnake.pressCell(s, cell))

    // A field given by hand.
    private fun field(word: String, cells: String, start: Int = 0) =
        LetterSnake.fromField(SchoolExercises.Snake("", "", 3, 3, cells.map { it.toString() }, start, emptyList(), word.map { it.toString() }), "sr")

    @Test
    fun aSeedAndTheStrokesGiveTheFieldAndTheLineOfTheOtherPorts() {
        for (c in objects(fx.getJSONArray("cases"))) {
            val what = c.getJSONObject("start").toString()
            val first = begin(c.getJSONObject("start"))
            if (c.optBoolean("none")) {
                assertNull(what, first)
                continue
            }
            var s = first!!
            assertEquals(what, listOf(c.getInt("cols"), c.getInt("rows"), strings(c.getJSONArray("cells")), ints(c.getJSONArray("laid"))),
                listOf(s.cols, s.rows, s.cells, s.laid))
            for (t in arrays(c.getJSONArray("strokes"))) {
                val line = drag(s, arrays(t.getJSONArray(0)).map { it.getDouble(0) to it.getDouble(1) })
                val (next, how) = LetterSnake.lift(s, line)
                assertEquals(what, listOf(ints(t.getJSONArray(1)), t.getString(2), ints(t.getJSONArray(3)), t.getString(4)),
                    listOf(line.trail, how.name.lowercase(), next.trail, LetterSnake.built(next)))
                s = next
            }
            assertTrue(what, s.done)
            val v = LetterSnake.verdict(s)
            val verdict = c.getJSONArray("verdict")
            assertEquals(what, verdict.getString(0), v.kind.name.lowercase())
            assertEquals(what, !verdict.isNull(1), s.slips == 1)
            assertEquals(what, arrays(verdict.getJSONArray(2)).map(::strings), v.diff.map { listOf(it.type.name.lowercase(), it.text) })
        }
    }

    @Test
    fun theWordsOfTheDecksLieInTheirFields() {
        val assets = File("src/main/assets")
        for (d in objects(JSONArray(File(assets, "decks.json").readText()))) {
            val lang = d.getString("target")
            val all = objects(JSONArray(File(assets, d.getString("words")).readText()))
            val words = all.filter { TypedAnswer.typeable(it.getString("cyr"), it.getString("pos"), lang) } + all.filter { it.getString("pos") == "phrase" }
            for ((i, w) in words.filterIndexed { i, _ -> i % 7 == 0 }.withIndex()) {
                val answer = w.getString("cyr")
                val phrase = w.getString("pos") == "phrase"
                val rows = listOf(5, 4, 3)[i % 3]
                val longest = listOf(18, 14, 9)[i % 3]
                val s = LetterSnake.start(
                    answer, lang, LetterTiles.seedOf(w.getString("key")), strings(w.getJSONArray("meanings")), d.getString("native"),
                    latin = lang == "sr" && i % 2 == 1, rows = rows, phrase = phrase,
                )
                if (s == null) {
                    val long = if (phrase) answer.count { it.isLetter() || it == ' ' || it == '-' } > longest else rows == 3
                    assertTrue(answer, answer.count(Char::isLetter) < 4 || long)
                    continue
                }
                val lying = rows < 5
                val field = when {
                    s.laid.size <= 5 -> 3 to 3
                    s.laid.size <= 9 -> if (lying) 5 to 3 else 3 to 5
                    lying -> 5 to 4
                    else -> (if (s.laid.size <= 14) 4 else 5) to 5
                }
                assertEquals(answer, field, s.cols to s.rows)
                assertEquals(answer, s.cols * s.rows, s.cells.size)
                assertTrue("$answer: a space among the wrong cells", s.cells.indices.all { it in s.laid || !LetterTiles.isGap(s.cells[it]) })
                assertTrue("$answer: wrong letters", s.cells.size - s.laid.size >= 4)
                assertTrue(answer, s.laid.zipWithNext().all { (a, b) -> SchoolExercises.neighbours(a, b, s.cols) })
                assertEquals(answer, s.laid[0], s.first)
                val line = through(s, *s.laid.toIntArray())
                assertEquals(answer, s.laid, line.trail)
                val (done, _) = LetterSnake.lift(s, line)
                assertTrue(answer, done.done && LetterSnake.verdict(done).kind == TypedAnswer.Kind.RIGHT)
                assertEquals(answer, TypedAnswer.Kind.RIGHT, TypedAnswer.check(LetterSnake.built(done), answer, lang).kind)
            }
        }
    }

    @Test
    fun wordsWithNothingToLayOutGetNoField() {
        // With its first letter given, a word of three leaves nothing to look for.
        assertNull(LetterSnake.start("сат", "sr", 1))
        assertNull(LetterSnake.start("ねこ", "ja", 1, pool = listOf("ねこ", "みず")))
        assertNull(LetterSnake.start("достопримечательность", "ru", 1, rows = 3, longest = 1))
    }

    private fun phrase(text: String, rows: Int = 5, seed: Int = 5) = LetterSnake.start(text, "sr", seed, rows = rows, phrase = true)

    @Test
    fun aPhraseLiesLetterByLetterWithItsSpacesInCellsOfTheirOwn() {
        val s = phrase("бог те видео")!!
        assertEquals(Triple(4, 5, "бог те видео".map { it.toString() }), Triple(s.cols, s.rows, s.laid.map { s.cells[it] }))
        val lying = phrase("бог те видео", 4)!!
        assertEquals(Triple(5, 4, 12), Triple(lying.cols, lying.rows, lying.laid.size))
        assertNull(phrase("бог те видео", 3))
        // Eighteen cells and nineteen.
        assertEquals(5, phrase("хвала на поклонима")!!.cols)
        assertNull(phrase("хвала на поклонима ј"))
        assertNull(phrase("бог (" + "а".repeat(100) + ")"))
        assertEquals(10, phrase("из-за тебе")!!.laid.size)
        // The dash and the comma are written, the space after the comma is drawn.
        for (text in listOf("да, хвала", "не — хвала", "Како си?")) {
            val x = phrase(text)!!
            val (done, _) = LetterSnake.lift(x, through(x, *x.laid.toIntArray()))
            assertEquals(text, LetterSnake.built(done))
            assertEquals(text, TypedAnswer.Kind.RIGHT, LetterSnake.verdict(done).kind)
        }
    }

    @Test
    fun aLineThatForgetsTheSpaceFindsNothingToGoOnWith() {
        for (seed in 1..300) {
            val s = phrase("бог те видео", seed = seed)!!
            for (k in listOf(2, 5)) for (c in s.cells.indices) if (SchoolExercises.neighbours(c, s.laid[k], s.cols))
                assertNotEquals("$seed: ${s.cells}", s.cells[s.laid[k + 2]], s.cells[c])
        }
    }

    @Test
    fun aPairOfLatinLettersTakesOneCell() {
        val s = LetterSnake.start("љубав", "sr", 3, latin = true)!!
        assertEquals(listOf("lj", "u", "b", "a", "v"), s.laid.map { s.cells[it] })
    }

    @Test
    fun theRightBeginningStaysAndTheFirstWrongLetterGoesWithAllAfterIt() {
        val base = field("кућа", "хкеоучећа", 1)
        val (one, wrong) = LetterSnake.lift(base, through(base, 1, 4, 3))
        assertEquals(listOf(Lift.WRONG, listOf(1, 4), "ку", setOf(3), 1), listOf(wrong, one.trail, LetterSnake.built(one), one.tried, one.slips))
        assertEquals(TypedAnswer.Kind.NEAR, LetterSnake.verdict(one).kind)
        // The same letter at the same place is one mistake still.
        val (same, again) = tap(one, 3)
        assertEquals(listOf(Lift.AGAIN, 1, listOf(1, 4)), listOf(again, same.slips, same.trail))
        val (two, second) = tap(same, 5)
        assertEquals(Lift.WRONG to 2, second to two.slips)
        assertEquals(TypedAnswer.Kind.WRONG, LetterSnake.verdict(two).kind)
        // A line begun elsewhere takes nothing from the beginning found, and is no mistake.
        val (after, elsewhere) = tap(two, 8)
        assertEquals(listOf(Lift.ELSEWHERE, 2, listOf(1, 4)), listOf(elsewhere, after.slips, after.trail))
    }

    @Test
    fun backOverACellTakesTheLastOffAndSoDoesATapOnIt() {
        val base = field("кућа", "куоаћчеха")
        assertEquals(listOf(0, 1), through(base, 0, 1, 2, 1).trail)
        assertEquals(listOf(0), through(base, 0, 1, 0).trail)
        val s = LetterSnake.lift(base, through(base, 0, 1)).first
        assertEquals(listOf(0), tap(s, 1).first.trail)
        assertEquals(emptyList<Int>(), tap(tap(s, 1).first, 0).first.trail)
        // On an earlier cell it cuts the line there.
        assertEquals(listOf(0) to 0, tap(s, 0).first.let { it.trail to it.slips })
        // Down on the last cell and on: no cell is lost.
        assertEquals(Lift.WRONG, LetterSnake.lift(s, through(s, 1, 2)).second)
    }

    @Test
    fun aFingerTakesTheCellsItGoesThroughNotThoseItOnlyTouches() {
        val s = field("кућа", "куоачћеха")
        fun line(vararg points: Pair<Double, Double>) = drag(s, points.toList()).trail
        // One long move is all the cells on its way, also along the edge of the next row.
        assertEquals(listOf(0, 1, 2), line(0.5 to 0.5, 2.5 to 0.5))
        assertEquals(listOf(0, 1, 2), line(0.5 to 0.8, 2.5 to 0.8))
        assertEquals(listOf(0, 3), line(0.5 to 0.5, 0.95 to 0.5, 0.95 to 1.1, 0.5 to 1.5))
        // A corner cut on one side of it takes the cell of that side; straight through the corner none.
        assertEquals(listOf(0, 1, 4), line(0.5 to 0.5, 1.2 to 0.8, 1.5 to 1.5))
        assertEquals(listOf(0, 3, 4), line(0.5 to 0.5, 0.8 to 1.2, 1.5 to 1.5))
        assertEquals(listOf(0), line(0.5 to 0.5, 1.5 to 1.5))
        // Out of the field and back into a neighbour.
        assertEquals(listOf(0, 1), line(0.5 to 0.5, 0.5 to -2.0, 1.5 to -2.0, 1.5 to 0.5))
        assertNull(LetterSnake.press(s, -0.1, 1.0))
        // A cell is taken once.
        assertEquals(listOf(0, 1, 4, 3), through(s, 0, 1, 4, 3, 0).trail)
    }

    @Test
    fun aRightBeginningThatLeadsNowhereIsNoTrap() {
        // м, а and the wrong м: no а beside it is left, so no letter there can be a mistake.
        val base = field("мама", "имаатмсми", 1)
        val (s, how) = LetterSnake.lift(base, through(base, 1, 2, 5, 8))
        assertEquals(listOf(Lift.AGAIN, listOf(1, 2, 5), 0), listOf(how, s.trail, s.slips))
        val (back, _) = tap(s, 5)
        assertEquals(listOf(1, 2) to "ма", back.trail to LetterSnake.built(back))
    }

    @Test
    fun anyWayThroughTheRightLettersIsTheWord() {
        val s = field("око", "окоокохха", 3)
        assertFalse(LetterSnake.lift(s, through(s, 3, 4, 1)).first.done)
        assertTrue(LetterSnake.lift(s, through(s, 3, 4, 5)).first.done)
        // The word is there before the finger is lifted.
        assertTrue(LetterSnake.complete(s, listOf(3, 4, 5)))
        assertFalse(LetterSnake.complete(s, listOf(3, 4)))
    }

    @Test
    fun aMarkedStartIsTheOnlyOne() {
        val s = field("око", "окоокхххх")
        assertEquals(s to Lift.ELSEWHERE, tap(s, 2))
        assertEquals(s to Lift.ELSEWHERE, LetterSnake.lift(s, through(s, 2, 1, 0)))
        assertEquals(Lift.RIGHT, tap(s, 0).second)
    }

    @Test
    fun theWordOfAnotherCardWithThisTranslationIsNoMistake() {
        val s = field("кућа", "кућосаеха").let {
            val card = it.word.card
            val other = LetterTiles.Line(LetterTiles.Letters(listOf("к", "о", "с"), listOf("к", "о", "с"), listOf("", "", ""), ""))
            val also = LetterTiles.Card(card.lang, card.latin, card.word, card.alphabet, card.pool, card.rules, card.marks, listOf(other), card.sisters)
            LetterSnake.State(LetterTiles.State(also, 0, 0), 3, 3, it.cells, it.laid, it.first)
        }
        val (after, how) = LetterSnake.lift(s, through(s, 0, 3, 4))
        assertEquals(Lift.AGAIN, how)
        assertSame(s, after)
    }
}
