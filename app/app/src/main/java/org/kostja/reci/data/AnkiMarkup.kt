package org.kostja.reci.data

// The simple formatting an imported card keeps (anki-markup.js, AnkiMarkup.swift). The meaning
// and the note of a card store it as control characters no deck editor types: bold and italic
// open and close, a link is its target, its text and an end, and a line of the note may start as
// an item of a list: BULLET, or the number of the item in binary, NUMBERED for 1 and BULLET for 0.
// Only the card itself shows them; everything else reads plain().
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

    private fun itemMark(line: String) = line.takeWhile { it == BULLET || it == NUMBERED }
    fun numbered(n: Int) = n.toString(2).replace('1', NUMBERED).replace('0', BULLET)

    // The items of the lists of a note with their bullets and numbers as text.
    fun listed(s: String): String = s.split('\n').joinToString("\n") { line ->
        val item = itemMark(line)
        if (item.isEmpty()) return@joinToString line
        val n = item.fold(0) { bits, c -> bits * 2 + if (c == NUMBERED) 1 else 0 }
        (if (item[0] == BULLET) "• " else "$n. ") + line.substring(item.length).trimStart(' ', '\t')
    }

    // s, whose styles close in each line, with the marks of its blank lines gone, but for that of
    // an item whose text starts in a line below, as <li><p> does.
    fun withoutBlankMarks(s: String): String {
        var item = ""
        return s.split('\n').joinToString("\n") { line ->
            val own = itemMark(line)
            val plain = plain(line)
            if (own.isNotEmpty()) item = own
            if (plain.trimField().isEmpty()) return@joinToString plain
            (item + line.substring(own.length)).also { item = "" }
        }
    }

    // s with one character for each whole link, which goes into links.
    private fun maskedLinks(s: String, links: MutableList<String>): String {
        val out = StringBuilder(s.length)
        var at = 0
        while (true) {
            val from = s.indexOf(LINK, at)
            val mid = if (from < 0) -1 else s.indexOf(LINK_TEXT, from)
            val end = if (mid < 0) -1 else s.indexOf(LINK_END, mid)
            if (end < 0) return out.append(s, at, s.length).toString()
            out.append(s, at, from).append('\u0012')
            links += s.substring(from, end + 1)
            at = end + 1
        }
    }

    // Splits a meaning into its senses where cutsOf cuts its plain text, in order, so a mark around
    // a sense number does not hide it: a link is never cut, and a style open at the end of a sense
    // goes on in the next one. Each sense closes its styles.
    fun splitRich(s: String, cutsOf: (String) -> List<IntRange>): List<String> {
        if (!hasMarkers(s)) {
            var from = 0
            return cutsOf(s).map { cut -> s.substring(from, cut.first).also { from = cut.last + 1 } } + s.substring(from)
        }
        val links = ArrayList<String>()
        // Earlier versions stored a deck's own U+0012, which is no link here.
        val masked = maskedLinks(s.replace("\u0012", ""), links)
        val cuts = cutsOf(masked.filter { it !in BOLD..UNITALIC })
        val parts = ArrayList<String>()
        val piece = StringBuilder()
        var bold = false
        var italic = false
        var inBold = false
        var inItalic = false
        // Writes the marks between the style of the text written last and this one.
        fun style(b: Boolean, i: Boolean) {
            if (inItalic && !i) piece.append(UNITALIC)
            if (inBold && !b) piece.append(UNBOLD)
            if (b && !inBold) piece.append(BOLD)
            if (i && !inItalic) piece.append(ITALIC)
            inBold = b
            inItalic = i
        }
        fun close() { style(false, false); parts += piece.toString(); piece.setLength(0) }
        var at = 0
        var next = 0
        var link = 0
        for (c in masked) {
            if (c == BOLD || c == UNBOLD) { bold = c == BOLD; continue }
            if (c == ITALIC || c == UNITALIC) { italic = c == ITALIC; continue }
            val cut = cuts.getOrNull(next)
            if (at == cut?.first) close()
            if (at == cut?.last) next++
            val text = cut == null || at < cut.first
            at++
            if (!text) continue
            style(bold, italic)
            if (c != '\u0012') { piece.append(c); continue }
            val whole = links[link++]
            piece.append(whole)
            for (m in whole) when (m) {
                BOLD, UNBOLD -> { bold = m == BOLD; inBold = bold }
                ITALIC, UNITALIC -> { italic = m == ITALIC; inItalic = italic }
            }
        }
        close()
        return parts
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
