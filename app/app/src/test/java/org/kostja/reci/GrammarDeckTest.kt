package org.kostja.reci

import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Deck
import org.kostja.reci.data.Decks
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.Forms
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.GrammarBlock
import org.kostja.reci.data.GrammarSegment
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The reference of each deck: its tab, its links, its text and a route to a topic it lacks.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GrammarDeckTest {
    private fun waitIo() {
        val done = CountDownLatch(1)
        Repo.afterLoad { done.countDown() }
        assertTrue("dictionary did not load", done.await(60, TimeUnit.SECONDS))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun switchTo(id: String) {
        Repo.switchDeck(id)
        waitIo()
        assertEquals(id, Decks.current.id)
        Grammar.preload()
    }

    private val real get() = Decks.all

    @Before
    fun noNetwork() {
        DictUpdate.get = { null }
        waitIo()
    }

    @After
    fun back() {
        switchTo("sr-ru")
        Decks.allOverride = null
        Prefs.latinFirst = false
        Prefs.accentMode = 1
    }

    // Serbian with English translations, over its own cards, with or without a reference.
    private fun srEn(grammar: String) {
        Decks.allOverride = real.filter { it.id != "sr-en" } + Deck("sr-en", "sr", "en", "words-sr-en.json", grammar)
        switchTo("sr-en")
    }

    @Test
    fun aDeckHasAReferenceWhenItCarriesOne() {
        for (d in real) {
            switchTo(d.id)
            assertEquals(d.id, d.grammar.isNotEmpty(), Grammar.available())
            assertEquals(d.id, d.grammar.isNotEmpty(), Grammar.topics.isNotEmpty())
            if (!Grammar.available()) {
                assertTrue(d.id, Repo.words.all { Grammar.inlineLinkFor(it) == null && Grammar.linksFor(it).isEmpty() })
                assertTrue(d.id, Repo.words.all { Grammar.formsLinksFor(it).isEmpty() })
            }
        }
    }

    // ru-sr made up without a reference: the real one is to get its own.
    private fun ruSrWithout() {
        Decks.allOverride = real.map { if (it.id == "ru-sr") it.copy(grammar = "") else it }
    }

    @Test
    fun theRussianDeckNeverGetsTheSerbianReference() {
        val ruSr = real.first { it.id == "ru-sr" }
        val serbian = Grammar.parseAll(null, real.first { it.id == "sr-ru" }).map { it.title }.toSet()
        val own = Grammar.parseAll(null, ruSr)
        assertEquals(ruSr.grammar.isEmpty(), own.isEmpty())
        assertTrue(own.none { it.title in serbian })
        assertTrue(Grammar.parseAll(null, ruSr.copy(grammar = "")).isEmpty())
        ruSrWithout()
        switchTo("ru-sr")
        assertFalse(Grammar.available())
        assertTrue(Grammar.topics.isEmpty())
        assertNull(Grammar.topic("cases"))
        assertNull(Grammar.topic("stress"))
        assertNull(Grammar.inlineLinkFor(Repo.words.first { it.pos == "verb" && it.key != "быть" }))
    }

    @Test
    fun theFirstDeckHasItsReference() {
        assertTrue(Grammar.available())
        Grammar.preload()
        assertNotNull(Grammar.topic("cases"))
        assertNotNull(Grammar.topic(Grammar.STRESS))
        val biti = Repo.word("бити")!!
        assertEquals(listOf("biti", "perfect"), Grammar.linksFor(biti))
        assertEquals("aspect", Grammar.inlineLinkFor(Repo.word("радити")!!))
        assertEquals(listOf("noun-f-a", "cases", "prepositions"), Grammar.formsLinksFor(Repo.word("кућа")!!))
    }

    // The 89 nouns used in the plural only went to the masculine nouns by their «мн.».
    @Test
    fun aPluralOnlyNounLinksTheCases() {
        Grammar.preload()
        val plural = Repo.words.filter { it.pos == "noun" && it.gram.endsWith("мн.") }
        assertTrue(plural.isNotEmpty())
        for (w in plural) {
            assertEquals(w.key, "cases", Grammar.formsLinksFor(w).first())
            assertFalse(w.key, "noun-m" in Grammar.linksFor(w))
        }
    }

    @Test
    fun aDeckWithAReferenceLinksItsCardsByTheirEnglishLabels() {
        srEn("grammar.json")
        assertTrue(Grammar.available())
        assertEquals(listOf("noun-m", "prepositions"), Grammar.linksFor(Repo.word("сафари")!!))
        assertEquals("aspect", Grammar.inlineLinkFor(Repo.word("радити")!!))
        assertEquals(null, Grammar.inlineLinkFor(Repo.word("бити")!!))
        assertEquals(listOf("biti", "perfect"), Grammar.linksFor(Repo.word("бити")!!))
        assertEquals(listOf("noun-f-a", "cases", "prepositions"), Grammar.formsLinksFor(Repo.word("кућа")!!))
    }

    @Test
    fun aDeckWithoutAReferenceHasTheTableButLinksNothing() {
        srEn("")
        assertFalse(Grammar.available())
        assertTrue(Grammar.topics.isEmpty())
        val kuca = Repo.word("кућа")!!
        assertNotNull(Forms.of(kuca))
        assertTrue(Grammar.formsLinksFor(kuca).isEmpty())
        assertTrue(Grammar.linksFor(Repo.word("сафари")!!).isEmpty())
        assertNull(Grammar.inlineLinkFor(Repo.word("радити")!!))
    }

    @Test
    fun aRouteToATopicTheReferenceLacksOpensTheIndex() {
        // While the reference is parsed nothing is decided: the topic may well be there.
        Grammar.reset()
        assertFalse(Grammar.lacks("cases"))
        assertFalse(Grammar.lacks("no-such-topic"))
        Grammar.preload()
        assertFalse(Grammar.lacks("cases"))
        assertTrue(Grammar.lacks("no-such-topic"))

        // A deck without a reference lacks every topic, parsed or not.
        ruSrWithout()
        switchTo("ru-sr")
        Grammar.reset()
        assertTrue(Grammar.lacks("cases"))
        Grammar.preload()
        assertTrue(Grammar.lacks("cases"))
    }

    @Test
    fun theTextFollowsTheDeckAndTheSettings() {
        Prefs.latinFirst = true
        Prefs.accentMode = 2
        assertEquals(
            listOf(GrammarSegment('p', "Слово "), GrammarSegment('t', "kuća")),
            Grammar.shown("Слово {ку̏ћа}"),
        )
        assertEquals("kuća", Grammar.shownTitle("{ку̏ћа}"))
        Grammar.preload()
        val stress = Grammar.topic(Grammar.STRESS)!!
        assertEquals(Grammar.title(stress.title, "sr", "ru", true, 2, false), Grammar.shownTitle(stress))
        val ex = GrammarBlock("ex", "", emptyList(), emptyList(), emptyList(), "[Ку̏ћа] је ту.", "Дом здесь.", "The house is here.")
        assertEquals("[Kuća] je tu." to "Дом здесь.", Grammar.shownEx(ex, false))
        assertEquals("[Kȕća] je tu." to "Дом здесь.", Grammar.shownEx(ex, true))

        srEn("grammar.json")
        assertEquals("[Kuća] je tu." to "The house is here.", Grammar.shownEx(ex, false))
        assertEquals(listOf(GrammarSegment('p', "Ђ ђ")), Grammar.shown("Ђ ђ"))

        switchTo("ru-sr")
        assertEquals("Glagol быть", Grammar.shownTitle("Глагол {бы́ть}"))
        Prefs.accentMode = 1
        assertEquals("Glagol бы́ть", Grammar.shownTitle("Глагол {бы́ть}"))
    }
}
