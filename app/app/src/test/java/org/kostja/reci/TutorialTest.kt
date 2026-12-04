package org.kostja.reci

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Tutorial
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar
import java.util.TimeZone

// When the invitation to the tour and the hints come, by the scenarios of tests/tutorial.json,
// which web/tests/tutorial.test.mjs and ReciCore's TutorialTests.swift run too; and the shared
// texts: ./gradlew testDebugUnitTest --tests org.kostja.reci.TutorialTest.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TutorialTest {
    private val fixture = JSONObject(File("../../tests/tutorial.json").readText())
    private val content = Tutorial.parse(
        JSONObject().put("limits", fixture.getJSONObject("limits")).put("hints", fixture.getJSONArray("hints")).toString()
    )

    private fun run(sc: JSONObject) {
        val c = content
        val name = sc.getString("name")
        var s: Tutorial.State? = sc.optJSONObject("begin")?.let { Tutorial.settle(Tutorial.begin(it.getInt("day")), it.getInt("seen"), c) }
        val steps = sc.getJSONArray("steps")
        for (i in 0 until steps.length()) {
            val step = steps.getJSONObject(i)
            val at = "$name, step ${i + 1}"
            val inv = step.optJSONObject("invite")
            when {
                inv != null -> assertEquals(
                    at, step.getBoolean("expect"),
                    Tutorial.invite(s, inv.getInt("day"), inv.getInt("seen"), inv.optBoolean("news"), inv.optBoolean("busy"), c),
                )
                step.has("hint") -> {
                    val (show, after) = Tutorial.hint(
                        s, step.getString("hint"), step.getInt("day"), step.getInt("card"), step.optBoolean("news"), step.optBoolean("busy"), c,
                    )
                    assertEquals(at, step.getBoolean("expect"), show)
                    s = after
                }
                else -> s = when (step.getString("do")) {
                    "invited" -> Tutorial.invited(s, step.getInt("day"), c)
                    "later" -> Tutorial.later(s, step.getInt("day"), c)
                    "tour" -> Tutorial.toured(s)
                    "settle" -> Tutorial.settle(s, step.getInt("seen"), c)
                    "import" -> Tutorial.imported(s, step.getInt("seen"), c)
                    "close" -> Tutorial.closed(s, step.getString("id"))
                    "reset" -> Tutorial.resetHints(s)
                    else -> throw AssertionError("$at: unknown step")
                }
            }
        }
    }

    @Test
    fun scenarios() {
        val all = fixture.getJSONArray("scenarios")
        for (i in 0 until all.length()) run(all.getJSONObject(i))
    }

    @Test
    fun filters() {
        val all = fixture.getJSONArray("filters")
        for (i in 0 until all.length()) {
            val f = all.getJSONObject(i)
            val item = Tutorial.parse(JSONObject().put("hints", org.json.JSONArray().put(f.getJSONObject("item"))).toString()).hints.single()
            val ctx = f.getJSONObject("ctx")
            val has = ctx.optJSONArray("has")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
            val got = Tutorial.visible(item, Tutorial.Context(ctx.getString("platform"), ctx.getString("target"), has, ctx.optBoolean("reader")))
            assertEquals(f.getString("name"), if (f.isNull("expect")) null else f.getString("expect"), got)
        }
    }

    @Test
    fun steps() {
        val c = Tutorial.parse(JSONObject().put("tour", fixture.getJSONArray("tour")).toString())
        val all = fixture.getJSONArray("steps")
        for (i in 0 until all.length()) {
            val case = all.getJSONObject(i)
            val has = case.getJSONArray("has").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
            val expect = case.getJSONArray("expect").let { a -> (0 until a.length()).map { a.getString(it) } }
            assertEquals(case.getString("name"), expect, Tutorial.steps(c, Tutorial.Context(target = "sr", has = has)).map { it.id })
        }
    }

    @Test
    fun theStateSurvivesTheStorageFormat() {
        val s = Tutorial.hint(Tutorial.settle(Tutorial.begin(3), 0, content), "links", 3, 7, false, false, content).second!!
        assertEquals(s, Tutorial.State.fromJson(s.toJson()))
        // An unsettled state keeps its "not decided yet".
        val fresh = Tutorial.begin(1)
        assertEquals(fresh, Tutorial.State.fromJson(fresh.toJson()))
        assertNull(Tutorial.State.fromJson(fresh.toJson())!!.exp)
        assertNull(Tutorial.State.fromJson("off"))
    }

    @Test
    fun theLocalDayChangesAtLocalMidnight() {
        val zone = TimeZone.getTimeZone("Europe/Belgrade")
        val cal = Calendar.getInstance(zone).apply { clear(); set(2026, Calendar.DECEMBER, 4, 23, 59) }
        val late = cal.timeInMillis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 1)
        assertEquals(Tutorial.today(late, zone) + 1, Tutorial.today(late + 2 * 60_000, zone))
        assertEquals(Tutorial.today(late, zone), Tutorial.today(cal.timeInMillis, zone))
    }

    // The shared texts: every hint the apps ask for, short enough for a strip over the buttons.
    @Test
    fun theSharedFileHasTheHintsTheAppsShow() {
        val c = Tutorial.parse(File("src/main/assets/tutorial.json").readText())
        assertEquals(listOf("article", "check", "links", "search"), c.hints.mapNotNull { it.id }.sorted())
        for (h in c.hints) assertTrue("${h.id} is ${h.text.length} long", h.text.length <= 90)
        assertEquals("2.8", c.hints.single { it.id == "search" }.since)
        assertEquals(listOf("hold", "back", "links", "star", "learn", "search"), c.tour.map { it.id })
        assertTrue(c.invite!!.text.isNotEmpty())
        assertEquals(setOf("sr", "ru"), c.demo.keys)
    }
}
