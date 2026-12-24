package org.kostja.reci

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Example
import org.kostja.reci.data.Lemmas
import org.kostja.reci.data.OtherDecks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Word
import org.kostja.reci.data.t
import org.kostja.reci.ui.LocalShown
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.Shown
import org.kostja.reci.ui.WordBody
import org.kostja.reci.ui.WordCards
import org.kostja.reci.ui.readerRuns
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The actions a screen reader gets on a text whose words open more cards than Compose has action
// ids for (cardActions in WordBody.kt): the text is told as TalkBack asks for it, which stopped
// the app. TapWordUiTest checks what the actions open.
@RunWith(AndroidJUnit4::class)
class ReaderActionsTest {
    @get:Rule
    val compose = createComposeRule()

    private val noReader = readerRuns

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
    }

    @After
    fun noReaderRuns() {
        readerRuns = noReader
    }

    private fun switchTo(deck: String) {
        val switched = CountDownLatch(1)
        Repo.switchDeck(deck) { switched.countDown() }
        assertTrue("deck did not switch", switched.await(60, TimeUnit.SECONDS))
    }

    private fun show(w: Word, shown: Shown = Shown()) = compose.setContent {
        ReciTheme {
            CompositionLocalProvider(LocalShown provides shown) {
                Column(Modifier.verticalScroll(rememberScrollState())) { WordBody(w, slide = false, onGrammar = {}) }
            }
        }
    }

    private fun cardsOf(n: SemanticsNode) = n.config.getOrNull(WordCards).orEmpty().flatMap { it.item.split(" ") }.distinct()

    // The text of the card whose words open more cards than it may have actions, once they do.
    private fun longText(): SemanticsNodeInteraction {
        val long = SemanticsMatcher("opens more than 31 cards") { cardsOf(it).size > 31 }
        compose.waitUntil(20_000) { compose.onAllNodes(long, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNode(long, useUnmergedTree = true)
    }

    // The actions of the text a screen reader is told of. Asked for more than Compose can, it throws.
    private fun told(text: SemanticsNodeInteraction): List<String> {
        val n = text.performScrollTo().fetchSemanticsNode()
        val view = (n.root as ViewRootForTest).view
        var labels = emptyList<String>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val info = view.accessibilityNodeProvider.createAccessibilityNodeInfo(n.id)
            labels = info?.actionList.orEmpty().mapNotNull { it.label?.toString() }
        }
        val given = n.config[SemanticsActions.CustomActions].map { it.label }
        return given.filter { it in labels }
    }

    private val article get() = Repo.word("note:kuriri-dostava")!!

    @Test
    fun anArticleOfManyCardsHasTheActionsOfTheFirstOnes() {
        switchTo("sr-en")
        show(article)
        val text = longText()
        val first = cardsOf(text.fetchSemanticsNode()).take(31).map { t("Открыть карточку: %s", Prefs.headword(Repo.word(it)!!)) }
        assertEquals(first, told(text))
    }

    // An article of few Serbian words and many Russian ones: the cards of its own deck go first, and
    // the Russian words have the rest.
    @Test
    fun theCardsOfTheDeckComeBeforeTheWordsOfTheUsersLanguage() {
        readerRuns = { true }
        show(Repo.word("note:srpska-skola-obicaji")!!)
        val full = SemanticsMatcher("has 31 actions") { it.config.getOrNull(SemanticsActions.CustomActions).orEmpty().size == 31 }
        compose.waitUntil(20_000) { compose.onAllNodes(full, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val text = compose.onNode(full, useUnmergedTree = true)
        val own = cardsOf(text.fetchSemanticsNode()).map { t("Открыть карточку: %s", Prefs.headword(Repo.word(it)!!)) }
        assertTrue("no Serbian word opens a card", own.isNotEmpty())
        assertEquals(own, told(text).take(own.size))
    }

    // The same text as an example of an imported card, in a deck with a card for each of its words.
    @Test
    fun anImportedTextOfManyCardsHasTheActionsOfTheFirstOnes() {
        switchTo("sr-en")
        val d = Decks.current
        val base = Repo.word("кућа")!!.copy(importedLearned = d.target, importedTranslation = d.native, importedFamily = "F", examples = emptyList())
        val words = Lemmas.pieces(article.note, false, d.target, d.native).filter { it.learned }.map { it.text.lowercase() }.distinct()
        val cards = words.map { base.copy(key = "F:$it", cyr = it) }
        val own = base.copy(key = "F:own", cyr = "own", examples = listOf(Example(article.note.replace("{", "").replace("}", ""), "")))
        show(own, Shown(d, OtherDecks.Held(d, cards + own)))
        val text = longText()
        val first = cardsOf(text.fetchSemanticsNode()).take(31).map { t("Открыть карточку: %s", it.removePrefix("F:")) }
        assertEquals(first, told(text))
    }
}
