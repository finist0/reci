package org.kostja.reci

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CountDownLatch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.OtherDecks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SearchCore
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.SearchCache

// The place in the results of the search: kept as hits of the text or of the deck searched along
// come in, at the top for another query. testTheResultsKeepTheirPlaceAsTheOtherDeckComesIn of
// SearchBothUITests.swift is its counterpart.
//
// Run: ./gradlew connectedDebugAndroidTest
// -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.SearchPlaceTest
@RunWith(AndroidJUnit4::class)
class SearchPlaceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<AppActivity>
    private val gate = CountDownLatch(1)

    @Before
    fun fresh() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        Prefs.searchInText = true
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.awaitCard()
    }

    @After
    fun close() {
        gate.countDown()
        activity.close()
    }

    private fun openSearch() {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.waitForIdle()
    }

    private val field get() = compose.onNode(hasSetTextAction())
    private val list get() = compose.onNode(hasScrollToIndexAction())

    // How far the list is scrolled, 0 at its top.
    private fun scrolled() = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    // The word of the first row in view and how far below the top of the list it stands.
    private fun firstRow(): Pair<String, Float> {
        val top = list.fetchSemanticsNode().positionInRoot.y
        return compose.onAllNodesWithTag("hitWord", useUnmergedTree = true).fetchSemanticsNodes()
            .filter { it.layoutInfo.isPlaced && it.positionInRoot.y >= top }
            .minBy { it.positionInRoot.y }
            .let { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty() to n.positionInRoot.y - top }
    }

    // Whether the first row in view stays, scrolled to this item with the hits of the text of the
    // deck learned, as the cards of ru-sr come in.
    private fun staysAsTheOtherDeckComesIn(query: String, item: Int) {
        // They come only when the test lets them.
        OtherDecks.io.execute { gate.await() }
        openSearch()
        field.performTextInput(query)
        // The hits of the text of the deck learned are in: more than its headwords give.
        val ix = SearchCache.of(Decks.current, Repo.words, Grammar.topics)
        val found = { text: Boolean ->
            SearchCore.run(listOf(ix), SearchCore.Settings(learn = "sr", inText = true, skipText = !text), query).first { it.type == "words" }
        }
        assertTrue("the row scrolled to is one of the text", found(false).total < item - 2 && found(true).total > item - 2)
        compose.waitUntil(30_000) {
            compose.onAllNodesWithText("· ${found(true).total}", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        list.performScrollToIndex(item)
        compose.waitForIdle()
        val before = firstRow()
        assertEquals("the other deck is on its way", "", compose.searchLive())
        gate.countDown()
        compose.awaitFound()
        assertStands("the other deck is in", before)
    }

    private fun assertStands(what: String, before: Pair<String, Float>) {
        val now = firstRow()
        assertEquals(what, before.first, now.first)
        assertEquals("$what: where «${before.first}» stands", before.second, now.second, 1f)
    }

    // Opens the card of a row in the middle, below the letters, and comes back.
    private fun lookAtACard() {
        val words = compose.onAllNodesWithTag("hitWord", useUnmergedTree = true)
        val low = words.fetchSemanticsNodes().let { all ->
            all.indices.filter { all[it].layoutInfo.isPlaced }.sortedBy { all[it].positionInRoot.y }.let { it[it.size / 2] }
        }
        words[low].performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.awaitFound()
    }

    @Test
    fun theDeckSearchedAlongComesInWithoutMovingTheRows() {
        staysAsTheOtherDeckComesIn("вода", 20)
        // Another query starts at the top.
        field.performTextReplacement("дом")
        compose.awaitFound()
        assertEquals(0f, scrolled(), 0f)
    }

    @Test
    fun aCardFoundByItsTextAndATurnLeaveTheRowsInPlace() {
        openSearch()
        // Few headwords, many hits of the text.
        field.performTextInput("солда")
        compose.awaitFound()
        list.performScrollToIndex(20)
        compose.waitForIdle()
        val before = firstRow()
        lookAtACard()
        assertStands("after the card", before)
        activity.recreate()
        compose.awaitFound()
        assertStands("after a turn", before)
        // The hits kept are of that query alone.
        field.performTextReplacement("солдат")
        compose.awaitFound()
        assertEquals(0f, scrolled(), 0f)
    }

    // A function of its own: the test must not keep the index of a deck the turn drops, there is no
    // room for a third one.
    private fun aRowOfTheSecondDeck(query: String): Int {
        val indexes = listOf(SearchCache.of(Decks.current, Repo.words, Grammar.topics), OtherDecks.held("ru-sr")!!.index())
        val found = SearchCore.run(indexes, SearchCore.Settings(learn = "sr", inText = Prefs.searchInText), query)
        // The items of the list: the letters, then each section with its title, its rows and More.
        val items = listOf("") + found.flatMap { s ->
            listOf("") + s.hits.take(50).map { if (s.type == "words") it else "" } + if (s.total > 50) listOf("") else emptyList()
        }
        return items.indices.first { it > 20 && items[it].startsWith("ru-sr:") }
    }

    // The first row in view is one of the second deck, which a turn of the phone reads again.
    private fun staysAsATurnReadsTheOtherDeckAgain(query: String) {
        openSearch()
        field.performTextInput(query)
        compose.awaitFound()
        list.performScrollToIndex(aRowOfTheSecondDeck(query))
        compose.waitForIdle()
        val before = firstRow()
        val kept = SearchCache.hits!!.sections
        OtherDecks.io.execute { gate.await() }
        activity.recreate()
        compose.waitForIdle()
        // Time enough for a search of the deck learned alone to take the place of these hits.
        try {
            compose.waitUntil(3_000) { SearchCache.hits?.sections !== kept }
        } catch (_: ComposeTimeoutException) {
        }
        assertSame("the hits of both decks", kept, SearchCache.hits?.sections)
        gate.countDown()
        compose.awaitFound()
        assertStands("after a turn", before)
    }

    @Test
    fun aRowOfTheOtherDeckStaysOverATurn() {
        staysAsATurnReadsTheOtherDeckAgain("дом")
    }

    @Test
    fun aHeadwordOfTheOtherDeckStaysOverATurn() {
        Prefs.searchInText = false
        staysAsATurnReadsTheOtherDeckAgain("до")
    }

    @Test
    fun aRowPushedPastTheFiftyOfItsSectionStaysOpen() {
        staysAsTheOtherDeckComesIn("дом", 42)
    }

    @Test
    fun rowsOpenedWithMoreAreStillOpenAfterACard() {
        openSearch()
        field.performTextInput("дом")
        compose.clickResult(hasText("Ещё ", substring = true))
        list.performScrollToIndex(70)
        compose.waitForIdle()
        val before = firstRow()
        lookAtACard()
        assertStands("after the card", before)
        activity.recreate()
        compose.awaitFound()
        assertStands("after a turn", before)
    }

    @Test
    fun theHitsOfTheTextComeInAboveWithoutMovingTheRows() {
        openSearch()
        // Both decks are in.
        field.performTextInput("дом")
        compose.awaitFound()
        // The search of the text waits on the clock of Compose, which stands still meanwhile.
        compose.mainClock.autoAdvance = false
        field.performTextReplacement("куп")
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        // Among the Russian words, below the Serbian sections the text adds to.
        list.performScrollToIndex(55)
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        val before = firstRow()
        val at = scrolled()
        compose.mainClock.autoAdvance = true
        compose.awaitFound()
        assertTrue("no rows came in above: $at, then ${scrolled()}", scrolled() > at)
        val after = firstRow()
        assertEquals(before.first, after.first)
        assertEquals("where «${before.first}» stands", before.second, after.second, 1f)
    }
}
