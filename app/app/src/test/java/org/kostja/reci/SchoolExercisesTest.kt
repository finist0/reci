package org.kostja.reci

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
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
        val rows = objects(json.getJSONArray("rows")).map {
            SchoolList.ColumnRow(it.getString("key"), it.getString("word"), strings(it.getJSONArray("meanings")), it.getString("example"), it.getString("exampleTr"))
        }
        val pool = SchoolExercises.poolOf(strings(json.getJSONArray("pool")), lang)
        fun questions(type: String, seed: Int) = SchoolExercises.questions(type, rows, lang, seed, pool)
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
    fun misspellingsFollowTheSlipsOfTheLanguageThenSwapsDropsAndDoubles() {
        for (c in arrays(fx.getJSONArray("misspellings"))) {
            assertEquals(c.getString(0), strings(c.getJSONArray(2)), SchoolExercises.misspellings(c.getString(0), c.getString(1)))
        }
    }

    private fun expected(q: JSONObject): SchoolExercises.Question = if (q.getString("type") == "snake") {
        SchoolExercises.Snake(q.getString("key"), q.getString("prompt"), q.getInt("size"), strings(q.getJSONArray("cells")), q.getInt("start"),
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
            assertEquals("${set.lang} $seed $type", objects(e.getJSONArray("items")).map(::expected) to e.getInt("skipped"), set.questions(type, seed))
        }
    }

    // What must hold whatever the seed.
    @Test
    fun everyQuestionHasOneRightOptionAllOptionsToldApartAndAWalkableSnake() {
        for (set in sets) for (seed in 1..200) for (type in SchoolExercises.TYPES) {
            val (items, skipped) = set.questions(type, seed)
            assertEquals(set.rows.size, items.size + skipped)
            assertEquals("a row is asked once", items.size, items.distinctBy { it.key }.size)
            for (q in items) {
                val at = "${set.lang} $type ${q.key} $seed"
                val row = set.rows.first { it.key == q.key }
                when (q) {
                    is SchoolExercises.Snake -> {
                        assertEquals(at, q.letters, q.path.map { q.cells[it] })
                        q.path.forEachIndexed { i, cell -> assertTrue(at, SchoolExercises.snakeStep(q, q.path.take(i), cell)) }
                        assertFalse("a cell is taken once", SchoolExercises.snakeStep(q, q.path, q.start))
                    }
                    is SchoolExercises.Choice -> {
                        assertTrue(at, q.options.size in (if (type == "spelling" || type == "blank") 4..4 else 2..4))
                        val keys = q.options.map { if (type == "meaning") it.lowercase() else SearchCore.fold(it, set.lang) }
                        assertEquals(at, keys.size, keys.distinct().size)
                        val right = q.options[q.answer]
                        when (type) {
                            "meaning" -> assertEquals(at, listOf(right), q.options.filter { o -> row.meanings.any { it.equals(o, true) } })
                            "blank" -> assertEquals(at, q.prompt.lowercase(), q.sentence.lowercase().replaceFirst(right.lowercase(), "…"))
                            else -> assertEquals(at, row.word, right)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun aSnakeTakesAnyPathThroughTheRightLetters() {
        val q = SchoolExercises.Snake("", "", 3, listOf("о", "к", "о", "к", "о", "x", "x", "x", "x"), 0, listOf(0, 1, 2), listOf("о", "к", "о"))
        assertTrue(SchoolExercises.snakeStep(q, emptyList(), 0))
        assertFalse("the marked cell first", SchoolExercises.snakeStep(q, emptyList(), 2))
        assertTrue(SchoolExercises.snakeStep(q, listOf(0), 3))
        assertTrue(SchoolExercises.snakeStep(q, listOf(0, 3), 4))
        assertFalse("a diagonal is no neighbour", SchoolExercises.snakeStep(q, listOf(0, 1), 3))
        assertFalse("a wrong letter", SchoolExercises.snakeStep(q, listOf(0, 1), 5))
    }
}
