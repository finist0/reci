package org.kostja.reci

import android.util.JsonReader
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Deck
import org.kostja.reci.data.Lemmas
import org.kostja.reci.data.Word
import org.kostja.reci.data.WordIndex
import org.kostja.reci.data.WordJson
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.StringReader

// The word index of a deck, over tests/word-index.json, which web/tests/word-index.test.mjs and
// the ReciCore tests run too, and the indexes the app carries; Robolectric reads the cards.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WordIndexTest {
    companion object {
        private val fixture = JSONObject(File("../../tests/word-index.json").readText())
        private val formsJson = File("src/main/assets/forms.json").readText()
        private val forms = WordIndex.FormData.parse(formsJson)
    }

    private class Case(val deck: Deck, val cards: List<Word>, val table: ((Word) -> List<String>?)?, val index: String, val lookups: JSONArray)

    private fun cases(): List<Case> {
        val a = fixture.getJSONArray("cases")
        return List(a.length()) { i ->
            val c = a.getJSONObject(i)
            val d = c.getJSONObject("deck")
            val deck = Deck(d.getString("id"), d.getString("target"), d.getString("native"), "", "")
            val cards = ArrayList<Word>()
            JsonReader(StringReader(c.getJSONArray("cards").toString())).use { r ->
                r.beginArray()
                while (r.hasNext()) cards += WordJson.read(r, deck)
                r.endArray()
            }
            val table = c.optJSONObject("table")?.let { t ->
                WordIndex.readTable(t.keys().asSequence().joinToString("\n") { k -> k + "\t" + strings(t.getJSONArray(k)).joinToString(" ") }, deck.target)
            }
            Case(deck, cards, table, c.getString("index"), c.getJSONArray("lookups"))
        }
    }

    private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }

    private fun want(o: JSONObject) = o.keys().asSequence().associateWith { strings(o.getJSONArray(it)) }

    @Test
    fun theCardsOfEachCaseMakeItsIndex() {
        for (c in cases()) {
            val ix = WordIndex.build(c.deck, c.cards, if (c.deck.target == "sr") forms else null, c.table)
            assertEquals(c.deck.id, c.index, WordIndex.write(ix))
        }
    }

    @Test
    fun anIndexReadFromItsFileGivesTheCardsOfEachWord() {
        for (c in cases()) {
            val ix = WordIndex.read(c.index, c.deck)!!
            assertEquals("written back as read", c.index, WordIndex.write(ix))
            val by = WordIndex.lookup(ix)
            for (i in 0 until c.lookups.length()) {
                val l = c.lookups.getJSONArray(i)
                val words = strings(l.getJSONArray(0))
                assertEquals("${c.deck.id}: $words", want(l.getJSONObject(2)), WordIndex.resolve(ix, by, words, l.getString(1)))
            }
        }
    }

    @Test
    fun aFileOfAnotherVersionLanguageOrDeckIsNotRead() {
        val c = cases()[0]
        assertNull(WordIndex.read(c.index.replaceFirst(Regex("^reci-index \\d+"), "reci-index 0"), c.deck))
        assertNull(WordIndex.read(c.index, c.deck.copy(id = "xx-yy")))
        assertNull(WordIndex.read(c.index, cases()[1].deck))
    }

    private fun deckOf(d: JSONObject, words: String = "") = Deck(d.getString("id"), d.getString("target"), d.getString("native"), words, "")

    private fun cardsOf(json: String, deck: Deck): List<Word> {
        val cards = ArrayList<Word>()
        JsonReader(StringReader(json)).use { r ->
            r.beginArray()
            while (r.hasNext()) cards += WordJson.read(r, deck)
            r.endArray()
        }
        return cards
    }

    // The decks that teach the same language share a file: the first deck whole, how the second
    // differs from it, and each deck reads its own index from it.
    @Test
    fun theDecksOfALanguageShareAFile() {
        val shared = fixture.getJSONObject("shared")
        val file = shared.getString("file")
        val decks = shared.getJSONArray("decks")
        val ixs = List(decks.length()) { i ->
            val d = deckOf(decks.getJSONObject(i))
            WordIndex.build(d, cardsOf(shared.getJSONArray("cards").getJSONArray(i).toString(), d), forms, null)
        }
        assertEquals(file, WordIndex.writeAll(ixs))
        for (i in ixs.indices) {
            val d = deckOf(decks.getJSONObject(i))
            assertEquals(d.id, WordIndex.write(ixs[i]), WordIndex.write(WordIndex.read(file, d)!!))
        }
        assertNull(WordIndex.read(file, deckOf(decks.getJSONObject(0)).copy(id = "sr-xx")))
    }

    // Without the forms made, the index finds what the lookup made on the device finds.
    @Test
    fun withoutTheFormsMadeTheIndexFindsWhatLemmasFinds() {
        for (c in cases()) {
            val nouns = if (c.deck.target == "sr") forms.nouns else null
            val ix = WordIndex.build(c.deck, c.cards, nouns?.let { WordIndex.FormData(it, null, null) }, null)
            val by = WordIndex.lookup(ix)
            val lem = Lemmas.prepare(c.cards, c.deck.target, nouns)
            for (i in 0 until c.lookups.length()) {
                val l = c.lookups.getJSONArray(i)
                val words = strings(l.getJSONArray(0))
                assertEquals("${c.deck.id}: $words", Lemmas.resolve(lem, words, l.getString(1)), WordIndex.resolve(ix, by, words, l.getString(1)))
            }
        }
    }

    // The index of each deck the app carries, made by the build (data/scripts/build_index.mjs) in a
    // file per language learned, is what the app makes of the same cards: the rule is the same here
    // and in the build.
    @Test
    fun theIndexOfEachDeckTheAppCarriesIsWhatTheAppMakes() {
        val ru = WordIndex.readTable(File("../../data/ru-forms.tsv").readText(), "ru")
        val a = JSONArray(File("src/main/assets/decks.json").readText())
        val decks = List(a.length()) { deckOf(a.getJSONObject(it), a.getJSONObject(it).getString("words")) }
        for ((target, ds) in decks.groupBy { it.target }) {
            val ixs = ds.map { d ->
                WordIndex.build(d, cardsOf(File("src/main/assets/${d.words}").readText(), d), if (target == "sr") forms else null, if (target == "ru") ru else null)
            }
            val shipped = File("src/main/assets/index-$target.txt").readText()
            assertEquals(target, shipped, WordIndex.writeAll(ixs))
            for ((d, ix) in ds.zip(ixs)) assertEquals(d.id, WordIndex.write(ix), WordIndex.write(WordIndex.read(shipped, d)!!))
        }
    }

    // The finder the app looks words up in, made from the file without a string per form, finds
    // what the index read from the file finds: for each headword and form of every card of every
    // deck the app carries, and of the cases.
    @Test
    fun theFinderFindsWhatTheIndexFinds() {
        fun same(file: String, d: Deck) {
            val ix = WordIndex.read(file, d)!!
            val finder = WordIndex.finder(file, d)!!
            assertEquals(d.id, ix.cards.size, finder.size)
            val words = ix.cards.flatMap { it.forms + it.head + it.key }.toSet() + listOf("нет такого слова", "")
            assertEquals(d.id, WordIndex.resolve(ix, WordIndex.lookup(ix), words), finder.resolve(words))
            for (c in ix.cards.filterIndexed { i, _ -> i % 97 == 0 }) {
                assertEquals("${d.id}: ${c.key}", WordIndex.resolve(ix, WordIndex.lookup(ix), c.forms, c.key), finder.resolve(c.forms, c.key))
            }
            // The forms of a headword, homonyms together, as the search takes them.
            for ((h, cs) in ix.cards.groupBy { it.head }) assertEquals("${d.id}: $h", cs.flatMap { it.forms }.toSet(), finder.forms(h).toSet())
        }
        for (c in cases()) same(c.index, c.deck)
        val shared = fixture.getJSONObject("shared")
        val decks = shared.getJSONArray("decks")
        for (i in 0 until decks.length()) same(shared.getString("file"), deckOf(decks.getJSONObject(i)))
        val a = JSONArray(File("src/main/assets/decks.json").readText())
        for (i in 0 until a.length()) {
            val d = deckOf(a.getJSONObject(i))
            same(File("src/main/assets/index-${d.target}.txt").readText(), d)
        }
        assertNull(WordIndex.finder(cases()[0].index, cases()[1].deck))
        assertNull(WordIndex.finder(cases()[0].index, cases()[0].deck.copy(id = "xx-yy")))
    }

    // A word derived from a noun of a deck opens the card of the noun when it has none of its own:
    // "дьявольский" on a card opens "дьявол". tests/word-index.json "carried", looked up as the app
    // looks up, in the finder of the index it carries.
    @Test
    fun aDerivedWordOpensTheCardOfItsNounInTheIndexTheAppCarries() {
        val a = JSONArray(File("src/main/assets/decks.json").readText())
        val decks = List(a.length()) { deckOf(a.getJSONObject(it)) }.associateBy { it.id }
        val lookups = fixture.getJSONObject("carried").getJSONArray("lookups")
        for (i in 0 until lookups.length()) {
            val l = lookups.getJSONObject(i)
            val d = decks.getValue(l.getString("deck"))
            val finder = WordIndex.finder(File("src/main/assets/index-${d.target}.txt").readText(), d)!!
            assertEquals(d.id, want(l.getJSONObject("want")), finder.resolve(strings(l.getJSONArray("words"))))
        }
    }
}
