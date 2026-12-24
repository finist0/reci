package org.kostja.reci

import org.json.JSONObject
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Order
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.SearchCore
import org.kostja.reci.data.Progress
import org.kostja.reci.data.ProgressDb
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

// Loads tests/progress-sample.json, the file web/tests/backup.test.mjs loads in the web version,
// so a progress file saved by either version opens in the other.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupTest {
    private val sample = File("../../tests/progress-sample.json").readText()
    private val json = JSONObject(sample)

    // Schedules no step could give, so a field lost on the way does not come back derived from step.
    private val scheduled = File("../../tests/progress-schedule.json").readText()

    private fun expected(file: JSONObject = json): Map<String, Progress> {
        val src = file.getJSONObject("progress")
        return src.keys().asSequence().associateWith { key ->
            val p = src.getJSONObject(key)
            Progress(
                State.entries[p.getInt("state")], p.getBoolean("fav"), p.getInt("seen"), p.getLong("last"),
                p.getLong("due"), p.getInt("step"), p.getInt("phase"), p.getInt("streak"), p.getLong("showAt"),
                p.optInt("ivl"), p.optInt("ease"), p.optInt("lapses"),
                learnedAt = p.optLong("learnedAt"),
            )
        }
    }

    @Test
    fun loadsEveryWordAndSetting() {
        assertEquals(json.getJSONObject("progress").length(), Backup.import(sample))
        assertEquals(expected(), Repo.allProgress())
        assertEquals(expected(), ProgressDb(RuntimeEnvironment.getApplication()).loadAll())
        assertEquals(true, Prefs.latinFirst)
        assertEquals(false, Prefs.showBothScripts)
        assertEquals(2, Prefs.cardMode)
        assertEquals(30, Prefs.activeSize)
        assertEquals(123, Prefs.cardCount)
        assertEquals(false, Prefs.reviewKnown)
        assertEquals(false, Prefs.accentKey)
        assertEquals(0, Prefs.accentMode)
        assertEquals(5, Prefs.theme)
        assertEquals(48, Prefs.wordSize)
        assertEquals(Order.RANDOM, Prefs.order)
        assertEquals(setOf("L2", "T:food", "X:note"), Prefs.categories)
        assertEquals(false, Prefs.searchKeys)
        assertEquals(true, Prefs.searchByMeaning)
        assertEquals("an older choice of translations is the Russian direction", "ru",
            SearchCore.effectiveDir(Prefs.searchDir, Prefs.searchByMeaning, "sr", "ru"))
    }

    @Test
    fun savedFileHasTheSameFields() {
        Backup.import(sample)
        val out = JSONObject(Backup.export())
        assertEquals("reci", out.getString("app"))
        assertEquals(json.getInt("format"), out.getInt("format"))
        assertEquals(json.getJSONObject("progress").toMap(), out.getJSONObject("progress").toMap())
        val prefs = json.getJSONObject("prefs")
        val saved = out.getJSONObject("prefs")
        for (k in prefs.keys()) {
            when (k) {
                "currentKey", "todayDate", "todayCount", "shuffleSeed" -> {}
                // The hint settings of 2.8 are no more.
                "hintDone", "newKnownCount" -> assertFalse(k, saved.has(k))
                "categories" -> assertEquals(k, prefs.getJSONArray(k).toSet(), saved.getJSONArray(k).toSet())
                else -> assertEquals(k, prefs.get(k), saved.get(k))
            }
        }
    }

    // A file of 2.8 or of today's iPhone app and web has the settings of the hints of 2.8: it
    // loads all the same, and they do not come back on this phone.
    @Test
    fun aFileWithTheHintSettingsOf28StillLoads() {
        assertTrue(json.getJSONObject("prefs").has("hintDone"))
        assertTrue(json.getJSONObject("prefs").has("newKnownCount"))
        assertEquals(json.getJSONObject("progress").length(), Backup.import(sample))
        assertEquals(expected(), Repo.allProgress())
        val sp = RuntimeEnvironment.getApplication().getSharedPreferences("prefs", Context.MODE_PRIVATE)
        assertFalse(sp.contains("hint_done"))
        assertFalse(sp.contains("new_known_count"))
        val saved = JSONObject(Backup.export()).getJSONObject("prefs")
        assertFalse(saved.has("hintDone"))
        assertFalse(saved.has("newKnownCount"))
    }

    @Test
    fun keepsTheScheduleOfEachWord() {
        val want = expected(JSONObject(scheduled))
        assertEquals(want.size, Backup.import(scheduled))
        assertEquals(want, Repo.allProgress())
        assertEquals(want, ProgressDb(RuntimeEnvironment.getApplication()).loadAll())
        // The records of the versions before come back as they were: no field added, no due moved.
        val out = JSONObject(Backup.export())
        assertEquals(JSONObject(scheduled).getJSONObject("progress").toMap(), out.getJSONObject("progress").toMap())
    }

    @Test
    fun aBrokenScheduleFieldCountsAsZero() {
        val broken = JSONObject(File("../../tests/progress-schedule-broken.json").readText())
        assertEquals(broken.getJSONObject("progress").length(), Backup.import(broken.toString()))
        val all = Repo.allProgress()
        val want = broken.getJSONObject("expected")
        for (key in want.keys()) {
            val p = all.getValue(key)
            val w = want.getJSONObject(key)
            assertEquals(key, listOf(w.getInt("ivl"), w.getInt("ease"), w.getInt("lapses")), listOf(p.ivl, p.ease, p.lapses))
            assertEquals(key, w.getLong("learnedAt"), p.learnedAt)
            assertEquals(key, broken.getJSONObject("progress").getJSONObject(key).getLong("due"), p.due)
        }
    }

    @Test
    fun refusesAnotherKindOfFile() {
        Backup.import(sample)
        assertThrows(Exception::class.java) { Backup.import("{\"hello\": 1}") }
        assertThrows(Exception::class.java) { Backup.import("not json") }
        assertEquals(expected(), Repo.allProgress())
    }

    private fun JSONObject.toMap(): Map<String, Any> =
        keys().asSequence().associateWith { k -> get(k).let { if (it is JSONObject) it.toMap() else it } }

    private fun org.json.JSONArray.toSet() = (0 until length()).map { getString(it) }.toSet()
}
