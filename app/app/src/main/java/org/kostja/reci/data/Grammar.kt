package org.kostja.reci.data

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject

data class GrammarBlock(
    val type: String,
    val text: String,
    val items: List<String>,
    val head: List<String>,
    val rows: List<List<String>>,
    // An example, keyed by language code as the examples of the cards are: the deck picks the
    // fields of its two languages.
    val sr: String,
    val ru: String,
    val en: String = "",
) {
    fun field(lang: String) = when (lang) {
        "sr" -> sr
        "ru" -> ru
        "en" -> en
        else -> ""
    }
}

data class GrammarTopic(
    val id: String,
    val group: String,
    val title: String,
    val blocks: List<GrammarBlock>,
)

// A piece of a text of the reference: p in the deck's own language, t in the language learned
// ({...}), e an ending of it ({stem|ending}); bold inside **...**.
data class GrammarSegment(val kind: Char, val text: String, val bold: Boolean = false)

// The topics a word card links to: inline on its grammar line, links under it, formsLinks under
// its table of forms.
data class GrammarLinks(val inline: String?, val links: List<String>, val formsLinks: List<String>)

object Grammar {
    // The topic on the stress marks shows its marks whatever the accent setting.
    const val STRESS = "stress"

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

    // Whether the reference of the deck is parsed, or the deck has none. An empty one counts: a
    // kept patch whose file no longer reads brings the tab but no topics.
    fun settled(): Boolean {
        version.intValue
        return loaded != null || !available()
    }

    // Whether the deck has a reference: one built in, or one a patch of that deck brought. Known
    // before the reference is parsed, so that the index does not open on another tab and jump.
    fun available(d: Deck = Decks.current): Boolean {
        version.intValue
        return d.grammar.isNotEmpty() || DictUpdate.bringsGrammar(d)
    }

    // A topic the reference of this deck does not have: a route saved in another deck, or one
    // the lock card sent before a patch took the topic away. Not while the reference is parsed.
    fun lacks(id: String): Boolean {
        version.intValue
        val list = loaded ?: return !available()
        return list.none { it.id == id }
    }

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
        // The reference of a patch replaces the built-in one, and switches one on in a deck
        // released without it.
        val d = Decks.current
        val list = DictUpdate.stored(d)?.grammar ?: parseAll(null, d)
        // A patched reference swapped in during the parse is newer than this one.
        synchronized(this) {
            loaded?.let { return it }
            loaded = list
        }
        version.intValue++
        return list
    }

    // No fallback to another deck's file: a Russian reference must never show the Serbian one.
    private fun builtInText(d: Deck) =
        if (d.grammar.isEmpty()) "[]" else ctx.assets.open(d.grammar).bufferedReader().use { it.readText() }

    // The reference of a patch, or the built-in one of the deck when the patch keeps it.
    fun parseAll(text: String?, d: Deck = Decks.current): List<GrammarTopic> {
        val arr = JSONArray(text ?: builtInText(d))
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
            blocks = List(blocks.length()) { parseBlock(blocks.getJSONObject(it)) },
        )
    }

    fun parseBlock(b: JSONObject): GrammarBlock {
        val rows = b.optJSONArray("rows")
        return GrammarBlock(
            type = b.getString("type"),
            text = b.optString("text"),
            items = strings(b.optJSONArray("items")),
            head = strings(b.optJSONArray("head")),
            rows = if (rows == null) emptyList() else List(rows.length()) { r -> strings(rows.getJSONArray(r)) },
            sr = b.optString("sr"),
            ru = b.optString("ru"),
            en = b.optString("en"),
        )
    }

    // The text: the same rules on every platform (tests/grammar-text.json).

    // The language learned: the stress marks as the setting wants them, then the script.
    private fun learned(x: String, target: String, latin: Boolean, accentMode: Int, keep: Boolean): String {
        val marked = if (keep) x else Accents.show(x, accentMode)
        return if (latin && target == "sr") Translit.toLatin(marked) else marked
    }

    // The deck's own language: Latin only where it is Serbian. Serbian quoted in an English text
    // stays as written: the Cyrillic column of the alphabet table must stay Cyrillic.
    private fun own(x: String, native: String, latin: Boolean) =
        if (latin && native == "sr") Translit.toLatin(x) else x

    fun segments(text: String, target: String, native: String, latin: Boolean, accentMode: Int, keep: Boolean): List<GrammarSegment> {
        val out = ArrayList<GrammarSegment>()
        var bold = false
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("**", i) -> {
                    bold = !bold
                    i += 2
                }
                text[i] == '{' -> {
                    val end = text.indexOf('}', i + 1).takeIf { it >= 0 } ?: text.length
                    val inner = text.substring(i + 1, end)
                    val stem = inner.substringBefore('|')
                    val ending = if ('|' in inner) inner.substringAfter('|') else ""
                    if (stem.isNotEmpty()) out += GrammarSegment('t', learned(stem, target, latin, accentMode, keep), bold)
                    if (ending.isNotEmpty()) out += GrammarSegment('e', learned(ending, target, latin, accentMode, keep), bold)
                    i = end + 1
                }
                else -> {
                    val next = listOf(text.indexOf("**", i), text.indexOf('{', i)).filter { it >= 0 }.minOrNull() ?: text.length
                    out += GrammarSegment('p', own(text.substring(i, next), native, latin), bold)
                    i = next
                }
            }
        }
        return out
    }

    // A title or a group as plain text: the index, the header, the chips of the cards.
    fun title(text: String, target: String, native: String, latin: Boolean, accentMode: Int, keep: Boolean) =
        segments(text, target, native, latin, accentMode, keep).joinToString("") { it.text }

    // The two lines of an example: the language learned, its [word] kept for the highlight, and
    // the deck's own language. A field of another deck is never shown.
    fun exLines(b: GrammarBlock, target: String, native: String, latin: Boolean, accentMode: Int, keep: Boolean): Pair<String, String> =
        learned(b.field(target), target, latin, accentMode, keep) to own(b.field(native), native, latin)

    // What is read out: the example in the language learned as written, in the voice of that
    // language, so never in Latin letters and without the marks.
    fun say(b: GrammarBlock, target: String) = Accents.strip(b.field(target).replace("[", "").replace("]", ""))

    // The text of the reference as the current deck and settings show it.
    fun shown(text: String, keep: Boolean = false): List<GrammarSegment> {
        val d = Decks.current
        return segments(text, d.target, d.native, Prefs.latinFirst, Prefs.accentMode, keep)
    }

    // A title follows the stress setting even in the topic on stress, as on the other platforms.
    fun shownTitle(text: String): String {
        val d = Decks.current
        return title(text, d.target, d.native, Prefs.latinFirst, Prefs.accentMode, false)
    }

    fun shownTitle(t: GrammarTopic) = shownTitle(t.title)

    fun shownEx(b: GrammarBlock, keep: Boolean): Pair<String, String> {
        val d = Decks.current
        return exLines(b, d.target, d.native, Prefs.latinFirst, Prefs.accentMode, keep)
    }

    // The links: the same rules on every platform (tests/grammar-links.json).

    // The gender of a noun by its grammar label in any deck: «м. р.» as well as «m.». A noun
    // used in the plural only goes with none of them, whatever its gender.
    fun gender(gram: String): String {
        val g = gram.trim()
        if (g.endsWith("мн.") || g.endsWith("pl.")) return "pl"
        // The letters up to the first other sign: "свр." is an aspect, not "с." for neuter.
        return when (g.takeWhile { it.isLetter() }) {
            "м", "m" -> "m"
            "ж", "f" -> "f"
            "ср", "с", "n" -> "n"
            else -> ""
        }
    }

    private val MOTION = setOf(
        "идти", "ходить", "ехать", "ездить", "нести", "носить", "вести", "водить",
        "везти", "возить", "бежать", "бегать", "лететь", "летать", "плыть", "плавать",
    )

    private fun nounTopic(target: String, w: Word): String = when (target) {
        "sr" -> when (gender(w.gram)) {
            "m" -> "noun-m"
            "n" -> "noun-n"
            "f" -> if (w.cyr.endsWith("а")) "noun-f-a" else "noun-f-cons"
            else -> "cases"
        }
        else -> when (gender(w.gram)) {
            "m", "n" -> "noun-m-n"
            "f" -> "noun-f"
            else -> "cases"
        }
    }

    // By the language learned: the topics of a Serbian reference are not those of a Russian
    // one, and a language without rules links nothing. Only the topics `has` knows are kept. A noun,
    // an adjective, a pronoun, бити or быть with a table of forms (hasTable) links the topics of its
    // forms from the table, not the card.
    fun linksOf(target: String, w: Word, hasTable: Boolean, has: (String) -> Boolean): GrammarLinks {
        if (target != "sr" && target != "ru") return GrammarLinks(null, emptyList(), emptyList())
        val sr = target == "sr"
        // The aspect of a verb is a word away from "сов." and "несов.", and the card is a line
        // shorter without a row of links for it.
        val be = if (sr) "бити" else "быть"
        val inline = "aspect".takeIf { w.pos == "verb" && w.key != be }
        val links = when (w.pos) {
            // A noun with a table of forms links them from there.
            "noun" -> if (hasTable) emptyList() else listOf(nounTopic(target, w), if (sr) "prepositions" else "gen-plural")
            "verb" -> when {
                // бити and быть with a table of forms link their topics from there.
                w.key == be -> if (hasTable) emptyList() else if (sr) listOf("biti", "perfect") else listOf("byt", "past")
                sr -> emptyList()
                w.key in MOTION -> listOf("motion")
                w.cyr.endsWith("ся") || w.cyr.endsWith("сь") -> listOf("reflexive")
                else -> emptyList()
            }
            "prep" -> listOf("prepositions", "cases")
            "pron" -> if (hasTable) emptyList() else listOf("pronouns", if (sr) "clitics" else "possessive")
            "adj" -> if (hasTable) emptyList() else listOf("adjectives", "comparison")
            "num" -> listOf("numbers")
            "part", "conj" -> when {
                sr -> listOf("clitics", "questions")
                w.key == "не" || w.key == "ни" -> listOf("negation")
                w.key == "ли" -> listOf("questions")
                else -> emptyList()
            }
            else -> emptyList()
        }
        val forms = listOf(nounTopic(target, w), "cases", "prepositions").distinct()
        return GrammarLinks(inline?.takeIf(has), links.filter(has), forms.filter(has))
    }

    private fun has(id: String) = topic(id) != null

    // The topic shown on the grammar line itself, next to the part of speech.
    fun inlineLinkFor(w: Word): String? = linksOf(Decks.current.target, w, false, ::has).inline

    // The topics under the table of forms of a noun: its declension, the cases and the prepositions.
    fun formsLinksFor(w: Word): List<String> = linksOf(Decks.current.target, w, true, ::has).formsLinks

    // The topics under a stored table (a pronoun, a numeral, a Russian word): those its card would link without one.
    fun storedLinksFor(w: Word): List<String> = linksOf(Decks.current.target, w, false, ::has).links

    // Topics worth opening from a word card, most specific first. A noun, an adjective or бити with
    // a table of forms links them from there.
    fun linksFor(w: Word): List<String> = linksOf(Decks.current.target, w, Forms.hasTable(w), ::has).links
}
