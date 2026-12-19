package org.kostja.reci

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.AppActivity

// The tables of forms of an adjective and a verb on a device or emulator:
// ./gradlew connectedDebugAndroidTest. The rows themselves are checked by FormsTest; these check
// the way to them, what is shown and where it leads.
@RunWith(AndroidJUnit4::class)
class FormsAdjVerbUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<AppActivity>

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.awaitCard()
    }

    @After
    fun close() = activity.close()

    // The card of a word, found by the search; its row shows it as `shown` (in Latin, say).
    private fun card(word: String, shown: String = word) {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput(word)
        compose.onAllNodes(hasText(shown) and !hasSetTextAction())[0].performClick()
        compose.waitForIdle()
    }

    private fun forms(word: String, shown: String = word) {
        card(word, shown)
        compose.onNodeWithTag("forms-link").performClick()
        compose.waitForIdle()
    }

    private fun tag(t: String) = compose.onNodeWithTag(t).performScrollTo()

    @Test
    fun anAdjectiveLeadsToItsOwnTableInsteadOfTheTopicLinks() {
        card("нов")
        compose.onNodeWithText("формы ›").assertIsDisplayed()
        compose.onAllNodesWithText("§ ", substring = true).assertCountEquals(0)
        compose.onNodeWithTag("forms-link").performClick()
        compose.waitForIdle()
        tag("forms-short").assert(hasText("град је нов", substring = true))
        tag("forms-long").assert(hasText("нови град", substring = true))
    }

    @Test
    fun anAdjectiveShowsTheFormsThatRepeatOnceAndTheAccusativeOfALivingBeing() {
        forms("нов")
        tag("forms-sg-gen").assert(hasText("новог / новога", substring = true)).assert(hasContentDescription("м. р., ср. р.: новог / новога"))
        tag("forms-sg-dat-loc").assert(hasText("новом / новоме", substring = true))
        tag("forms-sg-acc").assert(hasText("(брата)", substring = true))
        tag("forms-pl-gen").assert(hasContentDescription("м. р., ср. р., ж. р.: нових"))
        tag("forms-pl-dat-ins-loc").assert(hasText("новим", substring = true))
        compose.onAllNodesWithTag("forms-sg-voc").assertCountEquals(0)
    }

    @Test
    fun anAdjectiveAgreesAndShowsItsComparisonAndAdverbWithTheirTopics() {
        forms("нов")
        tag("forms-agree-sg").assert(hasText("нови град · ново село · нова кућа"))
        tag("forms-comp").assert(hasText("новији — најновији"))
        tag("forms-adverb").assert(hasText("ново — новије — најновије"))
        tag("forms-topic-adjectives")
        tag("forms-topic-comparison")
        compose.onAllNodesWithText("§ ", substring = true)[1].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag("forms-comp").assertCountEquals(0)
    }

    @Test
    fun aPossessiveAdjectiveHasNoLongFormNorComparison() {
        forms("мамин")
        compose.onAllNodesWithTag("forms-long").assertCountEquals(0)
        compose.onAllNodesWithTag("forms-comp").assertCountEquals(0)
        compose.onAllNodesWithTag("forms-topic-comparison").assertCountEquals(0)
    }

    @Test
    fun anAdjectiveWithoutATableKeepsItsTopicLinks() {
        card("кул")
        compose.onAllNodesWithTag("forms-link").assertCountEquals(0)
        assertTrue(compose.onAllNodesWithText("§ ", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aVerbKeepsItsAspectAndShowsItsPersonsTensesAndMoods() {
        card("радити")
        compose.onNodeWithText("спряжение ›").assertIsDisplayed()
        compose.onNodeWithTag("forms-link").performClick()
        compose.waitForIdle()
        tag("forms-present-0").assert(hasText("ја")).assert(hasText("радим")).assert(hasText("ми")).assert(hasText("радимо"))
        tag("forms-perfect-0").assert(hasText("ја")).assert(hasText("сам радио / радила"))
        tag("forms-future-note").assert(hasText("ја ћу радити = радићу"))
        tag("forms-imperative-note").assert(hasText("не ради, немој радити"))
        // The three persons of the imperative told by their pronouns in brackets.
        tag("forms-imperative-0").assert(hasText("(ти)")).assert(hasText("ради"))
        tag("forms-imperative-2").assert(hasText("(ви)")).assert(hasText("радите"))
        tag("forms-adverb-0").assert(hasText("радећи"))
        compose.onAllNodesWithTag("forms-aorist-toggle").assertCountEquals(0)
        for (id in listOf("present", "perfect", "future", "conditional", "imperative")) tag("forms-topic-$id")
    }

    // The forms of every section start on one line, after one column of pronouns; он, она, оно
    // each have their own line and their own form of the perfect.
    @Test
    fun theFormsOfAVerbStandUnderOneAnother() {
        card("радити")
        compose.onNodeWithTag("forms-link").performClick()
        compose.waitForIdle()
        tag("forms-perfect-2").assert(hasText("он")).assert(hasText("она")).assert(hasText("оно"))
            .assert(hasText("је радио")).assert(hasText("радила", substring = true)).assert(hasText("радило", substring = true))
        fun left(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        val start = left("радим")
        for (form in listOf("радиш", "сам радио / радила", "је радио", "смо радили / радиле")) {
            assertEquals(form, start, left(form), 1f)
        }
    }

    @Test
    fun aPerfectiveVerbIsSaidAfterDaAndFoldsItsAorist() {
        forms("урадити")
        tag("forms-present-note").assert(hasText("да урадим, ако урадим"))
        compose.onAllNodesWithTag("forms-adverb").assertCountEquals(0)
        compose.onAllNodesWithTag("forms-aorist").assertCountEquals(0)
        tag("forms-aorist-toggle").performClick()
        compose.waitForIdle()
        tag("forms-aorist-0").assert(hasText("урадих", substring = true))
    }

    @Test
    fun aReflexiveVerbHasSeAfterThePronounAndAfterTheFormWithoutOne() {
        forms("смејати се")
        tag("forms-present-0").assert(hasText("ја")).assert(hasText("се смејем"))
        tag("forms-perfect-0").assert(hasText("ја")).assert(hasText("сам се смејао / смејала"))
        tag("forms-future-0").assert(hasText("смејаћу се", substring = true))
        tag("forms-future-note").assert(hasText("ја ћу се смејати = смејаћу се"))
        tag("forms-imperative-0").assert(hasText("смеј се", substring = true))
    }

    @Test
    fun bitiLinksItsTopicsFromItsTable() {
        card("бити")
        compose.onAllNodesWithText("§ ", substring = true).assertCountEquals(0)
        compose.onNodeWithTag("forms-link").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("forms-irregular").assert(hasText("неправильный глагол"))
        tag("forms-presPf-0").assert(hasText("будем", substring = true))
        tag("forms-neg-0").assert(hasText("нисам", substring = true))
        tag("forms-topic-biti")
        compose.onAllNodesWithTag("forms-topic-present").assertCountEquals(0)
    }

    @Test
    fun aVerbOnlyOfTheThirdPersonHasThosePersons() {
        forms("болети")
        compose.onAllNodesWithTag("forms-present-0").assertCountEquals(0)
        tag("forms-present-2").assert(hasText("боли", substring = true))
        compose.onAllNodesWithTag("forms-imperative").assertCountEquals(0)
    }

    @Test
    fun theTablesFollowTheLatinSetting() {
        Prefs.latinFirst = true
        try {
            forms("радити", "raditi")
            tag("forms-present-0").assert(hasText("ja")).assert(hasText("radim"))
        } finally {
            Prefs.latinFirst = false
        }
    }
}
