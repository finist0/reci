package org.kostja.reci.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

class ProgressDb(ctx: Context, name: String = "progress.db") : SQLiteOpenHelper(ctx, name, null, 7) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE progress (key TEXT PRIMARY KEY, state INTEGER NOT NULL, " +
                "fav INTEGER NOT NULL, seen INTEGER NOT NULL, last INTEGER NOT NULL, " +
                "due INTEGER NOT NULL DEFAULT 0, step INTEGER NOT NULL DEFAULT 0, " +
                "phase INTEGER NOT NULL DEFAULT 0, streak INTEGER NOT NULL DEFAULT 0, " +
                "show_at INTEGER NOT NULL DEFAULT 0, ivl INTEGER NOT NULL DEFAULT 0, " +
                "ease INTEGER NOT NULL DEFAULT 0, lapses INTEGER NOT NULL DEFAULT 0, favs TEXT, learned_at INTEGER NOT NULL DEFAULT 0)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE progress ADD COLUMN due INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE progress ADD COLUMN step INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE progress ADD COLUMN phase INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE progress ADD COLUMN streak INTEGER NOT NULL DEFAULT 0")
            // Words marked known before the learning stages existed count as learned.
            db.execSQL("UPDATE progress SET phase = 3 WHERE state = 3")
        }
        if (oldVersion < 4) db.execSQL("ALTER TABLE progress ADD COLUMN show_at INTEGER NOT NULL DEFAULT 0")
        // The schedule starts from step and due, which stay as they are (Schedule).
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE progress ADD COLUMN ivl INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE progress ADD COLUMN ease INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE progress ADD COLUMN lapses INTEGER NOT NULL DEFAULT 0")
        }
        // The star of each translation (Progress.favs); null: the star of fav in all of them. A file
        // opened by an older app after this one has the column under that app's version.
        if (oldVersion < 6 && !hasColumn(db, "favs")) db.execSQL("ALTER TABLE progress ADD COLUMN favs TEXT")
        if (oldVersion < 7 && !hasColumn(db, "learned_at")) db.execSQL("ALTER TABLE progress ADD COLUMN learned_at INTEGER NOT NULL DEFAULT 0")
    }

    private fun hasColumn(db: SQLiteDatabase, name: String) = db.rawQuery("PRAGMA table_info(progress)", null).use { c ->
        var found = false
        while (!found && c.moveToNext()) found = c.getString(1) == name
        found
    }

    // The database of a later version, after that app was replaced by this one (adb install -d):
    // this version reads and writes its columns by name, and the columns added later have
    // defaults, so it works on as it is. That holds while later versions only add columns, whose
    // default means "unknown" (rows written here get it), and add each only when it is missing.
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun loadAll(): Map<String, Progress> {
        val out = HashMap<String, Progress>()
        visitRows { key,p -> out[key] = p }
        return out
    }

    internal fun visitRows(visit: (String,Progress) -> Unit) {
        readableDatabase.rawQuery("SELECT key, state, fav, seen, last, due, step, phase, streak, show_at, ivl, ease, lapses, favs, learned_at FROM progress", null).use { c ->
            while (c.moveToNext()) {
                visit(c.getString(0),Progress(
                    state = State.entries.getOrElse(c.getInt(1)) { State.NEW },
                    fav = c.getInt(2) != 0,
                    seen = c.getInt(3),
                    last = c.getLong(4),
                    due = c.getLong(5),
                    step = c.getInt(6),
                    phase = c.getInt(7),
                    streak = c.getInt(8),
                    showAt = c.getLong(9),
                    ivl = c.getInt(10),
                    ease = c.getInt(11),
                    lapses = c.getInt(12),
                    favs = if (c.isNull(13)) emptyMap() else Backup.decodeFavs(JSONObject(c.getString(13))),
                    learnedAt = c.getLong(14),
                ))
            }
        }
    }

    fun put(key: String, p: Progress) {
        writableDatabase.insertWithOnConflict("progress", null, values(key, p), SQLiteDatabase.CONFLICT_REPLACE)
    }

    // Puts and deletes at once, so that a move of merged progress is never done by half.
    fun move(put: Map<String, Progress>, drop: Set<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((key, p) in put) db.insertWithOnConflict("progress", null, values(key, p), SQLiteDatabase.CONFLICT_REPLACE)
            for (key in drop) db.delete("progress", "key = ?", arrayOf(key))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun replaceAll(all: Map<String, Progress>, strict: Boolean = false) =
        replaceRows(strict) { write -> all.forEach { (key,p) -> write(key,p) } }

    internal fun replaceRows(strict: Boolean, rows: ((String,Progress) -> Unit) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("progress", null, null)
            rows { key,p ->
                if (strict) db.insertOrThrow("progress",null,values(key,p))
                else db.insert("progress",null,values(key,p))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun values(key: String, p: Progress) =
        ContentValues().apply {
            put("key", key)
            put("state", p.state.ordinal)
            put("fav", if (p.fav) 1 else 0)
            put("seen", p.seen)
            put("last", p.last)
            put("due", p.due)
            put("step", p.step)
            put("phase", p.phase)
            put("streak", p.streak)
            put("show_at", p.showAt)
            put("ivl", p.ivl)
            put("ease", p.ease)
            put("lapses", p.lapses)
            put("learned_at", p.learnedAt)
            if (p.favs.isEmpty()) putNull("favs") else put("favs", Backup.encodeFavs(p.favs).toString())
        }

    fun clear() {
        writableDatabase.delete("progress", null, null)
    }

    companion object {
        // Whether there is progress in any language. Only read, past the helper: the first start
        // may be making the database of its deck at this moment, and a file without its table yet
        // or held by that has no progress.
        fun anyStored(ctx: Context) = files(ctx).any { name ->
            try {
                query(ctx, name, "SELECT 1 FROM progress LIMIT 1") { it.moveToFirst() }
            } catch (_: SQLiteException) {
                false
            }
        }

        // Whether a record of another language than that of the file learned is such, by the fields
        // that StudyDays.begun asks. A file that cannot be read counts as one with such a record.
        internal fun studied(ctx: Context, learned: String, begun: (Progress) -> Boolean) = files(ctx).filter { it != learned }.any { name ->
            try {
                query(ctx, name, "SELECT state, seen, last, phase FROM progress") { c ->
                    generateSequence {
                        if (!c.moveToNext()) null
                        else Progress(State.entries.getOrElse(c.getInt(0)) { State.NEW }, seen = c.getInt(1), last = c.getLong(2), phase = c.getInt(3))
                    }.any(begun)
                }
            } catch (_: SQLiteException) {
                true
            }
        }

        private fun files(ctx: Context) = ctx.databaseList().filter { it.startsWith("progress") && it.endsWith(".db") }

        private fun <T> query(ctx: Context, name: String, sql: String, read: (Cursor) -> T): T =
            SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery(sql, null).use(read)
            }
    }
}
