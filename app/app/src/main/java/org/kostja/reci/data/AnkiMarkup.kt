package org.kostja.reci.data

// The simple formatting an imported card keeps (anki-markup.js, AnkiMarkup.swift). The meaning
// and the note of a card store it as control characters no deck editor types: bold and italic
// open and close, a link is its target, its text and an end, and a line of the note may start as
// an item of a list. Only the card itself shows them; everything else reads plain().
internal object AnkiMarkup {
    const val BOLD = '\u0002'
    const val UNBOLD = '\u0003'
    const val ITALIC = '\u0004'
    const val UNITALIC = '\u0005'
    const val LINK = '\u0006'
    const val LINK_TEXT = '\u001f'
    const val LINK_END = '\u0007'
    const val BULLET = '\u0010'
    const val NUMBERED = '\u0011'

    fun isMarker(c: Char) = c in '\u0002'..'\u0007' || c == BULLET || c == NUMBERED || c == LINK_TEXT
    fun hasMarkers(s: String) = s.any(::isMarker)

    class Run(val text: String, val bold: Boolean, val italic: Boolean, val link: String?)

    // The text a card shows, without its marks and link targets.
    fun plain(s: String): String {
        if (!hasMarkers(s)) return s
        val out = StringBuilder(s.length)
        var target = false
        for (c in s) {
            if (c == LINK) target = true
            else if (c == LINK_TEXT) target = false
            else if (!target && !isMarker(c)) out.append(c)
        }
        return out.toString()
    }

    // s with only the shown characters of want left, want being what is left of its plain text
    // once characters are taken out of it. The marks stay where they were among the characters kept.
    fun keepShown(s: String, want: String): String {
        val out = StringBuilder(s.length)
        var j = 0
        var target = false
        for (c in s) {
            if (c == LINK) target = true
            else if (c == LINK_TEXT) target = false
            if (target || isMarker(c)) out.append(c)
            else if (j < want.length && want[j] == c) { out.append(c); j++ }
        }
        return out.toString()
    }

    // The runs of one line: each with its text, its style and the target of its link.
    fun runs(s: String): List<Run> {
        val runs = ArrayList<Run>()
        var bold = false
        var italic = false
        var link: String? = null
        var target: StringBuilder? = null
        val text = StringBuilder()
        fun flush() {
            if (text.isNotEmpty()) runs += Run(text.toString(), bold, italic, link)
            text.setLength(0)
        }
        for (c in s) {
            val t = target
            if (t != null && c != LINK_TEXT) { t.append(c); continue }
            when (c) {
                BOLD, UNBOLD -> { flush(); bold = c == BOLD }
                ITALIC, UNITALIC -> { flush(); italic = c == ITALIC }
                LINK -> { flush(); target = StringBuilder() }
                LINK_TEXT -> { link = t?.toString(); target = null }
                LINK_END -> { flush(); link = null }
                BULLET, NUMBERED -> {}
                else -> text.append(c)
            }
        }
        flush()
        return runs
    }

    // The items of the lists of a note with their bullets and numbers as text.
    fun listed(s: String): String {
        var n = 0
        return s.split('\n').joinToString("\n") { line ->
            val kind = line.firstOrNull()
            if (kind != NUMBERED) n = 0
            if (kind != BULLET && kind != NUMBERED) return@joinToString line
            var i = 1
            while (i < line.length && (line[i] == ' ' || line[i] == '\t')) i++
            (if (kind == BULLET) "• " else "${++n}. ") + line.substring(i)
        }
    }

    private val wholeLink = Regex("\\u0006[^\\u001f]*\\u001f[^\\u0007]*\\u0007")

    // Splits a meaning into its senses as split() would its plain text: a link is never cut, and a
    // style open at the end of a sense goes on in the next one. Each sense closes its styles.
    fun splitRich(s: String, separator: Regex): List<String> {
        if (!hasMarkers(s)) return s.split(separator)
        val links = ArrayList<String>()
        val masked = wholeLink.replace(s) { links += it.value; "\u0012" }
        var next = 0
        var bold = false
        var italic = false
        return masked.split(separator).map { part ->
            val piece = StringBuilder()
            if (bold) piece.append(BOLD)
            if (italic) piece.append(ITALIC)
            for (c in part) if (c == '\u0012') piece.append(links[next++]) else piece.append(c)
            for (c in piece) when (c) {
                BOLD, UNBOLD -> bold = c == BOLD
                ITALIC, UNITALIC -> italic = c == ITALIC
            }
            if (italic) piece.append(UNITALIC)
            if (bold) piece.append(UNBOLD)
            piece.toString()
        }
    }

    // The key a word is found by among the headwords of an imported deck: the headword up to a
    // comma, a semicolon, a bracket or a slash, folded. An inflected form or a word without the
    // article of its headword is no match.
    fun headKey(word: String, lang: String) = SearchCore.fold(word.split(',', ';', '(', '/')[0], lang)

    class Token(val start: Int, val end: Int, val word: String)

    // The words of an example: letters with their marks and the hyphens inside a word, as
    // Lemmas.pieces takes them, each with where it is in the text.
    fun words(s: String): List<Token> {
        val out = ArrayList<Token>()
        var start = -1
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val size = Character.charCount(cp)
            val inside = Lemmas.isLetter(cp) ||
                cp == '-'.code && start >= 0 && i + 1 < s.length && Lemmas.isLetter(s.codePointAt(i + 1))
            if (inside && start < 0) start = i
            if (!inside && start >= 0) { out += Token(start, i, s.substring(start, i)); start = -1 }
            i += size
        }
        if (start >= 0) out += Token(start, s.length, s.substring(start))
        return out
    }
}

// The cards of each imported deck by AnkiMarkup.headKey, for its links and the words of its
// examples. A word opens the first card it is the headword of, never the card it is on.
internal class ImportedIndex(words: List<Word>, val lang: String) {
    private val decks = HashMap<String, HashMap<String, MutableList<String>>>()

    init {
        for (w in words) {
            val family = w.importedFamily ?: continue
            val key = AnkiMarkup.headKey(w.cyr, lang)
            if (key.isEmpty()) continue
            val keys = decks.getOrPut(family) { HashMap() }.getOrPut(key) { ArrayList(2) }
            if (keys.size < 2) keys += w.key
        }
    }

    fun open(family: String?, word: String, self: String): String? =
        decks[family]?.get(AnkiMarkup.headKey(word, lang))?.firstOrNull { it != self }

    companion object {
        @Volatile private var last: Pair<List<Word>, ImportedIndex>? = null

        // The index of the cards of the deck in use, made again for a new list of cards.
        fun of(words: List<Word>, lang: String): ImportedIndex =
            last?.takeIf { it.first === words && it.second.lang == lang }?.second ?: ImportedIndex(words, lang).also { last = words to it }
    }
}
