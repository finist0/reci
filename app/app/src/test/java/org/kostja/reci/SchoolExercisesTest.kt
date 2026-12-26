package org.kostja.reci

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.LetterTiles
import org.kostja.reci.data.SchoolExercises
import org.kostja.reci.data.SchoolList
import org.kostja.reci.data.SearchCore
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The exercises over a word list, by tests/school-exercises.json:
// ./gradlew testDebugUnitTest --tests '*SchoolExercisesTest'.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SchoolExercisesTest {
    private val fx = JSONObject(File("../../tests/school-exercises.json").readText())

    private fun objects(a: JSONArray) = List(a.length()) { a.getJSONObject(it) }
    private fun arrays(a: JSONArray) = List(a.length()) { a.getJSONArray(it) }
    private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }
    private fun ints(a: JSONArray) = List(a.length()) { a.getInt(it) }

    private inner class Lesson(val json: JSONObject) {
        val lang: String = json.getString("lang")
        val translation: String = json.getString("translation")
        val rows = objects(json.getJSONArray("rows")).map {
            SchoolList.ColumnRow(it.getString("key"), it.getString("word"), strings(it.getJSONArray("meanings")), it.getString("example"), it.getString("exampleTr"))
        }
        val pool = arrays(json.getJSONArray("pool")).map { it.getString(0) to strings(it.getJSONArray(1)) }
        val deck = SchoolExercises.Deck(rows, lang, SchoolExercises.Pool(pool, lang, translation))
        fun questions(type: String, seed: Int, only: List<String>? = null) =
            SchoolExercises.Pass(deck, type, seed, only).let { pass -> List(pass.total) { pass[it] } }

        fun parts(sense: String) = SchoolExercises.senseParts(sense, translation)

        // What a word means, over all its cards in the list and the dictionary.
        private val meant = (pool + rows.map { it.word to it.meanings } + deck.rows.mapNotNull { a -> a.form?.let { it to a.row.meanings } })
            .groupBy({ SearchCore.fold(it.first, lang) }) { it.second.flatMap { sense -> parts(sense) } }.mapValues { it.value.flatten().toSet() }
        fun senses(word: String) = meant.getValue(SearchCore.fold(word, lang))
    }
    private val sets = objects(fx.getJSONArray("sets")).map { Lesson(it) }

    @Test
    fun theNumbersOfASeedAreTheSameOnEveryPlatform() {
        val r = fx.getJSONObject("random")
        for ((seed, name) in listOf(0 to "seed0", 7 to "seed7")) {
            val random = SchoolExercises.Random(seed)
            val values = ints(r.getJSONArray(name))
            assertEquals(values, values.map { random.next(r.getInt("n")) })
        }
    }

    @Test
    fun aWordPartsIntoTheCellsOfAGridSerbianDigraphsInOneCell() {
        for (c in arrays(fx.getJSONArray("letters"))) {
            assertEquals(c.getString(0), c.optJSONArray(2)?.let(::strings), SchoolExercises.letters(c.getString(0), c.getString(1)))
        }
    }

    @Test
    fun theFieldGrowsWithTheWordAndLiesWhereTheScreenIsLow() {
        for (c in objects(fx.getJSONArray("fields"))) {
            val high = c.getInt("high")
            assertEquals(c.getInt("longest"), SchoolExercises.longestWord(high))
            for (f in arrays(c.getJSONArray("fields"))) {
                val field = if (f.length() > 1) f.getInt(1) to f.getInt(2) else null
                assertEquals("${f.getInt(0)} cells, $high rows", field, SchoolExercises.fieldFor(f.getInt(0), high))
            }
        }
    }

    @Test
    fun aPhraseIsDrawnWithItsSpacesInTheFieldTheScreenHasRoomFor() {
        for (c in objects(fx.getJSONArray("snakes"))) {
            val word = c.getString("word")
            val lang = c.getString("lang")
            val deck = SchoolExercises.Deck(listOf(SchoolList.ColumnRow("k", word, listOf("x"), "", "")), lang, SchoolExercises.Pool(emptyList(), lang, "ru"))
            val q = SchoolExercises.Pass(deck, "snake", c.getInt("seed"), high = c.getInt("high"))[0] as SchoolExercises.Snake
            assertEquals(word, expected(c.getJSONObject("question")), q)
            assertEquals("$word: no wrong space", q.letters.count(LetterTiles::isGap), q.cells.count(LetterTiles::isGap))
        }
    }

    @Test
    fun misspellingsFollowTheSlipsOfTheLanguageThenSwapsDropsAndDoubles() {
        for (c in arrays(fx.getJSONArray("misspellings"))) {
            assertEquals(c.getString(0), strings(c.getJSONArray(2)), SchoolExercises.misspellings(c.getString(0), c.getString(1)).toList())
        }
    }

    @Test
    fun aSenseIsComparedByItsPartsWithoutRemarks() {
        for (c in arrays(fx.getJSONArray("parts"))) assertEquals(c.getString(0), strings(c.getJSONArray(2)), SchoolExercises.senseParts(c.getString(0), c.getString(1)))
    }

    private fun expected(q: JSONObject): SchoolExercises.Question = if (q.getString("type") == "snake") {
        SchoolExercises.Snake(q.getString("key"), q.getString("prompt"), q.getInt("cols"), q.getInt("rows"), strings(q.getJSONArray("cells")), q.getInt("start"),
            ints(q.getJSONArray("path")), strings(q.getJSONArray("letters")))
    } else {
        SchoolExercises.Choice(q.getString("key"), q.getString("prompt"), strings(q.getJSONArray("options")), q.getInt("answer"),
            q.optString("sentence"), q.optString("translation"))
    }

    @Test
    fun aSeedMakesTheSameQuestionsAsTheFixture() {
        for (set in sets) for (s in objects(set.json.getJSONArray("seeds"))) for (type in SchoolExercises.TYPES) {
            val seed = s.getInt("seed")
            val e = s.getJSONObject("exercises").getJSONObject(type)
            assertEquals("${set.lang} $seed $type", objects(e.getJSONArray("items")).map(::expected), set.questions(type, seed))
            assertEquals(e.getInt("skipped"), set.rows.size - set.deck.asked(type).size)
        }
    }

    // What must hold whatever the seed.
    @Test
    fun everyQuestionHasOneRightOptionAllOptionsToldApartAndAWalkableSnake() {
        for (set in sets) for (seed in 1..200) for (type in SchoolExercises.TYPES) {
            val items = set.questions(type, seed)
            assertEquals("a row is asked once", items.size, items.distinctBy { it.key }.size)
            for (q in items) {
                val at = "${set.lang} $type ${q.key} $seed"
                val row = set.rows.first { it.key == q.key }
                when (q) {
                    is SchoolExercises.Snake -> {
                        assertEquals(at, q.cols * q.rows, q.cells.size)
                        assertEquals(at, q.letters, q.path.map { q.cells[it] })
                        assertEquals(at, q.start, q.path[0])
                        assertTrue(at, q.path.zipWithNext().all { (a, b) -> SchoolExercises.neighbours(a, b, q.cols) })
                        assertEquals("a cell is taken once", q.path.size, q.path.distinct().size)
                    }
                    is SchoolExercises.Choice -> {
                        assertTrue(at, q.options.size in (if (type == "spelling" || type == "blank") 4..4 else 2..4))
                        val keys = q.options.map { if (type == "meaning") it.lowercase() else SearchCore.fold(it, set.lang) }
                        assertEquals(at, keys.size, keys.distinct().size)
                        val right = q.options[q.answer]
                        val wrong = q.options - right
                        when (type) {
                            "meaning" -> {
                                assertTrue(at, right in row.meanings)
                                assertTrue("$at $wrong", wrong.none { o -> set.parts(o).any { it in set.senses(row.word) } })
                            }
                            "blank" -> {
                                assertEquals(at, q.prompt.lowercase(), q.sentence.lowercase().replaceFirst(right.lowercase(), "…"))
                                assertTrue("$at: the translation tells which of the fitting words is meant", q.translation.isNotEmpty())
                            }
                            else -> assertEquals(at, row.word, right)
                        }
                        if (type == "word" || type == "blank") {
                            val own = row.meanings.flatMap(set::parts).toSet()
                            assertTrue("$at: one of $wrong would be right too", wrong.none { o -> set.senses(o).any { it in own } })
                        }
                    }
                }
            }
        }
    }

    @Test
    fun theMistakesAreAskedAgainWithoutTheOtherWords() {
        val only = listOf("кућа", "џеп")
        for (type in SchoolExercises.TYPES) assertEquals(type, only, sets[0].questions(type, 5, only).map { it.key }.sorted())
    }

    // A deck whose reads are counted: what is asked of a row more than once is work over the deck.
    private class Counted<T>(private val list: List<T>) : AbstractList<T>() {
        var reads = 0
        override val size get() = list.size
        override fun get(index: Int): T {
            reads++
            return list[index]
        }
    }

    // The rows are read once, whatever is asked after, also when all the words share one sense as
    // in a deck whose part of speech was taken for the translation. The steps after that are
    // counted by the web test, over the same algorithm.
    @Test
    fun aLargeDeckIsReadOnceAndAQuestionIsMadeWhenItIsAsked() {
        val syllables = "ba ce di fo gu ka le mi no pu".split(' ')
        fun name(i: Int) = i.toString().padStart(5, '0').map { syllables[it - '0'] }.joinToString("")
        for (shared in listOf(null, "сущ.")) {
            val rows = Counted(List(4000) { i ->
                SchoolList.ColumnRow("k$i", name(i), if (shared == null) listOf("смысл $i", "значение $i") else listOf(shared), "Ovo je [${name(i)}a] ovde.", "Это $i")
            })
            val deck = SchoolExercises.Deck(rows, "sr", SchoolExercises.Pool(emptyList(), "sr", "ru"))
            for (type in SchoolExercises.TYPES) {
                val fit = if (shared == null || type == "spelling" || type == "snake") rows.size else 0
                val pass = SchoolExercises.Pass(deck, type, 3)
                assertEquals("$shared $type", fit, pass.total)
                if (fit > 0) assertEquals(10, List(10) { pass[it].key }.distinct().size)
            }
            assertEquals(rows.size, rows.reads)
        }
    }
}
