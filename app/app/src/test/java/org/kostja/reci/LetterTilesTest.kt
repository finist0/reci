package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.LetterTiles
import org.kostja.reci.data.LetterTiles.Tap
import org.kostja.reci.data.TypedAnswer
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The tiles a word is built from: the cases all three ports run, then words of the decks:
// ./gradlew testDebugUnitTest --tests org.kostja.reci.LetterTilesTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LetterTilesTest {
    private val fx = JSONObject(File("../../tests/letter-tiles.json").readText())

    private fun strings(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) { a.getString(it) }

    private fun arrays(a: JSONArray) = List(a.length()) { a.getJSONArray(it) }

    private fun objects(a: JSONArray) = List(a.length()) { a.getJSONObject(it) }

    private fun row(s: LetterTiles.State) = s.tiles.joinToString(" ") { it?.text.orEmpty() }

    private fun begin(o: JSONObject) = LetterTiles.start(
        o.getString("answer"), o.getString("lang"), o.getInt("seed"), strings(o.optJSONArray("meanings")), o.optString("native"),
        o.optBoolean("latin"), strings(o.optJSONArray("others")),
        if (o.has("deck")) arrays(fx.getJSONObject("decks").getJSONArray(o.getString("deck"))).map { it.getString(0) } else strings(o.optJSONArray("pool")),
        o.optInt("count", 8), o.optInt("longest", 4),
    )!!

    @Test
    fun aSeedAndTheTapsGiveTheTilesOfTheOtherPorts() {
        for (r in arrays(fx.getJSONArray("seeds"))) assertEquals(r.getString(0), r.getInt(1), LetterTiles.seedOf(r.getString(0)))
        for (c in objects(fx.getJSONArray("cases"))) {
            val start = c.getJSONObject("start")
            var s = begin(start)
            val what = start.toString()
            assertEquals(what, c.getString("tiles"), row(s))
            for (t in arrays(c.getJSONArray("taps"))) {
                val (next, how) = LetterTiles.tap(s, s.tiles[t.getInt(0)]!!.id, start.getInt("columns"))
                assertEquals(what, listOf(t.getString(1), t.getString(2), t.getString(3)), listOf(how?.name?.lowercase(), LetterTiles.built(next), row(next)))
                s = next
            }
            assertTrue(what, s.done)
            val v = LetterTiles.verdict(s)
            val verdict = c.getJSONArray("verdict")
            assertEquals(what, verdict.getString(0), v.kind.name.lowercase())
            // A near miss of the tiles is always one wrong tile.
            assertEquals(what, !verdict.isNull(1), s.slips == 1)
            assertEquals(what, arrays(verdict.getJSONArray(2)).map(::strings), v.diff.map { listOf(it.type.name.lowercase(), it.text) })
        }
    }

    // Builds a word to its end, taking now one, now another of the tiles that fit.
    private fun build(what: String, first: LetterTiles.State?, count: Int): LetterTiles.State {
        var s = checkNotNull(first) { what }
        var step = 0
        while (!s.done) {
            val tiles = s.tiles.filterNotNull()
            assertEquals("$what: ${row(s)}", count, tiles.map { it.text.replace('ё', 'е') }.toSet().size)
            val right = tiles.filter { LetterTiles.fits(s, it.text) }
            assertTrue("$what: nothing fits in ${row(s)}", right.isNotEmpty())
            val (next, how) = LetterTiles.tap(s, right[step++ % right.size].id, if (count == 8) 4 else 3)
            assertEquals(what, Tap.RIGHT, how)
            assertTrue(what, LetterTiles.built(next).length > LetterTiles.built(s).length)
            s = next
        }
        return s
    }

    @Test
    fun aRightTileIsAlwaysThereInWordsOfTheDecks() {
        val assets = File("src/main/assets")
        for (d in objects(JSONArray(File(assets, "decks.json").readText()))) {
            val lang = d.getString("target")
            val words = objects(JSONArray(File(assets, d.getString("words")).readText()))
                .filter { TypedAnswer.typeable(it.getString("cyr"), it.getString("pos"), lang) }
            assertTrue(d.getString("id"), words.size > 1000)
            for (i in words.indices step 7) {
                val answer = words[i].getString("cyr")
                val count = listOf(6, 8, 9)[i % 3]
                val s = LetterTiles.start(
                    answer, lang, LetterTiles.seedOf(words[i].getString("key")), strings(words[i].getJSONArray("meanings")), d.getString("native"),
                    latin = lang == "sr" && i % 2 == 1, count = count,
                )
                val built = LetterTiles.built(build(answer, s, count))
                assertEquals("$answer -> $built", TypedAnswer.Kind.RIGHT, TypedAnswer.check(built, answer, lang).kind)
            }
        }
    }

    @Test
    fun aRightTileIsAlwaysThereInWordsOfOtherLanguages() {
        val decks = fx.getJSONObject("decks")
        for (lang in decks.keys()) {
            val cards = arrays(decks.getJSONArray(lang))
            val pool = cards.map { it.getString(0) }
            for (c in cards) for (seed in 0 until 20) {
                val word = c.getString(0)
                build("$word ($seed)", LetterTiles.start(word, lang, seed, listOf(c.getString(1)), "en", pool = pool), 8)
            }
        }
    }

    @Test
    fun aDeckOfAFewWordsGivesNoTiles() {
        assertNull(LetterTiles.start("ねこ", "ja", 1, pool = listOf("ねこ", "みず")))
        assertNull(LetterTiles.start("123", "sr", 1))
        // Letters enough, but most of them start a synonym.
        assertNull(LetterTiles.start("lama", "de", 1, others = "bcdefghijk".map { "${it}o" }, pool = listOf("abcdefg", "hijklmno")))
    }

    @Test
    fun aWrongTileTappedTwiceIsOneMistake() {
        val start = LetterTiles.start("кућа", "sr", 1)!!
        val (first, second) = start.tiles.filterNotNull().filter { !LetterTiles.fits(start, it.text) }
        val (one, wrong) = LetterTiles.tap(start, first.id, 4)
        assertEquals(Tap.WRONG, wrong)
        assertEquals("", LetterTiles.built(one))
        val (same, again) = LetterTiles.tap(one, first.id, 4)
        assertEquals(Tap.AGAIN, again)
        assertEquals(TypedAnswer.Kind.NEAR, LetterTiles.verdict(same).kind)
        assertEquals(TypedAnswer.Kind.WRONG, LetterTiles.verdict(LetterTiles.tap(same, second.id, 4).first).kind)
        assertNull(LetterTiles.tap(same, 999, 4).second)
        // The state before a tap stays as it was.
        assertEquals(0, start.slips)
    }
}
