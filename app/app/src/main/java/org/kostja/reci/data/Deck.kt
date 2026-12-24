package org.kostja.reci.data

import android.content.Context
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

// A pair of languages: the one learned (target) and the user's own (native), the language of
// the translations. Decks are listed in assets/decks.json, so a new pair needs data only.
data class LanguagePair(val learned: String, val translation: String)
internal data class LibrarySection(val id: String, val familyName: String, val name: String, val family: String)
internal data class LibraryCard(val id: String, val translation: String, val word: String, val meaning: String,
    val example: String, val gloss: String, val note: String, val progress: Progress?, val sections: Set<String>, val family: String)

data class Deck(val id: String, val target: String, val native: String, val words: String, val grammar: String) {
    val pair get() = LanguagePair(target, native)

    // The deck of words.json, which keeps the storage names it had before there were others.
    val isFirst: Boolean get() = id == Decks.FIRST

    // Progress belongs to the language learned, not to the deck: a Serbian word learned with
    // Russian translations stays learned with English ones. Keep the historical store aliases.
    val store: String get() = when (target) {
        "sr" -> "sr-ru"
        "ru" -> "ru-sr"
        else -> Decks.all.firstOrNull { it.target == target && it.words.isNotEmpty() }?.id
            ?: "language-" + target.toByteArray().joinToString("") { "%02x".format(it) }
    }

    internal val progressFilename: String get() {
        val name = if (store == Decks.FIRST) "progress.db" else "progress-$store.db"
        if (name.length + "-journal".length <= 255) return name
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(target.toByteArray())
        return "progress-tag-" + hash.joinToString("") { "%02x".format(it) } + ".db"
    }

    // Cyrillic in the translations that the script setting turns into Latin: Serbian ones, or
    // Serbian words quoted in translations into a language not written in Cyrillic.
    val serbianInNative: Boolean get() = native == "sr" || target == "sr" && native !in Decks.cyrillic
}

object Decks {
    fun sectionOnCard(selected: Set<String>, memberships: Set<String>): String? =
        memberships.filter { it in selected }.minOrNull() ?: selected.filterNot { it.startsWith("S:") }.minOrNull()

    const val FIRST = "sr-ru"
    internal val cyrillic = setOf("ru", "sr")
    private lateinit var ctx: Context

    fun init(c: Context) {
        ctx = c.applicationContext
        catalogue = null
        privateTargets = emptySet()
    }

    private val listed: List<Deck> by lazy {
        val a = JSONArray(ctx.assets.open("decks.json").bufferedReader().use { it.readText() })
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            Deck(it.getString("id"), it.getString("target"), it.getString("native"), it.getString("words"), it.optString("grammar"))
        }
    }

    // Tests set it to see a list of decks the app does not carry.
    internal var allOverride: List<Deck>? = null

    @Volatile private var catalogue: List<Deck>? = null

    val pairsReady get() = catalogue != null
    @Volatile internal var privateTargets: Set<String> = emptySet()
        private set

    internal fun refreshPairs(pairs: List<LanguagePair>) {
        privateTargets = pairs.map { it.learned }.toSet()
        val imported = pairs.filter { pair -> listed.none { it.pair == pair } }
            .map { (l,t) -> Deck("pair.$l.$t", l, t, "", "") }
        catalogue = if (imported.isEmpty()) listed else listed + imported
    }

    // Dictionary readers can open every deck in all from the shipped assets.
    val all: List<Deck> get() = allOverride ?: listed
    val available: List<Deck> get() = allOverride ?: catalogue ?: listed

    // The settings choose the language learned and the language of the translations, not a deck.
    val targets: List<String>
        get() = available.map { it.target }.distinct()

    fun natives(target: String) = available.filter { it.target == target }.map { it.native }

    // The deck of the two languages, else the first one of the language learned: a change of
    // the language learned keeps the translations where a deck has them.
    fun pick(target: String, native: String) =
        available.firstOrNull { it.target == target && it.native == native } ?: available.first { it.target == target }

    val current: Deck
        get() = available.firstOrNull { it.id == Prefs.deck } ?: all.first()

    // The deck of the pair of languages the search looks in: the one learned unless the user picked
    // another there, whose cards are only looked at.
    val searched: Deck get() = SearchCore.searchPair(Prefs.searchPair, current, all)

    // The pairs of languages the search offers: those of our decks, and the one learned.
    val searchPairs: List<Deck> get() = (all + current).distinctBy { it.id }

    // Serbian and the languages close to it.
    private val serbian = setOf("sr", "hr", "bs", "sh", "cnr", "mk", "sl")

    private val russianReaders = setOf("ru", "uk", "be")

    // A first start opens Serbian with Russian translations on a phone set to Russian, Ukrainian
    // or Belarusian, Russian for Serbs on one set to Serbian or a close language, and Serbian with
    // English translations elsewhere.
    fun guess(lang: String = Locale.getDefault().language): String {
        val id = when {
            lang in russianReaders -> FIRST
            lang in serbian -> "ru-sr"
            else -> "sr-en"
        }
        return if (all.any { it.id == id }) id else FIRST
    }

    // The interface language of a first start: the phone's, if the interface speaks it, and
    // Russian where the translations are Russian.
    fun guessUi(lang: String = Locale.getDefault().language) = when (lang) {
        in russianReaders -> "ru"
        in serbian -> "sr"
        else -> "en"
    }

    private val latinReaders = setOf("hr", "bs", "sl", "sh", "cnr")

    // A first start shows Serbian in Latin letters on a phone set to a language written in them.
    fun guessLatin(locale: Locale = Locale.getDefault()) =
        locale.language in latinReaders || locale.language == "sr" && locale.script == "Latn"

    // Storage names of what belongs to the language learned (Deck.store): the first deck keeps
    // the names it had before there were others.
    fun scoped(name: String, deck: Deck = current) = if (deck.store == FIRST) name else "${deck.store}.$name"

    // Storage names of what belongs to the deck alone, such as its dictionary patch.
    fun ownScoped(name: String, deck: Deck = current) = if (deck.isFirst) name else "${deck.id}.$name"

    fun howToSay() = t(
        when (current.target) {
            "ru" -> "Как сказать по-русски"
            "en" -> "Как сказать по-английски"
            else -> "Как сказать по-сербски"
        }
    )

    private fun langName(code: String, l: String) = I18n.tIn(
        l,
        when (code) {
            "sr" -> "сербский"
            "ru" -> "русский"
            "en" -> "английский"
            else -> Locale.forLanguageTag(code).getDisplayName(I18n.localeOf(l, Prefs.latinFirst)).ifBlank { code }
        },
    )

    // A language as an option of the settings, named in the interface language.
    fun name(code: String) = langName(code, I18n.lang).replaceFirstChar { it.titlecase() }

    // The values of Prefs.uiLang, in the order they are offered.
    val uiLangs = listOf("ru", "sr", "en")

    // An interface language named in itself, so that a user who cannot read the interface
    // finds their own.
    fun uiName(code: String) = when (code) {
        "ru" -> "Русский"
        "sr" -> if (Prefs.latinFirst) "Srpski" else "Српски"
        else -> "English"
    }

    // A word to show the font size and the stress marks on.
    val sample: String
        get() = when (current.target) {
            "ru" -> "сло́во"
            "en" -> "word"
            else -> "реч"
        }

    // How the stress setting looks: Serbian marks four accents, Russian only the place.
    val accentSamples: List<String>
        get() = if (current.target == "sr") listOf("ку̏ћа", "ку́ћа", "кућа") else listOf("доро́га", "дорога")

    // Search: a word in the user's language, or in the language learned.
    val meaningHint: String
        get() = t(
            when (searched.native) {
                "sr" -> "слово по-сербски"
                "en" -> "слово по-английски"
                else -> "слово по-русски"
            }
        )

    // The letters of the language searched that the user's keyboard lacks, offered under the search
    // field a row per alphabet, named in itself: ј and j look alike. The Serbian ones that neither
    // a Russian nor a Latin keyboard has, the script the user reads first before the other; the
    // Russian ones that a Serbian keyboard has not.
    val searchLetters: List<Pair<String, List<String>>>
        get() = when {
            searched.target == "ru" -> listOf(RUSSIAN_LETTERS)
            searched.target != "sr" -> emptyList()
            Prefs.latinFirst -> listOf(LATIN_LETTERS, CYRILLIC_LETTERS)
            else -> listOf(CYRILLIC_LETTERS, LATIN_LETTERS)
        }

    val wordHint: String
        get() = when (searched.target) {
            "ru" -> "слово"
            "en" -> "word"
            else -> "реч, reč"
        }

    val noVoice: String
        get() = t(
            when (current.target) {
                "ru" -> "Нет русского голоса"
                "en" -> "Нет английского голоса"
                "sr" -> "Нет сербского, хорватского или боснийского голоса"
                else -> "Нет голоса этого языка на устройстве"
            }
        )

    val shareText: String
        get() = t(
            when (current.id) {
                "ru-sr" -> "НЕРодная речь — русские слова для тех, кто говорит по-сербски: карточки с ударениями и примерами. Бесплатно."
                "sr-en" -> "НЕРодная речь — сербские слова для тех, кто говорит по-английски: карточки с ударениями и примерами. Бесплатно."
                "ru-en" -> "НЕРодная речь — русские слова для тех, кто говорит по-английски: карточки с ударениями и примерами. Бесплатно."
                else -> "НЕРодная речь — сербские слова для тех, кто говорит по-русски: карточки с ударениями, примерами и грамматикой. Бесплатно."
            }
        )

    // The script setting matters wherever Serbian is shown.
    val hasSerbian: Boolean
        get() = current.target == "sr" || current.native == "sr" || I18n.lang == "sr"
}

object I18n {
    private lateinit var ctx: Context

    fun init(c: Context) {
        ctx = c.applicationContext
    }

    // Russian text -> language -> translation. Russian is the key, so code reads as before.
    private val table: Map<String, Map<String, String>> by lazy {
        val o = JSONObject(ctx.assets.open("ui.json").bufferedReader().use { it.readText() })
        o.keys().asSequence().associateWith { k ->
            val tr = o.getJSONObject(k)
            tr.keys().asSequence().associateWith { tr.getString(it) }
        }
    }

    // Tests set it to see a language without switching decks.
    internal var langOverride: String? = null

    val lang: String
        get() = langOverride ?: Prefs.uiLang

    fun t(ru: String): String = tIn(lang, ru)

    // Dates in the language of the interface, as the iPhone app and the web version write them.
    val locale: Locale
        get() = localeOf(lang, Prefs.latinFirst)

    fun localeOf(l: String, latin: Boolean): Locale = Locale.forLanguageTag(
        when (l) {
            "sr" -> if (latin) "sr-Latn-RS" else "sr-RS"
            "en" -> "en-US"
            else -> "ru-RU"
        },
    )

    // The date under the clock of the card: the weekday, the day and the month in the order
    // the language puts them.
    fun shortDatePattern(l: String) = when (l) {
        "en" -> "EEE, MMM d"
        "sr" -> "EEE, d. MMM"
        else -> "EEE, d MMM"
    }

    fun tIn(l: String, ru: String): String {
        if (l == "ru") return ru
        val s = table[ru]?.get(l) ?: ru
        return if (l == "sr" && Prefs.latinFirst) Translit.textToLatin(s) else s
    }

    // A text given in every language of the interface, by its code.
    fun of(texts: Map<String, String>): String =
        texts.getValue(lang).let { if (lang == "sr" && Prefs.latinFirst) Translit.textToLatin(it) else it }

    fun has(ru: String, l: String) = table[ru]?.containsKey(l) == true
}

fun t(ru: String): String = I18n.t(ru)

fun t(ru: String, vararg args: Any?): String = I18n.t(ru).format(*args)

// Russian and Serbian have three plural forms, English two: the forms are given in Russian.
fun plural(n: Int, one: String, few: String, many: String): String {
    if (I18n.lang == "en") return t(if (n == 1) one else many)
    val m10 = n % 10
    val m100 = n % 100
    return t(
        when {
            m10 == 1 && m100 != 11 -> one
            m10 in 2..4 && m100 !in 12..14 -> few
            else -> many
        }
    )
}

private val CYRILLIC_LETTERS = "ћирилица" to listOf("ђ", "ј", "љ", "њ", "ћ", "џ")
private val LATIN_LETTERS = "latinica" to listOf("č", "ć", "đ", "š", "ž")
private val RUSSIAN_LETTERS = "кириллица" to listOf("ё", "й", "щ", "ъ", "ы", "ь", "э", "ю", "я")
