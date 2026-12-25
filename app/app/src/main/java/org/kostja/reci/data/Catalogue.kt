package org.kostja.reci.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

// A deck of the catalogue. A null licence is one its author does not state; `file` is null for a
// deck the app may not download.
internal class CatalogueDeck(
    val id: String, val learn: String, val from: String, val title: String, val author: String, val licence: String?,
    val kind: String?, val level: String?, val about: Map<String, String>, val cards: Int?, val size: Long?,
    val page: String, val file: String?, val sha256: String?, val fields: Map<String, String>?,
) {
    // Where the deck comes from; the library keeps it with the deck imported.
    val source get() = file ?: page
}

// The catalogue of Anki decks made by others: dict/catalogue.json on the site, so a deck comes or
// goes without a new version of the app. It is fetched when the user opens the catalogue and at no
// other time. The counterpart of web/v223/catalogue.js and ReciCore/Catalogue.swift;
// tests/catalogue.json keeps them in step.
//
// A deck with a "file" is downloaded by the app from its author's address. One without it is taken
// by hand from its page: AnkiWeb lets browsers and approved clients in and nobody else.
internal object Catalogue {
    val PROBLEMS = linkedMapOf("load" to "Не скачивается", "parse" to "Не читается", "dead" to "Ссылка не работает", "other" to "Другое")
    val KINDS = mapOf("vocabulary" to "Слова", "phrases" to "Фразы", "grammar" to "Грамматика", "course" to "Курс", "sentences" to "Предложения")
    // The longest link and comment a message takes: with the lines around them it stays under the
    // server's 4000 characters.
    const val LONGEST = 1000
    private val ROLES = listOf("word", "meaning", "example", "exampleTranslation", "note")
    private val HOSTS = setOf("raw.githubusercontent.com", "github.com")
    private val ID = Regex("[a-z0-9-]{1,28}")
    private val LANG = Regex("[a-z]{2,3}")
    private val HASH = Regex("[0-9a-f]{64}")
    private val LIMIT = AnkiLimits().input

    private fun link(text: String): URI? = runCatching { URI(text) }.getOrNull()
        ?.takeIf { it.scheme.equals("https", true) && it.host != null && it.rawUserInfo == null && it.port == -1 }

    private fun allowed(file: String) = link(file)?.let { it.host.lowercase(Locale.ROOT) in HOSTS && it.rawQuery == null && it.rawFragment == null } == true

    private fun JSONObject.text(key: String, max: Int): String? = (opt(key) as? String)?.takeIf { it.isNotBlank() && it.length <= max }

    private fun JSONObject.number(key: String): Long? = when (val n = opt(key)) {
        is Int -> n.toLong()
        is Long -> n
        else -> null
    }?.takeIf { it > 0 }

    // Null for an entry this version cannot use.
    private fun deck(o: JSONObject): CatalogueDeck? {
        // A field that is there must be right; one left out is null.
        fun <T> optional(key: String, read: () -> T?): T? = if (o.has(key)) read() ?: throw IllegalArgumentException(key) else null
        return runCatching {
            val about = o.getJSONObject("about")
            val fields = optional("fields") {
                val f = o.getJSONObject("fields")
                f.keys().asSequence().associateWith { requireNotNull(f.text(it, 256)) }.takeIf { it.keys.containsAll(listOf("word", "meaning")) && ROLES.containsAll(it.keys) }
            }
            val file = optional("file") { o.text("file", Int.MAX_VALUE)?.takeIf(::allowed) }
            val size = optional("size") { o.number("size") }
            CatalogueDeck(
                id = requireNotNull(o.text("id", 28)?.takeIf(ID::matches)),
                learn = requireNotNull(o.text("learn", 3)?.takeIf(LANG::matches)),
                from = requireNotNull(o.text("from", 3)?.takeIf(LANG::matches)),
                title = requireNotNull(o.text("title", 256)),
                author = requireNotNull(o.text("author", 256)),
                licence = if (o.isNull("licence") && o.has("licence")) null else requireNotNull(o.text("licence", 256)),
                kind = o.opt("kind") as? String,
                level = optional("level") { o.text("level", 40) },
                about = listOf("ru", "sr", "en").associateWith { requireNotNull(about.text(it, 1000)) },
                cards = optional("cards") { o.number("cards")?.toInt() },
                size = size,
                page = requireNotNull(o.text("page", Int.MAX_VALUE)?.takeIf { link(it) != null }),
                file = file,
                sha256 = if (file == null) null else requireNotNull(o.text("sha256", 64)?.takeIf(HASH::matches)),
                fields = fields,
            ).takeIf { file == null || size != null && size <= LIMIT }
        }.getOrNull()
    }

    // The decks, or null for a file this version cannot read. A bad entry goes alone.
    fun parse(text: String): List<CatalogueDeck>? {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val decks = o.opt("decks")
        if (o.opt("format") != 1 || decks !is JSONArray) return null
        return (0 until decks.length()).mapNotNull { i -> (decks.opt(i) as? JSONObject)?.let(::deck) }.distinctBy { it.id }
    }

    // The deck of the catalogue an import is of: by the id kept with its job, or by the address it
    // came from when it has none. Two decks may share the address of a page.
    fun known(decks: List<CatalogueDeck>, address: String?, id: String? = null) =
        decks.firstOrNull { if (id != null) it.id == id else it.source == address }

    // The link to begin with when an imported deck may be offered for the catalogue, "" for one
    // taken from a file. Null for a deck of the catalogue and for a list made in the app, which has
    // no origin.
    fun own(decks: List<CatalogueDeck>, origin: String?): String? {
        if (origin.isNullOrEmpty() || known(decks, origin) != null) return null
        return link(origin)?.toString().orEmpty()
    }

    // The pairs that have decks with their number: the user's own first, then those of the language
    // they learn, then the rest by their codes.
    fun pairs(decks: List<Pair<String, String>>, learn: String, from: String): List<Pair<Pair<String, String>, Int>> {
        fun rank(p: Pair<String, String>) = if (p.first != learn) 2 else if (p.second != from) 1 else 0
        return decks.groupingBy { it }.eachCount().toList().sortedWith(compareBy({ rank(it.first) }, { it.first.first + "-" + it.first.second }))
    }

    // The fields of a note type the catalogue names, or null for a type without them.
    fun mapping(deck: CatalogueDeck, fields: List<String>): AnkiMapping? {
        val at = deck.fields.orEmpty().mapValues { fields.indexOf(it.value) }.filterValues { it >= 0 }
        return AnkiMapping(at["word"] ?: return null, at["meaning"] ?: return null, at["example"], at["exampleTranslation"], at["note"])
    }

    // Why a deck of the catalogue is gone for everyone, not for this device alone: "404", "410", or
    // "sum" for a file other than the one checked. Null for any other failure: no answer, a refusal
    // or a fault of the site says nothing of the link.
    fun gone(error: String, status: Int?): String? =
        if (error == "changedDeck") "sum" else status?.takeIf { error == "network" && (it == 404 || it == 410) }?.toString()

    // The answer chosen beforehand when a failed import of the deck is reported.
    fun problemOf(step: String, reason: String?) = if (reason != null) "dead" else if (step == "download") "load" else "parse"

    // The messages to the developer. They are for him, so they stay in Russian in every interface.
    fun flagText(deck: CatalogueDeck, problem: String, comment: String) = message("Каталог колод: проблема с колодой",
        "Колода: " + deck.id + ", " + deck.title, "Что не так: " + PROBLEMS[problem], "Ссылка: " + deck.source, comment = comment)

    fun offerText(link: String, learn: String, from: String, comment: String) =
        message("Каталог колод: предложена колода", "Ссылка: $link", "Языки: $learn → $from", comment = comment)

    private fun message(vararg lines: String, comment: String) =
        lines.joinToString("\n") + comment.trim().let { if (it.isEmpty()) "" else "\n\n" + it }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use {
            val buf = ByteArray(65536)
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    // `kept`: the site gave no list this version can read, and the copy of an earlier visit stands in.
    class Listing(val decks: List<CatalogueDeck>, val kept: Boolean)

    // The copy of an earlier visit, without asking the site.
    fun kept(copy: File): List<CatalogueDeck>? = runCatching { copy.readText() }.getOrNull()?.let(::parse)

    // Null without a list from the site and without a copy.
    fun load(copy: File, get: (String) -> ByteArray?): Listing? {
        val body = get(DictUpdate.SITE + "catalogue.json")
        val decks = body?.let { parse(String(it)) } ?: return kept(copy)?.let { Listing(it, true) }
        runCatching {
            copy.parentFile?.mkdirs()
            val part = File(copy.path + ".part")
            part.writeBytes(body)
            part.renameTo(copy)
        }
        return Listing(decks, false)
    }
}
