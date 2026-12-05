package org.kostja.reci

import android.content.Intent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Speaker
import org.kostja.reci.data.t
import org.kostja.reci.ui.MainActivity
import org.kostja.reci.ui.WORD_CARDS
import org.kostja.reci.ui.plain
import java.util.concurrent.CopyOnWriteArrayList

// A tap on a word of the language learned on a card opens the card of its base form; a speaker
// before each example says it, and a tap on the example itself says nothing. On a device or an
// emulator: ./gradlew connectedDebugAndroidTest. The lookup itself is LemmasTest's.
@RunWith(AndroidJUnit4::class)
class TapWordUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<MainActivity>? = null
    private val spoken = CopyOnWriteArrayList<String>()

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Speaker.heard = { spoken += it }
    }

    @After
    fun close() {
        Speaker.heard = null
        activity?.close()
    }

    private fun word(key: String) = Repo.word(key)!!

    // The card of [key] on its own screen, as a link from another card opens it.
    private fun open(key: String) {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        activity = ActivityScenario.launch(Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, "grammar:w:$key"))
        compose.waitForIdle()
        awaitCard(key)
    }

    // The title of a card on its screen: an article shows its own.
    private fun title(key: String): String {
        val w = word(key)
        return when (w.pos) {
            "compare" -> Prefs.native(w.meanings.firstOrNull().orEmpty()).ifBlank { Prefs.primary(w.cyr) }
            "note" -> Prefs.native(w.cyr)
            else -> Prefs.headword(w)
        }
    }

    private fun shownOn(key: String) = compose.onAllNodesWithText(title(key)).fetchSemanticsNodes().isNotEmpty()

    // The first texts on screen, to tell where a tap led.
    private fun screen() = compose.onAllNodes(SemanticsMatcher("a text") { SemanticsProperties.Text in it.config }, useUnmergedTree = true)
        .fetchSemanticsNodes().take(6).joinToString(" | ") { n -> n.config[SemanticsProperties.Text].joinToString { it.text.take(40) } }

    private fun assertStays(key: String, why: String) = assertTrue("$why; the screen shows: ${screen()}", shownOn(key))

    private fun awaitCard(key: String) = compose.waitUntil(10_000) { shownOn(key) }

    // An example as the card shows it, without the marks of its headword.
    private fun example(text: String) = Prefs.primary(Prefs.marked(text.replace("[", "").replace("]", "")))

    private fun note(text: String) = Prefs.native(Prefs.marked(text))

    // The text node that shows [shown], in the tree as drawn.
    private fun textOf(shown: String): SemanticsNodeInteraction =
        compose.onNode(SemanticsMatcher("shows «$shown»") { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == shown } == true }, useUnmergedTree = true)

    private fun annotated(shown: String): AnnotatedString = textOf(shown).fetchSemanticsNode().config[SemanticsProperties.Text].first()

    // Where [word] stands in [shown] as a word of its own.
    private fun at(shown: String, word: String): Int {
        val m = Regex("(?<![\\p{L}\\p{M}])" + Regex.escape(word) + "(?![\\p{L}\\p{M}])").find(shown)
        assertTrue("no «$word» in «$shown»", m != null)
        return m!!.range.first
    }

    // The words that open cards: their places and the keys of their cards.
    private fun linksOf(shown: String) = annotated(shown).let { it.getStringAnnotations(WORD_CARDS, 0, it.length) }

    private fun linkAt(shown: String, word: String) = at(shown, word).let { i -> linksOf(shown).firstOrNull { i >= it.start && i < it.end } }

    // The words of a card become links once they are looked up, off the main thread.
    private fun awaitLinks(shown: String) = compose.waitUntil(20_000) { runCatching { linksOf(shown).isNotEmpty() }.getOrDefault(false) }

    // The middle of [word] in the text that shows [shown], in the text's own coordinates.
    private fun middle(shown: String, word: String): Offset {
        val node = textOf(shown).performScrollTo()
        val i = at(shown, word)
        val layout = ArrayList<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layout)
        return layout[0].getBoundingBox(i + word.length / 2).center
    }

    // A finger on the middle of [word] in the text that shows [shown].
    private fun touch(shown: String, word: String, long: Boolean = false) {
        val at = middle(shown, word)
        textOf(shown).performTouchInput { if (long) longClick(at) else click(at) }
        compose.waitForIdle()
    }

    // Long enough for a card a tap would open to show.
    private fun settle() {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private val big get() = word("велики")

    @Test
    fun aTapOnAWordOfAnExampleOpensTheCardOfItsBaseForm() {
        open("велики")
        val shown = example(big.examples[0].text)
        awaitLinks(shown)
        touch(shown, "кућу")
        awaitCard("кућа")
        assertEquals("a tap on a word said something", emptyList<String>(), spoken.toList())
    }

    @Test
    fun aTapOnTheHeadwordOfTheCardOrOnAWordWithoutACardDoesNothing() {
        open("велики")
        val shown = example(big.examples[2].text)
        awaitLinks(shown)
        assertEquals("«твог» has a card", null, linkAt(shown, "твог"))
        for (w in listOf("твог", Prefs.primary(Prefs.marked("ве̏ћӣ")))) {
            touch(shown, w)
            settle()
            assertStays("велики", "a tap on «$w» left the card")
            assertEquals("a tap on «$w» said something", emptyList<String>(), spoken.toList())
        }
    }

    @Test
    fun theSpeakerBeforeEachExampleSaysIt() {
        open("велики")
        val speakers = compose.onAllNodesWithTag("example-speaker")
        speakers.assertCountEquals(big.examples.size)
        compose.onAllNodes(hasContentDescription("Произнести пример"), useUnmergedTree = true).assertCountEquals(big.examples.size)
        for ((i, e) in big.examples.withIndex()) {
            spoken.clear()
            speakers[i].performScrollTo().performClick()
            compose.waitForIdle()
            assertEquals(listOf(plain(e.text)), spoken.toList())
        }
        assertStays("велики", "a speaker left the card")
    }

    @Test
    fun aTapOnTheTranslationOfAnExampleDoesNothing() {
        open("велики")
        awaitLinks(example(big.examples[0].text))
        compose.onNode(hasText(Prefs.native(big.examples[0].tr)), useUnmergedTree = true).performScrollTo().performClick()
        settle()
        assertStays("велики", "the translation left the card")
        assertEquals(emptyList<String>(), spoken.toList())
    }

    @Test
    fun aLongPressOnAWordWithACardSelectsItAndOpensNothing() {
        open("велики")
        val shown = example(big.examples[0].text)
        awaitLinks(shown)
        val toolbar = TextToolbar(activity!!)
        val clipboard = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(android.content.ClipboardManager::class.java)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { clipboard.clearPrimaryClip() }
        toolbar.awaitFocus()
        touch(shown, "кућу", long = true)
        runCatching { toolbar.await(true, "no toolbar") }.onFailure {
            throw AssertionError("no toolbar after a long press on a link; the toolbar shows ${toolbar.items()}, the screen: ${screen()}")
        }
        toolbar.tap(toolbar.copy)
        toolbar.await(false, "the toolbar stayed after Copy", toolbar.copy)
        compose.waitUntil(5_000) { !clipboard.primaryClip?.getItemAt(0)?.text.isNullOrEmpty() }
        assertEquals("кућу", clipboard.primaryClip!!.getItemAt(0).text.toString().trim())
        settle()
        assertStays("велики", "a long press opened the card")
        assertTrue("a long press opened the card", !shownOn("кућа"))
    }

    @Test
    fun aWordWithSeveralCardsOffersThemUnderIt() {
        open("време")
        val shown = example(word("време").examples[0].text)
        awaitLinks(shown)
        touch(shown, "Немам")
        compose.onNodeWithTag("card-choice").assertExists()
        for (k in listOf("имати", "немати")) {
            compose.onNode(hasText(Prefs.headword(word(k))) and hasAnyAncestor(hasTestTag("card-choice")), useUnmergedTree = true).assertExists()
        }
        assertStays("време", "the choice left the card")
        compose.onNode(hasText(Prefs.headword(word("немати"))) and hasAnyAncestor(hasTestTag("card-choice")), useUnmergedTree = true).performClick()
        awaitCard("немати")
    }

    @Test
    fun aSerbianWordOfANoteOpensItsCardAndARussianOneNothing() {
        open("велики")
        val tip = big.tips.first { "Јелен" in it }
        val shown = note(tip)
        awaitLinks(shown)
        assertEquals("a Russian word is a link", null, linkAt(shown, "форма"))
        touch(shown, "форма")
        settle()
        assertStays("велики", "a Russian word left the card")
        touch(shown, "Јелен")
        awaitCard("јелен")
    }

    @Test
    fun inLatinLettersAWordOpensItsCard() {
        Prefs.latinFirst = true
        open("велики")
        val shown = example(big.examples[0].text)
        assertTrue("not in Latin letters: $shown", "kuću" in shown)
        awaitLinks(shown)
        touch(shown, "kuću")
        awaitCard("кућа")
    }

    // A screen reader gets an action on the text for each card its words open, the card itself
    // none, and the action opens the card.
    @Test
    fun aScreenReaderOpensTheCardsOfTheWordsByActions() {
        open("велики")
        val shown = example(big.examples[0].text)
        awaitLinks(shown)
        assertTrue("«кућу» is no link", linkAt(shown, "кућу") != null)
        assertEquals("the headword is a link", null, linkAt(shown, Prefs.primary(Prefs.marked("вѐлику"))))
        val actions = textOf(shown).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        val label = { key: String -> t("Открыть карточку: %s", Prefs.headword(word(key))) }
        assertTrue("no action for the card itself", actions.none { it.label == label("велики") })
        val open = actions.firstOrNull { it.label == label("кућа") }
        assertTrue("no action for «кућа» among ${actions.map { it.label }}", open != null)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { open!!.action() }
        awaitCard("кућа")
    }

    @Test
    fun anArticleOpensTheCardsOfTheWordsItCompares() {
        open("cmp:договор-уговор")
        val e = Repo.word("cmp:договор-уговор")!!.examples.first { "у̏гово̄р" in it.text }
        val shown = example(e.text)
        awaitLinks(shown)
        touch(shown, Prefs.primary(Prefs.marked("у̏гово̄р")))
        awaitCard("уговор")
    }

    @Test
    fun theCardOfAWordStaysWhereTheDictionaryHasNone() {
        open("велики")
        val shown = example(big.examples[0].text)
        awaitLinks(shown)
        // Every link of the card opens a card of the dictionary, never the card itself.
        for (l in linksOf(shown)) {
            for (key in l.item.split(" ")) {
                assertTrue("a link to $key, which is no card", Repo.word(key) != null)
                assertTrue("a link to the card itself", key != "велики")
            }
        }
    }
}
