package org.kostja.reci

import androidx.compose.ui.test.assertIsDisplayed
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Tutorial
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
