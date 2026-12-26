package org.kostja.reci

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SchoolList
import org.kostja.reci.data.State
import org.kostja.reci.data.Telemetry
import org.kostja.reci.data.WordJson
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.FLY_MS

// «Буквами на экране» on the card. Which tiles come is the matter of LetterTilesTest, how they fit
// a small screen that of CardLayoutTest.
@RunWith(AndroidJUnit4::class)
class LetterTilesUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<AppActivity>? = null

    private class Tile(val tag: String, val name: String) {
        val text = name.substringBefore(": ").substringBefore(",")
        val tried = ": " in name
    }

    private val tile = SemanticsMatcher("a tile") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("tile:") == true }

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

    private fun open(word: String = WORD, level: String = "L3", tiles: Boolean = true, asked: Boolean = tiles) {
        Repo.setCategories(setOf(level))
        waitIo()
        val w = Repo.word(word)!!
        Prefs.setCurrent(Prefs.position, w.key, WordJson.write(w))
        if (tiles) Prefs.answerWays = "tiles"
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.waitUntil(10_000) { Repo.current()?.key == word }
        if (asked) compose.waitUntil(10_000) { tiles().isNotEmpty() }
        compose.waitForIdle()
    }

    private fun tiles() = compose.onAllNodes(tile).fetchSemanticsNodes().map {
        Tile(it.config[SemanticsProperties.TestTag], it.config[SemanticsProperties.ContentDescription].single())
    }

    private fun built() = compose.onNodeWithTag("built").fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }

    private fun answer() = Repo.answerOf(Repo.current()!!)

    // A tile is no button for a moment after it has come.
    private fun tap(x: Tile) {
        compose.waitUntil(5_000) { compose.onAllNodes(tile and !isEnabled()).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag(x.tag).performClick()
        compose.waitForIdle()
    }

    private fun take(right: Boolean, word: String = WORD): Tile {
        val rest = word.drop(built().length)
        return tiles().first { !it.tried && rest.startsWith(it.text) == right }.also(::tap)
    }

    private fun finish(word: String = WORD) {
        var line = built()
        while (line != word) line += take(true, word).text
        shown()
    }

    private fun counted() = Telemetry.counts().optJSONObject("answers")?.optInt("know") ?: 0

    private fun shown() = compose.waitUntil(5_000) { compose.onAllNodesWithTag("letterTiles").fetchSemanticsNodes().isEmpty() }

    @Test
    fun theSettingTurnsTheTilesOnAndTypingOff() {
        Prefs.answerWays = "typing"
        open(tiles = false)
        compose.onNodeWithTag("typedWord").assertExists()
        for ((on, off, tiles) in listOf(Triple("Буквами на экране", "С клавиатуры", 1), Triple("Кнопками", "Буквами на экране", 0))) {
            compose.openSettings("Карточки и обучение")
            for (label in listOf(on, off)) compose.onNodeWithText(label).performScrollTo().performClick()
            repeat(2) {
                compose.onNodeWithContentDescription("Назад").performClick()
                compose.waitForIdle()
            }
            compose.onAllNodesWithTag("typedWord").assertCountEquals(0)
            compose.onAllNodesWithTag("letterTiles").assertCountEquals(tiles)
            compose.onAllNodesWithText("Знаю").assertCountEquals(1 - tiles)
            compose.onAllNodesWithText("Показать слово").assertCountEquals(1 - tiles)
        }
    }

    @Test
    fun theWordWithoutAMistakeIsKnowAndOneTileChangesUnderTheFinger() {
        open()
        val before = tiles()
        val x = take(true)
        assertEquals(x.text, built())
        val after = tiles()
        assertTrue(after.none { it.tag == x.tag })
        assertTrue(after.indices.count { after[it].tag != before[it].tag } in 1..2)
        finish()
        compose.onNodeWithText("Верно").assertExists()
        assertEquals(State.KNOWN, answer())
    }

    @Test
    fun theNextLetterIsTakenWithOthersInTheAirAndTheWordKeepsItsAnswer() {
        open()
        val old = tiles().map { it.tag }
        // One moment: the clock stands but for the frames that draw what a tap did.
        compose.mainClock.autoAdvance = false
        repeat(2) {
            val rest = WORD.drop(built().length)
            compose.onNodeWithTag(tiles().first { it.tag in old && rest.startsWith(it.text) }.tag).performClick()
            repeat(2) { compose.mainClock.advanceTimeByFrame() }
        }
        compose.onAllNodesWithTag("flying").assertCountEquals(2)
        compose.mainClock.autoAdvance = true
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("flying").fetchSemanticsNodes().isEmpty() }
        assertTrue(built().isNotEmpty())
        finish()
        assertEquals(State.KNOWN, answer())
    }

    @Test
    fun nextTappedTwiceWhileTheLastTileFliesKeepsOneAnswerAndGoesOnByOneWord() {
        open()
        val before = Prefs.cardCount
        val known = counted()
        while (true) {
            val rest = WORD.drop(built().length)
            val last = tiles().firstOrNull { it.text == rest }
            if (last == null) take(true) else {
                compose.waitUntil(5_000) { compose.onAllNodes(tile and !isEnabled()).fetchSemanticsNodes().isEmpty() }
                compose.mainClock.autoAdvance = false
                compose.onNodeWithTag(last.tag).performClick()
                break
            }
        }
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithTag("letterTiles").assertExists()
        compose.onNodeWithText("Дальше").performTouchInput { click(); click() }
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val next = Repo.current()!!.key
        assertNotEquals(WORD, next)
        // The time of the last letter goes by and brings nothing.
        compose.mainClock.advanceTimeBy(2L * FLY_MS)
        compose.waitForIdle()
        assertEquals(next to before + 1, Repo.current()!!.key to Prefs.cardCount)
        assertEquals(listOf(State.KNOWN, null), listOf(Repo.answerOf(Repo.word(WORD)!!), answer()))
        assertEquals(known + 1, counted())
    }

    @Test
    fun oneWrongTileLeavesTheAnswerToTheUser() {
        Prefs.useMarks = false
        open()
        val x = take(false)
        assertEquals("", built())
        assertEquals(listOf(x.tag), tiles().filter { it.tried }.map { it.tag })
        // The same tile again is no second mistake.
        tap(x)
        finish()
        compose.onNodeWithText("Почти: одна ошибка").assertExists()
        assertNull(answer())
        compose.onNodeWithText("Знаю").performClick()
        compose.waitForIdle()
        assertEquals(State.KNOWN, answer())
    }

    @Test
    fun twoWrongTilesAreDontKnow() {
        open()
        take(false)
        take(false)
        finish()
        compose.onNodeWithText("Ошибок: 2").assertExists()
        assertEquals(State.DONT_KNOW, answer())
    }

    @Test
    fun dontRememberShowsTheWord() {
        open()
        take(true)
        compose.onNodeWithText("Не помню").performClick()
        shown()
        compose.onNodeWithText(Prefs.headword(Repo.current()!!)).assertExists()
        assertEquals(State.DONT_KNOW, answer())
    }

    @Test
    fun theTilesAreTheSameAfterATurnOfThePhoneAndAnotherScreen() {
        open()
        val first = tiles().map { it.name }
        activity!!.recreate()
        compose.waitUntil(10_000) { tiles().isNotEmpty() }
        assertEquals(first, tiles().map { it.name })
        take(false)
        take(true)
        val line = built()
        val row = tiles().map { it.name }
        compose.openSettings()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        assertEquals(line to row, built() to tiles().map { it.name })
        activity!!.recreate()
        compose.waitUntil(10_000) { tiles().isNotEmpty() }
        assertEquals(line to row, built() to tiles().map { it.name })
        // The mistake made before counts.
        finish()
        compose.onNodeWithText("Почти: одна ошибка").assertExists()
    }

    // The wrong letters come from the other words, so tiles laid anew would be others.
    private fun halfBuiltOver(change: () -> Unit) {
        repeat(2) { take(true, CHANGED) }
        val line = built() to tiles().map { it.name }
        change()
        compose.waitUntil(10_000) { tiles().isNotEmpty() }
        assertEquals(line, built() to tiles().map { it.name })
        activity!!.recreate()
        compose.waitUntil(10_000) { tiles().isNotEmpty() }
        assertEquals(line, built() to tiles().map { it.name })
        finish(CHANGED)
        assertEquals(State.KNOWN, answer())
        compose.onNodeWithText("Верно").assertExists()
    }

    @Test
    fun rightLettersStayRightAfterAnotherTranslationLanguage() {
        open(CHANGED, "L1")
        halfBuiltOver {
            compose.openSettings()
            val switched = CountDownLatch(1)
            Repo.switchDeck("sr-en") { switched.countDown() }
            assertTrue(switched.await(60, TimeUnit.SECONDS))
            compose.onNodeWithContentDescription("Назад").performClick()
        }
    }

    @Test
    fun rightLettersStayRightAfterAnImport() {
        open(CHANGED, "L1")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        // Enough of them to change which words of the deck give the wrong letters.
        val list = "абвгд".flatMap { a -> "абвгд".flatMap { b -> "абвгд".map { "шкољка$a$b$it - ракушка" } } }.joinToString("\n")
        val rows = SchoolList.rowsOf(SchoolList.splitWords(list, "sr"), SchoolList.dictionaryIndex(Repo.words, "sr"), "sr")
        val family = ImportLibrary(ctx).use { it.commit("Урок", "sr", "ru", SchoolList.previewOf(rows, "Урок")) }
        try {
            halfBuiltOver {
                Repo.refreshLibrary()
                waitIo()
            }
        } finally {
            ImportLibrary(ctx).use { it.delete(family, it.revision) }
            Repo.refreshLibrary()
            waitIo()
        }
    }

    @Test
    fun aScreenReaderHearsTheTwoLettersApart() {
        open("кућа", "L1")
        val seen = mutableListOf<Tile>()
        var line = ""
        while (line != "кућа") {
            seen += tiles()
            line += take(true, "кућа").text
        }
        assertTrue(seen.any { "ћ" in it.text })
        for (x in seen) {
            assertEquals(x.name, "ћ" in x.text, "мягкое ћ" in x.name)
            assertEquals(x.name, "ч" in x.text, "твёрдое ч" in x.name)
        }
    }

    @Test
    fun latinLettersAndAPhrase() {
        Prefs.latinFirst = true
        open()
        assertTrue(tiles().all { Regex("[a-zčćšžđ]+").matches(it.text) })
        finish("probuditi")
        compose.onNodeWithText("Верно").assertExists()
        activity!!.close()
        val phrase = Repo.words.first { it.pos == "phrase" }
        open(phrase.key, "L${phrase.level}", asked = false)
        compose.onNodeWithText("Показать слово").assertExists()
        compose.onAllNodesWithTag("letterTiles").assertCountEquals(0)
    }

    private companion object {
        const val WORD = "пробудити"
        const val CHANGED = "упознати"
    }
}
