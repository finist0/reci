package org.kostja.reci

import java.io.File
import java.util.Locale
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.languageIdentity
import org.kostja.reci.ui.DeckLanguages
import org.kostja.reci.ui.LanguageSearch
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The languages the menus of My decks offer, and the search in them by tests/languages.json: ./gradlew testDebugUnitTest --tests '*DeckLanguagesTest'.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeckLanguagesTest {
    private val ru = Locale.forLanguageTag("ru")

    @Test
    fun thoseMetMostAndOfOnesOwnDecksComeFirstAndNoneTwice() {
        val all = DeckLanguages.choices(listOf("sr", "sr-Latn", "iw", "x-klingon"), ru)
        val first = DeckLanguages.COMMON + listOf("sr-Latn", "iw", "x-klingon")
        assertEquals(first, all.take(first.size))
        assertEquals(all.size, all.map(::languageIdentity).distinct().size)
        assertTrue("many more by name", all.size > 100 && "pl" in all && "uk" in all)
    }

    @Test
    fun theOthersGoByTheirNamesInTheLanguageOfTheInterface() {
        // Dutch before Hungarian, but венгерский before нидерландский.
        fun order(locale: Locale) = DeckLanguages.choices(emptyList(), locale).filter { it == "nl" || it == "hu" }
        assertEquals(listOf("nl", "hu"), order(Locale.ENGLISH))
        assertEquals(listOf("hu", "nl"), order(ru))
    }

    @Test
    fun aLanguageIsFoundByItsNameItsOwnNameAndItsCode() {
        val shared = JSONObject(File("../../tests/languages.json").readText())
        val names = shared.getJSONObject("names")
        val cases = shared.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val ui = case.getString("ui")
            val list = names.getJSONArray(ui).let { all -> List(all.length()) { all.getJSONArray(it).run { getString(0) to getString(1) } } }
            val want = case.getJSONArray("found").let { all -> List(all.length(), all::getString) }
            assertEquals("$ui: ${case.getString("query")}", want, LanguageSearch({ list }, Locale.forLanguageTag(ui)).find(case.getString("query")))
        }
    }
}
