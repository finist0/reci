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
        image("single-alias.recibackup").use { assertEquals(2,it.count) }
        image("web-producer.recibackup").use { assertEquals(3,it.count) }
        for (name in listOf("cross-family","alias-collision","seed-mismatch","wide-seed-mismatch","primary","duplicate-page","future","wrong-count","bad-language","bad-count","bad-schedule","bad-selection","bad-route","comma-section","case-alias","unsafe-shipped","bad-translation")) {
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
            val revision = db.revision
            assertThrows(IllegalArgumentException::class.java) { db.rename("sample","a".repeat(262145),revision) }
            assertEquals(revision,db.revision)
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
            assertEquals(124L,card.progress?.showAt)
            assertTrue(card.progress?.fav == true)
            assertTrue(requireNotNull(db.selection("sr","ru")).contains("S:3"))
            assertEquals(123,Prefs.languageCount("sr"))
        }
    }

    @Test fun membershipOnlyUpdateCannotOutgrowTheExchangeBudget() {
        image("edge-budget.recibackup").use { LibraryBackup.restore(ctx,it) }
        val preview = AnkiReader.map(AnkiText.read(fixture("edge-update.tsv").readBytes()))
        ImportLibrary(ctx).use { db ->
            val revision = db.revision
            val error = assertThrows(IllegalArgumentException::class.java) { db.commit("Cours","fr","en",preview,"sample",revision) }
            assertEquals("limit",error.message)
            assertEquals(revision,db.revision)
            assertEquals(setOf("S:1","S:2"),db.cards("fr").single { it.id == "I:1" }.sections)
        }
    }

    @Test fun shippedPagesAreReadAtPublication() {
        image("paged.recibackup").use {
            assertEquals(0,it.scopes.getValue("sr").getJSONObject("progress").length())
            LibraryBackup.restore(ctx,it)
        }
        val restored = Backup.projection(ctx,"sr").getJSONObject("progress")
        assertEquals(1,restored.getJSONObject("first").getInt("seen"))
        assertEquals(2,restored.getJSONObject("last").getInt("seen"))
    }

    @Test fun showingAtTheBackupBoundarySurvivesExportAndRestore() {
        image("after-show.recibackup").use { LibraryBackup.restore(ctx,it) }
        assertEquals(2147480001,Backup.projection(ctx,"sr").getJSONObject("progress").getJSONObject("бити").getInt("seen"))
        image("counter.recibackup").use { LibraryBackup.restore(ctx,it) }
        Repo.init(ctx)
        assertEquals(2147480000,Repo.allProgress()["бити"]?.seen)
        val word = requireNotNull(Repo.word("бити"))
        for (start in listOf(2147480000,Int.MAX_VALUE)) {
            if (start == Int.MAX_VALUE) Repo.replaceProgress(mapOf(word.key to Progress(seen = start)))
            assertTrue(Repo.markShown(word))
            Repo.allProgress()
            val out = ByteArrayOutputStream()
            LibraryBackup.export(ctx,out)
            LibraryBackup.read(ctx,out.toByteArray().inputStream()).use { LibraryBackup.restore(ctx,it) }
            val saved = Backup.projection(ctx,"sr").getJSONObject("progress").getJSONObject(word.key)
            assertEquals(minOf(Int.MAX_VALUE.toLong(),start.toLong()+1),saved.getLong("seen"))
        }
    }

    @Test fun expandedEntityTextAndResidentScopesSurviveReplacement() {
        val preview = AnkiReader.map(AnkiText.read(fixture("expanded.tsv").readBytes()))
        assertEquals(66000,preview.cards.single().word.toByteArray().size)
        ImportLibrary(ctx).use { db ->
            db.commit("Words","srp","en",preview,"one",db.revision)
            val bytes = ByteArrayOutputStream().also { LibraryBackup.export(ctx,it) }.toByteArray()
            db.delete("one",db.revision)
            LibraryBackup.read(ctx,bytes.inputStream()).use { LibraryBackup.restore(ctx,it) }
            assertEquals(preview.cards.single().word,db.cards("srp").single().word)
        }
        image("grouped-scopes.recibackup").use { assertEquals(3,it.count) }
        image("resident-scopes.recibackup").use { LibraryBackup.restore(ctx,it) }
        val exported = ByteArrayOutputStream().also { LibraryBackup.export(ctx,it) }
        LibraryBackup.read(ctx,exported.toByteArray().inputStream()).use { image ->
            for ((n,tag) in listOf("sr","srp","sh","sr-Latn").withIndex()) {
                val scope = image.scopes.getValue(tag)
                assertEquals(n+7,scope.getJSONObject("prefs").getInt("cardCount"))
                assertEquals(n+1,scope.getJSONObject("progress").getJSONObject("shared").getInt("seen"))
            }
        }
    }

    @Test fun compatibleExportPreservesOverdueOrder() {
        image("max-clock.recibackup").use { LibraryBackup.restore(ctx,it) }
        ProgressDb(ctx).use { db ->
            db.put("early",Progress(showAt=10))
            db.put("later",Progress(showAt=50))
            db.put("tied",Progress(showAt=10))
        }
        val rows = Backup.projection(ctx,"sr").getJSONObject("progress")
        val early = rows.getJSONObject("early").getLong("showAt")
        assertEquals(early,rows.getJSONObject("tied").getLong("showAt"))
        assertTrue(early > 0 && early < rows.getJSONObject("later").getLong("showAt"))
    }

    @Test fun theDaysWordsWereLearnedSurviveAFullBackup() {
        image("sample.recibackup").use { LibraryBackup.restore(ctx,it) }
        val learned = Progress(org.kostja.reci.data.State.KNOWN, phase = 3, ivl = 7, due = 1767830000000, learnedAt = 1767225200000)
        ProgressDb(ctx).use { it.put("кућа",learned) }
        ImportLibrary(ctx).use { db ->
            val card = db.cards("fr").single { it.id == "I:1" }
            db.update(card.id,requireNotNull(card.progress),learned.copy(learnedAt = 1766000000000))
        }
        val bytes = ByteArrayOutputStream().also { LibraryBackup.export(ctx,it) }
        ProgressDb(ctx).use { it.clear() }
        LibraryBackup.read(ctx,bytes.toByteArray().inputStream()).use { LibraryBackup.restore(ctx,it) }
        assertEquals(learned,ProgressDb(ctx).use { it.loadAll()["кућа"] })
        ImportLibrary(ctx).use { db ->
            assertEquals(1766000000000,db.cards("fr").single { it.id == "I:1" }.progress?.learnedAt)
        }
    }

    @Test fun theStarOfEachTranslationSurvivesAFullBackup() {
        image("max-clock.recibackup").use { LibraryBackup.restore(ctx,it) }
        val star = Progress(fav = true, favs = mapOf("ru" to false, "en" to true))
        ProgressDb(ctx).use { it.put("кућа",star) }
        val bytes = ByteArrayOutputStream().also { LibraryBackup.export(ctx,it) }
        ProgressDb(ctx).use { it.clear() }
        LibraryBackup.read(ctx,bytes.toByteArray().inputStream()).use { backup ->
            val row = backup.scopes.getValue("sr").getJSONObject("progress").getJSONObject("кућа")
            assertTrue(row.getJSONObject("favs").getBoolean("en"))
            LibraryBackup.restore(ctx,backup)
        }
        assertEquals(star,ProgressDb(ctx).use { it.loadAll()["кућа"] })
    }

    @Test fun overdueOrderSpansPrivateAndShippedProgress() {
        image("overdue-order.recibackup").use { LibraryBackup.restore(ctx,it) }
        val bytes = ByteArrayOutputStream().also { LibraryBackup.export(ctx,it) }
        LibraryBackup.read(ctx,bytes.toByteArray().inputStream()).use { backup ->
            val rows = backup.scopes.getValue("fr").getJSONObject("progress")
            LibraryBackup.restore(ctx,backup)
            ImportLibrary(ctx).use { db ->
                val cards = db.cards("fr").associateBy { it.id }
                val first = requireNotNull(cards.getValue("I:2").progress).showAt
                val last = requireNotNull(cards.getValue("I:1").progress).showAt
                val middle = rows.getJSONObject("middle").getLong("showAt")
                assertEquals(first,rows.getJSONObject("tied").getLong("showAt"))
                assertTrue(first > 0 && first < middle && middle < last)
            }
        }
    }

    @Test fun privateRetryAndSeedExtremesSurviveFullPublication() {
        image("coordinate-extremes.recibackup").use { LibraryBackup.restore(ctx,it) }
        val bytes = ByteArrayOutputStream().also { LibraryBackup.export(ctx,it) }
        LibraryBackup.read(ctx,bytes.toByteArray().inputStream()).use { restored ->
            assertEquals(Long.MIN_VALUE.toString(),restored.scopes.getValue("sr").getString("shuffleSeed64"))
            assertEquals(Long.MAX_VALUE.toString(),restored.scopes.getValue("fr").getString("shuffleSeed64"))
            LibraryBackup.restore(ctx,restored)
        }
        ImportLibrary(ctx).use { db ->
            val p = requireNotNull(db.cards("fr").single { it.id == "I:1" }.progress)
            assertEquals(Prefs.clock(Backup.scopeDeck("fr")),p.showAt)
            assertEquals(Int.MAX_VALUE,p.seen)
            assertEquals(9007199254740991L,p.due)
        }
    }

    @Test fun consecutiveNextActionsAtTheLastPortableClockStartFreshShowings() {
        for ((name,start) in listOf("max-clock" to Int.MAX_VALUE.toLong(), "max-full-clock" to Backup.FULL_CLOCK_MAX)) {
            image("$name.recibackup").use { LibraryBackup.restore(ctx,it) }
            Repo.init(ctx)
            awaitLoad()
            val word = requireNotNull(Repo.word("бити"))
            Repo.replaceProgress(mapOf(word.key to Progress(fav=true)))
            Repo.setCategories(setOf("M:fav"))
            for (turn in 1..2) {
                Repo.step(1)
                assertEquals(word.key,Repo.current()?.key)
                assertEquals(start+turn,Prefs.studyClock)
                assertNull(Repo.answerOf(word))
                assertTrue(Repo.markShown(word))
                assertTrue(Repo.answer(word,State.DONT_KNOW))
                val row = Repo.allProgress().getValue(word.key)
                assertEquals(Prefs.studyClock+5,row.showAt)
                val projected = Backup.projection(ctx,"sr")
                val clock = projected.getJSONObject("prefs").getLong("cardCount")
                assertEquals(Prefs.studyClock % 20,clock % 20)
                assertEquals(clock+5,projected.getJSONObject("progress").getJSONObject(word.key).getLong("showAt"))
            }
            val archive = ByteArrayOutputStream().also { LibraryBackup.export(ctx,it) }
            LibraryBackup.read(ctx,archive.toByteArray().inputStream()).use { saved ->
                val scope = saved.scopes.getValue("sr")
                val clock = scope.getJSONObject("prefs").getLong("cardCount")
                if (start == Int.MAX_VALUE.toLong()) assertEquals(start+2,clock)
                assertEquals((start+2)%20,clock%20)
                assertEquals(clock+5,scope.getJSONObject("progress").getJSONObject(word.key).getLong("showAt"))
            }
        }
    }


    @Test fun exportRefusesUnrestorableLocalProgressBeforeWritingTheDocument() {
        Repo.replaceProgress(mapOf("stale" to Progress(seen = -1)))
        val out = ByteArrayOutputStream()
        assertThrows(IllegalArgumentException::class.java) { LibraryBackup.export(ctx,out) }
        assertEquals(0,out.size())
    }

    @Test fun exchangeWithOtherBackupWriters() {
        val dir = System.getenv("RECI_BACKUP_EXCHANGE")?.let(::File) ?: return
        val many = File(dir,"scopes.recibackup")
        if (many.exists()) many.inputStream().use { LibraryBackup.read(ctx,it) }.use { assertEquals(10000,it.count) }
        val other = File(dir,"iphone.recibackup")
        (if (other.exists()) other.inputStream().use { LibraryBackup.read(ctx,it) } else image("web-producer.recibackup")).use {
            LibraryBackup.restore(ctx,it)
        }
        ImportLibrary(ctx).use { db ->
            val preview = AnkiReader.map(AnkiText.read("pain0\tbread".toByteArray()))
            db.commit("Cours","fr","en",preview,"sample",db.revision)
            assertEquals(2,db.cards("fr").size)
            assertTrue(db.cards("fr").single { it.id == "I:0" }.progress?.fav == true)
            db.readableDatabase.rawQuery("SELECT source FROM cards",null).use { c ->
                while (c.moveToNext()) assertTrue(c.getString(0).startsWith("t:["))
            }
        }
        File(dir,"android.recibackup").outputStream().use { LibraryBackup.export(ctx,it) }
        val large = File(dir,"large.recibackup")
        if (large.exists()) {
            large.inputStream().use { LibraryBackup.read(ctx,it) }.use { LibraryBackup.restore(ctx,it) }
            val out = File(dir,"android-large.recibackup")
            out.outputStream().use { LibraryBackup.export(ctx,it) }
            out.inputStream().use { LibraryBackup.read(ctx,it) }.use { assertEquals(3301,it.count) }
        }
    }

    @Test fun startupReclaimsTheAbandonedPickerCopy() {
        val dir = File(ctx.cacheDir,"library-restore").apply { mkdirs() }
        val partial = File(dir,"copy.recibackup").apply { writeText("private test material") }
        Repo.recoverBackupAtStartup(ctx)?.get()
        Repo.allProgress()
        assertFalse(partial.exists())
    }

    @Test fun undoOfAnAbsentScopeNeverCreatesItsProgressDatabase() {
        val file = JSONObject().put("app","reci").put("progress",JSONObject().put("word",JSONObject()))
        val image = LibraryBackup.Image(null,mapOf("fr" to file))
        val path = ctx.getDatabasePath("progress-"+Backup.scopeDeck("fr").store+".db")
        assertFalse(path.exists())
        class Stop : Error()
        assertThrows(Stop::class.java) { LibraryBackup.restore(ctx,image) { if (it == "progress:fr") throw Stop() } }
        ImportLibrary(ctx).use { LibraryBackup.recoverPreferences(it) }
        val old = Prefs.languageCount("fr")+5
        val key = Decks.scoped("card_count",Backup.scopeDeck("fr"))
        ctx.getSharedPreferences("prefs",Context.MODE_PRIVATE).edit().putInt(key,old).commit()
        repeat(2) {
            Repo.recoverBackupAtStartup(ctx)?.get()
            assertFalse(path.exists())
            assertEquals(old,Prefs.languageCount("fr"))
        }
        val longTag = "x"+"-abcdefgh".repeat(20)
        image("long-tag.recibackup").use { LibraryBackup.restore(ctx,it) }
        val out = ByteArrayOutputStream()
        LibraryBackup.export(ctx,out)
        LibraryBackup.read(ctx,out.toByteArray().inputStream()).use { LibraryBackup.restore(ctx,it) }
        ImportLibrary(ctx).use { assertEquals(2,it.cards(longTag).size) }
        image("sample.recibackup").use { LibraryBackup.restore(ctx,it) }
        assertFalse(LibraryBackup.interrupted(ctx))
    }

    @Test fun partialProjectionKeepsTheInactiveClockAndMigratesItsSections() {
        val tag = "ru"
        val d = Backup.scopeDeck(tag)
        val prefs = ctx.getSharedPreferences("prefs",Context.MODE_PRIVATE)
        prefs.edit().putInt(Decks.scoped("card_count",d),47)
            .putStringSet(Decks.scoped("categories",d),setOf("L1")).commit()
        assertTrue(Prefs.scopeJson(d).getJSONArray("categories").toString().contains("X:phrase"))
        val file = JSONObject().put("app","reci").put("prefs",JSONObject().put("categories",org.json.JSONArray(listOf("L3")))).put("progress",JSONObject())
        LibraryBackup.restore(ctx,LibraryBackup.Image(null,mapOf(tag to file)))
        assertEquals(47,Prefs.languageCount(tag))
        val seed = 9504000000000001L
        prefs.edit().putLong(Decks.scoped("shuffle_seed",d),seed).commit()
        val out = ByteArrayOutputStream()
        LibraryBackup.export(ctx,out)
        assertEquals(seed.toInt(),Backup.projection(ctx,tag).getJSONObject("prefs").getInt("shuffleSeed"))
        LibraryBackup.read(ctx,out.toByteArray().inputStream()).use {
            assertEquals(seed,it.scopes.getValue(tag).getJSONObject("prefs").getLong("shuffleSeed"))
        }
    }

    @Test fun reopenAtEveryJournalBoundary() {
        class Interrupted : Error()
        image("sample.recibackup").use { image ->
            val tags = (Decks.all.map { it.target } + image.scopes.keys).distinct()
            val stops = listOf("marker","prepared","library","route","committed") + tags.flatMap { listOf("progress:$it","prefs:$it") }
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
