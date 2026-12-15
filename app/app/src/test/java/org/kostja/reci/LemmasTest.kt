package org.kostja.reci

import android.util.JsonReader
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Accents
import org.kostja.reci.data.Deck
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Lemmas
import org.kostja.reci.data.SearchCore
import org.kostja.reci.data.Word
import org.kostja.reci.data.WordJson
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The words a tap opens a card by, over tests/lemmas.json, which web/tests/lemmas.test.mjs runs
// too, and the decks the app carries; Robolectric reads the cards.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LemmasTest {
    companion object {
        private val fixture = JSONObject(File("../../tests/lemmas.json").readText())
        private val forms = Forms.Data.parse(File("src/main/assets/forms.json").readText())
        private val decks = JSONArray(File("src/main/assets/decks.json").readText()).let { a ->
            List(a.length()) { a.getJSONObject(it) }.associate {
                it.getString("id") to Deck(it.getString("id"), it.getString("target"), it.getString("native"), it.getString("words"), "")
            }
        }

        class Loaded(val d: Deck, val words: List<Word>, val data: Forms.Data?, val lem: Lemmas.Prepared)

        private val loaded = HashMap<String, Loaded>()

        fun deck(id: String): Loaded = loaded.getOrPut(id) {
            val d = decks.getValue(id)
            val words = ArrayList<Word>()
            JsonReader(File("src/main/assets/${d.words}").bufferedReader()).use { r ->
                r.beginArray()
                while (r.hasNext()) words += WordJson.read(r, d)
                r.endArray()
            }
            val data = if (d.target == "sr") forms else null
            Loaded(d, words, data, Lemmas.prepare(words, d.target, data))
        }
    }

    private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }

    @Test
    fun theFormsFieldListsTheFormsOfTheWordItself() {
        val a = fixture.getJSONArray("listed")
        for (i in 0 until a.length()) {
            val c = a.getJSONArray(i)
            assertEquals(c.getString(0), strings(c.getJSONArray(2)), Lemmas.listed(c.getString(0), c.getString(1)))
        }
    }

    @Test
    fun aTextGivesItsWordsOfTheLanguageLearned() {
        val a = fixture.getJSONArray("pieces")
        for (i in 0 until a.length()) {
            val c = a.getJSONObject(i)
            val d = decks.getValue(c.getString("deck"))
            val text = c.getString("text")
            val ps = Lemmas.pieces(text, c.getBoolean("own"), d.target, d.native)
            assertEquals("the pieces make up the text: $text", text.replace(Regex("""[\[\]{}]"""), ""), ps.joinToString("") { it.text })
            assertEquals(text, strings(c.getJSONArray("learned")), ps.filter { it.learned }.map { it.text })
            assertEquals(text, strings(c.getJSONArray("head")), ps.filter { it.word && it.head }.map { it.text })
            assertEquals(text, strings(c.getJSONArray("foreign")), ps.filter { it.foreign }.map { it.text })
        }
    }

    @Test
    fun aWordOfTheUsersLanguageOpensACardOfTheOtherDeck() {
        val a = fixture.getJSONArray("otherDeck")
        for (i in 0 until a.length()) {
            val c = a.getJSONObject(i)
            val all = strings(c.getJSONArray("decks")).map { decks.getValue(it) }
            val want = if (c.isNull("other")) null else c.getString("other")
            assertEquals("${c.getString("deck")} among $all", want, Lemmas.otherDeck(decks.getValue(c.getString("deck")), all)?.id)
        }
    }

    @Test
    fun aWordOpensTheCardsOfTheFixture() {
        val a = fixture.getJSONArray("lookup")
        for (i in 0 until a.length()) {
            val c = a.getJSONObject(i)
            val l = deck(c.getString("deck"))
            val ws = c.getJSONObject("words")
            val words = ws.keys().asSequence().toList()
            val found = Lemmas.resolve(l.lem, words, c.getString("self"))
            for (w in words) {
                assertEquals("${c.getString("name")}: $w", strings(ws.getJSONArray(w)), found[Lemmas.lookupKey(w, l.d.target)].orEmpty())
            }
        }
    }

    @Test
    fun eachWordIsLookedUpTheSameAloneAndAmongOthers() {
        val l = deck("sr-ru")
        val ws = listOf("кућама", "пса", "смо", "око")
        val all = Lemmas.resolve(l.lem, ws)
        for (w in ws) assertEquals(w, all[Lemmas.lookupKey(w, "sr")], Lemmas.resolve(l.lem, listOf(w))[Lemmas.lookupKey(w, "sr")])
    }

    private val oneWord = Regex("""^[\p{L}\p{M}]+(?:-[\p{L}\p{M}]+)*$""")
    private val se = Regex("""^(\S+) \(?се\)?$""")

    // The lookup looks into the cards near the words only, and keeps the forms far from their
    // headword aside; this is what it stands for: every form of every card in one map.
    private fun fullIndex(words: List<Word>, target: String, data: Forms.Data?): Pair<Map<String, Set<String>>, Map<String, Set<String>>> {
        val exact = HashMap<String, MutableSet<String>>()
        val derived = HashMap<String, MutableSet<String>>()
        for (w in words) {
            if (!(w.level > 0 || w.pos == "phrase")) continue
            val h = SearchCore.fold(w.cyr, target)
            exact.getOrPut(h) { HashSet() } += w.key
            if (w.pos == "phrase") continue
            val fs = HashSet<String>()
            if (target == "sr" && w.pos == "noun" && data != null) {
                Forms.noun(w.pos, w.cyr, w.gram, w.forms, w.anim, data)?.let { p ->
                    for (r in listOfNotNull(p.sg, p.pl)) for (c in Forms.CASES) r[c]?.forEach { fs += SearchCore.fold(it, target) }
                }
            }
            for (f in Lemmas.listed(w.forms, w.pos)) fs += SearchCore.fold(f, target)
            for (e in w.examples) for (m in Regex("""\[([^\]]*)]""").findAll(e.text)) {
                if (oneWord.matches(Accents.strip(m.groupValues[1]).trim())) fs += SearchCore.fold(m.groupValues[1], target)
            }
            se.find(w.cyr)?.let { fs += SearchCore.fold(it.groupValues[1], target) }
            fs -= h
            fs -= ""
            for (f in fs) derived.getOrPut(f) { HashSet() } += w.key
        }
        return exact to derived
    }

    private fun sameAsAllFormsInOneMap(id: String) {
        val l = deck(id)
        val (exact, derived) = fullIndex(l.words, l.d.target, l.data)
        val rank = l.words.associateBy { it.key }
        // Every 40th card, so that the test stays quick; the words of its examples and notes.
        for (i in l.words.indices step 40) {
            val w = l.words[i]
            val texts = w.examples.map { it.text to true } + (listOf(w.note) + w.tips).filter { it.isNotBlank() }.map { it to false }
            val ws = texts.flatMap { (t, own) -> Lemmas.pieces(t, own, l.d.target, l.d.native).filter { it.learned }.map { it.text } }.toSet()
            val found = Lemmas.resolve(l.lem, ws, w.key)
            for (s in ws) {
                val k = Lemmas.lookupKey(s, l.d.target)
                val keys = exact[k].orEmpty() + derived[k].orEmpty()
                val shown = exact[k].orEmpty().ifEmpty { keys }
                val want = if (w.key in keys) emptyList() else shown.sortedWith(compareBy({ rank.getValue(it).rank }, { it }))
                assertEquals("${w.key}: $s", want, found[k].orEmpty())
            }
        }
    }

    @Test
    fun theLookupFindsWhatAllFormsInOneMapFindSerbian() = sameAsAllFormsInOneMap("sr-ru")

    @Test
    fun theLookupFindsWhatAllFormsInOneMapFindRussian() = sameAsAllFormsInOneMap("ru-sr")

    @Test
    fun aDictionaryWithoutTheFormsDataStillFindsHeadwords() {
        val l = deck("sr-ru")
        val lem = Lemmas.prepare(l.words, "sr", null)
        assertEquals(listOf("кућа"), Lemmas.resolve(lem, listOf("кућа"))[Lemmas.lookupKey("кућа", "sr")])
        assertEquals(listOf("бити"), Lemmas.resolve(lem, listOf("смо"))[Lemmas.lookupKey("смо", "sr")])
    }
}
