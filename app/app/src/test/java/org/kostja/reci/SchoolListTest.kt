package org.kostja.reci

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.AnkiMarkup
import org.kostja.reci.data.Deck
import org.kostja.reci.data.Example
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.SchoolList
import org.kostja.reci.data.WordJson
import org.kostja.reci.data.importedSenses
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Word lists for a lesson over tests/school-lists.json: ./gradlew testDebugUnitTest --tests '*SchoolListTest'.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SchoolListTest {
    private val fx = JSONObject(File("../../tests/school-lists.json").readText())
    private val deck = fx.getJSONObject("deck").let { Deck(it.getString("id"), it.getString("target"), it.getString("native"), "", "") }
    private val lang = deck.target
    private val words = fx.getJSONArray("words").let { a -> List(a.length()) { WordJson.parse(a.getJSONObject(it).toString(), deck)!! } }
    private val index = SchoolList.dictionaryIndex(words, lang)

    private fun objects(a: JSONArray) = List(a.length()) { a.getJSONObject(it) }
    private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }
    private fun rowsOf(text: String) = SchoolList.rowsOf(SchoolList.splitWords(text, lang), index, lang)
    private fun flat(r: SchoolList.Row) = listOf(r.word, r.meanings, r.example, r.exampleTr, r.origin)
    private fun expected(a: JSONArray) = List(a.length()) { i ->
        val r = a.getJSONArray(i)
        listOf(r.getString(0), strings(r.getJSONArray(1)), r.getString(2), r.getString(3), r.getString(4))
    }

    @Test
    fun aPastedTextPartsIntoWordsADashOrATabGivesAWordItsTranslation() {
        val cases = fx.getJSONArray("split")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONArray(i)
            val entries = c.getJSONArray(2).let { a -> List(a.length()) { a.getJSONArray(it).let { e -> e.getString(0) to strings(e.getJSONArray(1)) } } }
            assertEquals(c.getString(1), entries, SchoolList.splitWords(c.getString(1), c.getString(0)).map { it.word to it.meanings })
        }
    }

    @Test
    fun aWordTakesTheFirstCardOfOurDictionaryWithItsHeadwordATypedTranslationWins() {
        for (c in objects(fx.getJSONArray("rows"))) assertEquals(c.getString("text"), expected(c.getJSONArray("rows")), rowsOf(c.getString("text")).map(::flat))
    }

    @Test
    fun theStarredCardsBecomeRowsAPrivateOneWithItsNote() {
        val f = fx.getJSONObject("favourites")
        val byKey = words.associateBy { it.key }
        val favourites = objects(f.getJSONArray("items")).map { item ->
            val p = item.optJSONObject("private") ?: return@map byKey.getValue(item.getString("key"))
            val json = JSONObject().put("key", "I:" + p.getString("cyr")).put("cyr", p.getString("cyr"))
                .put("meanings", p.getJSONArray("meanings")).put("pos", "imported").put("level", -1)
            WordJson.parse(json.toString(), deck)!!.copy(importedLearned = deck.target, importedTranslation = deck.native, note = p.getString("note"),
                examples = listOf(Example(p.getString("example"), p.getString("exampleTr"))))
        }
        val (rows, skipped) = SchoolList.favouriteRows(favourites)
        val expect = f.getJSONArray("expect")
        assertEquals(expected(expect).mapIndexed { i, row -> row + expect.getJSONArray(i).getString(5) }, rows.map { flat(it) + it.note })
        assertEquals(f.getInt("skipped"), skipped)
        assertEquals("the saved cards name the source", rows.map { it.note }, SchoolList.previewOf(rows, "x").cards.map { it.note })
    }

    @Test
    fun rowsAddedToADraftSkipTheWordsItHas() {
        val m = fx.getJSONObject("merge")
        val merged = SchoolList.merge(rowsOf(m.getString("draft")), rowsOf(m.getString("added")), lang)
        assertEquals(strings(m.getJSONArray("words")), merged.map { it.word })
    }

    @Test
    fun aTranslationTypedIntoARowPartsItsSensesBySemicolons() {
        val row = rowsOf("nepoznato").single()
        val cases = fx.getJSONArray("retyped")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONArray(i)
            val next = SchoolList.retyped(row, c.getString(0))
            assertEquals(c.getString(0), strings(c.getJSONArray(1)) to c.getString(2), next.meanings to next.origin)
            assertEquals(row.word, next.word)
        }
        assertEquals(1, SchoolList.needsTranslation(listOf(row, SchoolList.retyped(row, "x"))))
    }

    @Test
    fun theColumnsShowEachCardWithItsSensesAndOpenOurCardOfTheWord() {
        val c = fx.getJSONObject("columns")
        val cards = c.getJSONArray("cards").let { a -> List(a.length()) { strings(a.getJSONArray(it)) } }.map { (id, word, meaning) ->
            WordJson.parse(JSONObject().put("key", id).put("cyr", word).toString(), deck)!!
                .copy(meanings = importedSenses(meaning).map { AnkiMarkup.plain(it.text) }, importedLearned = deck.target, importedTranslation = deck.native)
        }
        val expected = c.getJSONArray("rows").let { a -> List(a.length()) { a.getJSONArray(it) } }
            .map { listOf(it.getString(0), it.getString(1), strings(it.getJSONArray(2)), it.getString(3)) }
        assertEquals(expected, SchoolList.columnRows(cards).map { listOf(it.key, it.word, it.meanings, SchoolList.cardKey(it, index, lang)) })
    }

    @Test
    fun shufflingSwapsEachPlaceFromTheLastDown() {
        val s = fx.getJSONObject("shuffle")
        fun ints(name: String) = s.getJSONArray(name).let { a -> List(a.length()) { a.getInt(it) } }
        val random = s.getJSONArray("random")
        var at = 0
        assertEquals(ints("expect"), SchoolList.shuffled(ints("order")) { random.getDouble(at++) })
    }

    @Test
    fun aSavedListIsADeckOfOneSectionWhoseCardsKeepTheirIdentityWhenARowChanges() {
        val p = fx.getJSONObject("preview")
        val name = p.getString("name")
        var n = 0
        val preview = SchoolList.previewOf(rowsOf(p.getString("text")), name) { (++n).toString() }
        val expected = p.getJSONArray("cards").let { a -> List(a.length()) { strings(a.getJSONArray(it)) } }
        assertEquals(expected, preview.cards.map { listOf(it.guid, it.word, it.meaning, it.example, it.exampleTranslation, it.note) })

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase("import-library.db")
        ImportLibrary(ctx).use { lib ->
            val family = lib.commit(name, deck.target, deck.native, preview)
            assertEquals(listOf(name), lib.sections(deck.target, deck.native).map { it.name })
            // The card of a row with its sections, by the identity the row gives it.
            fun card(guid: String) = lib.readableDatabase.rawQuery("SELECT c.id,c.word,c.meaning,group_concat(s.source || ':' || s.name) FROM cards c " +
                "JOIN memberships m ON m.card=c.id JOIN sections s ON s.id=m.section WHERE c.family=? AND c.source=? GROUP BY c.id", arrayOf(family, "g:$guid"))
                .use { c -> assertTrue(guid, c.moveToFirst()); List(c.columnCount) { requireNotNull(c.getString(it)) } }
            val cards = expected.map { card(it[0]) }
            assertEquals(expected.map { it[1] }, cards.map { it[1] })
            assertEquals(listOf("list:$name"), cards.map { it[3] }.distinct())
            assertEquals(expected.map { it[1] }, lib.cards(deck.target).map { it.word })
            assertEquals(listOf("neznano", "nikako"), importedSenses(cards[1][2]).map { it.text })

            val second = preview.cards[1]
            lib.commit(name, deck.target, deck.native, preview.copy(cards = listOf(second.copy(meaning = "neznano"))), family, lib.revision)
            val edited = card(requireNotNull(second.guid))
            assertEquals(cards[1][0], edited[0])
            assertEquals("neznano", edited[2])
        }
    }
}
