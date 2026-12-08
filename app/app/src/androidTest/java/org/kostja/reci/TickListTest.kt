package org.kostja.reci

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.kostja.reci.data.Word
import org.kostja.reci.ui.MainActivity

// The tick of a word in a list, which learns the word or sends it back: ./gradlew connectedDebugAndroidTest
//   -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.TickListTest
@RunWith(AndroidJUnit4::class)
class TickListTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<MainActivity>

    // Two words with a translation line, from the end of the dictionary, far from the first card.
    private lateinit var a: Word
    private lateinit var b: Word

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        val picked = Repo.words.asReversed().filter { !Repo.isArticle(it) && it.pos != "phrase" && it.meanings.isNotEmpty() }
            .distinctBy { Prefs.headword(it) }.take(2)
        a = picked[0]
        b = picked[1]
    }

    @After
    fun close() = activity.close()

    private fun onMain(f: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(f)

    private fun launch() {
        activity = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(10_000) { Repo.current() != null }
    }

    private fun tick(w: Word) = compose.onNodeWithTag("learnedTick:${w.key}")

    private fun row(w: Word) = compose.onNodeWithText(Prefs.headword(w))

    private fun state(w: Word) = Repo.progress(w).state

    // A list of marks opens by a hold on its chip in «Что учим».
    private fun openList(name: String, count: Int) {
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.onNodeWithText("Что учим").performClick()
        compose.waitForIdle()
        holdChip(name, count)
    }

    private fun holdChip(name: String, count: Int) {
        compose.onNode(hasText("$name · $count") and hasClickAction()).performScrollTo().performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        compose.onNodeWithText("$name · $count").assertIsDisplayed()
    }

    private fun reopen(name: String, count: Int) {
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        holdChip(name, count)
    }

    private val checkbox = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)

    private val SEARCH = "найти по слову или названию"

    @Test
    fun everyWordHasAGreyTickOfItsOwnForAFingerAndAScreenReader() {
        onMain { listOf(a, b).forEach { Repo.answer(it, State.DONT_KNOW) } }
        launch()
        openList("Не знаю", 2)
        for (w in listOf(a, b)) {
            tick(w).assertIsDisplayed().assertIsOff().assert(checkbox)
                .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
                .assert(hasContentDescription("Выучено: ${Prefs.headword(w)}"))
            // The dot of «Не знаю» stays before the tick.
            val dot = compose.onNodeWithTag("stateDot:${w.key}", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val box = tick(w).getUnclippedBoundsInRoot()
            assertTrue("the dot is left of the tick", dot.right <= box.left)
        }
    }

    @Test
    fun aGreyTickLearnsTheWordAndItsRowStaysUntilTheListIsOpenedAgain() {
        onMain { listOf(a, b).forEach { Repo.answer(it, State.DONT_KNOW) } }
        launch()
        openList("Не знаю", 2)
        val before = Repo.progress(a)
        tick(a).performClick()
        compose.waitForIdle()
        tick(a).assertIsOn()
        row(a).assertIsDisplayed()
        compose.onNodeWithText("Не знаю · 1").assertIsDisplayed()
        val p = Repo.progress(a)
        assertEquals(Repo.LEARNED, p.phase)
        assertEquals(State.KNOWN, p.state)
        assertEquals("as a long press: three weeks", 21, p.ivl)
        tick(b).assertIsOff()

        // A slip is undone in place: the word is the one it was, «Не знаю» with its dot.
        tick(a).performClick()
        compose.waitForIdle()
        tick(a).assertIsOff()
        assertEquals(before, Repo.progress(a))
        compose.onNodeWithText("Не знаю · 2").assertIsDisplayed()
        compose.onNodeWithTag("stateDot:${a.key}", useUnmergedTree = true).assertIsDisplayed()

        tick(a).performClick()
        compose.waitForIdle()
        reopen("Не знаю", 1)
        compose.onAllNodesWithText(Prefs.headword(a)).assertCountEquals(0)
        compose.onAllNodesWithTag("learnedTick:${a.key}").assertCountEquals(0)
        tick(b).assertIsOff()
    }

    @Test
    fun aGreenTickSendsTheWordBackToRecallAndItsRowStaysUntilTheListIsOpenedAgain() {
        onMain { listOf(a, b).forEach { Repo.setLearned(it, true) } }
        launch()
        openList("Знаю", 2)
        tick(a).assertIsOn()
        tick(b).assertIsOn().performClick()
        compose.waitForIdle()
        tick(b).assertIsOff()
        row(b).assertIsDisplayed()
        compose.onNodeWithText("Знаю · 1").assertIsDisplayed()
        val p = Repo.progress(b)
        assertEquals("recalled again, not a new word", Repo.RECALL, p.phase)
        assertEquals(0, p.streak)
        assertEquals(State.NEW, p.state)
        assertEquals(0L, p.due)

        reopen("Знаю", 1)
        compose.onAllNodesWithText(Prefs.headword(b)).assertCountEquals(0)
        tick(a).assertIsOn()
    }

    @Test
    fun aSecondTapTakesASlipBackAfterACardOpenedFromTheListToo() {
        onMain {
            listOf(a, b).forEach { Repo.setLearned(it, true) }
            // Five days on: a word learned anew would get its check three weeks from then, not where
            // it was.
            Repo.now = { System.currentTimeMillis() + 5 * 24 * 3600 * 1000L }
        }
        try {
            launch()
            openList("Знаю", 2)
            val before = Repo.progress(b)
            tick(b).performClick()
            compose.waitForIdle()
            tick(b).assertIsOff()
            row(b).performClick()
            compose.waitForIdle()
            compose.onAllNodesWithTag("learnedTick:${b.key}").assertCountEquals(0)
            compose.onNodeWithContentDescription("Назад").performClick()
            compose.waitForIdle()
            tick(b).assertIsOff().performClick()
            compose.waitForIdle()
            tick(b).assertIsOn()
            assertEquals("the record from before the slip, its check where it was", before, Repo.progress(b))
            compose.onNodeWithText("Знаю · 2").assertIsDisplayed()
        } finally {
            onMain { Repo.now = System::currentTimeMillis }
        }
    }

    @Test
    fun aTickOnTheCardOnScreenDropsItsAnswer() {
        launch()
        val w = Repo.current()!!
        compose.onNodeWithContentDescription("Избранное").performClick()
        compose.onNode(hasText("Знаю") and hasClickAction()).performClick()
        compose.waitForIdle()
        assertEquals(Repo.RECALL, Repo.progress(w).phase)
        compose.onNodeWithContentDescription("Избранное").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 1").assertIsDisplayed()
        tick(w).performClick()
        compose.waitForIdle()
        tick(w).assertIsOn()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        assertEquals(w.key, Repo.current()!!.key)
        assertNull("the card has no answer left", Repo.answerOf(w))

        compose.onNode(hasText("Не знаю") and hasClickAction()).performClick()
        compose.waitForIdle()
        val p = Repo.progress(w)
        assertEquals("a failed check of the learned word, not the answer the card was shown with", Repo.RECALL, p.phase)
        assertEquals(State.DONT_KNOW, p.state)
        assertEquals(1, p.lapses)
    }

    // A comparison and a note hidden by «Не показывать», for which «learned» means hidden.
    private fun hideArticles(): List<Word> {
        val hidden = listOf("compare", "note").map { pos -> Repo.words.first { it.pos == pos } }
        onMain { hidden.forEach { Repo.answer(it, State.KNOWN) } }
        hidden.forEach { assertEquals(Repo.LEARNED, Repo.progress(it).phase) }
        return hidden
    }

    private val learnedMark = SemanticsMatcher("a mark of a learned word") {
        it.config.getOrNull(SemanticsProperties.ContentDescription)?.any { d -> d.startsWith("Выучено") } == true
    }

    @Test
    fun aHiddenArticleHasNoTickInTheListOfKnownWords() {
        val hidden = hideArticles()
        launch()
        openList("Знаю", 2)
        compose.onNodeWithText(Prefs.headword(hidden[1])).assertIsDisplayed()
        compose.onAllNodes(learnedMark).assertCountEquals(0)
        for (w in hidden) compose.onAllNodesWithTag("learnedTick:${w.key}").assertCountEquals(0)
    }

    @Test
    fun articlesHaveNoTickAndPhrasesOfTheReferenceDo() {
        hideArticles()
        launch()
        compose.onNodeWithContentDescription("Грамматика").performClick()
        compose.waitUntil(10_000) { Grammar.topics.isNotEmpty() }
        val ticks = SemanticsMatcher("a list tick") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("learnedTick:") == true }
        // The tabs come first: a card of a tab may have the same word in its title.
        // A tab past the edge of the screen, as with the wider letters of Android 9, is scrolled to
        // first: a tap off the screen goes nowhere.
        fun tab(name: String) = compose.onAllNodes(hasText(name, substring = true) and hasClickAction())[0].performScrollTo().performClick()
        for (name in listOf("Похожие", "Заметки")) {
            tab(name)
            compose.waitForIdle()
            compose.onNodeWithText(SEARCH).assertIsDisplayed()
            compose.onAllNodes(ticks).assertCountEquals(0)
            compose.onAllNodes(learnedMark).assertCountEquals(0)
        }
        tab("Выражения")
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextInput("мачка ти")
        compose.waitForIdle()
        val phrase = Repo.words.first { it.pos == "phrase" && Prefs.primary(it.cyr) == "мачка ти је појела језик" }
        tick(phrase).assertIsOff().assert(checkbox).assert(hasContentDescription("Выучено: мачка ти је појела језик")).performClick()
        compose.waitForIdle()
        tick(phrase).assertIsOn()
        assertEquals(Repo.LEARNED, Repo.progress(phrase).phase)
        compose.onNodeWithText("мачка ти је појела језик").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText(SEARCH).assertCountEquals(0)
        compose.onAllNodesWithTag("learnedTick:${phrase.key}").assertCountEquals(0)
    }
}
