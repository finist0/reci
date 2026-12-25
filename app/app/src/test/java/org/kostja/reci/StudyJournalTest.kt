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
import org.kostja.reci.data.Backup
import org.kostja.reci.data.LibraryBackup
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Progress
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.time.ZoneId

// The journal of study days: what writes it, what clears it, and its way through a backup, as
// web/tests/study-journal.test.mjs checks the web version.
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

    @Before
    fun fresh() {
        awaitLoad()
        switchTo("sr-ru")
        Repo.resetAll()
        awaitLoad()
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
        assertEquals(listOf(first + 1) to 0L, kept("ru"))
        Repo.resetAll()
        awaitLoad()
        assertNull(kept("ru"))
        assertEquals(listOf(first) to 0L, kept())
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

    @Test
    fun aBrokenJournalIsRefused() {
        fun read(journal: String) = LibraryBackup.compatible("""{"app":"reci","format":1,"prefs":{},"progress":{}$journal}""".byteInputStream(), "sr").close()
        fun pair(days: String, from: Any) = ""","studyDays":{"sr":$days},"studyDaysFrom":{"sr":$from}"""
        read("")
        read(pair("[5,6,9]", 0))
        read(pair("[5,6,9]", 9))
        for (bad in listOf(
            pair("[6,5]", 5), pair("[5,5]", 5), pair("[5.5]", 5), pair("[-1]", -1), pair("[\"5\"]", 5), pair("[]", 5), pair("[5]", -1),
            ""","studyDays":{"sr":[5]}""", ""","studyDaysFrom":{"sr":5}""", ""","studyDays":[5],"studyDaysFrom":5""", ""","studyDays":{},"studyDaysFrom":{}""",
            ""","studyDays":{"sr":[5],"ru":[5]},"studyDaysFrom":{"sr":5,"ru":5}""", ""","studyDays":{"sr":[5]},"studyDaysFrom":{"ru":5}""",
            ""","studyDays":null,"studyDaysFrom":null""",
        )) assertThrows(bad, Exception::class.java) { read(bad) }
    }
}
