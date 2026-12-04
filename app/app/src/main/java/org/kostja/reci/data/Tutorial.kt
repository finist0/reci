package org.kostja.reci.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

// The in-app help: the tour of hidden tricks, the hints at a first meeting and the invitation to
// the tour. The counterpart of ReciCore/Tutorial.swift and web/js/tutorial.js; tests/tutorial.json
// checks all three. The texts are in assets/tutorial.json, shared with the iPhone app and the web.
//
// - A new user gets the hints at once and the invitation once twenty words have been shown or
//   on the next day; "Later" brings it back once, three days on.
// - A user with progress, after an update or after loading a file on a new device, knows the app:
//   only the hints of new things (those with "since") and one invitation, at once.
// - Whether the user knows the app is decided once, by the words shown: a new user who has
//   learned many words since keeps the hints.
// - At most one hint a day, ten cards at least between two, none with the news of an update,
//   a crash report or another window, and none twice once closed or shown twice.
// - The state stays on this device: it is not in the progress file, so loading one does not
//   bring the hints back. Without a state nothing is shown.
object Tutorial {
    data class Limits(val hintGap: Int = 10, val seenWords: Int = 20, val inviteLater: Int = 3)

    // A line of the tour, a hint or an item of the help; see visible().
    data class Item(
        val text: String,
        val id: String? = null,
        val reader: String? = null,
        val only: List<String>? = null,
        val target: String? = null,
        val needs: List<String> = emptyList(),
        val since: String? = null,
        // What "Show" opens from the help: "tour:<step>" or "screen:<name>".
        val show: String? = null,
    )

    data class Step(val id: String, val title: String, val lines: List<Item>, val needs: List<String>)

    data class Section(val title: String, val items: List<Item>)

    data class Content(
        val limits: Limits = Limits(),
        val hints: List<Item> = emptyList(),
        val tour: List<Step> = emptyList(),
        val help: List<Section> = emptyList(),
    )

    private fun strings(o: JSONObject, k: String): List<String>? = when (val v = o.opt(k)) {
        is JSONArray -> List(v.length()) { v.getString(it) }
        is String -> listOf(v)
        else -> null
    }

    private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null

    private fun item(o: JSONObject) = Item(
        text = o.optString("text"),
        id = o.str("id"),
        reader = o.str("reader"),
        only = strings(o, "only"),
        target = o.str("target"),
        needs = strings(o, "needs") ?: emptyList(),
        since = o.str("since"),
        show = o.str("show"),
    )

    private fun <T> list(a: JSONArray?, f: (JSONObject) -> T): List<T> =
        if (a == null) emptyList() else List(a.length()) { f(a.getJSONObject(it)) }

    fun parse(json: String): Content {
        val o = JSONObject(json)
        val l = o.optJSONObject("limits") ?: JSONObject()
        val d = Limits()
        return Content(
            limits = Limits(l.optInt("hintGap", d.hintGap), l.optInt("seenWords", d.seenWords), l.optInt("inviteLater", d.inviteLater)),
            hints = list(o.optJSONArray("hints"), ::item),
            tour = list(o.optJSONArray("tour")) { s ->
                Step(s.optString("id"), s.optString("title"), list(s.optJSONArray("lines"), ::item), strings(s, "needs") ?: emptyList())
            },
            help = list(o.optJSONArray("help")) { s -> Section(s.optString("title"), list(s.optJSONArray("items"), ::item)) },
        )
    }

    data class State(
        val start: Int,
        // Whether the user knew the app when the state began; null until the progress is looked at.
        val exp: Boolean?,
        val left: Int,
        val at: Int,
        val done: List<String>,
        val shown: Map<String, Int>,
        val hday: Int,
        val hcard: Int,
    ) {
        fun toJson(): String = JSONObject().apply {
            put("start", start)
            put("exp", exp ?: JSONObject.NULL)
            put("left", left)
            put("at", at)
            put("done", JSONArray(done))
            put("shown", JSONObject(shown))
            put("hday", hday)
            put("hcard", hcard)
        }.toString()

        companion object {
            fun fromJson(s: String): State? = runCatching {
                val o = JSONObject(s)
                val shown = o.getJSONObject("shown")
                State(
                    o.getInt("start"),
                    if (o.isNull("exp")) null else o.getBoolean("exp"),
                    o.getInt("left"),
                    o.getInt("at"),
                    o.getJSONArray("done").let { a -> List(a.length()) { a.getString(it) } },
                    shown.keys().asSequence().associateWith { shown.getInt(it) },
                    o.getInt("hday"),
                    o.getInt("hcard"),
                )
            }.getOrNull()
        }
    }

    // The local day number: the day changes at midnight where the user is.
    fun today(now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): Int =
        Math.floorDiv(now + zone.getOffset(now), 24 * 60 * 60 * 1000L).toInt()

    fun begin(day: Int) = State(day, null, 2, day, emptyList(), emptyMap(), -1, -1)

    // The user knows the app: the hints of old things are spent and one invitation is left.
    private fun knows(s: State, c: Content) = s.copy(
        exp = true,
        done = (s.done + c.hints.filter { it.since == null }.mapNotNull { it.id }).distinct(),
        left = minOf(s.left, 1),
    )

    // The first look at the progress after the state was begun decides whether the user knows the app.
    fun settle(s: State?, seen: Int, c: Content): State? = when {
        s == null || s.exp != null -> s
        seen >= c.limits.seenWords -> knows(s, c)
        else -> s.copy(exp = false)
    }

    // A progress file was loaded: one with progress makes a user who knows the app.
    fun imported(s: State?, seen: Int, c: Content): State? =
        if (s == null || s.exp == true || seen < c.limits.seenWords) s else knows(s, c)

    fun invite(s: State?, day: Int, seen: Int, news: Boolean, busy: Boolean, c: Content): Boolean {
        if (s == null || s.left <= 0 || day < s.at || news || busy) return false
        return s.exp == true || seen >= c.limits.seenWords || day > s.start
    }

    fun later(s: State?, day: Int, c: Content) = s?.copy(left = s.left - 1, at = day + c.limits.inviteLater)

    fun toured(s: State?) = s?.copy(left = 0)

    // Whether the hint `id` comes up now, and the state after it. The caller asks once per meeting.
    fun hint(s: State?, id: String, day: Int, card: Int, news: Boolean, busy: Boolean, c: Content): Pair<Boolean, State?> {
        if (s == null || id in s.done || news || busy || s.hday == day) return false to s
        if (s.hcard >= 0 && card >= s.hcard && card - s.hcard < c.limits.hintGap) return false to s
        val n = (s.shown[id] ?: 0) + 1
        return true to s.copy(shown = s.shown + (id to n), done = if (n >= 2) s.done + id else s.done, hday = day, hcard = card)
    }

    fun closed(s: State?, id: String) = if (s == null || id in s.done) s else s.copy(done = s.done + id)

    fun resetHints(s: State?) = s?.copy(done = emptyList(), shown = emptyMap(), hday = -1, hcard = -1)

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

    // Once the progress is in: whether the user knows the app is decided by the words shown.
    fun settle() {
        val s = Prefs.tutorial ?: return
        if (s.exp == null) Prefs.tutorial = settle(s, Repo.seenWords(), content)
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

    // The news of an update or a crash report came up while the app is in front: no hint and no
    // invitation until it comes to the front again with them closed, as with Intro.
    private var held = false

    private fun news(): Boolean {
        held = held || WhatsNew.told || Crash.pending != null
        return held
    }

    // The app comes to the front: news shown at this start hold the hints.
    fun started() {
        news()
    }

    fun leftScreen() {
        held = WhatsNew.told || Crash.pending != null
    }

    // The hint the card on screen meets first, if any: an article, a check of a learned word, a
    // link to another card.
    fun meets(w: Word): String? = when {
        Repo.isArticle(w) -> "article"
        Prefs.useMarks && Repo.isDue(Repo.shownProgress(w)) -> "check"
        Repo.linksOut(w) -> "links"
        else -> null
    }

    // Whether the hint comes up at this meeting. `busy`: another hint or window is on screen.
    fun ask(id: String, busy: Boolean): Boolean {
        val s = Prefs.tutorial ?: return false
        // Asked before the progress has decided whether the user knows the app, or of a hint on
        // what this deck or these settings lack, hint() would spend the day's hint on nothing.
        if (s.exp == null || hintText(id, context(reader = false)) == null) return false
        val (show, after) = hint(s, id, today(), Prefs.cardCount, news(), busy || Intro.showing.value != Intro.Show.NONE, content)
        if (after != s) Prefs.tutorial = after
        return show
    }

    // The text of the hint `id` here, or null where it does not apply; see visible().
    fun hintText(id: String, ctx: Context): String? = content.hints.firstOrNull { it.id == id }?.let { visible(it, ctx) }

    fun close(id: String) {
        Prefs.tutorial = closed(Prefs.tutorial, id)
    }

    // A progress file was loaded in place of the progress.
    fun imported() {
        val s = Prefs.tutorial ?: return
        val after = imported(s, Repo.seenWords(), content)
        if (after != s) Prefs.tutorial = after
    }
}
