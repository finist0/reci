package org.kostja.reci

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.kostja.reci.data.Telemetry
import org.kostja.reci.data.TypedAnswer
import org.kostja.reci.data.Word
import org.kostja.reci.data.WordJson
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.LANDED_MS
import org.kostja.reci.ui.WinterTheme
import org.kostja.reci.ui.chosenEdge
import org.kostja.reci.ui.finishedEdge
import org.kostja.reci.ui.known
import org.kostja.reci.ui.learnedTag
import org.kostja.reci.ui.themePalette

// «Змейкой из букв» on the card. What a line takes is the matter of LetterSnakeTest, how the field
// fits a small screen that of CardLayoutTest, the exercise that of SchoolScreensTest.
@RunWith(AndroidJUnit4::class)
class LetterSnakeUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<AppActivity>? = null

    private val cell = SemanticsMatcher("a cell") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("cell:") == true }

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        Prefs.cardMode = 1
    }

    @After
    fun close() {
        activity?.close()
    }

    private fun open(w: Word = Repo.word(WORD)!!, ways: String = "snake") {
        Repo.setCategories(setOf("L${w.level}"))
        waitIo()
        Prefs.setCurrent(Prefs.position, w.key, WordJson.write(w))
        Prefs.answerWays = ways
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.waitUntil(10_000) { Repo.current()?.key == w.key }
        compose.waitForIdle()
    }

    private fun nodes() = compose.onAllNodes(cell).fetchSemanticsNodes()
    private fun names() = nodes().map { it.config[SemanticsProperties.ContentDescription].single() }
    private fun cells(which: (SemanticsNode) -> Boolean) = nodes().indices.filter { which(nodes()[it]) }
    private fun on() = cells { it.config[SemanticsProperties.Selected] }
    private fun tried() = cells { ": " in it.config[SemanticsProperties.ContentDescription].single() }
    private fun built() = compose.onNodeWithTag("built").fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }
    private fun answer() = Repo.answerOf(Repo.current()!!)
    private fun shown() = compose.waitUntil(5_000) { compose.onAllNodesWithTag("letterSnake").fetchSemanticsNodes().isEmpty() }

    // The cells of the word in their order, and a wrong cell beside each.
    private inner class Way(word: String = WORD) {
        val texts: List<String>
        val trail: List<Int>
        private val cols: Int

        init {
            compose.waitUntil(10_000) { nodes().isNotEmpty() }
            texts = names().map { name -> name.substringBefore(": ").substringBefore(",").let { if (it == "Пробел") " " else it } }
            cols = nodes().map { it.boundsInRoot.left }.distinct().size
            fun from(trail: List<Int>, rest: String): List<Int>? = if (rest.isEmpty()) trail else beside(trail.last()).firstNotNullOfOrNull {
                if (it !in trail && rest.startsWith(texts[it])) from(trail + it, rest.drop(texts[it].length)) else null
            }
            val start = names().indexOfFirst { "Начало слова" in it }
            trail = checkNotNull(from(listOf(start), word.removePrefix(texts[start]))) { "no $word in $texts" }
        }

        private fun beside(a: Int) = texts.indices.filter { abs(it / cols - a / cols) + abs(it % cols - a % cols) == 1 }
        fun wrong(at: Int) = beside(at).firstOrNull { it !in trail }
        val forks get() = trail.indices.filter { it < trail.lastIndex && wrong(trail[it]) != null }
    }

    // A finger drawn through the cells.
    private fun draw(cells: List<Int>, lift: Boolean = true) {
        val field = compose.onNodeWithTag("letterSnake")
        val corner = field.fetchSemanticsNode().boundsInRoot.topLeft
        val points: List<Offset> = nodes().let { all -> cells.map { all[it].boundsInRoot.center - corner } }
        field.performTouchInput {
            down(points[0])
            for (p in points.drop(1)) moveTo(p)
            if (lift) up()
        }
        compose.waitForIdle()
    }

    private fun tap(at: Int) {
        compose.onNodeWithTag("cell:$at").performClick()
        compose.waitForIdle()
    }

    @Test
    fun theWordIsDrawnWithOneLineAndIsKnowWithoutALift() {
        open()
        val way = Way()
        compose.onNodeWithText("Проведите по буквам").assertExists()
        assertEquals("п, Начало слова", names()[way.trail[0]])
        compose.onAllNodesWithText("Знаю").assertCountEquals(0)
        // Nothing is counted while the finger is down; the line goes on after a lift.
        draw(way.trail.take(3), lift = false)
        assertEquals("про" to 3, built() to on().size)
        compose.onNodeWithTag("letterSnake").performTouchInput { up() }
        draw(way.trail.drop(2), lift = false)
        shown()
        compose.onNodeWithText("Верно").assertExists()
        assertEquals(State.KNOWN, answer())
        assertEquals(WORD, Repo.current()!!.key)
    }

    // A cell from its left side to the middle: the edge, then the fill.
    private fun assertEdge(at: Int, edge: Color, fill: Color) {
        val map = compose.onNodeWithTag("cell:$at").captureToImage().toPixelMap()
        for ((x, want) in listOf(1 to edge, map.width / 8 to fill)) {
            val got = map[x, map.height / 2]
            for ((a, b) in listOf(got.red to want.red, got.green to want.green, got.blue to want.blue)) assertEquals("cell $at at $x: $got for $want", b, a, 0.02f)
        }
    }

    @Test
    fun aChosenCellAndAFinishedOneHaveAnEdgeInEveryTheme() {
        for ((mode, theme) in listOf("palette" to 0, "palette" to 6, "winter-fir" to WinterTheme.FALLBACK)) {
            Prefs.pickTheme(mode, theme)
            open()
            val p = themePalette(false)
            val way = Way()
            draw(way.trail.take(3))
            for (c in way.trail.take(3)) assertEdge(c, p.chosenEdge, p.buttonFill)
            compose.mainClock.autoAdvance = false
            draw(way.trail.drop(2))
            repeat(2) { compose.mainClock.advanceTimeByFrame() }
            for (c in way.trail) assertEdge(c, p.finishedEdge, p.known)
            compose.mainClock.autoAdvance = true
            shown()
            activity!!.close()
            Repo.resetAll()
            waitIo()
        }
    }

    // Acts while the word is whole and still green, which begins with the last stroke.
    private fun inGreen(last: List<Int>, act: () -> Unit) {
        compose.mainClock.autoAdvance = false
        draw(last)
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithTag("letterSnake").assertExists()
        act()
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    private fun tapTwice(button: String) = compose.onNodeWithText(button).performTouchInput { click(); click() }

    private fun counted(answer: String) = Telemetry.counts().optJSONObject("answers")?.optInt(answer) ?: 0

    // The word left has one answer, one card on; the time of the green goes by and brings nothing.
    private fun assertLeft(before: Int, answer: State, count: String, was: Int) {
        val next = Repo.current()!!.key
        assertNotEquals(WORD, next)
        compose.mainClock.advanceTimeBy(2L * LANDED_MS)
        compose.waitForIdle()
        assertEquals(next, Repo.current()!!.key)
        assertEquals(before + 1, Prefs.cardCount)
        assertEquals(listOf(answer, null), listOf(Repo.answerOf(Repo.word(WORD)!!), answer()))
        assertEquals(was + 1, counted(count))
        compose.onNodeWithContentDescription("Предыдущее слово").performClick()
        compose.waitForIdle()
        assertEquals(WORD to answer, Repo.current()!!.key to answer())
    }

    @Test
    fun nextTappedTwiceInTheGreenKeepsOneAnswerAndGoesOnByOneWord() {
        open()
        val way = Way()
        val before = Prefs.cardCount
        val known = counted("know")
        inGreen(way.trail) { tapTwice("Дальше") }
        assertLeft(before, State.KNOWN, "know", known)
    }

    @Test
    fun nextInTheGreenAfterTwoMistakesGoesOnToo() {
        open()
        val way = Way()
        val before = Prefs.cardCount
        val unknown = counted("dontknow")
        val (a, b) = way.forks
        draw(way.trail.take(a + 1) + way.wrong(way.trail[a])!!)
        draw(way.trail.subList(a, b + 1) + way.wrong(way.trail[b])!!)
        inGreen(way.trail.drop(b)) { compose.onNodeWithText("Дальше").performClick() }
        assertLeft(before, State.DONT_KNOW, "dontknow", unknown)
    }

    @Test
    fun nextTappedTwiceInTheGreenAfterOneMistakeOpensTheCardWhichStays() {
        open()
        val way = Way()
        val before = Prefs.cardCount
        val k = way.forks.first()
        draw(way.trail.take(k + 1) + way.wrong(way.trail[k])!!)
        inGreen(way.trail.drop(k)) { tapTwice("Дальше") }
        shown()
        compose.onNodeWithText("Почти: одна ошибка").assertExists()
        assertEquals(Triple(WORD, before, null), Triple(Repo.current()!!.key, Prefs.cardCount, answer()))
    }

    // With no word before, the arrow has nowhere to go.
    @Test
    fun theArrowBackAndDontRememberInTheGreenOpenTheCardWithItsAnswer() {
        for (button in listOf(hasContentDescription("Предыдущее слово"), hasText("Не помню"))) {
            open()
            inGreen(Way().trail) { compose.onNode(button and hasClickAction()).performClick() }
            shown()
            compose.onNodeWithText("Верно").assertExists()
            assertEquals(button.description, WORD to State.KNOWN, Repo.current()!!.key to answer())
            activity!!.close()
            Repo.resetAll()
            waitIo()
            Repo.resetPosition()
        }
    }

    @Test
    fun aLineBegunBesideTheMarkedLetterTakesNothing() {
        open()
        val way = Way()
        draw(way.trail.take(3).reversed())
        assertEquals("", built())
        assertEquals(emptyList<Int>(), on() + tried())
        for (c in way.trail) tap(c)
        shown()
        assertEquals(State.KNOWN, answer())
    }

    @Test
    fun backOverACellAndATapOnTheLastOneTakeItOff() {
        open()
        val way = Way()
        draw(way.trail.take(3) + way.trail[1])
        assertEquals("пр", built())
        tap(way.trail[1])
        assertEquals("п", built())
        tap(way.trail[1])
        assertEquals("пр", built())
        assertEquals(emptyList<Int>(), tried())
    }

    @Test
    fun oneWrongLetterLeavesTheAnswerToTheUser() {
        Prefs.useMarks = false
        open()
        val way = Way()
        val k = way.forks.first()
        val bad = way.wrong(way.trail[k])!!
        draw(way.trail.take(k + 1) + bad)
        assertEquals(WORD.take(k + 1) to listOf(bad), built() to tried())
        // The same letter again is no second mistake.
        tap(bad)
        for (c in way.trail.drop(k + 1)) tap(c)
        shown()
        compose.onNodeWithText("Почти: одна ошибка").assertExists()
        assertNull(answer())
        compose.onNodeWithText("Знаю").performClick()
        compose.waitForIdle()
        assertEquals(State.KNOWN, answer())
    }

    @Test
    fun twoWrongLettersAndDontRememberAreDontKnow() {
        open()
        val way = Way()
        val (a, b) = way.forks
        draw(way.trail.take(a + 1) + way.wrong(way.trail[a])!!)
        draw(way.trail.subList(a, b + 1) + way.wrong(way.trail[b])!!)
        draw(way.trail.drop(b))
        shown()
        compose.onNodeWithText("Ошибок: 2").assertExists()
        assertEquals(State.DONT_KNOW, answer())
        activity!!.close()
        Repo.resetAll()
        waitIo()
        open()
        Way()
        compose.onNodeWithText("Не помню").performClick()
        shown()
        assertEquals(State.DONT_KNOW, answer())
    }

    @Test
    fun aFingerTheSystemTakesAwayMakesNoMistake() {
        open()
        val way = Way()
        val k = way.forks.first()
        draw(way.trail.take(k + 1) + way.wrong(way.trail[k])!!, lift = false)
        assertEquals(k + 2, on().size)
        compose.onNodeWithTag("letterSnake").performTouchInput { cancel() }
        compose.waitForIdle()
        assertEquals("", built())
        assertEquals(emptyList<Int>(), on() + tried())
    }

    @Test
    fun theLineIsTheSameAfterAnotherScreenAnotherLanguageAndATurn() {
        open()
        val way = Way()
        val k = way.forks.first()
        draw(way.trail.take(k + 1) + way.wrong(way.trail[k])!!)
        val kept = names() to on()
        compose.openSettings()
        val switched = CountDownLatch(1)
        Repo.switchDeck("sr-en") { switched.countDown() }
        assertTrue(switched.await(60, TimeUnit.SECONDS))
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitUntil(10_000) { nodes().isNotEmpty() }
        assertEquals(kept, names() to on())
        activity!!.recreate()
        compose.waitUntil(10_000) { nodes().isNotEmpty() }
        assertEquals(kept, names() to on())
        // The mistake made before counts.
        draw(way.trail.drop(k))
        shown()
        compose.onNodeWithText("Почти: одна ошибка").assertExists()
    }

    @Test
    fun aTurnUnderTheFingerLeavesOnlyTheLettersTaken() {
        open()
        val way = Way()
        draw(way.trail.take(2))
        draw(way.trail.subList(1, 4), lift = false)
        assertEquals(4, on().size)
        activity!!.recreate()
        compose.waitUntil(10_000) { nodes().isNotEmpty() }
        assertEquals("пр" to way.trail.take(2).toSet(), built() to on().toSet())
        draw(way.trail.drop(1))
        shown()
        assertEquals(State.KNOWN, answer())
    }

    @Test
    fun aScreenReaderPressesTheCells() {
        open()
        for (c in Way().trail) {
            compose.onNodeWithTag("cell:$c").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
        }
        shown()
        assertEquals(State.KNOWN, answer())
    }

    // A phrase has its spaces as cells, and goes to no other way than the buttons where the snake is off.
    @Test
    fun aPhraseIsDrawnThroughItsSpaces() {
        val phrase = Repo.word("phr:бог те видео")!!
        open(phrase)
        val way = Way("бог те видео")
        assertEquals(2, way.trail.count { way.texts[it] == " " })
        draw(way.trail)
        shown()
        compose.onNodeWithText("Верно").assertExists()
        assertEquals(State.KNOWN, answer())
        activity!!.close()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        open(phrase, ways = "tiles,typing")
        compose.onNodeWithText("Показать слово").assertExists()
    }

    @Test
    fun aShortWordGetsTheTiles() {
        // With its first letter given, a word of three leaves nothing to look for.
        open(Repo.words.first { it.cyr.length == 3 && TypedAnswer.typeable(it.cyr, it.pos, it.learnedTag) })
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("letterTiles").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithTag("letterSnake").assertCountEquals(0)
    }

    private companion object {
        const val WORD = "пробудити"
    }
}
