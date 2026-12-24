package org.kostja.reci.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject
import java.io.File
import java.util.regex.Matcher
import java.util.regex.Pattern
import java.util.zip.CRC32
import java.util.zip.ZipFile

internal object AnkiReader {
    private const val MIB = 1024 * 1024
    // Kotlin's findAll and replace with a transform start a new Matcher for
    // every match, and on Android each Matcher copies the whole input. These
    // scans use one Matcher, limited to a region of the original string.
    private fun pattern(regex: String) = Regex(regex, RegexOption.IGNORE_CASE).toPattern()
    private inline fun Pattern.each(s: String, from: Int = 0, to: Int = s.length, action: (Matcher) -> Unit) {
        val m = matcher(s).region(from, to)
        while (m.find()) action(m)
    }
    private val entity = pattern("""&(#x[\da-f]+|#\d+|[a-z][a-z0-9]*);""")

    private val mediaTag = pattern("""<(?:img|video|audio)\b""")
    // A field may be 64 KB of one character. A pattern run on it must not look through the same run
    // again from each of its places: it takes the run whole, with the part that decides optional,
    // and what lacks that part stays as it is.
    private val sound = pattern("""\[sound:[^\]\n]*(])?""")
    private val reading = Pattern.compile(""" ?([\u3400-\u9fff\u3005]+)(\[[\u3041-\u30ff]+])?""")
    // German textbooks mark an umlaut plural as "der Bahnhof, ¨-e"; decks typed
    // without the ¨ key put a straight quote there.
    private val quotedPlural = Regex("""(,[ \t]*)"-""")
    fun umlautPlural(text: String) = text.replace(quotedPlural, "$1\u00a8-")
    private val deletion = Regex("""\{\{c\d+::""", RegexOption.IGNORE_CASE)


    // The reader's own control characters, which no deck may bring in, not even by a character
    // reference: SENSE_MARK marks the structure of a dictionary entry (importedSenses), the others
    // the formatting of a card (AnkiMarkup) and, while an example is read, its marked words.
    private fun own(c: Int) = c in 1..7 || c in 0x10..0x12 || c == 0x1f

    // A field without its sounds and the reader's own characters.
    private fun shown(value: String): String {
        if (value.toByteArray().size > 65536) throw AnkiError("limit")
        return sound.replaceEach(value) { if (it.start(1) < 0) it.group() else "" }.filterNot { own(it.code) }
    }

    private fun decoded(plain: String): String {
        val decoded = StringBuilder(plain.length)
        var last = 0
        entity.each(plain) { m ->
            val key = m.group(1)
            decoded.append(plain, last, m.start()).append(if (!key.startsWith("#")) AnkiEntities.named[key] ?: m.group() else {
                val hex = key.startsWith("#x", true)
                val n = key.drop(if (hex) 2 else 1).toIntOrNull(if (hex) 16 else 10) ?: 0
                if (own(n)) "" else if (n in 1..0x10ffff && n !in 0xd800..0xdfff) String(Character.toChars(n)) else "\uFFFD"
            })
            last = m.end()
        }
        return decoded.append(plain, last, plain.length).toString()
    }
    // Each (?:\r?\n[ \t]*){2,} becomes one line break. By hand: that pattern keeps a place for each of
    // its breaks, and a field of them only is more than the stack of a regular expression holds.
    private fun oneBreak(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            var end = i
            var breaks = 0
            while (true) {
                var k = end
                if (s.getOrNull(k) == '\r' && s.getOrNull(k + 1) == '\n') k++
                if (s.getOrNull(k) != '\n') break
                k++
                while (k < s.length && (s[k] == ' ' || s[k] == '\t')) k++
                end = k
                breaks++
            }
            if (end == i) end++
            if (breaks > 1) out.append('\n') else out.append(s, i, end)
            i = end
        }
        return out.toString()
    }
    private fun tidy(s: String) = oneBreak(s).trimField()

    // With marks, the bold and underlined words stay between AnkiHtml.MARK_OPEN and MARK_CLOSE.
    fun clean(value: String, html: Boolean, marks: Boolean = false): String {
        val text = shown(value)
        if (!html) return text.trimField()
        return tidy(decoded(AnkiHtml.visible(text, mark = if (marks) AnkiHtml.emphasized else null)))
    }

    private inline fun Pattern.replaceEach(s: String, f: (Matcher) -> String): String {
        val m = matcher(s)
        if (!m.find()) return s
        val out = StringBuilder(s.length)
        var last = 0
        do {
            out.append(s, last, m.start()).append(f(m))
            last = m.end()
        } while (m.find())
        return out.append(s, last, s.length).toString()
    }

    // As \s and \p{Cc} of the web reader: java.util.regex and ICU disagree on \s.
    private fun spaceOrControl(c: Char) = Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\uFEFF' ||
        Character.getType(c) == Character.CONTROL.toInt()

    // A percent-encoded part of an address as UTF-8, or null where it is no valid UTF-8.
    private fun percentDecoded(s: String): String? {
        if ('%' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] != '%') { out.append(s[i++]); continue }
            val bytes = java.io.ByteArrayOutputStream()
            while (i < s.length && s[i] == '%') {
                if (i + 2 >= s.length) return null
                val hex = s.substring(i + 1, i + 3)
                if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
                bytes.write(hex.toInt(16))
                i += 3
            }
            out.append(try {
                Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes.toByteArray()))
            } catch (_: java.nio.charset.CharacterCodingException) { return null })
        }
        return out.toString()
    }

    private val href = Pattern.compile("[ \\t\\n\\f\\r]href[ \\t\\n\\f\\r]*=[ \\t\\n\\f\\r]*(?:\"([^\"]*)\"|'([^']*)'|([^ \\t\\n\\f\\r>]+))", Pattern.CASE_INSENSITIVE)

    // The target of a link: the last part of the path of its address when that can be a headword,
    // as a dictionary's /wiki/kuća; else empty, and the text of the link is its target.
    private fun linkTarget(markup: String): String {
        val m = href.matcher(markup)
        val value = if (m.find()) m.group(1) ?: m.group(2) ?: m.group(3) else ""
        val path = value.split('?', '#')[0].trimEnd('/')
        val part = percentDecoded(path.substringAfterLast('/'))?.replace('_', ' ') ?: return ""
        return if (part.any { it != ' ' && (it == '.' || it == ':' || spaceOrControl(it)) }) "" else part.trimField()
    }

    private val noteId = Pattern.compile("\\|nid([0-9]{13})\\]")
    private val noteToken = Pattern.compile("(?<![A-Za-z0-9])nidd([0-9]{13})(?![0-9])")
    private val wikiLink = Pattern.compile("\\[\\[([^\\[\\]|\\n]+)(?:\\|([^\\[\\]\\n]+))?\\]\\]")
    private val linkedId = Pattern.compile("\\|nid([0-9]{13})\\]|nidd([0-9]{13})")

    // Replaces each [title|nid…], whose title keeps to one line and may hold brackets after
    // backslashes. Of several ids after one bracket the last one counts.
    private fun noteLinks(s: String, link: (String, String) -> String): String {
        if ("|nid" !in s) return s
        val out = StringBuilder(s.length)
        val id = noteId.matcher(s)
        var from = 0
        var i = s.indexOf('[')
        while (i >= 0) {
            var end = i + 1
            while (end < s.length && s[end] != '\n' && (s[end] != '[' || s[end - 1] == '\\')) end++
            id.region(i + 1, end)
            var at = -1
            var to = 0
            var note = ""
            while (id.find()) { at = id.start(); to = id.end(); note = id.group(1) }
            if (at >= 0) {
                out.append(s, from, i).append(link(s.substring(i + 1, at), note))
                from = to
            }
            i = s.indexOf('[', end)
        }
        return out.append(s, from, s.length).toString()
    }

    private fun linked(target: String, text: String): String {
        val spaced = StringBuilder(target.length)
        for (c in target) if (!spaceOrControl(c)) spaced.append(c) else if (spaced.lastOrNull() != ' ') spaced.append(' ')
        return AnkiMarkup.LINK + spaced.toString().trimField() + AnkiMarkup.LINK_TEXT + text + AnkiMarkup.LINK_END
    }

    // Keeps a link only when it stays on one line and inside no other one, with its text for its
    // target when it has none, and every style closed at the end of its line.
    private fun balancedLinks(s: String): String {
        val links = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == AnkiMarkup.LINK) {
                val mid = s.indexOf(AnkiMarkup.LINK_TEXT, i + 1)
                var end = mid + 1
                while (end < s.length && s[end] != AnkiMarkup.LINK_END && s[end] != '\n' && s[end] != '\u0001' &&
                    s[end] != AnkiMarkup.LINK && s[end] != AnkiMarkup.LINK_TEXT) end++
                val body = if (s.getOrNull(end) == AnkiMarkup.LINK_END) s.substring(mid + 1, end) else ""
                val text = AnkiMarkup.plain(body).trimField()
                if (text.isNotEmpty()) {
                    links.append(linked(s.substring(i + 1, mid).trimField().ifEmpty { text }, body))
                    i = end + 1
                } else i = maxOf(mid, i) + 1
                continue
            }
            if (c != AnkiMarkup.LINK_TEXT && c != AnkiMarkup.LINK_END) links.append(c)
            i++
        }
        val out = StringBuilder(links.length)
        var bold = 0
        var italic = 0
        var reopen = false
        for (c in links) {
            if (reopen && c != AnkiMarkup.BULLET && c != AnkiMarkup.NUMBERED) {
                if (bold > 0) out.append(AnkiMarkup.BOLD)
                if (italic > 0) out.append(AnkiMarkup.ITALIC)
                reopen = false
            }
            when (c) {
                AnkiMarkup.BOLD -> if (bold++ == 0) out.append(c)
                AnkiMarkup.UNBOLD -> if (bold > 0 && --bold == 0) out.append(c)
                AnkiMarkup.ITALIC -> if (italic++ == 0) out.append(c)
                AnkiMarkup.UNITALIC -> if (italic > 0 && --italic == 0) out.append(c)
                '\n' -> {
                    if (italic > 0) out.append(AnkiMarkup.UNITALIC)
                    if (bold > 0) out.append(AnkiMarkup.UNBOLD)
                    out.append(c)
                    reopen = true
                }
                else -> out.append(c)
            }
        }
        if (italic > 0) out.append(AnkiMarkup.UNITALIC)
        if (bold > 0) out.append(AnkiMarkup.UNBOLD)
        return out.toString()
    }

    private fun opposite(c: Char) = when (c) {
        AnkiMarkup.BOLD -> AnkiMarkup.UNBOLD
        AnkiMarkup.UNBOLD -> AnkiMarkup.BOLD
        AnkiMarkup.ITALIC -> AnkiMarkup.UNITALIC
        AnkiMarkup.UNITALIC -> AnkiMarkup.ITALIC
        else -> null
    }

    // A style that opens and closes with nothing between goes, and so does the pair around it then.
    private fun withoutEmptyStyles(s: String): String {
        val out = StringBuilder(s.length)
        for (c in s) if (out.isNotEmpty() && opposite(c) == out.last()) out.setLength(out.length - 1) else out.append(c)
        return out.toString()
    }

    // The meaning or the note of a card with its bold, italic, links and, in a note (list), the
    // items of its lists: the text of clean() with these marks among it. noteWord gives the
    // headword of a note by its id.
    fun richField(source: String, list: Boolean = false, noteWord: (String) -> String? = { null }): String {
        // The open lists, each with the number of its last item, null without numbers.
        val lists = ArrayList<Int?>()
        var s = AnkiHtml.visible(shown(source), mark = { name, close, markup ->
            when (name) {
                "b", "strong" -> (if (close) AnkiMarkup.UNBOLD else AnkiMarkup.BOLD).toString()
                "i", "em" -> (if (close) AnkiMarkup.UNITALIC else AnkiMarkup.ITALIC).toString()
                "ul", "ol" -> { if (close) lists.removeLastOrNull() else lists.add(if (name == "ol") 0 else null); "" }
                "li" -> if (close || !list || lists.isEmpty()) "" else {
                    val n = lists.last()?.plus(1)
                    lists[lists.lastIndex] = n
                    if (n == null) AnkiMarkup.BULLET.toString() else AnkiMarkup.numbered(n)
                }
                "a" -> if (close) AnkiMarkup.LINK_END.toString() else AnkiMarkup.LINK + linkTarget(markup) + AnkiMarkup.LINK_TEXT
                else -> ""
            }
        })
        s = decoded(s)
        s = noteLinks(s) { raw, id ->
            val head = noteWord(id)
            val title = raw.replace("\\[", "[")
            if (head != null) linked(head, if (AnkiMarkup.plain(title).trimField().isNotEmpty()) title else head) else title
        }
        s = noteToken.replaceEach(s) { m -> noteWord(m.group(1))?.let { linked(it, it) } ?: "" }
        s = wikiLink.replaceEach(s) { m ->
            val head = AnkiMarkup.plain(m.group(1)).trimField()
            if (head.isNotEmpty()) linked(head, m.group(2) ?: m.group(1)) else m.group()
        }
        s = AnkiMarkup.withoutBlankMarks(balancedLinks(s))
        s = AnkiMarkup.keepShown(s, tidy(AnkiMarkup.plain(s)))
        s = withoutEmptyStyles(s)
        return if (s.toByteArray().size > 65536) clean(source, true) else s
    }

    // Unicode spaces, as in the other readers: a no-break space next to a line
    // break or a bracket must not stay in the text.
    private val spaceRun = Pattern.compile("""[\s\p{Z}]+""")
    private fun flat(html: String, marks: Boolean = false) =
        spaceRun.replaceEach(clean(html, true, marks)) { m -> m.group().let { if ('\n' in it) " " else it } }
    private val unmark = Regex("[${AnkiHtml.MARK_OPEN}${AnkiHtml.MARK_CLOSE}]")
    private val star = Pattern.compile("""\*([^*\s\p{Z}](?:[^*]*[^*\s\p{Z}])?)\*""")
    private fun starred(s: String) = star.matcher(s).replaceAll("${AnkiHtml.MARK_OPEN}\$1${AnkiHtml.MARK_CLOSE}")
    // Each example of a dictionary entry stands alone: a mark it leaves open closes at its end.
    private fun balanced(s: String): String {
        var depth = 0
        val out = StringBuilder()
        for (c in s) {
            if (c == AnkiHtml.MARK_CLOSE && depth == 0) continue
            if (c == AnkiHtml.MARK_OPEN) depth++ else if (c == AnkiHtml.MARK_CLOSE) depth--
            out.append(c)
        }
        repeat(depth) { out.append(AnkiHtml.MARK_CLOSE) }
        return out.toString()
    }
    private fun StringBuilder.escaped(c: Char) = (if (c == '\\' || c == '[' || c == ']') append('\\') else this).append(c)
    private val wordTypes = setOf(Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER,
        Character.MODIFIER_LETTER, Character.OTHER_LETTER, Character.NON_SPACING_MARK, Character.ENCLOSING_MARK,
        Character.COMBINING_SPACING_MARK, Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER)
    private fun isWord(codePoint: Int) = Character.getType(codePoint).toByte() in wordTypes

    // A longer headword is a text of its own: it is not looked for in the example.
    private const val LONGEST_MARKED = 1024

    // An example marks the headword as built-in cards do, "[x]": where the deck made it bold,
    // underlined or *starred*, and in a line without such marks where the headword stands as it
    // is, a whole word in any case. The deck's own brackets and backslashes are escaped.
    private fun markExamples(text: String, head: String): String {
        val word = buildString { head.forEach { escaped(it) } }.lowercase()
        // A mark across a line break goes on in the next line: an example a line.
        var depth = 0
        return text.split('\n').joinToString("\n") { line ->
            val out = StringBuilder()
            val inner = StringBuilder()
            var marked = false
            fun flush() {
                val core = inner.toString().trimField()
                if (core.isEmpty()) out.append(inner) else {
                    val at = inner.indexOf(core)
                    out.append(inner, 0, at).append('[').append(core).append(']').append(inner, at + core.length, inner.length)
                    marked = true
                }
                inner.setLength(0)
            }
            for (c in starred(line)) when {
                c == AnkiHtml.MARK_OPEN -> depth++
                c == AnkiHtml.MARK_CLOSE -> if (depth > 0 && --depth == 0) flush()
                depth > 0 -> inner.escaped(c)
                else -> out.escaped(c)
            }
            if (depth > 0) flush()
            var s = out.toString()
            // A deck that sets the whole example in bold marks no word in it.
            val whole = markedParts(s)
            if (whole.size == 1 && whole[0].second) s = buildString { whole[0].first.forEach { escaped(it) } }
            else if (marked) return@joinToString s
            if (word.isEmpty() || word.length > LONGEST_MARKED) return@joinToString s
            for (i in 0..s.length - word.length) {
                val end = i + word.length
                if ((i == 0 || !isWord(s.codePointBefore(i))) && (end == s.length || !isWord(s.codePointAt(end))) &&
                    s.substring(i, end).lowercase() == word) return@joinToString s.substring(0, i) + "[" + s.substring(i, end) + "]" + s.substring(end)
            }
            s
        }
    }

    private val elements = listOf("pre", "b", "ol", "li", "dd").associateWith { pattern("<$it\\b[^>]*>([\\s\\S]*?)</$it>") }
    private fun inside(html: String, tag: String) = buildList { elements.getValue(tag).each(html) { add(it.group(1)) } }
    private val underline = Regex("<u\\b", RegexOption.IGNORE_CASE)
    private val cyrillic = Regex("[\u0400-\u052f]")
    private val rule = pattern("<hr\\b")
    private val definitionExamples = pattern("<dl\\b[\\s\\S]*?</dl>")
    private val usage = Pattern.compile("""^(.*?[^\s\p{Z}])[\s\p{Z}]*\(([^()]+)\)[\s\p{Z}]*([.!?\u2026\u0002\u0003]*)$""")
    private val openQuote = Regex("""^(\u0002?)["\u201c\u201e]\s*""")
    private val closeQuote = Regex("""["\u201d](\u0003?)$""")
    private fun unquoted(s: String): String {
        val text = openQuote.replace(s, "\$1")
        val close = closeQuote.find(text) ?: return text
        return text.substring(0, close.range.first).trimEnd() + close.groupValues[1]
    }

    // The gloss block of a dictionary export: a main gloss, then part-of-speech
    // lines, each followed by bold glosses and a line of Cyrillic synonyms, then
    // the headword underlined and its glosses again.
    private fun glosses(block: String): List<String> {
        val main = ArrayList<String>()
        val groups = ArrayList<MutableList<String>>()
        var group: MutableList<String>? = null
        var gloss = false
        for (line in block.split('\n')) {
            val plain = flat(line)
            val bold = inside(line, "b").map(::flat).filter { it.isNotEmpty() }
            if (plain.isEmpty() || underline.containsMatchIn(line) && bold.isEmpty()) {
                if (plain.isNotEmpty()) group = null
                gloss = false
                continue
            }
            if (bold.isNotEmpty()) {
                val open = group
                if (open != null) open += plain
                else for (b in bold) if (main.none { it.equals(b, ignoreCase = true) }) main += b
                gloss = true
                continue
            }
            if (!cyrillic.containsMatchIn(plain)) group = mutableListOf(SENSE_MARK + plain).also { groups += it }
            else if (gloss) group?.let { it[it.lastIndex] += SENSE_MARK + plain }
            gloss = false
        }
        return listOfNotNull(main.takeIf { it.isNotEmpty() }?.joinToString(", ")) + groups.filter { it.size > 1 }.flatten()
    }

    class DictionaryEntry(val senses: List<String>, val examples: List<Pair<String, String>>)

    // A dictionary export (a gloss block in <pre>, a Wiktionary page, a list of
    // "sentence (translation)" lines, parted by rules) cleaned line by line numbers
    // every heading, headword and example as a sense. Keep the glosses as senses,
    // the usage examples as sentence and translation and drop the rest.
    // Wiktionary definitions count only without a gloss block; its second copy, in
    // the other script, is left out. Null for a field without rules or these parts.
    fun dictionaryEntry(field: String): DictionaryEntry? {
        if (!rule.matcher(field).find()) return null
        val source = AnkiHtml.visible(field, tags = true)
        val rules = rule.matcher(source)
        if (!rules.find()) return null
        // A gloss block ends with its underlined headword; a code block between
        // rules is no gloss block and reads as before.
        val block = elements.getValue("pre").matcher(source).let { if (it.find()) it.group(1) else null }
            ?.takeIf { underline.containsMatchIn(it) }
        val start = source.indexOf("mw-parser-output")
        val end = if (start < 0) -1 else rule.matcher(source).region(start, source.length).let { if (it.find()) it.start() else source.length }
        val senses = (block?.let(::glosses) ?: emptyList()).ifEmpty {
            buildList {
                if (start < 0) return@buildList
                val li = elements.getValue("li").matcher(source)
                elements.getValue("ol").each(source, start, end) { ol ->
                    li.region(ol.start(1), ol.end(1))
                    while (li.find()) flat(definitionExamples.matcher(li.group(1)).replaceAll("")).let { if (it.isNotEmpty()) add(it) }
                }
            }
        }
        if (senses.isEmpty()) return null
        val examples = ArrayList<Pair<String, String>>()
        if (start >= 0) elements.getValue("dd").each(source, start, end) { dd ->
            val parts = flat(dd.group(1), true).split('\u2015').map { it.trimField() }
            val translation = parts.getOrNull(1).orEmpty()
            if (parts[0].isNotEmpty() && translation.isNotEmpty()) examples += balanced(parts[0]) to translation.replace(unmark, "")
        }
        var cut = rules.start()
        while (rules.find()) cut = rules.start()
        if (source.indexOf("mw-parser-output", cut) < 0) elements.getValue("li").each(source, cut) { li ->
            val m = usage.matcher(starred(flat(li.group(1), true)).replace("*", ""))
            if (m.find()) examples += balanced(unquoted(m.group(1))) to
                m.group(2).replace(unmark, "").trimField() + m.group(3).replace(unmark, "")
        }
        return DictionaryEntry(senses, examples)
    }

    // The note as the deck holds it, for a report of a card read wrong: each field after its name,
    // without the control characters the feedback server refuses. A longer note keeps its start
    // and its end, where a dictionary export has its glosses and its examples.
    const val RAW_LIMIT = 16384
    private const val RAW_HEAD = 12288
    fun rawNote(names: List<String>, fields: List<String>): String {
        val text = fields.withIndex().joinToString("\n") { (i, f) -> (names.getOrNull(i) ?: (i + 1).toString()) + ": " + f }.replace(CONTROL, "")
        if (text.length <= RAW_LIMIT) return text
        val head = text.substring(0, RAW_HEAD).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }
        val tail = text.substring(text.length - (RAW_LIMIT - RAW_HEAD - 3)).let { if (it.first().isLowSurrogate()) it.drop(1) else it }
        return head + "\n\u2026\n" + tail
    }

    private val languageNames = AnkiLanguages.aliases.flatMap { (tag, names) -> names.split(" ").map { it to tag } }.toMap()
    private val roleWords = mapOf("word" to "word", "wort" to "word", "term" to "word", "vocab" to "word", "vocabulary" to "word",
        "meaning" to "meaning", "translation" to "meaning", "definition" to "definition",
        "ex" to "example", "example" to "example", "examples" to "example", "sentence" to "example", "sentences" to "example", "satz" to "example", "beispiel" to "example")
    private class FieldLanguage(val lang: String, val role: String)
    private class StatedRoles(val word: Int, val meaning: Int, val example: Int, val exampleTranslation: Int)

    // The language and role a field name states: "de1", "German", "WordDE",
    // "Example_EN", "English Translation". Null when a word of the name is neither.
    private fun fieldLanguage(name: String): FieldLanguage? {
        val tokens = ArrayList<String>()
        var token = StringBuilder()
        var lower = false
        for (c in name.trim()) {
            if (c in "\t\n\r _-") { tokens.add(token.toString()); token = StringBuilder(); lower = false; continue }
            if (c.isUpperCase() && lower) { tokens.add(token.toString()); token = StringBuilder() }
            token.append(c)
            lower = c.isLowerCase()
        }
        tokens.add(token.toString())
        var lang = ""
        var role = ""
        for (t in tokens.map { it.lowercase().trimEnd { c -> c in '0'..'9' } }.filter { it.isNotEmpty() }) {
            val l = languageNames[t] ?: if (t in AnkiLanguages.aliases) t else ""
            val r = roleWords[t]
            if (l.isNotEmpty() && lang.isEmpty()) lang = l
            else if (r != null && (role.isEmpty() || role == r)) role = r
            else return null
        }
        return if (lang.isNotEmpty() || role.isNotEmpty()) FieldLanguage(lang, role) else null
    }

    // Roles from the languages field names state. The learned language is the one
    // of a word field, else the other one of a meaning field, else the other one of
    // the only tagged example beside an untagged one, else the first of several
    // tagged plain fields, else the first of several tagged examples. A definition
    // names no side: a dictionary defines a word in its own language. A tagged
    // meaning field beside a plain one of its language translates the example.
    private fun languageRoles(fields: List<String>, usable: List<Int>): StatedRoles {
        val info = fields.map(::fieldLanguage)
        val tagged = info.indices.filter { !info[it]?.lang.isNullOrEmpty() }
        fun langs(list: List<Int>) = list.map { info[it]!!.lang }.distinct()
        val examples = tagged.filter { info[it]!!.role == "example" }
        val plain = tagged.filter { info[it]!!.role !in listOf("example", "definition") }
        val untagged = info.indexOfFirst { it != null && it.lang.isEmpty() && it.role == "example" }
        var learned = tagged.firstOrNull { info[it]!!.role == "word" }?.let { info[it]!!.lang }.orEmpty()
        var native = tagged.firstOrNull { info[it]!!.role == "meaning" }?.let { info[it]!!.lang }.orEmpty()
        if (learned.isEmpty() && native.isEmpty()) {
            if (langs(examples).size == 1 && untagged >= 0) native = langs(examples)[0]
            else if (langs(plain).size > 1) learned = langs(plain)[0]
            else if (langs(examples).size > 1) learned = langs(examples)[0]
        }
        if (learned == native) native = ""
        if (learned.isEmpty() && native.isNotEmpty()) learned = langs(tagged).firstOrNull { it != native }.orEmpty()
        if (native.isEmpty() && learned.isNotEmpty()) native = langs(tagged).firstOrNull { it != learned }.orEmpty()
        fun find(lang: String, roles: List<String>, ok: (Int) -> Boolean = { true }): Int {
            if (lang.isEmpty()) return -1
            for (role in roles) tagged.firstOrNull { info[it]!!.lang == lang && info[it]!!.role == role && ok(it) }?.let { return it }
            return -1
        }
        val word = find(learned, listOf("word", "")) { it in usable }
        val meaning = find(native, listOf("", "meaning", "definition")) { it in usable }
        var example = find(learned, listOf("example"))
        var translation = find(native, listOf("example"))
        if (example < 0 && translation >= 0) example = untagged
        if (translation < 0) translation = find(native, listOf("meaning")) { it != meaning }
        return StatedRoles(word, meaning, example, if (example < 0) -1 else translation)
    }

    fun suggest(fields: List<String>, sample: List<String> = emptyList(), rows: List<List<String>> = emptyList()): AnkiMapping {
        val names = fields.map { it.trim().lowercase().replaceFirst(Regex("^example1_"),"example_") }
        fun find(vararg aliases: String) = aliases.filter { it.isNotEmpty() }.firstNotNullOfOrNull { name -> names.indexOf(name).takeIf { it >= 0 } } ?: -1
        var word = find("word", "expression", "term", "question", "front", "palabra", "单词", "слово")
        var meaning = find("meaning", "translation", "definition", "answer", "rule", "back", "significado", "释义", "释意", "中文", "解释", "перевод")
        fun code(i: Int) = names.getOrNull(i)?.takeIf { it.matches(Regex("[a-z]{2}[0-9]*")) }?.trimEnd { it.isDigit() }.orEmpty()
        val excluded = Regex("^(id$|guid|note.?id|card.?id|chapter|kapitel|tag$|tags$|source|unit|lesson|audio|pos|ipa|example|ejemplo|phon|pinyin)")
        val usable = names.indices.filter { i ->
            !excluded.containsMatchIn(names[i]) && !sample.getOrNull(i).orEmpty().trim().matches(Regex("[A-Za-z]+[-_]?[0-9]{3,}")) &&
                !(i != word && i != meaning && rows.size >= 8 && rows.map { it.getOrNull(i) }.distinct().size <= rows.size / 4)
        }
        if (meaning !in usable) meaning = -1
        val stated = languageRoles(fields, usable)
        if (word !in usable && stated.word >= 0 && stated.word != meaning) word = stated.word
        if (meaning < 0 && stated.meaning >= 0 && stated.meaning != word) meaning = stated.meaning
        if (word !in usable) word = usable.firstOrNull { it != meaning && code(it).isNotEmpty() } ?: usable.firstOrNull { it != meaning } ?: -1
        if (meaning < 0) {
            fun script(s: String) = when {
                s.any { it in '㐀'..'鿿' } -> 2
                s.any { it in 'Ѐ'..'ԯ' } -> 3
                s.any { it.lowercaseChar() in 'a'..'z' } -> 1
                else -> 0
            }
            val from = script(sample.getOrNull(word).orEmpty().take(256))
            val metadata = Regex("phon|pinyin|音标|音標|拼音|posabbr|^pos|audio|example|ejemplo|ipa|pronunciation")
            meaning = usable.filter { it != word }.maxByOrNull { i ->
                val text = sample.getOrNull(i).orEmpty().take(256).trim()
                val to = script(text)
                if (metadata.containsMatchIn(names[i])) -1 else
                    (if (code(i).isNotEmpty()) 8 else 0) + (if (from != 0 && to != 0 && from != to) 4 else 0) + (if (text.split(Regex("\\s+")).size > 2) 1 else 0)
            } ?: -1
        }
        val named = stated.example >= 0 && stated.example != word && stated.example != meaning
        fun extra(vararg aliases: String) = find(*aliases).takeIf { it >= 0 && it != word && it != meaning && !(named && it == stated.example) }
        val examples = names.filter { it.matches(Regex("example_[a-z]{2}")) }
        return AnkiMapping(word, meaning,
            if (named) stated.example else extra("example_"+code(word),"example", "sentence", "ejemplo", "пример",examples.firstOrNull { it != "example_"+code(meaning) }.orEmpty()),
            if (named && stated.exampleTranslation >= 0) stated.exampleTranslation.takeIf { it != word && it != meaning }
            else extra("example_"+code(meaning),"example translation", "sentence translation", "ejemplozh", "examplezh", "例句翻译",examples.firstOrNull { it != (if (code(word).isEmpty()) examples.firstOrNull() else "example_"+code(word)) }.orEmpty()), extra("note", "notes", "comment", "extra"))
    }

    fun suggestType(source: AnkiSource, type: AnkiType): AnkiMapping {
        val rows = source.summary.rows[type.id].orEmpty()
        return suggest(type.fields,rows.firstOrNull().orEmpty(),rows)
    }

    private fun fieldMappings(source: AnkiSource, mappings: Map<String, AnkiMapping?>): (AnkiNote) -> AnkiMapping? {
        val defaults = source.types.filterKeys { it !in mappings }.mapValues { suggestType(source,it.value) }
        return { n -> mappings.getOrDefault(n.notetypeId, defaults[n.notetypeId]) }
    }
    private fun chosen(n: AnkiNote, sections: Set<String>?): AnkiNote? {
        if (sections == null) return n
        val kept = n.sections.filter { it.id in sections }
        return if (kept.isEmpty()) null else n.copy(sections = kept)
    }
    private fun isCloze(n: AnkiNote, m: AnkiMapping) =
        n.cloze || listOf(m.word, m.meaning).any { deletion.containsMatchIn(n.fields.getOrNull(it).orEmpty()) }
    // A note without an id of its own is known by its text (ImportLibrary.sourceKey), which must
    // stay what earlier versions kept.
    private fun isRich(source: AnkiSource, n: AnkiNote) = source.html && (n.guid != null || n.noteId != null)
    private fun withoutReadings(source: AnkiSource, n: AnkiNote, column: Int, text: String): String {
        val name = source.types[n.notetypeId]?.fields?.getOrNull(column)
        return if (name != null && source.readingFields[n.notetypeId]?.contains(name) == true)
            reading.replaceEach(text) { if (it.start(2) < 0) it.group() else it.group(1) } else text
    }

    private fun headword(source: AnkiSource, n: AnkiNote, m: AnkiMapping) =
        umlautPlural(withoutReadings(source, n, m.word, clean(n.fields.getOrNull(m.word).orEmpty(), source.html)))

    // The headwords of the notes other notes link to by their id ([title|nid…] of Note Linker,
    // nidd… of the add-on that previews linked notes). They are found before any note is
    // converted, as a link may come before its note. A deck without such links is read once for it.
    private fun linkedWords(source: AnkiSource, mappings: Map<String, AnkiMapping?>, sections: Set<String>?): Map<String, String> {
        val ids = HashSet<String>()
        val words = HashMap<String, String>()
        if (!source.html) return words
        val mappingOf = fieldMappings(source, mappings)
        fun each(visit: (AnkiNote, AnkiMapping) -> Unit) = source.forEachNote { original ->
            if (Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException()
            val n = chosen(original, sections)
            val m = n?.let(mappingOf)
            if (n != null && m != null && !n.oversized && isRich(source, n) && !isCloze(n, m)) visit(n, m)
        }
        each { n, m ->
            for (i in listOfNotNull(m.meaning, m.note)) {
                val link = linkedId.matcher(n.fields.getOrNull(i).orEmpty())
                while (link.find()) if (ids.size < 10000) ids += link.group(1) ?: link.group(2)
            }
        }
        if (ids.isNotEmpty()) each { n, m ->
            val id = n.noteId
            if (id != null && id in ids) {
                val word = headword(source, n, m)
                if (word.isNotEmpty()) words[id] = word
            }
        }
        return words
    }

    // Converts the notes of the chosen sections one at a time. Each selected note
    // reaches each() with its card, or with null when the note is skipped.
    fun map(source: AnkiSource, mappings: Map<String, AnkiMapping?> = emptyMap(), limits: AnkiLimits = AnkiLimits(),
            sections: Set<String>? = null, progress: (Int,Int) -> Unit = { _,_ -> },
            each: (AnkiNote, AnkiCard?) -> Unit = { _,_ -> }): AnkiPreview =
        pass(source, mappings, limits, sections, linkedWords(source, mappings, sections), progress, each)

    // The replay of the preview is a pass of its own with the same linked words.
    private fun pass(source: AnkiSource, mappings: Map<String, AnkiMapping?>, limits: AnkiLimits, sections: Set<String>?,
                     noteWords: Map<String, String>, progress: (Int,Int) -> Unit, each: (AnkiNote, AnkiCard?) -> Unit): AnkiPreview {
        val first = ArrayList<AnkiCard>()
        val types = LinkedHashMap<String, Pair<Int, AnkiCard>>()
        var count = 0
        var cloze = 0
        var empty = 0
        var emptyRequired = 0
        var oversized = 0
        var mediaReferences = 0
        var total = 0L
        val mappingOf = fieldMappings(source, mappings)
        fun convert(n: AnkiNote): AnkiCard? {
            val m = mappingOf(n) ?: return null
            if (n.oversized) { oversized++; return null }
            if (m.word == m.meaning || minOf(m.word, m.meaning) < 0) throw AnkiError("invalidMapping")
            val rich = isRich(source, n)
            // role: the meaning and the note keep their formatting (richField), the example its
            // marked words (marks).
            fun field(i: Int?, role: String? = null) = i?.let {
                val raw = n.fields.getOrNull(it).orEmpty()
                val text = if (rich && (role == "meaning" || role == "note")) richField(raw, role == "note") { id -> noteWords[id] }
                    else clean(raw, source.html, role == "example")
                withoutReadings(source, n, it, text)
            }
            if (isCloze(n, m)) { cloze++; return null }
            val word = headword(source, n, m)
            val entry = if (source.html) dictionaryEntry(n.fields.getOrNull(m.meaning).orEmpty()) else null
            val meaning = entry?.senses?.joinToString("\n") ?: field(m.meaning, "meaning").orEmpty()
            val examples = entry?.examples?.takeIf { m.example == null && m.exampleTranslation == null && it.isNotEmpty() }
            fun media(i: Int): Int {
                val raw = n.fields.getOrNull(i).orEmpty()
                var n = 0
                sound.each(raw) { if (it.start(1) >= 0) n++ }
                if (source.html) mediaTag.each(raw) { n++ }
                return n
            }
            mediaReferences += listOfNotNull(m.word, m.meaning, m.example, m.exampleTranslation, m.note).distinct().sumOf(::media)
            if (word.isEmpty() || meaning.isEmpty()) {
                if (word.isEmpty() && media(m.word) > 0 || meaning.isEmpty() && media(m.meaning) > 0) empty++ else emptyRequired++
                return null
            }
            val card = AnkiCard(n.noteId, n.notetypeId, n.guid, n.sections, word, meaning,
                (examples?.joinToString("\n") { it.first } ?: field(m.example, "example"))?.let { markExamples(it, word) },
                examples?.joinToString("\n") { it.second } ?: field(m.exampleTranslation), field(m.note, "note"))
            total += listOfNotNull(word, meaning, card.example, card.exampleTranslation, card.note).sumOf { it.toByteArray().size }
            if (count >= minOf(50000, limits.cards) || total > minOf(64 * MIB, limits.cleanBytes)) throw AnkiError("limit")
            return card
        }
        var index = 0
        val size = source.summary.size
        var since = limits.clock()
        source.forEachNote { original ->
            if (++index % 256 == 0 || index == size) { progress(index,size); since = limits.clock() }
            else if (limits.clock() - since > limits.stallMillis) throw AnkiError("limit")
            if (Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException()
            val n = chosen(original, sections) ?: return@forEachNote
            val card = convert(n)
            if (card != null) {
                count++
                if (first.size < 4) first += card
                val type = types[card.notetypeId]
                types[card.notetypeId] = (type?.first ?: 0) + 1 to (type?.second ?: card)
            }
            each(n, card)
        }
        return AnkiPreview(count, first, types, cloze, empty, emptyRequired, mediaReferences, oversized) { sink ->
            pass(source, mappings, limits, sections, noteWords, { _,_ -> }) { note, card ->
                if (card != null) {
                    val type = source.types[note.notetypeId]
                    val m = mappingOf(note)
                    sink(card, if (type == null || m == null) null else AnkiNoteInfo(type.name,
                        listOf(m.word, m.meaning, m.example, m.exampleTranslation, m.note).map { it?.let { i -> type.fields.getOrNull(i) } },
                        rawNote(type.fields, note.fields)))
                }
            }
        }
    }

    fun read(file: File, scratch: File, separator: Char? = null, header: Boolean = false, html: Boolean? = null, limits: AnkiLimits = AnkiLimits(),
             facts: AnkiFacts = AnkiFacts()): AnkiSource {
        try {
            return load(file, scratch, separator, header, html, limits, facts).also(::checkNames)
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            throw AnkiError("limit")
        } catch (_: StackOverflowError) {
            // org.json reads an array inside an array by calling itself.
            throw AnkiError("invalidCollection")
        } catch (e: AnkiError) {
            throw e
        } catch (e: Exception) {
            // A SQLite or archive error can contain a private path or schema.
            val code = e.message?.takeIf { it in errors } ?: when {
                diskFull(e) -> "quota"
                e is java.util.zip.ZipException || e is java.io.EOFException -> "invalidArchive"
                e is java.io.IOException -> "readFailed"
                else -> "invalidCollection"
            }
            throw AnkiError(code)
        }
    }

    // The note kept with each card for a report repeats the names of its type and its fields. Real
    // decks stay far below this; a hostile name would fill the disk.
    private const val LONGEST_NAMES = 256L * MIB
    internal fun checkNames(source: AnkiSource) {
        var total = 0L
        for ((id, count) in source.summary.notes) {
            val type = source.types[id] ?: continue
            total += (type.name + type.fields.joinToString("")).toByteArray().size.toLong() * count
        }
        if (total > LONGEST_NAMES) throw AnkiError("limit")
    }

    private val errors = setOf("limit", "invalidArchive", "invalidCollection", "invalidEncoding",
        "needsTwoColumns", "invalidMapping", "invalidQuoting", "invalidSeparator", "unsupportedVersion", "unsupportedFormat",
        "collectionBackup", "missingCollection")

    private fun load(file: File, scratch: File, separator: Char?, header: Boolean, html: Boolean?, limits: AnkiLimits,
                     facts: AnkiFacts): AnkiSource {
        require(file.length() <= minOf(64 * MIB, limits.input)) { "limit" }
        val ext = file.extension.lowercase()
        require(ext != "colpkg" && !file.name.equals("collection.apkg", true)) { "collectionBackup" }
        if (ext in setOf("txt", "csv", "tsv")) return AnkiText.read({ file.inputStream() }, separator, header, html, limits, facts)
        require(ext == "apkg") { "unsupportedFormat" }
        facts.format = "apkg"
        val archive = try { ZipFile(file) } catch (_: java.io.IOException) { error("invalidArchive") }
        // Later passes read the notes from this copy, so it lives as long as the job.
        val copy = File.createTempFile(COPY_PREFIX, COPY_SUFFIX, scratch)
        try {
            val version = archive.use { zip -> collection(zip, copy, limits, facts) }
            return open(copy).use { discover(it, copy, version == 3, limits, facts) }
        } catch (e: Throwable) {
            copy.delete()
            throw e
        }
    }

    private const val COPY_PREFIX = "anki-"
    private const val COPY_SUFFIX = ".sqlite"

    // Deletes the collection copies earlier reads left in scratch. Only for a
    // job whose sources are gone: a resumed job reads its source again.
    fun dropCopies(scratch: File) {
        scratch.listFiles { f -> f.name.startsWith(COPY_PREFIX) && f.name.endsWith(COPY_SUFFIX) }?.forEach { it.delete() }
    }

    private fun open(copy: File) = SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READONLY or
        SQLiteDatabase.NO_LOCALIZED_COLLATORS, { error("invalidCollection") }).apply { execSQL("PRAGMA trusted_schema=OFF") }

    // Writes the collection to copy and returns its package version. Only a
    // Zstandard collection passes through memory, because the decoder needs it whole.
    private fun collection(zip: ZipFile, copy: File, limits: AnkiLimits, facts: AnkiFacts): Int {
        require(zip.size() <= 10000) { "limit" }
        val names = HashSet<String>()
        for (entry in zip.entries()) require(names.add(entry.name) && entry.name != ".." &&
            entry.name.none { it == '/' || it == '\\' || it == '\u0000' }) { "invalidArchive" }
        fun entry(name: String, limit: Int) = (zip.getEntry(name) ?: error("missingCollection")).also {
            require(it.size in 0..limit.toLong()) { "limit" }
        }
        fun extract(name: String, limit: Int): ByteArray {
            val e = entry(name, limit)
            val bytes = ByteArray(e.size.toInt())
            zip.getInputStream(e).use { stream ->
                java.io.DataInputStream(stream).readFully(bytes)
                require(stream.read() == -1 && CRC32().apply { update(bytes) }.value == e.crc) { "invalidArchive" }
            }
            return bytes
        }
        val version = if ("meta" in names) protobuf(extract("meta", 4096), 1)
            else if ("collection.anki21" in names) 2 else 1
        val member = listOf("", "collection.anki2", "collection.anki21", "collection.anki21b")
        facts.format = "apkg $version"
        require(version in 1..3) { "unsupportedVersion" }
        val limit = minOf(64 * MIB, limits.collection)
        val head = ByteArray(100)
        fun header() = require(String(head, 0, 16, Charsets.US_ASCII) == "SQLite format 3\u0000") { "invalidCollection" }
        // Android exposes OPEN_READONLY but not SQLite's immutable URI flag.
        val journal = 18
        if (version == 3) {
            val bytes = AnkiZstd(extract(member[3], limit), limit).decode()
            require(bytes.size >= 100) { "invalidCollection" }
            bytes.copyInto(head, 0, 0, 100)
            header()
            if (bytes[journal] == 2.toByte() && bytes[journal + 1] == 2.toByte()) { bytes[journal] = 1; bytes[journal + 1] = 1 }
            AnkiSchema.resolveFieldCollation(bytes)
            copy.writeBytes(bytes)
            return version
        }
        val e = entry(member[version], limit)
        val crc = CRC32()
        var size = 0L
        zip.getInputStream(e).use { input ->
            copy.outputStream().use { out ->
                val buffer = ByteArray(65536)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    size += n
                    require(size <= e.size) { "invalidArchive" }
                    crc.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                }
            }
        }
        require(size == e.size && crc.value == e.crc) { "invalidArchive" }
        java.io.RandomAccessFile(copy, "rw").use { f ->
            require(f.length() >= 100) { "invalidCollection" }
            f.readFully(head)
            header()
            if (head[journal] == 2.toByte() && head[journal + 1] == 2.toByte()) {
                f.seek(journal.toLong())
                f.write(byteArrayOf(1, 1))
            }
        }
        return version
    }

    private fun protobuf(bytes: ByteArray, wanted: Int, visit: ((Int, String) -> Unit)? = null): Int {
        var pos = 0
        fun number(): Long {
            var n = 0L
            for (shift in 0..63 step 7) {
                require(pos < bytes.size) { "invalidCollection" }
                val b = bytes[pos++].toInt() and 255
                require(shift != 63 || b <= 1) { "invalidCollection" }
                n = n or ((b and 127).toLong() shl shift)
                if (b < 128) return n
            }
            error("invalidCollection")
        }
        while (pos < bytes.size) {
            val fieldKey = number()
            require(fieldKey in 0..0xffffffffL) { "invalidCollection" }
            val key = fieldKey.toInt()
            when (key and 7) {
                0 -> { val n = number(); if (key ushr 3 == wanted) return if (n in 0..Int.MAX_VALUE.toLong()) n.toInt() else -1 }
                2 -> {
                    val n = number()
                    require(n in 0..(bytes.size - pos).toLong())
                    if (visit != null && (key ushr 3) in 1..2) visit(key ushr 3, String(bytes, pos, n.toInt(), Charsets.UTF_8))
                    pos += n.toInt()
                }
                1 -> pos += 8
                5 -> pos += 4
                else -> error("invalidCollection")
            }
        }
        require(pos == bytes.size) { "invalidCollection" }
        return 0
    }

    private data class Model(val name: String, val cloze: Boolean, val fields: MutableMap<Int, String> = sortedMapOf())

    private fun Cursor.utf8(column: Int) = getBlob(column).toString(Charsets.UTF_8)

    private fun SQLiteDatabase.rows(sql: String, limit: Int, body: (Cursor) -> Unit) {
        rawQuery(sql, null).use { c ->
            var n = 0
            while (c.moveToNext()) { if (Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException(); require(++n <= limit) { "limit" }; body(c) }
        }
    }

    private fun discover(db: SQLiteDatabase, copy: File, modern: Boolean, limits: AnkiLimits, facts: AnkiFacts): AnkiSource {
        fun rows(sql: String, limit: Int, body: (Cursor) -> Unit) = db.rows(sql, limit, body)
        val required = mutableSetOf("col", "notes", "cards")
        if (modern) required.addAll(listOf("decks", "notetypes", "fields", "templates"))
        rows("SELECT name,sql FROM sqlite_master WHERE type='table'", 512) {
            val ddl = it.getString(1).orEmpty()
            if (ddl.startsWith("CREATE TABLE ", true) && !Regex("""\b(?:GENERATED|AS\s*\()""", RegexOption.IGNORE_CASE).containsMatchIn(ddl))
                required.remove(it.getString(0))
        }
        require(required.isEmpty()) { "invalidCollection" }
        var versions = 0
        rows("SELECT CAST(ver AS INTEGER) FROM col LIMIT 2", 2) {
            versions++
            facts.schema = it.getLong(0)
            require(it.getLong(0) == if (modern) 18L else 11L) { "unsupportedVersion" }
        }
        require(versions == 1) { "unsupportedVersion" }
        val decks = HashMap<Long, String>()
        val models = HashMap<Long, Model>()
        val hints = HashMap<String, MutableMap<String, String>>()
        val tts = pattern("""\{\{tts\s+([a-z]{2,8})[^:{}]*:([^{}]+)\}\}""")
        val readingFields = HashMap<String, MutableSet<String>>()
        val filter = pattern("""\{\{(?:furigana|kana|kanji):([^:{}]+)\}\}""")
        fun template(id: String, format: String) {
            filter.each(format) { readingFields.getOrPut(id) { mutableSetOf() }.add(it.group(1).trim()) }
            tts.each(format) { hints.getOrPut(id) { mutableMapOf() }[it.group(2).trim()] = it.group(1).lowercase() }
        }
        if (modern) {
            rows("SELECT id,CAST(name AS BLOB) FROM decks NOT INDEXED", 512) { decks[it.getLong(0)] = it.utf8(1).replace("\u001f", "::") }
            rows("SELECT id,CAST(name AS BLOB),config FROM notetypes NOT INDEXED", 512) {
                models[it.getLong(0)] = Model(it.utf8(1), protobuf(it.getBlob(2), 1) == 1)
            }
            rows("SELECT ntid,ord,CAST(name AS BLOB) FROM fields NOT INDEXED", 65536) {
                require(it.getInt(1) in 0..127) { "invalidCollection" }
                require(models[it.getLong(0)]?.fields?.put(it.getInt(1), it.utf8(2)) == null) { "invalidCollection" }
            }
            rows("SELECT ntid,config FROM templates NOT INDEXED", 65536) { c ->
                if (c.getLong(0) !in models) return@rows
                protobuf(c.getBlob(1), 0) { _, value -> template(c.getLong(0).toString(), value) }
            }
        } else rows("SELECT decks,models FROM col", 1) { c ->
            val d = JSONObject(c.getString(0))
            val m = JSONObject(c.getString(1))
            require(maxOf(d.length(), m.length()) <= 512) { "limit" }
            for (id in d.keys()) decks[id.toLong()] = d.getJSONObject(id).getString("name")
            for (id in m.keys()) {
                val v = m.getJSONObject(id)
                val model = Model(v.getString("name"), v.optInt("type") == 1)
                val fields = v.getJSONArray("flds")
                require(fields.length() <= 128) { "limit" }
                for (i in 0 until fields.length()) fields.getJSONObject(i).let { require(model.fields.put(it.getInt("ord"), it.getString("name")) == null) { "invalidCollection" } }
                v.optJSONArray("tmpls")?.let { templates ->
                    for (i in 0 until templates.length()) {
                        val t = templates.getJSONObject(i)
                        template(id, t.optString("qfmt"))
                        template(id, t.optString("afmt"))
                    }
                }
                models[id.toLong()] = model
            }
        }
        val types = models.entries.associate { (id, m) ->
            require(m.fields.keys.toList() == m.fields.values.indices.toList()) { "invalidCollection" }
            id.toString() to AnkiType(id.toString(), m.name, m.fields.values.toList())
        }
        facts.types = types.values.map { it.fields }
        val members = HashMap<Long, MutableSet<Long>>()
        rows("SELECT nid,did,odid FROM cards NOT INDEXED", 250000) {
            val id = it.getLong(2).takeIf { original -> original != 0L && original in decks } ?: it.getLong(1)
            require(id in decks) { "invalidCollection" }
            members.getOrPut(it.getLong(0)) { mutableSetOf() }.add(id)
        }
        val sections = members.mapValues { (_, ids) -> ids.map { AnkiSection(it.toString(), decks.getValue(it)) }.sortedWith(compareBy({ it.name }, { it.id })) }
        val cloze = models.mapValues { it.value.cloze }
        val summary = AnkiSummary()
        facts.notes = 0
        notes(db, sections, cloze, limits) { summary.add(it); facts.notes = summary.size }
        return AnkiSource(types, true, summary, hints, readingFields) { each -> open(copy).use { notes(it, sections, cloze, limits, each) } }
    }

    private fun notes(db: SQLiteDatabase, sections: Map<Long, List<AnkiSection>>, cloze: Map<Long, Boolean>, limits: AnkiLimits, each: (AnkiNote) -> Unit) {
        // CursorWindow cannot hold an arbitrary note, even when its siblings fit.
        val chunk = 256 * 1024
        db.rows("SELECT id,CAST(guid AS BLOB),mid,coalesce(substr(CAST(flds AS BLOB),1,$chunk),x''),length(CAST(flds AS BLOB)) FROM notes NOT INDEXED", minOf(100000, limits.notes)) { c ->
            val member = sections[c.getLong(0)] ?: return@rows
            val size = c.getInt(4)
            val fields = if (size > 128 * 65537) emptyList() else {
                val first = c.getBlob(3)
                val bytes = if (size <= chunk) first else first.copyOf(size).also { all ->
                    for (offset in chunk until size step chunk) {
                        db.rawQuery("SELECT substr(CAST(flds AS BLOB),?,$chunk) FROM notes WHERE id=?",
                            arrayOf((offset+1).toString(),c.getLong(0).toString())).use { part ->
                            check(part.moveToFirst())
                            part.getBlob(0).copyInto(all,offset)
                        }
                    }
                }
                bytes.toString(Charsets.UTF_8).split('\u001f', limit = 129)
            }
            val oversized = fields.isEmpty() || fields.any { it.toByteArray().size > 65536 }
            require(fields.size <= 128) { "limit" }
            each(AnkiNote(c.utf8(1), c.getLong(2).toString(), if (oversized) emptyList() else fields, member, cloze.getValue(c.getLong(2)), c.getLong(0).toString(), oversized))
        }
    }
}
