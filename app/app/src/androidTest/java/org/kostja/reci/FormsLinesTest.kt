package org.kostja.reci

import android.os.SystemClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.FormsScreen
import org.kostja.reci.ui.HintGap
import org.kostja.reci.ui.Palettes
import org.kostja.reci.ui.ReciTheme

// The look of the tables of forms, the counterpart of web/tests/ui/forms-lines.test.mjs: a line
// over each row, the case column included, that shows in every theme without standing out, and
// the hint words right on their form. To run:
// ./gradlew connectedDebugAndroidTest \
//     -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.FormsLinesTest
@RunWith(AndroidJUnit4::class)
class FormsLinesTest {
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

    private var key by mutableStateOf("")
    private var theme by mutableIntStateOf(2)
    // The density of the screen, the device's own where 0.
    private var density by mutableFloatStateOf(0f)
    private var set = false
    // The density the screen is drawn at: on a tablet a size larger than the device's.
    private var dp = 0f

    private fun show(word: String, theme: Int = 2, density: Float = 0f) {
        compose.runOnIdle {
            Prefs.pickTheme("palette", theme)
            this.theme = theme
            this.density = density
            key = Repo.words.first { it.cyr == word && (Forms.of(it) != null || Forms.adjOf(it) != null || Forms.verbOf(it) != null) }.key
        }
        if (!set) {
            set = true
            compose.setContent {
                // Read here, so that a change of the theme draws the screen again.
                val d = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides if (this.density > 0) Density(this.density, d.fontScale) else d) {
                    this.theme.let {
                        ReciTheme {
                            dp = LocalDensity.current.density
                            FormsScreen(key, open = {}, back = {})
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun has(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun node(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode()
    // In pixels, whole where the screen cuts the node.
    private fun bounds(tag: String): Rect = node(tag).let { Rect(it.positionInRoot, it.size.toSize()) }

    private fun pixels(): PixelMap {
        val end = SystemClock.uptimeMillis() + 60_000
        while (true) {
            try {
                return compose.onRoot().captureToImage().toPixelMap()
            } catch (e: AssertionError) {
                if (e.message != "Failed waiting for PixelCopy!" || SystemClock.uptimeMillis() > end) throw e
                compose.waitForIdle()
            }
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val (x, y) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (x + 0.05f) / (y + 0.05f)
    }

    // A line one dp high across `across`, and its colour against what is just above it on the
    // screen: as faint as the one of the chosen design and no heavier than a light rule. The
    // divider of the theme, under 1.15 on the tint of the table, hardly shows. The colour is
    // checked on a line the screen shows whole; tells whether it was.
    private fun line(tag: String, across: Rect, image: PixelMap, what: String): Boolean {
        val b = bounds(tag)
        assertEquals("$what: height", 1f, b.height / dp, 0.5f)
        assertTrue("$what: ${b.left}..${b.right} across ${across.left}..${across.right}", b.left <= across.left + dp && b.right >= across.right - dp)
        if (node(tag).boundsInRoot.height < b.height - 0.5f || b.top < 4 * dp) return false
        val x = (b.left + 3 * dp).toInt()
        val on = image[x, ((b.top + b.bottom) / 2).toInt()]
        val off = image[x, (b.top - 3 * dp).toInt()]
        val c = contrast(on, off)
        assertTrue("$what: contrast $c of $on on $off", c in 1.15f..2f)
        return true
    }

    private fun rows(): List<String> = Forms.CASES.filter { has("forms-$it") }
    private val lineOfTable = SemanticsMatcher("a line of the table") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("forms-line-") == true }

    @Test
    fun aLineRunsOverEveryRowOfANounsTableInEveryTheme() {
        for (t in Palettes.indices) {
            show("брат", t)
            val name = Palettes[t].name
            val table = bounds("forms-table")
            val image = pixels()
            val cases = rows()
            assertEquals(name, 7, cases.size)
            var above = Float.NEGATIVE_INFINITY
            var seen = 0
            for (c in cases) {
                if (line("forms-line-$c", table, image, "$name $c")) seen++
                // The line stands between the row before, or the names of the numbers, and its row.
                val l = bounds("forms-line-$c")
                val row = bounds("forms-$c")
                assertTrue("$name $c: the line ${l.top}..${l.bottom}, the row from ${row.top}", l.bottom <= row.top + 0.5f && l.top >= above - 0.5f)
                above = row.bottom
            }
            assertTrue("$name: $seen lines on the screen", seen >= 3)
            // Those are all the lines: none after the last row, where the table ends.
            assertEquals(name, cases.size, compose.onAllNodes(lineOfTable).fetchSemanticsNodes().size)
        }
    }

    // The yellow row of a case open fills the space between its two lines, which stay.
    @Test
    fun theYellowRowStandsBetweenItsLines() {
        for (t in listOf(2, 5)) {
            show("кућа", t)
            compose.onNodeWithTag("forms-case-dat").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
            val table = bounds("forms-table")
            val image = pixels()
            val row = compose.onNodeWithTag("forms-dat").fetchSemanticsNode()
            assertEquals(true, row.config.getOrNull(SemanticsProperties.Selected))
            assertTrue("dat in theme $t: off the screen", line("forms-line-dat", table, image, "dat in theme $t"))
            assertTrue("acc in theme $t: off the screen", line("forms-line-acc", table, image, "acc in theme $t"))
            assertEquals(bounds("forms-line-dat").bottom, bounds("forms-dat").top, 0.5f)
            assertEquals(bounds("forms-dat").bottom, bounds("forms-line-acc").top, 0.5f)
            // The row is yellow from line to line.
            val r = bounds("forms-dat")
            val yellow = image[(r.left + 3 * dp).toInt(), (r.top + 2 * dp).toInt()]
            val plain = image[(r.left + 3 * dp).toInt(), (bounds("forms-gen").top + 2 * dp).toInt()]
            assertTrue("theme $t: $yellow / $plain", yellow != plain)
            compose.onNodeWithTag("forms-case-dat").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        }
    }

    @Test
    fun anAdjectiveHasALineOverEachGroupOfCasesNoneInsideIt() {
        for (t in listOf(2, 5)) {
            show("нов", t)
            val image = pixels()
            var seen = 0
            for (num in listOf("sg", "pl")) {
                val groups = Forms.adjTableOf(Forms.adjOf(Repo.word(key)!!)!!).let { if (num == "sg") it.sg else it.pl }.map { it.cases.joinToString("-") }
                assertTrue(groups.joinToString(), groups.size >= 3)
                for (id in groups) {
                    val row = bounds("forms-$num-$id")
                    if (line("forms-$num-line-$id", row, image, "theme $t $num $id")) seen++
                    val l = bounds("forms-$num-line-$id")
                    assertTrue("theme $t $num $id: the line ${l.bottom} over the row ${row.top}", l.bottom <= row.top + 0.5f && row.top - l.bottom < 16 * dp)
                    // No line inside the row, between the names of its cases and its forms.
                    for (other in groups) {
                        val o = bounds("forms-$num-line-$other")
                        assertTrue("theme $t $num: the line of $other inside $id", o.bottom <= row.top + 0.5f || o.top >= row.bottom - 0.5f)
                    }
                }
            }
            assertTrue("theme $t: $seen lines on the screen", seen >= 3)
        }
    }

    @Test
    fun aVerbHasALineBetweenItsPersonsNoneOverTheFirst() {
        for (t in listOf(2, 5)) {
            show("радити", t)
            val image = pixels()
            var seen = 0
            for ((id, n) in listOf("present" to 3, "perfect" to 6)) {
                assertTrue("$id: a line over the first person", !has("forms-$id-line-0"))
                for (i in 1 until n) {
                    val row = bounds("forms-$id-$i")
                    if (line("forms-$id-line-$i", row, image, "theme $t $id $i")) seen++
                    val l = bounds("forms-$id-line-$i")
                    assertTrue("theme $t $id $i", l.bottom <= row.top + 0.5f && l.top >= bounds("forms-$id-${i - 1}").bottom - 0.5f)
                }
            }
            assertTrue("theme $t: $seen lines on the screen", seen >= 3)
        }
    }

    // From the baseline of the hint words to that of the form, over the size of the form: in the
    // chosen design about a size and a fifth, with the hint words not touching the form.
    private fun gaps(): List<Float> = compose.onAllNodes(SemanticsMatcher.keyIsDefined(HintGap), useUnmergedTree = true)
        .fetchSemanticsNodes().mapNotNull { it.config[HintGap] }

    // On the screen of the device and on coarser ones, where a pixel lost to rounding counts more.
    @Test
    fun theHintWordsStandRightAboveTheirForm() {
        for (density in listOf(0f, 2f, 1f)) {
            for (word in listOf("кућа", "брат", "град", "пријатељ")) {
                show(word, density = density)
                val g = gaps()
                assertTrue("$word at $density: ${g.size}", g.size >= 10)
                assertTrue("$word at $density: $g", g.all { it in 0.9f..1.2f })
            }
        }
    }
}
