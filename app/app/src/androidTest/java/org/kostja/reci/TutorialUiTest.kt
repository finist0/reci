package org.kostja.reci

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Tutorial
import org.kostja.reci.data.WhatsNew
import org.kostja.reci.ui.MainActivity

// The in-app tutorial on a device or emulator: the help page in the settings, the hints at a
// first meeting and the tour. ./gradlew connectedDebugAndroidTest
//   -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.TutorialUiTest
@RunWith(AndroidJUnit4::class)
class TutorialUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<MainActivity>? = null

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
    }

    @After
    fun close() {
        activity?.close()
    }

    private fun launch() {
        activity = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(10_000) { Repo.current() != null }
    }

    private fun openHelp() {
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.onNodeWithText("Как пользоваться").performClick()
        compose.waitForIdle()
    }

    private fun shown(text: String) = compose.onNode(hasScrollAction()).performScrollToNode(hasText(text, substring = true))
        .let { compose.onNodeWithText(text, substring = true).assertIsDisplayed() }

    private fun absent(text: String) = assertEquals(0, compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size)

    // The state of a new install, which the app begins at its first start and the tests cleared,
    // with the hints named spent: one hint a day, and the one a test waits for must be the first.
    private fun newUser(vararg spent: String) {
        var s = Tutorial.settle(Tutorial.begin(Tutorial.today()), 0, Tutorial.content)
        for (id in spent) s = Tutorial.closed(s, id)
        Prefs.tutorial = s
    }

    private fun hint(id: String) = compose.onAllNodesWithTag("hint:$id").fetchSemanticsNodes().isNotEmpty()

    // Goes on with "Next" until the card on screen is an article.
    private fun toAnArticle() {
        repeat(12) {
            if (Repo.isArticle(Repo.current()!!)) return
            compose.onNodeWithText("Дальше").performClick()
            compose.waitForIdle()
        }
        throw AssertionError("no article in the first cards")
    }

    @Test
    fun anArticleBringsItsHintAndAClosedHintStaysAway() {
        newUser("links", "check")
        launch()
        toAnArticle()
        compose.waitUntil(5_000) { hint("article") }
        compose.onNodeWithTag("hint:article").assertIsDisplayed()
        compose.onNode(hasClickAction() and hasAnyAncestor(hasTestTag("hint:article"))).performClick()
        compose.waitForIdle()
        assertFalse(hint("article"))
        assertTrue("article" in Prefs.tutorial!!.done)
    }

    // The hint is asked once per showing: back from another screen, or with the activity
    // recreated, it is the one shown, not a second ask that finds the day's hint spent.
    @Test
    fun aHintStaysOnReturnFromAnotherScreenAndWhenTheScreenTurns() {
        newUser("links", "check")
        launch()
        toAnArticle()
        compose.waitUntil(5_000) { hint("article") }
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        assertTrue(hint("article"))
        activity!!.recreate()
        compose.waitForIdle()
        assertTrue(hint("article"))
        assertEquals(1, Prefs.tutorial!!.shown["article"])
    }

    @Test
    fun withoutTheAnswerButtonsAnArticleBringsNoHint() {
        // The hint speaks of "Don't show", one of the answer buttons.
        Prefs.useMarks = false
        newUser("links", "check")
        launch()
        toAnArticle()
        compose.waitForIdle()
        assertFalse(hint("article"))
        // Nor is the day's hint spent on it.
        assertEquals(-1, Prefs.tutorial!!.hday)
    }

    @Test
    fun theFirstCardWithALinkBringsItsHintAndTheNextNone() {
        newUser("article", "check")
        launch()
        repeat(12) {
            if (hint("links")) return@repeat
            compose.onNodeWithText("Дальше").performClick()
            compose.waitForIdle()
        }
        assertTrue("no card with a link in the first cards", hint("links"))
        assertTrue(Repo.linksOut(Repo.current()!!))
        compose.onNodeWithText("Дальше").performClick()
        compose.waitForIdle()
        assertFalse(hint("links"))
    }

    @Test
    fun withoutATutorialStateNoHintComes() {
        launch()
        toAnArticle()
        compose.waitForIdle()
        assertFalse(hint("article"))
    }

    @Test
    fun theNewsOfAnUpdateKeepTheHintsAwayForTheRun() {
        newUser("links", "check")
        Prefs.whatsNewSeen = "9.8"
        WhatsNew.check("""[{"version": "9.9", "items": [{"text": "Новое в 9.9"}]}]""", "9.9", false)
        launch()
        compose.waitForIdle()
        try {
            // Closed, the news still keep the hints away until the app comes to the front again.
            WhatsNew.close()
            toAnArticle()
            compose.waitForIdle()
            assertFalse(hint("article"))
        } finally {
            WhatsNew.close()
        }
    }

    @Test
    fun anUpdatedUserIsToldAboutTheNewSearchOnly() {
        Prefs.tutorial = Tutorial.settle(Tutorial.begin(Tutorial.today()), 100, Tutorial.content)
        launch()
        toAnArticle()
        compose.waitForIdle()
        assertFalse(hint("article"))
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.waitUntil(5_000) { hint("search") }
        compose.onNodeWithTag("hint:search").assertIsDisplayed()
    }

    @Test
    fun theHelpIsTheFirstRowOfTheSettingsAndKeepsToThisPlatformAndDeck() {
        launch()
        openHelp()
        shown("Ответы и расписание".uppercase())
        shown("Удерживайте «Знаю», если слово уже знакомо")
        shown("«Поверх других окон»")
        shown("«§» — правило в справочнике.")
        // The web and the iPhone have their own lines.
        absent("Shift+F10")
        absent("Card Wallpaper")
    }

    @Test
    fun withoutTheAnswerButtonsTheHelpDropsWhatTheyDo() {
        Prefs.useMarks = false
        launch()
        openHelp()
        shown("Каждая пятая карточка")
        absent("трёх «Знаю» подряд")
        absent("Удерживайте «Знаю»")
        absent("«Не показывать»")
    }

    @Test
    fun withoutTheChecksOfLearnedWordsTheHelpSaysNothingOfThem() {
        Prefs.reviewKnown = false
        launch()
        openHelp()
        shown("Удерживайте «Знаю», если слово уже знакомо")
        absent("через три недели")
        absent("на проверке")
        absent("На проверке")
    }

    @Test
    fun showOpensTheScreenTheLineSpeaksOf() {
        launch()
        openHelp()
        shown("Плашка уровня вверху")
        compose.onNodeWithTag("show:screen:categories").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Что учим").assertIsDisplayed()
    }

    @Test
    fun showTheHintsAgainBringsBackEveryHint() {
        Prefs.hintDone = true
        Prefs.tutorial = Tutorial.closed(Tutorial.settle(Tutorial.begin(Tutorial.today()), 0, Tutorial.content), "article")
        launch()
        openHelp()
        compose.onNodeWithTag("help:hints").performClick()
        compose.onNodeWithText("Подсказки снова будут показываться.").assertIsDisplayed()
        assertFalse(Prefs.hintDone)
        assertEquals(emptyList<String>(), Prefs.tutorial!!.done)
        // Nothing else of the tutorial changes: the invitation stays as it was.
        assertEquals(2, Prefs.tutorial!!.left)
    }
}
