package org.kostja.reci.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

object Prefs {
    private lateinit var sp: SharedPreferences

    // Bumped on every change so that Compose readers recompose.
    val version = mutableIntStateOf(0)

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    }

    private fun changed() {
        version.intValue++
    }

    private fun bool(key: String, def: Boolean): Boolean {
        version.intValue
        return sp.getBoolean(key, def)
    }

    private fun int(key: String, def: Int): Int {
        version.intValue
        return sp.getInt(key, def)
    }

    private fun long(key: String, def: Long): Long {
        version.intValue
        return sp.getLong(key, def)
    }

    private fun setBool(key: String, v: Boolean) {
        sp.edit { putBoolean(key, v) }
        changed()
    }

    private fun setInt(key: String, v: Int) {
        sp.edit { putInt(key, v) }
        changed()
    }

    private fun setLong(key: String, v: Long) {
        sp.edit { putLong(key, v) }
        changed()
    }

    // The deck in use (Decks); a first start picks one by the phone's language. Earlier users
    // learned the first deck before there was a choice.
    var deck: String
        get() {
            version.intValue
            return sp.getString("deck", null) ?: (if (sp.contains("current_key")) Decks.FIRST else Decks.guess())
                .also { d -> sp.edit { putString("deck", d) } }
        }
        set(v) {
            sp.edit { putString("deck", v) }
            changed()
        }

    // The interface language: "ru", "sr" or "en". A first start takes the phone's; an earlier
    // user keeps the native language of the deck, which the interface spoke before there was a
    // choice. Once stored, it changes only in the settings.
    var uiLang: String
        get() {
            version.intValue
            sp.getString("ui_lang", null)?.takeIf { it.isNotEmpty() }?.let { return it }
            val earlier = sp.all.keys.any { it == "current_key" || it.endsWith(".current_key") }
            return (if (earlier) Decks.current.native else Decks.guessUi()).also { l -> sp.edit { putString("ui_lang", l) } }
        }
        set(v) {
            sp.edit { putString("ui_lang", v) }
            changed()
        }

    var latinFirst: Boolean
        get() = bool("latin_first", false)
        set(v) = setBool("latin_first", v)

    var showBothScripts: Boolean
        get() = bool("show_both", true)
        set(v) = setBool("show_both", v)

    var lockEnabled: Boolean
        get() = bool("lock_enabled", false)
        set(v) = setBool("lock_enabled", v)

    var skipDuringCalls: Boolean
        get() = bool("skip_calls", true)
        set(v) = setBool("skip_calls", v)

    var newWordEachTime: Boolean
        get() = bool("new_each_time", false)
        set(v) = setBool("new_each_time", v)

    var pausedUntil: Long
        get() = long("paused_until", 0)
        set(v) = setLong("paused_until", v)

    var autoSpeak: Boolean
        get() = bool("auto_speak", false)
        set(v) = setBool("auto_speak", v)

    // 0: learning (word hidden only while it is being recalled), 1: translation only,
    // 2: word only (translation hidden until tapped).
    var cardMode: Int
        get() = int("card_mode", if (sp.getBoolean("slide_mode", false)) 2 else 0)
        set(v) = setInt("card_mode", v)

    // How many words are learned at the same time.
    var activeSize: Int
        get() = int("active_size", 20)
        set(v) = setInt("active_size", v)

    // Cards shown so far; decides when an article or a check comes up.
    val cardCount: Int
        get() = sp.getInt(Decks.scoped("card_count"), 0)

    fun bumpCardCount() = sp.edit { putInt(Decks.scoped("card_count"), cardCount + 1) }

    var useMarks: Boolean
        get() = bool("use_marks", true)
        set(v) = setBool("use_marks", v)

    var reviewNotification: Boolean
        get() = bool("review_notification", false)
        set(v) = setBool("review_notification", v)

    // The long-press hint is shown on the 1st, 10th and 30th «Знаю» given to a new word, until
    // it is closed or the long press is used once.
    var hintDone: Boolean
        get() = bool("hint_done", false)
        set(v) = setBool("hint_done", v)

    fun hintAfterNewKnown(): Boolean {
        if (hintDone) return false
        val n = sp.getInt("new_known_count", 0) + 1
        sp.edit { putInt("new_known_count", n) }
        if (n >= 30) hintDone = true
        return n == 1 || n == 10 || n == 30
    }

    // Where the starred cards are is told on the first star, and once more on a star three days
    // later at the earliest: by then the first hint may be forgotten. Never after that.
    fun favHintNow(now: Long = System.currentTimeMillis()): Boolean {
        val shown = sp.getInt("fav_hints", 0)
        if (shown >= 2 || shown == 1 && now - sp.getLong("fav_hint_at", 0L) < FAV_HINT_GAP) return false
        sp.edit {
            putInt("fav_hints", shown + 1)
            if (shown == 0) putLong("fav_hint_at", now)
        }
        return true
    }

    const val FAV_HINT_GAP = 3 * 24 * 3600 * 1000L

    // Settings → How to use → Show the hints again: the hints of the tutorial and the two older
    // ones, on the hold of «Знаю» and on where the starred cards are, come again from the start.
    fun showHintsAgain() {
        sp.edit { putBoolean("hint_done", false).putInt("new_known_count", 0).putInt("fav_hints", 0).putLong("fav_hint_at", 0L) }
        tutorial = Tutorial.resetHints(tutorial)
    }

    var reviewKnown: Boolean
        get() = bool("review_known", true)
        set(v) = setBool("review_known", v)

    // The search as left last time: the letters a phone keyboard lacks pulled out or hidden, the
    // direction, the types of cards and the text.
    var searchKeys: Boolean
        get() = bool("search_keys", true)
        set(v) = setBool("search_keys", v)

    // The choice of an older version, words or their translations: read while searchDir is unset,
    // null when never made.
    val searchByMeaning: Boolean?
        get() {
            version.intValue
            return if (sp.contains("search_by_meaning")) sp.getBoolean("search_by_meaning", false) else null
        }

    // The language of a query, "" for either; null until chosen (SearchCore.effectiveDir).
    var searchDir: String?
        get() {
            version.intValue
            return sp.getString("search_dir", null)
        }
        set(v) {
            sp.edit { if (v == null) remove("search_dir") else putString("search_dir", v) }
            changed()
        }

    // The types of cards left out of the search, names parted by commas (SearchCore.offTypes).
    var searchOff: String
        get() {
            version.intValue
            return sp.getString("search_off", "") ?: ""
        }
        set(v) {
            sp.edit { putString("search_off", v) }
            changed()
        }

    // Whether the text of the cards is searched too: their translations, examples and notes.
    var searchInText: Boolean
        get() = bool("search_in_text", false)
        set(v) = setBool("search_in_text", v)

    // The current card, drawn at once on a cold start while the dictionary loads.
    val snapshot: String?
        get() = sp.getString(Decks.scoped("snapshot"), null)

    // 0: full accentuation (ку̏ћа), 1: stressed syllable only (ку́ћа), 2: none.
    var accentMode: Int
        get() = int("accent_mode", 1)
        set(v) = setInt("accent_mode", v)

    // With full accentuation a tap on the headword explains the marks.
    var accentKey: Boolean
        get() = bool("accent_key", true)
        set(v) = setBool("accent_key", v)

    // The palette of ui/Theme.kt. The versions before Авто and Своя read only this, so it always
    // names one of the eight: Липа for Авто, the nearest palette for Своя.
    val theme: Int
        get() = int("theme", 2)

    // "auto" follows the system between Липа and Шума, "custom" is Своя тема, anything else, a
    // mode of a later version too, the palette of theme. A phone that never picked a theme gets
    // auto; one that picked a palette before there were modes keeps it.
    val themeMode: String
        get() {
            version.intValue
            return sp.getString("theme_mode", null) ?: if (sp.contains("theme")) "palette" else "auto"
        }

    // Своя тема as last applied: its base and its colours, "#RRGGBB", which are null before.
    val customDark: Boolean
        get() = bool("custom_dark", false)

    val customColors: List<String?>
        get() {
            version.intValue
            return CUSTOM_COLORS.map { sp.getString(it, null) }
        }

    private val CUSTOM_COLORS = listOf("custom_bg", "custom_card", "custom_accent", "custom_word")

    fun pickTheme(mode: String, theme: Int) {
        sp.edit { putString("theme_mode", mode).putInt("theme", theme) }
        changed()
    }

    fun saveCustomTheme(dark: Boolean, colors: List<String>, theme: Int) {
        sp.edit {
            putString("theme_mode", "custom").putInt("theme", theme).putBoolean("custom_dark", dark)
            CUSTOM_COLORS.zip(colors).forEach { (key, c) -> putString(key, c) }
        }
        changed()
    }

    var wordSize: Int
        get() = int("word_size", 42)
        set(v) = setInt("word_size", v)

    var order: Order
        get() = Order.entries.getOrElse(int("order", 0)) { Order.SEQ }
        set(v) = setInt("order", v.ordinal)

    val shuffleSeed: Long
        get() = long(Decks.scoped("shuffle_seed"), 1)

    val position: Int
        get() = int(Decks.scoped("position"), 0)

    val currentKey: String?
        get() {
            version.intValue
            return sp.getString(Decks.scoped("current_key"), null)
        }

    // One write and one recomposition per step; the snapshot always matches the key.
    fun setCurrent(position: Int, key: String?, snapshot: String?, seed: Long? = null) {
        sp.edit {
            putInt(Decks.scoped("position"), position)
            putString(Decks.scoped("current_key"), key)
            putString(Decks.scoped("snapshot"), snapshot)
            if (seed != null) putLong(Decks.scoped("shuffle_seed"), seed)
        }
        changed()
    }

    // Level ids "L1".."L5", topic ids "T:<code>", my-list ids "M:<name>".
    var categories: Set<String>
        get() {
            version.intValue
            val stored = sp.getStringSet(Decks.scoped("categories"), null)
            // The phrase, comparison and note sections arrived later; switch them on once.
            if (stored != null && !sp.getBoolean(Decks.scoped("sections_added"), false)) {
                val withSections = stored + Labels.sections.keys
                sp.edit { putStringSet(Decks.scoped("categories"), withSections).putBoolean(Decks.scoped("sections_added"), true) }
                return withSections
            }
            return stored?.toSet() ?: (setOf("L3", "L4") + Labels.sections.keys)
        }
        set(v) {
            // A choice made in this version already knows about the sections.
            sp.edit { putStringSet(Decks.scoped("categories"), v).putBoolean(Decks.scoped("sections_added"), true) }
            changed()
        }

    val todayCount: Int
        get() = int("today_count", 0)

    // The answer to the card on screen with the progress it was given on, as JSON; "" when none.
    var pendingAnswer: String
        get() = sp.getString(Decks.scoped("pending_answer"), "") ?: ""
        set(v) = sp.edit { putString(Decks.scoped("pending_answer"), v) }

    // The app version whose news the user was last shown (WhatsNew).
    var whatsNewSeen: String?
        get() = sp.getString("whats_new_seen", null)
        set(v) = sp.edit { putString("whats_new_seen", v) }

    // The screens of a first start (Intro). Without the keys nothing is asked or offered.
    var intro: Intro.State
        get() = Intro.State(bool("pair_asked", true), int("lock_offer_left", 0), long("lock_offer_at", 0))
        set(v) {
            sp.edit { putBoolean("pair_asked", v.pairAsked).putInt("lock_offer_left", v.offerLeft).putLong("lock_offer_at", v.offerAt) }
            changed()
        }

    // Once per device, before anything stores a deck or a card: a phone without them is a new
    // user, one with them an update from a version without the intro.
    fun beginIntro() {
        if (sp.contains("lock_offer_left")) return
        val earlier = sp.all.keys.any { it == "deck" || it == "whats_new_seen" || it == "current_key" || it.endsWith(".current_key") }
        intro = Intro.begin(fresh = !earlier)
        if (!earlier) latinFirst = Decks.guessLatin()
    }

    // The in-app tutorial (Tutorial), kept on this device only: a progress file does not bring
    // its hints back. Without the key nothing is shown, so tests that clear the settings see none.
    var tutorial: Tutorial.State?
        get() {
            version.intValue
            return sp.getString("tutorial", null)?.let { Tutorial.State.fromJson(it) }
        }
        set(v) {
            sp.edit { if (v == null) remove("tutorial") else putString("tutorial", v.toJson()) }
            changed()
        }

    // Once per device, on the first start of a version with the tutorial.
    fun beginTutorial() {
        if (!sp.contains("tutorial")) tutorial = Tutorial.begin(Tutorial.today())
    }

    // The tours done (Tours), kept on this device only, as the tutorial of 2.8 was. Without the
    // key no tour comes, so tests that clear the settings see none.
    var tours: Tours.State?
        get() {
            version.intValue
            return sp.getString("tours", null)?.let { Tours.State.fromJson(it) }
        }
        set(v) {
            sp.edit { if (v == null) remove("tours") else putString("tours", v.toJson()) }
            changed()
        }

    // Once per device, on the first start of a version with the tours: the card tour waits, as
    // for a new user. The state of the tour, the hints and the invitation of 2.8 goes.
    fun beginTours() {
        if (sp.contains("tours")) return
        sp.edit {
            putString("tours", Tours.State(emptySet()).toJson())
            for (k in listOf("tutorial", "hint_done", "new_known_count", "fav_hints", "fav_hint_at")) remove(k)
        }
        changed()
    }

    // The showing counted last, "<key>#<card number>": the lock card and the app show the same
    // card, and a showing must count once.
    val lastShown: String
        get() = sp.getString(Decks.scoped("last_shown"), "") ?: ""

    fun countShown(today: Int, showing: String) {
        val n = if (sp.getInt("today_date", 0) == today) sp.getInt("today_count", 0) + 1 else 1
        sp.edit {
            putInt("today_date", today)
            putInt("today_count", n)
            putString(Decks.scoped("last_shown"), showing)
        }
        changed()
    }

    // Settings that mean the same in the web version, under its names. Lock screen settings
    // stay on the device: they depend on permissions granted there.
    private val portable get() = listOf(
        "latinFirst" to "latin_first", "showBothScripts" to "show_both", "autoSpeak" to "auto_speak",
        "useMarks" to "use_marks", "reviewKnown" to "review_known", "hintDone" to "hint_done",
        "cardMode" to "card_mode", "activeSize" to "active_size", "cardCount" to Decks.scoped("card_count"),
        "accentMode" to "accent_mode", "accentKey" to "accent_key", "theme" to "theme", "wordSize" to "word_size", "order" to "order",
        "newKnownCount" to "new_known_count", "shuffleSeed" to Decks.scoped("shuffle_seed"), "uiLang" to "ui_lang",
        "themeMode" to "theme_mode", "customDark" to "custom_dark", "customBg" to "custom_bg", "customCard" to "custom_card",
        "customAccent" to "custom_accent", "customWord" to "custom_word",
        "searchKeys" to "search_keys", "searchByMeaning" to "search_by_meaning", "searchDir" to "search_dir",
        "searchOff" to "search_off", "searchInText" to "search_in_text",
    )

    fun exportJson(): JSONObject {
        val o = JSONObject()
        for ((name, key) in portable) {
            when (val v = sp.all[key]) {
                is Boolean, is Int, is Long, is String -> o.put(name, v)
            }
        }
        o.put("categories", JSONArray(categories.sorted()))
        return o
    }

    fun importJson(o: JSONObject) {
        sp.edit {
            for ((name, key) in portable) {
                when (val v = o.opt(name)) {
                    is Boolean -> putBoolean(key, v)
                    is String -> putString(key, v)
                    is Number -> if (key == Decks.scoped("shuffle_seed")) putLong(key, v.toLong()) else putInt(key, v.toInt())
                }
            }
            // A file of a version without modes, or of the web one that never had one picked: its
            // theme is the palette picked, or Липа, the default then, which now stands for Авто. A
            // file without a theme never had one picked and gets the Липа of Авто as well.
            if (o.opt("themeMode") !is String) {
                val auto = o.optInt("theme", 2) == 2
                putString("theme_mode", if (auto) "auto" else "palette")
                if (auto) putInt("theme", 2)
            }
            // A file that never chose a direction reads its older choice of translations, if any,
            // and not one left on this phone.
            if (o.opt("searchDir") !is String) {
                remove("search_dir")
                if (o.opt("searchByMeaning") !is Boolean) remove("search_by_meaning")
            }
            o.optJSONArray("categories")?.let { a ->
                putStringSet(Decks.scoped("categories"), (0 until a.length()).map { a.getString(it) }.toSet())
                putBoolean(Decks.scoped("sections_added"), true)
            }
        }
        changed()
    }

    private fun inTarget(s: String) = if (latinFirst && Decks.current.target == "sr") Translit.toLatin(s) else s
    private fun inNative(s: String) = if (latinFirst && Decks.current.serbianInNative) Translit.toLatin(s) else s

    // Text in the language learned: Serbian in the script the user reads first.
    fun primary(cyr: String) = Translit.mixed(cyr, ::inTarget, ::inNative)

    // Text in the user's own language: a translation, a note, a grammar label.
    fun native(text: String) = Translit.mixed(text, ::inNative, ::inTarget)

    // Serbian text that may carry stress marks: an example, a note.
    fun marked(text: String) = Accents.show(text, accentMode)

    // A word a card refers to, stressed as given or as on its own card.
    fun linked(word: String, acc: String = "") =
        primary(acc.ifEmpty { null }?.let { marked(it) } ?: Repo.wordByCyr(word)?.acc?.ifEmpty { null }?.let { marked(it) } ?: word)

    fun headword(w: Word): String {
        // A note's title is in the user's language.
        if (w.pos == "note") return native(w.cyr)
        return primary(if (w.acc.isEmpty()) w.cyr else Accents.show(w.acc, accentMode))
    }

    fun secondary(cyr: String): String? {
        if (!showBothScripts || Decks.current.target != "sr") return null
        return if (latinFirst) cyr else Translit.toLatin(cyr)
    }
}
