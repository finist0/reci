package org.kostja.reci

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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
import org.kostja.reci.data.Translit
import org.kostja.reci.data.Word
import org.kostja.reci.ui.AppActivity

// The stars of the list of starred cards: ./gradlew connectedDebugAndroidTest
//   -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.FavouritesListTest
@RunWith(AndroidJUnit4::class)
class FavouritesListTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<AppActivity>

    // Three starred words with a translation line.
    private lateinit var a: Word
    private lateinit var b: Word
    private lateinit var c: Word

    @Before
    fun openTheList() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        // From the end of the dictionary, far from the first card the card screen will pick.
        val picked = Repo.words.asReversed().filter { it.pos != "note" && it.pos != "compare" && it.meanings.isNotEmpty() }
            .distinctBy { Prefs.headword(it) }.take(3)
        a = picked[0]
        b = picked[1]
        c = picked[2]
        InstrumentationRegistry.getInstrumentation().runOnMainSync { picked.forEach(Repo::toggleFav) }
        activity = ActivityScenario.launch(favourites())
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 3").assertIsDisplayed()
    }

    @After
    fun close() = activity.close()

    private fun favourites() = Intent(InstrumentationRegistry.getInstrumentation().targetContext, AppActivity::class.java)
        .putExtra(AppActivity.EXTRA_ROUTE, "favorites")

    private fun star(w: Word) = compose.onNodeWithTag("favStar:${w.key}")

    private fun row(w: Word) = compose.onNodeWithText(Prefs.headword(w))

    private fun fav(w: Word) = Repo.starred(w)

    private fun reopen() {
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Избранное").performTouchInput { longClick() }
        compose.waitForIdle()
    }

    @Test
    fun everyRowHasAFilledStarOfItsOwnSizeForAFinger() {
        for (w in listOf(a, b, c)) {
            star(w).assertIsDisplayed().assertIsOn().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
                .assert(hasContentDescription("Избранное: ${Prefs.headword(w)}"))
        }
        compose.onNodeWithText("Учить только их").assertIsDisplayed()
    }

    @Test
    fun anUnstarredRowStaysWithAHollowStarAndStarsAgain() {
        star(b).performClick()
        compose.waitForIdle()
        assertFalse(fav(b))
        star(b).assertIsOff()
        row(b).assertIsDisplayed()
        star(a).assertIsOn()
        star(c).assertIsOn()
        compose.onNodeWithText("Избранное · 2").assertIsDisplayed()

        star(b).performClick()
        compose.waitForIdle()
        assertTrue(fav(b))
        star(b).assertIsOn()
        compose.onNodeWithText("Избранное · 3").assertIsDisplayed()
    }

    @Test
    fun theUnstarredRowsLeaveWhenTheListIsOpenedAgain() {
        star(b).performClick()
        star(c).performClick()
        star(c).performClick()
        compose.waitForIdle()
        reopen()
        compose.onNodeWithText("Избранное · 2").assertIsDisplayed()
        compose.onAllNodesWithText(Prefs.headword(b)).assertCountEquals(0)
        compose.onAllNodesWithTag("favStar:${b.key}").assertCountEquals(0)
        star(a).assertIsOn()
        star(c).assertIsOn()
    }

    @Test
    fun aRowTapStillOpensTheWordAndTheWayBackKeepsTheHollowStar() {
        star(b).performClick()
        compose.waitForIdle()
        row(a).performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Избранное · 2").assertCountEquals(0)
        compose.onAllNodesWithTag("favStar:${a.key}").assertCountEquals(0)
        compose.onNodeWithText(Prefs.headword(a), substring = true).assertIsDisplayed()
        assertTrue("opening a word does not unstar it", fav(a))

        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 2").assertIsDisplayed()
        star(b).assertIsOff()

        // The unstarred row opens its word too.
        row(b).performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag("favStar:${b.key}").assertCountEquals(0)
        compose.onNodeWithText(Prefs.headword(b), substring = true).assertIsDisplayed()
        assertFalse(fav(b))
    }

    // The star of the learning card, with its hold.
    @Test
    fun thePageOfAWordHasItsStar() {
        row(a).performClick()
        compose.waitForIdle()
        val star = compose.onNodeWithContentDescription("Избранное")
        star.assertIsDisplayed().assertIsOn().assertWidthIsAtLeast(44.dp).assertHeightIsAtLeast(44.dp)
        star.performClick()
        compose.waitForIdle()
        star.assertIsOff()
        assertFalse(fav(a))
        star.performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 2").assertIsDisplayed()
        compose.onAllNodesWithTag("favStar:${a.key}").assertCountEquals(0)
    }

    private fun clear(question: String) {
        // Not by touch: the keyboard of the search may still move the list.
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("clearFav"))
        compose.onNodeWithTag("clearFav").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText(question).assertIsDisplayed()
        compose.onNodeWithText("Прогресс останется.").assertIsDisplayed()
        compose.onNode(hasText("Очистить") and hasAnyAncestor(isDialog())).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    @Test
    fun withASearchOnlyTheCardsFoundAreCleared() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { Repo.setLearned(b, true) }
        val state = Repo.progress(b).state
        val field = compose.onNode(hasSetTextAction())
        field.performTextInput(Translit.plain(b.cyr))
        compose.waitForIdle()
        clear("Убрать из избранного 1 карточку?")
        compose.onNodeWithText("Избранное · 2").assertIsDisplayed()
        compose.onAllNodesWithTag("clearFav").assertCountEquals(0)
        field.performTextClearance()
        compose.waitForIdle()
        compose.onAllNodesWithTag("favStar:${b.key}").assertCountEquals(0)
        assertEquals(listOf(true, false, true), listOf(a, b, c).map(::fav))
        assertEquals("the progress stays", state, Repo.progress(b).state)
    }

    // The question outlives a turn of the screen, and the way back to the sections the clearing.
    @Test
    fun clearedWhileTheyAloneAreLearnedTheFavouritesStillLeadBack() {
        val before = Repo.categories
        compose.onNodeWithText("Учить только их").performClick()
        compose.awaitCard()
        val shown = Repo.current()!!.key
        compose.onNodeWithContentDescription("Избранное").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithTag("clearFav").performClick()
        compose.waitForIdle()
        activity.recreate()
        compose.waitForIdle()
        compose.onNodeWithText("Убрать из избранного 3 карточки?").assertIsDisplayed()
        compose.onNode(hasText("Очистить") and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 0").assertIsDisplayed()
        listOf(a, b, c).forEach { compose.onAllNodesWithTag("favStar:${it.key}").assertCountEquals(0) }
        assertEquals("the card stays until the next one", shown, Repo.current()?.key)
        compose.onNodeWithText("Вернуть прежние слова").performClick()
        compose.awaitCard()
        assertEquals(before, Repo.categories)
    }

    @Test
    fun withEveryStarOffTheRowsStayAndThereIsNothingToLearn() {
        listOf(a, b, c).forEach { star(it).performClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 0").assertIsDisplayed()
        listOf(a, b, c).forEach { row(it).assertIsDisplayed(); star(it).assertIsOff() }
        compose.onAllNodesWithTag("clearFav").assertCountEquals(0)
        compose.onAllNodesWithText("Учить только их").assertCountEquals(0)

        star(c).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 1").assertIsDisplayed()
        compose.onNodeWithText("Учить только их").assertIsDisplayed()
    }

    @Test
    fun learningOnlyThemSkipsTheUnstarredWord() {
        star(b).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Учить только их").performClick()
        compose.waitForIdle()
        assertEquals(setOf("M:fav"), Prefs.categories)
        val shown = mutableSetOf<String>()
        repeat(6) {
            compose.awaitCard()
            shown += Repo.current()!!.key
            InstrumentationRegistry.getInstrumentation().runOnMainSync { Repo.step(1) }
        }
        assertEquals(setOf(a.key, c.key), shown)
    }

    @Test
    fun learningOnlyThemTurnsIntoTheWayBack() {
        val before = Repo.categories
        compose.onNodeWithText("Учить только их").performClick()
        compose.awaitCard()
        assertEquals(setOf("M:fav"), Repo.categories)
        activity.close()
        activity = ActivityScenario.launch(favourites())
        compose.waitForIdle()
        compose.onNodeWithText("Вернуть прежние слова").performClick()
        compose.awaitCard()
        assertEquals(before, Repo.categories)
    }

    @Test
    fun withNoFavouriteLeftTheWayBackIsInTheListAndOnTheEmptyCardScreen() {
        val before = Repo.categories
        compose.onNodeWithText("Учить только их").performClick()
        compose.awaitCard()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { listOf(a, b, c).forEach(Repo::toggleFav) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Избранное").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 0").assertIsDisplayed()
        compose.onNodeWithText("Вернуть прежние слова").assertIsDisplayed()
        compose.onNodeWithContentDescription("Назад").performClick()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { Repo.step(1) }
        compose.waitForIdle()
        compose.onNodeWithText("Здесь пока пусто").assertIsDisplayed()
        compose.onNodeWithText("Вернуть прежние слова").performClick()
        compose.awaitCard()
        assertEquals(before, Repo.categories)
    }

    @Test
    fun favouritesChosenAsTheWholeSetByHandLeadToTheChoiceOfSections() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { Repo.setCategories(setOf("M:fav")) }
        compose.waitForIdle()
        compose.onNodeWithText("Выбрать слова").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Что учим").assertIsDisplayed()
    }

    @Test
    fun theSearchFindsAnUnstarredRow() {
        star(b).performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextInput(Translit.plain(b.cyr))
        compose.waitForIdle()
        row(b).assertIsDisplayed()
        star(b).assertIsOff()
        compose.onAllNodesWithText(Prefs.headword(a)).assertCountEquals(0)
        compose.onAllNodesWithText(Prefs.headword(c)).assertCountEquals(0)
    }

    @Test
    fun aRecreatedScreenKeepsTheHollowRow() {
        star(b).performClick()
        compose.waitForIdle()
        activity.recreate()
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 2").assertIsDisplayed()
        row(b).assertIsDisplayed()
        star(b).assertIsOff()
    }

    @Test
    fun aWordUnstarredOutsideTheListKeepsItsRowAndOneStarredThereJoins() {
        val d = Repo.words.first { it.pos != "note" && it.pos != "compare" && it.meanings.isNotEmpty() }
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            Repo.toggleFav(b)
            Repo.toggleFav(d)
        }
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 3").assertIsDisplayed()
        row(b).assertIsDisplayed()
        star(b).assertIsOff()
        star(d).assertIsOn()

        // Unstarred in the list, the word that joined keeps its row as well.
        star(d).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 2").assertIsDisplayed()
        star(d).assertIsOff()
    }

    // The lock card opens the starred cards over themselves when they are already on screen.
    @Test
    fun theLockCardOpeningTheListAgainStartsAfresh() {
        star(b).performClick()
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().targetContext.startActivity(favourites().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        // While the list opens again, a moment comes with no screen of the app at all.
        compose.waitUntil(5_000) {
            runCatching {
                compose.onAllNodesWithText("Избранное · 2").fetchSemanticsNodes().size == 1 &&
                    compose.onAllNodesWithTag("favStar:${b.key}").fetchSemanticsNodes().isEmpty()
            }.getOrDefault(false)
        }
        star(a).assertIsOn()
        star(c).assertIsOn()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Избранное · 2").assertCountEquals(0)
        compose.onNodeWithContentDescription("Избранное").assertIsDisplayed()
    }

    @Test
    fun otherWordListsHaveNoStars() {
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        compose.openSettings()
        compose.enterSettingsSection("Что учим")
        compose.waitForIdle()
        compose.waitUntil(60000) { compose.onAllNodesWithContentDescription("Список слов").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithContentDescription("Список слов")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("найти в списке").assertIsDisplayed()
        compose.onAllNodes(SemanticsMatcher("a list star") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("favStar:") == true })
            .assertCountEquals(0)
    }
}
