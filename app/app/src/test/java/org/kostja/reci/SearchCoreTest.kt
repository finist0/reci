package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Deck
import org.kostja.reci.data.Example
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Ijekavian
import org.kostja.reci.data.SearchCore
import org.kostja.reci.data.Stem
import org.kostja.reci.data.Word
import org.kostja.reci.data.WordIndex
import org.kostja.reci.data.WordJson
import org.kostja.reci.data.importedExamples
import org.kostja.reci.data.importedSenses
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
    fun eachDeckIsSearchedAlongWithItsMirrorElseWithTheDeckOfTheSameTranslations() {
        val p = text.getJSONObject("paired")
        val listed = p.getJSONArray("decks").let { a ->
            List(a.length()) { a.getJSONObject(it) }.map { Deck(it.getString("id"), it.getString("target"), it.getString("native"), "", "") }
        }
        for (r in p.getJSONArray("cases").let { a -> List(a.length()) { a.getJSONArray(it) } }) {
            val paired = SearchCore.pairedDeck(listed.first { it.id == r.getString(0) }, listed)
            assertEquals(r.getString(0), if (r.isNull(1)) null else r.getString(1), paired?.id)
        }
        // The decks the app carries.
        val a = JSONArray(File("src/main/assets/decks.json").readText())
        val all = List(a.length()) { a.getJSONObject(it) }.map { Deck(it.getString("id"), it.getString("target"), it.getString("native"), "", "") }
        for (d in all) {
            val paired = SearchCore.pairedDeck(d, all)!!
            assertNotEquals(d.id, d.target, paired.target)
            assertEquals("${d.id} and ${paired.id} go together", d.id, SearchCore.pairedDeck(paired, all)?.id)
        }
    }

    @Test
    fun aDirectionLooksInThePairAndTheOtherOneInItsMirrorToo() {
        val listed = text.getJSONObject("paired").getJSONArray("decks").let { a ->
            List(a.length()) { a.getJSONObject(it) }.map { Deck(it.getString("id"), it.getString("target"), it.getString("native"), "", "") }
        }
        for (r in rows("searched")) {
            val pair = listed.first { it.id == r.getString(0) }
            assertEquals(r.toString(), strings(r.getJSONArray(2)), SearchCore.searchedDecks(pair, r.getString(1), listed).map { it.id })
        }
        for (r in rows("pair")) {
            val stored = if (r.isNull(0)) null else r.getString(0)
            assertEquals(r.toString(), r.getString(2), SearchCore.searchPair(stored, listed.first { it.id == r.getString(1) }, listed).id)
        }
    }

    // The text with ⟦ ⟧ around the spans of marks().
    private fun marked(text: String, spans: List<IntRange>) = buildString {
        var at = 0
        for (r in spans) {
            append(text, at, r.first).append('⟦').append(text, r.first, r.last + 1).append('⟧')
            at = r.last + 1
        }
        append(text, at, text.length)
    }

    @Test
    fun whatWasSearchedIsMarkedInATextAsTheSearchFoldsIt() {
        val cases = rows("marks")
        assertTrue(cases.size > 30)
        for (r in cases) {
            val langs = strings(r.getJSONArray(2))
            val spans = SearchCore.marks(r.getString(0), r.getString(1), langs, r.getBoolean(4), r.getString(3))
            // The braces of the parts in the other language are not shown.
            assertEquals(r.toString(), r.getString(5), marked(r.getString(0).replace(Regex("""\{([^}]*)\}"""), "$1"), spans))
            for (i in 1 until spans.size) assertTrue("apart and in order", spans[i - 1].last + 1 < spans[i].first)
        }
    }

    @Test
    fun eachWordASearchFindsInAFieldIsMarkedInItAndNoneItDoesNotFind() {
        // A field of the small decks found by a query of the cases, in a direction or both, is
        // marked by it, at the start of a word; one it is not found in is not. One letter finds a
        // headword only, and marks only it.
        for (d in decks.take(2)) {
            for (w in words(d, fx.getJSONObject("words").getJSONArray(d.id))) {
                val both = listOf(d.native, d.target)
                // The meanings of a comparison or a note are no text of it the search looks in.
                val meanings = if (w.pos == "compare" || w.pos == "note") emptyList() else w.meanings
                val fields = listOf(Triple(w.cyr, if (w.pos == "note") both else listOf(d.target), true)) +
                    meanings.map { Triple(it, both, false) } +
                    w.examples.flatMap { listOf(Triple(it.text, listOf(d.target), false), Triple(it.tr, both, false)) } +
                    Triple(w.note, both, false)
                for (q in listOf("kuc", "кућ", "дом", "sam", "ко", "к", "k", "д", "doma", "cizm", "malc", "малч", "ti", "šč", "eto")) {
                    for (dir in listOf("", d.target, d.native)) {
                        val settings = SearchCore.Settings(learn = d.target, dir = dir, inText = true)
                        val found = SearchCore.run(listOf(SearchCore.index(d, listOf(w))), settings, q).isNotEmpty()
                        val marked = fields.filter { (f, langs, head) -> SearchCore.marks(f, q, langs, head, dir, d.target).isNotEmpty() }
                        assertEquals("${w.key} / $q / $dir", found, marked.isNotEmpty())
                        if (q.codePointCount(0, q.length) == 1) assertTrue("${w.key} / $q: the headword only", marked.all { it.third })
                    }
                }
            }
        }
    }

    @Test
    fun theSearchLettersShowTheAlphabetOfTheLastLetterTypedElseOfTheKeyboard() {
        for (r in rows("keys")) {
            val layout = if (r.isNull(0)) null else r.getString(0)
            val last = if (r.isNull(2)) "" else r.getString(2)
            assertEquals(r.toString(), r.getString(3), SearchCore.keyAlphabet(layout, r.getString(1), last))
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

    // Runs the search cases of a fixture over the small decks: the decks of a case listed, or
    // those the screen looks in for its pair and direction.
    private fun runCases(cases: JSONArray) {
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val s = c.getJSONObject("settings")
            val settings = SearchCore.Settings(s.getString("learn"), s.getString("dir"), strings(s.getJSONArray("off")).toSet(), s.getBoolean("inText"), s.optBoolean("skipText"))
            val ids = if (c.has("pair")) SearchCore.searchedDecks(decks.first { it.id == c.getString("pair") }, settings.dir, decks).map { it.id }
            else strings(c.getJSONArray("decks"))
            val got = SearchCore.run(ids.map { indexes.getValue(it) }, settings, c.getString("query"))
                .map { listOf(it.lang, it.type, it.total, it.hits) }
            val expect = c.getJSONArray("expect").let { a ->
                List(a.length()) { a.getJSONArray(it) }.map { listOf(it.getString(0), it.getString(1), it.getInt(2), strings(it.getJSONArray(3))) }
            }
            assertEquals(c.getString("name"), expect, got)
        }
    }

    @Test
    fun theSearchCasesOverTheSmallDecks() {
        val cases = JSONObject(File("../../tests/search.json").readText()).getJSONArray("cases")
        assertTrue(cases.length() > 30)
        runCases(cases)
    }

    private val ru = JSONObject(File("../../tests/search-ru.json").readText())

    private fun ruRows(name: String) = ru.getJSONArray(name).let { a -> List(a.length()) { a.getJSONArray(it) } }

    @Test
    fun russianOnASerbianKeyboardTheSoftKeyOfAFieldAndTheRussianKeyOfAQuery() {
        for (r in ruRows("soft")) assertEquals(r.getString(0), r.getString(1), SearchCore.ruSoft(r.getString(0)))
        for (r in ruRows("query")) assertEquals(r.getString(0), r.getString(1), SearchCore.ruQuery(r.getString(0)))
    }

    @Test
    fun russianOnASerbianKeyboardTheSearchCases() = runCases(ru.getJSONArray("cases"))

    @Test
    fun russianOnASerbianKeyboardIsMarkedWhereTheSearchFindsIt() {
        for (r in ruRows("marks")) {
            val spans = SearchCore.marks(r.getString(0), r.getString(1), strings(r.getJSONArray(2)), r.getBoolean(4), r.getString(3), r.getString(5))
            assertEquals(r.toString(), r.getString(6), marked(r.getString(0).replace(Regex("""\{([^}]*)\}"""), "$1"), spans))
        }
    }

    @Test
    fun anIjekavianSpellingFindsTheEkavianCardAfterWhatIsAsTyped() {
        val ij = JSONObject(File("../../tests/ijekavian.json").readText())
        val list = Ijekavian(strings(ij.getJSONArray("list")).joinToString("\n"))
        val of = mapOf("sr-ru" to "words", "ru-sr" to "mirror").mapValues { (id, name) ->
            decks.first { it.id == id }.let { d -> SearchCore.index(d, words(d, ij.getJSONArray(name))) }
        }
        val cases = ij.getJSONArray("cases")
        assertTrue(cases.length() > 20)
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val s = c.getJSONObject("settings")
            val settings = SearchCore.Settings(s.getString("learn"), s.getString("dir"), strings(s.getJSONArray("off")).toSet(), s.getBoolean("inText"), ijekavian = list)
            val got = SearchCore.run(listOf(of.getValue(c.optString("deck", "sr-ru"))), settings, c.getString("query")).map { listOf(it.lang, it.type, it.total, it.hits) }
            val expect = c.getJSONArray("expect").let { a ->
                List(a.length()) { a.getJSONArray(it) }.map { listOf(it.getString(0), it.getString(1), it.getInt(2), strings(it.getJSONArray(3))) }
            }
            assertEquals(c.getString("name"), expect, got)
        }
    }

    @Test
    fun theSearchCasesOverTheCardsOfImportedDecksSerbianByOurFormsOthersByStemsOrAsWritten() {
        val im = JSONObject(File("../../tests/search-imported.json").readText())
        val listed = im.getJSONObject("listed").let { Deck(it.getString("id"), it.getString("target"), it.getString("native"), "", "") }
        val finder = WordIndex.finder(im.getString("index"), listed)!!
        val ims = im.getJSONArray("decks").let { a -> List(a.length()) { a.getJSONObject(it) } }.associate { o ->
            val d = Deck(o.getString("id"), o.getString("target"), o.getString("native"), "", "")
            val cards = im.getJSONObject("cards").getJSONArray(d.id).let { a -> List(a.length()) { a.getJSONObject(it) } }
            // The cards as Repo makes them of the import library.
            d.id to SearchCore.index(d, cards.map { c ->
                val senses = importedSenses(c.getString("meaning"))
                Word(key = c.getString("id"), cyr = c.getString("word"), acc = "", pos = "imported", gram = "", ruGram = "", ruNoun = "", forms = "",
                    meanings = senses.map { it.text }, senses = senses, level = -1, topic = "", rank = 0,
                    examples = importedExamples(c.getString("example"), c.getString("gloss")), syn = emptyList(), ant = emptyList(),
                    related = emptyList(), note = c.getString("note"), importedLearned = d.target, importedTranslation = c.getString("translation"))
            }, forms = finder::forms, stemmer = Stem.of(d.target))
        }
        val cases = im.getJSONArray("cases")
        assertTrue(cases.length() > 20)
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val s = c.getJSONObject("settings")
            val settings = SearchCore.Settings(s.getString("learn"), s.getString("dir"), strings(s.getJSONArray("off")).toSet(), s.getBoolean("inText"))
            val got = SearchCore.run(listOf(ims.getValue(c.getString("deck"))), settings, c.getString("query")).map { listOf(it.lang, it.type, it.total, it.hits) }
            val expect = c.getJSONArray("expect").let { a ->
                List(a.length()) { a.getJSONArray(it) }.map { listOf(it.getString(0), it.getString(1), it.getInt(2), strings(it.getJSONArray(3))) }
            }
            assertEquals(c.getString("name"), expect, got)
        }
    }

    @Test
    fun aKeyOfAnImportedCardLoosensToWhatAKeyboardWithoutItsMarksTypes() {
        val loosen = JSONObject(File("../../tests/search-imported.json").readText()).getJSONArray("loosen")
        assertTrue(loosen.length() > 10)
        for (i in 0 until loosen.length()) {
            val (key, want) = strings(loosen.getJSONArray(i))
            assertEquals(key, want, SearchCore.loosen(key))
        }
    }

    @Test
    fun theStemmersGiveTheStemsOfTheSharedFixture() {
        val stems = JSONObject(File("../../tests/search-imported.json").readText()).getJSONArray("stems").let { a -> List(a.length()) { strings(a.getJSONArray(it)) } }
        assertEquals(12, stems.map { it[0] }.distinct().size)
        for ((lang, rows) in stems.groupBy { it[0] }) {
            val stem = Stem.of(lang)!!()
            for ((_, word, want) in rows) assertEquals("$lang $word", want, stem(word))
        }
        assertNull(Stem.of("pl"))
        assertNull(Stem.of("sr"))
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

    @Test
    fun anImportedExampleIsFoundByItsTextWithoutTheMarksOfTheStudiedWord() {
        val d = Deck("sr-en", "sr", "en", "", "")
        val w = Word("I:1", "vrel", "", "imported", "", "", "", "", listOf("surely"), -1, "", 0,
            listOf(Example("[Vrel] je \\[1\\] pala", "Surely it fell")), emptyList(), emptyList(), emptyList(), "",
            importedLearned = "sr", importedTranslation = "en")
        val ix = SearchCore.index(d, listOf(w))
        for (q in listOf("vrel je [1] pala", "je [1]"))
            assertEquals(q, listOf("sr-en:I:1"), SearchCore.run(listOf(ix), SearchCore.Settings(learn = "sr", inText = true), q).flatMap { it.hits })
    }
}
