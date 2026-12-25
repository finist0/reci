package org.kostja.reci

import android.content.Context
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.AnkiMapping
import org.kostja.reci.data.AnkiReader
import org.kostja.reci.data.AnkiText
import org.kostja.reci.data.Backup
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.LibraryBackup
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Progress
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.kostja.reci.data.StudyDays
import org.kostja.reci.data.Word
import org.kostja.reci.data.WordJson
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

// The journal of study days: what writes it, what clears it, and its way through a backup. The cases
// of tests/study-journal.json are the same for the web version and the iPhone app.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StudyJournalTest {
    // Noon of 24 December 2026 and the days after it.
    private val first = 20811L

    private fun go(days: Long) {
        val at = LocalDateTime.of(2026, 12, 24, 12, 0).plusDays(days).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        Repo.now = { at }
    }

    private fun words() = Repo.words.filterNot(Repo::isArticle)
    private fun kept(tag: String = "sr") = Prefs.studyJournal(Backup.scopeDeck(tag))?.let { it.days to it.from }

    private fun switchTo(id: String) {
        Repo.switchDeck(id)
        awaitLoad()
    }

    private fun ownCard(library: ImportLibrary): Word {
        val preview = AnkiReader.map(AnkiText.read("#columns:Word\tMeaning\nкактус\tкактус\n".toByteArray()), mapOf("Text" to AnkiMapping(0, 1)))
        library.commit("Own", "sr", "ru", preview, "own", library.revision)
        Repo.refreshLibrary()
        awaitLoad()
        return Repo.words.single { it.imported }
    }

    @Before
    fun fresh() {
        awaitLoad()
        // Study in the other language would make a journal one that may lack days.
        for (id in listOf("ru-sr", "sr-ru")) {
            switchTo(id)
            Repo.resetAll()
            awaitLoad()
        }
        go(0)
    }

    @After
    fun restore() {
        Repo.now = System::currentTimeMillis
        switchTo("sr-ru")
        Repo.resetAll()
        awaitLoad()
    }

    @Test
    fun anAnswerKeepsTheDayOnceAndAShowingDoesNot() {
        Repo.markShown(words()[0])
        assertNull(kept())
        Repo.answer(words()[0], State.DONT_KNOW)
        Repo.answer(words()[1], State.KNOWN)
        assertEquals(listOf(first) to 0L, kept())
        go(2)
        Repo.answer(words()[2], State.KNOWN, learned = true)
        assertEquals(listOf(first, first + 2) to 0L, kept())
        assertEquals(1, Repo.progressDays().row)
        assertFalse(Repo.progressDays().atLeast)
    }

    @Test
    fun aChangedAnswerLeavesTheDayAndAnArticleCounts() {
        Repo.answer(words()[0], State.KNOWN)
        Repo.answer(words()[0], State.DONT_KNOW)
        assertEquals(listOf(first) to 0L, kept())
        go(1)
        Repo.answer(Repo.words.first(Repo::isArticle), State.KNOWN)
        assertEquals(listOf(first, first + 1) to 0L, kept())
    }

    @Test
    fun aTickInAListKeepsNoDay() {
        Repo.setLearned(words()[0], true)
        assertNull(kept())
    }

    @Test
    fun theFirstAnswerTakesTheDaysTheRecordsTell() {
        val at = Repo.now()
        val day = 86_400_000L
        val key = words()[5].key
        Repo.replaceProgress(mapOf(key to Progress(State.KNOWN, phase = Repo.LEARNED, ivl = 7, due = at, learnedAt = at - 4 * day, last = at - day)))
        awaitLoad()
        Repo.answer(words()[0], State.DONT_KNOW)
        assertEquals(listOf(first - 4, first - 1, first) to first, kept())
        assertEquals(2, Repo.progressDays().row)
        assertTrue(Repo.progressDays().atLeast)
        go(1)
        // The records are not asked again: the card shown on the day before leaves its day in place.
        Repo.markShown(words().first { it.key == key })
        Repo.answer(words()[1], State.DONT_KNOW)
        assertEquals(listOf(first - 4, first - 1, first, first + 1) to first, kept())
    }

    @Test
    fun anAnswerBeforeTheCardsAreLoadedTakesTheDaysToo() {
        val at = Repo.now()
        val card = words()[0]
        val day = 86_400_000L
        Repo.replaceProgress(mapOf(words()[5].key to Progress(State.KNOWN, phase = Repo.LEARNED, ivl = 7, due = at, learnedAt = at - 4 * day, last = at - day)))
        Prefs.setCurrent(0, card.key, WordJson.write(card))
        synchronized(Repo) {
            // The load waits for this monitor, and the lock screen has the saved card alone.
            Repo::class.java.getDeclaredField("loaded").apply { isAccessible = true }.set(Repo, null)
            assertTrue(Repo.answer(requireNotNull(Repo.current()), State.DONT_KNOW))
            assertFalse(Repo.isLoaded)
            assertNull(kept())
            // The day is that of the answer, whenever the load ends.
            go(1)
        }
        awaitLoad()
        assertEquals(listOf(first - 4, first - 1, first) to first, kept())
    }

    @Test
    fun anImportedCardKeepsTheDayOnceItIsSaved() {
        val notify = Repo.onLibraryWriteError
        var failures = 0
        Repo.onLibraryWriteError = { failures++ }
        try {
            ImportLibrary(RuntimeEnvironment.getApplication()).use { library ->
                val card = ownCard(library)
                Repo.answer(card, State.KNOWN)
                assertNull(kept())
                // Saved after a switch, the day still goes to the language of the answer.
                switchTo("ru-sr")
                assertEquals(listOf(first) to 0L, kept())
                assertNull(kept("ru"))
                switchTo("sr-ru")

                library.delete("own", library.revision)
                go(1)
                Repo.answer(card, State.DONT_KNOW)
                awaitLoad()
                assertEquals(1, failures)
                assertEquals(listOf(first) to 0L, kept())

                Repo.answer(card, State.DONT_KNOW)
                Repo.answer(words().first { !it.imported }, State.DONT_KNOW)
                awaitLoad()
                assertEquals(2, failures)
                assertEquals("another answer earned the day", listOf(first, first + 1) to 0L, kept())
            }
        } finally {
            Repo.onLibraryWriteError = notify
        }
    }

    @Test
    fun aResetBeforeAnImportedCardIsSavedStands() {
        ImportLibrary(RuntimeEnvironment.getApplication()).use { library ->
            Repo.answer(ownCard(library), State.KNOWN)
            Repo.resetAll()
            awaitLoad()
            assertNull(kept())
        }
    }

    @Test
    fun aClockSetBackDropsTheDaysToCome() {
        Repo.answer(words()[0], State.DONT_KNOW)
        go(-3)
        Repo.answer(words()[1], State.DONT_KNOW)
        assertEquals(listOf(first - 3) to 0L, kept())
    }

    @Test
    fun aSavedJournalOfAWrongShapeIsNone() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("prefs", Context.MODE_PRIVATE)
        fun save(days: String?, from: Int?) = prefs.edit().apply {
            if (days == null) remove("study_days") else putString("study_days", days)
            if (from == null) remove("study_days_from") else putInt("study_days_from", from)
        }.commit()
        for ((days, from) in listOf("" to 5, "5,x" to 5, "5.5" to 5, null to 5, "5" to null)) {
            save(days, from)
            assertNull("$days from $from", kept())
            assertFalse(JSONObject(Backup.export()).has("studyDays"))
            assertEquals(0, Repo.progressDays().row)
        }
    }

    @Test
    fun aResetClearsTheJournalOfItsLanguageAlone() {
        Repo.answer(words()[0], State.DONT_KNOW)
        switchTo("ru-sr")
        assertNull(kept("ru"))
        go(1)
        Repo.answer(words()[0], State.DONT_KNOW)
        // The answer in the other language tells of study before: some days may be missing.
        assertEquals(listOf(first + 1) to first + 1, kept("ru"))
        Repo.resetAll()
        awaitLoad()
        assertNull(kept("ru"))
        assertEquals(listOf(first) to 0L, kept())
    }

    @Test
    fun anotherLanguageOnlyLookedAtLeavesTheJournalWhole() {
        switchTo("ru-sr")
        Repo.markShown(words()[0])
        switchTo("sr-ru")
        Repo.answer(words()[0], State.DONT_KNOW)
        assertEquals(listOf(first) to 0L, kept())
    }

    @Test
    fun progressOfAnOwnDeckOfAnotherLanguageTellsOfStudyBefore() {
        ImportLibrary(RuntimeEnvironment.getApplication()).use { library ->
            val preview = AnkiReader.map(AnkiText.read("#columns:Word\tMeaning\nкактус\tкактус\n".toByteArray()), mapOf("Text" to AnkiMapping(0, 1)))
            library.commit("Other", "ru", "sr", preview, "other", library.revision)
            val card = library.cards("ru").single { it.family == "other" }.id
            // One first look on this day is no study.
            val shown = Progress(phase = Repo.INTRO, seen = 1, last = Repo.now())
            library.update(card, Progress(), shown)
            Repo.answer(words()[0], State.DONT_KNOW)
            assertEquals(listOf(first) to 0L, kept())
            Repo.resetAll()
            awaitLoad()
            library.update(card, shown, shown.copy(seen = 2))
            Repo.answer(words()[0], State.DONT_KNOW)
            assertEquals(listOf(first) to first, kept())
            library.delete("other", library.revision)
        }
    }

    @Test
    fun ownDecksThatCannotBeReadCountAsStudyBefore() {
        ImportLibrary(RuntimeEnvironment.getApplication()).use { library ->
            library.writableDatabase.execSQL("ALTER TABLE progress RENAME TO away")
            try {
                Repo.answer(words()[0], State.DONT_KNOW)
            } finally {
                library.writableDatabase.execSQL("ALTER TABLE away RENAME TO progress")
            }
            assertEquals(listOf(first) to first, kept())
        }
    }

    @Test
    fun aProgressFileCarriesTheJournalAndOneWithoutItClearsIt() {
        Repo.answer(words()[0], State.DONT_KNOW)
        go(1)
        Repo.answer(words()[1], State.DONT_KNOW)
        val file = JSONObject(Backup.export())
        assertEquals("""{"sr":[$first,${first + 1}]}""", file.getJSONObject("studyDays").toString())
        assertEquals("""{"sr":0}""", file.getJSONObject("studyDaysFrom").toString())
        Prefs.replaceStudyDays(null)
        Backup.import(file.toString())
        assertEquals(listOf(first, first + 1) to 0L, kept())
        file.remove("studyDays")
        file.remove("studyDaysFrom")
        Backup.import(file.toString())
        assertNull(kept())
    }

    @Test
    fun theWholeLibraryCarriesTheJournalOfEachLanguage() {
        val ctx = RuntimeEnvironment.getApplication()
        Repo.answer(words()[0], State.DONT_KNOW)
        awaitLoad()
        val bytes = ByteArrayOutputStream().also { LibraryBackup.export(ctx, it) }.toByteArray()
        go(1)
        Repo.answer(words()[1], State.DONT_KNOW)
        awaitLoad()
        LibraryBackup.read(ctx, bytes.inputStream()).use { LibraryBackup.restore(ctx, it) }
        assertEquals(listOf(first) to 0L, kept())
        assertNull(kept("ru"))
    }

    private val shared = JSONObject(File("../../tests/study-journal.json").readText())

    private fun cases(name: String) = shared.getJSONArray(name).let { a -> List(a.length()) { a.getJSONObject(it) } }

    private fun journal(o: JSONObject): StudyDays.Journal {
        val days = o.getJSONArray("studyDays")
        return StudyDays.Journal(List(days.length()) { days.getLong(it) }, o.getLong("studyDaysFrom"))
    }

    @Test
    fun theSharedCasesOfWriting() {
        for (c in cases("writing")) {
            val zone = ZoneId.of(c.getString("zone"))
            val words = c.getJSONArray("words").let { a -> List(a.length()) { a.getJSONObject(it) } }
                .map { Backup.decode(it.getJSONObject("p")) to (it.optString("pos") in setOf("compare", "note")) }
            var kept = c.optJSONObject("before")?.let(::journal)
            val answers = c.getJSONArray("answers")
            val others = c.optJSONArray("others")?.let { a -> List(a.length()) { Backup.decode(a.getJSONObject(it)) } }
            for (i in 0 until answers.length()) {
                val day = StudyDays.dayOf(answers.getLong(i), zone)
                val begun = others == null || (words.map { it.first } + others).any { StudyDays.begun(it, day, zone) }
                kept = StudyDays.answered(kept, day, StudyDays.recorded(words, zone), begun)
            }
            val after = journal(c.getJSONObject("after"))
            assertEquals(c.getString("name"), after.days to after.from, kept?.let { it.days to it.from })
        }
    }

    @Test
    fun theSharedCasesOfBackups() {
        for (c in cases("backups")) {
            val file = JSONObject(c.getJSONObject("file").toString()).put("app", "reci").put("format", 1).put("prefs", JSONObject()).put("progress", JSONObject())
            fun read() = LibraryBackup.compatible(file.toString().byteInputStream(), "sr").close()
            if (c.getBoolean("valid")) read() else assertThrows(c.getString("name"), Exception::class.java) { read() }
        }
    }
}
