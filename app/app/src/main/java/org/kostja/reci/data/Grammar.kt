package org.kostja.reci.data

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException

data class GrammarBlock(
    val type: String,
    val text: String,
    val items: List<String>,
    val head: List<String>,
    val rows: List<List<String>>,
    val sr: String,
    val ru: String,
)

data class GrammarTopic(
    val id: String,
    val group: String,
    val title: String,
    val blocks: List<GrammarBlock>,
    // Serbian words the topic is about; comparison topics are linked from their cards.
    val words: List<String> = emptyList(),
)

object Grammar {
    private lateinit var ctx: Context

    @Volatile
    private var loaded: List<GrammarTopic>? = null

    // Bumped once the reference is parsed so that cards pick up their links.
    val version = mutableIntStateOf(0)

    fun init(c: Context) {
        ctx = c.applicationContext
    }

    // Empty until loaded; never blocks the caller.
    val topics: List<GrammarTopic>
        get() {
            version.intValue
            return loaded ?: emptyList()
        }

    fun topic(id: String) = topics.firstOrNull { it.id == id }

    fun preload() {
        load()
    }

    // Another deck brings its own reference, or none.
    fun reset() {
        synchronized(this) { loaded = null }
        version.intValue++
    }

    private fun load(): List<GrammarTopic> {
        loaded?.let { return it }
        val list = when {
            Decks.current.grammar.isEmpty() -> emptyList()
            Decks.current.isFirst -> DictUpdate.stored()?.grammar ?: parseAll(null)
            else -> parseAll(null)
        }
        // A patched reference swapped in during the parse is newer than this one.
        synchronized(this) {
            loaded?.let { return it }
            loaded = list
        }
        version.intValue++
        return list
    }

    private fun builtInText() = try {
        ctx.assets.open(Decks.current.grammar.ifEmpty { "grammar.json" }).bufferedReader().use { it.readText() }
    } catch (_: FileNotFoundException) {
        "[]"
    }

    // The reference of a patch, or the built-in one when the patch keeps it.
    fun parseAll(text: String?): List<GrammarTopic> {
        val arr = JSONArray(text ?: builtInText())
        return List(arr.length()) { parse(arr.getJSONObject(it)) }
    }

    // Puts a patched reference in place; called on the main thread.
    fun swap(list: List<GrammarTopic>) {
        synchronized(this) { loaded = list }
        version.intValue++
    }

    private fun strings(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) { a.getString(it) }

    private fun parse(o: JSONObject): GrammarTopic {
        val blocks = o.getJSONArray("blocks")
        return GrammarTopic(
            id = o.getString("id"),
            group = o.optString("group"),
            title = o.getString("title"),
            words = strings(o.optJSONArray("words")),
            blocks = List(blocks.length()) {
                val b = blocks.getJSONObject(it)
                val rows = b.optJSONArray("rows")
                GrammarBlock(
                    type = b.getString("type"),
                    text = b.optString("text"),
                    items = strings(b.optJSONArray("items")),
                    head = strings(b.optJSONArray("head")),
                    rows = if (rows == null) emptyList() else List(rows.length()) { r -> strings(rows.getJSONArray(r)) },
                    sr = b.optString("sr"),
                    ru = b.optString("ru"),
                )
            },
        )
    }

    // The topic shown on the grammar line itself, next to the part of speech: the aspect of a verb
    // is a word away from "сов." and "несов.", and the card is a line shorter without a row of
    // links for it.
    fun inlineLinkFor(w: Word): String? = if (w.pos == "verb" && w.key != "бити") "aspect".takeIf { topic(it) != null } else null

    private fun nounTopic(w: Word) = when {
        w.gram.startsWith("м") -> "noun-m"
        w.gram.startsWith("ср") -> "noun-n"
        w.gram.startsWith("ж") && w.cyr.endsWith("а") -> "noun-f-a"
        w.gram.startsWith("ж") -> "noun-f-cons"
        else -> "cases"
    }

    // The topics under the table of forms of a noun: its declension, the cases and the prepositions.
    fun formsLinksFor(w: Word): List<String> = listOf(nounTopic(w), "cases", "prepositions").distinct().filter { topic(it) != null }

    // Topics worth opening from a word card, most specific first. A noun with a table of forms links
    // them from there.
    fun linksFor(w: Word): List<String> = when (w.pos) {
        "noun" -> if (Forms.of(w) == null) listOf(nounTopic(w), "prepositions") else emptyList()
        "verb" -> if (w.key == "бити") listOf("biti", "perfect") else emptyList()
        "prep" -> listOf("prepositions", "cases")
        "pron" -> listOf("pronouns", "clitics")
        "adj" -> listOf("adjectives", "comparison")
        "num" -> listOf("numbers")
        "part", "conj" -> listOf("clitics", "questions")
        else -> emptyList()
    }.filter { topic(it) != null }
}
