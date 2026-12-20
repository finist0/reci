package org.kostja.reci

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryBackupTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private fun fixture(name: String) = File("../../tests/library-backup",name)
    private fun image(name: String) = fixture(name).inputStream().use { LibraryBackup.read(ctx,it) }

    @Test fun fullAndCompatibleFilesKeepStoresSeparate() {
        for (name in listOf("cross-family","future","wrong-count")) {
            assertThrows(Exception::class.java) { image("$name.recibackup") }
        }
        assertEquals(1,Backup.import(fixture("compatible.json").readText()))
        val before = Repo.allProgress().toMap()
        assertThrows(Exception::class.java) { Backup.import(fixture("sample.recibackup").readText()) }
        assertEquals(before,Repo.allProgress())
        val local = ctx.getSharedPreferences("prefs",Context.MODE_PRIVATE)
        local.edit().putString("device-only-fixture","kept").commit()
        image("sample.recibackup").use { LibraryBackup.restore(ctx,it) }
        assertEquals("kept",local.getString("device-only-fixture",null))
        ImportLibrary(ctx).use { db ->
            val cards = db.cards("fr")
            assertEquals(2,cards.count { it.progress?.fav == true })
            assertEquals(setOf("S:1","S:2"),cards.single { it.id == "I:1" }.sections)
            val projection = Backup.projection(ctx,"sr")
            assertEquals(setOf("stari"),projection.getJSONObject("progress").keys().asSequence().toSet())
            assertFalse(projection.getJSONObject("prefs").has("device-only-fixture"))
            assertEquals(1,Backup.import(projection.toString()))
            db.select("sr","ru","[\"S:removed\"]")
            db.select("ru","sr","[]")
            val out = ByteArrayOutputStream()
            LibraryBackup.export(ctx,out)
            db.writableDatabase.execSQL("CREATE TABLE IF NOT EXISTS published(job TEXT PRIMARY KEY)")
            db.writableDatabase.execSQL("INSERT INTO published VALUES('local-receipt')")
            db.delete("sample",db.revision)
            LibraryBackup.read(ctx,out.toByteArray().inputStream()).use {
                assertEquals(2,it.count)
                LibraryBackup.restore(ctx,it)
                LibraryBackup.restore(ctx,it)
            }
            assertTrue(db.published("local-receipt"))
            assertEquals(cards,db.cards("fr"))
            assertNull(db.selection("sr","ru"))
            assertEquals("[]",db.selection("ru","sr"))
            val scope = fixture("compatible.json").inputStream().use { LibraryBackup.compatible(it,"ru") }
            LibraryBackup.restore(ctx,scope)
            assertEquals(2,db.cards("fr").size)
            assertEquals("[\"S:3\"]",db.selection("fr","ru"))
            db.correct("second","sr","ru",db.revision)
            db.select("sr","ru","[\"S:3\",\"L3\"]")
            val older = File("../../tests/progress-sample.json").inputStream().use { LibraryBackup.compatible(it,"sr") }
            LibraryBackup.restore(ctx,older)
            val card = db.cards("sr").single { it.id == "I:2" }
            assertEquals(124,card.progress?.showAt)
            assertTrue(card.progress?.fav == true)
            assertTrue(requireNotNull(db.selection("sr","ru")).contains("S:3"))
            assertEquals(123,Prefs.languageCount("sr"))
        }
    }

    @Test fun reopenAtEveryJournalBoundary() {
        class Interrupted : Error()
        image("sample.recibackup").use { image ->
            val tags = (Decks.all.map { it.target } + image.scopes.keys).distinct()
            val stops = listOf("prepared","library","route","committed") + tags.flatMap { listOf("progress:$it","prefs:$it") }
            for (stop in stops.sortedBy { it == "committed" }) {
                val old = JSONObject(Backup.projection(ctx,"sr").toString())
                old.put("progress",JSONObject().put("before",JSONObject().put("fav",true)))
                LibraryBackup.restore(ctx,LibraryBackup.Image(null,mapOf("sr" to old)))
                assertThrows(Interrupted::class.java) { LibraryBackup.restore(ctx,image) { if (it == stop) throw Interrupted() } }
                ImportLibrary(ctx).use { db ->
                    LibraryBackup.recover(ctx,db)
                    LibraryBackup.recover(ctx,db)
                    val progress = Backup.projection(ctx,"sr").getJSONObject("progress")
                    assertEquals(stop,stop == "committed",progress.has("stari"))
                    assertEquals(stop,stop != "committed",progress.has("before"))
                    assertEquals(stop,if (stop == "committed") 2 else 0,db.cards("fr").size)
                }
            }
        }
    }
}
