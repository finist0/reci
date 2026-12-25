package org.kostja.reci

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.languageIdentity
import org.kostja.reci.ui.DeckLanguages
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The languages the menus of My decks offer: ./gradlew testDebugUnitTest --tests '*DeckLanguagesTest'.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeckLanguagesTest {
    private val ru = Locale.forLanguageTag("ru")

    @Test
    fun thoseMetMostAndOfOnesOwnDecksComeFirstAndNoneTwice() {
        val all = DeckLanguages.choices(listOf("sr", "sr-Latn", "iw", "x-klingon"), ru, other = true)
        val first = DeckLanguages.COMMON + listOf("sr-Latn", "iw", "x-klingon", DeckLanguages.OTHER)
        assertEquals(first, all.take(first.size))
        assertEquals(all.size, all.map(::languageIdentity).distinct().size)
        assertTrue("many more by name", all.size > 100 && "pl" in all && "uk" in all)
        assertEquals("a deck of the library needs a language with a code", 0,
            DeckLanguages.choices(emptyList(), ru).count { it == DeckLanguages.OTHER })
    }

    @Test
    fun theOthersGoByTheirNamesInTheLanguageOfTheInterface() {
        // Dutch before Hungarian, but венгерский before нидерландский.
        fun order(locale: Locale) = DeckLanguages.choices(emptyList(), locale).filter { it == "nl" || it == "hu" }
        assertEquals(listOf("nl", "hu"), order(Locale.ENGLISH))
        assertEquals(listOf("hu", "nl"), order(ru))
    }
}
