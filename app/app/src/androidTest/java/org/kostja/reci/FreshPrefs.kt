package org.kostja.reci

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotMutableState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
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
import org.kostja.reci.data.Tours
import org.kostja.reci.ui.ListDrafts
import org.kostja.reci.ui.SearchCache
import org.kostja.reci.ui.WIDE_SETTLED_MS
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The settings of a new install on the sr-ru deck. The dictionary in use goes over to sr-ru
// first: the settings name the deck it was loaded for, and once they say sr-ru a switch finds
// nothing to do and leaves the cards of the deck an earlier test class ended on.
// What the main screen shows over the cards is kept in the process, not in the settings: an
// offer of the lock card an earlier class left up would stay over every later screen, since a
// start does not look at the intro again while something is shown.
// The news of this version count as seen: with the progress of an earlier class the first start of
// the process would take the user for one from before the news, and tell them all.
fun freshPrefs(more: SharedPreferences.Editor.() -> Unit = {}) {
    Intro.showing.value = Intro.Show.NONE
    SearchCache.hits = null
    SearchCache.more = null
    if (Prefs.deck != "sr-ru") {
        val switched = CountDownLatch(1)
        Repo.switchDeck("sr-ru") { switched.countDown() }
        assertTrue("deck did not switch", switched.await(60, TimeUnit.SECONDS))
    }
    val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    ListDrafts.deleteTyped(ctx)
    ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().clear()
        .putString("ui_lang", "ru").putString("deck", "sr-ru").putString("whats_new_seen", BuildConfig.VERSION_NAME).also { it.more() }.commit()
    // A private library also retains the active course in the repository.
    if (Repo.categories != Prefs.categories) {
        Repo.setCategories(Prefs.categories)
        waitIo()
    } else if (Repo.exhausted.value) {
        Repo.resetPosition()
    }
}

// Waits for a card on the screen. The first card of a run comes in a cold process: on the local
// Android 17 emulator the first composition of the card held the main thread for seconds, and
// the first test once waited in vain for the 10 s the tests used to give it. A card that never
// comes still fails, after as long as a load of the dictionary may take.
fun ComposeTestRule.awaitCard() = waitUntil(60_000) { Repo.current() != null }

// A wide table brings its tour once it has kept its width for a while; a narrow one brings none.
fun ComposeTestRule.settleWideTable() {
    waitForIdle()
    mainClock.advanceTimeBy(2 * WIDE_SETTLED_MS)
    try {
        waitUntil(2 * WIDE_SETTLED_MS) { Tours.running.value != null }
    } catch (_: ComposeTimeoutException) {
    }
    waitForIdle()
}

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

// Notes into [written], with the time, and in the log under [tag], each text written into a
// state of the app: the text of a field, as a tap or the keyboard gives it, and other strings.
// The observer is called for writes made during a composition or a measure too, and there a plain
// read of the state would count as a read of that pass: a measure that writes a state, as a lazy
// list does each time, would then depend on its own write and run again and again, and Compose
// would never go idle. So the value is read unobserved.
fun watchTexts(written: MutableList<String>, tag: String): ObserverHandle = Snapshot.registerGlobalWriteObserver { state ->
    val value = runCatching {
        Snapshot.withoutReadObservation { (state as? SnapshotMutableState<*>)?.value }
    }.getOrNull()
    val line = when (value) {
        is TextFieldValue -> "'${value.text}' ${value.selection} composing ${value.composition}"
        is String -> "'$value'"
        else -> fieldText(value) ?: return@registerGlobalWriteObserver
    }
    written += "${SystemClock.uptimeMillis()} $line"
    Log.i(tag, "text written: $line")
}

// The text, cursor and composition of a TextFieldState, as the search field holds them: in a
// TextFieldCharSequence, a class internal to Compose, so its getters are found by name. Null for
// any other value.
private fun fieldText(value: Any?): String? {
    if (value?.javaClass?.name != "androidx.compose.foundation.text.input.TextFieldCharSequence") return null
    val packed = runCatching { value.javaClass.getMethod("getSelection-d9O1mEE").invoke(value) as Long }.getOrNull()
    val selection = packed?.let { TextRange(it.ushr(32).toInt(), it.toInt()) }
    val composition = runCatching { value.javaClass.getMethod("getComposition-MzsxiRA").invoke(value) }.getOrNull()
    return "'$value' $selection composing $composition"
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

// The point of the cursor at `at` in the text of a field's node, in the coordinates of the node.
fun SemanticsNodeInteraction.cursorPoint(at: Int): Offset {
    val layouts = mutableListOf<TextLayoutResult>()
    assertTrue("the field gives its layout", checkNotNull(fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action)(layouts))
    return layouts.single().getCursorRect(at).center
}

// A finger's tap at `point` of `view`, the compose root, as the screen sends it: down and up, the
// point on the screen, which the view takes in its own coordinates. Called on the main thread, it
// is handled before it returns, so a test can follow it with an edit of the keyboard in the same
// turn. Whether the view took both the down and the up: a tap that missed is told apart from a
// cursor that moved back.
fun tapView(view: View, point: Offset): Boolean {
    val at = IntArray(2).also { view.getLocationOnScreen(it) }
    val down = SystemClock.uptimeMillis()
    var handled = true
    for ((action, time) in listOf(MotionEvent.ACTION_DOWN to down, MotionEvent.ACTION_UP to down + 50)) {
        val props = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val coords = MotionEvent.PointerCoords().apply { x = point.x + at[0]; y = point.y + at[1]; pressure = 1f; size = 1f }
        val e = MotionEvent.obtain(down, time, action, 1, arrayOf(props), arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        e.offsetLocation(-at[0].toFloat(), -at[1].toFloat())
        try {
            handled = view.dispatchTouchEvent(e) && handled
        } finally {
            e.recycle()
        }
    }
    return handled
}
