package org.kostja.reci

import android.content.Context
import android.content.Intent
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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Speaker
import org.kostja.reci.ui.AppActivity
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The reference of a deck on screen; the rules are in GrammarTextTest, GrammarLinksTest, GrammarDeckTest.
@RunWith(AndroidJUnit4::class)
class GrammarUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private var activity: ActivityScenario<AppActivity>? = null

    private fun clearPatches() {
        ctx.getSharedPreferences("dict", Context.MODE_PRIVATE).edit().clear().commit()
        File(ctx.filesDir, "dict").deleteRecursively()
    }

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        clearPatches()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        Decks.allOverride = Decks.all.map { if (it.id == "ru-sr") it.copy(grammar = "") else it }
    }

    @After
    fun close() {
        activity?.close()
        DictUpdate.get = { null }
        switchTo("sr-ru")
        Decks.allOverride = null
        clearPatches()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            Repo.swap(Repo.builtIn())
            Grammar.swap(Grammar.parseAll(null))
        }
    }

    private fun switchTo(id: String) {
        if (Prefs.deck == id) return
        val switched = CountDownLatch(1)
        Repo.switchDeck(id) { switched.countDown() }
        assertTrue("deck did not switch", switched.await(60, TimeUnit.SECONDS))
    }

    private fun launch(route: String? = null) {
        val intent = Intent(ctx, AppActivity::class.java)
        if (route != null) intent.putExtra(AppActivity.EXTRA_ROUTE, route)
        activity = ActivityScenario.launch(intent)
        compose.waitForIdle()
    }

    // The tabs of the cards (comparisons, notes, phrases) have a search field; the grammar has none.
    private fun onTheGrammarTab() {
        compose.onNodeWithText("Грамматика").assertIsDisplayed()
        compose.onAllNodesWithText(SEARCH).assertCountEquals(0)
    }

    private fun onTheComparisons() {
        compose.onAllNodesWithText("Грамматика").assertCountEquals(0)
        compose.onNodeWithText("Похожие", substring = true).assertIsDisplayed()
        compose.onNodeWithText(SEARCH).assertIsDisplayed()
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    // A patch of ru-sr that brings it a reference of one topic.
    private fun publishRussianReference() {
        val base = DictUpdate.baseId(Decks.all.first { it.id == "ru-sr" })
        val topic = JSONObject().put("id", "aspect").put("group", "Глаголи").put("title", "Вид глагола {чита́ть}")
            .put("blocks", JSONArray()
                .put(JSONObject().put("type", "p").put("text", "Пар {чита́ть} — {прочита́ть}."))
                .put(JSONObject().put("type", "ex").put("ru", "Я [чита́ю].").put("sr", "Ја читам.")))
        val patch = JSONObject().put("format", 1).put("base", base).put("words", JSONArray()).put("removed", JSONArray())
            .put("grammar", JSONArray().put(topic)).toString().toByteArray()
        val manifest = JSONObject().put("format", 1).put("patches", JSONObject().put(base, JSONObject()
            .put("file", "patch-$base.json").put("sha256", sha(patch)))).toString().toByteArray()
        DictUpdate.get = { url -> mapOf("manifest.json" to manifest, "patch-$base.json" to patch)[url.substringAfterLast('/')] }
    }

    @Test
    fun theFirstDeckOpensOnItsGrammar() {
        launch()
        compose.awaitCard()
        compose.onNodeWithContentDescription("Грамматика").performClick()
        compose.waitUntil(10_000) { Grammar.topics.isNotEmpty() }
        onTheGrammarTab()
        compose.onNodeWithText("Падежи: обзор").performScrollTo().performClick()
        compose.onNodeWithText("Падежи: обзор").assertIsDisplayed()
    }

    @Test
    fun aDeckWithoutAReferenceOpensOnTheComparisons() {
        switchTo("ru-sr")
        launch()
        compose.awaitCard()
        compose.onNodeWithContentDescription("Грамматика").performClick()
        compose.waitForIdle()
        onTheComparisons()
    }

    @Test
    fun aReferenceArrivingByPatchShowsItsTabAndItsTextInTheDecksLanguages() {
        Prefs.latinFirst = true
        publishRussianReference()
        // The switch looks for the patch of the new deck.
        switchTo("ru-sr")
        compose.waitUntil(30_000) { Grammar.available() && Grammar.topic("aspect") != null }
        launch()
        compose.awaitCard()
        compose.onNodeWithContentDescription("Грамматика").performClick()
        compose.waitForIdle()
        onTheGrammarTab()
        // The deck's own language in Latin, the language learned as it is, with its stress.
        compose.onNodeWithText("GLAGOLI").assertIsDisplayed()
        compose.onNodeWithText("Vid glagola чита́ть").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Par чита́ть — прочита́ть.").assertIsDisplayed()
        compose.onNodeWithText("Я чита́ю.").assertIsDisplayed()
        compose.onNodeWithText("Ja čitam.").assertIsDisplayed()
    }

    @Test
    fun aTopicFoundByTheSearchShowsItsTitleAndGroupInLatinLetters() {
        Prefs.latinFirst = true
        publishRussianReference()
        switchTo("ru-sr")
        compose.waitUntil(30_000) { Grammar.topic("aspect") != null }
        launch()
        compose.awaitCard()
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput("vid glagola")
        val row = hasText("Vid glagola чита́ть") and hasText("Glagoli")
        compose.waitUntil(10_000) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(row).assertIsDisplayed()
    }

    @Test
    fun aVerbOfADeckWithAReferenceLinksItsAspect() {
        publishRussianReference()
        switchTo("ru-sr")
        compose.waitUntil(30_000) { Grammar.topic("aspect") != null }
        launch()
        compose.awaitCard()
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput("знать")
        compose.onAllNodes(hasText("знать") and !hasSetTextAction())[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("§ Вид глагола чита́ть").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Пар чита́ть — прочита́ть.").assertIsDisplayed()
    }

    @Test
    fun aRouteToATopicTheReferenceLacksOpensTheIndex() {
        launch("grammar:no-such-topic")
        compose.waitUntil(10_000) { Grammar.topics.isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("Справочник").assertIsDisplayed()
        onTheGrammarTab()
    }

    @Test
    fun aRouteToATopicInADeckWithoutAReferenceOpensTheIndex() {
        switchTo("ru-sr")
        launch("grammar:cases")
        compose.waitForIdle()
        compose.onNodeWithText("Справочник").assertIsDisplayed()
        onTheComparisons()
    }

    @Test
    fun aRouteToATopicTheReferenceHasOpensIt() {
        launch("grammar:cases")
        compose.waitUntil(10_000) { Grammar.topics.isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText(Grammar.shownTitle(Grammar.topic("cases")!!)).assertIsDisplayed()
        compose.onAllNodesWithText("Справочник").assertCountEquals(0)
    }

    // As on a card, a speaker before each example of a topic says it in the language learned,
    // without its marks; the iPhone and the web say an example by a tap on it.
    @Test
    fun aSpeakerBeforeEachExampleOfATopicSaysIt() {
        val spoken = mutableListOf<String>()
        Speaker.heard = { spoken += it }
        try {
            launch("grammar:cases")
            compose.waitUntil(10_000) { Grammar.topics.isNotEmpty() }
            compose.waitForIdle()
            val topic = Grammar.topic("cases")!!
            val examples = topic.blocks.filter { it.type == "ex" }
            assertTrue("the topic has examples", examples.size >= 2)
            val speakers = compose.onAllNodesWithTag("example-speaker")
            speakers.assertCountEquals(examples.size)
            for (i in examples.indices) {
                speakers[i].assert(hasContentDescription("Произнести пример")).performScrollTo().performClick()
                compose.waitForIdle()
                val said = Grammar.say(examples[i], "sr")
                assertTrue("the example has no marks: $said", said.none { it == '[' || it == ']' || it == '\u0301' })
                assertEquals(said, spoken.last())
            }
            assertEquals(examples.size, spoken.size)
        } finally {
            Speaker.heard = null
        }
    }

    companion object {
        private const val SEARCH = "найти по слову или названию"
    }
}
