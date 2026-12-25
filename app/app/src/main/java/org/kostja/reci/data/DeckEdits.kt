package org.kostja.reci.data

// A word of one's own deck or list as the library has it, the translation with its marks.
internal data class DeckWord(val id: String, val word: String, val meaning: String) {
    // The translation as a field for editing shows it: without the formatting, and without the
    // marks of a dictionary entry.
    val shownMeaning get() = AnkiMarkup.plain(meaning).replace(SENSE_MARK, " ").split('\n').joinToString("\n") { it.trim() }
}

// An edit of the words of a deck, which ImportLibrary.revise stores in one transaction. The rules
// are those of web/v225/deck-edits.js; tests/deck-edits.json has the cases for all three apps.
// changed: the texts as typed, null for one that stays. added: words that all have a translation;
// one the deck has is not added again. removed: the ids of cards.
internal class DeckEdits(val changed: List<Changed> = emptyList(), val added: List<SchoolList.Row> = emptyList(),
                         val removed: Set<String> = emptySet()) {
    class Changed(val id: String, val word: String? = null, val meaning: String? = null)

    companion object {
        private val LINE_BREAK = Regex("\r\n|[\r\n]")

        // Marks typed or pasted are no formatting.
        fun typedWord(text: String) = SchoolList.squeeze(AnkiMarkup.plain(text).replace(SENSE_MARK, " "))

        // Senses parted by semicolons or lines, as in a word list.
        fun typedMeaning(text: String) = text.split(LINE_BREAK)
            .map { line -> line.split(';').map(::typedWord).filter(String::isNotEmpty).joinToString("; ") }
            .filter(String::isNotEmpty).joinToString("\n")
    }
}
