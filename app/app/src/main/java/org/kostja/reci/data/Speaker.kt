package org.kostja.reci.data

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.compose.runtime.mutableStateOf
import java.util.Locale

object Speaker : TextToSpeech.OnInitListener {
    private lateinit var ctx: Context
    private var tts: TextToSpeech? = null
    private var ready = false
    private var latinOnly = false
    private var pending: (() -> Unit)? = null

    // The language the engine speaks now: that of the deck's voice, or of another deck's for a
    // card of it looked at. Tests read it.
    internal var speaking: Locale? = null
        private set

    // The voice the engine was set to by name, for a voice of the device; null when it was set to
    // a language, and may speak in any voice of it.
    private var named: String? = null

    // Null until the engine has answered, then the language of the voice of the current deck in
    // use. A card of another deck speaks in its own voice, but neither this nor failed changes for
    // it: they are what the settings show of the deck learned.
    val voice = mutableStateOf<Locale?>(null)
    val failed = mutableStateOf(false)

    // The voices of the engine, null until it has answered; tests put theirs in voicesOverride.
    private val engineVoices = mutableStateOf<List<SystemVoice>?>(null)
    internal val voicesOverride = mutableStateOf<List<SystemVoice>?>(null)
    private var byName = emptyMap<String, Voice>()

    fun init(c: Context) {
        ctx = c.applicationContext
    }

    // Binding keeps the engine process alive, so it is done on first use only.
    fun connect() {
        if (tts == null) tts = TextToSpeech(ctx, this)
    }

    // The voices tried for the languages of the shipped decks, which any voice of the engine may
    // say, and whether each reads Latin letters only. Croatian and Bosnian voices read Serbian
    // Latin text well enough.
    private val candidates = mapOf(
        "ru" to listOf("ru-RU" to false, "ru" to false),
        "en" to listOf("en-US" to false, "en-GB" to false, "en" to false),
        "sr" to listOf("sr-RS" to false, "sr" to false, "hr-HR" to true, "bs-BA" to true),
    )

    // The voice for a language of the shipped decks, and whether it reads Latin letters only; null
    // without one.
    private fun voiceFor(t: TextToSpeech, lang: String): Pair<Locale, Boolean>? {
        for ((tag, latin) in candidates.getValue(lang)) {
            val loc = Locale.forLanguageTag(tag)
            if (t.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE) return loc to latin
        }
        return null
    }

    // A voice of the device for a language tag, which the text of an imported deck never leaves for
    // a speech server, and whether it reads Latin only; null without one or before the engine has
    // answered. A card reads it to show its speaker once the answer comes.
    internal fun onDevice(tag: String): Pair<SystemVoice, Boolean>? =
        (voicesOverride.value ?: engineVoices.value)?.let { Voices.pick(tag, it) }

    // An engine that does not fill in the need of the network leaves it at false, and only the
    // features tell a voice of a server. A voice yet to be downloaded speaks on the device only
    // once it is.
    @Suppress("DEPRECATION")
    private fun speaksOnDevice(v: Voice): Boolean {
        val features = v.features.orEmpty()
        return !v.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features &&
            (TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS !in features || TextToSpeech.Engine.KEY_FEATURE_EMBEDDED_SYNTHESIS in features)
    }

    override fun onInit(status: Int) {
        val t = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            failed.value = true
            return
        }
        // The engine answers null on an error. Of the voices of a language, first one that calls
        // itself local, last the one named for the language alone, which may be any of them.
        val all = t.voices.orEmpty().sortedWith(compareBy({ !it.name.endsWith("-local") }, { it.name.endsWith("-language") }, { it.name }))
        byName = all.associateBy { it.name }
        engineVoices.value = all.map { SystemVoice(it.name, it.locale.toLanguageTag(), speaksOnDevice(it)) }
        named = null
        val target = Decks.current.target
        val v = if (target in candidates) voiceFor(t, target) else onDevice(target)?.let { (sv, latin) -> Locale.forLanguageTag(sv.tag) to latin }
        if (v == null) {
            failed.value = true
        } else {
            if (target in candidates) {
                t.language = v.first
                speaking = v.first
            }
            latinOnly = v.second
            voice.value = v.first
        }
        ready = true
        pending?.invoke()
        pending = null
    }

    // Reading out a word the user is asked to recall would give the answer away, and an
    // article title is not a word to read out.
    fun autoSpeak(w: Word) {
        if (!Prefs.autoSpeak || Repo.isArticle(w) || Repo.asksRecall(w)) return
        if (w.imported) speakImported(w) else say(w.cyr)
    }

    // Another deck speaks another language.
    fun reset() {
        ready = false
        failed.value = false
        voice.value = null
        if (tts != null) onInit(TextToSpeech.SUCCESS)
    }

    // The user may have installed or removed a voice while the app was away. An engine that is
    // down answers null and keeps the voices it had: it comes back with them.
    fun refresh() {
        val voices = tts?.takeIf { ready }?.voices ?: return
        if (voices.associateBy { it.name } != byName) reset()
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
        utter(cyr, lang, false)
    }

    // The headword of an imported card, in a voice of the device for the language of its deck, else
    // not at all: also a deck of a shipped language.
    fun speakImported(w: Word) {
        val text = spokenHeadword(w.cyr)
        val tag = w.importedLearned!!
        lastLanguage = tag
        heard?.invoke(text)
        utter(text, tag, true)
    }

    private fun utter(cyr: String, lang: String, local: Boolean) {
        connect()
        val t = tts
        if (t == null || !ready) {
            pending = { utter(cyr, lang, local) }
            return
        }
        if (local || lang !in candidates) {
            val (v, latin) = onDevice(lang) ?: return
            // A voice of the tests is not the engine's.
            val engine = byName[v.name] ?: return
            if (named != v.name) {
                // Refused, the engine would say the text in the voice it had, maybe one of a server.
                if (t.setVoice(engine) != TextToSpeech.SUCCESS) {
                    refresh()
                    return
                }
                named = v.name
                speaking = engine.locale
            }
            t.speak(if (latin) Translit.toLatin(cyr) else cyr, TextToSpeech.QUEUE_FLUSH, null, "w")
            return
        }
        val (loc, latin) = if (lang == Decks.current.target) {
            (voice.value ?: return) to latinOnly
        } else {
            voiceFor(t, lang) ?: return
        }
        if (loc != speaking || named != null) {
            t.language = loc
            speaking = loc
            named = null
        }
        t.speak(if (latin) Translit.toLatin(cyr) else cyr, TextToSpeech.QUEUE_FLUSH, null, "w")
    }
}
