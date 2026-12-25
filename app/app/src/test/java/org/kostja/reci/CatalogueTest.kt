package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.kostja.reci.data.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.text.Collator
import java.util.Locale

// The catalogue of Anki decks against tests/catalogue.json, which the iPhone app and the web version
// are checked against too, and the copy kept of it.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CatalogueTest {
    @get:Rule val folder = TemporaryFolder()
    private val shared = JSONObject(File("../../tests/catalogue.json").readText())
    private val good = shared.getJSONArray("good")

    private fun rows(key: String) = shared.getJSONArray(key).let { a -> List(a.length()) { a.getJSONObject(it) } }
    private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }
    private fun text(o: JSONObject, key: String) = if (o.isNull(key)) null else o.getString(key)
    private fun list(vararg decks: Any) = JSONObject().put("format", 1).put("decks", JSONArray(decks.toList())).toString()
    private val decks get() = requireNotNull(Catalogue.parse(JSONObject().put("format", 1).put("decks", good).toString()))
    private fun deck(id: String) = decks.first { it.id == id }

    @Test
    fun theGoodEntriesAreReadAsTheyAre() {
        assertEquals(good.length(), decks.size)
        for ((i, d) in decks.withIndex()) {
            val o = good.getJSONObject(i)
            assertEquals(listOf("id", "learn", "from", "title", "author", "licence", "kind", "level", "page", "file", "sha256").map { text(o, it) },
                listOf(d.id, d.learn, d.from, d.title, d.author, d.licence, d.kind, d.level, d.page, d.file, d.sha256))
            assertEquals(o.optInt("cards"), d.cards ?: 0)
            assertEquals(o.optLong("size"), d.size ?: 0L)
            assertEquals(o.getJSONObject("about").getString("sr"), d.about["sr"])
            assertEquals(o.optJSONObject("fields")?.length() ?: 0, d.fields.orEmpty().size)
        }
        assertEquals(strings(shared.getJSONObject("direct").getJSONArray("phone")), decks.filter { it.file != null }.map { it.id })
    }

    @Test
    fun aBadEntryIsDropped() {
        for (row in rows("bad")) {
            val o = JSONObject(good.getJSONObject(0).toString())
            val change = row.getJSONObject("change")
            for (k in change.keys()) if (change.isNull(k)) o.remove(k) else o.put(k, change.get(k))
            assertEquals(row.getString("name"), 0, Catalogue.parse(list(o))?.size)
        }
    }

    @Test
    fun onlyAListOfThisFormatIsRead() {
        for (row in rows("files"))
            assertEquals(row.getString("name"), if (row.isNull("ids")) null else strings(row.getJSONArray("ids")), Catalogue.parse(row.get("file").toString())?.map { it.id })
        assertNull(Catalogue.parse("<html>"))
    }

    @Test
    fun everyDeckPublishedIsReadAndItsLabelsAreTranslated() {
        val text = File("../../dict/catalogue.json").readText()
        val published = requireNotNull(Catalogue.parse(text))
        assertEquals(JSONObject(text).getJSONArray("decks").length(), published.size)
        for (d in published) assertTrue(d.id, d.kind in Catalogue.KINDS)
        for (label in Catalogue.PROBLEMS.values + Catalogue.KINDS.values) assertTrue(label, I18n.has(label, "sr") && I18n.has(label, "en"))
    }

    @Test
    fun theFiltersAndTheOrderFollowTheSharedCases() {
        val filters = shared.getJSONObject("filters")
        fun cases(key: String) = filters.getJSONArray(key).let { a -> List(a.length()) { a.getJSONObject(it) } }
        // The place of a deck in the list is its id.
        fun decksOf(a: JSONArray) = requireNotNull(Catalogue.parse(list(*strings(a).mapIndexed { i, pair ->
            JSONObject(good.getJSONObject(2).toString()).put("id", "$i").put("learn", pair.substringBefore('-')).put("from", pair.substringAfter('-'))
        }.toTypedArray())))
        fun pair(o: JSONObject, key: String) = strings(o.getJSONArray(key)).let { (learn, from) -> LanguagePair(learn, from) }
        val all = decksOf(filters.getJSONArray("decks"))
        assertEquals(filters.getJSONArray("decks").length(), all.size)
        for (row in cases("lists")) {
            val named = filters.getJSONObject("names").getJSONObject(row.getString("ui"))
            val alphabet = Collator.getInstance(Locale.forLanguageTag(row.getString("ui")))
            val names = Comparator<String> { x, y -> alphabet.compare(named.getString(x), named.getString(y)) }
            val filter = pair(row, "filter")
            for ((side, key) in listOf(DeckSide.LEARN to "learn", DeckSide.FROM to "from"))
                assertEquals("$row: $key", strings(row.getJSONArray(key)), Catalogue.languages(all, side, filter, names).map { (tag, n) -> "$tag=$n" })
            val shown = row.getJSONArray("shown").let { a -> List(a.length()) { "${a.getInt(it)}" } }
            assertEquals(row.toString(), shown, Catalogue.listed(all, filter, names).map { it.id })
        }
    }

    @Test
    fun theFieldsFollowTheSharedCases() {
        for (row in rows("mapping")) {
            val want = row.optJSONObject("want")
            fun at(role: String) = want?.takeIf { it.has(role) }?.getInt(role)
            assertEquals(want?.let { AnkiMapping(it.getInt("word"), it.getInt("meaning"), at("example"), at("exampleTranslation"), at("note")) },
                Catalogue.mapping(decks[0], strings(row.getJSONArray("fields"))))
        }
        assertNull(Catalogue.mapping(deck("sr-en-release"), listOf("Serbian", "English")))
    }

    @Test
    fun theReasonsAndTheMessagesFollowTheSharedCases() {
        for (row in rows("gone")) assertEquals(row.toString(), text(row, "want"), Catalogue.gone(row.getString("error"), if (row.has("status")) row.getInt("status") else null))
        for (row in rows("problem")) assertEquals(row.toString(), row.getString("want"), Catalogue.problemOf(row.getString("step"), text(row, "reason")))
        for (row in rows("flag")) assertEquals(row.getString("text"), Catalogue.flagText(deck(row.getString("deck")), row.getString("problem"), row.getString("comment")))
        for (row in rows("offer")) assertEquals(row.getString("text"), Catalogue.offerText(row.getString("link"), row.getString("learn"), row.getString("from"), row.getString("comment")))
        for (row in rows("languages")) assertEquals(row.getString("typed"), row.getString("sent"), Catalogue.languageText(row.getString("typed")))
        for (row in rows("known")) assertEquals(row.toString(), text(row, "want"), Catalogue.known(decks, row.getString("address"), text(row, "id"))?.id)
        for (row in rows("own")) assertEquals(row.toString(), text(row, "want"), Catalogue.own(decks, text(row, "origin")))
    }

    @Test
    fun theHashOfAFile() {
        val file = folder.newFile().apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Catalogue.sha256(file))
    }

    @Test
    fun withoutAFreshListTheKeptOneStandsInAndStays() {
        val copy = File(folder.root, "dict/catalogue.json")
        var asked = ""
        assertNull(Catalogue.load(copy) { null })
        val fresh = requireNotNull(Catalogue.load(copy) { asked = it; list(good.getJSONObject(2)).toByteArray() })
        assertEquals("https://finist0.github.io/reci/dict/catalogue.json", asked)
        assertFalse(fresh.kept)
        for (body in listOf(null, "<html>", "{\"format\":2,\"decks\":[]}")) {
            val old = requireNotNull(Catalogue.load(copy) { body?.toByteArray() })
            assertTrue(old.kept)
            assertEquals(listOf("sr-ru-hand"), old.decks.map { it.id })
            assertEquals(listOf("sr-ru-hand"), Catalogue.kept(copy)?.map { it.id })
        }
    }
}
