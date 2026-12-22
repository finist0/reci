package org.kostja.reci

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.FontSize
import org.kostja.reci.data.Labels
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Sense
import org.kostja.reci.data.Word
import org.kostja.reci.data.importedSenses
import org.kostja.reci.ui.CardScreen
import org.kostja.reci.ui.CardText
import org.kostja.reci.ui.DetailScreen
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.SearchScreen
import org.kostja.reci.ui.WordBody
import kotlin.math.abs

// "Размер шрифта" scales the whole text of a card by size / 42 (tests/font-size.json, FontSizeTest),
// on top of the font scale of the system, and the headword keeps the size of the setting itself.
// Each text is measured as drawn: its size in pixels from the layout of the text, with the density
// it was laid out in. The screen and the font scale are set inside the test, so it checks the same
// on any emulator: ./gradlew connectedDebugAndroidTest
//   -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.CardFontSizeTest
@RunWith(AndroidJUnit4::class)
class CardFontSizeTest {
    @get:Rule
    val compose = createComposeRule()

    private var fontScale by mutableFloatStateOf(1f)
    private var cardKey by mutableStateOf("кућа")
    private var width by mutableIntStateOf(411)
    private var height by mutableIntStateOf(891)
    private var shown = false

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
    }

    // A card with all a word card has: a gender other than in Russian, forms, two meanings,
    // examples, tips, synonyms and related words.
    private val word: Word get() = Repo.word(cardKey)!!

    // A phone screen of that size and font scale, as CardLayoutTest has it.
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

    // The card of [cardKey] alone, as the card screen draws it. A test sets its content once: the
    // screen, the font scale and the card change by their states, each new card or screen from
    // the top of the card.
    private fun showCard(w: Int = 411, h: Int = 891) {
        width = w
        height = h
        if (!shown) {
            shown = true
            compose.setContent {
                key(cardKey, width, height, fontScale) {
                    Phone(width, height, fontScale) {
                        ReciTheme {
                            Box(Modifier.size(width.dp, height.dp)) {
                                CardText(top = 16.dp, onReport = {}, onSchools = null) { WordBody(word, slide = false, onGrammar = {}) }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun recallHidesTheOtherScriptUntilReveal() {
        val senses = importedSenses("\u0001conjunction\nthat\u0001да")
        val imported = word.copy(cyr = "da", meanings = senses.map { it.text }, senses = senses,
            importedLearned = "sr", importedTranslation = "en")
        var hidden by mutableStateOf(true)
        compose.setContent {
            ReciTheme { WordBody(imported, slide = false, hideWord = hidden, onReveal = { hidden = false }) }
        }
        compose.onNodeWithText("that").assertIsDisplayed()
        compose.onNodeWithText("да").assertDoesNotExist()
        compose.onNodeWithText("Показать слово").performClick()
        compose.onNodeWithText("да").assertIsDisplayed()
    }

    @Test
    fun importedPhrasesHaveRoomForEveryWrappedLine() {
        val phrase = "der American Football; der Football"
        val senses = listOf(Sense("first sense"),Sense("second sense"))
        val imported = word.copy(cyr=phrase,meanings=senses.map { it.text },senses=senses,importedLearned="de",importedTranslation="en")
        Prefs.wordSize = FontSize.MAX
        compose.setContent {
            ReciTheme {
                Box(Modifier.size(220.dp,520.dp)) { WordBody(imported,slide=false) }
            }
        }
        val content = texts()
        assertTrue(content.any { it.text.equals("Примеры",ignoreCase=true) })
        assertTrue(content.any { it.text == "second sense" })
        val head = content.single { it.text == phrase }
        assertTrue(head.lines >= 2)
        assertTrue("wrapped lines need the fitted font height",head.box.height >= head.lines * head.px)
        assertTrue(head.px < with(head.density) { FontSize.MAX.sp.toPx() })
    }

    private fun setSize(size: Int) {
        Prefs.wordSize = size
        compose.waitForIdle()
    }

    // A text as drawn: what it says, its font size in pixels, the density it was laid out in and
    // its box, unclipped by the scroll of the card.
    private class Drawn(val text: String, val px: Float, val density: Density, val box: Rect, val overflow: Boolean, val lines: Int)

    private fun drawn(n: SemanticsNode): Drawn? {
        val action = n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: return null
        val layouts = ArrayList<TextLayoutResult>()
        action(layouts)
        val l = layouts.singleOrNull() ?: return null
        val d = l.layoutInput.density
        val px = with(d) { l.layoutInput.style.fontSize.toPx() }
        val at = n.positionInRoot
        return Drawn(l.layoutInput.text.text, px, d, Rect(at.x, at.y, at.x + n.size.width, at.y + n.size.height), l.hasVisualOverflow, l.lineCount)
    }

    private fun texts(): List<Drawn> = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        .fetchSemanticsNodes().mapNotNull(::drawn).filter { it.text.isNotBlank() }

    private fun head(all: List<Drawn>) = all.single { it.text == Prefs.headword(word) }

    // The texts of the card that must follow the setting, each by what it shows.
    private fun parts(w: Word) = mapOf(
        "grammar" to Labels.pos(w.pos),
        "forms" to Prefs.primary(w.forms),
        "meaning" to Prefs.native(Prefs.marked(w.meanings[0])),
        "example" to Prefs.primary(Prefs.marked(w.examples[0].text.replace("[", "").replace("]", ""))),
        "translation" to Prefs.native(Prefs.marked(w.examples[0].tr)),
        "note" to Prefs.native(Prefs.marked(w.tips[0])),
    )

    private fun find(all: List<Drawn>, what: String, shown: String) =
        all.firstOrNull { it.text == shown } ?: all.firstOrNull { it.text.contains(shown) }
            ?: throw AssertionError("no $what «$shown» among ${all.map { it.text.take(30) }}")

    private fun near(expected: Float, actual: Float, why: String) =
        assertTrue("$why: $actual px, not $expected", abs(actual - expected) <= expected * 0.005f + 0.05f)

    // Every text of the card but the headword is the system's size times the factor; the headword
    // is the size of the setting, as before. At 1 and 2 the font scale of the system: Android 14
    // scales large fonts along a curve, which the card must not take for its factor.
    @Test
    fun everyTextButTheHeadwordFollowsTheSizeOnTopOfTheSystemFont() {
        for (scale in listOf(1f, 1.3f, 2f)) {
            fontScale = scale
            setSize(FontSize.DEFAULT)
            showCard()
            val base = texts()
            val outer = head(base).density
            assertTrue("too few texts at $scale: ${base.size}", base.size >= 12)
            for (size in listOf(FontSize.MIN, 35, 56, FontSize.MAX)) {
                setSize(size)
                val now = texts()
                val k = FontSize.scale(size)
                assertEquals("the texts at $size, ×$scale", base.map { it.text }, now.map { it.text })
                for ((was, is_) in base.zip(now)) {
                    val where = "«${was.text.take(30)}» at $size, ×$scale"
                    if (was.text == Prefs.headword(word)) {
                        near(with(outer) { size.sp.toPx() }, is_.px, "the headword $where")
                    } else {
                        near(was.px * k, is_.px, where)
                    }
                }
            }
        }
    }

    // At the default size the card is drawn as before: every text in the density of the system.
    @Test
    fun atTheDefaultSizeTheCardIsAsBefore() {
        for (scale in listOf(1f, 2f)) {
            fontScale = scale
            setSize(FontSize.DEFAULT)
            showCard()
            val all = texts()
            val outer = Density(compose.onRoot().fetchSemanticsNode().layoutInfo.density.density, scale)
            for (t in all) assertEquals("«${t.text.take(30)}» at ×$scale", outer.fontScale, t.density.fontScale, 0f)
            near(with(outer) { 42.sp.toPx() }, head(all).px, "the headword at ×$scale")
            val ps = parts(word)
            near(with(outer) { 19.sp.toPx() }, find(all, "meaning", ps.getValue("meaning")).px, "the meaning at ×$scale")
            near(with(outer) { 17.sp.toPx() }, find(all, "example", ps.getValue("example")).px, "the example at ×$scale")
            near(with(outer) { 14.sp.toPx() }, find(all, "grammar", ps.getValue("grammar")).px, "the grammar at ×$scale")
            near(with(outer) { 15.sp.toPx() }, find(all, "note", ps.getValue("note")).px, "the note at ×$scale")
            val speaker = compose.onNodeWithTag("word-speaker", useUnmergedTree = true).getBoundsInRoot()
            assertEquals(38f, speaker.width.value, 0.5f)
        }
    }

    // The meaning, an example, its translation, a note, the grammar and the forms grow on the
    // screen by the factor, the headword stays as it was.
    @Test
    fun theMeaningTheExamplesTheNoteAndTheGrammarGrowOnScreen() {
        setSize(FontSize.DEFAULT)
        showCard()
        val before = texts()
        setSize(FontSize.MAX)
        val after = texts()
        val k = FontSize.scale(FontSize.MAX)
        for ((what, shown) in parts(word)) {
            val (a, b) = find(before, what, shown) to find(after, what, shown)
            near(a.px * k, b.px, what)
            // The box of the text at least as tall as its lines grown: a line may wrap.
            assertTrue("$what: ${a.box} to ${b.box}", b.box.height >= a.box.height / a.lines * b.lines * k * 0.9f)
        }
        val (h1, h2) = head(before) to head(after)
        // The headword is the size of the setting: not that size times the factor once more.
        assertTrue("the headword took the factor twice: ${h1.px} to ${h2.px}", h2.px < h1.px * k * k * 0.95f)
        near(with(h1.density) { FontSize.MAX.sp.toPx() }, h2.px, "the headword")
    }

    // The speakers beside the word and the examples grow with the text; at the default they keep
    // their sizes.
    @Test
    fun theSpeakersGrowWithTheText() {
        for (size in listOf(FontSize.DEFAULT, 56, FontSize.MAX)) {
            setSize(size)
            showCard()
            val k = FontSize.scale(size)
            val word = compose.onNodeWithTag("word-speaker", useUnmergedTree = true).getBoundsInRoot()
            val example = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, "example-speaker"), useUnmergedTree = true)[0]
                .getBoundsInRoot()
            assertEquals("the word's speaker at $size", 38f * k, word.width.value, 0.6f)
            assertEquals("the word's speaker at $size", 38f * k, word.height.value, 0.6f)
            assertEquals("an example's speaker at $size", 30f * k, example.width.value, 0.6f)
        }
    }

    // The largest size over the largest system font on a narrow phone: no text is cut or runs
    // over another, none sticks out of the screen, and the card scrolls to its end.
    @Test
    fun theLargestSizeOverALargeSystemFontLaysOutOnANarrowPhone() {
        for ((w, h) in listOf(320 to 568, 277 to 492)) for (scale in listOf(1.3f, 2f)) for (k in listOf("кућа", "захваљивати", "човек")) {
            cardKey = k
            fontScale = scale
            setSize(FontSize.MAX)
            showCard(w, h)
            val where = "$k at $w dp, ×$scale"
            val all = texts()
            val px = compose.onRoot().fetchSemanticsNode().layoutInfo.density.density
            for (t in all) {
                assertTrue("$where: «${t.text.take(30)}» is cut", !t.overflow)
                assertTrue("$where: «${t.text.take(30)}» sticks out: ${t.box}", t.box.left >= -1f && t.box.right <= w * px + 1f)
            }
            val hits = overlaps(all)
            assertEquals(where, emptyList<String>(), hits)
            // The card is longer than the screen, and its last text scrolls into view.
            assertTrue("$where: the card fits the screen", all.maxOf { it.box.bottom } > h * px)
            val last = all.maxBy { it.box.bottom }
            compose.onAllNodes(hasText(last.text), useUnmergedTree = true)[0].performScrollTo().assertIsDisplayed()
        }
    }

    // A word too wide for its line at the size makes the headword smaller, so that the word takes
    // one line rather than leaves its last letters for the next; a word that fits keeps the size
    // (tests/font-size.json, head).
    @Test
    fun theHeadwordShrinksSoThatItsWidestWordFitsItsLine() {
        cardKey = "телефон"
        setSize(FontSize.MAX)
        showCard()
        val long = head(texts())
        val full = with(long.density) { FontSize.MAX.sp.toPx() }
        assertEquals("the lines of «${long.text}»", 1, long.lines)
        assertTrue("«${long.text}» at ${long.px} px of $full", long.px < full && long.px >= full * FontSize.HEAD_SHRINK - 0.5f)
        cardKey = "кућа"
        showCard()
        near(full, head(texts()).px, "«кућа»")
    }

    // Each pair of texts that run over each other, a pixel of their edges aside.
    private fun overlaps(all: List<Drawn>): List<String> {
        val out = mutableListOf<String>()
        for (i in all.indices) for (j in i + 1 until all.size) {
            val (a, b) = all[i].box to all[j].box
            val cut = Rect(maxOf(a.left, b.left), maxOf(a.top, b.top), minOf(a.right, b.right), minOf(a.bottom, b.bottom))
            if (cut.width > 1f && cut.height > 1f) out += "«${all[i].text.take(20)}» $a over «${all[j].text.take(20)}» $b"
        }
        return out
    }

    // A comparison and a note shown as cards scale the same way, their titles included.
    @Test
    fun articlesFollowTheSizeToo() {
        for (pos in listOf("compare", "note")) {
            cardKey = Repo.words.first { it.pos == pos && it.related.isNotEmpty() }.key
            setSize(FontSize.DEFAULT)
            showCard()
            val base = texts()
            setSize(FontSize.MAX)
            val now = texts()
            assertEquals(pos, base.map { it.text }, now.map { it.text })
            assertTrue("$pos: too few texts", base.size >= 5)
            for ((was, is_) in base.zip(now)) near(was.px * FontSize.scale(FontSize.MAX), is_.px, "$pos «${was.text.take(30)}»")
        }
    }

    // The lock screen card draws the same body: it follows the setting, the headword included as
    // on the card screen.
    @Test
    fun theLockCardFollowsTheSize() {
        Prefs.wordSize = FontSize.MAX
        compose.setContent {
            Phone(411, 891, 1f) {
                ReciTheme {
                    Box(Modifier.size(411.dp, 891.dp)) {
                        CardScreen(
                            onNext = { Repo.step(1) },
                            onDone = {},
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
        compose.awaitCard()
        compose.waitForIdle()
        val w = Repo.current()!!
        cardKey = w.key
        val all = texts()
        val outer = Density(compose.onRoot().fetchSemanticsNode().layoutInfo.density.density, 1f)
        val k = FontSize.scale(FontSize.MAX)
        val size = if (w.pos == "phrase") (FontSize.MAX * FontSize.PHRASE).toInt() else FontSize.MAX
        if (!Repo.isArticle(w)) near(with(outer) { size.sp.toPx() }, head(all).px, "the headword of ${w.key}")
        val meaning = Prefs.native(Prefs.marked(w.meanings[0]))
        near(with(outer) { 19.sp.toPx() } * k, find(all, "meaning", meaning).px, "the meaning of ${w.key}")
        // The answers under the card and the stage over it keep their sizes.
        near(with(outer) { 12.sp.toPx() }, all.first { it.text == "Новое слово" }.px, "the stage")
    }

    // A card opened from the search follows the setting as the card screen does.
    @Test
    fun aCardOpenedFromTheSearchFollowsTheSize() {
        setSize(FontSize.MAX)
        var opened by mutableStateOf<String?>(null)
        compose.setContent {
            Phone(411, 891, 1f) {
                ReciTheme {
                    Box(Modifier.size(411.dp, 891.dp)) {
                        val card = opened
                        if (card == null) SearchScreen(open = { hit, _, _ -> opened = hit }, openTopic = { _, _ -> }, back = {})
                        else DetailScreen(card, back = {}, onGrammar = {})
                    }
                }
            }
        }
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput("кућа")
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("кућа") and !hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasText("кућа") and !hasSetTextAction())[0].performClick()
        compose.waitUntil(10_000) { opened != null }
        compose.waitForIdle()
        cardKey = opened!!
        assertEquals("кућа", cardKey)
        val all = texts()
        val outer = Density(compose.onRoot().fetchSemanticsNode().layoutInfo.density.density, 1f)
        val k = FontSize.scale(FontSize.MAX)
        near(with(outer) { FontSize.MAX.sp.toPx() }, head(all).px, "the headword")
        val ps = parts(word)
        near(with(outer) { 19.sp.toPx() } * k, find(all, "meaning", ps.getValue("meaning")).px, "the meaning")
        near(with(outer) { 17.sp.toPx() } * k, find(all, "example", ps.getValue("example")).px, "the example")
        near(with(outer) { 15.sp.toPx() } * k, find(all, "note", ps.getValue("note")).px, "the note")
        assertEquals(38f * k, compose.onNodeWithTag("word-speaker", useUnmergedTree = true).getBoundsInRoot().width.value, 0.6f)
        // The rest of the app keeps its size: the header's back button.
        compose.onNodeWithContentDescription("Назад").assertIsDisplayed()
    }
}
