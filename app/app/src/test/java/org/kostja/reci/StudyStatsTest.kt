package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Progress
import org.kostja.reci.data.ProgressDb
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.kostja.reci.data.StudyDays
import org.kostja.reci.data.StudyStats
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZoneId

// Runs tests/study-stats.json, the numbers of «Мой прогресс», against StudyStats;
// web/tests/study-stats.test.mjs and StudyStatsTests.swift run the same cases.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StudyStatsTest {
    private fun ints(a: JSONArray) = List(a.length()) { a.getInt(it) }

    @Test
    fun everyCase() {
        val cases = JSONArray(File("../../tests/study-stats.json").readText())
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val words = c.getJSONArray("words").let { a -> List(a.length()) { a.getJSONObject(it) } }
                .filter { it.optString("pos") !in setOf("compare", "note") }
                .map { StudyStats.Item(it.getString("key"), Backup.decode(it.getJSONObject("p")), it.optBoolean("chosen", true)) }
            val s = StudyStats.of(words, c.getLong("now"), ZoneId.of(c.getString("zone")), c.getBoolean("reviewKnown"))
            val name = c.getString("name")
            val e = c.getJSONObject("expect")
            val got = mapOf(
                "known" to s.known, "strong" to s.strong, "working" to s.working, "fresh" to s.fresh, "unknown" to s.unknown,
                "recent" to s.recent, "earlier" to s.earlier, "undated" to s.undated, "weekday" to s.weekday,
            )
            for ((k, n) in got) assertEquals("$name: $k", e.getInt(k), n)
            assertEquals("$name: hard", e.getJSONArray("hard").let { a -> List(a.length()) { a.getString(it) } }, s.hard.map { it.key })
            val r: JSONObject? = e.optJSONObject("reviews")
            assertEquals("$name: reviews", r?.let { listOf(it.getInt("now"), ints(it.getJSONArray("days")), it.getInt("month")) },
                s.reviews?.let { listOf(it.now, it.days, it.month) })
        }
    }

    @Test
    fun thePicturesOfEveryCase() {
        val cases = JSONArray(File("../../tests/study-stats.json").readText())
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val name = c.getString("name")
            val cards = c.getJSONArray("words").let { a -> List(a.length()) { a.getJSONObject(it) } }
                .map { Backup.decode(it.getJSONObject("p")) to (it.optString("pos") in setOf("compare", "note")) }
            val journal = if (c.has("studyDaysFrom")) StudyDays.Journal(ints(c.getJSONArray("studyDays")).map { it.toLong() }, c.getLong("studyDaysFrom")) else null
            val d = StudyDays.of(cards, journal, c.getLong("now"), ZoneId.of(c.getString("zone")))
            val e = c.getJSONObject("days")
            assertEquals("$name: learned", e.getJSONArray("learned").let { a -> List(a.length()) { ints(a.getJSONArray(it)) } }, d.learned)
            assertEquals("$name: row", e.getInt("row"), d.row)
            assertEquals("$name: atLeast", e.getBoolean("atLeast"), d.atLeast)
            assertEquals("$name: last", if (e.isNull("last")) null else e.getLong("last"), d.last)
            assertEquals("$name: weeks", List(35) { e.getLong("monday") + it }, d.weeks.map { it.day })
            assertEquals("$name: on", ints(e.getJSONArray("on")).map { it.toLong() }, d.weeks.filter { it.on }.map { it.day })
            assertEquals("$name: note", e.getBoolean("note"), d.partial)
        }
    }

    @Test
    fun theWordsOfAnotherLanguageAreNotCounted() {
        awaitLoad()
        val learned = Progress(State.KNOWN, phase = Repo.LEARNED, ivl = 7, due = 1767830000000)
        ProgressDb(RuntimeEnvironment.getApplication()).use { it.put("вода", learned) }
        try {
            // The English deck of the same language shares the progress and reads it anew.
            Repo.switchDeck("sr-en")
            awaitLoad()
            assertEquals("sr-en", Decks.current.id)
            assertEquals(1, Repo.progressStats().known)
            Repo.switchDeck("ru-sr")
            awaitLoad()
            assertEquals("ru-sr", Decks.current.id)
            assertEquals(0, Repo.progressStats().known)
        } finally {
            Repo.switchDeck("sr-ru")
            awaitLoad()
            Repo.resetAll()
        }
    }
}
