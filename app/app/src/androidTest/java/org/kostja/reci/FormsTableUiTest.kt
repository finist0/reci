package org.kostja.reci

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.MainActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The table of forms as the redesign made it, the counterpart of web/tests/ui/forms.test.mjs:
// the cases named short and read whole by a screen reader, the popup a tap on a case opens with
// the full name, the questions and the article, the yellow row, and the ways the popup closes.
// FormsLayoutTest checks how the table fits a small phone. To run:
// ./gradlew connectedDebugAndroidTest \
//     -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.FormsTableUiTest
@RunWith(AndroidJUnit4::class)
class FormsTableUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<MainActivity>? = null

    // `ui`: the language of the interface; `latin`: the Latin setting.
    private fun start(ui: String = "ru", latin: Boolean = false) {
        FakeServer.install(closeNotice = true)
        freshPrefs { putString("ui_lang", ui) }
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        Prefs.latinFirst = latin
        activity = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(10_000) { Repo.current() != null }
    }

    @After
    fun close() {
        activity?.close()
        Prefs.latinFirst = false
        Prefs.uiLang = "ru"
    }

    private fun forms(word: String, shown: String = word, search: String = "Поиск") {
        compose.onNodeWithContentDescription(search).performClick()
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput(word)
        compose.onAllNodes(hasText(shown) and !hasSetTextAction())[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("forms-link").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("forms-table").assertExists()
    }

    private fun case(c: String) = compose.onNodeWithTag("forms-case-$c")
    private fun row(c: String) = compose.onNodeWithTag("forms-$c")

    private fun open(c: String) {
        case(c).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun popups() = compose.onAllNodesWithTag("forms-popup").fetchSemanticsNodes().size

    // The texts of the popup, each line one.
    private fun popupTexts(): List<String> = compose.onAllNodes(hasAnyAncestor(hasTestTag("forms-popup")) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        .fetchSemanticsNodes().flatMap { n -> n.config[SemanticsProperties.Text].map { it.text } }

    private fun lit() = listOf("nom", "gen", "dat", "acc", "voc", "ins", "loc").filter { c ->
        compose.onAllNodesWithTag("forms-$c").fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(SemanticsProperties.Selected) == true
    }

    @Test
    fun theCasesAreShortAndAScreenReaderHearsThemWhole() {
        start()
        forms("кућа")
        val names = mapOf("nom" to ("им." to "именительный"), "gen" to ("род." to "родительный"), "dat" to ("дат." to "дательный"),
            "acc" to ("вин." to "винительный"), "ins" to ("твор." to "творительный"), "loc" to ("местн." to "местный"))
        for ((c, n) in names) case(c).assert(hasText(n.first)).assert(hasContentDescription(n.second))
        compose.onAllNodesWithTag("forms-case-voc").assertCountEquals(0)
        // The questions are in the popup now, not in the table.
        compose.onAllNodes(hasText("кога? чега?", substring = true)).assertCountEquals(0)
    }

    @Test
    fun aLivingBeingHasTheVocativeShortAsTheOthers() {
        start()
        forms("брат")
        case("voc").assert(hasText("зв.")).assert(hasContentDescription("звательный"))
    }

    @Test
    fun aTapOnACaseOpensItsNameQuestionsAndArticleAndLightsItsRow() {
        start()
        forms("кућа")
        assertEquals(0, popups())
        open("dat")
        assertEquals(listOf("Дательный падеж", "коме? чему? — кому? чему?", "§ Падежи: обзор"), popupTexts())
        row("dat").assertIsSelected()
        // Only the row of the open case says it is selected: the others say nothing.
        row("gen").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        assertEquals(listOf("dat"), lit())
    }

    @Test
    fun anotherCaseMovesThePopupAndTheYellowRow() {
        start()
        forms("кућа")
        open("dat")
        open("gen")
        assertEquals(1, popups())
        assertEquals("Родительный падеж", popupTexts().first())
        assertEquals(listOf("gen"), lit())
    }

    @Test
    fun backClosesThePopupAndKeepsTheTable() {
        start()
        forms("кућа")
        open("acc")
        assertEquals(1, popups())
        Espresso.pressBack()
        compose.waitForIdle()
        assertEquals(0, popups())
        assertEquals(emptyList<String>(), lit())
        row("nom").assertExists()
        // The next Back leaves the table.
        Espresso.pressBack()
        compose.waitForIdle()
        compose.onAllNodesWithTag("forms-table").assertCountEquals(0)
    }

    @Test
    fun theLinkOfThePopupOpensTheArticleOnTheCases() {
        start()
        forms("кућа")
        open("dat")
        compose.onNode(hasText("§ Падежи: обзор") and hasAnyAncestor(hasTestTag("forms-popup")), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onAllNodesWithTag("forms-table").assertCountEquals(0)
        compose.onAllNodes(hasText("Падежи: обзор"))[0].assertIsDisplayed()
        Espresso.pressBack()
        compose.waitForIdle()
        row("nom").assertExists()
        assertEquals("the popup stays closed after the article", 0, popups())
    }

    // The popup of the last row stands over it where the screen ends below.
    @Test
    fun thePopupOfTheLastCaseIsWholeOnTheScreen() {
        start()
        forms("брат")
        open("loc")
        val node = compose.onNodeWithTag("forms-popup").fetchSemanticsNode()
        val screen = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics
        val top = node.positionOnScreen.y
        val left = node.positionOnScreen.x
        assertTrue("$top", top >= 0f)
        assertTrue("$left", left >= 0f)
        assertTrue("${top + node.size.height} > ${screen.heightPixels}", top + node.size.height <= screen.heightPixels)
        assertTrue("${left + node.size.width} > ${screen.widthPixels}", left + node.size.width <= screen.widthPixels)
    }

    @Test
    fun aLivingBeingIsAskedSKimAndTheVocativeAsksNothing() {
        start()
        forms("брат")
        open("ins")
        assertEquals("с ким? — с кем?", popupTexts()[1])
        open("voc")
        assertEquals(listOf("Звательный падеж", "обращение"), popupTexts().take(2))
    }

    @Test
    fun aThingIsAskedChimeAndTheLocativeAsksAboutIt() {
        start()
        forms("кућа")
        open("ins")
        assertEquals("чиме? — чем?", popupTexts()[1])
        open("loc")
        assertEquals(listOf("Местный падеж", "о коме? о чему? — о ком? о чём?"), popupTexts().take(2))
    }

    @Test
    fun thePopupFollowsTheLatinSetting() {
        start(latin = true)
        forms("кућа", "kuća")
        open("dat")
        assertEquals("kome? čemu? — кому? чему?", popupTexts()[1])
    }

    @Test
    fun anEnglishInterfaceNamesTheCasesAndAsksInEnglish() {
        start(ui = "en")
        forms("кућа", search = "Search")
        case("dat").assert(hasText("dat.")).assert(hasContentDescription("dative"))
        case("loc").assert(hasText("loc."))
        open("dat")
        assertEquals("Dative case", popupTexts()[0])
        assertEquals("коме? чему? — to whom? to what?", popupTexts()[1])
    }

    @Test
    fun aSerbianInterfaceGivesTheQuestionOnce() {
        start(ui = "sr")
        forms("кућа", search = "Претрага")
        case("gen").assert(hasText("ген."))
        open("gen")
        assertEquals(listOf("Генитив", "кога? чега?"), popupTexts().take(2))
    }

    // A Serbian deck made up without a reference: the popup has no article to open.
    @Test
    fun aDeckWithoutAReferenceHasThePopupWithoutTheLink() {
        start()
        Decks.allOverride = Decks.all.map { if (it.id == "sr-en") it.copy(grammar = "") else it }
        try {
            val switched = CountDownLatch(1)
            Repo.switchDeck("sr-en") { switched.countDown() }
            assertTrue(switched.await(60, TimeUnit.SECONDS))
            compose.waitForIdle()
            forms("кућа")
            open("dat")
            assertEquals(listOf("Дательный падеж", "коме? чему? — кому? чему?"), popupTexts())
        } finally {
            val back = CountDownLatch(1)
            Repo.switchDeck("sr-ru") { back.countDown() }
            assertTrue(back.await(60, TimeUnit.SECONDS))
            Decks.allOverride = null
        }
    }
}
