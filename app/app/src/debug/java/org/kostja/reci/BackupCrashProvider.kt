package org.kostja.reci

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Process
import java.io.File
import java.util.UUID
import org.json.JSONObject
import org.kostja.reci.data.*

// Instrumentation can kill this process with a SQLite transaction open.
// The test owns a distinct database directory and SharedPreferences file.
class BackupCrashProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val id = UUID.fromString(requireNotNull(arg)).toString()
        val app = requireNotNull(context).applicationContext
        val dir = File(app.cacheDir,"backup-test-$id").apply { mkdirs() }
        val test = object : ContextWrapper(app) {
            override fun getFilesDir() = dir
            override fun getCacheDir() = dir
            override fun getDatabasePath(name: String) = File(dir,name)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: android.database.sqlite.SQLiteDatabase.CursorFactory?) =
                app.openOrCreateDatabase(getDatabasePath(name).absolutePath,mode,factory)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: android.database.sqlite.SQLiteDatabase.CursorFactory?,
                                               errorHandler: android.database.DatabaseErrorHandler?) =
                app.openOrCreateDatabase(getDatabasePath(name).absolutePath,mode,factory,errorHandler)
            override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences("$id-$name",mode)
        }
        Prefs.init(test)
        Decks.init(test)
        I18n.init(test)
        if (method == "interrupt") {
            val data = requireNotNull(extras)
            val prefs = test.getSharedPreferences("prefs",Context.MODE_PRIVATE)
            prefs.edit().putString("local-only","device").commit()
            val before = JSONObject().put("app","reci").put("progress",JSONObject().put("before",JSONObject().put("fav",true)))
            LibraryBackup.restore(test,LibraryBackup.Image(null,mapOf("sr" to before)))
            LibraryBackup.read(test,requireNotNull(data.getByteArray("archive")).inputStream()).use { image ->
                LibraryBackup.restore(test,image) { point ->
                    if (point == data.getString("stop")) Process.killProcess(Process.myPid())
                }
            }
            error("interruption was not reached")
        }
        require(method == "recover")
        val result = Bundle()
        ImportLibrary(test).use { db ->
            if (LibraryBackup.interrupted(test)) LibraryBackup.recover(test,db)
            val progress = Backup.projection(test,"sr").getJSONObject("progress")
            result.putBoolean("before",progress.has("before"))
            result.putBoolean("after",progress.has("stari"))
            result.putInt("private",db.cards("fr").size)
            result.putString("local",test.getSharedPreferences("prefs",Context.MODE_PRIVATE).getString("local-only",null))
        }
        app.deleteSharedPreferences("$id-prefs")
        dir.deleteRecursively()
        Prefs.init(app)
        Decks.init(app)
        return result
    }

    override fun getType(uri: Uri): String? = null
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
}
