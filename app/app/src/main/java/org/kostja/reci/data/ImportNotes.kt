package org.kostja.reci.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

// What a report of an imported card sends along: the file or link each family came from and the
// note of each card (AnkiNoteInfo), the note deflated. A file of its own that the system backup
// leaves out (backup_rules.xml), as the library's own archives do: a restored library has none.
internal class ImportNotes(context: Context) : SQLiteOpenHelper(context, FILE, null, 1), Closeable {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE notes(family TEXT NOT NULL, source TEXT NOT NULL, type TEXT NOT NULL, fields TEXT NOT NULL, raw BLOB NOT NULL, PRIMARY KEY(family,source))")
        db.execSQL("CREATE TABLE origins(family TEXT PRIMARY KEY, origin TEXT NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    class Writer internal constructor(private val db: SQLiteDatabase) {
        fun origin(family: String, origin: String) =
            db.execSQL("INSERT OR REPLACE INTO origins(family,origin) VALUES(?,?)", arrayOf(family, origin))
        fun note(family: String, source: String, note: AnkiNoteInfo) =
            db.execSQL("INSERT OR REPLACE INTO notes(family,source,type,fields,raw) VALUES(?,?,?,?,?)",
                arrayOf<Any>(family, source, note.type, JSONArray(note.fields).toString(), deflate(note.raw)))
        fun move(family: String, source: String, to: String) =
            db.execSQL("UPDATE notes SET source=? WHERE family=? AND source=?", arrayOf(to, family, source))
        fun remove(family: String, source: String) =
            db.execSQL("DELETE FROM notes WHERE family=? AND source=?", arrayOf(family, source))
    }

    // Kept only when the block returns: the notes of a library change that failed go with it.
    fun <T> write(block: (Writer) -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            return block(Writer(db)).also { db.setTransactionSuccessful() }
        } finally { db.endTransaction() }
    }

    fun forget(family: String) = writableDatabase.run {
        execSQL("DELETE FROM notes WHERE family=?", arrayOf(family))
        execSQL("DELETE FROM origins WHERE family=?", arrayOf(family))
    }

    fun clear() = writableDatabase.run {
        execSQL("DELETE FROM notes")
        execSQL("DELETE FROM origins")
    }

    fun origin(family: String): String? =
        readableDatabase.rawQuery("SELECT origin FROM origins WHERE family=?", arrayOf(family)).use { if (it.moveToFirst()) it.getString(0) else null }

    // The file or link each family came from.
    fun origins(): Map<String, String> = readableDatabase.rawQuery("SELECT family,origin FROM origins", null).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
    }

    fun note(family: String, source: String): AnkiNoteInfo? =
        readableDatabase.rawQuery("SELECT type,fields,raw FROM notes WHERE family=? AND source=?", arrayOf(family, source)).use { c ->
            if (!c.moveToFirst()) return@use null
            val fields = JSONArray(c.getString(1)).let { a -> List(a.length()) { if (a.isNull(it)) null else a.getString(it) } }
            AnkiNoteInfo(c.getString(0), fields, inflate(c.getBlob(2)))
        }

    companion object {
        const val FILE = "import-notes.db"
        private fun deflate(text: String): ByteArray = ByteArrayOutputStream().also { out ->
            DeflaterOutputStream(out).use { it.write(text.toByteArray()) }
        }.toByteArray()
        private fun inflate(bytes: ByteArray) = InflaterInputStream(bytes.inputStream()).use { String(it.readBytes()) }
    }
}
