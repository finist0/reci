package org.kostja.reci

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.I18n
import org.kostja.reci.data.Labels
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Word
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The mark of a noun whose translation has another gender, from tests/gender-hint.json, the cases
// the web and iOS tests check too.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GenderHintTest {
    private val fixture = JSONObject(File("../../tests/gender-hint.json").readText())

    @After
    fun reset() {
        I18n.langOverride = null
        Prefs.latinFirst = false
    }

    private fun noun(o: JSONObject) = Word(
        key = "x", cyr = "x", acc = "", pos = "noun", gram = o.getString("gram"), ruGram = o.getString("ruGram"),
        ruNoun = o.getString("ruNoun"), forms = "", meanings = listOf("x"), level = 1, topic = "basic", rank = 1,
        examples = emptyList(), syn = emptyList(), ant = emptyList(), related = emptyList(), note = "",
    )

    @Test
    fun theMarkNamesTheGenderOfTheTranslationInTheReadersLanguageAndScript() {
        val cases = fixture.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            I18n.langOverride = c.getString("ui")
            Prefs.latinFirst = c.getBoolean("latin")
            val deck = Decks.all.first { it.id == c.getString("deck") }
            assertEquals(c.toString(), c.getString("hint"), Labels.genderHint(noun(c.getJSONObject("word")), deck) ?: "")
        }
    }
}
