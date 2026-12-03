package org.kostja.reci

import android.os.Looper
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Progress
import org.kostja.reci.data.ProgressDb
import org.kostja.reci.data.Renamed
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// tests/renamed.json against Renamed (repo.js and RenamedTests.swift run it too), then the real decks.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RenamedTest {
    private val fixture = JSONObject(File("../../tests/renamed.json").readText())

    // Saved before there were schedules: no ivl, ease or lapses, and the move must not add them.
    private val learned = Progress(State.KNOWN, fav = true, seen = 12, last = 1767225600000, due = 1768435200000, step = 1, phase = Repo.LEARNED)
    private val scheduled = learned.copy(ivl = 25, ease = 290, lapses = 1)
    private val intro = Progress(State.DONT_KNOW, seen = 1, last = 1767312000000, phase = Repo.INTRO)
    private val merged = learned.copy(seen = 13, last = 1767312000000)

    private fun progress(o: JSONObject) = Progress(
        State.entries[o.getInt("state")], o.getBoolean("fav"), o.getInt("seen"), o.getLong("last"),
        o.getLong("due"), o.getInt("step"), o.getInt("phase"), o.getInt("streak"), o.getInt("showAt"),
        o.optInt("ivl"), o.optInt("ease"), o.optInt("lapses"),
    )

    private fun progressMap(o: JSONObject) = o.keys().asSequence().associateWith { progress(o.getJSONObject(it)) }

    private fun json(o: Progress) =
        JSONObject().put("state", o.state.ordinal).put("fav", o.fav).put("seen", o.seen).put("last", o.last)
            .put("due", o.due).put("step", o.step).put("phase", o.phase).put("streak", o.streak).put("showAt", o.showAt)
            .put("ivl", o.ivl).put("ease", o.ease).put("lapses", o.lapses)

    private fun waitIo() {
        val done = CountDownLatch(1)
        Repo.afterLoad { done.countDown() }
        assertTrue("dictionary did not load", done.await(60, TimeUnit.SECONDS))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun db() = ProgressDb(RuntimeEnvironment.getApplication())

    @Test
    fun theSharedCases() {
        val cases = fixture.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val name = c.getString("name")
            val cards = c.getJSONArray("cards").let { a ->
                List(a.length()) { j ->
                    val card = a.getJSONArray(j)
                    val was = card.getJSONArray(1)
                    card.getString(0) to List(was.length()) { was.getString(it) }
                }
            }
            // A case taken from a deck fails when the merge is rolled back in the data.
            if (c.has("deck")) {
                waitIo()
                assertEquals(name, c.getString("deck"), Decks.current.id)
                for ((key, was) in cards) {
                    assertNotNull(key, Repo.word(key))
                    assertEquals(key, was, Repo.word(key)!!.was)
                    for (old in was) assertNull(old, Repo.word(old))
                }
            }
            val before = progressMap(c.getJSONObject("progress"))
            val expect = progressMap(c.getJSONObject("expect"))
            val m = Renamed.moves(cards, before)
            assertEquals(name, expect, m.applyTo(before))
            val forget = c.getJSONArray("forget").let { a -> List(a.length()) { a.getString(it) } }
            assertEquals(name, forget, (m.put.keys + m.drop).sorted())
            assertEquals("$name: a second run", expect, Renamed.moves(cards, expect).applyTo(expect))
        }
    }

    @Test
    fun theDeckNamesTheMisspeltKeyInTheCardThatTookItOver() {
        waitIo()
        assertNull(Repo.word("ињекција"))
        assertEquals(listOf("ињекција"), Repo.word("инјекција")!!.was)
    }

    // The English deck of the same language shares the progress and reads it anew, as a start does.
    @Test
    fun progressUnderAMergedKeyReachesItsCardWhenTheDictionaryLoads() {
        waitIo()
        db().put("ињекција", learned)
        db().put("инјекција", intro)
        Prefs.setCurrent(Prefs.position, "инјекција", null)
        Prefs.pendingAnswer = JSONObject().put("key", "инјекција").put("state", State.DONT_KNOW.ordinal).put("learned", false)
            .put("before", json(Progress(seen = 1))).toString()
        try {
            Repo.switchDeck("sr-en")
            waitIo()
            assertEquals("sr-en", Decks.current.id)
            val all = Repo.allProgress()
            assertEquals(merged, all["инјекција"])
            assertFalse("ињекција" in all)
            val saved = db().loadAll()
            assertEquals(merged, saved["инјекција"])
            assertFalse("ињекција" in saved)
            // A changed answer pending on the kept card would bring back its record before the move.
            val w = Repo.word("инјекција")!!
            assertEquals("", Prefs.pendingAnswer)
            assertNull(Repo.answerOf(w))
            Repo.answer(w, State.KNOWN)
            assertEquals(Repo.LEARNED, Repo.allProgress()["инјекција"]!!.phase)
        } finally {
            Repo.switchDeck("sr-ru")
            waitIo()
        }
    }

    @Test
    fun progressUnderAMergedKeyReachesItsCardFromAProgressFile() {
        val file = JSONObject().put("app", "reci").put("format", 1)
            .put("progress", JSONObject().put("ињекција", json(scheduled)).put("инјекција", json(intro)).put("кућа", json(intro)))
        assertEquals(3, Backup.import(file.toString()))
        val got = scheduled.copy(seen = 13, last = 1767312000000)
        val all = Repo.allProgress()
        assertEquals(got, all["инјекција"])
        assertEquals(intro, all["кућа"])
        assertFalse("ињекција" in all)
        val saved = db().loadAll()
        assertEquals(got, saved["инјекција"])
        assertFalse("ињекција" in saved)
        assertEquals("sr-ru", Prefs.deck)
    }

    @Test
    fun aDictionaryPatchThatMergesCardsMovesTheProgressAtOnce() {
        waitIo()
        val file = JSONObject().put("app", "reci").put("format", 1).put("progress", JSONObject().put("кућа-стара", json(learned)))
        Backup.import(file.toString())
        val shipped = Repo.words
        val kuca = Repo.word("кућа")!!
        Repo.answer(kuca, State.DONT_KNOW)
        assertTrue(Repo.answerOf(kuca) != null)
        try {
            Repo.swap(shipped.map { if (it.key == "кућа") it.copy(was = listOf("кућа-стара")) else it })
            val all = Repo.allProgress()
            assertFalse("кућа-стара" in all)
            assertEquals(Repo.LEARNED, all["кућа"]!!.phase)
            assertFalse("кућа-стара" in db().loadAll())
            assertNull(Repo.answerOf(kuca))
        } finally {
            Repo.swap(shipped)
        }
    }

    // The Russian decks keep their progress apart from the Serbian ones, in a database of their own.
    @Test
    fun theRussianDecksMoveTheProgressOfAMergedKeyInTheirOwnDatabase() {
        waitIo()
        val yen = learned.copy(ivl = 21, ease = 310)
        val ru = ProgressDb(RuntimeEnvironment.getApplication(), "progress-ru-sr.db")
        ru.put("йена", yen)
        ru.put("иена", intro)
        val serbian = db().loadAll()
        try {
            Repo.switchDeck("ru-sr")
            waitIo()
            assertEquals("ru-sr", Decks.current.id)
            assertNull(Repo.word("йена"))
            assertEquals(listOf("йена"), Repo.word("иена")!!.was)
            val got = yen.copy(seen = 13, last = 1767312000000)
            assertEquals(got, Repo.allProgress()["иена"])
            assertFalse("йена" in Repo.allProgress())
            waitIo()
            val saved = ru.loadAll()
            assertEquals(got, saved["иена"])
            assertFalse("йена" in saved)
            assertEquals(serbian, db().loadAll())
            Repo.switchDeck("ru-en")
            waitIo()
            assertEquals(listOf("йена"), Repo.word("иена")!!.was)
            assertEquals(got, Repo.allProgress()["иена"])
        } finally {
            Repo.switchDeck("sr-ru")
            waitIo()
        }
    }
}
