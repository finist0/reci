package org.kostja.reci

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Progress
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SchoolList
import org.kostja.reci.data.State
import org.kostja.reci.data.Word
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// A card left in the moment it is answered, as web/tests/leave-at-once.test.mjs: the answer of an own
// deck's word is saved after the step.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LeaveAtOnceTest {
    private val ctx = RuntimeEnvironment.getApplication()

    // The library answers on the main thread, and what follows may write once more.
    private fun settle() = repeat(2) { awaitLoad() }

    // An own deck of these words, learned alone, with its first card on the screen.
    private fun start(vararg words: String): Word {
        ImportLibrary(ctx).use { lib ->
            lib.commit("Travel", "sr", "ru", SchoolList.previewOf(words.map { SchoolList.Row(it, listOf("x"), "", "", "", "") }, "Travel"))
            Decks.refreshPairs(lib.pairs())
        }
        Prefs.deck = "sr-ru"
        Repo.init(ctx)
        awaitLoad()
        Repo.setCategories(Repo.importedSections.keys.toSet())
        settle()
        Repo.step(1)
        val w = checkNotNull(Repo.current())
        Repo.markShown(w)
        settle()
        return w
    }

    private fun saved(w: Word): Progress? = ImportLibrary(ctx).use { lib -> lib.cards("sr").single { it.id == w.key }.progress }

    @Test
    fun theAnswerIsSavedAndTheNextWordHasNoneOfItsOwn() {
        val w = start("воз", "кофер")
        val shown = Prefs.studyClock
        assertTrue(Repo.answer(w, State.DONT_KNOW))
        Repo.step(1)
        val next = checkNotNull(Repo.current())
        assertNotEquals(w.key, next.key)
        settle()
        val kept = checkNotNull(saved(w))
        assertEquals(State.DONT_KNOW, kept.state)
        assertEquals("counted from its own card, not from the next one", shown + 5, kept.showAt)
        assertEquals(listOf(State.DONT_KNOW, null), listOf(Repo.answerOf(w), Repo.answerOf(next)))
        Repo.step(-1)
        assertEquals(w.key to State.DONT_KNOW, Repo.current()?.key to Repo.answerOf(w))
    }

    @Test
    fun theOnlyWordComesAgainAsACardOfItsOwnAndIsAnsweredAnew() {
        val w = start("воз")
        assertTrue(Repo.answer(w, State.KNOWN))
        Repo.step(1)
        assertEquals(w.key, Repo.current()?.key)
        settle()
        assertNull(Repo.answerOf(w))
        // Nor does the answer kept for a restart come back to the new card.
        Repo.restart()
        assertNull(Repo.answerOf(w))
        val first = checkNotNull(saved(w))
        assertTrue(Repo.answer(w, State.KNOWN))
        assertEquals("the second answer goes on from the first", first, Repo.shownProgress(w))
        assertEquals(State.KNOWN, Repo.answerOf(w))
    }
}
