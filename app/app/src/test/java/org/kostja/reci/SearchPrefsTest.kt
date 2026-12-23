package org.kostja.reci

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.SearchCore
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// The search opens as it was left: the letters, the direction, the types of cards and the text.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SearchPrefsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val sp get() = app.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    @Before
    fun fresh() {
        sp.edit().clear().commit()
    }

    private fun dir() = SearchCore.effectiveDir(Prefs.searchDir, Prefs.searchByMeaning, "sr", "ru")

    @Test
    fun aFreshInstallShowsTheLettersAndSearchesBothWaysEveryTypeHeadwordsOnly() {
        assertEquals(true, Prefs.searchKeys)
        assertEquals(null, Prefs.searchDir)
        assertEquals("", dir())
        assertEquals("", Prefs.searchOff)
        assertEquals(false, Prefs.searchInText)
        assertEquals("the keyboard comes with the search", true, Prefs.searchIme)
    }

    @Test
    fun theSearchIsAsLeftAfterARestart() {
        Prefs.searchKeys = false
        Prefs.searchDir = "ru"
        Prefs.searchOff = "compare"
        Prefs.searchInText = true
        Prefs.searchIme = false
        Prefs.init(app)
        assertEquals(false, Prefs.searchKeys)
        assertEquals("ru", Prefs.searchDir)
        assertEquals("compare", Prefs.searchOff)
        assertEquals(true, Prefs.searchInText)
        assertEquals(false, Prefs.searchIme)
    }

    @Test
    fun theSearchIsTheSameInEveryDeck() {
        Prefs.deck = "sr-ru"
        Prefs.searchKeys = false
        Prefs.searchDir = "sr"
        Prefs.searchInText = true
        Prefs.deck = "sr-en"
        assertEquals(false, Prefs.searchKeys)
        assertEquals("sr", Prefs.searchDir)
        assertEquals(true, Prefs.searchInText)
    }

    @Test
    fun anOlderChoiceOfTranslationsIsTheNativeDirectionUntilOneIsChosen() {
        sp.edit().putBoolean("search_by_meaning", true).commit()
        assertEquals(true, Prefs.searchByMeaning)
        assertEquals("ru", dir())
        Prefs.searchDir = ""
        assertEquals("a choice made now wins", "", dir())
    }

    @Test
    fun aProgressFileCarriesThemUnderTheWebNames() {
        Prefs.searchKeys = false
        Prefs.searchDir = "ru"
        Prefs.searchOff = "words,articles"
        Prefs.searchInText = true
        Prefs.searchIme = false
        val out = Prefs.exportJson()
        assertEquals(false, out.getBoolean("searchKeys"))
        assertEquals("ru", out.getString("searchDir"))
        assertEquals("words,articles", out.getString("searchOff"))
        assertEquals(true, out.getBoolean("searchInText"))
        assertEquals(false, out.getBoolean("searchIme"))
        Prefs.searchKeys = true
        Prefs.searchDir = ""
        Prefs.searchOff = ""
        Prefs.searchInText = false
        Prefs.searchIme = true
        Prefs.importJson(out)
        assertEquals(false, Prefs.searchKeys)
        assertEquals("ru", Prefs.searchDir)
        assertEquals("words,articles", Prefs.searchOff)
        assertEquals(true, Prefs.searchInText)
        assertEquals(false, Prefs.searchIme)
    }

    @Test
    fun thePairSearchedIsTheDeckLearnedUntilAnotherIsPicked() {
        Prefs.deck = "sr-ru"
        assertEquals("sr-ru", Decks.searched.id)
        assertEquals(listOf("sr-ru", "ru-sr", "sr-en", "ru-en").sorted(), Decks.searchPairs.map { it.id }.sorted())
        Prefs.deck = "ru-sr"
        assertEquals("it follows the deck", "ru-sr", Decks.searched.id)
        Prefs.searchPair = "ru-en"
        Prefs.init(app)
        assertEquals("ru-en", Decks.searched.id)
        assertEquals("the deck learned stays", "ru-sr", Decks.current.id)
        assertEquals(listOf("кириллица"), Decks.searchLetters.map { it.first })
        val out = Prefs.exportJson()
        assertEquals("ru-en", out.getString("searchPair"))
        Prefs.searchPair = null
        Prefs.importJson(out)
        assertEquals("ru-en", Prefs.searchPair)
        Prefs.importJson(JSONObject("""{"latinFirst": false}"""))
        assertEquals("a file that names none searches the deck learned", null, Prefs.searchPair)
        assertEquals("ru-sr", Decks.searched.id)
    }

    @Test
    fun aFileWithoutEitherChoiceLeavesNoOlderOneOfThisPhone() {
        sp.edit().putBoolean("search_by_meaning", true).commit()
        Prefs.searchDir = ""
        Prefs.importJson(JSONObject("""{"latinFirst": false}"""))
        assertEquals(null, Prefs.searchDir)
        assertEquals(null, Prefs.searchByMeaning)
        assertEquals("either way, as on the web and the iPhone", "", dir())
    }

    @Test
    fun aFileOfAnOlderVersionBringsItsChoiceOfTranslations() {
        Prefs.searchDir = ""
        Prefs.importJson(JSONObject("""{"searchByMeaning": true}"""))
        assertEquals(null, Prefs.searchDir)
        assertEquals("ru", dir())
    }
}
