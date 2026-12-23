package org.kostja.reci.data

import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader

internal fun String.trimField() = trim { it in '\t'..'\r' || it == '\u0085' || Character.isSpaceChar(it) }

internal object AnkiText {
    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException()
    }

    fun read(bytes: ByteArray, separator: Char? = null, header: Boolean = false, html: Boolean? = null, limits: AnkiLimits = AnkiLimits()): AnkiSource {
        require(bytes.size <= minOf(limits.input,64 * 1024 * 1024)) { "limit" }
        return read({ bytes.inputStream() },separator,header,html,limits)
    }

    // The first pass checks the text and summarises it; every later pass parses
    // it again from open() and hands over one note at a time.
    fun read(open: () -> InputStream, separator: Char?, header: Boolean, html: Boolean?, limits: AnkiLimits,
             facts: AnkiFacts = AnkiFacts()): AnkiSource {
        val summary = AnkiSummary()
        facts.format = "text"
        val (types, isHtml) = parse(open, separator, header, html, limits) { summary.add(it); facts.notes = summary.size }
        facts.columns = types.values.maxOfOrNull { it.fields.size } ?: 0
        return AnkiSource(types, isHtml, summary) { each -> parse(open, separator, header, html, limits, each) }
    }

    private fun parse(open: () -> InputStream, separator: Char?, header: Boolean, html: Boolean?, limits: AnkiLimits,
                      each: (AnkiNote) -> Unit): Pair<Map<String, AnkiType>, Boolean> =
        try {
            InputStreamReader(open(),Charsets.UTF_8.newDecoder()).use { parse(it,separator,header,html,limits,each) }
        } catch (_: java.nio.charset.CharacterCodingException) { error("invalidEncoding") }

    private fun parse(reader: Reader, separator: Char?, header: Boolean, html: Boolean?, limits: AnkiLimits,
                      each: (AnkiNote) -> Unit): Pair<Map<String, AnkiType>, Boolean> {
        val chunk = CharArray(8192)
        var offset = 0
        var size = 0
        fun readChar(): Int {
            if (offset >= size) {
                checkInterrupted()
                size = reader.read(chunk)
                if (size < 0) return -1
                offset = 0
            }
            return chunk[offset++].code
        }
        var current = readChar()
        if (current == 0xfeff) current = readChar()
        fun physicalLine(): String = buildString {
            while (current >= 0 && current != '\n'.code) {
                append(current.toChar())
                current = readChar()
            }
        }
        val directives = mutableMapOf<String, String>()
        while (current == '#'.code) {
            current = readChar()
            val line = physicalLine().removeSuffix("\r")
            if (':' in line) {
                val key = line.substringBefore(':').trimField().lowercase()
                val value = line.substringAfter(':')
                directives[key] = if (key == "separator" && (value == " " || value == "\t")) value else value.trimField()
            }
            if (current >= 0) current = readChar()
        }
        val separators = mapOf("tab" to '\t', "comma" to ',', "semicolon" to ';', "pipe" to '|', "space" to ' ', "colon" to ':')
        // Only delimiter inference needs a line of lookahead. Preserve its terminator
        // so a quoted multiline field is parsed by the same rules as later rows.
        val first = if (separator == null && "separator" !in directives) physicalLine() else ""
        var prefix = 0
        fun next(): Int {
            if (prefix < first.length) {
                if ((prefix and 4095) == 0) checkInterrupted()
                return first[prefix++].code
            }
            val result = current
            if (result >= 0) current = readChar()
            return result
        }
        val sep = separator ?: if ("separator" in directives) (separators[directives["separator"]?.lowercase()] ?: directives["separator"]?.singleOrNull())
            else listOf('\t', ',', ';').firstOrNull { it in first }
        if (sep == null && "separator" !in directives) error("needsTwoColumns")
        require(sep in separators.values) { "invalidSeparator" }
        val meta = listOf("guid", "deck", "notetype", "tags").associateWith { (directives["$it column"]?.trim()?.toIntOrNull() ?: 0) - 1 }
        fun columns(row: List<String>) = row.filterIndexed { i, _ -> i !in meta.values }
        var names = directives["columns"]?.split(requireNotNull(sep))
        var firstHeader = header
        var notes = 0
        var kept = 0
        val types = mutableMapOf<String, AnkiType>()
        val sections = HashSet<String>()
        val row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var closed = false
        var oversized = false
        fun append(c: Char) {
            if (field.length <= 65536) field.append(c)
        }
        fun finishField() {
            val value = field.toString()
            require(row.size < 128) { "limit" }
            if (value.length > 65536 || value.toByteArray().size > 65536) {
                oversized = true
                row += ""
            } else row += value
            field.clear()
            closed = false
        }
        fun finishRow() {
            finishField()
            if (firstHeader) { require(!oversized) { "limit" }; names = row.toList(); firstHeader = false }
            else if (oversized || row.size > 1 || row[0].isNotEmpty()) {
                val type = row.getOrNull(meta.getValue("notetype")).orEmpty().ifEmpty { directives["notetype"] ?: "Text" }
                val fields = columns(row)
                types.getOrPut(type) { AnkiType(type, type, names?.let(::columns) ?: fields.indices.map { (it + 1).toString() }) }
                val section = row.getOrNull(meta.getValue("deck")).orEmpty().ifEmpty { directives["deck"] ?: "Imported deck" }
                sections.add(section)
                if (!oversized) kept++
                require(++notes <= minOf(100000, limits.notes) && types.size <= 512 && sections.size <= 512) { "limit" }
                each(AnkiNote(row.getOrNull(meta.getValue("guid"))?.ifEmpty { null }, type, if (oversized) emptyList() else fields,
                    listOf(AnkiSection(section, section)),oversized=oversized))
            }
            oversized = false
            row.clear()
        }
        var lookahead = next()
        while (lookahead >= 0) {
            val c = lookahead.toChar()
            lookahead = next()
            if (quoted) {
                if (c != '"') append(c)
                else if (lookahead == '"'.code) { append(c); lookahead = next() }
                else { quoted = false; closed = true }
            } else when {
                c == sep -> finishField()
                c == '\r' || c == '\n' -> { if (c == '\r' && lookahead == '\n'.code) lookahead = next(); finishRow() }
                closed -> error("invalidQuoting")
                c == '"' && field.isEmpty() -> quoted = true
                else -> append(c)
            }
        }
        require(!quoted) { "invalidQuoting" }
        if (row.isNotEmpty() || field.isNotEmpty() || closed) finishRow()
        require(notes == 0 || kept > 0) { "limit" }
        return types to (html ?: directives["html"].equals("true", true))
    }
}
