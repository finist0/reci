package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.GrammarLinks
import org.kostja.reci.data.Word
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// Which topics a word card links to: every case of tests/grammar-links.json.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GrammarLinksTest {
    private val fixture = JSONObject(File("../../tests/grammar-links.json").readText())

    private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }

    private fun word(o: JSONObject) = Word(
        o.getString("key"), o.getString("cyr"), "", o.getString("pos"), o.getString("gram"), "", "", "",
        emptyList(), 1, "basic", 0, emptyList(), emptyList(), emptyList(), emptyList(), "",
    )

    private val cases = fixture.getJSONArray("cases").let { a -> List(a.length()) { a.getJSONObject(it) } }

    private fun topicsOf(target: String) = fixture.getJSONObject("topics").optJSONArray(target)?.let { strings(it) }.orEmpty()

    private fun links(c: JSONObject, has: (String) -> Boolean): GrammarLinks =
        Grammar.linksOf(c.getString("target"), word(c.getJSONObject("word")), c.getBoolean("table"), has)

    @Test
    fun theGenderOfEveryLabel() {
        val all = fixture.getJSONArray("gender")
        assertTrue(all.length() > 10)
        for (i in 0 until all.length()) {
            val (gram, gender) = strings(all.getJSONArray(i))
            assertEquals(gram, gender, Grammar.gender(gram))
        }
    }

    @Test
    fun theLinksOfEveryCase() {
        assertTrue(cases.size > 40)
        for (c in cases) {
            val present = c.optJSONArray("present")?.let { strings(it) } ?: topicsOf(c.getString("target"))
            val got = links(c, present::contains)
            val name = c.getString("name")
            assertEquals(name, if (c.isNull("inline")) null else c.getString("inline"), got.inline)
            assertEquals(name, strings(c.getJSONArray("links")), got.links)
            assertEquals(name, strings(c.getJSONArray("formsLinks")), got.formsLinks)
        }
    }

    @Test
    fun aReferenceWithoutTopicsLinksNothing() {
        for (c in cases) {
            val got = links(c) { false }
            assertNull(c.getString("name"), got.inline)
            assertTrue(c.getString("name"), got.links.isEmpty())
            assertTrue(c.getString("name"), got.formsLinks.isEmpty())
        }
    }

    // A Serbian card never links a Russian topic, nor the other way round.
    @Test
    fun theTopicsOfAnotherLanguageAreNeverLinked() {
        for (c in cases) {
            val target = c.getString("target")
            val own = topicsOf(target).toSet()
            val got = links(c) { true }
            for (id in listOfNotNull(got.inline) + got.links + got.formsLinks) assertTrue("${c.getString("name")}: $id", id in own)
        }
    }
}
