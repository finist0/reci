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
    private fun letter(c: Char?) = c != null && (c in 'a'..'z' || c in 'A'..'Z')

    // With tags, the markup of the shown elements stays and only comments and
    // hidden elements go, so that a parser of the markup sees what a card shows.
    // mark(name, close, markup) adds what it returns after each shown element.
    fun visible(s: String, tags: Boolean = false, mark: ((String, Boolean, String) -> String)? = null): String = buildString {
        val suppressed = ArrayList<String>()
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
                if (suppressed.isEmpty()) append(s[i])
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
                if (tags) append(s, at, i) else if (name in breaks) append('\n')
                if (mark != null) append(mark(name, close, s.substring(at, i)))
            }
        }
    }
}
