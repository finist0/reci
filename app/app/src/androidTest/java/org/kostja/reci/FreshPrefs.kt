package org.kostja.reci

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Intro
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.SearchCache
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The settings of a new install on the sr-ru deck. The dictionary in use goes over to sr-ru
// first: the settings name the deck it was loaded for, and once they say sr-ru a switch finds
// nothing to do and leaves the cards of the deck an earlier test class ended on.
// What the main screen shows over the cards is kept in the process, not in the settings: an
// offer of the lock card an earlier class left up would stay over every later screen, since a
// start does not look at the intro again while something is shown.
fun freshPrefs(more: SharedPreferences.Editor.() -> Unit = {}) {
    Intro.showing.value = Intro.Show.NONE
    if (Prefs.deck != "sr-ru") {
        val switched = CountDownLatch(1)
        Repo.switchDeck("sr-ru") { switched.countDown() }
        assertTrue("deck did not switch", switched.await(60, TimeUnit.SECONDS))
    }
    val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().clear()
        .putString("ui_lang", "ru").putString("deck", "sr-ru").also { it.more() }.commit()
}

// Waits for a card on the screen. The first card of a run comes in a cold process: on the local
// Android 17 emulator the first composition of the card held the main thread for seconds, and
// the first test once waited in vain for the 10 s the tests used to give it. A card that never
// comes still fails, after as long as a load of the dictionary may take.
fun ComposeTestRule.awaitCard() = waitUntil(60_000) { Repo.current() != null }

// Waits until the dictionary is loaded, after any load or deck switch started before.
fun waitIo() {
    val done = CountDownLatch(1)
    Repo.afterLoad { done.countDown() }
    assertTrue("dictionary did not load", done.await(60, TimeUnit.SECONDS))
}

// The colour at the left edge, half way down; a screenshot PixelCopy missed is taken again.
fun ComposeTestRule.screenColour(): Color {
    val end = SystemClock.uptimeMillis() + 60_000
    while (true) {
        try {
            return onRoot().captureToImage().toPixelMap().let { it[2, it.height / 2] }
        } catch (e: AssertionError) {
            if (e.message != "Failed waiting for PixelCopy!" || SystemClock.uptimeMillis() > end) throw e
            waitForIdle()
        }
    }
}

// The search index of the deck is made off the main thread: a test waits for it before it types.
fun ComposeTestRule.awaitSearch() {
    waitUntil(30_000) { SearchCache.peek(Decks.current, Repo.words, Grammar.topics) != null }
    waitForIdle()
}

// Puts the cursor of the text field at `at`. The keyboard of the device may answer typed text
// late, as it starts its input again, and put the cursor back at the end (Android 13 on GitHub):
// the cursor is set again until it stays there a moment.
fun ComposeTestRule.cursorTo(at: Int) {
    val field = onNode(hasSetTextAction())
    fun where() = field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]
    waitUntil(10_000) {
        if (where() != TextRange(at)) field.performTextInputSelection(TextRange(at))
        SystemClock.sleep(500)
        waitForIdle()
        where() == TextRange(at)
    }
}

// Taps a button that sets the text of the focused field and, in the same turn of the main thread,
// with no frame between them, makes an edit of the keyboard: the composing region from start to
// end. Gboard takes the word at the cursor back for composing that way after a change of the
// text, and its edit can come just after such a tap, made on the text the field had before it.
// The edit goes in through an input connection of the field, as the keyboard's does.
fun <A : Activity> ComposeTestRule.tapUnderAKeyboardsEdit(activity: ActivityScenario<A>, button: SemanticsNodeInteraction, start: Int, end: Int) {
    val tap = checkNotNull(button.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
    // Checked back on the test thread: a failure on the main thread would take the app down.
    var connected = false
    var tapped = false
    var edited = false
    activity.onActivity { a ->
        val ic = a.window.decorView.findFocus()?.onCreateInputConnection(EditorInfo()) ?: return@onActivity
        connected = true
        tapped = tap()
        edited = ic.setComposingRegion(start, end)
    }
    assertTrue("an input connection: a field has the focus", connected)
    assertTrue("the button ran", tapped)
    assertTrue("the input connection took the edit", edited)
    waitForIdle()
}
