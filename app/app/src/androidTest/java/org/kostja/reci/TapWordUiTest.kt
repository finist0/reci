package org.kostja.reci

import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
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
import org.kostja.reci.data.OtherDecks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Speaker
import org.kostja.reci.data.t
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.WordCards
import org.kostja.reci.ui.plain
import org.kostja.reci.ui.readerRuns
import org.kostja.reci.ui.readerWatch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// A tap on a word of the language learned on a card opens the card of its base form, one of the
// user's language (a meaning, the translation of an example, a note) its card in the deck of
// that language, for a look; a speaker before each example says it, and a tap on the example
// itself says nothing. On a device or an
// emulator: ./gradlew connectedDebugAndroidTest. The lookup itself is LemmasTest's.
@RunWith(AndroidJUnit4::class)
class TapWordUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<AppActivity>? = null
    private val spoken = CopyOnWriteArrayList<String>()
    private val noReader = readerRuns
    private val noWatch = readerWatch

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Speaker.heard = { spoken += it }
    }

    @After
    fun close() {
        readerRuns = noReader
        readerWatch = noWatch
        Speaker.heard = null
        activity?.close()
    }

    private fun word(key: String) = Repo.word(key)!!

    // The card of [key] on its own screen, as a link from another card opens it.
    private fun open(key: String) {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        activity = ActivityScenario.launch(Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, "grammar:w:$key"))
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


    // Where [word] stands in [shown] as a word of its own.
    private fun at(shown: String, word: String): Int {
        val m = Regex("(?<![\\p{L}\\p{M}])" + Regex.escape(word) + "(?![\\p{L}\\p{M}])").find(shown)
        assertTrue("no «$word» in «$shown»", m != null)
        return m!!.range.first
    }

    // The words that open cards: their places and the keys of their cards.
    private fun linksOf(shown: String) = textOf(shown).fetchSemanticsNode().config.getOrElse(WordCards) { emptyList() }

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

    // The words of a phrase in its examples are its parts: each opens its own card.
    @Test
    fun theWordsOfAPhraseOpenTheirCards() {
        val key = "phr:слабо те чујем"
        open(key)
        val shown = example(word(key).examples[0].text)
        awaitLinks(shown)
        assertEquals("ти", linkAt(shown, "те")?.item)
        touch(shown, "те")
        awaitCard("ти")
    }

    // The translations of the examples and the meanings are in Russian: a word of them opens its
    // card in the Russian deck, for a look, and says nothing.
    @Test
    fun aRussianWordOfTheTranslationOfAnExampleOpensItsCardForALook() {
        open("захваљивати")
        val shown = note(word("захваљивати").examples[0].tr)
        assertTrue("the Russian deck is loaded before the tap", !ruSrHeld())
        touch(shown, "Благодарю")
        compose.waitUntil(20_000) { exists("ru → sr") && shownPlain("благодарить") }
        assertEquals("a tap on a word said something", emptyList<String>(), spoken.toList())
    }

    @Test
    fun aRussianWordOfAMeaningOpensItsCardForALook() {
        val key = "phr:слабо те чујем"
        open(key)
        touch(note(word(key).meanings[0]), "плохо")
        compose.waitUntil(20_000) { exists("ru → sr") && shownPlain("плохо") }
    }

    @Test
    fun aLongPressOnAWordWithACardSelectsItAndOpensNothing() {
        open("велики")
        val shown = example(big.examples[0].text)
        awaitLinks(shown)
        val toolbar = TextToolbar(activity!!) { compose.waitForIdle() }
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
    fun aSerbianWordOfANoteOpensItsCard() {
        open("велики")
        val shown = note(bigTip)
        awaitLinks(shown)
        assertEquals("a Russian word is a link of the deck learned", null, linkAt(shown, "форма"))
        touch(shown, "Јелен")
        awaitCard("јелен")
    }

    // The tip of велики in Russian, with Serbian words in it.
    private val bigTip get() = big.tips.first { "Јелен" in it }

    private fun exists(text: String) = compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    // A text on screen that is [word] but for its stress marks: a headword.
    private fun shownPlain(word: String) = compose.onAllNodes(SemanticsMatcher("is «$word»") { n ->
        n.config.getOrNull(SemanticsProperties.Text)?.any { bare(it.text) == word } == true
    }, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun bare(s: String) = plain(s).lowercase()

    private fun ruSrHeld() = OtherDecks.held("ru-sr") != null || OtherDecks.loading("ru-sr")

    // A tap that opens nothing: for a while after it, the card stays, nothing is offered, and the
    // deck of ru-sr, whose index found no card, is not loaded. Watched all along, not waited out.
    private fun assertNothingComes(key: String, why: String) {
        val until = SystemClock.elapsedRealtime() + 3_000
        while (SystemClock.elapsedRealtime() < until) {
            assertTrue("$why: the deck of ru-sr was loaded", !ruSrHeld())
            assertEquals("$why: cards were offered", 0, compose.onAllNodesWithTag("card-choice").fetchSemanticsNodes().size)
            assertStays(key, why)
            compose.waitForIdle()
        }
    }

    // The deck of ru-sr is loaded only on the tap and goes with the card it opened.
    @Test
    fun aRussianWordOfANoteOpensItsCardInTheRussianDeckForALook() {
        open("велики")
        val shown = note(bigTip)
        awaitLinks(shown)
        assertTrue("the Russian deck is loaded before the tap", !ruSrHeld())
        touch(shown, "форма")
        compose.waitUntil(20_000) { exists("ru → sr") && shownPlain("форма") }
        assertTrue("no answers on a card only looked at", !exists("Знаю"))
        assertTrue("no star on a card only looked at", compose.onAllNodesWithContentDescription("Избранное").fetchSemanticsNodes().isEmpty())
        assertEquals("sr-ru", Prefs.deck)
        // The card, shown before its deck is in, holds the deck once the tap has let it go.
        compose.waitUntil(20_000) { OtherDecks.held("ru-sr") != null }
        holds("the deck went from under its card", 1_500) { OtherDecks.held("ru-sr") != null }
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        awaitCard("велики")
        compose.waitUntil(10_000) { !ruSrHeld() }
    }

    @Test
    fun aRussianWordWithoutACardDoesNothingAndLoadsNoDeck() {
        open("велики")
        val shown = note(bigTip)
        awaitLinks(shown)
        touch(shown, "выделенном")
        assertNothingComes("велики", "a Russian word without a card")
    }

    // «стоит» is a form of стоить and of стоять, the headword of neither: both are offered, and the
    // one picked opens for a look.
    @Test
    fun aRussianFormOfTwoCardsOffersBothAndThePickedOneOpensForALook() {
        open("велики")
        val shown = note(bigTip)
        awaitLinks(shown)
        touch(shown, "стоит")
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("card-choice").fetchSemanticsNodes().isNotEmpty() }
        val offered = compose.onAllNodes(SemanticsMatcher("a text") { SemanticsProperties.Text in it.config } and hasAnyAncestor(hasTestTag("card-choice")), useUnmergedTree = true)
            .fetchSemanticsNodes().flatMap { n -> n.config[SemanticsProperties.Text].map { bare(it.text) } }
        assertTrue("$offered", "стоить" in offered && "стоять" in offered)
        assertStays("велики", "the choice left the card")
        compose.onNode(SemanticsMatcher("is «стоять»") { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { bare(it.text) == "стоять" } == true } and hasAnyAncestor(hasTestTag("card-choice")), useUnmergedTree = true).performClick()
        compose.waitUntil(20_000) { exists("ru → sr") && shownPlain("стоять") }
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        awaitCard("велики")
        compose.waitUntil(10_000) { !ruSrHeld() }
    }

    // Two words tapped one right after the other: the last tap decides. «форма» has one card,
    // which would open, and «стоит» two, which are offered. The clock stands still from the first
    // finger up to the second, so the cards of the first word are still being looked up then.
    @Test
    fun ofTwoQuickTapsOnTwoWordsTheLastOneDecides() {
        open("велики")
        val shown = note(bigTip)
        awaitLinks(shown)
        val first = middle(shown, "форма")
        val last = middle(shown, "стоит")
        textOf(shown).performTouchInput {
            down(first)
            up()
            down(last)
            up()
        }
        val offered = { compose.onAllNodesWithTag("card-choice").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(20_000) { offered() }
        holds("the card of the first word opened", 1_500) {
            compose.waitForIdle()
            offered() && shownOn("велики") && !exists("ru → sr")
        }
    }

    // «уже» is a card of ru-sr and a form of узкий: the card of the headword opens, nothing is
    // offered.
    @Test
    fun aRussianHeadwordOpensItsCardNotTheCardsItIsAFormOf() {
        open("велики")
        val shown = note(bigTip)
        awaitLinks(shown)
        touch(shown, "уже")
        compose.waitUntil(20_000) { exists("ru → sr") && shownPlain("уже") }
        compose.onAllNodesWithTag("card-choice").assertCountEquals(0)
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

    private fun actionsOf(shown: String) = textOf(shown).fetchSemanticsNode().config.getOrElse(SemanticsActions.CustomActions) { emptyList() }

    // The action that opens the card of the word, whose label may have its stress mark.
    private fun actionFor(shown: String, word: String) = actionsOf(shown).firstOrNull { bare(it.label) == bare(t("Открыть карточку: %s", word)) }

    private fun act(shown: String, word: String) {
        compose.waitUntil(20_000) { actionFor(shown, word) != null }
        val open = actionFor(shown, word)!!
        InstrumentationRegistry.getInstrumentation().runOnMainSync { open.action() }
    }

    // A word of the user's language has an action too, where it has a card; no deck is loaded for it.
    @Test
    fun aScreenReaderOpensTheCardsOfRussianWordsByActions() {
        readerRuns = { true }
        open("велики")
        val shown = note(bigTip)
        compose.waitUntil(20_000) { actionFor(shown, "форма") != null }
        assertEquals("an action for a word without a card", null, actionFor(shown, "выделенном"))
        assertTrue("the Russian deck is loaded before the action", !ruSrHeld())
        act(shown, "форма")
        compose.waitUntil(20_000) { exists("ru → sr") && shownPlain("форма") }
    }

    // A form of two cards offers both, as a tap on it does.
    @Test
    fun theActionOfARussianFormOfTwoCardsOffersBoth() {
        readerRuns = { true }
        open("велики")
        act(note(bigTip), "стоит")
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("card-choice").fetchSemanticsNodes().isNotEmpty() }
    }

    // The cards the words of a card open have their actions before its deck is in, as the tap works.
    @Test
    fun aScreenReaderHasTheActionsBeforeTheDeckIsIn() {
        readerRuns = { true }
        val gate = CountDownLatch(1)
        OtherDecks.io.execute { gate.await() }
        try {
            lookAtDirt()
            act(shownStarting("Машина"), "машина")
            compose.waitUntil(20_000) { exists("ru → sr") && shownPlain("машина") }
            assertTrue("the deck of ru-sr came in", OtherDecks.held("ru-sr") == null)
        } finally {
            gate.countDown()
        }
    }

    // Switched on over an open card, a reader is noticed at once, not on the next card.
    @Test
    fun aScreenReaderSwitchedOnOverACardHasItsActions() {
        val changed = CopyOnWriteArrayList<() -> Unit>()
        readerRuns = { false }
        readerWatch = { _, f -> changed += f; { changed -= f } }
        val gate = CountDownLatch(1)
        OtherDecks.io.execute { gate.await() }
        try {
            lookAtDirt()
            val shown = shownStarting("Машина")
            awaitLinks(shown)
            assertEquals("a name read with no reader on", null, actionFor(shown, "машина"))
            readerRuns = { true }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { changed.forEach { it() } }
            compose.waitUntil(20_000) { actionFor(shown, "машина") != null }
        } finally {
            gate.countDown()
        }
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

    // --- The translation of a word under «Ещё по теме»: its words are those of a note ---

    // The translation of a related word as its row shows it, after the dash.
    private fun gloss(tr: String) = "  —  " + Prefs.native(tr)

    // The word of a related row: the button that opens its card.
    private fun relatedWord(card: String, word: String): SemanticsNodeInteraction {
        val r = word(card).related.first { it.word == word }
        return compose.onNode(hasText(Prefs.linked(r.word, r.acc), substring = true) and hasClickAction()).performScrollTo()
    }

    private fun switchTo(deck: String) {
        val switched = CountDownLatch(1)
        Repo.switchDeck(deck) { switched.countDown() }
        assertTrue("deck did not switch", switched.await(60, TimeUnit.SECONDS))
    }

    // прљав: «прља́вштина › — грязь». «грязь» opens the Russian card for a look, not the Serbian
    // прљавштина, and back is прљав; the Serbian word still opens its own card.
    @Test
    fun theTranslationOfARelatedWordOpensItsCardInTheRussianDeck() {
        open("прљав")
        assertTrue("the Russian deck is loaded before the tap", !ruSrHeld())
        touch(gloss("грязь"), "грязь")
        compose.waitUntil(20_000) { exists("ru → sr") && shownPlain("грязь") }
        assertTrue("no answers on a card only looked at", !exists("Знаю"))
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        awaitCard("прљав")
        compose.waitUntil(10_000) { !ruSrHeld() }
        relatedWord("прљав", "прљавштина").performClick()
        awaitCard("прљавштина")
        assertTrue("the word opened a card of ru-sr", !exists("ru → sr"))
        assertEquals("a tap said something", emptyList<String>(), spoken.toList())
    }

    // «испачкать» of упрљати has no card of ru-sr, and упрљати none of sr-ru: a tap on the
    // translation neither opens nor says anything, nor does one on the dash before it.
    @Test
    fun aWordOfATranslationWithoutACardDoesNothing() {
        open("прљав")
        val shown = gloss("испачкать")
        touch(shown, "испачкать")
        assertNothingComes("прљав", "a Russian word without a card")
        assertEquals("the tap went to the word of the row", emptyList<String>(), spoken.toList())
        touch(shown, "—")
        settle()
        assertStays("прљав", "a tap on the dash left the card")
        assertEquals("a tap on the dash said the word", emptyList<String>(), spoken.toList())
    }

    // The mirror: on грязный of ru-sr the translation «блато, прљавштина» is Serbian, and each of
    // its words opens its card of sr-ru for a look.
    @Test
    fun onARussianCardEachSerbianWordOfATranslationOpensItsSerbianCard() {
        switchTo("ru-sr")
        open("грязный")
        val shown = gloss(word("грязный").related.first { it.word == "грязь" }.tr)
        touch(shown, Prefs.native("прљавштина"))
        compose.waitUntil(20_000) { exists("sr → ru") && shownPlain("прљавштина") }
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        awaitCard("грязный")
        touch(shown, Prefs.native("блато"))
        compose.waitUntil(20_000) { exists("sr → ru") && shownPlain("блато") }
    }

    @Test
    fun anEnglishTranslationOfARelatedWordOpensNothing() {
        switchTo("sr-en")
        open("прљав")
        touch(gloss("dirt"), "dirt")
        settle()
        assertStays("прљав", "an English word left the card")
        assertTrue("a deck of the user's language was loaded", OtherDecks.held("ru-sr") == null && OtherDecks.held("ru-en") == null)
        assertEquals(emptyList<String>(), spoken.toList())
    }

    // The text on screen that starts with [start], as drawn.
    private fun shownStarting(start: String): String {
        val m = SemanticsMatcher("starts with «$start»") { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith(start) } == true }
        compose.waitUntil(20_000) { compose.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        return compose.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes()[0].config[SemanticsProperties.Text].first { it.text.startsWith(start) }.text
    }

    private fun back() = activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    // The Russian card «грязь», only looked at, opened from прљав.
    private fun lookAtDirt() {
        open("прљав")
        touch(gloss("грязь"), "грязь")
        compose.waitUntil(20_000) { exists("ru → sr") && shownPlain("грязь") }
    }

    // On a card only looked at, a Russian word opens its card of ru-sr, for a look too, and a
    // Serbian word its card of sr-ru, the deck learned, with its answers: on «грязь» «Машина» of
    // an example and «прљав» of the translation of a related word.
    @Test
    fun onACardOnlyLookedAtEachWordOpensItsCardInTheDeckOfItsLanguage() {
        lookAtDirt()
        val shown = shownStarting("Машина")
        awaitLinks(shown)
        touch(shown, "Машина")
        compose.waitUntil(20_000) { exists("ru → sr") && shownPlain("машина") }
        assertTrue("answers on a card only looked at", !exists("Знаю"))
        back()
        compose.waitUntil(10_000) { shownPlain("грязь") }
        touch(gloss("прљав"), "прљав")
        awaitCard("прљав")
        assertTrue("the card of the deck learned opened for a look; the screen shows: ${screen()}", !exists("ru → sr") && exists("Знаю"))
        assertEquals(emptyList<String>(), spoken.toList())
        back()
        compose.waitUntil(10_000) { shownPlain("грязь") }
        back()
        awaitCard("прљав")
        compose.waitUntil(10_000) { !ruSrHeld() }
    }

    // «стоит» on «грязь» is a form of стоить and of стоять of ru-sr: both are offered, and the one
    // picked opens for a look.
    @Test
    fun onACardOnlyLookedAtAWordOfTwoCardsOffersThoseOfItsDeck() {
        lookAtDirt()
        pickStandOnDirt()
    }

    // The same before the deck of ru-sr is in, «грязь» read alone with the cards its rows name:
    // the cards offered are read alone too. Before, the menu offered only those it had, here
    // none. The cards of ru-sr come only when the test lets them, after it.
    @Test
    fun onACardOnlyLookedAtBeforeItsDeckIsInAWordOfTwoCardsOffersThemAll() {
        val gate = CountDownLatch(1)
        OtherDecks.io.execute { gate.await() }
        try {
            lookAtDirt()
            pickStandOnDirt()
            assertTrue("the deck of ru-sr came in", OtherDecks.held("ru-sr") == null)
        } finally {
            gate.countDown()
        }
    }

    // The deck of ru-sr comes in while a finger is on a word of «грязь» read alone: the tap still
    // opens the card of the word. Before, the words had no cards for the moment the whole deck
    // took their place, and the tap was lost.
    @Test
    fun aTapOnAWordAsTheDeckOfItsCardComesInOpensItsCard() {
        val gate = CountDownLatch(1)
        OtherDecks.io.execute { gate.await() }
        try {
            lookAtDirt()
            // The cards its rows name come after the card, and redraw it too.
            compose.waitUntil(20_000) { linked("чистота") }
            val shown = shownStarting("Машина")
            awaitLinks(shown)
            val at = middle(shown, "Машина")
            assertTrue("the deck of ru-sr came in before the touch", OtherDecks.held("ru-sr") == null)
            textOf(shown).performTouchInput { down(at) }
            gate.countDown()
            // The clock of Compose stands still meanwhile: the touch must not become a long press.
            val end = SystemClock.elapsedRealtime() + 20_000
            while (OtherDecks.held("ru-sr") == null) {
                assertTrue("the deck of ru-sr did not come in", SystemClock.elapsedRealtime() < end)
                SystemClock.sleep(50)
            }
            compose.mainClock.advanceTimeBy(100)
            textOf(shown).performTouchInput { up() }
            compose.waitUntil(20_000) { exists("ru → sr") && shownPlain("машина") }
        } finally {
            gate.countDown()
        }
    }

    // On «грязь» looked at, «стоит» of its example offers стоить and стоять, both as soon as the
    // menu is up, and стоять picked opens for a look.
    private fun pickStandOnDirt() {
        val shown = shownStarting("Машина")
        awaitLinks(shown)
        touch(shown, "стоит")
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("card-choice").fetchSemanticsNodes().isNotEmpty() }
        val offered = compose.onAllNodes(SemanticsMatcher("a text") { SemanticsProperties.Text in it.config } and hasAnyAncestor(hasTestTag("card-choice")), useUnmergedTree = true)
            .fetchSemanticsNodes().flatMap { n -> n.config[SemanticsProperties.Text].map { bare(it.text) } }
        assertTrue("$offered", "стоить" in offered && "стоять" in offered)
        compose.onNode(SemanticsMatcher("is «стоять»") { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { bare(it.text) == "стоять" } == true } and hasAnyAncestor(hasTestTag("card-choice")), useUnmergedTree = true).performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("card-choice").fetchSemanticsNodes().isEmpty() && exists("ru → sr") && shownPlain("стоять") }
    }

    // The word of a row of a card shown as a link: «чистота́ ›».
    private fun linkedRow(word: String) = compose.onAllNodes(SemanticsMatcher("links «$word»") { n ->
        n.config.getOrNull(SemanticsProperties.Text)?.any { bare(it.text) == "$word ›" } == true
    }, useUnmergedTree = true)

    private fun linked(word: String) = linkedRow(word).fetchSemanticsNodes().isNotEmpty()

    // A card of ru-sr a tap opens before its deck is in, read alone, links its rows at once: on
    // грязь the antonym чистота and the related грязный, and грязный opens its card, read alone
    // too, whose rows link as well. Before, they read as words to say aloud until the deck came.
    // The cards of ru-sr come only when the test lets them, after it.
    @Test
    fun theRowsOfACardOpenedBeforeItsDeckIsInLinkAtOnce() {
        val gate = CountDownLatch(1)
        OtherDecks.io.execute { gate.await() }
        try {
            open("прљав")
            touch(gloss("грязь"), "грязь")
            compose.waitUntil(20_000) { exists("ru → sr") && shownPlain("грязь") }
            for (w in listOf("чистота", "грязный")) compose.waitUntil(20_000) { linked(w) }
            assertTrue("the deck of ru-sr came in", OtherDecks.held("ru-sr") == null)
            linkedRow("грязный")[0].performScrollTo().performTouchInput { click() }
            compose.waitUntil(20_000) { shownPlain("грязный") }
            for (w in listOf("грязь", "чистый")) compose.waitUntil(20_000) { linked(w) }
            assertTrue("the deck of ru-sr came in", OtherDecks.held("ru-sr") == null)
            assertEquals("a tap said something", emptyList<String>(), spoken.toList())
        } finally {
            gate.countDown()
        }
    }
}
