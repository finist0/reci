package org.kostja.reci.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import java.util.UUID

internal class ImportLibrary(context: Context) : SQLiteOpenHelper(context, "import-library.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = error("unsupportedLibrary")
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE library(revision INTEGER NOT NULL)")
        db.execSQL("INSERT INTO library(revision) VALUES(0)")
        db.execSQL("CREATE TABLE families(id TEXT PRIMARY KEY, name TEXT NOT NULL, learned TEXT NOT NULL, translation TEXT NOT NULL)")
        db.execSQL("CREATE INDEX family_pair ON families(learned,translation)")
        db.execSQL("CREATE TABLE sections(id TEXT PRIMARY KEY, family TEXT NOT NULL REFERENCES families ON DELETE " +
                "CASCADE, source TEXT NOT NULL, name TEXT NOT NULL, UNIQUE(family,source))")
        db.execSQL("CREATE TABLE cards(id TEXT PRIMARY KEY, family TEXT NOT NULL REFERENCES families ON DELETE " +
                "CASCADE, source TEXT NOT NULL, word TEXT NOT NULL, meaning TEXT NOT NULL, example TEXT NOT " +
                "NULL, gloss TEXT NOT NULL, note TEXT NOT NULL, UNIQUE(family,source))")
        db.execSQL("CREATE TABLE memberships(card TEXT NOT NULL REFERENCES cards ON DELETE CASCADE, section TEXT " +
                "NOT NULL REFERENCES sections ON DELETE CASCADE, PRIMARY KEY(card,section))")
        db.execSQL("CREATE INDEX section_cards ON memberships(section,card)")
        db.execSQL("CREATE TABLE progress(card TEXT PRIMARY KEY REFERENCES cards ON DELETE CASCADE, value TEXT NOT NULL)")
        db.execSQL("CREATE TABLE selections(learned TEXT NOT NULL, translation TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(learned,translation))")
    }

    private fun SQLiteDatabase.rows(sql: String, vararg args: String) = rawQuery(sql, arrayOf(*args)).use { c ->
        buildList { while (c.moveToNext()) add(List(c.columnCount) { c.getString(it).orEmpty() }) }
    }
    private fun SQLiteDatabase.run(sql: String, vararg args: String) = execSQL(sql, arrayOf(*args))
    val revision get() = readableDatabase.rows("SELECT revision FROM library").single()[0].toLong()

    private fun change(expected: Long?, block: SQLiteDatabase.() -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            require(expected == null || expected == revision) { "staleRevision" }
            db.block()
            if (expected != null) db.execSQL("UPDATE library SET revision=revision+1")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun canonicalTag(value: String): String {
        val tag = Regex("[A-Za-z]{1,8}(?:-[A-Za-z0-9]{1,8})*")
        require(value.length <= 255 && tag.matches(value)) { "invalidLanguage" }
        var extension = false
        return value.lowercase(java.util.Locale.ROOT).split('-').mapIndexed { i, part ->
            if (part.length == 1) extension = true
            when {
                i == 0 || extension -> part
                part.length == 4 && part.all { it in 'a'..'z' } -> part.replaceFirstChar { it.uppercaseChar() }
                part.length == 2 -> part.uppercase(java.util.Locale.ROOT)
                else -> part
            }
        }.joinToString("-")
    }

    fun commit(name: String, learned: String, translation: String, preview: AnkiPreview,
               family: String = UUID.randomUUID().toString(), expected: Long = revision): String {
        val pair = LanguagePair(canonicalTag(learned), canonicalTag(translation))
        require(preview.cards.size in 1..50000) { "limit" }
        change(expected) {
            run("INSERT OR IGNORE INTO families(id,name,learned,translation) VALUES(?,?,?,?)", family, name, pair.learned, pair.translation)
            require(rows("SELECT learned,translation FROM families WHERE id=?", family).single() == listOf(pair.learned, pair.translation)) { "pairMismatch" }
            val seen = HashMap<String, List<String>>()
            val sections = HashMap<String, String>()
            for (c in preview.cards) {
                val fields = listOf(c.word, c.meaning, c.example.orEmpty(), c.exampleTranslation.orEmpty(), c.note.orEmpty())
                val source = c.guid?.let { "g:"+it } ?: c.noteId?.let { "n:"+it } ?: "t:"+JSONArray(fields).toString()
                val old = seen.put(source, fields)
                require(old == null || old == fields) { "conflictingNotes" }
                val id = rows("SELECT id FROM cards WHERE family=? AND source=?", family, source).firstOrNull()?.first()
                    ?: "I:"+UUID.randomUUID()
                if (old == null) {
                    run("INSERT OR IGNORE INTO cards(id,family,source,word,meaning,example,gloss,note) VALUES(?,?,?,?,?,?,?,?)",
                        id, family, source, *fields.toTypedArray())
                    run("UPDATE cards SET word=?,meaning=?,example=?,gloss=?,note=? WHERE id=?", *fields.toTypedArray(), id)
                    run("DELETE FROM memberships WHERE card=?", id)
                }
                for (s in c.sections) {
                    val section = sections.getOrPut(s.id) {
                        val key = rows("SELECT id FROM sections WHERE family=? AND source=?", family, s.id).firstOrNull()?.first()
                            ?: "S:"+UUID.randomUUID()
                        run("INSERT OR IGNORE INTO sections(id,family,source,name) VALUES(?,?,?,?)", key, family, s.id, s.name)
                        run("UPDATE sections SET name=? WHERE id=?", s.name, key)
                        key
                    }
                    run("INSERT OR IGNORE INTO memberships(card,section) VALUES(?,?)", id, section)
                }
            }
            val totals = rows("SELECT count(*),sum(length(CAST(word||meaning||example||gloss||note AS BLOB))) FROM cards").single()
            require(totals[0].toLong() <= 250000 && totals[1].toLong() <= 256L * 1024 * 1024) { "limit" }
        }
        return family
    }
    fun rename(family: String, name: String, expected: Long) = change(expected) {
        require(rows("SELECT id FROM families WHERE id=?", family).isNotEmpty()) { "missingFamily" }
        run("UPDATE families SET name=? WHERE id=?", name, family)
    }
    fun correct(family: String, learned: String, translation: String, expected: Long) = change(expected) {
        require(rows("SELECT id FROM families WHERE id=?", family).isNotEmpty()) { "missingFamily" }
        run("UPDATE families SET learned=?,translation=? WHERE id=?", canonicalTag(learned), canonicalTag(translation), family)
    }
    fun delete(family: String, expected: Long) = change(expected) { run("DELETE FROM families WHERE id=?", family) }
    fun clearProgress(learned: String) = change(null) {
        run("DELETE FROM progress WHERE card IN (SELECT c.id FROM cards c JOIN families f ON f.id=c.family WHERE f.learned=?)", learned)
    }
    fun update(card: String, before: Progress, after: Progress): Progress? {
        var result: Progress? = null
        change(null) {
            val row = rows("SELECT p.value FROM cards c LEFT JOIN progress p ON p.card=c.id WHERE c.id=?", card).firstOrNull()
            if (row != null) {
                val saved = row[0].takeIf { it.isNotEmpty() }?.let { Backup.decode(org.json.JSONObject(it)) } ?: Progress()
                // A scheduler update owns the review fields; the star has a separate writer.
                val schedule = if (before.copy(fav = after.fav) == after) saved else after
                result = schedule.copy(fav = if (before.fav == after.fav) saved.fav else after.fav)
                run("INSERT OR REPLACE INTO progress(card,value) VALUES(?,?)",card,Backup.encode(requireNotNull(result)).toString())
            }
        }
        return result
    }
    fun initializeSelection(learned: String, translation: String, initial: String): String {
        change(null) { run("INSERT OR IGNORE INTO selections(learned,translation,value) VALUES(?,?,?)", learned, translation, initial) }
        return requireNotNull(selection(learned, translation))
    }
    fun select(learned: String, translation: String, value: String) = change(null) {
        run("INSERT OR REPLACE INTO selections(learned,translation,value) VALUES(?,?,?)", learned, translation, value)
    }
    fun selection(learned: String, translation: String) = readableDatabase.rows(
        "SELECT value FROM selections WHERE learned=? AND translation=?", learned, translation
    ).firstOrNull()?.first()
    fun pairs() = readableDatabase.rows("SELECT DISTINCT learned,translation FROM families ORDER BY learned,translation").map { LanguagePair(it[0],it[1]) }
    fun sections(learned: String, translation: String) = readableDatabase.rows(
        "SELECT s.id,f.name,s.name FROM sections s JOIN families f ON f.id=s.family " +
                "WHERE learned=? AND translation=? ORDER BY f.rowid,s.rowid", learned, translation
    ).map { LibrarySection(it[0],it[1],it[2]) }
    fun cards(learned: String) = readableDatabase.rows("SELECT " +
                "c.id,translation,word,meaning,example,gloss,note,coalesce(value,''),coalesce(group_concat(m.section),'' " +
                ") FROM cards c JOIN families f ON f.id=c.family LEFT JOIN progress p ON p.card=c.id LEFT JOIN " +
                "memberships m ON m.card=c.id WHERE learned=? GROUP BY c.id ORDER BY f.rowid,c.rowid", learned).map { r ->
        LibraryCard(r[0],r[1],r[2],r[3],r[4],r[5],r[6],r[7].takeIf(String::isNotEmpty)?.let { Backup.decode(org.json.JSONObject(it)) },
            r[8].split(',').filter(String::isNotEmpty).toSet())
    }
}
