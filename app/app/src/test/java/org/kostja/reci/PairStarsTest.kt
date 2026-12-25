package org.kostja.reci

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Decks
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Progress
import org.kostja.reci.data.ProgressDb
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SchoolList
import org.kostja.reci.data.State
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

// tests/pair-stars.json: each language pair keeps its own favourites (web decks.test.mjs and
// PairStarsTests.swift run it too).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PairStarsTest {
    private val fixture = JSONObject(File("../../tests/pair-stars.json").readText())

    private fun cases(name: String) = fixture.getJSONArray(name).let { a -> List(a.length()) { a.getJSONObject(it) } }

    private fun switchTo(id: String) {
        Repo.switchDeck(id)
        awaitLoad()
        assertEquals(id, Decks.current.id)
    }

    private fun favourites() = Repo.words.filter { Repo.inCategory(it, "M:fav") }.map { it.key }.toSet()

    @Test
    fun eachTranslationReadsItsOwnStar() {
        for (c in cases("read")) {
            val p = Backup.decode(c.getJSONObject("record"))
            val stars = c.getJSONObject("stars")
            for (native in stars.keys()) assertEquals("${c.getString("name")}: $native", stars.getBoolean(native), p.starredIn(native))
        }
    }

    @Test
    fun aTapOnTheStarWritesTheEntryOfItsTranslationOnly() {
        for (c in cases("toggles")) {
            val p = Backup.decode(c.getJSONObject("record"))
            val native = c.getString("native")
            assertEquals(c.getString("name"), Backup.decode(c.getJSONObject("expect")), p.withStar(native, !p.starredIn(native)))
        }
    }

    // The stars and the progress of a case, and the ids of the cards of its own deck by their names there.
    private fun start(c: JSONObject): Map<String, String> {
        val ctx = RuntimeEnvironment.getApplication()
        val own = ImportLibrary(ctx).use { lib ->
            lib.families().forEach { lib.delete(it.id, lib.revision) }
            val rows = listOf("воз", "кофер").map { SchoolList.Row(it, listOf("x"), "", "", "", "") }
            val deck = lib.commit("Travel", "sr", "ru", SchoolList.previewOf(rows, "Travel"))
            Decks.refreshPairs(lib.pairs())
            listOf("I:a", "I:b").zip(lib.words(deck).map { it.id }).toMap().also { ids ->
                for ((name, p) in records(c.optJSONObject("cards"))) lib.update(ids.getValue(name), Progress(), p)
            }
        }
        Prefs.deck = "sr-" + c.getString("native")
        ProgressDb(ctx, Decks.current.progressFilename).use { it.replaceAll(records(c.getJSONObject("records"))) }
        Repo.init(ctx)
        awaitLoad()
        return own
    }

    private fun records(o: JSONObject?) = o?.keys()?.asSequence()?.associateWith { Backup.decode(o.getJSONObject(it)) }.orEmpty()

    // The library answers on the main thread, and the dictionary is written after it.
    private fun clear(keys: Set<String>): Boolean {
        var done = false
        Repo.clearFavs(keys) { done = true }
        repeat(2) { awaitLoad() }
        return done
    }

    @Test
    fun clearingTakesTheStarsOfThePairOffTheCardsListedAndLeavesTheirProgress() {
        val ctx = RuntimeEnvironment.getApplication()
        for (c in cases("clear")) {
            val name = c.getString("name")
            val own = start(c)
            assertTrue(name, clear(c.getJSONArray("listed").let { a -> List(a.length(), a::getString) }.mapTo(HashSet()) { own[it] ?: it }))
            val expect = c.getJSONObject("expect")
            val saved = ProgressDb(ctx, Decks.current.progressFilename).use { it.loadAll() }
            for ((key, p) in records(expect.getJSONObject("records"))) assertEquals("$name: $key", listOf(p, p), listOf(saved[key], Repo.progress(Repo.word(key)!!)))
            val cards = ImportLibrary(ctx).use { lib -> lib.cards("sr").associate { it.id to it.progress } }
            for ((key, p) in records(expect.optJSONObject("cards"))) {
                val id = own.getValue(key)
                assertEquals("$name: $key", listOf(p, p), listOf(cards[id], Repo.progress(Repo.word(id)!!)))
            }
        }
    }

    @Test
    fun aLibraryThatRefusesTheWriteLeavesEveryStar() {
        val notify = Repo.onLibraryWriteError
        var told = 0
        Repo.onLibraryWriteError = { told++ }
        val ctx = RuntimeEnvironment.getApplication()
        try {
            start(cases("clear")[2])
            val before = favourites()
            assertEquals(2, before.size)
            ImportLibrary(ctx).use { it.writableDatabase.execSQL("CREATE TRIGGER refuse BEFORE UPDATE ON progress BEGIN SELECT RAISE(ABORT,'full'); END") }
            assertFalse(clear(before))
            assertEquals(1, told)
            assertEquals(before, favourites())
            ImportLibrary(ctx).use { it.writableDatabase.execSQL("DROP TRIGGER refuse") }
            assertTrue(clear(before))
            assertEquals(emptySet<String>(), favourites())
        } finally {
            Repo.onLibraryWriteError = notify
        }
    }

    @Test
    fun clearedWhileTheyAloneAreLearnedTheFavouritesKeepTheWayBack() {
        start(cases("clear")[2])
        Repo.setCategories(setOf("L2"))
        Repo.learnFavOnly()
        awaitLoad()
        Repo.step(1)
        val shown = Repo.current()!!.key
        assertTrue(shown in favourites())
        assertTrue(clear(favourites()))
        // The card on the screen stays until the next one, and then there is none.
        assertEquals(shown, Repo.current()?.key)
        Repo.step(1)
        assertNull(Repo.current())
        assertEquals(setOf("L2"), Repo.favSaved())
        Repo.learnFavSaved()
        awaitLoad()
        assertEquals(setOf("L2"), Repo.categories)
    }

    @Test
    fun eachPairOfOneLanguageLearnedKeepsItsOwnFavourites() {
        val deck = fixture.getJSONObject("deck")
        val key = deck.getString("key")
        val legacy = deck.getString("legacyKey")
        val first = deck.getString("first")
        val second = deck.getString("second")
        awaitLoad()
        switchTo(first)
        val ctx = RuntimeEnvironment.getApplication()
        ProgressDb(ctx, Decks.current.progressFilename).use { it.put(legacy, Progress(fav = true)) }
        Repo.init(ctx)
        Repo.loadAsync()
        awaitLoad()
        Repo.toggleFav(Repo.word(key)!!)
        Repo.answer(Repo.word(key)!!, State.KNOWN, learned = true)
        awaitLoad()
        assertEquals(setOf(key, legacy), favourites())

        switchTo(second)
        assertFalse(Repo.starred(Repo.word(key)!!))
        assertEquals(State.KNOWN, Repo.progress(Repo.word(key)!!).state)
        assertEquals(setOf(legacy), favourites())
        Repo.toggleFav(Repo.word(legacy)!!)
        assertEquals(emptySet<String>(), favourites())
        Repo.toggleFav(Repo.word(key)!!)
        assertEquals(1, Repo.counts()["M:fav"]?.get(0))
        awaitLoad()

        switchTo(first)
        assertEquals(setOf(key, legacy), favourites())
        Repo.toggleFav(Repo.word(key)!!)
        assertEquals(setOf(legacy), favourites())
        awaitLoad()
        val firstNative = Decks.current.native
        val secondNative = Decks.all.first { it.id == second }.native
        assertEquals(mapOf(firstNative to false, secondNative to true), ProgressDb(ctx, Decks.current.progressFilename).use { it.loadAll()[key]?.favs })
        assertTrue(JSONObject(Backup.export()).getJSONObject("progress").getJSONObject(key).getJSONObject("favs").getBoolean(secondNative))

        switchTo(second)
        assertEquals(setOf(key), favourites())
    }
}
