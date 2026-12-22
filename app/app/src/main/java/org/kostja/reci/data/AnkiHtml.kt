package org.kostja.reci.data

// Parse inert markup directly. A quoted '>' cannot close a tag or reveal
// part of its attributes on a card.
internal object AnkiHtml {
    private val hidden = setOf("rt", "rp", "script", "style", "head", "title", "template", "iframe", "noscript", "object")
    private val breaks = setOf("p", "br", "div", "li", "tr")
    private fun letter(c: Char?) = c != null && (c in 'a'..'z' || c in 'A'..'Z')

    fun visible(s: String): String = buildString {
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
            } else if (suppressed.isEmpty() && name in breaks) append('\n')
        }
    }
}
