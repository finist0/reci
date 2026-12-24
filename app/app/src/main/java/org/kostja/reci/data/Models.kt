package org.kostja.reci.data

// text is in the language learned, with the headword in brackets; tr is its translation.
data class Example(val text: String, val tr: String)

// A sense of an imported card. A dictionary entry labels the first sense of a part of speech with
// it and can add a note, shown under the sense.
data class Sense(val text: String, val label: String = "", val note: String = "")

// word is bare, as cards are looked up by; acc is the same word with stress marks, or empty.
data class Related(val word: String, val tr: String, val acc: String = "")

data class Word(
    val key: String,
    val cyr: String,
    // The headword with stress marks (ку̏ћа), or empty when unknown.
    val acc: String,
    val pos: String,
    val gram: String,
    // Gender of the main translation, Russian or Serbian, when it differs from the word's.
    val ruGram: String,
    // Set when the translation looks alike (проблем/проблема), the worst gender trap.
    val ruNoun: String,
    val forms: String,
    val meanings: List<String>,
    val level: Int,
    val topic: String,
    val rank: Int,
    val examples: List<Example>,
    val syn: List<String>,
    val ant: List<String>,
    val related: List<Related>,
    val note: String,
    // Shown as «Полезно знать».
    val tips: List<String> = emptyList(),
    // The synonyms and antonyms with stress marks, when the dictionary has them.
    val synAcc: List<String> = emptyList(),
    val antAcc: List<String> = emptyList(),
    // The meanings shown while the word is hidden: those that quote it have "…" for the quote.
    // Empty when no meaning does.
    val recall: List<String> = emptyList(),
    // A noun that names a living being: its forms depend on it (видим брата, видим град).
    val anim: Boolean = false,
    // Keys of cards merged into this one, whose progress it takes over (Renamed).
    val was: List<String> = emptyList(),
    // The words of forms with stress marks, when the dictionary has them (Accents.withForms).
    val formsAcc: List<String> = emptyList(),
    val importedLearned: String? = null,
    val importedTranslation: String? = null,
    val importedSections: Set<String> = emptySet(),
    // The meanings of an imported card with the labels and notes of a dictionary entry, and the
    // formatting of its deck (AnkiMarkup), as its card shows them.
    val senses: List<Sense> = emptyList(),
    // The note of an imported card with its formatting; note is its plain text.
    val richNote: String = "",
    // The imported deck of the card, whose cards its links and the words of its examples open.
    val importedFamily: String? = null,
) { val imported get() = importedLearned != null }

enum class State { NEW, DONT_KNOW, UNSURE, KNOWN }

data class Progress(
    val state: State = State.NEW,
    val fav: Boolean = false,
    val seen: Int = 0,
    val last: Long = 0,
    // For learned words: when the word returns for a check, and how many checks it has passed.
    val due: Long = 0,
    val step: Int = 0,
    // Learning stage (Repo.INTRO, RECALL, LEARNED; 0 = not started) and «Знаю» answers in a row.
    val phase: Int = 0,
    val streak: Int = 0,
    // The card number from which a word answered «Не знаю» is shown again; 0 when none.
    val showAt: Long = 0,
    // The schedule of a learned word (Schedule): its interval in days, its ease in percent and
    // its failed checks. 0 in a record saved before there were schedules.
    val ivl: Int = 0,
    val ease: Int = 0,
    val lapses: Int = 0,
    // The decks of one language learned share a record, but each translation keeps its own star.
    // A record without one for a translation, as 2.15 saved them all, has the star of fav there.
    val favs: Map<String, Boolean> = emptyMap(),
    // When the word was learned first (Schedule.firstLearned); 0: unknown or not learned.
    val learnedAt: Long = 0,
) {
    fun starredIn(native: String) = favs[native] ?: fav
    fun withStar(native: String, on: Boolean) = copy(favs = favs + (native to on))
}

enum class Order(private val ru: String) {
    SEQ("По частоте"),
    RANDOM("Вперемешку"),
    ALPHA("По алфавиту");

    val label: String get() = t(ru)
}

// Russian names, which t() turns into the user's language when they are read.
object Labels {
    private fun <K> translated(m: Map<K, String>): Map<K, String> = m.mapValuesTo(LinkedHashMap()) { t(it.value) }

    private val genderHints = mapOf(
        "ru" to ("  ≠ рус. «%s» %s" to "  · в рус. %s"),
        "sr" to ("  ≠ серб. «%s» %s" to "  · в серб. %s"),
    )

    // The gender of the translation after the gender of a noun, for a reader of the translations:
    // the strong mark names a translation that looks alike. Null where the genders agree.
    fun genderHint(w: Word, d: Deck): String? {
        val (strong, weak) = genderHints[d.native]?.takeIf { w.ruGram.isNotBlank() } ?: return null
        val gram = Prefs.native(w.ruGram, d)
        return if (w.ruNoun.isBlank()) t(weak, gram) else t(strong, Prefs.native(w.ruNoun, d), gram)
    }

    fun isShippedCategory(id: String) = id in sectionsRu || id in listsRu ||
        id.startsWith("T:") && id.drop(2) in topicsRu || levelsRu.keys.any { id == "L$it" }

    val levels: Map<Int, String> get() = translated(levelsRu)
    val topics: Map<String, String> get() = translated(topicsRu)
    val sections: Map<String, String> get() = translated(sectionsRu)
    val lists: Map<String, String> get() = translated(listsRu)

    private val levelsRu = linkedMapOf(
        1 to "A1 · Начальный",
        2 to "A2 · Элементарный",
        3 to "B1 · Средний",
        4 to "B2 · Выше среднего",
        5 to "C1 · Продвинутый",
    )

    private val topicsRu = linkedMapOf(
        "basic" to "Базовые слова",
        "people" to "Люди",
        "family" to "Семья",
        "body" to "Тело",
        "health" to "Здоровье",
        "home" to "Дом",
        "food" to "Еда и напитки",
        "clothes" to "Одежда",
        "city" to "Город",
        "transport" to "Транспорт",
        "travel" to "Путешествия",
        "nature" to "Природа",
        "weather" to "Погода",
        "animals" to "Животные",
        "time" to "Время",
        "numbers" to "Числа и количество",
        "colors" to "Цвета и формы",
        "work" to "Работа",
        "education" to "Учёба",
        "money" to "Деньги и покупки",
        "communication" to "Общение",
        "emotions" to "Чувства",
        "character" to "Характер",
        "leisure" to "Отдых и спорт",
        "culture" to "Культура",
        "tech" to "Техника",
        "society" to "Общество",
        "actions" to "Действия",
        "qualities" to "Качества",
        "abstract" to "Абстрактные понятия",
    )

    private val sectionsRu = linkedMapOf("X:phrase" to "Выражения", "X:compare" to "Похожие слова", "X:note" to "Заметки")

    private val listsRu = linkedMapOf(
        "M:dontknow" to "Не знаю",
        "M:known" to "Знаю",
        "M:fav" to "Избранное",
    )

    fun category(id: String): String = when {
        id.startsWith("S:") -> Repo.importedSections[id] ?: id
        id.startsWith("L") -> levels[id.drop(1).toIntOrNull()] ?: id
        id.startsWith("T:") -> topics[id.drop(2)] ?: id
        id.startsWith("X:") -> sections[id] ?: id
        else -> lists[id] ?: id
    }

    private val pos = mapOf(
        "noun" to "сущ.",
        "verb" to "гл.",
        "adj" to "прил.",
        "adv" to "нар.",
        "pron" to "мест.",
        "prep" to "предл.",
        "conj" to "союз",
        "num" to "числ.",
        "part" to "част.",
        "interj" to "межд.",
        "phrase" to "выражение",
        "compare" to "похожие слова",
        "note" to "заметка",
    )

    fun pos(code: String) = pos[code]?.let { t(it) } ?: code

    private val circled = "①②③④⑤⑥⑦⑧⑨"

    fun circled(i: Int) = if (i < circled.length) circled[i].toString() else "${i + 1}."
}
