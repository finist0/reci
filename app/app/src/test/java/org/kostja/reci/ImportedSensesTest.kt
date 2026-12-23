package org.kostja.reci

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.AnkiMarkup
import org.kostja.reci.data.AnkiReader
import org.kostja.reci.data.Word
import org.kostja.reci.data.importedSenses
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.WordBody
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The card of an imported dictionary entry on the JVM: ./gradlew testDebugUnitTest --tests '*ImportedSensesTest'.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImportedSensesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    // The texts of the card in the order it draws them.
    private fun annotated(): List<AnnotatedString> {
        val out = ArrayList<AnnotatedString>()
        fun walk(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.let { out += it }
            n.children.forEach(::walk)
        }
        walk(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode())
        return out
    }
    private fun texts() = annotated().map { it.text }

    @Test
    fun onlyTheGlossesAreNumberedUnderTheirPartsOfSpeechAndTheNotesWaitForTheWord() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val card = AnkiReader.map(AnkiReader.read(File("../../tests/anki/serbian-wiktionary.tsv"), context.cacheDir)).cards.first()
        val senses = importedSenses(card.meaning)
        // Built as Repo builds a library card, for a pair the card cannot tell from its text.
        val word = Word(
            card.word, card.word, "", "imported", "", "", "", "", senses.map { it.text }, -1, "", 0,
            emptyList(), emptyList(), emptyList(), emptyList(), "", importedLearned = "sr", importedTranslation = "ru", senses = senses,
        )
        var hidden by mutableStateOf(true)
        compose.setContent { ReciTheme { WordBody(word, slide = false, hideWord = hidden) } }
        compose.waitForIdle()
        val glosses = listOf("1", "surely?, isn't that so", "ADVERB", "2", "truly", "NOUN", "3", "lantern")
        assertEquals(glosses, texts().dropWhile { it != "1" }.take(glosses.size + 1))
        hidden = false
        compose.waitForIdle()
        val revealed = listOf("1", "surely?, isn't that so", "ADVERB", "2", "truly", "истински, баш, врел", "NOUN", "3", "lantern", "фењер, врел")
        assertEquals(revealed, texts().dropWhile { it != "1" }.take(revealed.size))
    }

    @Test
    fun theCardOfAnImportedNoteDrawsItsBoldItalicAndLinesAndNoMark() {
        val card = JSONObject(File("../../tests/anki/markup.json").readText()).getJSONObject("cards").getJSONObject("kuća")
        val senses = importedSenses(card.getString("meaning"))
        val note = card.getString("note")
        val word = Word(
            "I:kuća", "kuća", "", "imported", "", "", "", "", senses.map { AnkiMarkup.plain(it.text) }, -1, "", 0,
            emptyList(), emptyList(), emptyList(), emptyList(), AnkiMarkup.plain(note), importedLearned = "sr", importedTranslation = "ru",
            senses = senses, richNote = note, importedFamily = "F",
        )
        compose.setContent { ReciTheme { WordBody(word, slide = false, hideWord = false) } }
        compose.waitForIdle()
        val drawn = annotated()
        val texts = drawn.map { it.text }
        assertTrue(texts.toString(), texts.containsAll(listOf("house, home", "a building", card.getString("plainNote"))))
        assertTrue(texts.toString(), texts.none(AnkiMarkup::hasMarkers))
        fun styles(text: String) = drawn.single { it.text == text }.let { a -> a.spanStyles.filter { it.start < it.end }.map { a.text.substring(it.start, it.end) to it.item } }
        assertEquals(listOf("house" to FontWeight.Bold), styles("house, home").filter { it.second.fontWeight != null }.map { it.first to it.second.fontWeight })
        assertEquals(listOf("home" to FontStyle.Italic), styles("house, home").filter { it.second.fontStyle != null }.map { it.first to it.second.fontStyle })
        assertEquals(listOf("kuće"), styles(card.getString("plainNote")).filter { it.second.fontWeight == FontWeight.Bold }.map { it.first })
    }
}
