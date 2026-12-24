package org.kostja.reci.data

// Parse inert markup directly. A quoted '>' cannot close a tag or reveal
// part of its attributes on a card.
internal object AnkiHtml {
    private val hidden = setOf("rt", "rp", "script", "style", "head", "title", "template", "iframe", "noscript", "object")
    private val breaks = setOf("p", "br", "div", "li", "tr")
    private val emphasis = setOf("b", "strong", "u")
    const val MARK_OPEN = '\u0002'
    const val MARK_CLOSE = '\u0003'
    // The mark of visible() that puts bold and underlined text between MARK_OPEN and MARK_CLOSE.
    val emphasized = { name: String, close: Boolean, _: String -> if (name in emphasis) (if (close) MARK_CLOSE else MARK_OPEN).toString() else "" }
    // The no-break space an editor writes into an empty cell, before references are decoded.
    private val noBreak = listOf("\u00a0", "&nbsp;", "&#160;", "&#xa0;", "&#xA0;")
    private fun letter(c: Char?) = c != null && (c in 'a'..'z' || c in 'A'..'Z')

    // With tags, the markup of the shown elements stays and only comments and
    // hidden elements go, so that a parser of the markup sees what a card shows.
    // Without tags, the cells of a table row stay apart: a conjugation table would
    // otherwise read "ichbinwar".
    // mark(name, close, markup) adds what it returns after each shown element; in a
    // new cell it waits for the text of the cell, so that the dot stays out of it.
    fun visible(s: String, tags: Boolean = false, mark: ((String, Boolean, String) -> String)? = null): String = buildString {
        val suppressed = ArrayList<String>()
        var cell = false
        var written = false
        // The places of the whitespace since the last text, and the marks of a cell without text yet.
        val spaces = ArrayList<Int>()
        val held = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s.startsWith("<!--", i)) {
                val end = s.indexOf("-->", i + 4)
                i = if (end < 0) s.length else end + 3
                continue
            }
            val close = s.getOrNull(i + 1) == '/'
            val nameAt = i + if (close) 2 else 1
            if (!s.startsWith("<!",i) && (s[i] != '<' || !letter(s.getOrNull(nameAt)))) {
                if (suppressed.isEmpty()) {
                    val space = if (s[i] in "\t\n\u000c\r ") 1 else if (s[i] in "&\u00a0") noBreak.firstOrNull { s.startsWith(it, i) }?.length ?: 0 else 0
                    if (space == 0) {
                        if (cell) append(" \u00b7 ").append(held)
                        cell = false
                        written = true
                        spaces.clear()
                        held.setLength(0)
                        append(s[i])
                    } else {
                        if (!cell) repeat(space) { spaces += length; append(s[i + it]) }
                        i += space
                        continue
                    }
                }
                i++
                continue
            }
            val at = i
            i = nameAt
            while (i < s.length && (letter(s[i]) || s[i] in '0'..'9' || s[i] in ":-")) i++
            val name = s.substring(nameAt, i).lowercase()
            var quote: Char? = null
            while (i < s.length) {
                val c = s[i++]
                if (quote != null) { if (quote == c) quote = null }
                else if (c == '"' || c == '\'') quote = c
                else if (c == '>') break
            }
            if (name in hidden) {
                if (close && suppressed.lastOrNull() == name) suppressed.removeAt(suppressed.lastIndex)
                if (!close) suppressed.add(name)
            } else if (suppressed.isEmpty()) {
                if (tags) append(s, at, i)
                else if (name in breaks) {
                    append(held).append('\n')
                    cell = false
                    written = false
                    spaces.clear()
                    held.setLength(0)
                } else if (!close && (name == "td" || name == "th")) {
                    // The indentation of a pretty-printed row and the blank cells go.
                    if (spaces.isNotEmpty()) {
                        var to = spaces[0]
                        var next = 0
                        for (k in to until length) if (k == spaces.getOrNull(next)) next++ else setCharAt(to++, this[k])
                        setLength(to)
                    }
                    spaces.clear()
                    cell = written
                }
                if (mark != null) (if (cell && (!close || held.isNotEmpty())) held else this).append(mark(name, close, s.substring(at, i)))
            }
        }
        append(held)
    }
}
