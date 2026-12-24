package org.kostja.reci.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

// Translations of a word from Wiktionary, asked only when the user presses the button for it: the
// English edition for a word translated into English, the Russian one into Russian. The same as
// web/v219/wiktionary.js and ReciCore/Wiktionary.swift; tests/school-lists-wiktionary.json checks
// all three.
internal object Wiktionary {
    class Source(val host: String, val kind: String)

    // Up to three senses, the first example among them with its word marked [ ] and its
    // translation, and the article they come from.
    data class Found(val senses: List<String>, val example: String, val exampleTr: String, val url: String = "")

    private class Item(val sense: String, val example: String, val exampleTr: String)

    private fun primary(tag: String) = tag.lowercase().substringBefore('-')

    // Serbian has its entries under Serbo-Croatian too, and a Latin spelling in the Russian
    // edition is often only under Croatian or Bosnian.
    private fun languages(learned: String, kind: String) = when {
        primary(learned) != "sr" -> listOf(primary(learned))
        kind == "rest" -> listOf("sh", "sr")
        else -> listOf("sr", "sh", "hr", "bs")
    }

    // The edition that translates into the language of the pair, or null when none is parsed.
    fun source(learned: String, translation: String): Source? = when {
        primary(learned) == primary(translation) -> null
        primary(translation) == "en" -> Source("en.wiktionary.org", "rest")
        primary(translation) == "ru" -> Source("ru.wiktionary.org", "wikitext")
        else -> null
    }

    // The titles asked for a word in turn: a Serbian word in Cyrillic also in Latin letters,
    // which the editions use more.
    fun titles(word: String, learned: String): List<String> {
        val latin = if (primary(learned) == "sr") Translit.toLatin(word) else word
        return if (latin == word) listOf(word) else listOf(word, latin)
    }

    // encodeURIComponent: UTF-8 bytes, all but letters, digits and -_.!~*'() escaped.
    private fun encode(text: String): String {
        val out = StringBuilder()
        for (b in text.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xff
            if (c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code || c.toChar() in "-_.!~*'()") out.append(c.toChar())
            else out.append('%').append(HEX[c shr 4]).append(HEX[c and 15])
        }
        return out.toString()
    }
    private const val HEX = "0123456789ABCDEF"

    fun requestURL(src: Source, title: String) = if (src.kind == "rest")
        "https://${src.host}/api/rest_v1/page/definition/${encode(title)}"
    else "https://${src.host}/w/api.php?action=parse&format=json&formatversion=2&redirects=1&prop=wikitext%7Crevid&origin=*&page=${encode(title)}"

    fun articleURL(src: Source, title: String) = "https://${src.host}/wiki/${encode(title.replace(" ", "_"))}"

    // JS \s spelled out: a regex \s is ASCII on the JVM and Unicode under ICU.
    private const val S = "[\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]"
    private val ENTITY = Regex("&(?:#([0-9]+)|#x([0-9a-fA-F]+)|([a-z]+));")
    private val ENTITIES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0")
    private val TAG = Regex("<[^>]*>")
    private val SELECTED = Regex("\\{\\{выдел\\|([^{}|]*)\\}\\}")
    private val MARKUP = Regex("<ref[^>]*/>|<ref[^>]*>[\\s\\S]*?</ref>|<[^>]*>")
    private val QUOTES = Regex("'{2,}")
    private val LINK = Regex("\\[\\[(?:[^\\]|]*\\|)?([^\\]]*)\\]\\]")
    private val HEADING = Regex("=$S*\\{\\{-([a-z]+)-(?:\\|[^}]*)?\\}\\}$S*=$S*")
    private val MEANING = Regex("=+$S*Значение$S*=+$S*")
    private val ITEM = Regex("#(?![#:*])(.*)")

    // An entity beyond the last code point stays as it is written.
    private fun character(digits: String, radix: Int) =
        digits.toIntOrNull(radix)?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) }

    private fun decode(text: String) = ENTITY.replace(text) { m ->
        val (dec, hex, name) = m.destructured
        (if (dec.isNotEmpty()) character(dec, 10) else if (hex.isNotEmpty()) character(hex, 16) else ENTITIES[name]) ?: m.value
    }

    // A sense is one item of a row, whose senses are parted by semicolons.
    private fun sense(text: String) = SchoolList.squeeze(text.replace(";", ","))

    // Text with the word of an example between U+0001 and U+0002: brackets of the text itself are
    // dropped, as a card would show them as a mark.
    private fun marked(text: String, mark: Boolean) = SchoolList.squeeze(text.replace("[", "").replace("]", ""))
        .replace("\u0001", if (mark) "[" else "").replace("\u0002", if (mark) "]" else "")

    // HTML of the REST answer as text; bold, the word in an example, as the [ ] mark of a card.
    private fun plain(html: String, mark: Boolean): String {
        val text = if (mark) html.replace("<b>", "\u0001").replace("</b>", "\u0002") else html
        return marked(decode(TAG.replace(text, "")), mark)
    }

    // The senses of the first usable entries and the first example among them, or null. A
    // definition that only names another form ("first-person singular of ...") translates nothing.
    private fun result(found: List<Item>): Found? {
        val senses = ArrayList<String>()
        var example = ""
        var exampleTr = ""
        for (f in found) {
            if (f.sense.isEmpty() || f.sense in senses) continue
            senses += f.sense
            if (example.isEmpty() && f.example.isNotEmpty()) {
                example = f.example
                exampleTr = f.exampleTr
            }
            if (senses.size == 3) break
        }
        return if (senses.isEmpty()) null else Found(senses, example, exampleTr)
    }

    private fun objects(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) { a.getJSONObject(it) }

    fun parseRest(json: JSONObject, learned: String): Found? {
        val code = languages(learned, "rest").firstOrNull { json.opt(it) is JSONArray } ?: return null
        val found = ArrayList<Item>()
        for (entry in objects(json.getJSONArray(code))) for (d in objects(entry.optJSONArray("definitions"))) {
            val definition = (d.opt("definition") as? String).orEmpty()
            if ("form-of-definition" in definition) continue
            val e = objects(d.optJSONArray("parsedExamples")).firstOrNull { (it.opt("example") as? String).orEmpty().isNotEmpty() }
            found += Item(sense(plain(definition, false)), e?.let { plain(it.getString("example"), true) }.orEmpty(),
                e?.let { plain((it.opt("translation") as? String).orEmpty(), false) }.orEmpty())
        }
        return result(found)
    }

    // Wikitext without templates and links; {{выдел|...}}, the word in an example, as the [ ] mark
    // of a card. Links go first, as the marked word is often one.
    private fun clean(wikitext: String, mark: Boolean): String {
        val text = SELECTED.replace(LINK.replace(wikitext, "$1")) { "\u0001" + it.groupValues[1] + "\u0002" }
        val out = StringBuilder()
        var depth = 0
        var i = 0
        while (i < text.length) {
            if (text.startsWith("{{", i)) {
                depth++
                i++
            } else if (depth > 0 && text.startsWith("}}", i)) {
                depth--
                i++
            } else if (depth == 0) out.append(text[i])
            i++
        }
        return marked(decode(QUOTES.replace(MARKUP.replace(out, ""), "")), mark)
    }

    // The parameters of the template starting at `at`: positional and named.
    private fun params(text: String, at: Int): Pair<List<String>, Map<String, String>> {
        val parts = ArrayList<String>()
        var depth = 0
        var start = at + 2
        var i = at + 2
        while (i < text.length) {
            if (text.startsWith("{{", i) || text.startsWith("[[", i)) {
                depth++
                i++
            } else if (text.startsWith("}}", i) || text.startsWith("]]", i)) {
                if (depth == 0 && text[i] == '}') break
                depth--
                i++
            } else if (depth == 0 && text[i] == '|') {
                parts += text.substring(start, i)
                start = i + 1
            }
            i++
        }
        parts += text.substring(start, i)
        val positional = ArrayList<String>()
        val named = HashMap<String, String>()
        for (p in parts.drop(1)) {
            val eq = p.indexOf('=')
            if (eq >= 0 && '{' !in p.substring(0, eq)) named[p.substring(0, eq).trim()] = p.substring(eq + 1)
            else positional += p
        }
        return positional to named
    }

    fun parseWikitext(json: JSONObject, learned: String): Found? {
        val parse = json.optJSONObject("parse") ?: return null
        val sections = HashMap<String, MutableList<String>>()
        var current: MutableList<String>? = null
        for (line in parse.getString("wikitext").split("\n")) {
            val h = HEADING.matchEntire(line)
            if (h != null) {
                val code = h.groupValues[1]
                current = if (code in sections) null else ArrayList<String>().also { sections[code] = it }
            } else current?.add(line)
        }
        val code = languages(learned, "wikitext").firstOrNull { it in sections } ?: return null
        val found = ArrayList<Item>()
        var meaning = false
        for (line in sections.getValue(code)) {
            if (line.startsWith("=")) {
                meaning = MEANING.matchEntire(line) != null
                continue
            }
            if (!meaning) continue
            val item = ITEM.matchEntire(line)?.groupValues?.get(1) ?: continue
            val at = item.indexOf("{{пример")
            val (positional, named) = if (at >= 0) params(item, at) else emptyList<String>() to emptyMap<String, String>()
            found += Item(sense(clean(item, false)), clean(positional.firstOrNull().orEmpty(), true), clean(named["перевод"].orEmpty(), false))
        }
        return result(found)
    }

    // The translations of a word, or null when the edition has none usable. get asks a URL and
    // gives its status and, for a success, its body. Throws IOException "network" when the site
    // cannot be reached and "busy" when it asks to wait.
    fun lookUp(word: String, learned: String, translation: String, get: (String) -> Pair<Int, String>): Found? {
        val src = requireNotNull(source(learned, translation))
        for (title in titles(word, learned)) {
            val (status, body) = try { get(requestURL(src, title)) } catch (e: IOException) { throw IOException("network", e) }
            // 400 is a title the site cannot have, as one with a bracket or too long.
            if (status == 404 || status == 400) continue
            if (status == 429) throw IOException("busy")
            if (status !in 200..299) throw IOException("network")
            val json = JSONObject(body)
            // The Russian edition tells of an error in an answer of status 200.
            when (json.optJSONObject("error")?.getString("code")) {
                null -> {}
                "missingtitle", "invalidtitle" -> continue
                "ratelimited" -> throw IOException("busy")
                else -> throw IOException("network")
            }
            val found = if (src.kind == "rest") parseRest(json, learned) else parseWikitext(json, learned)
            if (found != null) return found.copy(url = articleURL(src, (json.optJSONObject("parse")?.opt("title") as? String) ?: title))
        }
        return null
    }
}
