package org.kostja.reci

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.I18n
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Translit
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// Serbian texts of the interface in Latin script by tests/latin-texts.json, as TextTests.swift and
// web/tests/latin-texts.test.mjs: ./gradlew testDebugUnitTest --tests org.kostja.reci.LatinTextsTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LatinTextsTest {
    private val fixture = JSONObject(File("../../tests/latin-texts.json").readText())

    private fun cases(name: String) = fixture.getJSONArray(name).let { a -> List(a.length()) { a.getJSONObject(it) } }

    @After
    fun back() {
        I18n.langOverride = null
        Prefs.latinFirst = false
    }

    @Test
    fun aRussianWordStaysAsWritten() {
        Prefs.latinFirst = true
        I18n.langOverride = "sr"
        for (c in cases("texts")) {
            assertEquals(c.getString("out"), Translit.textToLatin(c.getString("in")))
            assertEquals(c.getString("out"), I18n.of(mapOf("sr" to c.getString("in"))))
        }
        for (c in cases("keys")) assertEquals(c.getString("latin"), I18n.tIn("sr", c.getString("ru")))
    }

    // A letter only Russian has is never left inside a word in Latin.
    @Test
    fun noTextOfTheAppHasAWordInTwoScripts() {
        Prefs.latinFirst = true
        val mixed = Regex("[a-z][ёйщъыьэюя]|[ёйщъыьэюя][a-z]", RegexOption.IGNORE_CASE)
        for (ru in JSONObject(File("src/main/assets/ui.json").readText()).keys()) {
            if (I18n.has(ru, "sr")) I18n.tIn("sr", ru).let { assertFalse(it, mixed.containsMatchIn(it)) }
        }
    }
}
