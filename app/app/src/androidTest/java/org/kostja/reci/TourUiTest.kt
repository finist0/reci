package org.kostja.reci

import android.content.SharedPreferences
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.kostja.reci.data.Intro
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.TourLayout
import org.kostja.reci.data.Tours
import org.kostja.reci.data.WhatsNew
import org.kostja.reci.data.t
import org.kostja.reci.ui.MainActivity
import org.kostja.reci.ui.TourAnchors

// The tour of the card over the real app: every step with its targets, nothing changed by it,
// "Skip" and Back with the tip on how to see it again, "Show the tours again" in the help, the
// tour of an article, an update from 2.8, and no tour while the test runner turns them off:
// ./gradlew connectedDebugAndroidTest \
//     -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.TourUiTest
@RunWith(AndroidJUnit4::class)
class TourUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<MainActivity>? = null
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private val waiting: SharedPreferences.Editor.() -> Unit = { putString("tours", Tours.State(emptySet()).toJson()) }

    // `before`: after the settings are written, before the app comes up.
    private fun start(off: Boolean = false, more: SharedPreferences.Editor.() -> Unit = waiting, before: () -> Unit = {}) {
        FakeServer.install(closeNotice = true)
        WhatsNew.close()
        Intro.leftScreen()
        Tours.running.value = null
        TourAnchors.shown = null
        freshPrefs(more)
        Intro.showing.value = Intro.Show.NONE
        before()
        Tours.off = off
        waitIo()
        activity = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForIdle()
    }

    @After
    fun close() {
        activity?.close()
        Tours.running.value = null
        Tours.off = true
        Intro.showing.value = Intro.Show.NONE
    }

    private fun has(tag: String) = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, tag), useUnmergedTree = true)
        .fetchSemanticsNodes().isNotEmpty()

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun frames(): Set<String> = compose.onAllNodes(
        SemanticsMatcher("a frame of the tour") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("tour.frame:") == true },
        useUnmergedTree = true,
    ).fetchSemanticsNodes().map { it.config[SemanticsProperties.TestTag].removePrefix("tour.frame:") }.toSet()

    // A step of the tour on screen, laid out.
    private fun awaitStep() {
        compose.waitUntil(20_000) { has("tour.main") && TourAnchors.shown != null }
    }

    // The targets of each step of the card tour, by tours.json, for this deck and these settings.
    private fun expected(): List<Set<String>> = Tours.steps(Tours.tour(Tours.CARD)!!, Tours.has(Tours.demoWord(), false))
        .map { s -> s.tips.map { it.anchor }.toSet() }

    // Goes through the tour with "Next" and returns the targets each step showed.
    private fun walk(): List<Set<String>> {
        val steps = mutableListOf<MutableSet<String>>()
        while (Tours.running.value?.skipped == false) {
            awaitStep()
            val r = Tours.running.value!!
            if (steps.size <= r.step) steps += mutableSetOf<String>()
            steps[r.step] += frames()
            val (area, placement) = TourAnchors.shown!!
            assertEquals("step ${r.step + 1}.${r.part + 1}", emptyList<String>(), TourLayout.problems(area, placement))
            tap("tour.next")
        }
        return steps
    }

    // A tap on the dimmed screen at the middle of a target, in the coordinates of the root.
    // The targets tapped through the dimmed screen: a test checks that it reached each.
    private val tapped = mutableSetOf<String>()

    private fun tapOver(anchor: String) {
        val r = TourAnchors.rects[anchor] ?: return
        compose.onNodeWithTag("tour", useUnmergedTree = true).performTouchInput { click(Offset(r.center.x, r.center.y)) }
        compose.waitForIdle()
        tapped += anchor
    }

    @Test
    fun theCardTourShowsEveryStepWithItsTargets() {
        start()
        awaitStep()
        val expected = expected()
        assertTrue("the tour has steps", expected.size >= 4)
        compose.onNodeWithTag("tour.count", useUnmergedTree = true).assertExistsWithText("1 / ${expected.size}")
        // The card of the tour, as a new word, not the user's card.
        compose.onNodeWithText("Новое слово").assertExists()
        assertEquals(expected, walk())
        assertEquals(null, Tours.running.value)
        assertTrue(Tours.CARD in Prefs.tours!!.done)
        assertFalse(has("tour"))
    }

    private fun spoken(): String = compose.onNodeWithTag("tour.main", useUnmergedTree = true).fetchSemanticsNode()
        .config[SemanticsProperties.ContentDescription].joinToString("\n")

    private fun tipTexts(): List<String> = compose.onAllNodes(
        SemanticsMatcher("a tip at a target") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("tour.tip:") == true },
        useUnmergedTree = true,
    ).fetchSemanticsNodes().map { n -> n.config[SemanticsProperties.Text].joinToString("") { it.text } }

    // TalkBack hears each step after «Дальше»: the main tip is a live region that
    // says the whole step, the tips at the targets too, and each step brings a main tip of its
    // own that takes the focus.
    @Test
    fun eachStepIsSaidWholeAndTakesTheFocus() {
        start()
        awaitStep()
        val node = compose.onNodeWithTag("tour.main", useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(LiveRegionMode.Polite, node.config[SemanticsProperties.LiveRegion])
        val first = spoken()
        for (tip in tipTexts()) assertTrue(tip, first.contains(tip))
        tap("tour.next")
        awaitStep()
        assertNotEquals(first, spoken())
        // On a small screen the first step may come in turns.
        while (Tours.running.value!!.step < 1) {
            tap("tour.next")
            awaitStep()
        }
        val second = spoken()
        val main = Tours.steps(Tours.tour(Tours.CARD)!!, Tours.has(Tours.demoWord(), false))[1].main!!
        assertTrue(second, second.startsWith(t(main)))
        for (tip in tipTexts()) assertTrue(tip, second.contains(tip))
        compose.onNodeWithTag("tour.main", useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun theTourChangesNothing() {
        start()
        awaitStep()
        val key = Prefs.currentKey
        val count = Prefs.cardCount
        val demo = Tours.demoWord()!!
        val before = Repo.progress(demo)
        val favourites = Repo.words.count { Repo.progress(it).fav }
        // Taps on the dimmed targets: the star, «Знаю», the deck, the settings.
        val targets = listOf("card.star", "card.know", "card.deck", "card.settings", "card.flag", "card.word")
        for (step in 0 until 5) {
            for (a in targets) tapOver(a)
            if (Tours.running.value == null) break
            awaitStep()
            tap("tour.next")
        }
        while (Tours.running.value != null) {
            awaitStep()
            tap("tour.next")
        }
        assertEquals(targets.toSet(), tapped)
        assertEquals(key, Prefs.currentKey)
        assertEquals(count, Prefs.cardCount)
        assertEquals(before, Repo.progress(demo))
        assertEquals(favourites, Repo.words.count { Repo.progress(it).fav })
        assertEquals(key, Repo.current()?.key)
        assertFalse(has("tour"))
        assertFalse("still on the card", has("lockOffer"))
    }

    @Test
    fun skipPointsAtTheSettingsAndTheHelpBringsTheToursBack() {
        start()
        awaitStep()
        tap("tour.skip")
        awaitStep()
        assertTrue(Tours.running.value!!.skipped)
        assertTrue(Tours.CARD in Prefs.tours!!.done)
        assertEquals(setOf("card.settings"), frames())
        compose.onNodeWithText("Показать туры заново", substring = true).assertExists()
        // One tap anywhere closes it.
        compose.onNodeWithTag("tour", useUnmergedTree = true).performTouchInput { click(center) }
        compose.waitForIdle()
        assertEquals(null, Tours.running.value)
        assertFalse(has("tour"))

        compose.onNodeWithContentDescription("Настройки").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Как пользоваться").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        tap("help:tours")
        awaitStep()
        assertEquals(Tours.Run(Tours.CARD), Tours.running.value)
        compose.onNodeWithContentDescription("Поиск").assertExists()
    }

    @Test
    fun backSkipsTheTourAndKeepsTheAppOpen() {
        start()
        awaitStep()
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        awaitStep()
        assertTrue(Tours.running.value!!.skipped)
        assertEquals(setOf("card.settings"), frames())
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(null, Tours.running.value)
        assertEquals(Lifecycle.State.RESUMED, activity!!.state)
        compose.onNodeWithContentDescription("Настройки").assertExists()
    }

    // A tour none of whose targets came goes, not done, as the overlay sends it (Tours.miss). The
    // card tour is still due, and the card started it again at once, and so on forever; now it
    // waits for the help, or for the next start of the process.
    @Test
    fun aTourThatFoundNoTargetIsNotStartedAgainAtOnce() {
        start()
        awaitStep()
        try {
            compose.runOnIdle { Tours.miss() }
            compose.waitForIdle()
            assertEquals(null, Tours.running.value)
            assertFalse(has("tour"))
            assertFalse(Tours.CARD in Prefs.tours!!.done)
            compose.runOnIdle { Tours.start(Tours.CARD) }
            awaitStep()
            assertEquals(Tours.CARD, Tours.running.value?.id)
        } finally {
            // The tours missed are kept for the process, which the next tests share.
            Tours.start(Tours.CARD)
        }
    }

    @Test
    fun theRunnerKeepsTheToursOff() {
        start(off = true)
        compose.awaitCard()
        compose.waitForIdle()
        assertFalse(has("tour"))
        assertEquals(null, Tours.running.value)
        assertEquals("the tour still waits", emptySet<String>(), Prefs.tours!!.done)
    }

    // An update from 2.8: its hint settings go, the card tour comes once, and the lock screen
    // offer it holds comes on the next start.
    @Test
    fun anUpdateFrom28GetsTheCardTourOnceAndTheOfferAfterIt() {
        start(
            more = {
                putString("tutorial", """{"done":true}""")
                putStringSet("hint_done", setOf("article", "links"))
                putInt("new_known_count", 4)
                putString("fav_hints", "2")
                putLong("fav_hint_at", 1L)
            },
            before = {
                Prefs.beginTours()
                Prefs.intro = Intro.begin(fresh = false)
            },
        )
        val sp = ctx.getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE)
        for (k in listOf("tutorial", "hint_done", "new_known_count", "fav_hints", "fav_hint_at")) assertFalse(k, sp.contains(k))
        awaitStep()
        assertFalse("no offer over the tour", has("lockOffer"))
        tap("tour.skip")
        awaitStep()
        tap("tour.next")
        assertEquals(null, Tours.running.value)
        assertFalse("no offer on the start of the tour", has("lockOffer"))

        activity!!.moveToState(Lifecycle.State.CREATED)
        activity!!.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertTrue(has("lockOffer"))
        assertFalse(has("tour"))
        compose.onNodeWithText("Позже").performSemanticsAction(SemanticsActions.OnClick)
        activity!!.recreate()
        compose.waitForIdle()
        assertFalse("once", has("tour"))
    }

    @Test
    fun anArticleGetsItsOwnTourAfterTheCardTour() {
        start(more = { putString("tours", Tours.State(setOf(Tours.CARD)).toJson()) })
        compose.awaitCard()
        assertFalse(has("tour"))
        Repo.setCategories(setOf("X:compare"))
        compose.waitUntil(20_000) { Repo.current()?.let { Repo.isArticle(it) } == true }
        awaitStep()
        assertEquals(Tours.ARTICLE, Tours.running.value!!.id)
        assertEquals(setOf("card.hide"), frames())
        // One step: "Skip" as on every tour, no count, and the label on the button is named.
        assertTrue(has("tour.skip"))
        assertFalse(has("tour.count"))
        val label = TourAnchors.labels["card.hide"]
        assertNotNull(label)
        compose.onNodeWithText("«$label»", substring = true).assertExists()
        compose.onNodeWithText("Готово").assertExists()
        tap("tour.next")
        assertEquals(null, Tours.running.value)
        assertTrue(Tours.ARTICLE in Prefs.tours!!.done)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsWithText(text: String) {
        val node = fetchSemanticsNode()
        assertEquals(text, node.config[SemanticsProperties.Text].joinToString { it.text })
    }
}
