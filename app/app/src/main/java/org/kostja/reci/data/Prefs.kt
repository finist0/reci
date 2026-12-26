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
        upgradeWays()
    }

    // The way of answering chosen in 2.25 or before, in its three settings. The new one is written
    // and they go in one write of the file: a start cut short finds all of them again, or none.
    private val oldWays = listOf("type_answer", "letter_tiles", "letter_snake")
    private fun upgradeWays() {
        if (oldWays.none(sp::contains)) return
        val (typing, tiles, snake) = oldWays.map { sp.getBoolean(it, false) }
        sp.edit {
            if (!sp.contains("answer_ways")) putString("answer_ways", AnswerWays.upgraded(typing, tiles, snake))
            for (key in oldWays) remove(key)
        }
    }

    // The settings of a progress file, which may be of such a version too.
    private fun withWays(o: JSONObject): JSONObject {
        if (o.has("answerWays") || listOf("typeAnswer", "letterTiles", "letterSnake").none(o::has)) return o
        return JSONObject(o.toString()).put("answerWays", AnswerWays.upgraded(o.optBoolean("typeAnswer"), o.optBoolean("letterTiles"), o.optBoolean("letterSnake")))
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
            if (!Decks.pairsReady) {
                return sp.getString("deck", null) ?: (if (sp.contains("current_key")) Decks.FIRST else Decks.guess())
                    .also { id -> sp.edit { putString("deck", id) } }
            }
            val learned = sp.getString("learned_tag", null)
            val translation = sp.getString("translation_tag", null)
            val saved = Decks.available.firstOrNull { it.target == learned && it.native == translation }
            // An older app can change or remove the legacy key between launches.
            if (saved != null && (sp.getString("deck", null) == if (saved.words.isEmpty()) sp.getString("last_builtin", null) else saved.id)) return saved.id
            val legacy = sp.getString("deck", null) ?: if (sp.contains("current_key")) Decks.FIRST else Decks.guess()
            // Restore publishes route preferences before the in-memory catalogue.
            // A settings read in that interval must leave the restored pair intact.
            if (saved == null && learned != null && translation != null && legacy == sp.getString("last_builtin", null)) return legacy
            val d = Decks.all.firstOrNull { it.id == legacy } ?: Decks.all.first()
            sp.edit { putString("deck", d.id); putString("learned_tag", d.target); putString("translation_tag", d.native) }
            return d.id
        }
        set(v) {
            val d = Decks.available.firstOrNull { it.id == v } ?: return
            val previous = Decks.current
            sp.edit {
                if (previous.target in Decks.privateTargets) putString("translation_for." + previous.target,previous.native)
                putString("learned_tag", d.target)
                putString("translation_tag", d.native)
                if (d.target in Decks.privateTargets) putString("translation_for." + d.target,d.native)
                if (d.words.isNotEmpty()) putString("deck", d.id) else putString("last_builtin", sp.getString("deck", null))
            }
            changed()
        }

    fun pickLearned(target: String): Deck {
        val saved = if (target in Decks.privateTargets) sp.getString("translation_for.$target",null) else null
        val native = saved?.takeIf { it in Decks.natives(target) } ?: Decks.current.native
        return Decks.pick(target,native)
    }

    // The interface language: "ru", "sr" or "en". A first start takes the phone's; an earlier
    // user keeps the native language of the deck, which the interface spoke before there was a
    // choice. Once stored, it changes only in the settings.
    var uiLang: String
        get() {
            version.intValue
            sp.getString("ui_lang", null)?.takeIf { it.isNotEmpty() }?.let { return it }
            val earlier = sp.all.keys.any { it == "current_key" || it.endsWith(".current_key") }
            val supported = Decks.current.native in setOf("ru","sr","en")
            return (if (earlier && supported) Decks.current.native else Decks.guessUi()).also { l -> sp.edit { putString("ui_lang", l) } }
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

    internal val studyClock: Long get() = clock(Decks.current)

    internal fun clock(deck: Deck): Long {
        val wide = sp.getLong(Decks.scoped("wide_card_count",deck),0L)
        if (wide > Int.MAX_VALUE) return wide
        return sp.getInt(Decks.scoped("card_count",deck),0).toLong()
    }

    internal fun clearMovedCursor(tag: String, moved: Set<String>) {
        val deck = Deck("",tag,"","","")
        fun key(name: String) = Decks.scoped(name,deck)
        val current = sp.getString(key("current_key"),null)
        val pending = sp.getString(key("pending_answer"),null)
        sp.edit {
            if (current in moved) {
                remove(key("current_key")); remove(key("snapshot")); remove(key("position"))
            }
            if (pending != null && runCatching { JSONObject(pending).optString("key") }.getOrNull() in moved) remove(key("pending_answer"))
        }
    }

    internal fun languageCount(tag: String): Int {
        val deck = Deck("",tag,"","","")
        return sp.getInt(Decks.scoped("card_count",deck),0)
    }

    fun bumpCardCount() = sp.edit {
        if (studyClock >= Int.MAX_VALUE) {
            putLong(Decks.scoped("wide_card_count"),studyClock+1)
        } else putInt(Decks.scoped("card_count"),cardCount+1)
    }

    // The ways of answering that are on where a card hides the word (AnswerWays).
    var answerWays: String
        get() {
            version.intValue
            return sp.getString("answer_ways", null) ?: AnswerWays.Way.BUTTONS.id
        }
        set(v) {
            sp.edit { putString("answer_ways", v) }
            changed()
        }

    // The turns of those ways. They are of this phone alone and in no progress file. A card takes its
    // turn while it is composed, so a write must not compose anything again.
    var answerTurns: AnswerWays.Turns
        get() = sp.getString("answer_turns", null)?.let(AnswerWays.Turns::fromJson) ?: AnswerWays.Turns()
        set(v) = sp.edit { putString("answer_turns", v.toJson()) }

    var useMarks: Boolean
        get() = bool("use_marks", true)
        set(v) = setBool("use_marks", v)

    var reviewNotification: Boolean
        get() = bool("review_notification", false)
        set(v) = setBool("review_notification", v)

    var reviewKnown: Boolean
        get() = bool("review_known", true)
        set(v) = setBool("review_known", v)

    // The search as left last time: the letters a phone keyboard lacks pulled out or hidden, the
    // direction, the types of cards and the text.
    var searchKeys: Boolean
        get() = bool("search_keys", true)
        set(v) = setBool("search_keys", v)

    // Whether the keyboard comes up with the search: false once the user put it away there, true
    // once they called it again.
    var searchIme: Boolean
        get() = bool("search_ime", true)
        set(v) = setBool("search_ime", v)

    // The deck of the pair of languages searched, null for the one learned (Decks.searched).
    var searchPair: String?
        get() {
            version.intValue
            return sp.getString("search_pair", null)
        }
        set(v) {
            sp.edit { if (v == null) remove("search_pair") else putString("search_pair", v) }
            changed()
        }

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

    // "auto" follows the system between Липа and Шума, anything else, a mode of a later version
    // too, the palette of theme. So does "custom", Своя тема of the versions up to 2.14: its
    // colours are no longer read, and theme holds the palette nearest to them. A phone that never picked a theme gets
    // the fir branch in the season of snow and auto the rest of the year; one that picked a
    // palette before there were modes keeps it.
    val themeMode: String
        get() {
            version.intValue
            return sp.getString("theme_mode", null) ?: when {
                sp.contains("theme") -> "palette"
                Season.current() != Season.NONE -> WINTER_DEFAULT
                else -> "auto"
            }
        }

    // The winter theme a phone that never picked one gets in winter: Еловая ветка.
    const val WINTER_DEFAULT = "winter-fir"

    fun pickTheme(mode: String, theme: Int) {
        sp.edit { putString("theme_mode", mode).putInt("theme", theme) }
        changed()
    }

    var wordSize: Int
        get() = int("word_size", FontSize.DEFAULT)
        set(v) = setInt("word_size", v)

    // How much a winter theme blurs its picture under the card, 0..100 (Glass).
    var glassBlur: Int
        get() = int("glass_blur", Glass.DEFAULT)
        set(v) = setInt("glass_blur", v)

    // How dark the tint of the winter card is, 0..100 (GlassDim).
    var glassDim: Int
        get() = int("glass_dim", GlassDim.DEFAULT)
        set(v) = setInt("glass_dim", v)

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

    internal fun legacyCourseEdited(deck: Deck) =
        sp.contains(Decks.scoped("course_snapshot", deck)) &&
            sp.getStringSet(Decks.scoped("course_snapshot", deck), null) != categories

    // What «Учить только их» in the favourites replaced: the sections learned before, for each
    // pair under its native language. A course that all pairs of a language share has its own
    // under "".
    internal fun favBefore(deck: Deck, native: String): Set<String> {
        val ids = favBefores(deck).optJSONArray(native) ?: return emptySet()
        return (0 until ids.length()).map { ids.getString(it) }.toSet()
    }

    private fun favBefores(deck: Deck) = JSONObject(sp.getString(Decks.scoped("fav_before",deck),null) ?: "{}")

    // The main thread and the one that writes the library both come here.
    @Synchronized
    internal fun keepFavBefore(deck: Deck, native: String, ids: Set<String>) {
        val all = favBefores(deck).put(native,JSONArray(ids.toList()))
        sp.edit { putString(Decks.scoped("fav_before",deck),all.toString()) }
        changed()
    }

    internal fun saveShippedCategories(deck: Deck, ids: Set<String>) {
        val shipped = ids.filterNot { it.startsWith("S:") }.toSet()
        val defaults = setOf("L3","L4") + Labels.sections.keys
        val previous = sp.getStringSet(Decks.scoped("categories", deck), null) ?: defaults
        val projection = when {
            ids.isEmpty() || shipped.isNotEmpty() -> shipped
            else -> previous
        }
        sp.edit {
            putStringSet(Decks.scoped("course_snapshot", deck),projection)
            putStringSet(Decks.scoped("categories", deck),projection)
            putBoolean(Decks.scoped("sections_added", deck), true)
        }
        if (ids.isEmpty() || shipped.isNotEmpty()) keepFavBefore(deck,"",favBefore(deck,deck.native))
    }

    // The cards shown on a day (Repo.today): the count kept is that of the day of the last one.
    fun shownOn(day: Int): Int = if (int("today_date", 0) == day) int("today_count", 0) else 0

    // The journal of the language learned. A language has none until its first answer; a pair that
    // does not read is none as well.
    internal fun studyJournal(deck: Deck = Decks.current): StudyDays.Journal? {
        val saved = sp.all
        val from = saved[Decks.scoped("study_days_from", deck)] as? Int ?: return null
        val days = (saved[Decks.scoped("study_days", deck)] as? String ?: return null).split(',').map { it.toLongOrNull() ?: return null }
        return StudyDays.Journal(days, from.toLong())
    }

    // The main thread answers, another one resets.
    @Synchronized
    internal fun keepStudyDay(day: Long, records: Set<Long>, begun: Boolean, deck: Deck = Decks.current) {
        val kept = studyJournal(deck)
        if (kept != null && kept.days.last() == day && kept.from <= day) return
        sp.edit { putStudyDays(this, StudyDays.answered(kept, day, records, begun), deck) }
        changed()
    }

    // The journal of a file takes the place of the one here; none leaves none.
    @Synchronized
    internal fun replaceStudyDays(journal: StudyDays.Journal?) {
        sp.edit { putStudyDays(this, journal, Decks.current) }
        changed()
    }

    private fun putStudyDays(edit: SharedPreferences.Editor, journal: StudyDays.Journal?, deck: Deck) {
        val days = Decks.scoped("study_days", deck)
        val from = Decks.scoped("study_days_from", deck)
        if (journal == null) edit.remove(days).remove(from)
        else edit.putString(days, journal.days.joinToString(",")).putInt(from, journal.from.toInt())
    }

    // The answer to the card on screen with the progress it was given on, as JSON; "" when none.
    internal fun restorePending(deck: Deck, card: String, previous: String) {
        val slot = Decks.scoped("pending_answer",deck)
        val pending = sp.getString(slot,"").orEmpty()
        if (runCatching { JSONObject(pending).optString("key") }.getOrNull() == card ||
            (pending.isEmpty() && sp.getString(Decks.scoped("current_key",deck),null) == card)) {
            sp.edit { putString(slot,previous) }
        }
    }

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

    // The tours done (Tours), kept out of the progress file, as the tutorial of 2.8 was: an
    // import does not bring them back (Auto Backup does, with the other settings). Without the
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

    fun countShown(today: Int, showing: String, deck: Deck = Decks.current) {
        val n = if (sp.getInt("today_date", 0) == today) sp.getInt("today_count", 0) + 1 else 1
        sp.edit {
            putInt("today_date", today)
            putInt("today_count", n)
            putString(Decks.scoped("last_shown",deck), showing)
        }
        changed()
    }

    // Settings that mean the same in the web version, under its names. Lock screen settings
    // stay on the device: they depend on permissions granted there. The hint settings of 2.8
    // (hintDone, newKnownCount), the switch of the seasonal look of 2.11..2.14 (seasonal) and the
    // colours of Своя тема up to 2.14 (customDark, customBg, customCard, customAccent,
    // customWord) are gone: a file that has them loads, and they are left out.
    private fun portable(deck: Deck = Decks.current) = listOf(
        "latinFirst" to "latin_first", "showBothScripts" to "show_both", "autoSpeak" to "auto_speak",
        "useMarks" to "use_marks", "answerWays" to "answer_ways", "reviewKnown" to "review_known",
        "cardMode" to "card_mode", "activeSize" to "active_size", "cardCount" to Decks.scoped("card_count",deck),
        "accentMode" to "accent_mode", "accentKey" to "accent_key", "theme" to "theme", "wordSize" to "word_size", "glassBlur" to "glass_blur", "glassDim" to "glass_dim", "order" to "order",
        "shuffleSeed" to Decks.scoped("shuffle_seed",deck), "uiLang" to "ui_lang",
        "themeMode" to "theme_mode",
        "searchKeys" to "search_keys", "searchByMeaning" to "search_by_meaning", "searchDir" to "search_dir",
        "searchOff" to "search_off", "searchInText" to "search_in_text", "searchIme" to "search_ime",
        "searchPair" to "search_pair",
    )

    internal fun backupRoute(): JSONObject {
        val current = Decks.current
        val translations = JSONObject()
        for ((key,value) in sp.all) if (key.startsWith("translation_for.") && value is String)
            translations.put(key.removePrefix("translation_for."),value)
        return JSONObject().put("learned",current.target).put("translation",current.native).put("translations",translations)
    }

    internal fun restoreRoute(route: JSONObject, pairs: Set<LanguagePair>, tags: Set<String>) {
        val active = LanguagePair(route.getString("learned"),route.getString("translation"))
        val all = Decks.all
        val edit = sp.edit()
        if (active in pairs || all.any { it.pair == active }) {
            val shipped = all.find { it.pair == active }
            val fallback = shipped?.id ?: sp.getString("deck",null)?.takeIf { id -> all.any { it.id == id } } ?: Decks.FIRST
            edit.putString("deck",fallback).putString("last_builtin",fallback)
                .putString("learned_tag",active.learned).putString("translation_tag",active.translation)
        }
        val chosen = route.optJSONObject("translations")
        for (tag in tags) {
            val next = chosen?.optString(tag)?.takeIf { LanguagePair(tag,it) in pairs || all.any { d -> d.target == tag && d.native == it } }
            edit.putString("translation_for.$tag",next)
        }
        check(edit.commit())
    }

    internal fun scopeJson(deck: Deck): JSONObject {
        val output = JSONObject()
        for ((name,key) in portable(deck)) sp.all[key]?.let { output.put(name,it) }
        val count = clock(deck)
        if (count > Int.MAX_VALUE) output.put("cardCount",count)
        val saved = sp.getStringSet(Decks.scoped("categories",deck),null)
        val categories = if (saved == null || !sp.getBoolean(Decks.scoped("sections_added",deck),false))
            (saved ?: setOf("L3","L4")) + Labels.sections.keys else saved
        output.put("categories",JSONArray(categories.filterNot { it.startsWith("S:") }.sorted()))
        return output
    }

    private fun routeKeys(deck: Deck) = listOf("deck","last_builtin","learned_tag","translation_tag","translation_for."+deck.target)
    private fun backupKeys(deck: Deck) = portable(deck).map { it.second } + listOf("categories","sections_added",
        "wide_card_count","position","snapshot","current_key","last_shown","pending_answer","course_snapshot","fav_before","study_days","study_days_from").map { Decks.scoped(it,deck) }

    internal fun previousScope(deck: Deck): JSONObject {
        val data = JSONObject()
        for (key in backupKeys(deck) + routeKeys(deck)) {
            val value = sp.all[key] ?: continue
            data.put(key,when (value) {
                is Set<*> -> JSONArray(value.toList())
                is Long -> JSONObject().put("long",value)
                else -> value
            })
        }
        return data
    }

    internal fun undoScope(deck: Deck, previous: JSONObject) {
        val edit = sp.edit()
        // A restore that 2.25 began and this version undoes kept the settings of 2.25.
        if (!previous.has("answer_ways") && oldWays.any(previous::has)) {
            val (typing, tiles, snake) = oldWays.map { previous.optBoolean(it) }
            previous.put("answer_ways", AnswerWays.upgraded(typing, tiles, snake))
        }
        for (key in backupKeys(deck) + routeKeys(deck)) when (val v = previous.opt(key)) {
            null -> edit.remove(key)
            is JSONObject -> edit.putLong(key,v.getLong("long"))
            is Number -> edit.putInt(key,v.toInt())
            is Boolean -> edit.putBoolean(key,v)
            is String -> edit.putString(key,v)
            is JSONArray -> edit.putStringSet(key,(0 until v.length()).map { v.getString(it) }.toSet())
        }
        check(edit.commit())
    }

    internal fun restoreScope(deck: Deck, file: JSONObject, globals: Boolean, legacy: Boolean, journal: StudyDays.Journal?) {
        val data = withWays(file)
        val edit = sp.edit()
        val globalKeys = portable(deck).filter { it.first !in setOf("cardCount","shuffleSeed") }.map { it.second }
        val retained = if (legacy) portable(deck).map { it.second }.toSet() +
            setOf(Decks.scoped("categories",deck),Decks.scoped("sections_added",deck)) +
            (if (data.isNull("cardCount")) setOf(Decks.scoped("wide_card_count",deck)) else emptySet()) else emptySet()
        for (key in backupKeys(deck)) if (key !in retained && (globals || key !in globalKeys)) edit.remove(key)
        for ((name,key) in portable(deck)) {
            val v = data.opt(name)
            if (v == null || v == JSONObject.NULL) continue
            when (name) {
                "uiLang","themeMode","searchDir","searchOff","searchPair","answerWays" -> edit.putString(key,v as String)
                "latinFirst","showBothScripts","autoSpeak","useMarks","reviewKnown","accentKey",
                "searchKeys","searchByMeaning","searchInText","searchIme" -> edit.putBoolean(key,v as Boolean)
                "cardCount" -> {
                    val clock = (v as Number).toLong()
                    edit.putInt(key,clock.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                    if (clock > Int.MAX_VALUE) edit.putLong(Decks.scoped("wide_card_count",deck),clock)
                }
                "shuffleSeed" -> edit.putLong(key,(v as Number).toLong())
                else -> edit.putInt(key,(v as Number).toInt())
            }
        }
        if (legacy && data.opt("themeMode") !is String) {
            val auto = data.optInt("theme",2) == 2
            edit.putString("theme_mode",if (auto) "auto" else "palette")
            if (auto) edit.putInt("theme",2)
        }
        if (legacy && data.opt("searchDir") !is String) {
            edit.remove("search_dir")
            if (data.opt("searchByMeaning") !is Boolean) edit.remove("search_by_meaning")
        }
        data.optJSONArray("categories")?.let { ids ->
            edit.putStringSet(Decks.scoped("categories",deck),(0 until ids.length()).map { ids.getString(it) }.filterNot { it.startsWith("S:") }.toSet())
            edit.putBoolean(Decks.scoped("sections_added",deck),true)
        }
        putStudyDays(edit,journal,deck)
        check(edit.commit())
        changed()
    }

    fun exportJson(): JSONObject {
        val o = JSONObject()
        for ((name, key) in portable()) {
            when (val v = sp.all[key]) {
                is Boolean, is Int, is Long, is String -> o.put(name, v)
            }
        }
        o.put("categories", JSONArray(categories.sorted()))
        return o
    }

    fun importJson(file: JSONObject) {
        val o = withWays(file)
        sp.edit {
            remove(Decks.scoped("fav_before"))
            for ((name, key) in portable()) {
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
            // A file of a phone that searched the deck learned names no pair.
            if (o.opt("searchPair") !is String) remove("search_pair")
            o.optJSONArray("categories")?.let { a ->
                putStringSet(Decks.scoped("categories"), (0 until a.length()).map { a.getString(it) }.toSet())
                putBoolean(Decks.scoped("sections_added"), true)
            }
        }
        changed()
    }

    private fun inTarget(s: String, d: Deck) = if (latinFirst && d.target == "sr") Translit.toLatin(s) else s
    private fun inNative(s: String, d: Deck) = if (latinFirst && d.serbianInNative) Translit.toLatin(s) else s

    // Text in the language learned: Serbian in the script the user reads first. d: the deck of
    // the card, another one for a card only looked at (ui/Shown.kt). braced: the parts in the
    // other language kept in { }, for the marks of the search (SearchCore.marks).
    fun primary(cyr: String, d: Deck = Decks.current, braced: Boolean = false) =
        Translit.mixed(cyr, { inTarget(it, d) }, { inNative(it, d).let { s -> if (braced) "{$s}" else s } })

    // Text in the user's own language: a translation, a note, a grammar label.
    fun native(text: String, d: Deck = Decks.current, braced: Boolean = false) =
        Translit.mixed(text, { inNative(it, d) }, { inTarget(it, d).let { s -> if (braced) "{$s}" else s } })

    // Serbian text that may carry stress marks: an example, a note.
    fun marked(text: String) = Accents.show(text, accentMode)

    // A word a card refers to, stressed as given or as on its own card.
    fun linked(word: String, acc: String = "", d: Deck = Decks.current, card: Word? = Repo.wordByCyr(word)) =
        primary(acc.ifEmpty { null }?.let { marked(it) } ?: card?.acc?.ifEmpty { null }?.let { marked(it) } ?: word, d)

    fun headword(w: Word, d: Deck = Decks.current, braced: Boolean = false): String {
        if (w.imported) return w.cyr
        // A note's title is in the user's language.
        if (w.pos == "note") return native(w.cyr, d, braced)
        return primary(if (w.acc.isEmpty()) w.cyr else Accents.show(w.acc, accentMode), d, braced)
    }

    fun secondary(cyr: String, d: Deck = Decks.current): String? {
        if (!showBothScripts || d.target != "sr") return null
        return if (latinFirst) cyr else Translit.toLatin(cyr)
    }
}
