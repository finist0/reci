package org.kostja.reci.data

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

    internal fun decode(p: JSONObject) = Progress(
        state = State.entries.getOrElse(p.optInt("state")) { State.NEW },
        fav = p.optBoolean("fav"),
        seen = p.optInt("seen"),
        last = p.optLong("last"),
        due = p.optLong("due"),
        step = p.optInt("step"),
        phase = p.optInt("phase"),
        streak = p.optInt("streak"),
        showAt = p.optInt("showAt"),
        // The schedule reads 0 as unknown; a value below it is not one.
        ivl = p.optInt("ivl").coerceAtLeast(0),
        ease = p.optInt("ease").coerceAtLeast(0),
        lapses = p.optInt("lapses").coerceAtLeast(0),
    )

    internal fun projection(ctx: android.content.Context, tag: String): JSONObject {
        val deck = scopeDeck(tag)
        val filename = if (deck.store == Decks.FIRST) "progress.db" else "progress-${deck.store}.db"
        val records = JSONObject()
        if (ctx.getDatabasePath(filename).exists()) {
            val db = ProgressDb(ctx,filename)
            try { for ((key,p) in db.loadAll()) records.put(key,encode(p)) } finally { db.close() }
        }
        return JSONObject().put("app","reci").put("format",1).put("exported",Instant.now().toString())
            .put("prefs",Prefs.scopeJson(deck)).put("progress",records)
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
        o.optJSONObject("prefs")?.let { Prefs.importJson(it) }
        Repo.replaceProgress(all)
        return all.size
    }
}
