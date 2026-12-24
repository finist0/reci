package org.kostja.reci

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.Closeable
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.*
import org.kostja.reci.ui.importedPrefill
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImportLibraryTest {

    @Test fun coldShippedSnapshotCountsBeforeTheDictionaryLoads() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Repo.init(ctx)
        awaitLoad()
        val card = Repo.words.first()
        Prefs.setCurrent(0,card.key,WordJson.write(card))
        val initial = Prefs.shownOn(Repo.today())
        synchronized(Repo) {
            // Hold load() at its monitor while both surfaces read the saved snapshot.
            Repo::class.java.getDeclaredField("loaded").apply { isAccessible = true }.set(Repo,null)
            Repo.loadAsync()
            assertTrue(Repo.markShown(requireNotNull(Repo.current())))
            assertEquals(initial + 1,Prefs.shownOn(Repo.today()))
            assertEquals("${card.key}#${Prefs.cardCount}",Prefs.lastShown)
            assertFalse(Repo.markShown(requireNotNull(Repo.current())))
        }
        awaitLoad()
        assertEquals(initial + 1,Prefs.shownOn(Repo.today()))
    }

    @Test fun privateCoursePreservesAnOlderEmptyChoice() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val deck = Decks.current
        val marker = Decks.scoped("course_snapshot",deck)
        ctx.getSharedPreferences("prefs",Context.MODE_PRIVATE).edit().remove(marker).commit()
        Prefs.categories = emptySet()
        Prefs.saveShippedCategories(deck,setOf("S:private"))
        assertTrue(Prefs.categories.isEmpty())
        Prefs.saveShippedCategories(deck,emptySet())
        Prefs.saveShippedCategories(deck,setOf("S:private"))
        assertTrue(Prefs.categories.isEmpty())
    }

    @Test fun restoredPairSurvivesSettingsReadsBeforeCatalogueRefresh() {
        val pair = LanguagePair("fr","en")
        val saved = Decks.available.filter { it.words.isEmpty() }.map { it.pair }
        try {
            Decks.refreshPairs(emptyList())
            val legacy = Prefs.deck
            val route = JSONObject().put("learned",pair.learned).put("translation",pair.translation)
            Prefs.restoreRoute(route,setOf(pair),setOf(pair.learned))
            assertEquals(legacy,Prefs.deck)
            Decks.refreshPairs(listOf(pair))
            assertEquals("pair.fr.en",Prefs.deck)
        } finally { Decks.refreshPairs(saved) }
    }

    @Test fun warmInitMakesTheNewCardAndGrammarAvailableTogether() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Repo.switchDeck("ru-sr")
        awaitLoad(idleMain = false)
        assertNotNull(Repo.word("хотеть"))
        Prefs.deck = "sr-ru"
        Repo.init(ctx)
        assertNotNull(Repo.word("кућа"))
        assertNotNull(Grammar.topic("noun-f-a"))
        assertNull(Repo.word("хотеть"))
    }

    @Test fun enabledStudyBeforeFirstImportUsesOnlyShippedStorage() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Repo.init(ctx)
        awaitLoad(idleMain = false)
        assertFalse(ctx.getDatabasePath("import-library.db").exists())
        assertNotNull(Repo.word("кућа"))
    }

    @Test fun repeatedLanguageSubtagsAreReadableOnlyAsStoredData() {
        for (tag in listOf("de-1901-1901","sl-rozaj-ROZAJ","en-a-foo-A-bar")) {
            assertTrue(runCatching { inputLanguageTag(tag) }.isFailure)
        }
        assertEquals("de-1901-1901",nativeLanguageTag("de-1901-1901"))
        assertEquals("x-one-one",inputLanguageTag("x-one-one"))
    }

    @Test fun headerNamesTheSectionOfTheShownCard() {
        assertEquals("S:next", Decks.sectionOnCard(setOf("S:first","S:next"),setOf("S:next")))
        assertEquals("M:fav", Decks.sectionOnCard(setOf("S:first","M:fav"),setOf("S:next")))
        assertNull(Decks.sectionOnCard(setOf("S:private"),emptySet()))
    }

    @Test fun libraryOwnsTheCloseableContract() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        // The API 35 superclass alone would let use() pass here and fail on API 28.
        assertTrue(Closeable::class.java.isAssignableFrom(ImportLibrary::class.java))
        val database = ImportLibrary(ctx).use { it.writableDatabase }
        assertFalse(database.isOpen)
    }

    @Test fun opensNewerAdditiveSchema() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ImportLibrary(ctx).use { db ->
            db.writableDatabase.execSQL("ALTER TABLE library ADD COLUMN newer INTEGER DEFAULT 0")
            db.writableDatabase.version = 3
        }
        ImportLibrary(ctx).use { db ->
            assertEquals(0L,db.revision)
            db.select("sr","de","[]")
            assertEquals("[]",db.selection("sr","de"))
        }
    }

    @Test fun aReportFindsTheNoteAndTheOriginOfItsCardUntilTheDeckGoes() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase("import-library.db")
        ctx.deleteDatabase(ImportNotes.FILE)
        val deck = AnkiText.read("#columns:Word\tMeaning\tNote\nvoda\twater\tx\u0007y\n".toByteArray())
        val preview = AnkiReader.map(deck, mapOf("Text" to AnkiMapping(0, 1, note = 2)))
        val note = AnkiNoteInfo("Text", listOf("Word", "Meaning", null, null, "Note"), "Word: voda\nMeaning: water\nNote: xy")
        val notes = buildList { preview.forEachCardWithNote { _, n -> add(n) } }.single()!!
        assertEquals(listOf(note.type, note.fields, note.raw), listOf(notes.type, notes.fields, notes.raw))
        val key = ImportLibrary.sourceKey(preview.cards.single())
        ImportLibrary(ctx).use { lib ->
            val family = lib.commit("Voda", "sr", "en", preview, expected = 0, origin = "deck.tsv")
            val card = lib.cards("sr").single().id
            val report = requireNotNull(lib.report(card))
            assertEquals(listOf(key, "Voda", "deck.tsv", note.type, note.fields, note.raw),
                listOf(report.key, report.deck, report.origin, report.note?.type, report.note?.fields, report.note?.raw))
            // The notes live apart from the library: an import that changes nothing keeps its revision.
            val revision = lib.revision
            lib.commit("Voda", "sr", "en", preview, family, revision, origin = "deck.tsv")
            assertEquals(revision, lib.revision)
            // A restored library has no notes; the report still has the card's key and deck.
            ImportNotes(ctx).use { it.clear() }
            assertEquals(listOf(key, "Voda", null, null), lib.report(card)!!.let { listOf(it.key, it.deck, it.origin, it.note) })
            lib.commit("Voda", "sr", "en", preview, family, lib.revision, origin = "deck.tsv")
            lib.delete(family, lib.revision)
            assertNull(lib.report(card))
            ImportNotes(ctx).use { assertEquals(listOf(null, null), listOf(it.origin(family), it.note(family, key))) }
        }
    }

    @Test fun aReportOfANoteThatCannotBeReadGoesOnWithoutTheDeckDetails() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase("import-library.db")
        ctx.deleteDatabase(ImportNotes.FILE)
        Repo.init(ctx)
        val preview = AnkiReader.map(AnkiText.read("#columns:Word\tMeaning\nvoda\twater\n".toByteArray()), mapOf("Text" to AnkiMapping(0, 1)))
        val card = ImportLibrary(ctx).use { it.commit("Voda", "sr", "en", preview, expected = it.revision); it.cards("sr").single().id }
        assertEquals(listOf("Voda", "Text"), Repo.importedReport(card)?.let { listOf(it.deck, it.note?.type) })
        ImportNotes(ctx).use { it.writableDatabase.execSQL("UPDATE notes SET fields='['") }
        assertNull(Repo.importedReport(card))
    }

    @Test fun aNoteWithMoreFieldsThanRolesOrACardThatCannotBeDrawnLeavesItsPartOutOfTheReport() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase("import-library.db")
        ctx.deleteDatabase(ImportNotes.FILE)
        Repo.init(ctx)
        val preview = AnkiReader.map(AnkiText.read("#columns:Word\tMeaning\nvoda\twater\n".toByteArray()), mapOf("Text" to AnkiMapping(0, 1)))
        val card = ImportLibrary(ctx).use { it.commit("Voda", "sr", "en", preview, expected = it.revision); it.cards("sr").single().id }
        val jpeg = byteArrayOf(1)
        val (report, type, picture) = importedPrefill(card) { jpeg }
        assertEquals(listOf("Voda", "Text"), listOf(report?.deck, report?.note?.type))
        assertTrue(type, type.startsWith("Text · "))
        assertSame(jpeg, picture)
        // Only a damaged notes file holds more fields than the five roles of a card.
        ImportNotes(ctx).use { it.writableDatabase.execSQL("""UPDATE notes SET fields='["a","b","c","d","e","f"]'""") }
        assertEquals(Triple(null, "", null), importedPrefill(card) { error("cannot draw") })
    }

    @Test fun familyLifecycleAndLegacySettings() {
        val f = JSONObject(File("../../tests/import-library.json").readText())
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase("import-library.db")
        val prefs = ctx.getSharedPreferences("prefs",Context.MODE_PRIVATE)
        // The application may already have migrated its own defaults during startup.
        prefs.edit().putString("deck","sr-ru").remove("learned_tag").remove("translation_tag").commit()
        Decks.refreshPairs(emptyList())
        repeat(2) {
            assertEquals("sr-ru",Prefs.deck)
            assertEquals("sr",prefs.getString("learned_tag",null))
            assertEquals("ru",prefs.getString("translation_tag",null))
        }
        assertFalse(ctx.getDatabasePath("import-library.db").exists())
        val cards = f.getJSONArray("cards").let { rows -> (0 until rows.length()).map { i ->
            val c = rows.getJSONObject(i)
            val sections = c.getJSONArray("sections").let { a -> (0 until a.length()).map { n ->
                val item = a.getJSONObject(n)
                AnkiSection(item.getString("id"), item.getString("name"))
            } }
            AnkiCard(c.getString("noteId"),c.getString("notetypeId"),c.getString("guid"), sections,c.getString("word"),c.getString("meaning"),
                c.optString("example"),c.optString("exampleTranslation"),c.optString("note"))
        } }
        val learned = f.getString("learned")
        val translation = f.getString("translation")
        val preview = AnkiPreview(cards,0,0,0,0)
        val family = f.getString("family")
        ImportLibrary(ctx).use { lib ->
            lib.commit(f.getString("name"),learned,translation,preview,family,0)
            val first = lib.cards(learned).first()
            val section = lib.sections(learned,translation).first { it.name == "Transit" }.id
            assertEquals(f.getJSONArray("transitQueue").getString(0),lib.cards(learned).single { section in it.sections }.word)
            Decks.refreshPairs(lib.pairs())
            assertTrue(Decks.all.all { it.words.isNotEmpty() })
            assertTrue(Decks.targets.contains(learned))
            assertFalse(Decks.all.any { it.target == learned })
            Repo.switchDeck(Decks.pick(learned,translation).id)
            awaitLoad(idleMain = false)
            val sections = lib.sections(learned,translation)
            assertEquals(setOf(family),sections.map { it.family }.toSet())
            val counts = Repo.counts()
            for (s in sections) assertEquals(f.getJSONObject("sectionCounts").getInt(s.name),counts.getValue(s.id)[0])
            Prefs.order = Order.ALPHA
            Repo.setCategories(sections.map { it.id }.toSet())
            val steps = f.getJSONArray("alphaSteps")
            for (i in 0 until steps.length()) { Repo.step(1); assertEquals(steps.getString(i),Repo.current()?.cyr) }
            Repo.refreshLibrary()
            awaitLoad(idleMain = false)
            Repo.step(-1)
            assertEquals(steps.getString(0),Repo.current()?.cyr)
            Repo.setCategories(setOf(section))
            Repo.step(1)
            val showing = requireNotNull(Repo.current())
            assertEquals(first.id, showing.key)
            val ix = SearchCore.index(Decks.current,Repo.words)
            val hits = SearchCore.run(listOf(ix),SearchCore.Settings(learn = Decks.current.target,inText = true),showing.note)
            assertEquals(listOf(Decks.current.id + ":" + first.id),hits.single().hits)
            assertTrue(Repo.answer(showing,State.KNOWN))
            assertEquals(Repo.RECALL,Repo.progress(showing).phase)
            Repo.refreshLibrary()
            awaitLoad(idleMain = false)
            assertTrue(Repo.answer(showing,State.DONT_KNOW))
            Repo.toggleFav(showing)
            awaitLoad(idleMain = false)
            assertTrue(lib.cards(learned).first().progress?.fav == true)
            assertEquals(f.getLong("contentRevision"),lib.revision)
            val ping = Telemetry.ping("2026-01-01",0)
            assertEquals(f.getString("publicDeck"),ping.getString("deck"))
            val diagnostic = ping.toString() + Env.of(ctx).toString()
            val card = f.getJSONArray("cards").getJSONObject(0)
            for (text in listOf(f.getString("family"),f.getString("name"),card.getString("word"),card.getString("guid"))) {
                assertFalse(text,diagnostic.contains(text))
            }
            assertEquals(0,ping.getJSONArray("cats").length())
            assertFalse(JSONObject(Backup.export()).getJSONObject("progress").has(showing.key))
            lib.commit("Second",learned,f.getString("otherTranslation"),preview.copy(cards = listOf(cards.last())),"second",lib.revision)
            Decks.refreshPairs(lib.pairs())
            Repo.switchDeck(Decks.pick(learned,f.getString("otherTranslation")).id)
            awaitLoad(idleMain = false)
            // A star belongs to the pair it was set in.
            assertFalse(Repo.words.any { it.imported && it.importedTranslation != Decks.current.native })
            assertTrue(Repo.words.none { Repo.inCategory(it,"M:fav") })
            Repo.switchDeck("sr-ru")
            awaitLoad(idleMain = false)
            assertEquals(f.getString("otherTranslation"),Prefs.pickLearned(learned).native)
            lib.delete("second",lib.revision)
            lib.update(first.id,requireNotNull(lib.cards(learned).first().progress),Backup.decode(f.getJSONObject("progress")))
            val revision = lib.revision
            assertEquals("staleRevision",runCatching { lib.rename(family,"Stale",revision - 1) }.exceptionOrNull()?.message)
            assertEquals(revision,lib.revision)
            val updated = cards.first().copy(word = f.getString("updatedWord"),sections=cards.first().sections.take(1))
            assertTrue(runCatching { lib.commit("x",learned,translation,preview.copy(cards = listOf(cards.first(),updated)),family,revision) }.isFailure)
            assertEquals(revision,lib.revision)
            lib.commit("x",learned,translation,preview.copy(cards = listOf(updated)),family,revision)
            assertEquals(first.sections,lib.cards(learned).first().sections)
            lib.rename(family,"Updated",lib.revision)
            val oldCount = Prefs.languageCount(learned)
            val newCount = Prefs.languageCount(f.getString("correction"))
            lib.correct(family,f.getString("correction"),translation,lib.revision)
            assertTrue(lib.cards(learned).isEmpty())
            val starred = lib.cards(f.getString("correction")).single { it.progress?.fav == true }
            assertEquals(first.id,starred.id)
            assertEquals(f.getJSONArray("favouritesAfterUpdate").getString(0),starred.word)
            val stored = Backup.decode(f.getJSONObject("progress"))
            assertEquals(stored.copy(showAt=(stored.showAt-oldCount+newCount).coerceAtLeast(0)),starred.progress)
            lib.delete(family,lib.revision)
            assertTrue(lib.pairs().isEmpty())
            val pair = f.getJSONObject("mixedPair")
            val l = pair.getString("learned")
            val t = pair.getString("translation")
            lib.commit("Mixed",l,t,preview,"mixed",lib.revision)
            Decks.refreshPairs(lib.pairs())
            Repo.switchDeck(Decks.pick(l,t).id)
            Repo.refreshLibrary()
            awaitLoad(idleMain = false)
            val untouched = Repo.categories
            Repo.switchDeck("sr-en")
            awaitLoad(idleMain = false)
            Repo.setCategories(setOf("L5"))
            Repo.switchDeck("sr-ru")
            awaitLoad(idleMain = false)
            assertEquals(untouched,Repo.categories)
            val travel = lib.sections(l,t).single { it.name == pair.getString("section") }.id
            Repo.setCategories(setOf(pair.getString("builtIn"),travel))
            awaitLoad(idleMain = false)
            assertEquals(setOf(pair.getString("builtIn")),Prefs.categories)
            Prefs.categories = setOf("L4")
            Repo.init(ctx)
            assertEquals(setOf("L4",travel),Repo.categories)
            Repo.switchDeck("sr-en")
            awaitLoad(idleMain = false)
            Repo.setCategories(setOf("L1"))
            Repo.switchDeck("sr-ru")
            awaitLoad(idleMain = false)
            assertEquals(setOf("L4",travel),Repo.categories)
            prefs.edit().putString("deck","sr-en").commit()
            Prefs.categories = setOf("L3")
            Repo.init(ctx)
            assertEquals("sr-en",Decks.current.id)
            assertEquals(setOf("L3"),Repo.categories)
            Repo.switchDeck("sr-ru")
            awaitLoad(idleMain = false)
            assertEquals(setOf("L4",travel),Repo.categories)
            Repo.setCategories(setOf(pair.getString("builtIn"),travel))
            val eligible = Repo.words.filter { w -> Repo.categories.any { Repo.inCategory(w,it) } }
            assertTrue(eligible.any { !it.imported })
            val stats = Repo.progressStats()
            assertEquals(Repo.words.count { !Repo.isArticle(it) },stats.known + stats.working + stats.fresh)
            assertEquals(cards.map { it.word },eligible.filter { it.imported }.map { it.cyr })
            Prefs.order = Order.SEQ
            Repo.setCategories(setOf(pair.getString("builtIn"),travel,"X:phrase"))
            val kinds = f.getJSONArray("mixedQueueKinds")
            for (i in 0 until kinds.length()) {
                Repo.step(1)
                val word = requireNotNull(Repo.current())
                assertEquals(kinds.getString(i),if (word.pos == "phrase") "phrase" else "word")
                Repo.markShown(word)
            }
            Repo.setCategories(setOf(travel))
            Repo.step(1)
            val removed = requireNotNull(Repo.current())
            val privateSelection = Telemetry.ping("2026-01-01",0)
            assertEquals(f.getString("publicDeck"),privateSelection.getString("deck"))
            assertEquals(0,privateSelection.getJSONArray("cats").length())
            awaitLoad()
            val notify = Repo.onLibraryWriteError
            var reported = false
            try {
                Repo.onLibraryWriteError = { reported = true }
                Repo.answer(removed,State.KNOWN)
                awaitLoad()
                val durable = Repo.progress(removed)
                val answer = Repo.answerOf(removed)
                val pending = Prefs.pendingAnswer
                val count = Prefs.shownOn(Repo.today())
                val last = Prefs.lastShown
                assertTrue(pair.getString("builtIn") in Prefs.categories)
                lib.delete("mixed",lib.revision)
                var counted = false
                Repo.markShown(removed) { counted = true }
                Repo.toggleFav(removed)
                Repo.toggleFav(removed)
                awaitLoad()
                assertTrue(reported)
                assertEquals(durable,Repo.progress(removed))
                assertEquals(answer,Repo.answerOf(removed))
                assertEquals(pending,Prefs.pendingAnswer)
                assertEquals(count,Prefs.shownOn(Repo.today()))
                assertEquals(last,Prefs.lastShown)
                assertFalse(counted)
                assertTrue(Repo.answer(removed,State.DONT_KNOW))
                Repo.switchDeck("ru-sr")
                awaitLoad(idleMain = false)
                awaitLoad()
                val origin = Decks.all.first { it.id == "sr-ru" }
                assertEquals(pending,ctx.getSharedPreferences("prefs",Context.MODE_PRIVATE)
                    .getString(Decks.scoped("pending_answer",origin),""))
                Repo.switchDeck("sr-ru")
                awaitLoad()
                assertTrue(Repo.markShown(removed) { counted = true })
                Repo.switchDeck("sr-en")
                awaitLoad()
                Repo.switchDeck("sr-ru")
                awaitLoad()
                assertTrue(Repo.markShown(removed) { counted = true })
                awaitLoad()
                assertFalse(counted)
            } finally { Repo.onLibraryWriteError = notify }
            Repo.refreshLibrary()
            awaitLoad(idleMain = false)
            assertNotEquals(removed.key,Prefs.currentKey)
            Prefs.pendingAnswer = JSONObject().put("key",removed.key).toString()
            Repo.init(ctx)
            assertEquals("",Prefs.pendingAnswer)
            val alt = f.getJSONObject("alternate")
            val tag = alt.getString("translation")
            Repo.toggleFav(requireNotNull(Repo.word(alt.getString("key"))))
            lib.commit("Alternate",l,tag,preview,"alternate",lib.revision)
            Decks.refreshPairs(lib.pairs())
            Repo.switchDeck(Decks.pick(l,tag).id)
            awaitLoad(idleMain = false)
            val ru = Decks.pick("ru","sr")
            assertNull(Lemmas.otherDeck(ru,listOf(Decks.current)))
            assertEquals(alt.getString("source"),Lemmas.otherDeck(ru,Decks.all)?.id)
            assertNull(Repo.word(alt.getString("key")))
            assertTrue(Repo.words.none { Repo.inCategory(it,"M:fav") })
            val legacy = ctx.getSharedPreferences("prefs",Context.MODE_PRIVATE)
            legacy.edit().putString("deck","ru-sr").commit()
            assertEquals("ru-sr",Prefs.deck)
            assertEquals("ru",legacy.getString("learned_tag",null))
            lib.delete("alternate",lib.revision)
            Decks.refreshPairs(lib.pairs())
        }
        val sp = ctx.getSharedPreferences("prefs",Context.MODE_PRIVATE)
        sp.edit().putString("deck","sr-en").putStringSet("categories",setOf("L2","M:fav")).putBoolean("sections_added",true).commit()
        Prefs.init(ctx)
        repeat(2) {
            Decks.init(ctx)
            assertEquals("sr-ru",Decks.current.store)
            assertEquals("sr-en",Prefs.deck)
            assertEquals(setOf("L2","M:fav"),Prefs.categories)
        }
        Repo.init(ctx)
        Repo.loadAsync()
        awaitLoad(idleMain = false)
        assertNotNull(Grammar.topic("alphabet"))
        assertEquals(listOf("ињекција"),requireNotNull(Repo.word("инјекција")).was)
        val shippedStar = requireNotNull(Repo.word(f.getJSONObject("alternate").getString("key")))
        val star = Repo.progress(shippedStar).favs.entries.single()
        assertTrue(star.value)
        assertEquals(star.key == Decks.current.native,Repo.starred(shippedStar))
        assertTrue(Repo.importedSections.isEmpty())
        assertEquals(Prefs.categories,Repo.categories)
        Repo.setCategories(setOf("L3"))
        Repo.step(1)
        assertEquals(setOf("L3"),Prefs.categories)
        assertEquals(3,requireNotNull(Repo.current()).level)
        assertFalse(Repo.words.any { it.imported })
    }
}
