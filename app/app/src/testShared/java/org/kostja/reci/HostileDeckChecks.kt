package org.kostja.reci

import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.net.URI
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kostja.reci.data.*
import org.kostja.reci.ui.ImportCoordinator
import org.kostja.reci.ui.deckBranches

// What a stranger's deck may hold, long runs of one thing above all: web/tests/hostile.test.mjs and
// HostileDeckTests.swift read the same texts. The JVM and the device run these checks both, as the
// regular expressions and the stack of a thread are not the same there.
abstract class HostileDeckChecks {
    protected abstract fun fixture(name: String): ByteArray
    private val texts by lazy { JSONObject(String(fixture("hostile.json"))) }
    private fun <T> list(a: JSONArray, read: (Int) -> T) = (0 until a.length()).map(read)
    private fun objects(name: String) = texts.getJSONArray(name).let { a -> list(a, a::getJSONObject) }
    private fun long(a: JSONArray) = list(a) { i -> a.getJSONArray(i).let { it.getString(0).repeat(it.getInt(1)) } }.joinToString("")
    private fun same(of: String, want: String, got: String?) = assertTrue(of + ": " + got?.take(200), want == got)
    // Far over what these texts take in linear time, far under what they took before.
    private fun within(seconds: Int, work: () -> Unit) {
        val start = System.nanoTime()
        work()
        val took = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $took ms", took < seconds * 1000)
    }
    private fun codeOf(work: () -> Unit) = (runCatching(work).exceptionOrNull() as? AnkiError)?.code

    @Test fun aSavedMeaningWithALongRunOfSpacesDoesNotHoldTheStartOfTheApp() = within(20) {
        for (o in objects("stored")) {
            val text = o.getJSONArray("text")
            val want = o.getJSONArray("senses").let { a -> list(a) { long(a.getJSONArray(it)) } }
            val got = importedSenses(long(text)).map { it.text }
            assertEquals(text.toString(), want.size, got.size)
            want.forEachIndexed { i, sense -> same(text.toString(), sense, got[i]) }
        }
    }

    @Test fun theBracketsOfASavedExampleAreReadOnce() = within(20) {
        for (o in objects("marked")) {
            val got = markedParts(long(o.getJSONArray("text")))
            assertEquals(o.getInt("count"), got.size)
            val parts = o.getJSONArray("parts")
            for (i in 0 until parts.length()) {
                same(o.getString("text"), long(parts.getJSONArray(i).getJSONArray(0)), got[i].first)
                assertEquals(parts.getJSONArray(i).getBoolean(1), got[i].second)
            }
        }
    }

    @Test fun theSearchTakesTheHeadwordsOfALongTranslation() = within(20) {
        for (o in objects("items"))
            assertEquals(o.getJSONArray("items").let { a -> list(a) { long(a.getJSONArray(it)) } }, SearchCore.items(long(o.getJSONArray("text"))))
    }

    private fun deck(notes: List<List<String>>) = AnkiSource(notes.mapIndexed { i, fields -> AnkiNote("g$i", "t", fields, emptyList(), noteId = "$i") },
        mapOf("t" to AnkiType("t", "t", listOf("Word", "Meaning", "Example", "Note"))), true)
    private val mapping = mapOf("t" to AnkiMapping(0, 1, 2, null, 3))

    @Test fun aFieldOfOneRepeatedThingIsConvertedAtOnce() = within(60) {
        for (o in objects("fields")) {
            val s = long(o.getJSONArray("text"))
            val card = AnkiReader.map(deck(listOf(listOf("w", s, s, s))), mapping).first.single()
            for ((role, got) in listOf("meaning" to card.meaning, "example" to card.example, "note" to card.note))
                same(role + " of " + o.getString("text"), long(o.getJSONArray(role)), got)
        }
    }

    @Test fun aDeckThatHoldsTheReaderTooLongIsRefused() {
        val source = deck(List(600) { listOf("w$it", "m", "", "") })
        var now = 0L
        fun limits(step: Long) = AnkiLimits(clock = { now += step; now })
        assertEquals(600, AnkiReader.map(source, mapping, limits(100)).count)
        assertEquals("limit", codeOf { AnkiReader.map(source, mapping, limits(1000)) })
        // The clock counts the work of this thread and not the time it slept.
        val clock = AnkiLimits().clock
        val before = clock()
        Thread.sleep(300)
        assertTrue("slept as work", clock() - before < 250)
    }

    private fun <T> inFolder(work: (File) -> T): T {
        val dir = File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "hostile").apply { mkdirs() }
        try { return work(dir) } finally { dir.deleteRecursively() }
    }

    @Test fun deeplyNestedJsonIsABadCollection() = inFolder { dir ->
        val file = File(dir, "deep-json.apkg").apply { writeBytes(fixture(name)) }
        assertEquals("invalidCollection", codeOf { AnkiReader.read(file, dir) })
    }

    @Test fun namesThatWouldFillTheDiskWithTheNotesKeptForAReportAreRefused() = inFolder { dir ->
        val file = File(dir, "names.txt")
        // Two note types, each of them far below the limit alone.
        fun read(rows: Int): AnkiSource {
            file.writeText("#separator:tab\n#notetype column:3\n#columns:w\t" + "n".repeat(65000) + "\tt\n" + "a\tb\tA\na\tb\tB\n".repeat(rows / 2))
            return AnkiReader.read(file, dir)
        }
        assertEquals(4000, read(4000).summary.size)
        assertEquals("limit", codeOf { read(4200) })
    }

    @Test fun anUnusuallyLongOrDeepDeckNameStandsAlone() {
        assertEquals(mapOf("a" to setOf("1", "2"), "a::b" to setOf("1"), "a::c" to setOf("2")), deckBranches(mapOf("1" to "a::b", "2" to "a::c")))
        val deepest = List(32) { "a" }.joinToString("::")
        assertEquals(32, deckBranches(mapOf("1" to deepest)).size)
        for (name in listOf("$deepest::a", "a::" + "b".repeat(1022), List(20000) { "a" }.joinToString("::")))
            assertEquals(setOf(name), deckBranches(mapOf("1" to name)).keys)
    }

    @Test fun aServerSendsADownloadOnToPublicSitesOnly() {
        val coordinator = ImportCoordinator(ApplicationProvider.getApplicationContext())
        val cases = JSONObject(String(fixture("redirects.json"))).getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONArray(i)
            assertEquals(case.toString(), case.getBoolean(2), runCatching { coordinator.redirect(case.getString(1), URI(case.getString(0))) }.isSuccess)
        }
    }
}
