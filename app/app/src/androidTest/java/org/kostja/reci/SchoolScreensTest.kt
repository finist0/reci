package org.kostja.reci

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SchoolList
import org.kostja.reci.ui.AppActivity
import kotlin.math.abs

// Studying a word list: ./gradlew connectedDebugAndroidTest
//   -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.SchoolScreensTest
@RunWith(AndroidJUnit4::class)
class SchoolScreensTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var family: String
    private lateinit var activity: ActivityScenario<AppActivity>

    @Before
    fun setUp() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
    }

    @After
    fun tearDown() {
        activity.close()
        ImportLibrary(ctx).use { it.delete(family, it.revision) }
        Repo.refreshLibrary()
        waitIo()
    }

    // Saves a list of the words and opens it in columns.
    private fun columns(text: String) {
        val rows = SchoolList.rowsOf(SchoolList.splitWords(text, "sr"), SchoolList.dictionaryIndex(Repo.words, "sr"), "sr")
        family = ImportLibrary(ctx).use { it.commit("Урок", "sr", "ru", SchoolList.previewOf(rows, "Урок")) }
        Repo.refreshLibrary()
        waitIo()
        activity = ActivityScenario.launch(Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_COLUMNS, family))
        waitText("Скрыть переводы")
    }

    private fun waitText(text: String) = compose.waitUntil(60_000) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tap(text: String) {
        waitText(text)
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    private fun row(word: String) = compose.onNodeWithTag("column:$word")
    private fun cells(word: String) = row(word).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
    private fun order(words: List<String>) = words.sortedBy { row(it).fetchSemanticsNode().positionInRoot.y }

    @Test
    fun aListInColumnsHidesASideShowsOneRowOnATapAndOpensTheFullCardOnAHold() {
        columns("kuća\nmolim\npospanko – соня")
        val words = listOf("кућа", "молим", "pospanko")
        val molim = "пожалуйста (в ответ на «хвала»); прошу; что? (переспрос)"
        assertEquals(words, order(words))
        assertEquals(listOf(listOf("кућа", "дом; здание"), listOf("молим", molim), listOf("pospanko", "соня")), words.map(::cells))

        tap("Скрыть переводы")
        assertEquals("the hidden half is not there for a screen reader", words.map { listOf(it) }, words.map(::cells))
        row("pospanko").performClick()
        compose.waitForIdle()
        assertEquals(listOf(listOf("кућа"), listOf("молим"), listOf("pospanko", "соня")), words.map(::cells))

        val hidden = listOf(listOf("дом; здание"), listOf(molim), listOf("соня"))
        tap("Скрыть слова")
        assertEquals("another side starts hidden again", hidden, words.map(::cells))
        tap("Перемешать")
        val shuffled = order(words)
        assertEquals(hidden, words.map(::cells))

        row("кућа").performTouchInput { longClick() }
        waitText("идем кући")
        compose.onNodeWithContentDescription("Назад").performClick()
        waitText("Скрыть переводы")
        assertEquals("the order and the hidden side stay", shuffled to hidden, order(words) to words.map(::cells))
        activity.recreate()
        waitText("Скрыть переводы")
        assertEquals("also in an activity made again", shuffled to hidden, order(words) to words.map(::cells))

        row("pospanko").performTouchInput { longClick() }
        compose.waitUntil(60_000) { compose.onAllNodesWithText("Скрыть переводы").fetchSemanticsNodes().isEmpty() }
        waitText("pospanko")
    }

    private fun text(tag: String): String {
        compose.waitUntil(60_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].single().text
    }

    private fun press(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun waitCount(count: String) = compose.waitUntil(60_000) {
        compose.onAllNodes(hasTestTag("drillCount") and hasText(count)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun next() {
        compose.onNodeWithText("Дальше").performScrollTo().performClick()
        compose.waitForIdle()
        pastADoubleTap()
    }

    // The clock of the taps moves on only here and there: the next question may be answered on it in
    // the time in which a tap at the same place is taken for the second of a double one.
    private fun pastADoubleTap() = compose.mainClock.advanceTimeBy(400)

    @Test
    fun theExercisesOfAListCountAnAnswerOnceAndRepeatTheMistakes() {
        columns("kuća, ćerka, džep, molim")
        tap("Задания")
        waitText("Вопросов: 4")
        for ((type, name) in listOf("meaning" to "Слово → перевод", "word" to "Перевод → слово", "spelling" to "Как пишется",
            "snake" to "Змейка из букв", "blank" to "Пропущенное слово")) {
            compose.onNodeWithTag("drill:$type").assertTextEquals(name, "Вопросов: 4")
        }
        press("drill:meaning")
        val senses = mapOf("кућа" to listOf("дом", "здание"), "ћерка" to listOf("дочь"), "џеп" to listOf("карман"),
            "молим" to listOf("пожалуйста (в ответ на «хвала»)", "прошу", "что? (переспрос)"))
        for (i in 0..3) {
            waitCount("${i + 1} / 4")
            val own = senses.getValue(text("drillPrompt"))
            val options = List(4) { text("drillOption:$it") }
            val right = options.indices.single { options[it] in own }
            // The first word is answered wrong, the others right; a second tap changes nothing.
            val pick = if (i == 0) (right + 1) % 4 else right
            press("drillOption:$pick")
            assertEquals(if (i == 0) "Ошибка" else "Верно", text("drillVerdict"))
            press("drillOption:${(pick + 1) % 4}")
            assertEquals(if (i == 0) "Ошибка" else "Верно", text("drillVerdict"))
            if (i == 1) {
                activity.recreate()
                waitCount("2 / 4")
                assertEquals("the answer stays in an activity made again", "Верно", text("drillVerdict"))
                assertEquals(options, List(4) { text("drillOption:$it") })
            }
            next()
        }
        waitText("Правильно: 3 из 4")
        tap("Повторить ошибки")
        waitCount("1 / 1")
    }

    @Test
    fun aMissingWordIsAskedWithTheTranslationOfItsSentence() {
        columns("kuća, ćerka, džep, molim")
        tap("Задания")
        waitText("Вопросов: 4")
        press("drill:blank")
        val words = mapOf("Наш дом недалеко от моря." to "кућа", "У них сын и две дочери." to "ћерке",
            "Ключи у меня в кармане." to "џепу", "- Спасибо за кофе! - Пожалуйста." to "молим")
        for (i in 0..3) {
            waitCount("${i + 1} / 4")
            val translation = text("drillTranslation")
            press("drillOption:${List(4) { text("drillOption:$it") }.indexOf(words.getValue(translation))}")
            assertEquals("Верно", text("drillVerdict"))
            assertEquals(translation, text("drillTranslation"))
            next()
        }
        waitText("Правильно: 4 из 4")
    }

    @Test
    fun aLetterSnakeIsWalkedFromTheMarkedCellThroughNeighbours() {
        columns("kuća, ćerka, džep")
        tap("Задания")
        waitText("Вопросов: 3")
        press("drill:snake")
        val words = mapOf("дом; здание" to "кућа", "дочь" to "ћерка", "карман" to "џеп")
        for (i in 0..2) {
            waitCount("${i + 1} / 3")
            val letters = words.getValue(text("drillPrompt")).map(Char::toString)
            val size = 3
            val names = List(size * size) { compose.onNodeWithTag("cell:$it").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single() }
            val cells = names.map { it.substringBefore(",") }
            fun walk(trail: List<Int>): List<Int>? = if (trail.size == letters.size) trail else cells.indices.firstNotNullOfOrNull { cell ->
                val last = trail.last()
                val near = abs(last / size - cell / size) + abs(last % size - cell % size) == 1
                if (near && cell !in trail && cells[cell] == letters[trail.size]) walk(trail + cell) else null
            }
            // The start is told in words. A tap beside it takes nothing and is no mistake.
            val start = names.indices.single { "Начало слова" in names[it] }
            assertEquals(letters[0], cells[start])
            press("cell:${if (start == 0) 1 else 0}")
            press("cell:$start")
            if (i == 0) {
                activity.recreate()
                waitCount("1 / 3")
            }
            compose.onNodeWithTag("cell:$start").assert(isSelected())
            val path = checkNotNull(walk(listOf(start))) { "$cells holds no $letters from $start" }
            val slipped = i == 0
            if (slipped) {
                // A wrong letter after a right beginning is a mistake.
                val (k, bad) = path.dropLast(1).indices.firstNotNullOf { k ->
                    cells.indices.firstOrNull {
                        it !in path && abs(it / size - path[k] / size) + abs(it % size - path[k] % size) == 1 && cells[it] != letters[k + 1]
                    }?.let { k to it }
                }
                for (cell in path.subList(1, k + 1) + bad) press("cell:$cell")
            }
            // By taps, and in one line as on the card.
            if (i == 1) for (cell in path.drop(1)) press("cell:$cell") else {
                val field = compose.onNodeWithTag("letterSnake").performScrollTo()
                val corner = field.fetchSemanticsNode().boundsInRoot.topLeft
                val points = path.map { compose.onNodeWithTag("cell:$it").fetchSemanticsNode().boundsInRoot.center - corner }
                val place = field.fetchSemanticsNode().boundsInRoot
                compose.mainClock.autoAdvance = false
                field.performTouchInput {
                    down(points[0])
                    for (p in points.drop(1)) moveTo(p)
                    up()
                }
                // The button is there with the last letter, and the word stays green in its place.
                repeat(4) { compose.mainClock.advanceTimeByFrame() }
                compose.onNodeWithText("Дальше").assertExists()
                assertEquals(place, field.fetchSemanticsNode().boundsInRoot)
                for (cell in path) compose.onNodeWithTag("cell:$cell").assert(isSelected())
                compose.mainClock.autoAdvance = true
            }
            waitText("Дальше")
            val verdict = if (slipped) "Ошибка" else "Верно"
            assertEquals("$verdict: ${letters.joinToString("")}", text("drillVerdict"))
            // A double tap goes on by one question.
            compose.onNodeWithText("Дальше").performScrollTo().performTouchInput { click(); click() }
            compose.waitForIdle()
            pastADoubleTap()
        }
        waitText("Правильно: 2 из 3")
    }

    // The space has a cell of its own, seen and named, and the word stays in its field in an
    // activity made again.
    @Test
    fun aPhraseIsWalkedThroughItsSpaces() {
        columns("бог те видео – привет")
        tap("Задания")
        waitText("Вопросов: 1")
        press("drill:snake")
        waitCount("1 / 1")
        val letters = "бог те видео".map { if (it == ' ') "Пробел" else it.toString() }
        fun cells() = compose.onAllNodes(SemanticsMatcher("a cell") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("cell:") == true })
            .fetchSemanticsNodes().map { it.config[SemanticsProperties.ContentDescription].single() }
        val names = cells()
        assertEquals("four by five or five by four", 20, names.size)
        assertEquals(2, names.count { it == "Пробел" })
        compose.onAllNodesWithTag("openBox", useUnmergedTree = true).assertCountEquals(2)
        activity.recreate()
        waitCount("1 / 1")
        assertEquals(names, cells())
        val cols = compose.onNodeWithTag("letterSnake").fetchSemanticsNode().boundsInRoot.let { if (it.width < it.height) 4 else 5 }
        fun walk(trail: List<Int>): List<Int>? = if (trail.size == letters.size) trail else names.indices.firstNotNullOfOrNull {
            val near = abs(trail.last() / cols - it / cols) + abs(trail.last() % cols - it % cols) == 1
            if (near && it !in trail && names[it] == letters[trail.size]) walk(trail + it) else null
        }
        val start = names.indexOfFirst { "Начало слова" in it }
        for (cell in checkNotNull(walk(listOf(start))) { "no phrase in $names" }) press("cell:$cell")
        waitText("Дальше")
        assertEquals("Верно: бог те видео", text("drillVerdict"))
    }
}
