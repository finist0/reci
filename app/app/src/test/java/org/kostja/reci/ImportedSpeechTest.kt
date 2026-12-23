package org.kostja.reci

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Sense
import org.kostja.reci.data.Speaker
import org.kostja.reci.data.SystemVoice
import org.kostja.reci.data.Word
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.WordBody
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech

// The voice of the words of an imported deck in the engine and the speaker of its card:
// ./gradlew testDebugUnitTest --tests '*ImportedSpeechTest'.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImportedSpeechTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val autoSpeak = Prefs.autoSpeak
    private val cardMode = Prefs.cardMode

    private fun imported(cyr: String, learned: String) = Word(
        cyr, cyr, "", "imported", "", "", "", "", listOf("house"), -1, "", 0,
        emptyList(), emptyList(), emptyList(), emptyList(), "", importedLearned = learned, importedTranslation = "en", senses = listOf(Sense("house")),
    )

    private fun voice(name: String, tag: String, network: Boolean, features: Set<String> = emptySet()) =
        Voice(name, Locale.forLanguageTag(tag), Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, network, features)

    // A fresh engine with these voices, answered: the one of an earlier test stays in Speaker.
    private fun engine(vararg voices: Voice): ShadowTextToSpeech {
        voices.forEach(ShadowTextToSpeech::addVoice)
        Speaker::class.java.getDeclaredField("tts").apply { isAccessible = true }.set(Speaker, null)
        Speaker.connect()
        Speaker.onInit(TextToSpeech.SUCCESS)
        return shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())
    }

    @Before
    fun noTestVoices() {
        Speaker.voicesOverride.value = null
    }

    @After
    fun restore() {
        Speaker.voicesOverride.value = null
        Speaker.heard = null
        Prefs.autoSpeak = autoSpeak
        Prefs.cardMode = cardMode
    }

    // The engine says the word in its voice of the device, never in one it needs the network or a
    // download for: without such a voice nothing is said.
    @Test
    fun theEngineSpeaksAnImportedWordOnlyInAVoiceOfTheDevice() {
        val tts = engine(voice("de-de-network", "de-DE", true), voice("de-de-local", "de-DE", false),
            voice("fr-fr-local", "fr-FR", false, setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)))
        Speaker.speakImported(imported("Haus", "de"))
        assertEquals("de-de-local", tts.currentVoice?.name)
        assertEquals("Haus", tts.lastSpokenText)
        tts.clearLastSpokenText()
        Speaker.speakImported(imported("maison", "fr"))
        assertNull(tts.lastSpokenText)
    }

    // A Serbian imported card in a deck of the shipped Serbian keeps to a voice of the device too,
    // while a shipped card may take a voice that needs the network.
    @Test
    fun anImportedWordOfAShippedLanguageNeedsAVoiceOfTheDevice() {
        ShadowTextToSpeech.addLanguageAvailability(Locale.forLanguageTag("sr-RS"))
        val tts = engine(voice("sr-rs-network", "sr-RS", true))
        Speaker.speakImported(imported("kuća", "sr"))
        assertNull(tts.lastSpokenText)
        Speaker.speak("кућа")
        assertEquals("кућа", tts.lastSpokenText)
    }

    @Test
    fun anImportedWordIsSaidAtOnceOnlyWithAVoiceOfTheDevice() {
        Prefs.autoSpeak = true
        // Word first: never a word to recall, which speaking would give away.
        Prefs.cardMode = 2
        val tts = engine(voice("de-de-network", "de-DE", true))
        Speaker.autoSpeak(imported("Haus", "de"))
        assertNull(tts.lastSpokenText)
        val local = engine(voice("de-de-local", "de-DE", false))
        Speaker.autoSpeak(imported("Haus", "de"))
        assertEquals("Haus", local.lastSpokenText)
    }

    // The speaker comes with a voice of the device, also once the engine has answered, says the
    // headword alone, and goes with the word hidden.
    @Test
    fun theCardHasASpeakerOnlyWithAVoiceOfTheDevice() {
        val spoken = mutableListOf<String>()
        Speaker.heard = { spoken += it }
        Speaker.voicesOverride.value = listOf(SystemVoice("de-net", "de-DE", false))
        var hidden by mutableStateOf(false)
        val word = imported("Haus\u0001note", "de")
        compose.setContent { ReciTheme { WordBody(word, slide = false, hideWord = hidden) } }
        compose.waitForIdle()
        compose.onNodeWithTag("word-speaker").assertDoesNotExist()
        Speaker.voicesOverride.value = listOf(SystemVoice("de-loc", "de-DE", true))
        compose.waitForIdle()
        compose.onNodeWithTag("word-speaker").performClick()
        assertEquals(listOf("Haus"), spoken)
        hidden = true
        compose.waitForIdle()
        compose.onNodeWithTag("word-speaker").assertDoesNotExist()
    }
}
