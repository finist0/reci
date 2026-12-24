package org.kostja.reci

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The formatting and the links of imported cards, from the notes web/tests/anki-markup.test.mjs
// and AnkiMarkupTests.swift read: ./gradlew testDebugUnitTest --tests '*AnkiMarkupTest'.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AnkiMarkupTest {
    private val fixture = JSONObject(File("../../tests/anki/markup.json").readText())
    private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
    private fun objects(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
    private val notes = objects(fixture.getJSONArray("notes"))
    private val mapping = fixture.getJSONArray("mapping").let { m ->
        fun at(i: Int) = if (m.isNull(i)) null else m.getInt(i)
        AnkiMapping(at(0)!!, at(1)!!, at(2), at(3), at(4))
    }
    private fun JSONObject.text(name: String) = if (isNull(name)) null else getString(name)
    private fun deckOf(notes: List<JSONObject>) = AnkiSource(notes.map { n ->
        AnkiNote(n.text("guid"), "t", strings(n.getJSONArray("fields")), listOf(AnkiSection("s", "Deck")), noteId = n.text("id"))
    }, mapOf("t" to AnkiType("t", "t", strings(fixture.getJSONArray("fields")))), true)
    private val source = deckOf(notes)
    private val cards = fixture.getJSONObject("cards")

    @Test fun anImportedCardKeepsBoldItalicLineBreaksListsAndLinksToItsDeck() {
        val converted = AnkiReader.map(source, mapOf("t" to mapping)).cards
        assertEquals(cards.keys().asSequence().toList(), converted.map { it.word })
        for (c in converted) {
            val want = cards.getJSONObject(c.word)
            assertEquals(c.word, want.getString("meaning"), c.meaning)
            assertEquals(c.word, want.getString("note"), c.note.orEmpty())
            assertEquals(c.word, want.getString("example"), c.example.orEmpty())
            val senses = importedSenses(c.meaning)
            assertEquals(c.word, strings(want.getJSONArray("senses")), senses.map { it.text })
            assertEquals(c.word, strings(want.getJSONArray("meanings")), senses.map { AnkiMarkup.plain(it.text) })
            assertEquals(c.word, strings(want.getJSONArray("meanings")).joinToString("; "), senseLine(c.meaning))
            assertEquals(c.word, want.getString("plainNote"), AnkiMarkup.plain(c.note.orEmpty()))
            assertEquals(c.word, want.getString("shownNote"), AnkiMarkup.listed(c.note.orEmpty()))
        }
    }

    @Test fun theSameDeckReadAgainLeavesEveryCardUnchangedANoteItHoldsTwiceIncluded() {
        // stan links to a note after it: the first pass over the deck already knows its headword.
        val names = """{"t":["Front","Back","Example",null,"Notes"]}"""
        ImportLibrary(ApplicationProvider.getApplicationContext<Context>()).use { library ->
            val family = library.commit("Deck", "sr", "en", AnkiReader.map(source, mapOf("t" to mapping)), expected = library.revision, mapping = names)
            val comparison = ImportComparison(library, family, names)
            val twice = deckOf(notes + notes.single { it.text("id") == fixture.getString("repeated") })
            AnkiReader.map(twice, mapOf("t" to mapping)) { _, card -> comparison.add(card!!) }
            assertEquals(MappingChange.SAME, comparison.change)
            assertEquals(Triple(0, 0, 0), comparison.changes)
            assertEquals(notes.size, comparison.unchanged)
        }
    }

    private fun strings(o: JSONObject, name: String) = strings(o.getJSONArray(name))

    @Test fun theFormattingOfATextDoesNotChangeTheDirectionAStoredDeckTeaches() {
        val updates = fixture.getJSONObject("updates")
        fun rows(a: JSONArray) = (0 until a.length()).map { strings(a.getJSONArray(it)) }
        fun preview(rows: List<List<String>>, each: (AnkiCard) -> Unit = {}) = AnkiReader.map(AnkiSource(
            rows.map { AnkiNote(it[0], "t", it.drop(1), listOf(AnkiSection("s", "Deck"))) },
            mapOf("t" to AnkiType("t", "t", listOf("1", "2"))), true), mapOf("t" to AnkiMapping(0, 1))) { _, card -> each(card!!) }
        ImportLibrary(ApplicationProvider.getApplicationContext<Context>()).use { library ->
            for ((i, c) in objects(updates.getJSONArray("cases")).withIndex()) {
                val names = c.optJSONArray("names") ?: JSONArray("""[["Front","Back"],["Word","Meaning"]]""")
                fun mapping(i: Int) = JSONObject().put("t", names.getJSONArray(i)).toString()
                val stored = rows(c.optJSONArray("stored") ?: updates.getJSONArray("stored"))
                // The stored texts are those of the fixture, not as this version reads them.
                val cards = ArrayList<AnkiCard>()
                val read = preview(stored) { card -> stored[cards.size].let { cards += card.copy(word = it[1], meaning = it[2]) } }
                val older = AnkiPreview(cards.size, cards, read.types, 0, 0, 0, 0, 0) { each -> cards.forEach { each(it, null) } }
                val family = library.commit("Deck $i", "sr", "en", older, expected = library.revision, mapping = mapping(0))
                val comparison = ImportComparison(library, family, mapping(1))
                val front = strings(c, "front")
                val back = strings(c, "back")
                preview(stored.indices.map { listOf(stored[it][0], front[it], back[it]) }, comparison::add)
                assertEquals(c.toString(), c.getString("direction"), comparison.change.name.lowercase())
                c.optJSONArray("counts")?.let { n ->
                    assertEquals(c.toString(), (0 until n.length()).map(n::getInt),
                        listOf(comparison.changes.first, comparison.changes.second, comparison.unchanged))
                }
            }
        }
    }

    @Test fun aFieldWithoutFormattingIsStoredAsBeforeAndOneWithoutANoteIdStaysPlain() {
        // The reader's own control characters never come in from a deck, not even as references.
        assertEquals("abcde\u0002f\u0003", AnkiReader.richField("a\u0002b&#6;c&#x1f;d\u0010e<b>f</b>"))
        for (s in listOf("kuća", "a, b; c", "one<br>two&nbsp;three", "<div>x</div>\n\n<p>  y  </p>", " [x] {y} "))
            assertEquals(s, AnkiReader.clean(s, true), AnkiReader.richField(s))
        // The text identity of notes without ids must not change (ImportLibrary.sourceKey).
        val anonymous = notes.single { it.isNull("id") }.getJSONArray("fields")
        val card = cards.getJSONObject(anonymous.getString(0))
        assertEquals(AnkiReader.clean(anonymous.getString(1), true), card.getString("meaning"))
        assertEquals(AnkiReader.clean(anonymous.getString(3), true), card.getString("note"))
        // The examples keep none of these marks: their bold is the studied word, marked as "[x]".
        for (c in AnkiReader.map(source, mapOf("t" to mapping)).cards)
            assertEquals(AnkiMarkup.plain(c.example.orEmpty()), c.example.orEmpty())
    }

    @Test fun aStoredTextWithTheControlCharactersOfItsDeckIsRead() {
        for (o in objects(fixture.getJSONArray("stored")))
            assertEquals(o.toString(), strings(o, "senses"), importedSenses(o.getString("text")).map { it.text })
    }

    @Test fun aLineOfACardSplitsIntoItsRunsOfTextStyleAndLink() {
        for (o in objects(fixture.getJSONArray("runs"))) {
            val want = objects(o.getJSONArray("runs")).map { r ->
                listOf(r.getString("text"), r.optBoolean("bold"), r.optBoolean("italic"), r.optString("link").ifEmpty { null })
            }
            assertEquals(o.getString("line"), want, AnkiMarkup.runs(o.getString("line")).map { listOf(it.text, it.bold, it.italic, it.link) })
        }
    }

    @Test fun aLinkOrAWordOfAnExampleOpensTheCardOfTheSameDeckItIsTheHeadwordOf() {
        fun word(key: String, cyr: String, family: String) = Word(key, cyr, "", "imported", "", "", "", "", emptyList(), -1, "", 0,
            emptyList(), emptyList(), emptyList(), emptyList(), "", importedLearned = "sr", importedTranslation = "en", importedFamily = family)
        val words = cards.keys().asSequence().map { word("I:$it", it, "F") }.toList() +
            strings(fixture.getJSONArray("otherDeck")).map { word("I:G-$it", it, "G") }
        val index = ImportedIndex(words, "sr")
        for (o in objects(fixture.getJSONArray("open")))
            assertEquals(o.toString(), o.text("opens"), index.open(o.getString("family"), o.getString("word"), o.getString("self")))
        for (e in objects(fixture.getJSONArray("examples"))) {
            val opens = e.getJSONArray("opens")
            val want = (0 until opens.length()).map { i -> opens.getJSONArray(i).let { it.getString(0) to it.getString(1) } }
            val got = AnkiMarkup.words(e.getString("text")).mapNotNull { t -> index.open("F", t.word, e.getString("self"))?.let { t.word to it } }
            assertEquals(e.getString("text"), want, got)
        }
        for (e in objects(fixture.getJSONArray("words")))
            assertEquals(strings(e.getJSONArray("words")), AnkiMarkup.words(e.getString("text")).map { it.word })
    }
}
