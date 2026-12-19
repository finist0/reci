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
    private var pending: Pair<String, String>? = null

    // The language the engine speaks now: that of the deck's voice, or of another deck's for a
    // card of it looked at. Tests read it.
    internal var speaking: Locale? = null
        private set

    // Null until the engine has answered, then the language of the voice of the current deck in
    // use. A card of another deck speaks in its own voice, but neither this nor failed changes for
    // it: they are what the settings show of the deck learned.
    val voice = mutableStateOf<Locale?>(null)
    val failed = mutableStateOf(false)

    fun init(c: Context) {
        ctx = c.applicationContext
    }

    // Binding keeps the engine process alive, so it is done on first use only.
    fun connect() {
        if (tts == null) tts = TextToSpeech(ctx, this)
    }

    // The voice for a language, and whether it reads Latin letters only; null without one.
    private fun voiceFor(t: TextToSpeech, lang: String): Pair<Locale, Boolean>? {
        // Croatian and Bosnian voices read Serbian Latin text well enough.
        val candidates = when (lang) {
            "ru" -> listOf("ru-RU" to false, "ru" to false)
            "en" -> listOf("en-US" to false, "en-GB" to false, "en" to false)
            else -> listOf("sr-RS" to false, "sr" to false, "hr-HR" to true, "bs-BA" to true)
        }
        for ((tag, latin) in candidates) {
            val loc = Locale.forLanguageTag(tag)
            if (t.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE) return loc to latin
        }
        return null
    }

    override fun onInit(status: Int) {
        val t = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            failed.value = true
            return
        }
        val v = voiceFor(t, Decks.current.target)
        if (v == null) {
            failed.value = true
        } else {
            t.language = v.first
            speaking = v.first
            latinOnly = v.second
            voice.value = v.first
        }
        ready = true
        pending?.let { (cyr, lang) -> utter(cyr, lang) }
        pending = null
    }

    // Reading out a word the user is asked to recall would give the answer away, and an
    // article title is not a word to read out.
    fun autoSpeak(w: Word) {
        if (Prefs.autoSpeak && !w.imported && !Repo.isArticle(w) && !Repo.asksRecall(w)) say(w.cyr)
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

    // Tests read the language the last word was said in.
    @Volatile
    internal var lastLanguage: String = ""
        private set

    // A word in the language of the current deck, or of another one for a card of it looked at.
    fun speak(cyr: String, lang: String = Decks.current.target) {
        lastLanguage = lang
        heard?.invoke(cyr)
        utter(cyr, lang)
    }

    private fun utter(cyr: String, lang: String) {
        connect()
        val t = tts
        if (t == null || !ready) {
            pending = cyr to lang
            return
        }
        val (loc, latin) = if (lang == Decks.current.target) {
            (voice.value ?: return) to latinOnly
        } else {
            voiceFor(t, lang) ?: return
        }
        if (loc != speaking) {
            t.language = loc
            speaking = loc
        }
        t.speak(if (latin) Translit.toLatin(cyr) else cyr, TextToSpeech.QUEUE_FLUSH, null, "w")
    }
}
