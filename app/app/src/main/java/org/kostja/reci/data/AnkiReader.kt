package org.kostja.reci.data

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipFile

internal object AnkiReader {
    private const val MIB = 1024 * 1024
    private val entity = Regex("""&(#x[\da-f]+|#\d+|[a-z][a-z0-9]*);""", RegexOption.IGNORE_CASE)

    private val mediaTag = Regex("""<(?:img|video|audio)\b""", RegexOption.IGNORE_CASE)
    private val sound = Regex("""\[sound:[^\]\n]*]""", RegexOption.IGNORE_CASE)
    private val reading = Regex(""" ?([\u3400-\u9fff\u3005]+)\[[\u3041-\u30ff]+]""")
    private val deletion = Regex("""\{\{c\d+::""", RegexOption.IGNORE_CASE)


    private val blankLines = Regex("""(?:\r?\n[ \t]*){2,}""")

    fun clean(value: String, html: Boolean): String {
        if (value.toByteArray().size > 65536) throw AnkiError("limit")
        val text = sound.replace(value, "")
        if (!html) return text.trimField()
        val plain = AnkiHtml.visible(text)
        return entity.replace(plain) {
            val key = it.groupValues[1]
            if (!key.startsWith("#")) AnkiEntities.named[key] ?: it.value else {
                val hex = key.startsWith("#x", true)
                val n = key.drop(if (hex) 2 else 1).toIntOrNull(if (hex) 16 else 10) ?: 0
                if (n in 1..0x10ffff && n !in 0xd800..0xdfff) String(Character.toChars(n)) else "\uFFFD"
            }
        }.replace(blankLines,"\n").trimField()
    }

    private val lineBreak = Regex("""\s*\n\s*""")
    private fun flat(html: String) = clean(html, true).replace(lineBreak, " ")
    private val elements = listOf("pre", "b", "ol", "li", "dd").associateWith { Regex("<$it\\b[^>]*>([\\s\\S]*?)</$it>", RegexOption.IGNORE_CASE) }
    private fun inside(html: String, tag: String) = elements.getValue(tag).findAll(html).map { it.groupValues[1] }.toList()
    private val underline = Regex("<u\\b", RegexOption.IGNORE_CASE)
    private val cyrillic = Regex("[\u0400-\u052f]")
    private val rule = Regex("<hr\\b", RegexOption.IGNORE_CASE)
    private val definitionExamples = Regex("<dl\\b[\\s\\S]*?</dl>", RegexOption.IGNORE_CASE)
    private val usage = Regex("""^(.*?\S)\s*\(([^()]+)\)\s*([.!?\u2026]*)$""")
    private val quotes = Regex("""^["\u201c\u201e]\s*|\s*["\u201d]$""")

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
            if (!cyrillic.containsMatchIn(plain)) group = mutableListOf(plain).also { groups += it }
            else if (gloss) group?.add(plain)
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
    fun dictionaryEntry(source: String): DictionaryEntry? {
        if (!rule.containsMatchIn(source)) return null
        val block = inside(source, "pre").firstOrNull()
        val start = source.indexOf("mw-parser-output")
        val wiki = if (start < 0) "" else source.substring(start).let { s -> rule.find(s)?.let { s.substring(0, it.range.first) } ?: s }
        val senses = (block?.let(::glosses) ?: emptyList()).ifEmpty {
            inside(wiki, "ol").flatMap { inside(it, "li") }.map { flat(definitionExamples.replace(it, "")) }.filter { it.isNotEmpty() }
        }
        if (senses.isEmpty()) return null
        val examples = ArrayList<Pair<String, String>>()
        for (dd in inside(wiki, "dd")) {
            val parts = flat(dd).split('\u2015').map { it.trimField() }
            val translation = parts.getOrNull(1).orEmpty()
            if (parts[0].isNotEmpty() && translation.isNotEmpty()) examples += parts[0] to translation
        }
        val cut = rule.findAll(source).lastOrNull()?.range?.first ?: -1
        val tail = if (cut < 0) "" else source.substring(cut)
        if (cut >= 0 && "mw-parser-output" !in tail) for (li in inside(tail, "li")) {
            val m = usage.find(flat(li).replace("*", "")) ?: continue
            examples += quotes.replace(m.groupValues[1], "") to m.groupValues[2].trimField() + m.groupValues[3]
        }
        return DictionaryEntry(senses, examples)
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
        fun extra(vararg aliases: String) = find(*aliases).takeIf { it >= 0 && it != word && it != meaning }
        val examples = names.filter { it.matches(Regex("example_[a-z]{2}")) }
        return AnkiMapping(word, meaning, extra("example_"+code(word),"example", "sentence", "ejemplo", "пример",examples.firstOrNull { it != "example_"+code(meaning) }.orEmpty()),
            extra("example_"+code(meaning),"example translation", "sentence translation", "ejemplozh", "examplezh", "例句翻译",examples.firstOrNull { it != (if (code(word).isEmpty()) examples.firstOrNull() else "example_"+code(word)) }.orEmpty()), extra("note", "notes", "comment", "extra"))
    }

    fun suggestType(source: AnkiSource, type: AnkiType): AnkiMapping {
        val rows = source.notes.asSequence().filter { !it.oversized && it.notetypeId == type.id }.take(32).map { it.fields }.toList()
        return suggest(type.fields,rows.firstOrNull().orEmpty(),rows)
    }

    fun map(source: AnkiSource, mappings: Map<String, AnkiMapping?> = emptyMap(), limits: AnkiLimits = AnkiLimits(), progress: (Int,Int) -> Unit = { _,_ -> }): AnkiPreview {
        val cards = ArrayList<AnkiCard>()
        var cloze = 0
        var empty = 0
        var emptyRequired = 0
        var oversized = 0
        var mediaReferences = 0
        var total = 0L
        val defaults = source.types.filterKeys { it !in mappings }.mapValues { suggestType(source,it.value) }
        for ((index,n) in source.notes.withIndex()) {
            if ((index+1) % 256 == 0 || index+1 == source.notes.size) progress(index+1,source.notes.size)
            if (Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException()
            val m = mappings.getOrDefault(n.notetypeId, defaults[n.notetypeId]) ?: continue
            if (n.oversized) { oversized++; continue }
            if (m.word == m.meaning || minOf(m.word, m.meaning) < 0) throw AnkiError("invalidMapping")
            fun field(i: Int?) = i?.let {
                val text = clean(n.fields.getOrNull(it).orEmpty(), source.html)
                val name = source.types[n.notetypeId]?.fields?.getOrNull(it)
                if (name != null && source.readingFields[n.notetypeId]?.contains(name) == true)
                    reading.replace(text, "$1") else text
            }
            if (n.cloze || listOf(m.word, m.meaning).any { deletion.containsMatchIn(n.fields.getOrNull(it).orEmpty()) }) { cloze++; continue }
            val word = field(m.word).orEmpty()
            val entry = if (source.html) dictionaryEntry(n.fields.getOrNull(m.meaning).orEmpty()) else null
            val meaning = field(m.meaning).orEmpty().let { plain -> entry?.senses?.joinToString("\n") ?: plain }
            val examples = entry?.examples?.takeIf { m.example == null && m.exampleTranslation == null && it.isNotEmpty() }
            fun media(i: Int): Int {
                val raw = n.fields.getOrNull(i).orEmpty()
                return sound.findAll(raw).count() + if (source.html) mediaTag.findAll(raw).count() else 0
            }
            mediaReferences += listOfNotNull(m.word, m.meaning, m.example, m.exampleTranslation, m.note).distinct().sumOf(::media)
            if (word.isEmpty() || meaning.isEmpty()) {
                if (word.isEmpty() && media(m.word) > 0 || meaning.isEmpty() && media(m.meaning) > 0) empty++ else emptyRequired++
                continue
            }
            val card = AnkiCard(n.noteId, n.notetypeId, n.guid, n.sections, word, meaning,
                examples?.joinToString("\n") { it.first } ?: field(m.example),
                examples?.joinToString("\n") { it.second } ?: field(m.exampleTranslation), field(m.note))
            total += listOfNotNull(word, meaning, card.example, card.exampleTranslation, card.note).sumOf { it.toByteArray().size }
            if (cards.size >= minOf(50000, limits.cards) || total > minOf(64 * MIB, limits.cleanBytes)) throw AnkiError("limit")
            cards += card
        }
        return AnkiPreview(cards, cloze, empty, emptyRequired, mediaReferences, oversized)
    }

    fun read(file: File, scratch: File, separator: Char? = null, header: Boolean = false, html: Boolean? = null, limits: AnkiLimits = AnkiLimits()): AnkiSource {
        try {
            return load(file, scratch, separator, header, html, limits)
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            throw AnkiError("limit")
        } catch (e: AnkiError) {
            throw e
        } catch (e: Exception) {
            // A SQLite or archive error can contain a private path or schema.
            val code = e.message?.takeIf { it in errors } ?: when (e) {
                is java.util.zip.ZipException, is java.io.EOFException -> "invalidArchive"
                is java.io.IOException -> "readFailed"
                else -> "invalidCollection"
            }
            throw AnkiError(code)
        }
    }

    private val errors = setOf("limit", "invalidArchive", "invalidCollection", "invalidEncoding",
        "needsTwoColumns", "invalidMapping", "invalidQuoting", "invalidSeparator", "unsupportedVersion", "unsupportedFormat",
        "collectionBackup", "missingCollection")

    private fun load(file: File, scratch: File, separator: Char?, header: Boolean, html: Boolean?, limits: AnkiLimits): AnkiSource {
        require(file.length() <= minOf(64 * MIB, limits.input)) { "limit" }
        val ext = file.extension.lowercase()
        require(ext != "colpkg" && !file.name.equals("collection.apkg", true)) { "collectionBackup" }
        if (ext in setOf("txt", "csv", "tsv")) return file.inputStream().use { AnkiText.read(it, separator, header, html, limits) }
        require(ext == "apkg") { "unsupportedFormat" }
        val archive = try { ZipFile(file) } catch (_: java.io.IOException) { error("invalidArchive") }
        archive.use { zip ->
            require(zip.size() <= 10000) { "limit" }
            val names = HashSet<String>()
            for (entry in zip.entries()) require(names.add(entry.name) && entry.name != ".." &&
                entry.name.none { it == '/' || it == '\\' || it == '\u0000' }) { "invalidArchive" }
            fun extract(name: String, limit: Int): ByteArray {
                val e = zip.getEntry(name) ?: error("missingCollection")
                require(e.size in 0..limit.toLong()) { "limit" }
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
            require(version in 1..3) { "unsupportedVersion" }
            val stored = extract(member[version], minOf(64 * MIB, limits.collection))
            val bytes = if (version == 3) AnkiZstd(stored, minOf(64 * MIB, limits.collection)).decode() else stored
            require(bytes.size >= 100 && String(bytes, 0, 16, Charsets.US_ASCII) == "SQLite format 3\u0000") { "invalidCollection" }
            // Android exposes OPEN_READONLY but not SQLite's immutable URI flag.
            if (bytes[18] == 2.toByte() && bytes[19] == 2.toByte()) { bytes[18] = 1; bytes[19] = 1 }
            if (version == 3) AnkiSchema.resolveFieldCollation(bytes)
            val copy = File.createTempFile("anki-", ".sqlite", scratch)
            try {
                copy.writeBytes(bytes)
                SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READONLY or
                    SQLiteDatabase.NO_LOCALIZED_COLLATORS, { error("invalidCollection") }).use {
                    return discover(it, version == 3, limits)
                }
            } finally { copy.delete() }
        }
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

    private fun discover(db: SQLiteDatabase, modern: Boolean, limits: AnkiLimits): AnkiSource {
        fun rows(sql: String, limit: Int, body: (Cursor) -> Unit) {
            db.rawQuery(sql, null).use { c ->
                var n = 0
                while (c.moveToNext()) { if (Thread.currentThread().isInterrupted) throw java.util.concurrent.CancellationException(); require(++n <= limit) { "limit" }; body(c) }
            }
        }
        db.execSQL("PRAGMA trusted_schema=OFF")
        val required = mutableSetOf("col", "notes", "cards")
        if (modern) required.addAll(listOf("decks", "notetypes", "fields", "templates"))
        rows("SELECT name,sql FROM sqlite_master WHERE type='table'", 512) {
            val ddl = it.getString(1).orEmpty()
            if (ddl.startsWith("CREATE TABLE ", true) && !Regex("""\b(?:GENERATED|AS\s*\()""", RegexOption.IGNORE_CASE).containsMatchIn(ddl))
                required.remove(it.getString(0))
        }
        require(required.isEmpty()) { "invalidCollection" }
        var versions = 0
        rows("SELECT CAST(ver AS INTEGER) = ${if (modern) 18 else 11} FROM col LIMIT 2", 2) { versions++; require(it.getInt(0) == 1) { "unsupportedVersion" } }
        require(versions == 1) { "unsupportedVersion" }
        val decks = HashMap<Long, String>()
        val models = HashMap<Long, Model>()
        val hints = HashMap<String, MutableMap<String, String>>()
        val tts = Regex("""\{\{tts\s+([a-z]{2,8})(?:[-_][\w-]+)?[^:{}]*:([^{}]+)\}\}""", RegexOption.IGNORE_CASE)
        val readingFields = HashMap<String, MutableSet<String>>()
        val filter = Regex("""\{\{(?:furigana|kana|kanji):([^:{}]+)\}\}""", RegexOption.IGNORE_CASE)
        fun template(id: String, format: String) {
            for (m in filter.findAll(format)) readingFields.getOrPut(id) { mutableSetOf() }.add(m.groupValues[1].trim())
            for (m in tts.findAll(format)) hints.getOrPut(id) { mutableMapOf() }[m.groupValues[2].trim()] = m.groupValues[1].lowercase()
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
        val members = HashMap<Long, MutableSet<Long>>()
        rows("SELECT nid,did,odid FROM cards NOT INDEXED", 250000) {
            val id = it.getLong(2).takeIf { original -> original != 0L && original in decks } ?: it.getLong(1)
            require(id in decks) { "invalidCollection" }
            members.getOrPut(it.getLong(0)) { mutableSetOf() }.add(id)
        }
        val notes = ArrayList<AnkiNote>()
        // CursorWindow cannot hold an arbitrary note, even when its siblings fit.
        val chunk = 256 * 1024
        rows("SELECT id,CAST(guid AS BLOB),mid,coalesce(substr(CAST(flds AS BLOB),1,$chunk),x''),length(CAST(flds AS BLOB)) FROM notes NOT INDEXED", minOf(100000, limits.notes)) { c ->
            val sections = members[c.getLong(0)] ?: return@rows
            val m = models.getValue(c.getLong(2))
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
            notes += AnkiNote(c.utf8(1), c.getLong(2).toString(), if (oversized) emptyList() else fields, sections.map { AnkiSection(it.toString(), decks.getValue(it)) }.sortedWith(compareBy({ it.name }, { it.id })), m.cloze, c.getLong(0).toString(), oversized)
        }
        return AnkiSource(notes, types, true, hints, readingFields)
    }
}
