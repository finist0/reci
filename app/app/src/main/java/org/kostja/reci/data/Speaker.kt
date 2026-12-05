package org.kostja.reci.data

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.mutableStateOf
import java.util.Locale

object Speaker : TextToSpeech.OnInitListener {
    private lateinit var ctx: Context
    private var tts: TextToSpeech? = null
    private var ready = false
    private var latinOnly = false
    private var pending: String? = null

    // Null until the engine has answered, then the language of the voice in use.
    val voice = mutableStateOf<Locale?>(null)
    val failed = mutableStateOf(false)

    fun init(c: Context) {
        ctx = c.applicationContext
    }

    // Binding keeps the engine process alive, so it is done on first use only.
    fun connect() {
        if (tts == null) tts = TextToSpeech(ctx, this)
    }

    override fun onInit(status: Int) {
        val t = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            failed.value = true
            return
        }
        // Croatian and Bosnian voices read Serbian Latin text well enough.
        val candidates = when (Decks.current.target) {
            "ru" -> listOf("ru-RU" to false, "ru" to false)
            "en" -> listOf("en-US" to false, "en-GB" to false, "en" to false)
            else -> listOf("sr-RS" to false, "sr" to false, "hr-HR" to true, "bs-BA" to true)
        }
        for ((tag, latin) in candidates) {
            val loc = Locale.forLanguageTag(tag)
            if (t.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE) {
                t.language = loc
                latinOnly = latin
                ready = true
                voice.value = loc
                pending?.let { utter(it) }
                pending = null
                return
            }
        }
        failed.value = true
    }

    // Reading out a word the user is asked to recall would give the answer away, and an
    // article title is not a word to read out.
    fun autoSpeak(w: Word) {
        if (Prefs.autoSpeak && !Repo.isArticle(w) && !Repo.asksRecall(w)) say(w.cyr)
    }

    // Another deck speaks another language.
    fun reset() {
        ready = false
        failed.value = false
        voice.value = null
        if (tts != null) onInit(TextToSpeech.SUCCESS)
    }

    // Tests replace it to hear what would be said.
    internal var say: (String) -> Unit = ::speak

    // Tests listen to what is said, whatever says it.
    internal var heard: ((String) -> Unit)? = null

    fun speak(cyr: String) {
        heard?.invoke(cyr)
        utter(cyr)
    }

    private fun utter(cyr: String) {
        connect()
        if (!ready) {
            pending = cyr
            return
        }
        tts?.speak(if (latinOnly) Translit.toLatin(cyr) else cyr, TextToSpeech.QUEUE_FLUSH, null, "w")
    }
}
