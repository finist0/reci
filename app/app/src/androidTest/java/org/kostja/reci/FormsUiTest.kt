package org.kostja.reci

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.MainActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The table of forms of a noun on a device or emulator: ./gradlew connectedDebugAndroidTest.
// The forms themselves are checked by FormsTest; these check the way to them and what is shown.
@RunWith(AndroidJUnit4::class)
class FormsUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<MainActivity>

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        activity = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(10_000) { Repo.current() != null }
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

    private fun row(case: String) = compose.onNodeWithTag("forms-$case", useUnmergedTree = false)

    @Test
    fun aNounLeadsToItsOwnTableInsteadOfTheTopicLinks() {
        card("вожња")
        compose.onNodeWithText("склонение ›").assertIsDisplayed()
        compose.onAllNodesWithText("§ ", substring = true).assertCountEquals(0)
        compose.onNodeWithTag("forms-link").performClick()
        compose.waitForIdle()
        row("gen").performScrollTo().assert(hasText("без нових вожњи", substring = true))
        compose.onAllNodesWithTag("forms-voc").assertCountEquals(0)
    }

    @Test
    fun anIrregularWordSaysWhatIsSpecialAndALivingBeingHasAVocative() {
        forms("брат")
        compose.onNodeWithTag("forms-irregular").assertIsDisplayed().assert(hasText("особое склонение: мн. ч. браћа"))
        row("voc").performScrollTo().assert(hasText("нови брате", substring = true))
        row("ins").performScrollTo().assert(hasText("са новим братом", substring = true))
    }

    @Test
    fun aThingTakesNoSaInTheInstrumental() {
        forms("кућа")
        row("ins").performScrollTo().assert(hasText("новом кућом", substring = true)).assert(hasText("са ", substring = true).not())
    }

    @Test
    fun aCollectivePluralSaysSoAndHasNoCounting() {
        forms("магаре")
        compose.onNodeWithText("мн. ч. (собир.)").assertIsDisplayed()
        row("gen").assert(hasText("без нове магаради", substring = true))
        compose.onAllNodesWithText("Счёт", ignoreCase = true).assertCountEquals(0)
    }

    @Test
    fun aMasculineInAAgreesAsAFeminineInThePluralAndCountsWithDvojica() {
        forms("судија")
        row("nom").assert(hasText("нове судије", substring = true))
        compose.onNodeWithText("двојица / тројица / четворица судија").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aLifelessNounPeopleAreCalledByKeepsItsVocative() {
        forms("душа")
        row("voc").performScrollTo().assert(hasText("нова душо", substring = true))
    }

    @Test
    fun theTableFollowsTheLatinSetting() {
        Prefs.latinFirst = true
        forms("кућа", "kuća")
        row("loc").performScrollTo().assert(hasText("u novoj kući", substring = true))
        Prefs.latinFirst = false
    }

    @Test
    fun theLinksUnderTheTableOpenTheReference() {
        forms("кућа")
        compose.onAllNodesWithText("§ ", substring = true)[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag("forms-nom").assertCountEquals(0)
    }

    @Test
    fun aNounWithoutATableKeepsItsTopicLinks() {
        card("сафари")
        compose.onAllNodesWithTag("forms-link").assertCountEquals(0)
        assertTrue(compose.onAllNodesWithText("§ ", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    // A Serbian deck made up without a reference: the real ones get theirs over time.
    @Test
    fun aDeckWithoutAReferenceHasTheTableButNoTopicToLinkTo() {
        Decks.allOverride = Decks.all.map { if (it.id == "sr-en") it.copy(grammar = "") else it }
        try {
            val switched = CountDownLatch(1)
            Repo.switchDeck("sr-en") { switched.countDown() }
            assertTrue(switched.await(60, TimeUnit.SECONDS))
            compose.waitForIdle()
            forms("кућа")
            row("gen").assert(hasText("без нових кућа", substring = true))
            compose.onAllNodesWithText("§ ", substring = true).assertCountEquals(0)
        } finally {
            val back = CountDownLatch(1)
            Repo.switchDeck("sr-ru") { back.countDown() }
            assertTrue(back.await(60, TimeUnit.SECONDS))
            Decks.allOverride = null
        }
    }
}
