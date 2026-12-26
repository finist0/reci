package org.kostja.reci

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.AnswerWays
import org.kostja.reci.data.AnswerWays.Turns
import org.kostja.reci.data.AnswerWays.Way
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Prefs
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

// The ways of answering: the cases of tests/answer-ways.json, which the web and the iPhone run too,
// and how the choice of an older version, of a file and of the last start gets here.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AnswerWaysTest {
    private val fixture = JSONObject(File("../../tests/answer-ways.json").readText())
    private val app get() = RuntimeEnvironment.getApplication()
    private val sp get() = app.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    private val old = listOf("type_answer", "letter_tiles", "letter_snake")

    @Before
    fun fresh() {
        sp.edit().clear().commit()
    }

    private fun strings(a: JSONArray) = (0 until a.length()).map(a::getString)
    private fun cases(name: String) = fixture.getJSONArray(name).let { a -> (0 until a.length()).map(a::getJSONArray) }

    @Test
    fun theWaysAndTheSettingOfANewUserAreTheSharedOnes() {
        assertEquals(strings(fixture.getJSONArray("ways")), Way.entries.map { it.id })
        assertEquals(fixture.getString("default"), Prefs.answerWays)
    }

    @Test
    fun aSettingTurnsItsWaysOnAndAlwaysOneAtLeast() {
        for (c in cases("chosen")) {
            val setting = if (c.isNull(0)) null else c.getString(0)
            assertEquals("$setting", strings(c.getJSONArray(1)), AnswerWays.chosen(setting).map { it.id })
        }
        for (c in cases("tapped")) {
            val way = Way.entries.first { it.id == c.getString(1) }
            assertEquals("$c", c.getString(2), AnswerWays.tapped(c.getString(0), way))
        }
    }

    // The state goes through its text before each step, as it does over a new start of the app.
    @Test
    fun theTurnsAreTheSharedOnes() {
        val lists = fixture.getJSONArray("turns")
        for (i in 0 until lists.length()) {
            val list = lists.getJSONObject(i)
            val steps = list.getJSONArray("steps")
            var state = Turns()
            for (j in 0 until steps.length()) {
                val step = steps.getJSONObject(j)
                val fits = strings(step.getJSONArray("fits"))
                val what = "${list.getString("name")}, step ${j + 1}"
                val (next, way) = AnswerWays.turn(Turns.fromJson(state.toJson()), step.getString("id"), step.getString("ways")) { it.id in fits }
                assertEquals(what, step.getString("way"), way.id)
                assertEquals(what, strings(step.getJSONArray("used")), next.used.map { it.id })
                state = next
            }
        }
    }

    @Test
    fun anUpdateKeepsTheWayChosenBefore() {
        for (c in cases("upgraded")) {
            val was = c.getJSONObject(0)
            sp.edit().clear()
                .putBoolean("type_answer", was.getBoolean("typeAnswer"))
                .putBoolean("letter_tiles", was.getBoolean("letterTiles"))
                .putBoolean("letter_snake", was.getBoolean("letterSnake")).commit()
            repeat(2) {
                Prefs.init(app)
                assertEquals("$was", c.getString(1), Prefs.answerWays)
                assertTrue(old.none(sp::contains))
            }
        }
    }

    // 2.25 wrote a setting only once it was touched.
    @Test
    fun anUpdateReadsOneOldSettingAloneAndLeavesANewChoice() {
        sp.edit().putBoolean("letter_snake", true).commit()
        Prefs.init(app)
        assertEquals("snake", Prefs.answerWays)
        sp.edit().putBoolean("type_answer", true).putString("answer_ways", "buttons,tiles").commit()
        Prefs.init(app)
        assertEquals("buttons,tiles", Prefs.answerWays)
        assertFalse(sp.contains("type_answer"))
    }

    @Test
    fun aFileBringsItsWaysAndOneOf225ItsWay() {
        Prefs.answerWays = "tiles,typing"
        val file = Prefs.exportJson()
        assertEquals("tiles,typing", file.getString("answerWays"))
        Prefs.answerWays = "buttons"
        Prefs.importJson(file)
        assertEquals("tiles,typing", Prefs.answerWays)
        Prefs.importJson(JSONObject().put("typeAnswer", false).put("letterTiles", false).put("letterSnake", true))
        assertEquals("snake", Prefs.answerWays)
        assertTrue(old.none(sp::contains))
        Prefs.importJson(JSONObject().put("cardMode", 1))
        assertEquals("a file older than the setting leaves it", "snake", Prefs.answerWays)
    }

    @Test
    fun aFullBackupBringsThemTooAndAnUndoOfOneBegunBy225GivesTheWayBack() {
        val deck = Backup.scopeDeck("sr")
        Prefs.restoreScope(deck, JSONObject().put("answerWays", "buttons,snake"), true, false, null)
        assertEquals("buttons,snake", Prefs.answerWays)
        Prefs.restoreScope(deck, JSONObject().put("typeAnswer", false).put("letterTiles", true), true, false, null)
        assertEquals("tiles", Prefs.answerWays)
        Prefs.undoScope(deck, JSONObject().put("type_answer", true).put("letter_snake", true))
        assertEquals("typing", Prefs.answerWays)
        assertTrue(old.none(sp::contains))
    }

    @Test
    fun theTurnsAreKeptOnThePhoneAndGoIntoNoFile() {
        val turns = Turns(listOf(Way.TILES), listOf("вода#3" to Way.TILES))
        Prefs.answerTurns = turns
        Prefs.init(app)
        assertEquals(turns, Prefs.answerTurns)
        assertFalse("вода#3" in Prefs.exportJson().toString())
        assertFalse("вода#3" in Prefs.scopeJson(Decks.current).toString())
    }
}
