package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Forms
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The stored tables of pronouns and numerals by tests/forms-stored.json, which
// web/tests/forms.test.mjs and ReciCore's FormsStoredTests run too, and the stored block of
// assets/forms.json against both Serbian decks.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FormsStoredTest {
    companion object {
        private val fixture = JSONObject(File("../../tests/forms-stored.json").readText())
        private val json = File("src/main/assets/forms.json").readText()
        private val data = Forms.StoredData.parse(json)

        private fun cards(file: String): List<JSONObject> {
            val a = JSONArray(File("src/main/assets/$file").readText())
            return (0 until a.length()).map { a.getJSONObject(it) }
        }
    }

    // A cell as the fixture writes it: its lines, each the forms and the note, joined by " ~ ",
    // and *n where it spans n columns.
    private fun cell(c: Forms.StoredCell) =
        (if (c.lines.isEmpty()) "-" else c.lines.joinToString(" ~ ") { l -> l.text + if (l.note.isEmpty()) "" else " " + l.note }) +
            if (c.span > 1) " *${c.span}" else ""

    // A table as the fixture writes it: a line for a section, then a line for each row.
    private fun shown(tb: Forms.StoredTable) = tb.sections.flatMap { s ->
        listOf("${s.id} | ${s.title ?: "-"} | ${s.head.joinToString(", ").ifEmpty { "-" }}") +
            s.rows.map { r -> "${r.label}: ${r.cells.joinToString(" | ") { cell(it) }}" }
    }

    @Test
    fun eachCardOfTheFixtureGetsItsStoredTableAndRemark() {
        val tables = fixture.getJSONArray("tables")
        for (i in 0 until tables.length()) {
            val c = tables.getJSONObject(i)
            val card = c.getJSONObject("card")
            val tb = Forms.pronounTable(card.getString("pos"), card.getString("cyr"), data)
            val want = c.optJSONArray("table")?.let { a -> (0 until a.length()).map { a.getString(it) } }
            assertEquals(card.getString("cyr"), want, tb?.let { shown(it) })
            val note = if (c.isNull("note")) null else c.getString("note")
            assertEquals(card.getString("cyr"), note, tb?.note?.let { "${it.id}: ${it.example}" })
        }
    }

    @Test
    fun everyStoredTableNamesACardOfBothSerbianDecksAndGivesEachCaseOnce() {
        val decks = listOf(cards("words.json"), cards("words-sr-en.json"))
        for ((pos, set) in listOf("pron" to data.pronouns, "num" to data.numerals)) {
            for ((word, e) in set) {
                for (deck in decks) assertTrue("$word has no card", deck.any { it.getString("pos") == pos && it.getString("cyr") == word })
                val rows = e.filterKeys { it != "note" && it != "living" }
                assertTrue(word, rows.isNotEmpty() && rows.values.all { it.split(" ").size == Forms.CASES.size })
                assertTrue("$word: all three genders", listOf("n", "f").all { (it in e) == ("m" in e) } && listOf("nPl", "fPl").all { (it in e) == ("mPl" in e) })
                assertTrue("$word: living without the masculine", "living" !in e || "m" in e)
                assertTrue("$word: note", e["note"]?.let { it in data.lang.notes } ?: true)
                val tb = Forms.pronounTable(pos, word, data)!!
                for (s in tb.sections) {
                    assertTrue(word, s.rows.isNotEmpty())
                    for (r in s.rows) assertEquals(word, maxOf(s.head.size, 1), r.cells.sumOf { it.span })
                }
            }
        }
    }
}
