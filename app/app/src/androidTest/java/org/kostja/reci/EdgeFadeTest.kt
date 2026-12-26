package org.kostja.reci

import android.content.res.Configuration
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.EdgeFade
import org.kostja.reci.ui.GrammarIndexScreen
import org.kostja.reci.ui.KeyboardLanguage
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.SearchScreen
import org.kostja.reci.ui.SettingsScreen
import org.kostja.reci.ui.edgeFade

// The rows that scroll sideways fade at an edge with more of them beyond: on a narrow screen at
// the end not reached yet, at both edges in between, at neither when the row fits. Each row is
// first checked to overflow or to fit, so that no case passes for a row of another width.
@RunWith(AndroidJUnit4::class)
class EdgeFadeTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        // Both rows of letters, as with a keyboard of no known language.
        KeyboardLanguage.source = { "" }
        KeyboardLanguage.last = ""
    }

    private var width by mutableIntStateOf(320)
    private var fontScale by mutableFloatStateOf(1f)

    // The test dimensions drive both the available space and the phone/tablet layout.
    @Composable
    private fun ScreenSize(width: Int, height: Int, content: @Composable () -> Unit) {
        val conf = Configuration(LocalConfiguration.current).apply {
            screenWidthDp = width
            screenHeightDp = height
            smallestScreenWidthDp = minOf(width, height)
        }
        CompositionLocalProvider(
            LocalConfiguration provides conf,
            LocalDensity provides Density(LocalDensity.current.density, fontScale),
        ) {
            ReciTheme { Box(Modifier.size(width.dp, height.dp)) { content() } }
        }
    }

    // The screen at [width]; a test changes the width or the font after, in place.
    private fun show(screen: @Composable () -> Unit) = compose.setContent { ScreenSize(width, 640, screen) }

    private fun showSearch() = show { SearchScreen(open = { _, _, _ -> }, openTopic = { _, _ -> }, back = {}) }

    private fun SemanticsNodeInteraction.fade(): String {
        compose.waitForIdle()
        return fetchSemanticsNode().config[EdgeFade]
    }

    private fun SemanticsNodeInteraction.scrollBy(x: Float) = performSemanticsAction(SemanticsActions.ScrollBy) { it(x, 0f) }

    // The row overflows: its last item ends past its right edge.
    private fun overflows(row: SemanticsNodeInteraction, last: SemanticsNodeInteraction) {
        val r = row.getBoundsInRoot().right
        assertTrue("the row fits: ${last.getUnclippedBoundsInRoot().right} <= $r", last.getUnclippedBoundsInRoot().right > r)
    }

    private fun fits(row: SemanticsNodeInteraction, last: SemanticsNodeInteraction) {
        val r = row.getBoundsInRoot().right
        assertTrue("the row overflows: ${last.getUnclippedBoundsInRoot().right} > $r", last.getUnclippedBoundsInRoot().right <= r)
    }

    // Faded at the end, at both edges a little way on, at the start only at the end of the row.
    private fun walk(row: SemanticsNodeInteraction) {
        assertEquals("end", row.fade())
        row.scrollBy(40f)
        assertEquals("start end", row.fade())
        row.scrollBy(100_000f)
        assertEquals("start", row.fade())
        row.scrollBy(-100_000f)
        assertEquals("end", row.fade())
    }

    private val inText = "Перевод: искать и в переводах, примерах и тексте статей"

    @Test
    fun theTypesOfTheSearchFadeOnANarrowScreen() {
        showSearch()
        val row = compose.onNodeWithTag("searchTypes")
        overflows(row, compose.onNodeWithContentDescription(inText))
        walk(row)
        assertTrue("«Перевод» is on from the start", !Prefs.searchInText)
        row.scrollBy(100_000f)
        compose.onNodeWithContentDescription(inText).performClick()
        compose.waitForIdle()
        assertTrue("«Перевод» did not switch on", Prefs.searchInText)
    }

    // The faded edge covers a chip, and the chip under it still takes the tap.
    @Test
    fun aChipUnderTheFadeTakesATap() {
        showSearch()
        val row = compose.onNodeWithTag("searchTypes")
        assertEquals("end", row.fade())
        val bounds = row.getBoundsInRoot()
        val chips = compose.onAllNodes(isToggleable() and hasAnyAncestor(hasTestTag("searchTypes")))
        val all = chips.fetchSemanticsNodes().indices.map { chips[it] }
        // 12dp in from the right edge is inside the 24dp of the fade; a gap between chips moves the point.
        val (chip, x) = listOf(12.dp, 16.dp, 8.dp, 20.dp).firstNotNullOf { inset ->
            val x = bounds.right - inset
            all.firstOrNull { val b = it.getBoundsInRoot(); b.left < x && x < b.right }?.let { it to x }
        }
        val before = chip.fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
        row.performTouchInput { click(Offset((x - bounds.left).toPx(), centerY)) }
        compose.waitForIdle()
        assertNotEquals(before, chip.fetchSemanticsNode().config[SemanticsProperties.ToggleableState])
    }

    @Test
    fun theLettersFadeOnASmallScreenAndNotOnAWiderOne() {
        showSearch()
        val row = compose.onNodeWithTag("letters:ћирилица")
        overflows(row, compose.onNodeWithTag("letter:џ"))
        walk(row)
        row.scrollBy(100_000f)
        width = 411
        fits(row, compose.onNodeWithTag("letter:џ"))
        assertEquals("", row.fade())
    }

    // The directions fit an ordinary phone; with a large font on a small one they scroll.
    @Test
    fun theDirectionsFadeOnlyWhenTheyDoNotFit() {
        width = 411
        showSearch()
        val row = compose.onNodeWithContentDescription("Направление поиска")
        val last = compose.onNodeWithContentDescription("Русский → Сербский")
        fits(row, last)
        assertEquals("", row.fade())
        width = 320
        fontScale = 1.3f
        overflows(row, last)
        walk(row)
    }

    // Every winter screen keeps its shape and the edge of the next is in sight, on a small phone, a
    // lying one and a tablet, in large letters too.
    @Test
    fun theWinterScreensAreLargeAndTheNextOneIsInSight() {
        Prefs.pickTheme("winter-snow", 6)
        var case by mutableStateOf(Triple(320, 568, 1f))
        compose.setContent {
            key(case) {
                Box(Modifier.requiredSize(case.first.dp, case.second.dp)) {
                    ScreenSize(case.first, case.second) {
                        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, case.third)) {
                            SettingsScreen(page = org.kostja.reci.ui.SettingsPage.Themes, openCategories = {}, openSchools = {}, back = {})
                        }
                    }
                }
            }
        }
        for (c in listOf(case, Triple(320, 568, 2f), Triple(411, 850, 1f), Triple(740, 360, 1f), Triple(960, 600, 1f))) {
            case = c
            compose.waitForIdle()
            val row = compose.onNodeWithTag("winterRow").getUnclippedBoundsInRoot()
            val (first, second) = listOf("winter-snow", "winter-flurries").map { compose.onNodeWithTag("theme:$it").getUnclippedBoundsInRoot() }
            val width = first.right - first.left
            assertTrue("$c: a screen of $width", width >= 199.5.dp && width <= 300.5.dp)
            assertEquals("$c", width.value * 1.75f, (first.bottom - first.top).value, 1f)
            assertTrue("$c: the next at $second in $row", second.left > first.right && second.left < row.right - 10.dp)
        }
    }

    @Test
    fun pickerLabelsFollowTheFontScale() {
        Prefs.pickTheme("winter-fir", 6)
        show { SettingsScreen(page = org.kostja.reci.ui.SettingsPage.Themes, openCategories = {}, openSchools = {}, back = {}) }
        fun lineHeight(label: String): Float {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            return results.single().run {
                // The semantics paragraph uses the parent's maximum width. Lay the same
                // caption out in the box that Text actually measured before checking for a clip.
                val input = layoutInput
                val fit = TextMeasurer(input.fontFamilyResolver, input.density, input.layoutDirection).measure(
                    text = input.text,
                    style = input.style,
                    softWrap = input.softWrap,
                    maxLines = input.maxLines,
                    overflow = input.overflow,
                    constraints = Constraints(maxWidth = size.width, maxHeight = size.height),
                )
                val at = "«$label» at font scale $fontScale in $size"
                assertTrue("clipped $at", !fit.hasVisualOverflow)
                assertTrue("ellipsized $at", (0 until fit.lineCount).none(fit::isLineEllipsized))
                getLineBottom(0) - getLineTop(0)
            }
        }
        val normal = listOf("Авто", "Кајмак", "Еловая ветка", "Изменить").associateWith(::lineHeight)
        fontScale = 1.8f
        compose.waitForIdle()
        for ((label, height) in normal) assertTrue(label, lineHeight(label) > height)
    }

    @Test
    fun theThemesFadeOnANarrowScreen() {
        show { SettingsScreen(page = org.kostja.reci.ui.SettingsPage.Themes, openCategories = {}, openSchools = {}, back = {}) }
        val row = compose.onNodeWithTag("themes")
        overflows(row, compose.onNodeWithTag("theme:Шума"))
        walk(row)
    }

    @Test
    fun theTabsOfTheReferenceFadeOnANarrowScreen() {
        show { GrammarIndexScreen(open = {}, openCard = {}, back = {}) }
        val row = compose.onNodeWithTag("refTabs")
        overflows(row, compose.onNodeWithText("Выражения", substring = true))
        walk(row)
    }

    private fun pixels(tag: String): PixelMap {
        val end = SystemClock.uptimeMillis() + 60_000
        while (true) {
            try {
                return compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            } catch (e: AssertionError) {
                if (e.message != "Failed waiting for PixelCopy!" || SystemClock.uptimeMillis() > end) throw e
                compose.waitForIdle()
            }
        }
    }

    // On black content over white, a faded edge comes out light and an edge left alone black. A
    // fade that took the content instead of the row would move with it, off the edges.
    @Test
    fun theFadeMasksTheEdgesOfTheRowNotItsContent() {
        lateinit var scroll: ScrollState
        compose.setContent {
            scroll = rememberScrollState()
            Box(Modifier.size(200.dp, 40.dp).background(Color.White).testTag("box")) {
                Row(Modifier.fillMaxSize().edgeFade(scroll).horizontalScroll(scroll)) {
                    Box(Modifier.size(600.dp, 40.dp).background(Color.Black))
                }
            }
        }
        // Light or dark at the left edge, the middle and the right edge, half way down.
        fun expect(at: String, vararg light: Boolean) {
            val px = pixels("box")
            val seen = listOf(0, px.width / 2, px.width - 1).map { px[it, px.height / 2] }
            val ok = seen.zip(light.toList()).all { (c, l) -> if (l) c.red > 0.8f else c.red < 0.2f }
            assertTrue("$at: $seen", ok)
        }
        expect("start", false, false, true)
        compose.runOnIdle { runBlocking { scroll.scrollTo(scroll.maxValue / 2) } }
        expect("middle", true, false, true)
        compose.runOnIdle { runBlocking { scroll.scrollTo(scroll.maxValue) } }
        expect("end", true, false, false)
    }
}
