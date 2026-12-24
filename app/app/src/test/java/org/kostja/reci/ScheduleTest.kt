package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Progress
import org.kostja.reci.data.Schedule
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// Runs tests/schedule.json, the review schedule as a table of transitions, against Schedule;
// web/tests/schedule.test.mjs and ScheduleTests.swift run the same table.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScheduleTest {
    private val rows = JSONArray(File("../../tests/schedule.json").readText())

    private fun progress(o: JSONObject): Progress {
        var p = Progress()
        for (k in o.keys()) {
            p = when (k) {
                "step" -> p.copy(step = o.getInt(k))
                "due" -> p.copy(due = o.getLong(k))
                "ivl" -> p.copy(ivl = o.getInt(k))
                "ease" -> p.copy(ease = o.getInt(k))
                "lapses" -> p.copy(lapses = o.getInt(k))
                "learnedAt" -> p.copy(learnedAt = o.getLong(k))
                else -> error("unknown field $k")
            }
        }
        return p
    }

    private fun field(p: Progress, k: String): Long = when (k) {
        "step" -> p.step.toLong()
        "due" -> p.due
        "ivl" -> p.ivl.toLong()
        "ease" -> p.ease.toLong()
        "lapses" -> p.lapses.toLong()
        "learnedAt" -> p.learnedAt
        else -> error("unknown field $k")
    }

    @Test
    fun everyRow() {
        val events = HashSet<String>()
        val wrong = ArrayList<String>()
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val before = progress(r.getJSONObject("before"))
            val now = r.getLong("now")
            val after = when (val e = r.getString("event")) {
                "miss" -> Schedule.missed(before)
                "learn" -> Schedule.learned(before, now, long = false)
                "long" -> Schedule.learned(before, now, long = true)
                "pass" -> Schedule.passed(before, now)
                "fail" -> Schedule.failed(before)
                else -> error("unknown event $e")
            }
            events += r.getString("event")
            val want = r.getJSONObject("after")
            for (k in want.keys()) {
                if (field(after, k) != want.getLong(k)) wrong += "${r.getString("event")}: ${r.getString("name")}: $k ${field(after, k)}, not ${want.getLong(k)}"
            }
        }
        assertEquals(setOf("miss", "learn", "long", "pass", "fail"), events)
        assertEquals("", wrong.joinToString("\n"))
    }
}
