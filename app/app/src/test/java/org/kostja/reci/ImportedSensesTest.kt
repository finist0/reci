package org.kostja.reci

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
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
    private fun texts(): List<String> {
        val out = ArrayList<String>()
        fun walk(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.let { out += it.joinToString("") { s -> s.text } }
            n.children.forEach(::walk)
        }
        walk(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode())
        return out
    }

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
}
