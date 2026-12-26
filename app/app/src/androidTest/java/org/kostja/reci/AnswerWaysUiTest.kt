package org.kostja.reci

import android.content.Intent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.lock.LockActivity
import org.kostja.reci.ui.AppActivity

// Several ways of answering, on the settings page and on the cards that take them in turn. The rule
// itself is the matter of AnswerWaysTest.
@RunWith(AndroidJUnit4::class)
class AnswerWaysUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<AppActivity>

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        // Words only, all of them long enough for the tiles.
        Repo.setCategories(setOf("L3"))
        waitIo()
        Repo.resetPosition()
        Prefs.cardMode = 1
    }

    @After
    fun close() {
        activity.close()
    }

    private fun open(ways: String) {
        Prefs.answerWays = ways
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.awaitCard()
        way()
    }

    private fun there(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    // How the card on the screen is answered, once it is ready.
    private fun way(): String {
        var way: String? = null
        compose.waitUntil(20_000) {
            way = when {
                there("letterTiles") -> "tiles"
                there("letterSnake") -> "snake"
                there("typedWord") -> "typing"
                compose.onAllNodesWithText("Показать слово").fetchSemanticsNodes().isNotEmpty() -> "buttons"
                else -> null
            }
            way != null
        }
        return way!!
    }

    private fun next(): String {
        val before = Prefs.cardCount
        compose.onNodeWithText("Дальше").performClick()
        compose.waitUntil(10_000) { Prefs.cardCount != before }
        compose.waitForIdle()
        return way()
    }

    private fun back() {
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
    }

    @Test
    fun theCardsTakeTheWaysInTurn() {
        open("buttons,tiles,typing")
        assertEquals(listOf("buttons", "tiles", "typing", "buttons", "tiles"), listOf(way()) + List(4) { next() })
    }

    @Test
    fun aCardMadeAgainAndOneUnderTheSettingsKeepTheirWay() {
        open("buttons,tiles,typing")
        assertEquals("tiles", next())
        val turns = Prefs.answerTurns
        activity.recreate()
        assertEquals("tiles", way())
        compose.openSettings("Карточки и обучение")
        repeat(2) { back() }
        assertEquals("tiles", way())
        // A new start of the app, with the same card on.
        activity.close()
        activity = ActivityScenario.launch(AppActivity::class.java)
        assertEquals("tiles", way())
        assertEquals(turns, Prefs.answerTurns)
        assertEquals("typing", next())
    }

    @Test
    fun theLockCardTakesNoTurn() {
        open("tiles,typing")
        val turns = Prefs.answerTurns
        activity.close()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch<LockActivity>(Intent(ctx, LockActivity::class.java)).use {
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Показать слово").fetchSemanticsNodes().isNotEmpty() }
        }
        assertEquals(turns, Prefs.answerTurns)
    }

    @Test
    fun thePlatesGoOnAndOffAndTheLastOneStays() {
        open("buttons")
        compose.openSettings("Карточки и обучение")
        fun plate(id: String) = compose.onNodeWithTag("way:$id").performScrollTo()
        fun tap(id: String) {
            plate(id).performClick()
            compose.waitForIdle()
        }
        plate("buttons").assertIsOn().assertIsNotEnabled()
        for (id in listOf("tiles", "snake", "typing")) plate(id).assertIsOff()
        compose.onNodeWithText("Вспомните слово и откройте его кнопкой.").assertExists()
        tap("snake")
        plate("snake").assertIsOn()
        plate("buttons").assertIsOn()
        compose.onNodeWithText("Карточки берут эти способы по очереди.", substring = true).assertExists()
        assertEquals("buttons,snake", Prefs.answerWays)
        tap("buttons")
        assertEquals("snake", Prefs.answerWays)
        tap("snake")
        assertEquals("snake", Prefs.answerWays)
        plate("snake").assertIsOn().assertIsNotEnabled()
        compose.onNodeWithText("Проведите по буквам слова", substring = true).assertExists()
    }

    // The card on the screen is asked anew when its way is turned off.
    @Test
    fun turningItsWayOffGivesTheCardAnother() {
        open("tiles")
        assertEquals("tiles", way())
        compose.openSettings("Карточки и обучение")
        for (id in listOf("typing", "tiles")) compose.onNodeWithTag("way:$id").performScrollTo().performClick()
        repeat(2) { back() }
        assertEquals("typing", way())
        compose.onAllNodesWithTag("letterTiles").assertCountEquals(0)
    }
}
