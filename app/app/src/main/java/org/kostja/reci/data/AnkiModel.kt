package org.kostja.reci.data

internal class AnkiError(val code: String) : IllegalArgumentException(code)

internal data class AnkiSection(val id: String, val name: String)
internal data class AnkiType(val id: String, val name: String, val fields: List<String>)
internal data class AnkiNote(val guid: String?, val notetypeId: String, val fields: List<String>,
                             val sections: List<AnkiSection>, val cloze: Boolean = false, val noteId: String? = null, val oversized: Boolean = false)

// What a reader learned of a file on the way, for a report of its failure (ImportMail). A text
// tells the number of its columns only: with a wrong header setting their names are the first card.
internal class AnkiFacts {
    var format: String? = null
    var schema: Long? = null
    var notes: Int? = null
    var columns: Int? = null
    var types: List<List<String>>? = null
}

// What the review screens show before any note is converted: the sections, and
// per note type the number of notes and the first rows for field suggestions.
internal class AnkiSummary {
    val sections = LinkedHashMap<String, String>()
    val notes = LinkedHashMap<String, Int>()
    val rows = LinkedHashMap<String, MutableList<List<String>>>()
    var size = 0
        private set

    fun add(n: AnkiNote) {
        size++
        for (s in n.sections) sections[s.id] = s.name
        notes[n.notetypeId] = (notes[n.notetypeId] ?: 0) + 1
        val sample = rows.getOrPut(n.notetypeId) { ArrayList() }
        if (!n.oversized && sample.size < 32) sample += n.fields
    }
}

// The notes stay in the package: every pass reads them again one at a time, so
// memory follows the largest note and not the deck.
internal class AnkiSource(val types: Map<String, AnkiType>, val html: Boolean, val summary: AnkiSummary,
                          val hints: Map<String, Map<String, String>> = emptyMap(),
                          val readingFields: Map<String, Set<String>> = emptyMap(),
                          private val scan: ((AnkiNote) -> Unit) -> Unit) {
    fun forEachNote(each: (AnkiNote) -> Unit) = scan(each)
}

internal data class AnkiMapping(val word: Int = 0, val meaning: Int = 1, val example: Int? = null,
                                val exampleTranslation: Int? = null, val note: Int? = null)
internal data class AnkiCard(val noteId: String?, val notetypeId: String, val guid: String?, val sections: List<AnkiSection>, val word: String, val meaning: String,
                             val example: String?, val exampleTranslation: String?, val note: String?)

// What a report of a card read wrong sends along: the name of its note type, the fields given to
// the roles of a card (word, meaning, example, its translation, note; null where none) and the
// note as the deck holds it (AnkiReader.rawNote).
internal class AnkiNoteInfo(val type: String, val fields: List<String?>, val raw: String)

// Counts and the first cards of a conversion. Later passes convert the notes
// again instead of keeping every card.
internal class AnkiPreview(val count: Int, val first: List<AnkiCard>, val types: Map<String, Pair<Int, AnkiCard>>,
                           val cloze: Int, val emptyAfterMedia: Int, val emptyRequired: Int, val mediaReferences: Int,
                           val oversized: Int, private val replay: ((AnkiCard, AnkiNoteInfo?) -> Unit) -> Unit) {
    fun forEachCard(each: (AnkiCard) -> Unit) = replay { card, _ -> each(card) }
    // With the note of each card, made in this pass only: a deck may hold thousands of long notes.
    fun forEachCardWithNote(each: (AnkiCard, AnkiNoteInfo?) -> Unit) = replay(each)
}

internal data class AnkiLimits(val input: Int = 64 * 1024 * 1024, val collection: Int = 64 * 1024 * 1024,
                               val notes: Int = 100000, val cards: Int = 50000,
                               val cleanBytes: Int = 64 * 1024 * 1024,
                               // The time of this thread a hostile text may take without 256 notes done. Not the time of
                               // the clock: the system may stop the app in the middle of a sound deck.
                               val stallMillis: Long = 120_000, val clock: () -> Long = android.os.SystemClock::currentThreadTimeMillis)
