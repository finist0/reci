package org.kostja.reci

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The mail about a failed import against tests/anki/import-mail.json, which the iPhone app and the
// web version are checked against too.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImportMailTest {
    private val dir = File("../../tests/anki")
    private val fixture = JSONObject(File(dir, "import-mail.json").readText())
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @Before fun russian() { I18n.langOverride = "ru" }
    @After fun back() { I18n.langOverride = null }

    private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
    private fun fieldNames(o: JSONObject) = o.optJSONArray("types")?.let { a -> (0 until a.length()).map { strings(a.getJSONArray(it)) } }
    private fun text(o: JSONObject, key: String) = if (o.has(key)) o.getString(key) else null
    private fun facts(o: JSONObject) = AnkiFacts().apply {
        format = text(o, "format")
        schema = if (o.has("schema")) o.getLong("schema") else null
        notes = if (o.has("notes")) o.getInt("notes") else null
        columns = if (o.has("columns")) o.getInt("columns") else null
        types = fieldNames(o)
    }

    @Test
    fun theDraftAndItsLinkFollowTheSharedCases() {
        val cases = fixture.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val row = cases.getJSONObject(i)
            val r = row.getJSONObject("report")
            val draft = ImportMail.draft(ImportMail.Report(text(r, "name"), if (r.has("size")) r.getLong("size") else null, text(r, "link"),
                r.getString("step"), r.getString("error"), r.getString("app"), r.getString("system"), facts(r.getJSONObject("facts"))))
            assertEquals(row.getString("name"), row.getString("body"), draft)
            assertEquals(row.getString("name"), row.getString("url"), ImportMail.mailto(draft))
        }
    }

    @Test
    fun theMailIsOfferedForAFailureOfTheDeckOnly() {
        val rows = fixture.getJSONArray("offered")
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            assertEquals(row.toString(), row.getBoolean("offered"), ImportMail.offered(row.getString("step"), row.getString("error")))
        }
    }

    @Test
    fun anErrorWeDidNotRaiseIsToldByItsClass() {
        assertEquals("invalidArchive", ImportMail.errorCode(AnkiError("invalidArchive")))
        assertEquals("FileNotFoundException", ImportMail.errorCode(java.io.FileNotFoundException("/data/user/0/deck.apkg: open failed")))
        assertEquals("IllegalStateException", ImportMail.errorCode(IllegalStateException()))
        assertEquals("quota", ImportMail.errorCode(android.database.sqlite.SQLiteFullException("database or disk is full")))
        val full = android.system.ErrnoException("write", android.system.OsConstants.ENOSPC)
        assertEquals("quota", ImportMail.errorCode(java.io.IOException("write failed", full)))
    }

    @Test
    fun aFailedReaderLeavesWhatItLearnedOfTheFile() {
        val read = fixture.getJSONObject("read")
        for (name in read.keys()) {
            val want = read.getJSONObject(name)
            val got = AnkiFacts()
            val error = runCatching {
                AnkiReader.read(File(dir, name), context.cacheDir, header = name == "pair.tsv",
                    limits = if (name == "modern.apkg") AnkiLimits(notes = 1) else AnkiLimits(), facts = got)
            }.exceptionOrNull()
            assertEquals(name, text(want, "error"), error?.message)
            val known = facts(want)
            assertEquals(name, listOf(known.format, known.schema, known.notes, known.columns), listOf(got.format, got.schema, got.notes, got.columns))
            assertEquals(name, known.types, got.types?.sortedBy { it.joinToString() })
        }
    }
}
