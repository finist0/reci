package org.kostja.reci

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// The search opens as it was left: the letters pulled out or hidden, words or translations looked
// for. The counterpart of web/tests/search-prefs.test.mjs and SearchPrefsTests.swift.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SearchPrefsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val sp get() = app.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    @Before
    fun fresh() {
        sp.edit().clear().commit()
    }

    @Test
    fun aFreshInstallShowsTheLettersAndLooksForWords() {
        assertEquals(true, Prefs.searchKeys)
        assertEquals(false, Prefs.searchByMeaning)
    }

    @Test
    fun theSearchIsAsLeftAfterARestart() {
        Prefs.searchKeys = false
        Prefs.searchByMeaning = true
        Prefs.init(app)
        assertEquals(false, Prefs.searchKeys)
        assertEquals(true, Prefs.searchByMeaning)
        Prefs.searchKeys = true
        Prefs.searchByMeaning = false
        Prefs.init(app)
        assertEquals(true, Prefs.searchKeys)
        assertEquals(false, Prefs.searchByMeaning)
    }

    @Test
    fun theSearchIsTheSameInEveryDeck() {
        Prefs.deck = "sr-ru"
        Prefs.searchKeys = false
        Prefs.searchByMeaning = true
        Prefs.deck = "sr-en"
        assertEquals(false, Prefs.searchKeys)
        assertEquals(true, Prefs.searchByMeaning)
    }

    @Test
    fun aProgressFileCarriesThemUnderTheWebNames() {
        Prefs.searchKeys = false
        Prefs.searchByMeaning = true
        val out = Prefs.exportJson()
        assertEquals(false, out.getBoolean("searchKeys"))
        assertEquals(true, out.getBoolean("searchByMeaning"))
        Prefs.searchKeys = true
        Prefs.searchByMeaning = false
        Prefs.importJson(out)
        assertEquals(false, Prefs.searchKeys)
        assertEquals(true, Prefs.searchByMeaning)
    }
}
