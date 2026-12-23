package org.kostja.reci

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
}
