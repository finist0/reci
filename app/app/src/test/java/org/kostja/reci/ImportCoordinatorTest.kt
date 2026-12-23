package org.kostja.reci

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.*
import org.kostja.reci.ui.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImportCoordinatorTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val fixtures = File("../../tests/anki")

    @Test fun filePreviewCorrectionUpdateAndDelete() {
        val c = ImportCoordinator(ctx)
        val dir = c.newJob()
        try {
            val (start, _) = c.catalogue()
            assertFalse(ctx.getDatabasePath("import-library.db").exists())
            val file = File(fixtures,"modern.apkg").inputStream().use { c.stage("modern.apkg",it,dir) }
            val source = c.read(file)
            val review = c.review(source,source.types.mapValues { AnkiReader.suggest(it.value.fields) })
            assertEquals(2, review.preview.cloze)
            val mapping = source.types.mapValues { AnkiReader.suggest(it.value.fields) }
            c.commit(review,"School","ja","ru","school",start,c.mappingNames(source,mapping))
            val (revision, families) = c.catalogue()
            val family = families.single()
            assertEquals(mapping,c.mappings(source,family))
            c.commit(review,"School","ja","ru","school",revision,c.mappingNames(source,mapping),"completed")
            assertEquals(revision,c.catalogue().first)
            assertTrue(c.published("completed"))
            c.commit(review,"School","ja","ru","school",revision,c.mappingNames(source,mapping),dir.name)
            assertFalse(c.published("completed"))
            assertTrue(c.published(dir.name))
            val reversed = mapping.mapValues { (_,m) -> m.copy(word=m.meaning,meaning=m.word) }
            assertEquals("reversedMapping",runCatching {
                c.commit(review,"School","ru","ja","school",revision,c.mappingNames(source,reversed))
            }.exceptionOrNull()?.message)
            c.rename(family,"Lessons",revision)
            assertEquals("Lessons",c.catalogue().second.single().name)
            val pref = ctx.getSharedPreferences("prefs",Context.MODE_PRIVATE)
            fun count(tag: String,n: Int) { pref.edit().putInt(Decks.scoped("card_count",Deck("",tag,"","","")),n).commit() }
            count("ja",490); count("de",10); count("it",50)
            val key = ImportLibrary(ctx).use { lib ->
                lib.cards("ja").first().id.also { lib.update(it,Progress(),Progress(fav=true,showAt=500)) }
            }
            val course = Deck("","ja","","","")
            pref.edit().putString(Decks.scoped("current_key",course),key)
                .putString(Decks.scoped("pending_answer",course),org.json.JSONObject().put("key",key).toString()).commit()
            c.correct(family,"de","en",c.catalogue().first)
            assertFalse(pref.contains(Decks.scoped("current_key",course)))
            assertFalse(pref.contains(Decks.scoped("pending_answer",course)))
            ImportLibrary(ctx).use { lib ->
                val ids = lib.cards("de").map { it.id }
                c.commit(review,"Lessons","de","en","school",lib.revision)
                assertEquals(ids,lib.cards("de").map { it.id })
                assertEquals(20L,lib.cards("de").single { it.id == key }.progress!!.showAt)
                c.commit(review,"Lessons","it","en","school",lib.revision)
                assertEquals(60L,lib.cards("it").single { it.id == key }.progress!!.showAt)
            }
            c.delete(family,c.catalogue().first)
            assertTrue(c.catalogue().second.isEmpty())
        } finally { dir.deleteRecursively() }
    }

    @Test fun aResumedJobDropsTheCollectionCopiesOfEarlierReads() {
        val c = ImportCoordinator(ctx)
        val dir = c.newJob()
        try {
            val file = File(fixtures,"modern.apkg").inputStream().use { c.stage("modern.apkg",it,dir) }
            fun copies() = dir.list().orEmpty().count { it.endsWith(".sqlite") }
            c.read(file)
            c.read(file)
            assertEquals(2,copies())
            c.release(dir)
            val resumed = ImportCoordinator(ctx)
            resumed.claim(dir)
            assertEquals(0,copies())
            resumed.read(file)
            assertEquals(1,copies())
        } finally { dir.deleteRecursively() }
    }

    @Test fun subsetKeepsAbsentMappingAndRenamedColumnsCannotReverseALearnedGuid() {
        val c = ImportCoordinator(ctx)
        val type = AnkiType("A","A",listOf("Term","Gloss"))
        val types = listOf(type,type.copy(id="B")).associateBy { it.id }
        val notes = types.keys.map { AnkiNote("g"+it,it,listOf("pain","bread"),listOf(AnkiSection(it,it))) }
        val source = AnkiSource(notes,types,false)
        val map = types.mapValues { AnkiMapping() }
        c.commit(c.review(source,map),"Course","fr","en","course",0,c.mappingNames(source,map))
        val partial = source.copy(types=mapOf("A" to type),notes=notes.take(1))
        c.commit(c.review(partial,map.filterKeys { it == "A" }),"Course","fr","en","course",1,c.mappingNames(partial,map.filterKeys { it == "A" }))
        ImportLibrary(ctx).use { library ->
            assertTrue(org.json.JSONObject(library.mapping("course")!!).has("B"))
            val renamed = source.copy(types=mapOf("B" to type.copy(id="B",fields=listOf("Definition","Expression"))),
                notes=listOf(notes.last().copy(fields=listOf("bread","le pain"))))
            val one = mapOf("B" to AnkiMapping())
            val newcomers = renamed.copy(notes=renamed.notes.map { it.copy(guid="newGuid") })
            val names = c.mappingNames(renamed,one)
            assertThrows(IllegalArgumentException::class.java) {
                c.commit(c.review(newcomers,one),"Course","fr","en","course",library.revision,names)
            }
            assertEquals("Term",org.json.JSONObject(library.mapping("course")!!).getJSONArray("B").getString(0))
            assertThrows(IllegalArgumentException::class.java) {
                c.commit(c.review(renamed,one),"Course","en","fr","course",library.revision,c.mappingNames(renamed,one))
            }
            val cards = library.cards("fr")
            assertEquals("pain",cards.last().word)
            val shown = library.affected("course",library.revision)
            library.update(cards.first().id,Progress(),Progress(fav=true))
            assertThrows(IllegalArgumentException::class.java) { library.delete("course",library.revision,shown) }
            assertThrows(IllegalArgumentException::class.java) { library.correct("course","de","en",library.revision,shown) }
            assertThrows(IllegalArgumentException::class.java) {
                c.commit(c.review(source,map),"Course","de","en","course",library.revision,impact=shown)
            }
            assertEquals(shown.second+1,library.affected("course",library.revision).second)
        }
    }

    @Test fun streamedTextKeepsQuotedRecordsAcrossDecoderBuffers() {
        val c = ImportCoordinator(ctx)
        val dir = c.newJob()
        try {
            val prefix = "a".repeat(8190)
            val file = dir.resolve("source.tsv")
            file.writeText("\"" + prefix + "\"\"b\nend\"\tanswer\r\nnext\tline")
            // The inferred delimiter must occur on the first physical line.
            val parsed = c.read(file,separator='\t')
            assertEquals(listOf(prefix + "\"b\nend","answer"),parsed.notes.first().fields)
            assertEquals(listOf("next","line"),parsed.notes.last().fields)
            file.writeBytes("next\tline\n".toByteArray() + byteArrayOf(0xc3.toByte()))
            assertEquals("invalidEncoding",runCatching { c.read(file) }.exceptionOrNull()?.message)
        } finally { c.discard(dir) }
    }

    @Test fun cancellationStopsAnActiveTextDecode() {
        val ready = java.util.concurrent.CountDownLatch(1)
        val continueRead = java.util.concurrent.CountDownLatch(1)
        val input = object : java.io.ByteArrayInputStream("word\tmeaning\n".repeat(4000).toByteArray()) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                ready.countDown()
                try { continueRead.await() } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                return super.read(b,off,len)
            }
        }
        val parse = java.util.concurrent.FutureTask {
            runCatching { AnkiText.read({ input },'\t',false,null,AnkiLimits()) }.exceptionOrNull()
        }
        val thread = Thread(parse).apply { start() }
        try {
            assertTrue(ready.await(5,java.util.concurrent.TimeUnit.SECONDS))
            thread.interrupt()
            continueRead.countDown()
            assertTrue(parse.get(5,java.util.concurrent.TimeUnit.SECONDS) is java.util.concurrent.CancellationException)
        } finally { continueRead.countDown(); thread.interrupt() }
    }

    @Test fun expiryPreservesOwnersAndFinishReleasesAllSlots() {
        val c = ImportCoordinator(ctx)
        val slots = List(4) { c.newJob() }
        try {
            slots.forEach { it.setLastModified(1) }
            c.abandoned()
            assertTrue(slots.all { it.isDirectory })
            assertThrows(IllegalArgumentException::class.java) { c.newJob() }
            c.release(slots.first())
            c.abandoned()
            assertFalse(slots.first().exists())
            c.newJob()
        } finally { c.finishJobs(true) }
        assertTrue(slots.none { it.exists() })
        c.newJob()
        c.finishJobs(true)
    }

    @Test fun cancelAndDeadlineBothDisconnectAnOutstandingRequest() {
        for (cancel in listOf(true,false)) {
            val reading = java.util.concurrent.CountDownLatch(1)
            val closed = java.util.concurrent.CountDownLatch(1)
            val c = ImportCoordinator(ctx,timeoutMillis=if (cancel) 120000L else 500L) { uri ->
                object : HttpURLConnection(uri.toURL()) {
                    override fun getResponseCode(): Int {
                        reading.countDown()
                        check(closed.await(5,java.util.concurrent.TimeUnit.SECONDS))
                        throw java.io.IOException("disconnected")
                    }
                    override fun connect() {}
                    override fun disconnect() = closed.countDown()
                    override fun usingProxy() = false
                }
            }
            val dir = c.newJob()
            val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
            try {
                val task = executor.submit<Exception?> {
                    try { c.download("https://example.org/deck.tsv",dir); null } catch (e: Exception) { e }
                }
                assertTrue(reading.await(5,java.util.concurrent.TimeUnit.SECONDS))
                if (cancel) c.cancelRead()
                assertTrue(task.get(5,java.util.concurrent.TimeUnit.SECONDS) is java.io.IOException)
            } finally { closed.countDown(); executor.shutdownNow(); c.finishJobs(true) }
        }
    }

    @Test fun mappingUpgradeSurvivesAnInterveningOlderApp() {
        ctx.openOrCreateDatabase("import-library.db",Context.MODE_PRIVATE,null).use { db ->
            db.execSQL("CREATE TABLE families(id TEXT PRIMARY KEY, name TEXT, learned TEXT, translation TEXT)")
            db.execSQL("INSERT INTO families VALUES('old','Old','de','en')")
            db.version = 1
        }
        ImportLibrary(ctx).use { lib ->
            assertEquals("Old",lib.families().single().name)
            assertNull(lib.mapping("old"))
            lib.writableDatabase.execSQL("UPDATE families SET mapping='{}'")
            lib.writableDatabase.version = 1
        }
        ImportLibrary(ctx).use { lib -> assertEquals("{}",lib.mapping("old")) }
    }

    @Test fun linksStreamsAndViewsConvergeOnTheSamePreview() {
        val file = File(fixtures,"pair.tsv")
        val c = ImportCoordinator(ctx) { uri ->
            object : HttpURLConnection(uri.toURL()) {
                override fun getResponseCode() = 200
                override fun getInputStream() = file.inputStream()
                override fun getContentLengthLong() = -1L
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
            }
        }
        val dir = c.newJob()
        try {
            val link = "https://example.org/pair.tsv"
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,link)
            assertEquals(DeckInput.Link(link),sharedDeck(send))
            assertThrows(IllegalArgumentException::class.java) { sharedDeck(Intent(send).setType(null)) }
            assertThrows(IllegalArgumentException::class.java) {
                sharedDeck(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM,Uri.parse(link)))
            }
            val uri = Uri.parse("content://provider/file")
            assertEquals(DeckInput.Document(uri),sharedDeck(Intent(Intent.ACTION_VIEW,uri)))
            assertEquals(DeckInput.Document(uri),sharedDeck(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM,uri)))
            val parsed = c.read(c.download("$link?token=secret#part",dir))
            // A report of a card names the link the deck came from, without the token of its query.
            assertEquals(link,dir.resolve("origin").readText())
            val mapping = parsed.types.mapValues { AnkiMapping(1,0) }
            assertTrue(c.review(parsed,mapping).preview.cards.any { it.word == "bread" && it.meaning == "pain" })
        } finally { dir.deleteRecursively() }
    }

    @Test fun interruptedDownloadsResumeOnlyWithAValidator() {
        for (etag in listOf(null, "\"version1\"")) checkRetry(etag)
        checkRetry("\"version1\"",416)
        checkRetry("\"version1\"",206)
    }

    private fun checkRetry(etag: String?, rejection: Int? = null) {
        val bytes = File(fixtures,"pair.tsv").readBytes()
        var attempt = 0
        val c = ImportCoordinator(ctx) { uri ->
            val request = ++attempt
            val interrupt = request == 1
            val resumed = request == 2 && etag != null
            object : HttpURLConnection(uri.toURL()) {
                override fun getResponseCode(): Int {
                    assertEquals(if (resumed) "bytes=1-" else null,getRequestProperty("Range"))
                    assertEquals(if (resumed) etag else null,getRequestProperty("If-Range"))
                    return if (resumed) rejection ?: 206 else 200
                }
                override fun getHeaderField(name: String?): String? = when (name) {
                    "ETag" -> if (resumed && rejection == 206) "\"changed\"" else etag
                    "Content-Range" -> if (resumed) "bytes 1-${bytes.lastIndex}/${bytes.size}" else null
                    else -> null
                }
                override fun getContentLengthLong() = -1L
                override fun getInputStream(): java.io.InputStream {
                    if (!interrupt) return if (resumed) bytes.inputStream(1,bytes.size - 1) else bytes.inputStream()
                    return object : java.io.InputStream() {
                        private var sent = false
                        override fun read(): Int = throw java.io.IOException()
                        override fun read(buf: ByteArray, off: Int, len: Int): Int {
                            if (sent) throw java.io.IOException()
                            sent = true
                            buf[off] = bytes[0]
                            return 1
                        }
                    }
                }
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
            }
        }
        val job = c.newJob()
        val link = "https://example.org/pair.tsv"
        try {
            assertThrows(java.io.IOException::class.java) { c.download(link,job) }
            assertEquals(etag != null,job.resolve("transfer.part").exists())
            assertFalse(job.resolve("source.tsv").exists())
            assertArrayEquals(bytes,c.download(link,job).readBytes())
            assertFalse(job.resolve("validator").exists())
        } finally { job.deleteRecursively() }
    }

    @Test fun hintsFollowTheSelectedColumnAndSection() {
        val c = ImportCoordinator(ctx)
        val a = AnkiSection("a","A")
        val b = AnkiSection("b","B")
        val names = listOf("山川","森林","河水","土地","花園")
        val types = mapOf("1" to AnkiType("1","A",listOf("word","meaning")),
            "2" to AnkiType("2","B",listOf("Japanese","meaning")))
        val notes = names.flatMap { word -> listOf(
            AnkiNote(null,"1",listOf(word,"<span lang='ja'>$word</span>"),listOf(a)),
            AnkiNote(null,"2",listOf(word,word),listOf(b))) }
        val review = c.review(AnkiSource(notes,types,true),types.mapValues { AnkiMapping() },setOf("a"))
        assertEquals(AnkiLanguages.Guess("zh","possible"),review.learned)
        assertEquals(AnkiLanguages.Guess("ja","possible"),review.translation)
    }

    @Test fun redirectsLimitsTimeoutAndCancellation() {
        val seen = mutableListOf<String>()
        val c = ImportCoordinator(ctx,AnkiLimits(input=32)) { uri ->
            seen += uri.path
            object : HttpURLConnection(uri.toURL()) {
                override fun getResponseCode() = if (uri.path == "/redirect") 302 else 200
                override fun getHeaderField(name: String?) = if (name == "Location") "/large.tsv" else null
                override fun getContentLengthLong() = -1L
                override fun getInputStream(): java.io.InputStream {
                    if (uri.path == "/timeout") throw java.net.SocketTimeoutException()
                    return ByteArray(33).inputStream()
                }
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
            }
        }
        val dir = c.newJob()
        try {
            assertEquals("limit",runCatching { c.download("https://example.org/redirect",dir) }.exceptionOrNull()?.message)
            assertEquals(listOf("/redirect","/large.tsv"),seen)
            assertThrows(java.net.SocketTimeoutException::class.java) { c.download("https://example.org/timeout",dir) }
            assertThrows(java.io.InterruptedIOException::class.java) {
                c.stage("small.tsv","a".byteInputStream(),dir) { throw java.io.InterruptedIOException() }
            }
            assertFalse(dir.listFiles().orEmpty().any { it.extension == "part" || it.name.startsWith("source.") })
            assertThrows(IllegalArgumentException::class.java) { ImportCoordinator(ctx).claim(dir) }
        } finally { c.discard(dir) }
    }

    @Test fun badInputsNeverCommitOrRetainPartialBytes() {
        val c = ImportCoordinator(ctx,AnkiLimits(input=32)) { uri ->
            object : HttpURLConnection(uri.toURL()) {
                override fun getResponseCode() = 503
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
            }
        }
        val dir = c.newJob()
        fun fails(code: String, block: () -> Unit) {
            assertEquals(code,runCatching(block).exceptionOrNull()?.message)
        }
        try {
            fails("network") { c.download("https://example.org/deck",dir) }
            fails("invalidURL") { c.download("http://example.org/deck",dir) }
            fails("invalidURL") { c.download("https://user@example.org",dir) }
            fails("limit") { c.stage("a.tsv",ByteArray(33).inputStream(),dir) }
            fails("unsupportedFormat") { c.stage("data.pdf","file".byteInputStream(),dir) }
            fails("invalidArchive") { c.read(c.stage("bad.apkg","bad".byteInputStream(),dir)) }
            fails("collectionBackup") { c.read(c.stage("backup.colpkg","x".byteInputStream(),dir)) }
            assertFalse(dir.listFiles().orEmpty().any { it.extension == "part" })
            assertTrue(c.catalogue().second.isEmpty())
        } finally { dir.deleteRecursively() }
    }
}
