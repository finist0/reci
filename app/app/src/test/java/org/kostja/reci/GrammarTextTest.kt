package org.kostja.reci

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.GrammarSegment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// How the reference shows its text: every case of tests/grammar-text.json.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GrammarTextTest {
    private val fixture = JSONObject(File("../../tests/grammar-text.json").readText())

    private fun cases(name: String) = fixture.getJSONArray(name).let { a -> List(a.length()) { a.getJSONObject(it) } }

    private class Args(c: JSONObject) {
        val target: String = c.getString("target")
        val native: String = c.getString("native")
        val latin = c.getBoolean("latin")
        val accent = c.getInt("accent")
        val keep = c.getBoolean("keep")
    }

    private fun segments(text: String, a: Args) = Grammar.segments(text, a.target, a.native, a.latin, a.accent, a.keep)

    @Test
    fun theTextOfEveryCase() {
        val all = cases("text")
        assertTrue(all.size > 20)
        for (c in all) {
            val out = c.getJSONArray("out")
            val want = List(out.length()) { i ->
                val s = out.getJSONObject(i)
                GrammarSegment(s.getString("k")[0], s.getString("t"), s.optBoolean("b"))
            }
            assertEquals(c.getString("name"), want, segments(c.getString("in"), Args(c)))
        }
    }

    @Test
    fun theExamplesOfEveryCase() {
        val all = cases("ex")
        assertTrue(all.isNotEmpty())
        for (c in all) {
            val a = Args(c)
            val b = Grammar.parseBlock(c.getJSONObject("block"))
            val (first, second) = Grammar.exLines(b, a.target, a.native, a.latin, a.accent, a.keep)
            assertEquals(c.getString("name") + ": first", c.getString("first"), first)
            assertEquals(c.getString("name") + ": second", c.getString("second"), second)
            assertEquals(c.getString("name") + ": say", c.getString("say"), Grammar.say(b, a.target))
        }
    }

    @Test
    fun theTitlesOfEveryCase() {
        val all = cases("title")
        assertTrue(all.isNotEmpty())
        for (c in all) {
            val a = Args(c)
            assertEquals(c.getString("name"), c.getString("out"), Grammar.title(c.getString("in"), a.target, a.native, a.latin, a.accent, a.keep))
        }
    }

    @Test
    fun anEmptySegmentIsNeverMade() {
        for (c in cases("text")) {
            for (s in segments(c.getString("in"), Args(c))) assertTrue(c.getString("name"), s.text.isNotEmpty())
        }
    }

    @Test
    fun anEnglishExampleIsReadFromItsOwnField() {
        val b = Grammar.parseBlock(JSONObject("""{"type":"ex","sr":"[Кућа].","ru":"Дом.","en":"A house."}"""))
        assertEquals("A house.", b.en)
        assertEquals("[Кућа]." to "Дом.", Grammar.exLines(b, "sr", "ru", false, 0, false))
        assertEquals("[Кућа]." to "A house.", Grammar.exLines(b, "sr", "en", false, 0, false))
        assertEquals("A house." to "", Grammar.exLines(b, "en", "xx", true, 0, false))
    }
}
