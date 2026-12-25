package org.kostja.reci.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

// Progress and settings as a file, in the format of the web version.
object Backup {
    internal fun encode(p: Progress) = JSONObject()
        .put("state", p.state.ordinal)
        .put("fav", p.fav)
        .put("seen", p.seen)
        .put("last", p.last)
        .put("due", p.due)
        .put("step", p.step)
        .put("phase", p.phase)
        .put("streak", p.streak)
        .put("showAt", p.showAt)
        // Left out at 0, as the web version stores them.
        .apply { if (p.ivl != 0) put("ivl", p.ivl) }
        .apply { if (p.ease != 0) put("ease", p.ease) }
        .apply { if (p.lapses != 0) put("lapses", p.lapses) }
        .apply { if (p.learnedAt != 0L) put("learnedAt", p.learnedAt) }
        .apply { if (p.favs.isNotEmpty()) put("favs", encodeFavs(p.favs)) }

    internal fun encodeFavs(favs: Map<String, Boolean>) = JSONObject().apply { favs.forEach { (k, v) -> put(k, v) } }
    internal fun decodeFavs(o: JSONObject) = o.keys().asSequence().associateWith { o.getBoolean(it) }

    internal fun decode(p: JSONObject) = Progress(
        state = State.entries.getOrElse(p.optInt("state")) { State.NEW },
        fav = p.optBoolean("fav"),
        seen = p.optInt("seen"),
        last = p.optLong("last"),
        due = p.optLong("due"),
        step = p.optInt("step"),
        phase = p.optInt("phase"),
        streak = p.optInt("streak"),
        showAt = p.optLong("showAt"),
        // The schedule reads 0 as unknown; a value below it is not one.
        ivl = p.optInt("ivl").coerceAtLeast(0),
        ease = p.optInt("ease").coerceAtLeast(0),
        lapses = p.optInt("lapses").coerceAtLeast(0),
        learnedAt = p.optLong("learnedAt").coerceAtLeast(0),
        favs = p.optJSONObject("favs")?.let(::decodeFavs) ?: emptyMap(),
    )

    // Retry positions and the clock use the same origin. A multiple of
    // twenty preserves both the article and the review slots in the copy.
    internal const val FULL_CLOCK_MAX = 281474976710655L
    internal fun clockOffset(clock: Long, maximum: Long = FULL_CLOCK_MAX, positions: Int = 0) =
        if (clock <= maximum - 1000L) 0L else (clock - maxOf(100000L,positions + 1L)) / 20 * 20

    internal fun projectRetry(p: JSONObject, offset: Long, maximum: Long = FULL_CLOCK_MAX, ranks: Map<Long,Long>? = null): JSONObject {
        val at = p.optLong("showAt")
        if (at > 0 && (offset > 0 || at > maximum)) p.put("showAt",(at-offset).coerceIn(ranks?.get(at) ?: 1L,maximum))
        return p
    }

    internal fun projection(ctx: android.content.Context, tag: String, withProgress: Boolean = true, maximum: Long = Int.MAX_VALUE.toLong(), positions: Int = 0): JSONObject {
        val deck = scopeDeck(tag)
        val clock = Prefs.clock(deck)
        val rebasing = clockOffset(clock,maximum) > 0
        val filename = deck.progressFilename
        val records = JSONObject()
        if (withProgress && ctx.getDatabasePath(filename).exists()) {
            val db = ProgressDb(ctx,filename)
            try {
                db.visitRows { key,p ->
                    val row = encode(p)
                    records.put(key,if (rebasing) row else projectRetry(row,0,maximum))
                }
            } finally { db.close() }
        }
        var offset = clockOffset(clock,maximum,positions)
        if (rebasing && withProgress) {
            val ranks = records.keys().asSequence().map { records.getJSONObject(it).optLong("showAt") }
                .filter { it > 0 }.distinct().sorted().mapIndexed { index, at -> at to index + 1L }.toMap()
            offset = clockOffset(clock,maximum,maxOf(positions,ranks.size))
            for (key in records.keys()) projectRetry(records.getJSONObject(key),offset,maximum,ranks)
        }
        return JSONObject().put("app","reci").put("format",1).put("exported",Instant.now().toString())
            .put("prefs",Prefs.scopeJson(deck).apply {
                if (offset > 0 || clock > Int.MAX_VALUE) put("cardCount",clock-offset)
                val seed = opt("shuffleSeed") as? Number
                if (seed != null && seed.toLong() !in -9007199254740991L..9007199254740991L) put("shuffleSeed",seed.toInt())
            }).put("progress",records).also { putStudyDays(it,deck) }
    }

    // The days with an answer, beside the progress: "studyDays": {"sr": [20812]}, "studyDaysFrom": {"sr": 20812}.
    private fun putStudyDays(o: JSONObject, deck: Deck) {
        val journal = Prefs.studyJournal(deck) ?: return
        o.put("studyDays", JSONObject().put(deck.target, JSONArray(journal.days)))
        o.put("studyDaysFrom", JSONObject().put(deck.target, journal.from))
    }

    // Null when the file has none, or has that of another language; throws when it is not a journal.
    internal fun studyDays(o: JSONObject, tag: String): StudyDays.Journal? {
        if (!o.has("studyDays") && !o.has("studyDaysFrom")) return null
        val lists = o.getJSONObject("studyDays")
        val firsts = o.getJSONObject("studyDaysFrom")
        val lang = lists.keys().asSequence().single()
        require(firsts.length() == 1 && firsts.has(lang)) { "not a journal" }
        val list = lists.getJSONArray(lang)
        val days = List(list.length()) { (list.get(it) as Int).toLong() }
        val from = (firsts.get(lang) as Int).toLong()
        require(days.isNotEmpty() && days[0] >= 0 && from >= 0 && days.zipWithNext().all { (a, b) -> a < b }) { "not a journal" }
        return StudyDays.Journal(days, from).takeIf { lang == tag }
    }

    internal fun scopeDeck(tag: String) = Deck(tag,tag,"","","")

    fun export(): String {
        val progress = JSONObject()
        for ((key, p) in Repo.allProgress().toSortedMap()) {
            progress.put(
                key,
                encode(p),
            )
        }
        return JSONObject()
            .put("app", "reci")
            .put("format", 1)
            .put("exported", Instant.now().toString())
            .put("prefs", Prefs.exportJson())
            .put("progress", progress)
            .also { putStudyDays(it, Decks.current) }
            .toString()
    }

    // Replaces the progress and returns the number of words in the file.
    fun import(text: String): Int {
        val o = JSONObject(text)
        require(o.optString("app") == "reci") { "not a progress file" }
        val src = o.getJSONObject("progress")
        val all = HashMap<String, Progress>()
        for (key in src.keys()) {
            val p = src.getJSONObject(key)
            all[key] = decode(p)
        }
        val journal = studyDays(o, Decks.current.target)
        o.optJSONObject("prefs")?.let { Prefs.importJson(it) }
        Prefs.replaceStudyDays(journal)
        Repo.replaceProgress(all)
        return all.size
    }
}
