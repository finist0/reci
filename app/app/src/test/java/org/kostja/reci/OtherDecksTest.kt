package org.kostja.reci

import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.AnkiMapping
import org.kostja.reci.data.AnkiReader
import org.kostja.reci.data.AnkiText
import org.kostja.reci.data.Decks
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.OtherDecks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SearchCore
import org.kostja.reci.data.Speaker
import org.kostja.reci.data.WordIndex
import org.kostja.reci.ui.Shown
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech
import java.io.File
import java.util.Locale

// The cards of the deck searched along, held only while something needs them, and a card of it
// shown in its own languages without touching the deck learned: ./gradlew testDebugUnitTest
// --tests org.kostja.reci.OtherDecksTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OtherDecksTest {
    @Before
    fun noNetwork() {
        DictUpdate.get = { null }
    }

    @After
    fun letGo() {
        for (h in listOf("a", "b", "search")) OtherDecks.release("ru-sr", h)
        Prefs.latinFirst = false
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun waitHeld(id: String): OtherDecks.Held {
        repeat(600) {
            idle()
            OtherDecks.held(id)?.let { return it }
            Thread.sleep(100)
        }
        fail("$id did not load")
        throw IllegalStateException()
    }

    @Test
    fun theDeckIsHeldWhileAnythingHoldsItAndLetGoAfterTheLast() {
        OtherDecks.hold("ru-sr", "a")
        OtherDecks.hold("ru-sr", "b")
        val h = waitHeld("ru-sr")
        assertEquals("ru", h.deck.target)
        assertNotNull(h.byKey["помощь"])
        OtherDecks.release("ru-sr", "a")
        assertNotNull("one holder is left", OtherDecks.held("ru-sr"))
        OtherDecks.release("ru-sr", "b")
        assertNull(OtherDecks.held("ru-sr"))
    }

    @Test
    fun aDeckHeldIsSearchedWithTheCardsImportedForItsPairAndNoneOfAnother() {
        val f = JSONObject(File("../../tests/other-imports.json").readText())
        val list = f.getJSONArray("families").let { a -> List(a.length()) { a.getJSONObject(it) } }
        val families = ImportLibrary(ApplicationProvider.getApplicationContext()).use { lib ->
            list.mapIndexed { i, x ->
                val rows = x.getJSONArray("cards").let { a -> List(a.length()) { a.getJSONArray(it) } }.joinToString("") { "${it.getString(0)}\t${it.getString(1)}\n" }
                val preview = AnkiReader.map(AnkiText.read("#columns:Word\tMeaning\n$rows".toByteArray()), mapOf("Text" to AnkiMapping(0, 1)))
                lib.commit("D$i", x.getString("learned"), x.getString("translation"), preview)
            }
        }
        try {
            val cases = f.getJSONArray("cases")
            for (i in 0 until cases.length()) {
                val c = cases.getJSONObject(i)
                val id = c.getString("deck")
                OtherDecks.hold(id, "search")
                val h = waitHeld(id)
                val settings = SearchCore.Settings(h.deck.target, "", emptySet(), c.getBoolean("inText"))
                val hits = SearchCore.run(listOf(h.index()), settings, c.getString("query")).flatMap { it.hits }
                val found = hits.mapNotNull { h.byKey[it.removePrefix("$id:")] }.filter { it.importedFamily != null }.map { it.cyr }
                assertEquals("$id: ${c.getString("query")}", c.getJSONArray("words").let { a -> List(a.length()) { a.getString(it) } }, found)
                // Loaded once for the cases of a deck, which stand together.
                if (cases.optJSONObject(i + 1)?.getString("deck") != id) OtherDecks.release(id, "search")
            }
        } finally {
            ImportLibrary(ApplicationProvider.getApplicationContext()).use { lib -> for (id in families) lib.delete(id, lib.revision) }
        }
    }

    @Test
    fun aLoadThatEndsAfterTheLastHolderLetGoIsDropped() {
        OtherDecks.hold("ru-sr", "a")
        OtherDecks.release("ru-sr", "a")
        repeat(30) {
            idle()
            Thread.sleep(100)
        }
        assertNull(OtherDecks.held("ru-sr"))
    }

    @Test
    fun aDeckIsLoadingFromItsHoldTillItsCardsAreIn() {
        assertFalse(OtherDecks.loading("ru-sr"))
        OtherDecks.hold("ru-sr", "a")
        assertTrue(OtherDecks.loading("ru-sr"))
        waitHeld("ru-sr")
        assertFalse(OtherDecks.loading("ru-sr"))
        OtherDecks.release("ru-sr", "a")
        assertFalse(OtherDecks.loading("ru-sr"))
    }

    @Test
    fun theIndexOfTheDeckIsMadeOnceAndGoesWithItsCards() {
        OtherDecks.hold("ru-sr", "a")
        val h = waitHeld("ru-sr")
        assertTrue(h.index() === h.index())
        assertEquals("ru-sr", h.index().deck.id)
    }

    @Test
    fun aCardOfTheOtherDeckIsShownInItsLanguagesAndLinksWithinIt() {
        OtherDecks.hold("ru-sr", "a")
        val h = waitHeld("ru-sr")
        val sh = Shown(h.deck, h)
        val w = sh.word("помощь")!!
        assertTrue(sh.looking)
        // Its links go to its own cards; it has no reference and no table of forms.
        assertEquals("ru-sr", sh.deck.id)
        assertEquals("поддержка", sh.wordByCyr("поддержка")?.cyr)
        assertTrue(sh.linksFor(w).isEmpty())
        assertNull(sh.inlineLinkFor(w))
        assertNull(sh.topic("padezi"))
        assertFalse(sh.hasTable(w))
        // In Latin first, its Russian words stay Cyrillic and its Serbian translations change.
        Prefs.latinFirst = true
        assertEquals("помощь", sh.primary("помощь"))
        assertEquals("pomoć", sh.native("помоћ"))
        assertEquals("kuća", Shown().primary("кућа"))
        // The deck learned is the same as before: its card of the same key, if any, is its own.
        assertEquals("sr-ru", Shown().deck.id)
        assertTrue(Repo.word("помощь")?.let { it !== w } ?: true)
    }

    @Test
    fun aCardOfTheOtherDeckSpeaksItsLanguage() {
        OtherDecks.hold("ru-sr", "a")
        val h = waitHeld("ru-sr")
        Shown(h.deck, h).speak("помощь")
        assertEquals("ru", Speaker.lastLanguage)
        Speaker.speak("кућа")
        assertEquals("sr", Speaker.lastLanguage)
    }

    // The voice the settings show, and whether there is none, are of the deck learned: a word of
    // a card of another deck is said in its voice, if there is one, and changes neither.
    @Test
    fun aCardOfTheOtherDeckLeavesTheVoiceOfTheDeckLearnedAlone() {
        val sr = Locale.forLanguageTag("sr-RS")
        val ru = Locale.forLanguageTag("ru-RU")
        ShadowTextToSpeech.addLanguageAvailability(sr)
        Speaker.connect()
        Speaker.onInit(TextToSpeech.SUCCESS)
        assertEquals(sr, Speaker.voice.value)
        assertFalse(Speaker.failed.value)
        OtherDecks.hold("ru-sr", "a")
        val h = waitHeld("ru-sr")
        // No Russian voice: nothing is said, and the Serbian one is still there.
        Shown(h.deck, h).speak("помощь")
        assertEquals(sr, Speaker.voice.value)
        assertFalse(Speaker.failed.value)
        // With one, the engine says the word in it and the next Serbian word in the Serbian one.
        ShadowTextToSpeech.addLanguageAvailability(ru)
        Shown(h.deck, h).speak("помощь")
        assertEquals(ru, Speaker.speaking)
        assertEquals(sr, Speaker.voice.value)
        Speaker.speak("кућа")
        assertEquals(sr, Speaker.speaking)
        // A change of deck takes the voice of the deck, not that of the last word.
        Shown(h.deck, h).speak("помощь")
        Speaker.reset()
        assertEquals(sr, Speaker.voice.value)
    }

    // The cards a tap opens or offers, read alone before their deck is in, are the cards of the
    // deck: the first and the last of its file, ones between, in the order asked; a key it lacks is
    // left out, and none found gives none.
    @Test
    fun cardsReadAloneAreThoseOfTheDeck() {
        val ru = Decks.all.first { it.id == "ru-sr" }
        val all = Repo.builtIn(ru)
        val keys = listOf(all.last().key, all[all.size / 2].key, "нет такой карточки", all.first().key, all[1].key)
        val alone = OtherDecks.peek("ru-sr", keys)!!
        assertEquals(ru, alone.deck)
        assertEquals(keys.filter { k -> all.any { it.key == k } }, alone.words.map { it.key })
        for (w in alone.words) assertEquals(all.first { it.key == w.key }, w)
        assertNull(OtherDecks.peek("ru-sr", listOf("нет такой карточки")))
        assertNull(OtherDecks.peek("xx-yy", keys))
    }

    // A card read alone takes the cards its rows name along, found in the word index of its deck
    // by their headwords: for every card of every deck, each synonym, antonym and word under «Ещё
    // по теме» links to the card it links to once the whole deck is in, or to none as then.
    @Test
    fun theRowsOfACardReadAloneLinkAsWithTheWholeDeck() {
        for (d in Decks.all) {
            val all = Repo.builtIn(d)
            val whole = OtherDecks.Held(d, all)
            val finder = WordIndex.finder(Repo.asset("index-${d.target}.txt")!!, d)!!
            val read = { keys: List<String> -> keys.map { whole.byKey.getValue(it) } }
            var linked = 0
            for (w in all) {
                val alone = OtherDecks.Held(d, listOf(w))
                val got = OtherDecks.withNamed(alone, w.key, finder::headed, read)
                assertEquals("${d.id}: ${w.key} is not among its cards", w, got.byKey[w.key])
                for (name in OtherDecks.named(w)) {
                    val want = whole.byCyr[name]?.takeIf { it.key != w.key }
                    assertEquals("${d.id}: «$name» on ${w.key}", want, got.byCyr[name]?.takeIf { it.key != w.key })
                    if (want != null) linked++
                }
            }
            assertTrue("${d.id}: no row links", linked > 0)
        }
    }

    // On the Russian card грязь, read alone from the file of its deck, the antonym чистота and the
    // related грязный link to their cards, read alone too; the card itself stays as it was.
    @Test
    fun aCardReadAloneTakesTheCardsItsRowsNameFromItsFile() {
        val alone = OtherDecks.peek("ru-sr", listOf("грязь"))!!
        assertNull(alone.byCyr["чистота"])
        val got = OtherDecks.peekNamed("ru-sr", alone, "грязь")
        assertEquals(alone.byKey["грязь"], got.byKey["грязь"])
        val all = Repo.builtIn(Decks.all.first { it.id == "ru-sr" }).associateBy { it.key }
        for (k in listOf("чистота", "грязный")) assertEquals(k, all[k], got.byCyr[k])
        assertNull("the deck was loaded", OtherDecks.held("ru-sr"))
    }
}
