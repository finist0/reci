package org.kostja.reci

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.TourLayout
import org.kostja.reci.data.Tours
import org.kostja.reci.ui.CardScreen
import org.kostja.reci.ui.LocalTour
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.TourAnchors
import org.kostja.reci.ui.TourOverlay
import java.io.File

// The card tour on an ordinary phone, a small one and with a larger font, with full stress
// marks, the tip after a skip and the tour of an article: the tips, the main tip and the rings
// never cover each other and stay on screen, and every step shows all its targets. Each screen
// of each step is saved for a look against the mockup:
// ./gradlew connectedDebugAndroidTest \
//     -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.TourFitTest
// adb pull /data/local/tmp/reci-tour
@RunWith(AndroidJUnit4::class)
class TourFitTest {
    @get:Rule
    val compose = createComposeRule()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val out = File(inst.targetContext.getExternalFilesDir(null), "tour")

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Tours.off = false
        Tours.resetForTest()
        TourAnchors.shown = null
    }

    @After
    fun off() {
        Tours.running.value = null
        Tours.off = true
    }

    @Composable
    private fun Phone(width: Int, height: Int, scale: Float, content: @Composable () -> Unit) {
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

    private fun save(name: String, width: Int, height: Int) {
        compose.waitForIdle()
        val full = compose.onRoot().captureToImage().asAndroidBitmap()
        val px = with(compose.density) { width.dp.roundToPx() to height.dp.roundToPx() }
        val bmp = Bitmap.createBitmap(full, 0, 0, minOf(px.first, full.width), minOf(px.second, full.height))
        out.mkdirs()
        val file = File(out, "$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // The test run uninstalls the app and its files; this copy stays for adb pull.
        shell("mkdir -p $PULL")
        shell("cp ${file.absolutePath} $PULL/")
    }

    // Waits for the command to finish: the first copy must not run before its directory is made.
    private fun shell(cmd: String) {
        inst.uiAutomation.executeShellCommand(cmd).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
    }

    // The card on a phone of that size, with the tour over it: the card of the tour, or the
    // user's card for the tour of an article.
    private fun host(width: Int, height: Int, scale: Float, demo: Boolean) {
        compose.setContent {
            Phone(width, height, scale) {
                ReciTheme {
                    CompositionLocalProvider(LocalTour provides true) {
                        Box(Modifier.size(width.dp, height.dp)) {
                            val w = if (demo) Tours.demoWord() else Repo.current()
                            CardScreen(
                                onNext = {}, onSearch = {}, onSettings = {}, onCategories = {}, onFavorites = {},
                                onGrammar = {}, onSchools = {}, demo = if (demo) w else null, quiet = true,
                            )
                            TourOverlay(w)
                        }
                    }
                }
            }
        }
    }

    // One screen of a tour: laid out with nothing over anything else, all on the phone; saved.
    // The targets it shows.
    private fun screen(width: Int, height: Int, where: String, shot: String): List<String> {
        compose.waitUntil(20_000) { tagged("tour.main").isNotEmpty() && TourAnchors.shown != null }
        val (area, placement) = TourAnchors.shown!!
        assertEquals(where, emptyList<String>(), TourLayout.problems(area, placement))
        // What is drawn: the tips and the main tip clear of each other and of the rings.
        val tips = (tagged("tour.tip:") + tagged("tour.main")).map(::bounds)
        val rings = tagged("tour.frame:").map(::bounds)
        for (i in tips.indices) {
            for (j in i + 1 until tips.size) assertTrue("$where: tips over each other", !tips[i].meets(tips[j]))
            for (ring in rings) assertTrue("$where: a tip over a ring", !tips[i].meets(ring))
            assertTrue("$where: a tip off the screen", tips[i].left.value >= 0f && tips[i].top.value >= 0f &&
                tips[i].right.value <= width + 0.5f && tips[i].bottom.value <= height + 0.5f)
        }
        save(shot, width, height)
        return tagged("tour.frame:").map { it.config[SemanticsProperties.TestTag].removePrefix("tour.frame:") }
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    // Runs the card tour on a phone of that size and checks every screen of every step; with
    // `skip`, skips it at the end of the last step and checks the tip on how to see it again.
    private fun check(width: Int, height: Int, scale: Float, name: String, steps: Int = 4, skip: Boolean = false) {
        host(width, height, scale, demo = true)
        compose.waitUntil(20_000) { Repo.isLoaded && Tours.demoWord() != null }
        val expected = Tours.steps(Tours.tour(Tours.CARD)!!, Tours.has(Tours.demoWord(), false)).map { s -> s.tips.map { it.anchor }.toSet() }
        assertEquals(name, steps, expected.size)
        Tours.start(Tours.CARD)
        val seen = mutableListOf<MutableSet<String>>()
        while (Tours.running.value?.skipped == false) {
            val r = Tours.running.value!!
            // A step shown in turns gets a shot of each: 3a, 3-2a.
            val shot = "$name-${r.step + 1}${if (r.group > 0) "-${r.group + 1}" else ""}${'a' + r.part}"
            val frames = screen(width, height, "$name, step ${r.step + 1}, turn ${r.group + 1}, screen ${r.part + 1}", shot)
            if (seen.size <= r.step) seen += mutableSetOf<String>()
            seen[r.step] += frames
            // On the smallest phone the last step takes two screens.
            if (skip && r.step == expected.lastIndex && seen[r.step] == expected[r.step]) {
                tap("tour.skip")
                break
            }
            tap("tour.next")
        }
        assertEquals(name, expected, seen)
        if (!skip) return
        assertEquals(listOf("card.settings"), screen(width, height, "$name, after a skip", "$name-skip"))
        tap("tour.next")
        assertEquals(null, Tours.running.value)
    }

    // The tour of an article on the user's card: one tip, at «Hide», told in the main tip with
    // the label the button shows.
    private fun checkArticle(width: Int, height: Int, name: String) {
        Repo.setCategories(setOf("X:compare"))
        // The card screen itself moves on to a card of the sections chosen.
        host(width, height, 1f, demo = false)
        compose.waitUntil(20_000) { Repo.current()?.let { Repo.isArticle(it) } == true }
        Tours.start(Tours.ARTICLE)
        assertEquals(listOf("card.hide"), screen(width, height, name, "$name-article"))
        val label = TourAnchors.labels["card.hide"]!!
        val named = compose.onAllNodes(
            SemanticsMatcher("names $label") { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { "«$label»" in it.text } == true },
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertTrue("the tip names «$label»", named.isNotEmpty())
        tap("tour.next")
        assertEquals(null, Tours.running.value)
    }

    @Test
    fun anOrdinaryPhone() = check(411, 914, 1f, "411x914")

    @Test
    fun aSmallPhone() = check(360, 640, 1f, "360x640", skip = true)

    @Test
    fun aLargerFont() = check(411, 914, 1.3f, "411x914-x1.3")

    @Test
    fun aLargerFontOnASmallPhone() = check(360, 640, 1.3f, "360x640-x1.3")

    @Test
    fun theSmallestPhone() = check(320, 568, 1f, "320x568", skip = true)

    // With full stress marks the headword explains them: a fifth step.
    @Test
    fun fullStressMarks() {
        Prefs.accentMode = 0
        check(411, 914, 1f, "411x914-accents", steps = 5)
    }

    @Test
    fun fullStressMarksOnASmallPhone() {
        Prefs.accentMode = 0
        check(360, 640, 1f, "360x640-accents", steps = 5)
    }

    @Test
    fun anArticle() = checkArticle(411, 914, "411x914")

    @Test
    fun anArticleOnASmallPhone() = checkArticle(360, 640, "360x640")

    companion object {
        const val PULL = "/data/local/tmp/reci-tour"
    }
}
