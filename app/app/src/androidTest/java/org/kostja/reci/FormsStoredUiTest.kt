package org.kostja.reci

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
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
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.AppActivity
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The stored tables of pronouns, numerals and Russian words on a device or emulator:
// ./gradlew connectedDebugAndroidTest. The rows themselves are checked by FormsStoredTest; these
// check the way to them, what is shown and where it leads (web/tests/ui/forms-stored.test.mjs).
@RunWith(AndroidJUnit4::class)
class FormsStoredUiTest {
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
    fun aPersonalPronounLeadsToItsCasesInsteadOfTheTopicLinks() {
        card("ја")
        compose.onNodeWithText("склонение ›").assertIsDisplayed()
        compose.onAllNodesWithText("§ ", substring = true).assertCountEquals(0)
        compose.onNodeWithTag("forms-link").performClick()
        compose.waitForIdle()
        tag("forms-stored-cases-gen").assert(hasText("мене / ме", substring = true)).assert(hasContentDescription("родительный", substring = true))
        tag("forms-stored-cases-ins").assert(hasText("мном", substring = true)).assert(hasText("мноме", substring = true).not())
        compose.onAllNodesWithTag("forms-stored-cases-voc").assertCountEquals(0)
        tag("forms-stored-note").assert(hasText("без мене, према њему", substring = true))
        tag("forms-topic-pronouns")
        tag("forms-topic-clitics")
    }

    @Test
    fun aPossessivePronounShowsItsGendersAndTheAccusativeOfALivingBeing() {
        forms("мој")
        // Before any scrolling: the table opens at its top.
        compose.onNodeWithText("Единственное число", ignoreCase = true).assertIsDisplayed()
        tag("forms-stored-sg-gen").assert(hasContentDescription("м. р., ср. р.: мог / мога / мојег / мојега", substring = true))
        tag("forms-stored-sg-acc").assert(hasText("мој (град)", substring = true)).assert(hasText("(брата)", substring = true))
        compose.onAllNodesWithTag("forms-stored-sg-voc").assertCountEquals(0)
        tag("forms-stored-pl-gen").assert(hasContentDescription("м. р., ср. р., ж. р.: мојих", substring = true))
    }

    @Test
    fun obaShowsOnlyItsPluralWithoutATitle() {
        forms("оба")
        tag("forms-stored-pl-gen").assert(hasContentDescription("м. р., ср. р.: обају", substring = true))
        compose.onAllNodesWithText("Множественное число", ignoreCase = true).assertCountEquals(0)
        tag("forms-stored-note").assert(hasText("са оба брата", substring = true))
    }

    @Test
    fun anOrdinalNumeralHasTheTableOfAnAdjective() {
        forms("трећи")
        tag("forms-agree-sg").assert(hasText("трећи град", substring = true))
    }

    @Test
    fun aNumeralWithoutFormsHasNoWayToATable() {
        card("неколико")
        compose.onAllNodesWithTag("forms-link").assertCountEquals(0)
    }

    // Learns the deck for the length of the block.
    private fun learning(id: String, block: () -> Unit) {
        switchTo(id)
        try {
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

    private fun awaitTable() = compose.waitUntil(30_000) { compose.onAllNodesWithTag("forms-wait").fetchSemanticsNodes().isEmpty() }

    // Learns ru-sr on the card of дом with the tables of the Russian words held back; the block
    // gets what lets them in, which returns once they are there.
    private fun held(block: (release: () -> Unit) -> Unit) {
        val gate = CountDownLatch(1)
        Forms.dropTables()
        Forms.readTables = { gate.await(); Forms.tablesAsset() }
        try {
            learning("ru-sr") {
                card("дом")
                block {
                    gate.countDown()
                    // The clock stands meanwhile: on a slow device the press would grow long, which
                    // selects the text under it and is no click.
                    compose.mainClock.autoAdvance = false
                    compose.waitUntil(30_000) { Forms.storedOf(Repo.word("дом")!!) != null }
                    compose.mainClock.autoAdvance = true
                    compose.waitForIdle()
                }
            }
        } finally {
            gate.countDown()
            Forms.readTables = Forms::tablesAsset
        }
    }

    // Where the parts of the card stand, from its top to the lines under the grammar.
    private fun places() = listOf("headword", "word-speaker", "word-grammar", "forms-link").map { compose.onNodeWithTag(it).getUnclippedBoundsInRoot() }

    @Test
    fun theTablesComeInUnderAFingerOnTheCardAndThePressCounts() = held { release ->
        compose.onNodeWithTag("forms-link").performTouchInput { down(center) }
        val before = places()
        release()
        assertEquals(before, places())
        compose.onNodeWithTag("forms-link").performTouchInput { up() }
        compose.waitForIdle()
        tag("forms-stored-cases-gen").assert(hasText("до\u0301ма", substring = true))
    }

    @Test
    fun aTableOpenedBeforeTheTablesAreInSaysSoAndComesInItsPlace() = held { release ->
        compose.onNodeWithTag("forms-link").performClick()
        compose.onNodeWithTag("forms-wait").assert(hasText("Таблица загружается…"))
        compose.onNodeWithContentDescription("Назад").performTouchInput { down(center) }
        release()
        compose.onAllNodesWithTag("forms-wait").assertCountEquals(0)
        tag("forms-stored-cases-gen").assert(hasText("до\u0301ма", substring = true))
        compose.onNodeWithContentDescription("Назад").performTouchInput { up() }
        compose.waitForIdle()
        compose.onNodeWithTag("forms-link").assertIsDisplayed()
    }

    @Test
    fun aTableThatDoesNotLoadSaysSoAndLoadsWhenOpenedAgain() {
        Forms.dropTables()
        Forms.readTables = { throw IOException() }
        try {
            learning("ru-sr") {
                forms("дом")
                val failed = hasTestTag("forms-wait") and hasText("Не удалось загрузить таблицу", substring = true)
                compose.waitUntil(30_000) { compose.onAllNodes(failed).fetchSemanticsNodes().isNotEmpty() }
                Forms.readTables = Forms::tablesAsset
                compose.onNodeWithContentDescription("Назад").performClick()
                compose.onNodeWithTag("forms-link").performClick()
                awaitTable()
                tag("forms-stored-cases-gen").assert(hasText("до\u0301ма", substring = true))
            }
        } finally {
            Forms.readTables = Forms::tablesAsset
            Forms.loadTables()
        }
    }

    @Test
    fun aRussianNounShowsBothNumbersWithTheirStress() = learning("ru-sr") {
        forms("дом")
        awaitTable()
        tag("forms-stored-cases-gen").assert(hasText("до\u0301ма", substring = true))
            .assert(hasContentDescription("мн. ч.: домо\u0301в", substring = true))
        tag("forms-stored-cases-prep").assert(hasContentDescription("предложный", substring = true))
    }

    @Test
    fun aRussianVerbShowsItsPersonsAndItsFuture() = learning("ru-sr") {
        forms("читать")
        awaitTable()
        tag("forms-stored-pres-он / она / оно").assert(hasText("чита\u0301ет", substring = true))
        tag("forms-stored-fut-я").assert(hasText("бу\u0301ду чита\u0301ть", substring = true))
        tag("forms-stored-ger-").assert(hasText("чита\u0301я", substring = true))
    }

    @Test
    fun aRussianWordNotDeclinedHasNoWayToATable() = learning("ru-sr") {
        card("кофе")
        compose.onAllNodesWithTag("forms-link").assertCountEquals(0)
    }

    @Test
    fun theStoredTablesFollowTheLatinSetting() {
        Prefs.latinFirst = true
        try {
            forms("ја", "ja")
            tag("forms-stored-cases-gen").assert(hasText("mene / me", substring = true))
        } finally {
            Prefs.latinFirst = false
        }
    }
}
