package org.kostja.reci

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.*
import org.kostja.reci.ui.ImportCoordinator
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AnkiMemoryTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val notes = 1500

    // A made-up dictionary export shaped like a Wiktionary page, about 30 KB.
    private fun back(i: Int) = buildString {
        append("<html><body><pre style=\"x\"><b>wobble $i</b>\n\nnoun\n    <b>a small drum</b>\n    тамбур\n<u>vrel$i</u> <b>wobble</b></pre><hr />")
        append("<div class=\"mw-parser-output\"><h3>Noun</h3><p><b>vrel$i</b> (Cyrillic spelling врел)</p>")
        append("<ol><li>a small drum<dl><dd>Vrel zvoni. ― The drum rings.</dd></dl></li></ol>")
        while (length < 30000) append("<p>filler $i about nothing in particular &amp; more</p>\n\n")
        append("</div><hr /><ol><li>*Vrel* je mali. (The drum is small.)</li></ol>")
    }

    private fun deck(file: File) {
        val collection = File(ctx.cacheDir, "synthetic.anki2")
        SQLiteDatabase.openOrCreateDatabase(collection, null).use { db ->
            db.execSQL("CREATE TABLE col (id INTEGER PRIMARY KEY, ver INTEGER, decks TEXT, models TEXT)")
            db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, guid TEXT, mid INTEGER, flds TEXT)")
            db.execSQL("CREATE TABLE cards (id INTEGER PRIMARY KEY, nid INTEGER, did INTEGER, odid INTEGER)")
            db.execSQL("INSERT INTO col VALUES(1,11,'{\"1\":{\"name\":\"Synthetic\"}}'," +
                "'{\"7\":{\"name\":\"Basic\",\"type\":0,\"flds\":[{\"name\":\"Front\",\"ord\":0},{\"name\":\"Back\",\"ord\":1}]}}')")
            db.beginTransaction()
            for (i in 1..notes) {
                db.execSQL("INSERT INTO notes VALUES(?,?,7,?)", arrayOf<Any>(i, "guid$i", "vrel$i\u001f" + back(i)))
                db.execSQL("INSERT INTO cards VALUES(?,?,1,0)", arrayOf<Any>(i, i))
            }
            db.setTransactionSuccessful()
            db.endTransaction()
        }
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("collection.anki2"))
            collection.inputStream().use { it.copyTo(zip) }
        }
        collection.delete()
    }

    private fun used() = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }

    @Test fun importKeepsOnlyTheLargestNoteInMemory() {
        val c = ImportCoordinator(ctx)
        val dir = c.newJob()
        val file = File(dir, "source.apkg").also(::deck)
        // Load the language profiles first: their size does not depend on the deck.
        val tiny = AnkiSource(listOf(AnkiNote("t", "T", listOf("a", "b"), listOf(AnkiSection("s", "s")))),
            mapOf("T" to AnkiType("T", "T", listOf("Front", "Back"))), false)
        c.review(tiny, mapOf("T" to AnkiMapping()))
        System.gc()
        val base = used()
        var peak = 0L
        var family = ""
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val sampler = Thread {
            while (running.get()) {
                System.gc()
                peak = maxOf(peak, used() - base)
                Thread.sleep(200)
            }
        }.apply { start() }
        try {
            val source = c.read(file)
            val mappings = c.mappings(source)
            val review = c.review(source, mappings)
            assertEquals(notes, review.preview.count)
            assertEquals("wobble 1", review.preview.first.first().meaning.lines().first())
            family = c.commit(review, "Synthetic", "sr", "en", c.mappingNames(source, mappings))
        } finally {
            running.set(false)
            sampler.join()
        }
        assertEquals(notes, ImportLibrary(ctx).use { it.size(family) })
        // The raw fields alone take over 40 MiB.
        assertTrue("peak ${peak shr 20} MiB", peak < 16L shl 20)
    }
}
