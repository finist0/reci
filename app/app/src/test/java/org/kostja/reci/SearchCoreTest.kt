package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Deck
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.SearchCore
import org.kostja.reci.data.WordJson
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CancellationException

// The search core over the shared fixtures and the decks the app carries; Robolectric reads the cards.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SearchCoreTest {
    private val text = JSONObject(File("../../tests/search-text.json").readText())
    private val fx = JSONObject(File("../../tests/search-decks.json").readText())

    private fun rows(name: String) = text.getJSONArray(name).let { a -> List(a.length()) { a.getJSONArray(it) } }
    private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }

    private val decks = fx.getJSONArray("decks").let { a ->
        List(a.length()) { a.getJSONObject(it) }.map { Deck(it.getString("id"), it.getString("target"), it.getString("native"), "", "") }
    }

    private fun words(d: Deck, a: JSONArray) = List(a.length()) { WordJson.parse(a.getJSONObject(it).toString(), d)!! }

    private val indexes by lazy {
        decks.associate { d ->
            val g = fx.getJSONObject("grammar").optJSONArray(d.id)
            d.id to SearchCore.index(d, words(d, fx.getJSONObject("words").getJSONArray(d.id)), if (g == null) emptyList() else Grammar.parseAll(g.toString()))
        }
    }

    @Test
    fun textFoldsToTheStrictAndTheLooseKey() {
        for (r in rows("fold")) {
            val what = "${r.getString(0)} ${r.getString(1)}"
            assertEquals(what, r.getString(2), SearchCore.fold(r.getString(1), r.getString(0)))
            assertEquals(what, r.getString(3), SearchCore.loose(r.getString(2)))
        }
    }

    @Test
    fun aQueryInPlainLatinLettersIsLookedUpLoosely() {
        for (r in rows("plain")) assertEquals(r.getString(0), r.getBoolean(1), SearchCore.isPlain(r.getString(0)))
    }

    @Test
    fun theDirectionAUserLeftAnOlderChoiceOfTranslationsToo() {
        for (r in rows("dir")) {
            val stored = if (r.isNull(0)) null else r.getString(0)
            val legacy = if (r.isNull(1)) null else r.getBoolean(1)
            assertEquals(r.toString(), r.getString(4), SearchCore.effectiveDir(stored, legacy, r.getString(2), r.getString(3)))
        }
    }

    @Test
    fun theTypesLeftOutUnknownNamesPassedOverAndAllOfThemNone() {
        for (r in rows("off")) assertEquals(r.getString(0), strings(r.getJSONArray(1)), SearchCore.offTypes(r.getString(0)))
    }

    @Test
    fun aTranslationPartsIntoHeadwords() {
        for (r in rows("items")) assertEquals(r.getString(0), strings(r.getJSONArray(1)), SearchCore.items(r.getString(0)))
    }

    @Test
    fun aFieldMatchesWholeByItsStartOrByTheStartOfAWord() {
        for (r in rows("tiers")) {
            val what = "${r.getString(0)} / ${r.getString(1)}"
            assertEquals(what, r.getInt(2), SearchCore.titleTier(r.getString(0), r.getString(1)))
            assertEquals(what, r.getInt(3), SearchCore.textTier(r.getString(0), r.getString(1)))
        }
    }

    @Test
    fun plainLatinFindsBothWordsOfAPairByFrequencyAWordTypedAsWrittenOnlyItself() {
        val d = decks[0]
        val pairs = rows("pairs")
        assertTrue(pairs.size > 30)
        for (p in pairs) {
            val (key, a, b) = strings(p)
            assertNotEquals("$a $b", SearchCore.fold(a, "sr"), SearchCore.fold(b, "sr"))
            assertEquals(key, SearchCore.loose(SearchCore.fold(a, "sr")))
            assertEquals(key, SearchCore.loose(SearchCore.fold(b, "sr")))
            val card = { w: String, rank: Int -> WordJson.parse(JSONObject(mapOf("key" to w, "cyr" to w, "pos" to "noun", "rank" to rank)).toString(), d)!! }
            val ix = SearchCore.index(d, listOf(card(a, 1), card(b, 2)))
            val hits = { q: String -> SearchCore.run(listOf(ix), SearchCore.Settings(learn = "sr"), q).filter { it.lang == "sr" }.flatMap { it.hits } }
            assertEquals(key, listOf("sr-ru:$a", "sr-ru:$b"), hits(key))
            assertEquals(a, listOf("sr-ru:$a"), hits(a))
            assertEquals(b, listOf("sr-ru:$b"), hits(b))
            // In Latin letters with marks, as strict as in Cyrillic.
            for (w in listOf(a, b)) {
                val latin = SearchCore.fold(w, "sr")
                if (!SearchCore.isPlain(latin)) assertEquals(w, listOf("sr-ru:$w"), hits(latin))
            }
        }
    }

    @Test
    fun theSearchCasesOverTheSmallDecks() {
        val cases = JSONObject(File("../../tests/search.json").readText()).getJSONArray("cases")
        assertTrue(cases.length() > 30)
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val s = c.getJSONObject("settings")
            val settings = SearchCore.Settings(s.getString("learn"), s.getString("dir"), strings(s.getJSONArray("off")).toSet(), s.getBoolean("inText"), s.optBoolean("skipText"))
            val got = SearchCore.run(strings(c.getJSONArray("decks")).map { indexes.getValue(it) }, settings, c.getString("query"))
                .map { listOf(it.lang, it.type, it.total, it.hits) }
            val expect = c.getJSONArray("expect").let { a ->
                List(a.length()) { a.getJSONArray(it) }.map { listOf(it.getString(0), it.getString(1), it.getInt(2), strings(it.getJSONArray(3))) }
            }
            assertEquals(c.getString("name"), expect, got)
        }
    }

    // The decks the app carries: the data change, so no exact order, only what must hold.
    private fun real(id: String): SearchCore.Index {
        val a = JSONArray(File("src/main/assets/decks.json").readText())
        val o = List(a.length()) { a.getJSONObject(it) }.first { it.getString("id") == id }
        val d = Deck(id, o.getString("target"), o.getString("native"), o.getString("words"), o.optString("grammar"))
        val words = words(d, JSONArray(File("src/main/assets/${d.words}").readText()))
        val topics = if (d.grammar.isEmpty()) emptyList() else Grammar.parseAll(File("src/main/assets/${d.grammar}").readText())
        return SearchCore.index(d, words, topics)
    }

    @Test
    fun theDecksTheAppCarries() {
        var t = System.nanoTime()
        val srRu = real("sr-ru")
        val ruSr = real("ru-sr")
        val srEn = real("sr-en")
        println("index of three decks: ${(System.nanoTime() - t) / 1_000_000} ms")
        val sr = SearchCore.Settings(learn = "sr")
        fun first(ixs: List<SearchCore.Index>, q: String, settings: SearchCore.Settings = sr) =
            SearchCore.run(ixs, settings, q).firstOrNull { it.lang == "sr" && it.type == "words" }?.hits.orEmpty()
        for (q in listOf("kuca", "kuća", "кућа", "KUĆA")) assertEquals(q, "sr-ru:кућа", first(listOf(srRu), q).first())
        val sto = first(listOf(srRu), "sto")
        assertTrue("што before сто", sto.indexOf("sr-ru:што") in 0 until sto.indexOf("sr-ru:сто"))
        assertTrue("Cyrillic сто is strict", "sr-ru:што" !in first(listOf(srRu), "сто"))
        val dom = SearchCore.run(listOf(srRu, ruSr), sr, "дом")
        assertEquals("дом in both languages", listOf("sr", "ru"), dom.map { it.lang }.distinct())
        assertTrue("ru-sr:дом" in dom.first { it.lang == "ru" && it.type == "words" }.hits)
        assertTrue("an English query finds by the translations", "sr-en:бити" in SearchCore.run(listOf(srEn), sr.copy(dir = "en", inText = true), "to be").first().hits)
        assertTrue("and only with «Перевод»", SearchCore.run(listOf(srEn), sr.copy(dir = "en"), "to be").none { it.type == "words" })
        assertTrue("without «Перевод» a card is found by its own headword only", "sr-ru:кућа" !in dom.first { it.lang == "ru" && it.type == "words" }.hits)
        t = System.nanoTime()
        val all = SearchCore.run(listOf(srRu, ruSr), sr.copy(inText = true), "дом")
        println("first search in the text of two decks, folding it: ${(System.nanoTime() - t) / 1_000_000} ms")
        t = System.nanoTime()
        SearchCore.run(listOf(srRu, ruSr), sr.copy(inText = true), "кућ")
        println("next search in the text: ${(System.nanoTime() - t) / 1_000_000} ms")
        assertTrue("the text finds more", all.sumOf { it.total } > dom.sumOf { it.total })
    }

    @Test
    fun aSearchOffTheMainThreadStopsOnceCancelled() {
        val ix = real("sr-ru")
        val settings = SearchCore.Settings(learn = "sr", inText = true)
        var checks = 0
        assertTrue(SearchCore.run(listOf(ix), settings, "дом") { checks++ }.isNotEmpty())
        assertEquals("a check each 256 cards", ix.docs.size / 256, checks)
        assertThrows(CancellationException::class.java) {
            SearchCore.run(listOf(ix), settings, "дом") { throw CancellationException() }
        }
    }
}
