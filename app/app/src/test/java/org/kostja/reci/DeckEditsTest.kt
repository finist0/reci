package org.kostja.reci

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.AnkiNoteInfo
import org.kostja.reci.data.Backup
import org.kostja.reci.data.DeckEdits
import org.kostja.reci.data.DeckWord
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.ImportNotes
import org.kostja.reci.data.LibraryBackup
import org.kostja.reci.data.Progress
import org.kostja.reci.data.SchoolList
import org.kostja.reci.data.State
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

// Edits of the words of one's own deck over tests/deck-edits.json, in the database of the app:
// ./gradlew testDebugUnitTest --tests '*DeckEditsTest'.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeckEditsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val fx = JSONObject(File("../../tests/deck-edits.json").readText())
    private val deck = fx.getJSONObject("deck")
    private val learnedAt = 1700000000000

    private fun JSONArray.arrays() = List(length()) { getJSONArray(it) }
    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
    private fun JSONArray.strings() = List(length()) { getString(it) }
    private fun JSONObject.text(name: String) = if (has(name)) getString(name) else null

    // A card as the fixture writes it: id, source, five texts, sections.
    private fun line(card: JSONArray) = List(7) { card.getString(it) } + card.getJSONArray(7).strings().joinToString(",")

    private fun edits(o: JSONObject) = DeckEdits(
        o.optJSONArray("changed")?.objects().orEmpty().map { DeckEdits.Changed(it.getString("id"), it.text("word"), it.text("meaning")) },
        o.optJSONArray("added")?.objects().orEmpty().map {
            SchoolList.Row(it.getString("word"), listOf(it.getString("meaning")), it.optString("example"), it.optString("exampleTranslation"), it.optString("note"), "own")
        },
        o.optJSONArray("removed")?.strings().orEmpty().toSet(),
    )

    private fun counter(): () -> String { var n = 0; return { "new" + ++n } }

    private fun progress(id: String) = Progress(State.DONT_KNOW, fav = id == "I:1", seen = 3, learnedAt = learnedAt, showAt = 7)

    @Before
    fun fresh() {
        ctx.deleteDatabase("import-library.db")
        ctx.deleteDatabase(ImportNotes.FILE)
        // Another deck, so that nothing of it is taken for that of the one edited.
        ImportLibrary(ctx).use { lib ->
            lib.commit("Other", "sr", "ru", SchoolList.previewOf(listOf(SchoolList.Row("мачка", listOf("кошка"), "", "", "", "own")), "Other"), "other", 0)
            val db = lib.writableDatabase
            fun run(sql: String, vararg args: String) = db.execSQL(sql, arrayOf(*args))
            run("INSERT INTO families(id,name,learned,translation) VALUES('deck',?,?,'ru')", deck.getString("name"), fx.getString("learned"))
            for (s in deck.getJSONArray("sections").arrays()) run("INSERT INTO sections(id,family,source,name) VALUES(?,'deck',?,?)", *s.strings().toTypedArray())
            ImportNotes(ctx).use { kept -> kept.write { notes ->
                notes.origin("deck", "words.apkg")
                for (c in deck.getJSONArray("cards").arrays()) {
                    val texts = List(5) { c.getString(it + 2) }
                    val id = c.getString(0)
                    val source = c.getString(1).let { if (it == "t:") it + JSONArray(texts) else it }
                    run("INSERT INTO cards(id,family,source,word,meaning,example,gloss,note) VALUES(?,'deck',?,?,?,?,?,?)", id, source, *texts.toTypedArray())
                    for (s in c.getJSONArray(7).strings()) run("INSERT INTO memberships(card,section) VALUES(?,?)", id, s)
                    run("INSERT INTO progress(card,value) VALUES(?,?)", id, Backup.encode(progress(id)).toString())
                    notes.note("deck", source, AnkiNoteInfo("Text", listOf(id), id))
                }
            } }
        }
    }

    private fun ImportLibrary.rows(sql: String) = readableDatabase.rawQuery(sql, null).use { c ->
        buildList { while (c.moveToNext()) add(List(c.columnCount) { c.getString(it).orEmpty() }) }
    }

    private fun ImportLibrary.lines(): List<List<String>> {
        val of = rows("SELECT m.card,m.section FROM memberships m JOIN sections s ON s.id=m.section ORDER BY s.rowid").groupBy({ it[0] }, { it[1] })
        return rows("SELECT id,source,word,meaning,example,gloss,note FROM cards WHERE family='deck' ORDER BY rowid").map { c ->
            listOf(c[0], if (c[1].startsWith("t:")) "t:" else c[1]) + c.drop(2) + of[c[0]].orEmpty().joinToString(",")
        }
    }

    // The source the note of each card is under, by the card.
    private fun notes() = ImportNotes(ctx).use { kept ->
        kept.readableDatabase.rawQuery("SELECT source FROM notes WHERE family='deck'", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            .associateBy { requireNotNull(kept.note("deck", it)).raw }
    }

    private fun ImportLibrary.everything() = listOf("families", "sections", "cards", "memberships", "progress", "library")
        .map { rows("SELECT * FROM $it ORDER BY rowid") } to notes()

    private fun refused(code: String, run: () -> Unit) = assertEquals(code, assertThrows(IllegalArgumentException::class.java, run).message)

    @Test
    fun theSharedCases() {
        for (c in fx.getJSONArray("cases").objects()) {
            fresh()
            val name = c.getString("name")
            ImportLibrary(ctx).use { lib ->
                val before = lib.everything()
                val revision = lib.revision
                val run = { lib.revise("deck", edits(c.getJSONObject("edit")), revision, counter()) }
                if (c.has("error")) {
                    refused(c.getString("error")) { run() }
                    assertEquals(name, before, lib.everything())
                    return@use
                }
                assertEquals(name, c.optInt("added"), run())
                val after = c.getJSONObject("after")
                val cards = deck.getJSONArray("cards").arrays()
                val old = cards.map { it.getString(0) }
                val want = cards.mapNotNull { if (after.has(it.getString(0))) after.optJSONArray(it.getString(0)) else it } +
                    after.keys().asSequence().filter { it !in old }.map(after::getJSONArray)
                assertEquals(name, want.map(::line), lib.lines())
                assertEquals(name, c.optJSONArray("sections")?.strings() ?: deck.getJSONArray("sections").arrays().map { it.getString(0) },
                    lib.rows("SELECT id FROM sections WHERE family='deck' ORDER BY rowid").map { it[0] })
                // Each note is under the source its card has now, and a new source is made for no other card.
                val sources = lib.rows("SELECT id,source FROM cards WHERE family='deck'").associate { it[0] to it[1] }
                assertEquals(name, sources.filterKeys { it in old }, notes())
                assertEquals(name, c.getJSONArray("sources").strings(), sources.filterKeys { it in old }.values.filter { it.startsWith("g:new") })
                if (c.getJSONArray("written").length() == 0 && !c.getJSONObject("edit").has("removed")) assertEquals(name, before, lib.everything())
                else assertEquals(name, revision + 1, lib.revision)
                assertEquals(name, 1, lib.size("other"))
            }
        }
    }

    @Test
    fun aFieldForEditingShowsTheTranslationWithoutItsMarks() = ImportLibrary(ctx).use { lib ->
        val shown = fx.getJSONObject("shownMeanings")
        val words = lib.words("deck")
        assertEquals(deck.getJSONArray("cards").arrays().map { DeckWord(it.getString(0), it.getString(2), it.getString(3)) }, words)
        for (id in shown.keys()) assertEquals(shown.getString(id), words.single { it.id == id }.shownMeaning)
    }

    @Test
    fun aNewNameGoesToTheOnlySectionOfItsName() = ImportLibrary(ctx).use { lib ->
        for ((i, c) in fx.getJSONArray("renames").objects().withIndex()) {
            val db = lib.writableDatabase
            db.execSQL("INSERT INTO families(id,name,learned,translation) VALUES(?,?,'sr','ru')", arrayOf("r$i", c.getString("from")))
            c.getJSONArray("sections").strings().forEachIndexed { k, name ->
                db.execSQL("INSERT INTO sections(id,family,source,name) VALUES(?,?,?,?)", arrayOf("S:$i.$k", "r$i", "$k", name))
            }
            lib.rename("r$i", c.getString("to"), lib.revision)
            assertEquals(c.getString("name"), c.getJSONArray("after").strings(), lib.rows("SELECT name FROM sections WHERE family='r$i' ORDER BY rowid").map { it[0] })
            assertEquals(c.getString("to"), lib.families().single { it.id == "r$i" }.name)
        }
    }

    @Test
    fun anEditKeepsProgressAndStarsAndSurvivesABackup() {
        val want = fx.getJSONObject("stored")
        val kept = want.getJSONArray("kept").strings()
        ImportLibrary(ctx).use { lib ->
            assertEquals(want.getInt("added"), lib.revise("deck", edits(want.getJSONObject("edit")), lib.revision))
            assertEquals(want.getInt("cards"), lib.size("deck"))
            assertEquals(kept.associateWith(::progress), lib.cards("sr").filter { it.family == "deck" && it.progress != null }.associate { it.id to it.progress })
            assertEquals(kept.toSet(), lib.rows("SELECT card FROM progress").map { it[0] }.toSet())
            val notes = want.getJSONObject("notes")
            assertEquals(notes.keys().asSequence().associateWith(notes::getString), notes().mapValues { (_, s) -> s.replace(Regex("^g:.{36}$"), "g:new") })
            ImportNotes(ctx).use { assertEquals("words.apkg", it.origin("deck")) }
        }
        val before = ImportLibrary(ctx).use { it.rows("SELECT id,source,word,meaning FROM cards ORDER BY rowid") to it.cards("sr") }
        val bytes = ByteArrayOutputStream().also { LibraryBackup.export(ctx, it) }.toByteArray()
        LibraryBackup.read(ctx, bytes.inputStream()).use { LibraryBackup.restore(ctx, it) }
        assertEquals(before, ImportLibrary(ctx).use { it.rows("SELECT id,source,word,meaning FROM cards ORDER BY rowid") to it.cards("sr") })
    }

    @Test
    fun aRefusedEditLeavesTheLibraryAndTheNotesAsTheyWere() = ImportLibrary(ctx).use { lib ->
        val before = lib.everything()
        val revision = lib.revision
        val removal = DeckEdits(removed = setOf("I:1"))
        refused("staleRevision") { lib.revise("deck", removal, revision - 1) }
        refused("staleRevision") { lib.revise("gone", removal, revision) }
        refused("staleRevision") { lib.revise("other", removal, revision) }
        val long = DeckEdits.Changed("I:4", word = "я".repeat(65537))
        refused("limit") { lib.revise("deck", DeckEdits(listOf(DeckEdits.Changed("I:3", meaning = "пожалуйста"), long), removed = setOf("I:1")), revision) }
        assertEquals(before, lib.everything())
    }

    @Test
    fun theLanguagesOfADeckMayBeSwapped() = ImportLibrary(ctx).use { lib ->
        fun studied(learned: String) = lib.cards(learned).filter { it.family == "deck" }.associate { it.id to it.progress?.copy(showAt = 0) }
        val before = studied("sr")
        assertEquals(deck.getJSONArray("cards").length(), before.size)
        lib.correct("deck", "ru", "sr", lib.revision)
        assertEquals(listOf("ru", "sr"), lib.families().single { it.id == "deck" }.let { listOf(it.learned, it.translation) })
        assertEquals(before, studied("ru"))
        // The words of the other deck stay in their pair.
        assertEquals(listOf("other"), lib.cards("sr").map { it.family })
        lib.correct("deck", "sr", "ru", lib.revision)
        assertEquals(before, studied("sr"))
    }
}
