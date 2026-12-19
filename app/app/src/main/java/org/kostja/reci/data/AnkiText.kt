package org.kostja.reci.data

import java.nio.ByteBuffer

internal fun String.trimField() = trim { it in '\t'..'\r' || it == '\u0085' || Character.isSpaceChar(it) }

internal object AnkiText {
    fun read(bytes: ByteArray, separator: Char? = null, header: Boolean = false, html: Boolean? = null, limits: AnkiLimits = AnkiLimits()): AnkiSource {
        require(bytes.size <= 64 * 1024 * 1024) { "limit" }
        val s = try { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF") }
            catch (_: java.nio.charset.CharacterCodingException) { error("invalidEncoding") }
        var pos = 0
        val directives = mutableMapOf<String, String>()
        while (s.getOrNull(pos) == '#') {
            val end = s.indexOf('\n', pos).let { if (it < 0) s.length else it }
            val line = s.substring(pos + 1, end).removeSuffix("\r")
            if (':' in line) {
                val key = line.substringBefore(':').trimField().lowercase()
                val value = line.substringAfter(':')
                directives[key] = if (key == "separator" && (value == " " || value == "\t")) value else value.trimField()
            }
            pos = minOf(s.length, end + 1)
        }
        val separators = mapOf("tab" to '\t', "comma" to ',', "semicolon" to ';', "pipe" to '|', "space" to ' ', "colon" to ':')
        val first = s.substring(pos, s.indexOf('\n', pos).let { if (it < 0) s.length else it })
        val sep = separator ?: if ("separator" in directives) (separators[directives["separator"]?.lowercase()] ?: directives["separator"]?.singleOrNull())
            else listOf('\t', ',', ';').firstOrNull { it in first }
        if (sep == null && "separator" !in directives) error("needsTwoColumns")
        require(sep in separators.values) { "invalidSeparator" }
        val meta = listOf("guid", "deck", "notetype", "tags").associateWith { (directives["$it column"]?.trim()?.toIntOrNull() ?: 0) - 1 }
        fun columns(row: List<String>) = row.filterIndexed { i, _ -> i !in meta.values }
        var names = directives["columns"]?.split(requireNotNull(sep))
        var firstHeader = header
        val notes = ArrayList<AnkiNote>()
        val types = mutableMapOf<String, AnkiType>()
        val sections = HashSet<String>()
        val row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var closed = false
        fun finishField() {
            val value = field.toString()
            require(row.size < 128 && value.toByteArray().size <= 65536) { "limit" }
            row += value
            field.clear()
            closed = false
        }
        fun finishRow() {
            finishField()
            if (firstHeader) { names = row.toList(); firstHeader = false }
            else if (row.size > 1 || row[0].isNotEmpty()) {
                val type = row.getOrNull(meta.getValue("notetype")).orEmpty().ifEmpty { directives["notetype"] ?: "Text" }
                val fields = columns(row)
                types.getOrPut(type) { AnkiType(type, type, names?.let(::columns) ?: fields.indices.map { (it + 1).toString() }) }
                val section = row.getOrNull(meta.getValue("deck")).orEmpty().ifEmpty { directives["deck"] ?: "Imported deck" }
                sections.add(section)
                notes += AnkiNote(row.getOrNull(meta.getValue("guid"))?.ifEmpty { null }, type, fields,
                    listOf(AnkiSection(section, section)))
                require(notes.size <= minOf(100000, limits.notes) && types.size <= 512 && sections.size <= 512) { "limit" }
            }
            row.clear()
        }
        while (pos < s.length) {
            val c = s[pos++]
            if (quoted) {
                if (c != '"') field.append(c)
                else if (s.getOrNull(pos) == '"') { field.append(c); pos++ }
                else { quoted = false; closed = true }
            } else when {
                c == sep -> finishField()
                c == '\r' || c == '\n' -> { if (c == '\r' && s.getOrNull(pos) == '\n') pos++; finishRow() }
                closed -> error("invalidQuoting")
                c == '"' && field.isEmpty() -> quoted = true
                else -> field.append(c)
            }
            require(field.length <= 65536) { "limit" }
        }
        require(!quoted) { "invalidQuoting" }
        if (row.isNotEmpty() || field.isNotEmpty() || closed) finishRow()
        return AnkiSource(notes, types, html ?: directives["html"].equals("true", true))
    }
}
