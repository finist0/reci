package org.kostja.reci

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Intro
import org.kostja.reci.data.Labels
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.kostja.reci.data.TourLayout
import org.kostja.reci.data.Tours
import org.kostja.reci.data.WhatsNew
import org.kostja.reci.data.Word
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.TourAnchors
import org.kostja.reci.ui.WIDE_SETTLED_MS
import org.kostja.reci.ui.listHas
import java.io.File

// The tours of the screens other than the card, over the real app: each comes the first time
// the user opens its screen after the card tour, shows every step with its targets laid out with
// nothing over anything else, leaves the progress and the choices as they were, and comes once;
// "Skip" and Back tell the way back in words; "Show the tours again" brings them back; a route
// of the lock card ends a tour without marking it done; a turned screen keeps the step:
// ./gradlew connectedDebugAndroidTest \
//     -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.TourScreensUiTest
@RunWith(AndroidJUnit4::class)
class TourScreensUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<AppActivity>? = null
    private val inst = InstrumentationRegistry.getInstrumentation()

    // The card tour is done: the tours of the screens may come.
    private fun start(done: Set<String> = setOf(Tours.CARD), before: () -> Unit = {}) {
        FakeServer.install(closeNotice = true)
        WhatsNew.close()
        Intro.leftScreen()
        Tours.resetForTest()
        TourAnchors.shown = null
        freshPrefs { putString("tours", Tours.State(done).toJson()) }
        Intro.showing.value = Intro.Show.NONE
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        before()
        Tours.off = false
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.waitForIdle()
        compose.awaitCard()
        compose.waitForIdle()
    }

    @After
    fun close() {
        activity?.close()
        Tours.running.value = null
        Tours.disarm()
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

    private fun awaitStep() {
        compose.waitUntil(20_000) { has("tour.main") && TourAnchors.shown != null }
    }

    private fun back() {
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    // The screen of the app at this moment, for a look; named by the density, so that a run on
    // a tablet-sized window keeps its own.
    private fun shot(name: String) {
        compose.waitForIdle()
        val dpi = inst.targetContext.resources.displayMetrics.densityDpi
        val bmp = runCatching { compose.onRoot().captureToImage().asAndroidBitmap() }.getOrNull() ?: return
        val dir = File(inst.targetContext.getExternalFilesDir(null), "tour-ui").apply { mkdirs() }
        val file = File(dir, "ui-$dpi-$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        shell("mkdir -p ${TourScreensFitTest.PULL}")
        shell("cp ${file.absolutePath} ${TourScreensFitTest.PULL}/")
    }

    private fun shell(cmd: String) {
        inst.uiAutomation.executeShellCommand(cmd).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
    }

    // The targets of each step of a tour, by tours.json, on the screen on top.
    private fun expected(id: String, extra: Set<String> = emptySet()): List<Set<String>> =
        Tours.steps(Tours.tour(id)!!, Tours.has(null, false) + extra).map { s -> s.tips.map { it.anchor }.toSet() }

    // A tap on the dimmed screen at the middle of a target, unless a tip or the card of the tour
    // lies over that point: a tap there could hit its buttons and skip the tour.
    // The targets tapped through the dimmed screen: a test checks that it reached each.
    private val tapped = mutableSetOf<String>()

    private fun tapOver(anchor: String) {
        val r = TourAnchors.rects[anchor] ?: return
        val tour = SemanticsMatcher("a tip or the card of the tour") { n ->
            n.config.getOrNull(SemanticsProperties.TestTag).let { it == "tour.main" || it?.startsWith("tour.tip:") == true }
        }
        if (compose.onAllNodes(tour, useUnmergedTree = true).fetchSemanticsNodes().any { r.center in it.boundsInRoot }) return
        compose.onNodeWithTag("tour", useUnmergedTree = true).performTouchInput { click(Offset(r.center.x, r.center.y)) }
        compose.waitForIdle()
        tapped += anchor
    }

    // Goes through the tour on screen with "Next" and returns the targets each step showed; at
    // each screen of a step, `each` may tap the dimmed screen.
    private fun walk(name: String, each: () -> Unit = {}): List<Set<String>> {
        val id = Tours.running.value!!.id
        val steps = mutableListOf<MutableSet<String>>()
        while (Tours.running.value?.let { it.id == id && !it.skipped } == true) {
            awaitStep()
            val r = Tours.running.value!!
            if (steps.size <= r.step) steps += mutableSetOf<String>()
            steps[r.step] += frames()
            val (area, placement) = TourAnchors.shown!!
            assertEquals("$name ${r.step + 1}.${r.group + 1}.${r.part + 1}", emptyList<String>(), TourLayout.problems(area, placement))
            shot("$name-${r.step + 1}${if (r.group > 0) "-${r.group + 1}" else ""}${'a' + r.part}")
            each()
            tap("tour.next")
        }
        return steps
    }

    // The lock card sends a route to the app in front: it comes to onNewIntent.
    private fun route(r: String) {
        inst.targetContext.startActivity(
            Intent(inst.targetContext, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, r).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        compose.waitForIdle()
    }

    // The chip of the deck on the card names the first chosen section, as the card does.
    private fun openCategories() {
        val first = Prefs.categories.minOrNull()
        val title = when {
            first == null -> "—"
            first.startsWith("L") -> Labels.category(first).substringBefore(' ')
            else -> Labels.category(first)
        }
        compose.onAllNodes(hasText(title) and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    // A wide table brings its tour once it has kept its width for a while.
    private fun settle() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2 * WIDE_SETTLED_MS)
        Thread.sleep(2 * WIDE_SETTLED_MS)
        compose.waitForIdle()
    }

    private fun openByDescription(d: String) {
        compose.onNodeWithContentDescription(d).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    // The tour of a screen came, went through, is done, and does not come on the next visit.
    private fun once(id: String, open: () -> Unit) {
        assertTrue(id in Prefs.tours!!.done)
        assertFalse(has("tour"))
        back()
        open()
        compose.waitForIdle()
        assertNull("$id comes once", Tours.running.value)
        assertFalse(has("tour"))
    }

    @Test
    fun whatToLearnTellsTheChoiceAndChangesNothing() {
        start()
        val chosen = Prefs.categories
        openCategories()
        awaitStep()
        assertEquals(Tours.CATEGORIES, Tours.running.value!!.id)
        assertEquals(2, Tours.running.value!!.depth)
        compose.onNodeWithTag("tour.count", useUnmergedTree = true).assertExists()
        // Taps on the dimmed level, its list, a section, the marks and the button.
        val targets = listOf("cats.levelCheck", "cats.levelList", "cats.section", "cats.marks", "cats.learn")
        val seen = walk("categories") { for (a in targets) tapOver(a) }
        assertEquals(expected(Tours.CATEGORIES), seen)
        assertEquals(targets.toSet(), tapped)
        assertEquals(chosen, Prefs.categories)
        compose.onNodeWithText("Что учим").assertExists()
        once(Tours.CATEGORIES, ::openCategories)
    }

    @Test
    fun aListTellsItsTickAndTheTickIsLeftAlone() {
        start(setOf(Tours.CARD, Tours.CATEGORIES))
        openCategories()
        assertFalse(has("tour"))
        compose.onAllNodesWithContentDescription("Список слов")[0].performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        awaitStep()
        assertEquals(Tours.LIST, Tours.running.value!!.id)
        val word = Repo.words.first { Repo.inCategory(it, "L1") && !Repo.isArticle(it) }
        val before = Repo.progress(word)
        val seen = walk("list") { tapOver("list.tick") }
        assertEquals(expected(Tours.LIST, listHas("L1")), seen)
        assertEquals(listOf(setOf("list.tick")), seen)
        assertEquals(setOf("list.tick"), tapped)
        // The tick of the first word: tapped under the tour, it did not learn the word.
        assertEquals(before, Repo.progress(word))
        once(Tours.LIST) { compose.onAllNodesWithContentDescription("Список слов")[0].performSemanticsAction(SemanticsActions.OnClick) }
    }

    // Starred words with a translation, from the end of the dictionary.
    private fun star(n: Int): List<Word> {
        val picked = Repo.words.asReversed().filter { !Repo.isArticle(it) && it.meanings.isNotEmpty() }.take(n)
        inst.runOnMainSync { picked.forEach(Repo::toggleFav) }
        return picked
    }

    private fun openFavourites() {
        compose.onNodeWithContentDescription("Избранное").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
    }

    @Test
    fun theFavouritesTellTheStarTheTickAndTheButton() {
        lateinit var starred: List<Word>
        start { starred = star(3) }
        val chosen = Prefs.categories
        openFavourites()
        awaitStep()
        assertEquals(Tours.FAVOURITES, Tours.running.value!!.id)
        // What the tour shows is known before it ends: the tick it tells covers the list then.
        val want = expected(Tours.FAVOURITES, listHas("M:fav"))
        val targets = listOf("fav.star", "list.tick", "fav.learn")
        val seen = walk("favourites") { for (a in targets) tapOver(a) }
        assertEquals(want, seen)
        assertEquals(targets.toSet(), tapped)
        assertEquals(listOf(setOf("fav.star", "list.tick"), setOf("fav.learn")), seen)
        // Still starred, not learned, and the choice of what to learn is the same.
        for (w in starred) assertTrue(Repo.progress(w).fav)
        for (w in starred) assertTrue(Repo.progress(w).state != State.KNOWN)
        assertEquals(chosen, Prefs.categories)
        // The tick told here covers the tour of a list.
        assertEquals(setOf(Tours.CARD, Tours.FAVOURITES, Tours.LIST), Prefs.tours!!.done)
        once(Tours.FAVOURITES, ::openFavourites)
    }

    // With nothing starred the favourites have nothing to show: no tour, and it waits.
    @Test
    fun emptyFavouritesWaitForAStar() {
        start()
        openFavourites()
        compose.waitForIdle()
        assertNull(Tours.running.value)
        assertFalse(has("tour"))
        assertFalse(Tours.FAVOURITES in Prefs.tours!!.done)
    }

    @Test
    fun theSearchTellsItsChoicesWithoutTheKeyboard() {
        start()
        openByDescription("Поиск")
        awaitStep()
        assertEquals(Tours.SEARCH, Tours.running.value!!.id)
        // The keyboard waits for the end of the tour.
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
        val seen = walk("search")
        assertEquals(expected(Tours.SEARCH), seen)
        assertEquals(listOf(setOf("search.dir"), setOf("search.types"), setOf("search.keys")), seen)
        compose.onNode(hasSetTextAction()).assertIsFocused()
        once(Tours.SEARCH) { openByDescription("Поиск") }
    }

    @Test
    fun theReferenceTellsItsTabs() {
        start()
        openByDescription("Грамматика")
        awaitStep()
        assertEquals(Tours.REFERENCE, Tours.running.value!!.id)
        val seen = walk("reference")
        assertEquals(listOf(setOf("ref.tabs")), seen)
        once(Tours.REFERENCE) { openByDescription("Грамматика") }
    }

    // An article of the reference brings its tour only with a table wider than the screen: an
    // article without one leaves it waiting, not done.
    @Test
    fun anArticleTellsItsWideTable() {
        start(setOf(Tours.CARD, Tours.REFERENCE))
        openByDescription("Грамматика")
        assertFalse(has("tour"))
        val open = { id: String ->
            val title = Grammar.shownTitle(Grammar.topic(id)!!)
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(title))
            compose.onNodeWithText(title).performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        }
        // Narrow tables only.
        open("clitics")
        settle()
        shot("topic-clitics")
        assertNull(Tours.running.value)
        assertFalse(Tours.TOPIC in Prefs.tours!!.done)
        back()
        // The widest tables first, until one is wider than this screen.
        var wide: String? = null
        for (id in listOf("noun-m", "comparison", "numbers", "cases", "prepositions", "future")) {
            open(id)
            settle()
            if (Tours.running.value != null) {
                wide = id
                break
            }
            back()
        }
        // The column of a tablet fits every table: nothing to show there.
        if (wide == null && inst.targetContext.resources.configuration.smallestScreenWidthDp >= 600) {
            assertNull(Tours.running.value)
            assertFalse(Tours.TOPIC in Prefs.tours!!.done)
            return
        }
        assertNotNull("an article with a wide table", wide)
        awaitStep()
        assertEquals(Tours.TOPIC, Tours.running.value!!.id)
        assertEquals(listOf(setOf("topic.table")), walk("topic-$wide"))
        assertTrue(Tours.TOPIC in Prefs.tours!!.done)
    }

    @Test
    fun theSettingsScrollToEachTargetAndChangeNothing() {
        start()
        val lock = Prefs.lockEnabled
        val accents = Prefs.accentMode
        val size = Prefs.activeSize
        compose.openSettings()
        awaitStep()
        assertEquals(Tours.SETTINGS, Tours.running.value!!.id)
        val targets = listOf("settings.help", "settings.activeSize", "settings.lock", "settings.accents")
        val seen = walk("settings") { for (a in targets) tapOver(a) }
        assertEquals(expected(Tours.SETTINGS), seen)
        assertEquals(targets.toSet(), tapped)
        assertEquals(4, seen.size)
        assertEquals(lock, Prefs.lockEnabled)
        assertEquals(accents, Prefs.accentMode)
        assertEquals(size, Prefs.activeSize)
        compose.onNodeWithText("Настройки").assertExists()
        once(Tours.SETTINGS) { compose.openSettings() }
    }

    // With full stress marks the settings point at the switch of the explanations.
    @Test
    fun theSettingsWithFullMarksPointAtTheSwitch() {
        start { Prefs.accentMode = 0 }
        compose.openSettings()
        awaitStep()
        val seen = walk("settings-accents")
        assertEquals(setOf("settings.accentKey"), seen.last())
    }

    // "Skip" ends the tour of a screen with the way back in words, without an arrow; Back on
    // that tip closes it and leaves the screen; Back in a step skips.
    @Test
    fun skipAndBackTellTheWayBackInWords() {
        start()
        openByDescription("Поиск")
        awaitStep()
        compose.onNodeWithTag("tour.skip", useUnmergedTree = true).assertExists()
        tap("tour.skip")
        awaitStep()
        assertTrue(Tours.running.value!!.skipped)
        assertTrue(Tours.SEARCH in Prefs.tours!!.done)
        assertEquals(emptySet<String>(), frames())
        assertEquals(emptyList<TourLayout.Arrow>(), TourAnchors.shown!!.second.arrows)
        compose.onNodeWithText("Настройки → Как пользоваться → Показать туры заново", substring = true).assertExists()
        shot("search-skip")
        back()
        assertNull(Tours.running.value)
        // Still on the search, its field focused now.
        compose.onNode(hasSetTextAction()).assertIsFocused()
        // The first Back may only put the keyboard away.
        back()
        if (compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()) back()

        // Back in a step of another tour skips it the same way.
        openByDescription("Грамматика")
        awaitStep()
        back()
        awaitStep()
        assertTrue(Tours.running.value!!.skipped)
        assertTrue(Tours.REFERENCE in Prefs.tours!!.done)
        // One tap anywhere closes the tip.
        compose.onNodeWithTag("tour", useUnmergedTree = true).performTouchInput { click(center) }
        compose.waitForIdle()
        assertNull(Tours.running.value)
        assertEquals(Lifecycle.State.RESUMED, activity!!.state)
        compose.onNodeWithText("Справочник").assertExists()
    }

    // A one-step tour has "Skip" too, without a count.
    @Test
    fun aOneStepTourCanBeSkipped() {
        start()
        openByDescription("Грамматика")
        awaitStep()
        compose.onNodeWithTag("tour.skip", useUnmergedTree = true).assertExists()
        assertFalse(has("tour.count"))
        compose.onNodeWithText("Готово").assertExists()
    }

    // Show the tours again, from the settings: every tour waits again, the card tour first, the
    // screens' after it.
    @Test
    fun showTheToursAgainBringsTheScreenToursBack() {
        start(setOf(Tours.CARD, Tours.ARTICLE) + Tours.SCREENS)
        compose.openSettings()
        assertFalse(has("tour"))
        compose.onNodeWithText("Показать туры заново").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        awaitStep()
        assertEquals(Tours.CARD, Tours.running.value!!.id)
        assertEquals(emptySet<String>(), Prefs.tours!!.done)
        tap("tour.skip")
        tap("tour.next")
        assertNull(Tours.running.value)
        openByDescription("Поиск")
        awaitStep()
        assertEquals(Tours.SEARCH, Tours.running.value!!.id)
    }

    // A route of the lock card in the middle of a tour ends it, not done: the screen it opens is
    // not hidden under a tour, and the tour comes on the next own visit.
    @Test
    fun aRouteOfTheLockCardEndsATour() {
        start()
        openCategories()
        awaitStep()
        route("search")
        compose.waitUntil(10_000) { Tours.running.value == null }
        assertNull(Tours.running.value)
        assertFalse(has("tour"))
        assertFalse(Tours.CATEGORIES in Prefs.tours!!.done)
        // The search came by the route: no tour of its own.
        compose.onNode(hasSetTextAction()).assertExists()
        assertFalse(Tours.SEARCH in Prefs.tours!!.done)
        back()
        assertFalse(has("tour"))
        back()
        openCategories()
        awaitStep()
        assertEquals(Tours.CATEGORIES, Tours.running.value!!.id)
    }

    // The same for the card tour: it starts again once the card is in front.
    @Test
    fun aRouteOfTheLockCardEndsTheCardTourUntilTheCardIsBack() {
        start(emptySet())
        awaitStep()
        assertEquals(Tours.CARD, Tours.running.value!!.id)
        route("settings")
        compose.waitUntil(10_000) { Tours.running.value == null }
        assertNull(Tours.running.value)
        assertFalse(has("tour"))
        compose.onNodeWithText("Как пользоваться").assertExists()
        back()
        awaitStep()
        assertEquals(Tours.Run(Tours.CARD), Tours.running.value)
    }

    // A turned screen (a recreated activity) goes on with the step and the turn it was at.
    @Test
    fun aTurnedScreenKeepsTheStep() {
        start()
        openCategories()
        awaitStep()
        tap("tour.next")
        awaitStep()
        val r = Tours.running.value!!
        val shownBefore = frames()
        activity!!.recreate()
        compose.waitForIdle()
        awaitStep()
        assertEquals(r, Tours.running.value)
        assertEquals(shownBefore, frames())
    }

    // The table of forms tells a tap on a case, on the first one, and opens no popup itself.
    @Test
    fun theFormsTellATapOnACase() {
        start(setOf(Tours.CARD, Tours.SEARCH))
        openByDescription("Поиск")
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput("кућа")
        compose.onAllNodes(hasText("кућа") and !hasSetTextAction())[0].performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        tap("forms-link")
        awaitStep()
        assertEquals(Tours.FORMS, Tours.running.value!!.id)
        assertEquals(expected(Tours.FORMS), listOf(setOf("forms.case")))
        val seen = walk("forms")
        assertEquals(listOf(setOf("forms.case")), seen)
        assertFalse(has("forms-popup"))
        once(Tours.FORMS) { tap("forms-link") }
    }

    // An adjective or a verb has no case to tap: its table starts no tour, which would wait for a
    // target in vain and end as missed, and the tour comes on the first table of a noun after it.
    @Test
    fun theTableOfAnAdjectiveOrAVerbLeavesTheFormsTourToTheFirstNoun() {
        start(setOf(Tours.CARD, Tours.SEARCH))
        for ((word, row) in listOf("нов" to "forms-short", "радити" to "forms-present-0")) {
            openWord(word)
            tap("forms-link")
            compose.waitUntil(20_000) { has(row) }
            assertNull(word, Tours.running.value)
            assertFalse(word, has("tour"))
            assertFalse(word, Tours.isMissed(Tours.FORMS))
            assertFalse(word, Tours.FORMS in Prefs.tours!!.done)
            repeat(3) { back() }
        }
        openWord("кућа")
        tap("forms-link")
        awaitStep()
        assertEquals(Tours.FORMS, Tours.running.value!!.id)
        assertEquals(setOf("forms.case"), frames())
    }

    private fun openWord(word: String) {
        openByDescription("Поиск")
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput(word)
        compose.onAllNodes(hasText(word) and !hasSetTextAction())[0].performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }
}
