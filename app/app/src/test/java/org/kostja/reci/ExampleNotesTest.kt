package org.kostja.reci

import android.os.Looper
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Deck
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.ExampleNotes
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Notes on examples: the shared cases of tests/example-notes.json, which
// data/scripts/test_build_example_notes.py, the iPhone and the web tests run too, and the loader
// against a fake site: what is fetched when, what is kept, and what is refused.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleNotesTest {
    private val app = RuntimeEnvironment.getApplication()
    private val fixture = JSONObject(File("../../tests/example-notes.json").readText())
    private val deck = Deck("sr-ru", "sr", "ru", "words.json", "grammar.json")
    private val site = HashMap<String, ByteArray>()
    private val gets = CopyOnWriteArrayList<String>()
    private var clock = Calendar.getInstance().apply { set(2026, 11, 2, 9, 0, 0) }.timeInMillis
    private val realGet = DictUpdate.get
    private val realNow = DictUpdate.now

    private fun settle() = ExampleNotes.settle { shadowOf(Looper.getMainLooper()).idle() }

    @Before
    fun fresh() {
        settle()
        app.getSharedPreferences("notes", 0).edit().clear().commit()
        File(app.filesDir, "notes").deleteRecursively()
        DictUpdate.get = { url ->
            val name = url.removePrefix(DictUpdate.SITE)
            gets += name
            site[name]
        }
        DictUpdate.now = { clock }
    }

    @After
    fun back() {
        settle()
        DictUpdate.get = realGet
        DictUpdate.now = realNow
    }

    // Waits, up to a cap, for a callback the loader hands over on the main thread.
    private fun <T> await(start: ((T) -> Unit) -> Unit): T {
        val got = ArrayList<T>()
        start { got += it }
        val end = System.currentTimeMillis() + 10_000
        while (got.isEmpty() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (got.isEmpty()) Thread.sleep(5)
        }
        assertEquals("the loader answered once", 1, got.size)
        return got[0]
    }

    private fun check() = await<Boolean> { ExampleNotes.check(deck, it) }

    private fun note(key: String, sentence: String) = await<String?> { ExampleNotes.note(deck, key, sentence, it) }

    private fun publish() {
        site["notes/sr-ru/index.json"] = fixture.getString("index").toByteArray()
        val shards = fixture.getJSONObject("shards")
        for (s in shards.keys()) site["notes/sr-ru/$s.json"] = shards.getString(s).toByteArray()
    }

    // The notes published anew with the shard of «бити» changed.
    private fun republish(): String {
        val d8 = fixture.getJSONObject("shards").getString("d8").replace("Пояснение", "Новое пояснение").toByteArray()
        site["notes/sr-ru/d8.json"] = d8
        val index = JSONObject(fixture.getString("index"))
        index.getJSONObject("shards").put("d8", DictUpdate.sha(d8))
        return index.toString().also { site["notes/sr-ru/index.json"] = it.toByteArray() }
    }

    private fun lookups() = fixture.getJSONArray("lookups").let { a -> List(a.length()) { a.getJSONObject(it) } }

    private fun expected(c: JSONObject) = if (c.isNull("note")) null else c.getString("note")

    @Test
    fun theSharedNormalizationIdsAndShards() {
        val norm = fixture.getJSONArray("normalize")
        for (i in 0 until norm.length()) assertEquals(norm.getJSONArray(i).getString(1), ExampleNotes.normalize(norm.getJSONArray(i).getString(0)))
        val ids = fixture.getJSONArray("ids")
        for (i in 0 until ids.length()) {
            val c = ids.getJSONObject(i)
            assertEquals(c.getString("id"), ExampleNotes.id(c.getString("key"), c.getString("sentence")))
            assertEquals(c.getString("shard"), ExampleNotes.shard(c.getString("key")))
        }
    }

    @Test
    fun theSharedBadFilesAreRefused() {
        val indexes = fixture.getJSONArray("badIndexes")
        for (i in 0 until indexes.length()) assertNull(indexes.getString(i), ExampleNotes.parseIndex(indexes.getString(i).toByteArray()))
        val shards = fixture.getJSONArray("badShards")
        for (i in 0 until shards.length()) assertNull(shards.getString(i), ExampleNotes.parseShard(shards.getString(i).toByteArray(), "sr"))
        assertNotNull(ExampleNotes.parseIndex(fixture.getString("index").toByteArray()))
    }

    @Test
    fun theSharedLookupsThroughTheSite() {
        publish()
        assertTrue(check())
        for (c in lookups()) {
            assertEquals(c.toString(), expected(c) != null, ExampleNotes.has(deck, c.getString("key"), c.getString("sentence")))
            assertEquals(c.toString(), expected(c), note(c.getString("key"), c.getString("sentence")))
        }
        // An example without a note asks the site for nothing.
        assertEquals(listOf("notes/sr-ru/index.json"), gets.filter { !it.endsWith("c0.json") && !it.endsWith("d8.json") })
    }

    @Test
    fun nothingIsKnownBeforeTheIndexIsRead() {
        publish()
        val c = lookups()[0]
        assertFalse(ExampleNotes.has(deck, c.getString("key"), c.getString("sentence")))
        assertNull(note(c.getString("key"), c.getString("sentence")))
        assertTrue(gets.isEmpty())
    }

    @Test
    fun aShardIsFetchedOnceAndKept() {
        publish()
        check()
        val c = lookups()[0]
        assertEquals(expected(c), note(c.getString("key"), c.getString("sentence")))
        assertEquals(expected(c), note(c.getString("key"), c.getString("sentence")))
        assertEquals(1, gets.count { it == "notes/sr-ru/d8.json" })
        // A new start reads the index and the shard kept, without the network.
        settle()
        site.clear()
        clock += 3600_000
        check()
        assertEquals(expected(c), note(c.getString("key"), c.getString("sentence")))
    }

    @Test
    fun aShardThatIsNotTheOneTheIndexNamesIsRefused() {
        publish()
        site["notes/sr-ru/d8.json"] = site["notes/sr-ru/d8.json"]!! + " ".toByteArray()
        check()
        val c = lookups()[0]
        assertNull(note(c.getString("key"), c.getString("sentence")))
        assertFalse(File(app.filesDir, "notes/sr-ru/d8.json").exists())
        // Once the site serves the right one, it is taken.
        publish()
        assertEquals(expected(c), note(c.getString("key"), c.getString("sentence")))
    }

    @Test
    fun notesPublishedAnewAfterTheIndexWasReadAreReadAtTheFirstTap() {
        publish()
        check()
        republish()
        val c = lookups()[0]
        assertEquals(expected(c)!!.replace("Пояснение", "Новое пояснение"), note(c.getString("key"), c.getString("sentence")))
        assertEquals(2, gets.count { it.endsWith("index.json") })
        assertEquals("the shard that came is the one the new index names", 1, gets.count { it.endsWith("d8.json") })
        // A second tap has it on disk.
        note(c.getString("key"), c.getString("sentence"))
        assertEquals(3, gets.size)
    }

    @Test
    fun aNoteGoneFromTheSiteIsNoFailure() {
        publish()
        check()
        val c = lookups()[0]
        val index = republish().replace(ExampleNotes.id(c.getString("key"), c.getString("sentence")), "00000000")
        site["notes/sr-ru/index.json"] = index.toByteArray()
        assertNull(note(c.getString("key"), c.getString("sentence")))
        assertFalse(ExampleNotes.has(deck, c.getString("key"), c.getString("sentence")))
    }

    // The site holds the request for the index until the returned latch is let go; the latch of the
    // pair tells that the request has begun.
    private fun holdTheIndex(): Pair<CountDownLatch, CountDownLatch> {
        val asked = CountDownLatch(1)
        val go = CountDownLatch(1)
        val get = DictUpdate.get
        DictUpdate.get = { url ->
            if (url.endsWith("index.json")) {
                asked.countDown()
                go.await(10, TimeUnit.SECONDS)
            }
            get(url)
        }
        return asked to go
    }

    @Test
    fun aTapDoesNotWaitForTheIndexWhenItsShardIsKept() {
        publish()
        check()
        val c = lookups()[0]
        note(c.getString("key"), c.getString("sentence"))
        clock += 24 * 3600_000
        val (asked, go) = holdTheIndex()
        val checked = ArrayList<Boolean>()
        ExampleNotes.check(deck) { checked += it }
        assertTrue(asked.await(10, TimeUnit.SECONDS))
        assertEquals(expected(c), note(c.getString("key"), c.getString("sentence")))
        assertTrue("the index has not come yet", checked.isEmpty())
        go.countDown()
        settle()
        assertEquals(listOf(false), checked)
    }

    @Test
    fun everyCallMadeWhileACheckRunsGetsItsAnswer() {
        publish()
        val (asked, go) = holdTheIndex()
        val answers = ArrayList<Boolean>()
        repeat(3) { ExampleNotes.check(deck) { answers += it } }
        assertTrue(asked.await(10, TimeUnit.SECONDS))
        assertTrue(answers.isEmpty())
        go.countDown()
        settle()
        assertEquals(listOf(true, true, true), answers)
        assertEquals(1, gets.size)
    }

    @Test
    fun theIndexIsFetchedOnceADay() {
        publish()
        assertTrue(check())
        assertFalse(check())
        clock += 6 * 3600_000
        assertFalse(check())
        assertEquals(1, gets.count { it.endsWith("index.json") })
        clock += 24 * 3600_000
        assertFalse(check())
        assertEquals(2, gets.count { it.endsWith("index.json") })
    }

    @Test
    fun aFailedFetchIsTriedAgainAnHourLater() {
        assertFalse(check())
        clock += 30 * 60_000
        check()
        assertEquals(1, gets.size)
        clock += 31 * 60_000
        publish()
        assertTrue(check())
        assertEquals(2, gets.size)
        assertTrue(ExampleNotes.has(deck, "да", "Хоћу [да] идем кући."))
    }

    @Test
    fun aBrokenIndexKeepsTheOneKept() {
        publish()
        check()
        site["notes/sr-ru/index.json"] = "not json".toByteArray()
        clock += 24 * 3600_000
        assertFalse(check())
        assertTrue(ExampleNotes.has(deck, "да", "Хоћу [да] идем кући."))
    }
}
