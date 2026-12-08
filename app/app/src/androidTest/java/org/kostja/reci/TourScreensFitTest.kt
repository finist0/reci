package org.kostja.reci

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.junit.runners.Parameterized.Parameters
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.TourLayout
import org.kostja.reci.data.Tours
import org.kostja.reci.data.t
import org.kostja.reci.ui.CategoriesScreen
import org.kostja.reci.ui.GrammarIndexScreen
import org.kostja.reci.ui.GrammarTopicScreen
import org.kostja.reci.ui.LocalTour
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.SearchScreen
import org.kostja.reci.ui.SettingsScreen
import org.kostja.reci.ui.TourAnchors
import org.kostja.reci.ui.TourOverlay
import org.kostja.reci.ui.WIDE_SETTLED_MS
import org.kostja.reci.ui.WordListScreen
import org.kostja.reci.ui.listHas
import java.io.File

// The tours of the screens other than the card on the smallest phone, a small one and an
// ordinary one, with the font at 100% and 130%: on every screen of every step the tips, the main
// tip and the rings never cover each other and stay on the phone, and every step shows all its
// targets. The tip after a skip off the card has no ring and no arrow. A step shown in turns goes
// on with its turn when the screen is recreated. Each screen of each step is saved for a look:
// ./gradlew connectedDebugAndroidTest \
//     -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.TourScreensFitTest
// adb pull /data/local/tmp/reci-tour-screens
@RunWith(Parameterized::class)
class TourScreensFitTest(private val width: Int, private val height: Int, private val scale: Float) {
    companion object {
        const val PULL = "/data/local/tmp/reci-tour-screens"

        @JvmStatic
        @Parameters(name = "{0}x{1} x{2}")
        fun phones(): List<Array<Any>> = listOf(
            arrayOf(320, 568, 1f), arrayOf(360, 640, 1f), arrayOf(411, 914, 1f),
            arrayOf(320, 568, 1.3f), arrayOf(360, 640, 1.3f), arrayOf(411, 914, 1.3f),
        )
    }

    @get:Rule
    val compose = createComposeRule()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val out = File(inst.targetContext.getExternalFilesDir(null), "tour-screens")
    private val name = "${width}x$height${if (scale != 1f) "-x$scale" else ""}"

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs { putString("tours", Tours.State(setOf(Tours.CARD)).toJson()) }
        waitIo()
        Repo.resetAll()
        waitIo()
        Tours.off = false
        Tours.running.value = null
        Tours.disarm()
        TourAnchors.shown = null
    }

    @After
    fun off() {
        Tours.running.value = null
        Tours.disarm()
        Tours.off = true
    }

    @Composable
    private fun Phone(content: @Composable () -> Unit) {
        val conf = Configuration(LocalConfiguration.current).apply {
            screenWidthDp = width
            screenHeightDp = height
            smallestScreenWidthDp = minOf(width, height)
        }
        CompositionLocalProvider(
            LocalConfiguration provides conf,
            LocalDensity provides Density(LocalDensity.current.density, scale),
            content = content,
        )
    }

    // A screen on a phone of this size, with the tour over it.
    @Composable
    private fun Host(extra: Set<String> = emptySet(), screen: @Composable () -> Unit) {
        Phone {
            ReciTheme {
                CompositionLocalProvider(LocalTour provides true) {
                    Box(Modifier.size(width.dp, height.dp)) {
                        screen()
                        TourOverlay(null, extra)
                    }
                }
            }
        }
    }

    private fun tagged(prefix: String) = compose.onAllNodes(
        SemanticsMatcher(prefix) { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true },
        useUnmergedTree = true,
    ).fetchSemanticsNodes()

    private fun DpRect.meets(o: DpRect) = left.value < o.right.value - 0.5f && o.left.value < right.value - 0.5f &&
        top.value < o.bottom.value - 0.5f && o.top.value < bottom.value - 0.5f

    private fun bounds(n: androidx.compose.ui.semantics.SemanticsNode): DpRect = with(compose.density) {
        val b = n.boundsInRoot
        DpRect(b.left.toDp(), b.top.toDp(), b.right.toDp(), b.bottom.toDp())
    }

    private fun save(shot: String) {
        compose.waitForIdle()
        val full = compose.onRoot().captureToImage().asAndroidBitmap()
        val px = with(compose.density) { width.dp.roundToPx() to height.dp.roundToPx() }
        val bmp = Bitmap.createBitmap(full, 0, 0, minOf(px.first, full.width), minOf(px.second, full.height))
        out.mkdirs()
        val file = File(out, "$shot.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        shell("mkdir -p $PULL")
        shell("cp ${file.absolutePath} $PULL/")
    }

    private fun shell(cmd: String) {
        inst.uiAutomation.executeShellCommand(cmd).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
    }

    private fun awaitStep() {
        compose.waitUntil(20_000) { tagged("tour.main").isNotEmpty() && TourAnchors.shown != null }
    }

    // One screen of a tour: laid out with nothing over anything else, all on the phone; saved.
    // The targets it shows.
    private fun screen(where: String, shot: String): List<String> {
        awaitStep()
        val (area, placement) = TourAnchors.shown!!
        assertEquals(where, emptyList<String>(), TourLayout.problems(area, placement))
        val tips = (tagged("tour.tip:") + tagged("tour.main")).map(::bounds)
        val rings = tagged("tour.frame:").map(::bounds)
        for (i in tips.indices) {
            for (j in i + 1 until tips.size) assertTrue("$where: tips over each other", !tips[i].meets(tips[j]))
            for (ring in rings) assertTrue("$where: a tip over a ring", !tips[i].meets(ring))
            assertTrue(
                "$where: a tip off the screen",
                tips[i].left.value >= 0f && tips[i].top.value >= 0f && tips[i].right.value <= width + 0.5f && tips[i].bottom.value <= height + 0.5f,
            )
        }
        save(shot)
        return tagged("tour.frame:").map { it.config[SemanticsProperties.TestTag].removePrefix("tour.frame:") }
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    // Goes through the tour on screen and checks every screen of every step against tours.json.
    private fun walk(id: String, extra: Set<String> = emptySet(), afterTurn: (Tours.Run) -> Unit = {}) {
        val expected = Tours.steps(Tours.tour(id)!!, Tours.has(null, false) + extra).map { s -> s.tips.map { it.anchor }.toSet() }
        assertTrue("$id has steps here", expected.isNotEmpty())
        val seen = mutableListOf<MutableSet<String>>()
        while (Tours.running.value?.skipped == false) {
            val r = Tours.running.value!!
            val shot = "$id-$name-${r.step + 1}${if (r.group > 0) "-${r.group + 1}" else ""}${'a' + r.part}"
            val frames = screen("$id $name, step ${r.step + 1}, turn ${r.group + 1}, screen ${r.part + 1}", shot)
            if (seen.size <= r.step) seen += mutableSetOf<String>()
            seen[r.step] += frames
            afterTurn(r)
            tap("tour.next")
        }
        assertEquals("$id $name", expected, seen)
        assertTrue(id in Prefs.tours!!.done)
    }

    // The tour starts as the screen comes, as in the app: the search raises no keyboard under it.
    private fun run(id: String, extra: Set<String> = emptySet(), screen: @Composable () -> Unit) {
        Tours.start(id)
        compose.setContent { Host(extra, screen) }
        walk(id, extra)
    }

    @Test
    fun whatToLearn() = run(Tours.CATEGORIES) { CategoriesScreen(openList = {}, back = {}) }

    @Test
    fun aListOfWords() = run(Tours.LIST, listHas("L1")) { WordListScreen("L1", open = {}, back = {}) }

    @Test
    fun theFavourites() {
        val picked = Repo.words.asReversed().filter { !Repo.isArticle(it) && it.meanings.isNotEmpty() }.take(3)
        inst.runOnMainSync { picked.forEach(Repo::toggleFav) }
        run(Tours.FAVOURITES, listHas("M:fav")) { WordListScreen("M:fav", open = {}, back = {}, learn = {}) }
    }

    @Test
    fun theSearch() = run(Tours.SEARCH) { SearchScreen(open = { _, _, _ -> }, openTopic = { _, _ -> }, back = {}) }

    @Test
    fun theReference() = run(Tours.REFERENCE) { GrammarIndexScreen(open = {}, openCard = {}, back = {}) }

    @Test
    fun theSettings() = run(Tours.SETTINGS) { SettingsScreen(openCategories = {}, openSchools = {}, openThemeEditor = {}, back = {}) }

    @Test
    fun theSettingsWithFullMarks() {
        Prefs.accentMode = 0
        run(Tours.SETTINGS) { SettingsScreen(openCategories = {}, openSchools = {}, openThemeEditor = {}, back = {}) }
    }

    // An article with a table wider than this phone: the widest tables first.
    @Test
    fun anArticleWithAWideTable() {
        var id by mutableStateOf("noun-m")
        compose.setContent { Host { GrammarTopicScreen(id, open = {}, back = {}) } }
        compose.waitUntil(20_000) { Repo.isLoaded }
        var wide: String? = null
        for (candidate in listOf("noun-m", "comparison", "numbers", "cases", "prepositions", "future")) {
            compose.runOnIdle {
                id = candidate
                Tours.open(Tours.TOPIC, 1)
            }
            // A wide table brings its tour once it has kept its width for a while.
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(2 * WIDE_SETTLED_MS)
            Thread.sleep(2 * WIDE_SETTLED_MS)
            compose.waitForIdle()
            if (Tours.running.value != null) {
                wide = candidate
                break
            }
        }
        assertNotNull("an article wider than $name", wide)
        walk(Tours.TOPIC)
    }

    // After "Skip" off the card: the way back in words, no ring, no arrow.
    @Test
    fun theTipAfterASkip() {
        Tours.start(Tours.SEARCH)
        compose.setContent { Host { SearchScreen(open = { _, _, _ -> }, openTopic = { _, _ -> }, back = {}) } }
        awaitStep()
        tap("tour.skip")
        assertEquals(emptyList<String>(), screen("$name, after a skip", "search-$name-skip"))
        assertEquals(emptyList<TourLayout.Arrow>(), TourAnchors.shown!!.second.arrows)
        val named = compose.onAllNodes(
            SemanticsMatcher("the way back") { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == t(Tours.content.skip) } == true },
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertTrue(named.isNotEmpty())
        tap("tour.next")
        assertEquals(null, Tours.running.value)
    }

    // A recreated screen (a turned tablet, a new theme) goes on with the step and the turn the
    // tour was at: «Что учим», whose second step comes in turns on a small phone.
    @Test
    fun aRecreatedScreenKeepsTheTurn() {
        val tester = StateRestorationTester(compose)
        Tours.start(Tours.CATEGORIES)
        tester.setContent { Host { CategoriesScreen(openList = {}, back = {}) } }
        awaitStep()
        // The second step, then what comes after its first screen: its second screen on a small
        // phone with large letters, the third step where it fits on one screen.
        tap("tour.next")
        awaitStep()
        tap("tour.next")
        awaitStep()
        val r = Tours.running.value!!
        val frames = tagged("tour.frame:").map { it.config[SemanticsProperties.TestTag] }.toSet()
        TourAnchors.shown = null
        tester.emulateSavedInstanceStateRestore()
        awaitStep()
        assertEquals(r, Tours.running.value)
        assertEquals(frames, tagged("tour.frame:").map { it.config[SemanticsProperties.TestTag] }.toSet())
        // The smallest phone with large letters shows the second step in two screens: the case
        // this test is for.
        if (width == 320 && scale > 1f) assertTrue("turns on $name", r.step == 1 && (r.part > 0 || r.group > 0))
    }
}
