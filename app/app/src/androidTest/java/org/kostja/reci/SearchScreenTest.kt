package org.kostja.reci

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.MainActivity

// The search on the deck learned: direction, types, the text, sections, More, TalkBack, settings kept.
@RunWith(AndroidJUnit4::class)
class SearchScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<MainActivity>

    private fun launch() {
        activity = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(10_000) { Repo.current() != null }
    }

    private fun start(more: android.content.SharedPreferences.Editor.() -> Unit = {}) {
        FakeServer.install(closeNotice = true)
        freshPrefs(more)
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        launch()
    }

    @Before
    fun fresh() = start()

    @After
    fun close() = activity.close()

    private fun openSearch() {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.waitForIdle()
    }

    private val field get() = compose.onNode(hasSetTextAction())

    private fun type(text: String) {
        field.performTextInput(text)
        compose.waitUntil(10_000) { live().isNotEmpty() }
    }

    // What is shown and told by TalkBack about the hits, once typing has paused.
    private fun live(): String = compose.onAllNodesWithTag("searchLive").fetchSemanticsNodes().firstOrNull()?.config
        ?.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()

    // The headings of the sections, as TalkBack hears them.
    private fun headings(): List<String> = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        .fetchSemanticsNodes().map { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text } }

    private fun firstHeading() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))[0].getUnclippedBoundsInRoot().top

    private val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
    private val checkbox = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
    private fun toggle(on: Boolean) = SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, if (on) ToggleableState.On else ToggleableState.Off)

    @Test
    fun aFreshInstallLooksBothWaysInEveryTypeInTheHeadwords() {
        openSearch()
        compose.onNodeWithContentDescription("Оба направления").assert(radio).assertIsSelected()
        compose.onNodeWithContentDescription("Сербский → Русский").assert(radio).assertIsNotSelected()
        compose.onNodeWithContentDescription("Русский → Сербский").assert(radio).assertIsNotSelected()
        for (type in listOf("Слова и выражения", "Похожие слова", "Статьи")) compose.onNodeWithText(type).assert(checkbox).assert(toggle(true))
        compose.onNodeWithContentDescription("Перевод: искать и в переводах, примерах и тексте статей").assert(checkbox).assert(toggle(false))
        compose.onNodeWithText("${Decks.wordHint} / ${Decks.meaningHint}").assertIsDisplayed()
        // Few hits, so that every section is on the screen: the list composes only those.
        // Without «Перевод» a card is found by its own headword only, not by its translation. The
        // Serbian article is the note of ru-sr on numbers and cases, of the deck searched along.
        type("падеж")
        val h = headings().map { it.substringBeforeLast(" · ") }
        assertEquals(listOf("СЕРБСКИЙ · СЛОВА И ВЫРАЖЕНИЯ", "СЕРБСКИЙ · СТАТЬИ", "РУССКИЙ · СТАТЬИ"), h)
        assertTrue(live(), live().startsWith("Найдено: "))
        compose.onNodeWithTag("searchLive").assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test
    fun typingStaysSilentTheCountComesOnceItPauses() {
        openSearch()
        compose.mainClock.autoAdvance = false
        for (letter in listOf("д", "о", "м")) {
            field.performTextInput(letter)
            compose.mainClock.advanceTimeBy(300)
            assertEquals("silent after $letter", "", live())
        }
        val silent = firstHeading()
        compose.mainClock.advanceTimeBy(1000)
        compose.mainClock.autoAdvance = true
        // Nothing is told before the deck searched along is in, which no clock of the test holds.
        compose.waitUntil(20_000) { live().isNotEmpty() }
        assertTrue(live(), live().startsWith("Найдено: "))
        assertEquals("the list stays where it was", silent, firstHeading())
    }

    @Test
    fun aNewQueryWithTheSameCountIsToldAgainOnceTypingPauses() {
        openSearch()
        type("qqqq")
        assertEquals("Ничего не найдено", live())
        compose.mainClock.autoAdvance = false
        field.performTextInput("q")
        compose.mainClock.advanceTimeBy(300)
        assertEquals("silent while typing", "", live())
        compose.mainClock.advanceTimeBy(1000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("Ничего не найдено", live())
    }

    @Test
    fun oneDirectionShowsItsLanguageOnlyItsHintAndNoLettersForRussian() {
        openSearch()
        compose.onNodeWithContentDescription("Русский → Сербский").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Русский → Сербский").assertIsSelected()
        assertEquals("ru", Prefs.searchDir)
        compose.onNodeWithText(Decks.meaningHint).assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Скрыть буквы").assertCountEquals(0)
        type("дом")
        assertTrue("one language: no language in the headings", headings().none { it.startsWith("СЕРБСКИЙ") || it.startsWith("РУССКИЙ") })
        activity.close()
        launch()
        openSearch()
        compose.onNodeWithContentDescription("Русский → Сербский").assertIsSelected()
    }

    @Test
    fun theTypesCanBeLeftOutAndWithAllOfThemOutEveryOneIsIn() {
        openSearch()
        type("дом")
        compose.onNodeWithText("Слова и выражения").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Слова и выражения").assert(toggle(false))
        assertEquals("words", Prefs.searchOff)
        assertTrue(headings().none { it.contains("СЛОВА И ВЫРАЖЕНИЯ") })
        field.assert(hasText("дом"))
        compose.onNodeWithText("Похожие слова").performScrollTo().performClick()
        compose.onNodeWithText("Статьи").performScrollTo().performClick()
        compose.waitForIdle()
        for (type in listOf("Слова и выражения", "Похожие слова", "Статьи")) compose.onNodeWithText(type).assert(toggle(true))
        assertTrue(headings().any { it.contains("СЛОВА И ВЫРАЖЕНИЯ") })
    }

    @Test
    fun theTextFindsAWordInNotesTooAfterTheHeadwords() {
        openSearch()
        type("подоконник")
        assertEquals("no Serbian card has it as its headword", emptyList<String>(), headings())
        compose.onNodeWithContentDescription("Перевод: искать и в переводах, примерах и тексте статей").performScrollTo().performClick()
        assertEquals(true, Prefs.searchInText)
        // The translations come at once, the text after them.
        compose.waitUntil(5_000) { headings().any { it.startsWith("СЛОВА И ВЫРАЖЕНИЯ") } }
        compose.waitUntil(30_000) { headings().any { it.startsWith("СТАТЬИ") } }
        assertEquals(listOf("СЛОВА И ВЫРАЖЕНИЯ", "СТАТЬИ"), headings().map { it.substringBeforeLast(" · ") })
        // The count of the text comes once the pause after its hits is over.
        compose.waitUntil(10_000) { live().isNotEmpty() }
        assertTrue(live(), live().startsWith("Найдено: "))
    }

    @Test
    fun aSectionShowsFiftyRowsAndMoreShowsAHundredMore() {
        openSearch()
        compose.onNodeWithContentDescription("Сербский → Русский").performClick()
        type("к")
        val total = headings().first().substringAfterLast(" · ").toInt()
        assertTrue("$total words", total > 150)
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("Ещё ${total - 50}"))
        compose.onNodeWithText("Ещё ${total - 50}").performClick()
        list.performScrollToNode(hasText("Ещё ${total - 150}"))
        compose.onNodeWithText("Ещё ${total - 150}").assertIsDisplayed()
    }

    @Test
    fun talkBackHearsWhenNothingIsFound() {
        openSearch()
        type("qqqq")
        assertEquals("Ничего не найдено", live())
        assertEquals(emptyList<String>(), headings())
    }

    @Test
    fun aSectionOfTheReferenceOpensFromTheSearch() {
        openSearch()
        type("падеж")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Падежи: обзор"))
        compose.onNodeWithText("Падежи: обзор").performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        compose.onNodeWithText("Падежи: обзор").assertIsDisplayed()
    }

    @Test
    fun aChoiceOfTranslationsByAnOlderVersionReadsAsTheRussianDirection() {
        activity.close()
        start { putBoolean("search_by_meaning", true) }
        openSearch()
        compose.onNodeWithContentDescription("Русский → Сербский").assertIsSelected()
        compose.onNodeWithContentDescription("Оба направления").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Оба направления").assertIsSelected()
        assertEquals("a choice made now wins", "", Prefs.searchDir)
    }
}
