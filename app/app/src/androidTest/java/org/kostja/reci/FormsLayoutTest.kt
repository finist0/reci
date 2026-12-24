package org.kostja.reci

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.FormBreaks
import org.kostja.reci.ui.FormsScreen
import org.kostja.reci.ui.ReciTheme
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// How the table of forms fits a small phone, the counterpart of the 320 px test of
// web/tests/ui/forms.test.mjs: the hint words stand above the form, so a form keeps a line of its
// own, and a long one makes the forms smaller rather than break. The screen size and the font
// scale are set inside the test, so it checks the same on any emulator. To run:
// ./gradlew connectedDebugAndroidTest \
//     -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.FormsLayoutTest
@RunWith(AndroidJUnit4::class)
class FormsLayoutTest {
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

    private fun key(word: String) = Repo.words.first { it.cyr == word && Forms.of(it) != null }.key

    // What the test shows: the screen is set once, then follows these.
    private var key by mutableStateOf("")
    private var width by mutableIntStateOf(320)
    private var height by mutableIntStateOf(568)
    private var scale by mutableFloatStateOf(1f)
    private var set = false

    private fun show(word: String, width: Int = 320, height: Int = 568, scale: Float = 1f, key: String = key(word), table: String = "forms-table") {
        compose.runOnIdle {
            this.key = key
            this.width = width
            this.height = height
            this.scale = scale
        }
        if (!set) {
            set = true
            compose.setContent {
                Phone(this.width, this.height, this.scale) {
                    ReciTheme {
                        Box(Modifier.size(this.width.dp, this.height.dp)) { FormsScreen(this@FormsLayoutTest.key, open = {}, back = {}) }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(table).assertExists()
    }

    // The variants of the forms on screen that broke over two lines.
    private fun breaks(): List<String> = compose.onAllNodes(SemanticsMatcher.keyIsDefined(FormBreaks), useUnmergedTree = true)
        .fetchSemanticsNodes().flatMap { it.config[FormBreaks] }

    // Every row ends inside the screen, and so does each of its texts, none of them cut: the row
    // fills the width whatever its texts do, so its own edge tells nothing of them.
    private fun inside(word: String, width: Int) {
        for (c in Forms.CASES) {
            val rows = compose.onAllNodesWithTag("forms-$c").fetchSemanticsNodes()
            if (rows.isEmpty()) continue
            val r = compose.onNodeWithTag("forms-$c").getUnclippedBoundsInRoot()
            assertTrue("$word $c: ${r.right} > $width", r.right.value <= width + 0.5f)
            val texts = compose.onAllNodes(hasAnyAncestor(hasTestTag("forms-$c")) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            val nodes = texts.fetchSemanticsNodes()
            assertTrue("$word $c: no texts", nodes.size >= 2)
            for ((i, node) in nodes.withIndex()) {
                val what = "$word $c «" + node.config[SemanticsProperties.Text].joinToString { it.text } + "»"
                val b = texts[i].getUnclippedBoundsInRoot()
                assertTrue("$what: ${b.right} > $width", b.right.value <= width + 0.5f)
                val layouts = mutableListOf<TextLayoutResult>()
                // The phrases of the forms read as one text (clearAndSetSemantics): only their
                // bounds tell. A line of its own wider than the text's box is cut (didOverflowWidth
                // tells nothing here: a text that may not wrap is laid out without a width).
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                val l = layouts.singleOrNull() ?: continue
                if (l.lineCount == 1) assertFalse("$what is cut: ${l.multiParagraph.maxIntrinsicWidth} > ${l.size.width}", l.multiParagraph.maxIntrinsicWidth > l.size.width + 0.5f)
            }
        }
    }

    // The nouns of the deck with the longest form, by letters.
    private fun longest(n: Int): List<String> = Repo.words.mapNotNull { w ->
        Forms.of(w)?.let { p -> w.cyr to Forms.tableOf(p).flatMap { listOfNotNull(it.sg, it.pl) }.flatMap { it.noun.split(" / ") }.maxOf { it.length } }
    }.sortedByDescending { it.second }.take(n).map { it.first }

    @Test
    fun ordinaryWordsKeepEachFormOnOneLineOnTheSmallestPhone() {
        for (word in listOf("кућа", "град", "лекар", "учитељица", "пријатељ", "брат", "магаре")) {
            show(word)
            assertEquals(word, emptyList<String>(), breaks())
            inside(word, 320)
        }
    }

    @Test
    fun theLongestFormsShrinkRatherThanStickOut() {
        val words = longest(4)
        assertTrue(words.joinToString(), words.size == 4)
        for (word in words) {
            show(word)
            inside(word, 320)
            show(word, width = 412, height = 892)
            assertEquals("$word on an ordinary phone", emptyList<String>(), breaks())
            inside(word, 412)
        }
    }

    // A large font may break a form, but never pushes the table out of the screen nor cuts the
    // short name of a case: its column grows with the font.
    @Test
    fun aLargeFontKeepsTheTableOnTheScreen() {
        for (scale in listOf(1.3f, 1.5f, 2f)) {
            for (word in listOf("кућа", "пријатељ") + longest(1)) {
                show(word, scale = scale)
                inside("$word at $scale", 320)
            }
        }
    }

    // Learns ru-sr for the length of the block, its tables in.
    private fun russian(block: () -> Unit) {
        switchTo("ru-sr")
        try {
            Forms.loadTables()
            compose.waitUntil(30_000) { !Forms.tablesPending }
            block()
        } finally {
            switchTo("sr-ru")
        }
    }

    private fun switchTo(id: String) {
        val switched = CountDownLatch(1)
        Repo.switchDeck(id) { switched.countDown() }
        assertTrue(switched.await(60, TimeUnit.SECONDS))
        compose.waitForIdle()
    }

    // For each screen, nouns and adjectives whose widest form fits its cell at the smallest size
    // but not at the full one. A "/" that starts a line breaks its form too.
    @Test
    fun theFormsOfARussianWordShrinkRatherThanBreakInTheirCells() = russian {
        val screens = listOf(
            Triple(320, 1f, listOf("привет", "браслет", "красивый", "холодный")),
            Triple(360, 1f, listOf("информация", "инспектор", "следующий")),
            Triple(412, 1f, listOf("подполковник", "сегодняшний")),
            Triple(412, 1.3f, listOf("чемодан", "привычка", "последний", "восточный")),
        )
        for ((width, scale, words) in screens) for (word in words) {
            show(word, width, 892, scale, key = word, table = tableOf(word))
            assertEquals("$word at $width x$scale", emptyList<String>(), breaks())
            insideStored(word, width)
        }
    }

    // Pronouns with several forms in a cell, the words of the same test in the web.
    @Test
    fun theFormsOfAPronounPartOnlyAfterTheSlash() {
        for (width in listOf(320, 360)) for (word in listOf("мој", "никакав", "његов")) {
            val w = Repo.words.first { it.cyr == word && Forms.storedOf(it) != null }
            show(word, width, key = w.key, table = "forms-stored-sg")
            assertEquals("$word at $width", emptyList<String>(), breaks())
            insideStored(word, width)
        }
    }

    // The longest words break even at the smallest size, and stay inside the screen.
    @Test
    fun theLongestRussianWordsAndALargeFontKeepTheTableOnTheScreen() = russian {
        for (scale in listOf(1f, 2f)) {
            for (word in listOf("конфиденциальность", "несовершеннолетний")) {
                show(word, scale = scale, key = word, table = tableOf(word))
                insideStored(word, 320)
            }
        }
    }

    private fun tableOf(word: String) = "forms-stored-" + Forms.storedOf(Repo.word(word)!!)!!.sections.first().id

    // Every cell of a stored table ends inside the screen.
    private fun insideStored(word: String, width: Int) {
        val cells = compose.onAllNodes(SemanticsMatcher.keyIsDefined(FormBreaks), useUnmergedTree = true)
        val n = cells.fetchSemanticsNodes().size
        assertTrue("$word: no cells", n >= 6)
        for (i in 0 until n) {
            val b = cells[i].getUnclippedBoundsInRoot()
            assertTrue("$word, cell $i: ${b.left}..${b.right} of $width", b.right > b.left && b.right.value <= width + 0.5f)
        }
    }

    // The words a screen reader gets for a row: the phrase of each number, the hint words first.
    @Test
    fun aRowReadsAsThePhrasesOfItsNumbers() {
        show("кућа")
        val texts = compose.onNodeWithTag("forms-gen").fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf("без нове куће", "без нових кућа"), texts)
    }
}
