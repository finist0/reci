package org.kostja.reci

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Progress
import org.kostja.reci.data.ProgressDb
import org.kostja.reci.data.Repo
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
