package org.kostja.reci.data

import org.json.JSONArray
import org.json.JSONObject

// The help, Settings → How to use: every trick that is easy to miss, in sections, from the "help"
// part of assets/tutorial.json, shared with the iPhone app and the web. Its tour, hints and
// invitation are those of 2.8, which the iPhone app and the web still show; this app has the
// tours of assets/tours.json instead (Tours).
object Tutorial {
    // An item of the help; see visible().
    data class Item(
        val text: String,
        val reader: String? = null,
        val only: List<String>? = null,
        val target: String? = null,
        val needs: List<String> = emptyList(),
        // What "Show" opens: "screen:<name>"; the "tour:<step>" of 2.8 opens nothing here.
        val show: String? = null,
    )

    data class Section(val title: String, val items: List<Item>)

    data class Content(val help: List<Section> = emptyList())

    private fun strings(o: JSONObject, k: String): List<String>? = when (val v = o.opt(k)) {
        is JSONArray -> List(v.length()) { v.getString(it) }
        is String -> listOf(v)
        else -> null
    }

    private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null

    private fun item(o: JSONObject) = Item(
        text = o.optString("text"),
        reader = o.str("reader"),
        only = strings(o, "only"),
        target = o.str("target"),
        needs = strings(o, "needs") ?: emptyList(),
        show = o.str("show")?.takeIf { it.startsWith("screen:") },
    )

    private fun <T> list(a: JSONArray?, f: (JSONObject) -> T): List<T> =
        if (a == null) emptyList() else List(a.length()) { f(a.getJSONObject(it)) }

    fun parse(json: String): Content {
        val o = JSONObject(json)
        return Content(help = list(o.optJSONArray("help")) { s -> Section(s.optString("title"), list(s.optJSONArray("items"), ::item)) })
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
            if (Decks.current.target == "sr") add("forms")
            if (Prefs.useMarks) add("marks")
            if (Prefs.reviewKnown) add("review")
            add("lock")
        },
        reader = reader,
    )
}
