package org.kostja.reci.data

import java.util.UUID

// Word lists to learn for a lesson: the words of a pasted text or of the favourites, translated
// from the dictionary of the pair where it has them, saved as a private deck of the library.
// The same as web/v216/school-list.js and ReciCore/SchoolList.swift; tests/school-lists.json
// checks all three.
internal object SchoolList {
    // A word of a pasted text with the translation typed after a dash or a tab, else none.
    data class Entry(val word: String, val meanings: List<String>)

    // A row of the draft. origin is "deck" for a card of our dictionary, "own" for a translation
    // typed by the user, "private" for a private card of the pair, "" for a word still without
    // a translation.
    data class Row(val word: String, val meanings: List<String>, val example: String, val exampleTr: String,
                   val note: String, val origin: String)

    // Parts a word from its translation: a tab, or a dash with a plain space on each side.
    private val PAIR_MARK = Regex("\t| [-–—] ")

    // Trimmed, inner runs of whitespace one space. Whitespace by Char.isWhitespace, as JS \s:
    // a regex \s is ASCII on the JVM and Unicode under ICU.
    fun squeeze(text: String): String {
        val out = StringBuilder(text.length)
        var gap = false
        for (c in text) {
            if (c.isWhitespace()) gap = out.isNotEmpty()
            else {
                if (gap) out.append(' ')
                gap = false
                out.append(c)
            }
        }
        return out.toString()
    }

    private fun parts(text: String, vararg by: Char) = text.split(*by).map(::squeeze).filter(String::isNotEmpty)

    // A leading "1.", "1)", "-", "–", "—", "•" or "*" followed by whitespace is a list mark.
    private fun unmarked(line: String): String {
        var i = 0
        while (i < line.length && line[i] in '0'..'9') i++
        val mark = if (i > 0) i < line.length && (line[i] == '.' || line[i] == ')') else line.isNotEmpty() && line[0] in "-–—•*"
        if (!mark) return line
        val start = i + 1
        var end = start
        while (end < line.length && line[end].isWhitespace()) end++
        return if (end > start) line.substring(end) else line
    }

    // The entries of a pasted text. Repeats by the search key keep the first.
    fun splitWords(text: String, lang: String): List<Entry> {
        val seen = HashSet<String>()
        val out = ArrayList<Entry>()
        fun add(word: String, meanings: List<String>) {
            val key = SearchCore.fold(word, lang)
            if (key.isEmpty() || !seen.add(key)) return
            out += Entry(word, meanings)
        }
        for (raw in text.lines()) {
            val line = unmarked(raw.trim())
            val pair = PAIR_MARK.find(line)
            if (pair != null) add(squeeze(line.substring(0, pair.range.first)), parts(line.substring(pair.range.last + 1), ',', ';'))
            else for (part in line.split(',', ';')) add(squeeze(part), emptyList())
        }
        return out
    }

    // Whether a card is a word of the pair's dictionary: comparisons, notes, private cards and
    // cards of another deck are not.
    fun inDictionary(w: Word) = !w.imported && w.alternateTranslation == null && !Repo.isArticle(w)

    // The built-in cards of a pair by the search key of their headword, the first in dictionary
    // order for a headword several cards share.
    fun dictionaryIndex(words: List<Word>, lang: String): Map<String, Word> {
        val index = HashMap<String, Word>()
        for (w in words) {
            if (!inDictionary(w)) continue
            val key = SearchCore.fold(w.cyr, lang)
            if (key.isNotEmpty()) index.putIfAbsent(key, w)
        }
        return index
    }

    private fun ownRow(w: Word, origin: String) = Row(w.cyr, w.meanings.take(3), w.examples.firstOrNull()?.text.orEmpty(),
        w.examples.firstOrNull()?.tr.orEmpty(), "", origin)

    fun rowsOf(entries: List<Entry>, index: Map<String, Word>, lang: String): List<Row> = entries.map { (word, meanings) ->
        val w = index[SearchCore.fold(word, lang)]
        when {
            w == null -> Row(word, meanings, "", "", "", if (meanings.isNotEmpty()) "own" else "")
            meanings.isNotEmpty() -> ownRow(w, "own").copy(meanings = meanings)
            else -> ownRow(w, "deck")
        }
    }

    // The starred cards of the deck as rows, and the number skipped: comparisons and notes, and
    // the cards of another pair whose headword this pair lacks.
    fun favouriteRows(favourites: List<Word>, index: Map<String, Word>, pair: LanguagePair, lang: String): Pair<List<Row>, Int> {
        val rows = ArrayList<Row>()
        var skipped = 0
        for (w in favourites) {
            if (w.pos == "compare" || w.pos == "note") skipped++
            else if (w.imported) {
                if (w.importedLearned == pair.learned && w.importedTranslation == pair.translation) rows += ownRow(w, "private")
                else skipped++
            } else {
                val own = if (w.alternateTranslation != null) index[SearchCore.fold(w.cyr, lang)] else w
                if (own != null) rows += ownRow(own, "deck")
                else skipped++
            }
        }
        return rows to skipped
    }

    // Rows added to a draft: a word already in it stays as it is.
    fun merge(draft: List<Row>, rows: List<Row>, lang: String): List<Row> {
        val keys = draft.mapTo(HashSet()) { SearchCore.fold(it.word, lang) }
        return draft + rows.filter { keys.add(SearchCore.fold(it.word, lang)) }
    }

    // A translation typed into a row of the draft, which shows its senses parted by semicolons.
    fun retyped(row: Row, text: String): Row {
        val meanings = parts(text, ';')
        return row.copy(meanings = meanings, origin = if (meanings.isNotEmpty()) "own" else "")
    }

    fun needsTranslation(rows: List<Row>) = rows.count { it.meanings.isEmpty() }

    // The draft as the preview the library commits: one section named as the list, each row a
    // card of its own GUID, so that a corrected row keeps its star and progress.
    fun previewOf(rows: List<Row>, name: String, guid: () -> String = { UUID.randomUUID().toString() }): AnkiPreview {
        val section = listOf(AnkiSection("list", name))
        val cards = rows.map { r ->
            AnkiCard(null, "list", guid(), section, r.word, r.meanings.joinToString("; "), r.example, r.exampleTr, r.note)
        }
        return AnkiPreview(cards.size, cards, emptyMap(), 0, 0, 0, 0, 0) { each -> cards.forEach(each) }
    }

    // A card of a private deck as the columns and the exercises take it.
    data class ColumnRow(val key: String, val word: String, val meanings: List<String>, val example: String, val exampleTr: String)

    fun columnRows(cards: List<Word>) = cards.map { w ->
        ColumnRow(w.key, w.cyr, w.meanings, w.examples.joinToString("\n") { it.text }, w.examples.joinToString("\n") { it.tr })
    }

    // The card a long press opens for a row: the dictionary's card of the headword, else the row's
    // own.
    fun cardKey(row: ColumnRow, index: Map<String, Word>, lang: String) = index[SearchCore.fold(row.word, lang)]?.key ?: row.key

    // The row order shuffled (Fisher-Yates); random gives a number in [0, 1).
    fun shuffled(order: List<Int>, random: () -> Double = Math::random): List<Int> {
        val out = order.toMutableList()
        for (i in out.lastIndex downTo 1) {
            val j = (random() * (i + 1)).toInt()
            out[i] = out[j].also { out[j] = out[i] }
        }
        return out
    }
}
