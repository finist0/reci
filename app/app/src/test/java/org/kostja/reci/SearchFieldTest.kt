package org.kostja.reci

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.ui.SearchInput
import org.kostja.reci.ui.typeAtCursor
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The field of the search on the JVM: ./gradlew testDebugUnitTest --tests '*SearchFieldTest'.
// Gboard takes the word at the cursor back for composing a fraction of a second after a change
// of the text. Here that edit comes through an input connection of the field in the same turn of
// the main thread as a tap, the SetSelection action, the clear button or a letter, with no frame
// between them: the cursor and the text they set stay. SearchKeysTest and SearchClearTest do the
// same on a device, in the whole search screen.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
// The text is laid out with real fonts: without them the Cyrillic letters have no width, and a tap
// cannot be aimed between two of them.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchFieldTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val query = TextFieldState()
    private val field get() = compose.onNodeWithTag("query")

    // The field with "куа" typed, the cursor at its end.
    @Before
    fun type() {
        compose.setContent { SearchInput(query, Modifier.fillMaxWidth().testTag("query")) }
        field.performTextInput("куа")
        compose.waitForIdle()
        assertEquals(TextRange(3), query.selection)
    }

    // The point of the cursor at `at` in the text, in the coordinates of the compose root.
    private fun cursorPoint(at: Int): Offset {
        val node = field.fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        assertTrue("the field gives its layout", checkNotNull(node.config[SemanticsActions.GetTextLayoutResult].action)(layouts))
        return node.positionInRoot + layouts.single().getCursorRect(at).center
    }

    // A finger's tap at `point` of `view`, the compose root: down and up, as the screen sends them.
    // Whether the view took both.
    private fun tap(view: View, point: Offset): Boolean {
        // The screen gives the point on the screen; the view takes it in its own coordinates.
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

    // Runs `act` and then the keyboard's edit, the region from 0 to `end` taken for composing, in
    // one turn of the main thread. `act` gets the focused view, the compose root. Returns the text
    // before the cursor an input connection of the field gives after `act`: what the keyboard sees.
    private fun underAKeyboardsEdit(end: Int, act: (View) -> Unit): String {
        var before: CharSequence? = null
        var edited = false
        compose.runOnUiThread {
            val view = checkNotNull(compose.activity.window.decorView.findFocus()) { "a focused view" }
            val ic = checkNotNull(view.onCreateInputConnection(EditorInfo())) { "an input connection of the field" }
            act(view)
            before = ic.getTextBeforeCursor(10, 0)
            edited = ic.setComposingRegion(0, end)
        }
        assertTrue("the input connection took the edit", edited)
        compose.waitForIdle()
        return before.toString()
    }

    // Types `text` at the cursor, as a keyboard does once it lets go of the word it composed.
    private fun commit(text: String) {
        var done = false
        compose.runOnUiThread {
            val ic = checkNotNull(compose.activity.window.decorView.findFocus()?.onCreateInputConnection(EditorInfo()))
            done = ic.finishComposingText() && ic.commitText(text, 1)
        }
        assertTrue("the input connection took the text", done)
        compose.waitForIdle()
    }

    @Test
    fun aKeyboardsEditJustAfterATapKeepsTheCursorTheTapPut() {
        val point = cursorPoint(2)
        val seen = underAKeyboardsEdit(2) { view -> assertTrue("the field took the tap", tap(view, point)) }
        assertEquals("the keyboard sees the cursor the tap put", "ку", seen)
        assertEquals(TextRange(2), query.selection)
        commit("ћ")
        assertEquals("кућа", query.text.toString())
        assertEquals(TextRange(3), query.selection)
    }

    @Test
    fun aKeyboardsEditJustAfterTheSetSelectionActionKeepsTheCursor() {
        val select = checkNotNull(field.fetchSemanticsNode().config[SemanticsActions.SetSelection].action)
        val seen = underAKeyboardsEdit(2) { assertTrue(select(2, 2, false)) }
        assertEquals("ку", seen)
        assertEquals(TextRange(2), query.selection)
        commit("ћ")
        assertEquals("кућа", query.text.toString())
    }

    @Test
    fun aKeyboardsEditOnTheTextBeforeAClearLeavesTheFieldEmpty() {
        val seen = underAKeyboardsEdit(2) { query.clearText() }
        assertEquals("", seen)
        assertEquals("", query.text.toString())
        commit("кот")
        assertEquals("кот", query.text.toString())
    }

    @Test
    fun aKeyboardsEditOnTheTextBeforeALetterKeepsTheLetterAndTheCursorAfterIt() {
        query.edit { selection = TextRange(2) }
        compose.waitForIdle()
        val seen = underAKeyboardsEdit(1) { query.typeAtCursor("ћ") }
        assertEquals("кућ", seen)
        assertEquals("кућа", query.text.toString())
        assertEquals(TextRange(3), query.selection)
    }

    @Test
    fun aLetterTakesThePlaceOfTheTextSelected() {
        query.edit { selection = TextRange(1, 3) }
        query.typeAtCursor("ућа")
        assertEquals("кућа", query.text.toString())
        assertEquals(TextRange(4), query.selection)
        query.edit { selection = TextRange(0) }
        query.typeAtCursor("ш")
        assertEquals("шкућа", query.text.toString())
        assertEquals(TextRange(1), query.selection)
    }
}
