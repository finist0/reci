package org.kostja.reci

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.AnkiCard
import org.kostja.reci.data.AnkiSection
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Decks
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// tests/fav-pairs.json: what «Учить только их» in the favourites replaced, over language pairs and
// imported decks (web fav-pairs.test.mjs and FavPairsTests.swift run it too).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FavPairsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private var section = ""

    private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }.toSet()

    private fun names(ids: Set<String>) = ids.map { if (it == section) "S" else it }.toSet()

    private fun reload() {
        ImportLibrary(ctx).use { Decks.refreshPairs(it.pairs()) }
        Repo.refreshLibrary()
        awaitLoad()
    }

    private fun run(step: JSONObject) {
        when (val name = step.getString("do")) {
            "choose" -> Repo.setCategories(strings(step.getJSONArray("ids")).map { if (it == "S") section else it }.toSet())
            "favOnly" -> Repo.learnFavOnly()
            "favOff" -> Repo.learnFavSaved()
            "pair" -> Repo.switchDeck(step.getString("deck"))
            "restart" -> Repo.init(ctx)
            "import", "importLearn" -> {
                val card = AnkiCard("1", "1", "g", listOf(AnkiSection("1", "Travel")), "воз", "поезд", null, null, null)
                ImportLibrary(ctx).use { lib ->
                    lib.commit("Travel", "sr", "ru", AnkiPreview(listOf(card), 0, 0, 0, 0), "travel", lib.revision)
                    section = lib.sections("sr", "ru").single().id
                }
                reload()
                // As ImportActivity does.
                if (name == "importLearn") Repo.setCategories(setOf(section))
            }
            "delete" -> {
                ImportLibrary(ctx).use { it.delete("travel", it.revision) }
                reload()
            }
            else -> error("unknown step $name")
        }
        awaitLoad()
    }

    @Test
    fun theWayBackFollowsThePairAndLeavesOutADeletedDeck() {
        ctx.deleteDatabase("import-library.db")
        Decks.refreshPairs(emptyList())
        Prefs.deck = "sr-ru"
        Repo.init(ctx)
        awaitLoad()
        val steps = JSONObject(File("../../tests/fav-pairs.json").readText()).getJSONArray("steps")
        for (i in 0 until steps.length()) {
            val step = steps.getJSONObject(i)
            run(step)
            val at = "step ${i + 1} $step"
            if (step.has("learned")) assertEquals(at, strings(step.getJSONArray("learned")), names(Repo.categories))
            if (step.has("saved")) assertEquals(at, strings(step.getJSONArray("saved")), names(Repo.favSaved()))
        }
    }

    // It stays out of a backup, and a loaded one drops it.
    @Test
    fun aBackupLeavesNothingToGoBackTo() {
        Repo.init(ctx)
        awaitLoad()
        Repo.setCategories(setOf("L3"))
        Repo.learnFavOnly()
        awaitLoad()
        assertEquals(setOf("L3"), Repo.favSaved())
        val file = Backup.export()
        assertFalse(JSONObject(file).getJSONObject("prefs").keys().asSequence().any { "fav" in it.lowercase() })
        val scope = Prefs.scopeJson(Decks.current)
        Prefs.restoreScope(Decks.current, scope, globals = true, legacy = false, journal = null)
        assertTrue(Repo.learnsFavOnly())
        assertEquals(emptySet<String>(), Repo.favSaved())
        Repo.setCategories(setOf("L3"))
        Repo.learnFavOnly()
        Backup.import(file)
        assertEquals(emptySet<String>(), Repo.favSaved())
    }
}
