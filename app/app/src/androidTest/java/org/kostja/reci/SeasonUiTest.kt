package org.kostja.reci

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Season
import org.kostja.reci.ui.CardScreen
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.SettingsScreen

// The seasonal look on the card screen: by the day, off and on in the settings, and never over a
// text or a control, on small and ordinary phones, with a large font, light and dark, with and
// without the answer buttons, in the app and on the lock card. The counterpart of
// web/tests/ui/season.test.mjs and SeasonUITests.swift. The day is set here; the runner puts its
// summer day back after each test.
@RunWith(AndroidJUnit4::class)
class SeasonUiTest {
    @get:Rule
    val compose = createComposeRule()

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
    fun summerAgain() {
        Season.today = { ReciTestRunner.SUMMER }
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

    // What is on the screen, set once per test (a test may set its content once only) and
    // changed by the steps: a new screen is composed anew, as a new day needs.
    private data class Shown(val width: Int = 412, val height: Int = 915, val scale: Float = 1f, val lock: Boolean = false, val settings: Boolean = false, val n: Int = 0)

    private var shown by mutableStateOf<Shown?>(null)

    private fun show(width: Int = 412, height: Int = 915, scale: Float = 1f, lock: Boolean = false, settings: Boolean = false) {
        val first = shown == null
        shown = Shown(width, height, scale, lock, settings, (shown?.n ?: 0) + 1)
        if (first) {
            compose.setContent {
                val it = shown!!
                key(it) {
                    Phone(it.width, it.height, it.scale) {
                        ReciTheme {
                            Box(Modifier.size(it.width.dp, it.height.dp)) {
                                if (it.settings) {
                                    SettingsScreen(openCategories = {}, openSchools = {}, openThemeEditor = {}, back = {})
                                } else {
                                    CardScreen(
                                        onNext = { Repo.step(1) },
                                        onDone = if (it.lock) ({}) else null,
                                        onSearch = {},
                                        onSettings = {},
                                        onCategories = {},
                                        onFavorites = {},
                                        onGrammar = {},
                                        onSchools = {},
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.awaitCard()
        compose.waitForIdle()
    }

    private fun count(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun look() = listOf("season.drift", "season.garland", "season.hill", "season.flake").map(::count)

    @Test
    fun theLookFollowsTheDay() {
        for ((day, want) in listOf(
            "2026-11-30" to listOf(0, 0, 0, 0),
            "2026-12-01" to listOf(1, 0, 1, 3),
            "2026-12-14" to listOf(1, 0, 1, 3),
            "2026-12-15" to listOf(1, 1, 1, 3),
            "2027-01-15" to listOf(1, 1, 1, 3),
            "2027-01-16" to listOf(1, 0, 1, 3),
            "2028-02-29" to listOf(1, 0, 1, 3),
            "2027-03-01" to listOf(0, 0, 0, 0),
        )) {
            Season.today = { LocalDate.parse(day) }
            show()
            assertEquals(day, want, look())
        }
    }

    @Test
    fun theTestsSeeNoSeasonUnlessTheyAskForOne() {
        show()
        assertEquals(listOf(0, 0, 0, 0), look())
        assertEquals(false, Season.switchIcon)
    }

    @Test
    fun theSettingTakesTheLookAwayAndBringsItBack() {
        Season.today = { LocalDate.of(2026, 12, 20) }
        show()
        assertEquals(listOf(1, 1, 1, 3), look())
        // The switch is on in the settings, and off there it takes the look away at once.
        show(settings = true)
        val switch = compose.onNodeWithText("Сезонное оформление")
        switch.performScrollTo()
        assertEquals(true, Prefs.seasonal)
        switch.performClick()
        compose.waitForIdle()
        assertEquals(false, Prefs.seasonal)
        show()
        assertEquals(listOf(0, 0, 0, 0), look())
        Prefs.seasonal = true
        compose.waitForIdle()
        assertEquals(listOf(1, 1, 1, 3), look())
    }

    // Every text and every control as drawn, against every part of the look as drawn: the box
    // of a part, which holds its outline, keeps 1dp away.
    private fun overlaps(): List<String> {
        val all = mutableListOf<SemanticsNode>()
        fun walk(n: SemanticsNode) {
            all += n
            n.children.forEach(::walk)
        }
        walk(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode())
        val parts = all.filter { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("season.") == true }
        assertTrue("no part of the look drawn", parts.size >= 5)
        val things = all.filter {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("season.") != true && (
                it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.isNotBlank() } == true ||
                    it.config.getOrNull(SemanticsProperties.ContentDescription) != null ||
                    it.config.getOrNull(SemanticsActions.OnClick) != null)
        }
        assertTrue("no text or control found", things.size > 10)
        val dp = compose.onRoot().fetchSemanticsNode().layoutInfo.density.density
        fun Rect.inflated() = Rect(left - dp, top - dp, right + dp, bottom + dp)
        val hits = mutableListOf<String>()
        for (p in parts) for (t in things) {
            val a = p.boundsInRoot.inflated()
            val b = t.boundsInRoot
            if (b.width > 0 && b.height > 0 && a.overlaps(b)) {
                val what = t.config.getOrNull(SemanticsProperties.Text)?.joinToString()
                    ?: t.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: "a control"
                hits += "${p.config[SemanticsProperties.TestTag]} over «$what» ($a, $b)"
            }
        }
        return hits
    }

    @Test
    fun theLookLiesOverNoTextAndNoControl() {
        Season.today = { LocalDate.of(2026, 12, 20) }
        for ((width, height, scale) in listOf(Triple(320, 568, 1f), Triple(320, 568, 1.3f), Triple(360, 640, 1.3f), Triple(412, 915, 1f), Triple(412, 915, 1.3f))) {
            for (dark in listOf(false, true)) {
                Prefs.pickTheme(if (dark) "palette" else "auto", if (dark) 7 else 2)
                for ((marks, lock) in listOf(true to false, false to false, true to true)) {
                    Prefs.useMarks = marks
                    Prefs.wordSize = if (scale > 1f) 72 else 42
                    show(width, height, scale, lock)
                    val where = "${width}x$height, font ×$scale, ${if (dark) "dark" else "light"}, marks $marks, lock $lock"
                    assertEquals(where, listOf(1, 1, 1, 3), look())
                    assertEquals(where, emptyList<String>(), overlaps())
                    // The garland hangs under the drift, not in it: each box is laid out in whole
                    // pixels, which may cost a pixel.
                    val drift = bounds("season.drift")
                    val garland = bounds("season.garland")
                    assertTrue("$where: garland $garland in the drift $drift", garland.top >= drift.bottom - 1f)
                }
            }
        }
    }
}
