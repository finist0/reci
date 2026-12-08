package org.kostja.reci.data

import org.json.JSONArray
import org.json.JSONObject

// The help, Settings → How to use: questions with their answers, the tricks that are easy to
// miss, in sections, from the "help" part of assets/tutorial.json, shared with the iPhone app and
// the web. Its tour, hints and invitation are those of 2.8, which the iPhone app and the web still
// show; this app has the tours of assets/tours.json instead (Tours).
object Tutorial {
    // A line of an answer, or what a card or a link needs to be shown; see visible().
    data class Item(
        val text: String,
        val reader: String? = null,
        val only: List<String>? = null,
        val target: String? = null,
        val needs: List<String> = emptyList(),
    )

    // A question and the lines of its answer. `filter`: where the question applies at all.
    data class Card(val title: String, val filter: Item, val lines: List<Item>)

    // `show`: the tour the link «Показать на экране ›» of the section starts, as an item whose
    // text is the id of the tour, so that its platforms and needs filter it as a line.
    data class Section(val title: String, val cards: List<Card>, val show: Item? = null)

    data class Content(val help: List<Section> = emptyList())

    private fun strings(o: JSONObject, k: String): List<String>? = when (val v = o.opt(k)) {
        is JSONArray -> List(v.length()) { v.getString(it) }
        is String -> listOf(v)
        else -> null
    }

    private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null

    private fun item(o: JSONObject, text: String = o.optString("text")) = Item(
        text = text,
        reader = o.str("reader"),
        only = strings(o, "only"),
        target = o.str("target"),
        needs = strings(o, "needs") ?: emptyList(),
    )

    private fun <T> list(a: JSONArray?, f: (JSONObject) -> T): List<T> =
        if (a == null) emptyList() else List(a.length()) { f(a.getJSONObject(it)) }

    private fun card(o: JSONObject) = Card(o.optString("title"), item(o, o.optString("title")), list(o.optJSONArray("lines")) { item(it) })

    private fun section(s: JSONObject) = Section(
        s.optString("title"),
        list(s.optJSONArray("cards"), ::card),
        s.optJSONObject("show")?.let { item(it, it.optString("tour")) },
    )

    fun parse(json: String): Content {
        val o = JSONObject(json)
        return Content(help = list(o.optJSONArray("help"), ::section))
    }

    // Where a line is read: the platform, the language learned, what the deck and the settings
    // have ("reference", "forms", "marks", "review", "lock"...) and whether a screen reader runs.
    data class Context(val platform: String = "android", val target: String, val has: Set<String> = emptySet(), val reader: Boolean = false)

    // The text of a line, or null where it does not apply: another platform (`only`), another
    // language learned (`target`), a deck or setting without what it speaks of (`needs`). With a
    // screen reader a line about a hold says where the action is instead (`reader`).
    fun visible(item: Item, ctx: Context): String? = when {
        item.only != null && ctx.platform !in item.only -> null
        item.target != null && item.target != ctx.target -> null
        !ctx.has.containsAll(item.needs) -> null
        ctx.reader && item.reader != null -> item.reader
        else -> item.text
    }

    // A section as the help shows it here: the tour its link starts, if any, and the cards
    // with the lines that apply.
    data class Shown(val title: String, val show: String?, val cards: List<ShownCard>)

    data class ShownCard(val title: String, val lines: List<String>)

    // What the help shows here: a card whose question or every line of whose answer does not
    // apply goes, and so does a section with no card left.
    fun page(help: List<Section>, ctx: Context): List<Shown> = help.mapNotNull { s ->
        val cards = s.cards.mapNotNull { c ->
            val lines = if (visible(c.filter, ctx) == null) emptyList() else c.lines.mapNotNull { visible(it, ctx) }
            if (lines.isEmpty()) null else ShownCard(c.title, lines)
        }
        if (cards.isEmpty()) null else Shown(s.title, s.show?.let { visible(it, ctx) }, cards)
    }

    // --- In the app ---

    var content = Content()
        private set

    fun init(ctx: android.content.Context) {
        content = parse(ctx.assets.open("tutorial.json").bufferedReader().use { it.readText() })
    }

    // Where the app is: this deck, these settings, TalkBack on or off.
    fun context(reader: Boolean) = Context(
        platform = "android",
        target = Decks.current.target,
        has = buildSet {
            if (Grammar.available()) add("reference")
            if (Lemmas.otherDeck(Decks.current, Decks.all) != null) add("otherDeck")
            if (Decks.current.target == "sr") add("forms")
            if (Prefs.useMarks) add("marks")
            if (Prefs.reviewKnown) add("review")
            add("lock")
            if (Repo.words.any { Repo.progress(it).fav }) add("favs")
        },
        reader = reader,
    )
}
