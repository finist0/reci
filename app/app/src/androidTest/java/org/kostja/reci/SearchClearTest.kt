package org.kostja.reci

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotMutableState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.KeyboardLanguage
import org.kostja.reci.ui.MainActivity
import java.util.Collections

// The button that empties a search field: in the search, in a word list and in the reference.
// It is there only while the field has text; a tap empties the field, brings back what the screen
// shows without a query and leaves the focus in the field, so the keyboard stays up. The
// counterpart of web/tests/ui/search-clear.test.mjs; ./gradlew connectedDebugAndroidTest
// -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.SearchClearTest
@RunWith(AndroidJUnit4::class)
class SearchClearTest {
    private companion object {
        const val TAG = "SearchClearTest"
    }

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<MainActivity>

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        // A keyboard of no known language, and no row kept from a test before: an emptied field
        // then shows the row of the last letter typed. The keyboard of the device would decide
        // the row instead, the Latin one with the English Gboard of Android 17 on GitHub.
        KeyboardLanguage.source = { "" }
        KeyboardLanguage.last = ""
        activity = ActivityScenario.launch(MainActivity::class.java)
        compose.awaitCard()
    }

    @After
    fun close() = activity.close()

    // The texts written into the states of the app around a tap on the clear button, with the
    // time, in the log too: the text of a field, given by the tap or by the keyboard, and other
    // strings. If the tap leaves the text again, they tell why. No empty text: the tap never
    // reached the button's handler. An empty one and then the old text again: an edit of the
    // keyboard made on the old text brought it back.
    private val written = Collections.synchronizedList(mutableListOf<String>())

    // The observer is called for writes made during a composition or a measure too, and
    // there a plain read of the state would count as a read of that pass: a measure that
    // writes a state, as a lazy list does each time, would then depend on its own write and
    // run again and again, and Compose would never go idle. So the value is read unobserved.
    private fun watchTexts(): ObserverHandle = Snapshot.registerGlobalWriteObserver { state ->
        val value = runCatching {
            Snapshot.withoutReadObservation { (state as? SnapshotMutableState<*>)?.value }
        }.getOrNull()
        val line = when (value) {
            is TextFieldValue -> "'${value.text}' ${value.selection} composing ${value.composition}"
            is String -> "'$value'"
            else -> return@registerGlobalWriteObserver
        }
        written += "${SystemClock.uptimeMillis()} $line"
        Log.i(TAG, "text written: $line")
    }

    // Taps the clear button: the field is empty and keeps the focus.
    private fun tapClear() {
        written.clear()
        val texts = watchTexts()
        try {
            Log.i(TAG, "tapping the clear button at ${SystemClock.uptimeMillis()}")
            clear.performClick()
            Log.i(TAG, "tapped the clear button at ${SystemClock.uptimeMillis()}")
            compose.waitForIdle()
            field.assertIsFocused().assert(empty)
        } catch (e: AssertionError) {
            throw AssertionError("${e.message}\nThe texts written since the tap: ${written.toList()}", e)
        } finally {
            texts.dispose()
        }
    }

    private val field get() = compose.onNode(hasSetTextAction())
    private val clear get() = compose.onNodeWithContentDescription("Очистить")
    private fun noClear() = compose.onAllNodesWithContentDescription("Очистить").assertCountEquals(0)
    // The text alone: a keyboard may take the word at the cursor back for composing, and the
    // field then underlines it, a style the node's text carries.
    private fun text(s: String) = SemanticsMatcher("the text is '$s'") { it.config.getOrNull(SemanticsProperties.EditableText)?.text == s }
    private val empty = text("")

    // The rows the list on screen has composed, each as the text TalkBack reads for it.
    private fun rows(): List<String> = compose.onNode(hasScrollToIndexAction()).onChildren().fetchSemanticsNodes()
        .map { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text } }

    private fun box(node: SemanticsNodeInteraction): DpRect = node.getUnclippedBoundsInRoot()
    private fun DpRect.rect() = Rect(left.value, top.value, right.value, bottom.value)

    // A 48dp target, a button for TalkBack, inside the screen.
    private fun checkButton() {
        clear.assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val b = box(clear)
        assertEquals(48f, (b.right - b.left).value, 0.5f)
        assertEquals(48f, (b.bottom - b.top).value, 0.5f)
        val screen = box(compose.onRoot())
        assertTrue("the button is on the screen: $b", b.right <= screen.right && b.left >= screen.left)
        assertTrue("the button stands after the text", b.left >= box(field).right - 0.5.dp)
    }

    @Test
    fun theSearchFieldIsClearedAndKeepsTheFocus() {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.waitForIdle()
        noClear()
        field.performTextInput("ку")
        compose.waitForIdle()
        checkButton()
        assertTrue(rows().isNotEmpty())
        // Clear of the icon that pulls out the letters, which is in the row below.
        val toggle = box(compose.onNodeWithContentDescription("Скрыть буквы"))
        assertFalse("the button does not cover the letters icon", box(clear).rect().overlaps(toggle.rect()))
        assertTrue(Prefs.searchKeys)

        tapClear()
        noClear()
        assertEquals("no results, as before typing", emptyList<String>(), rows())
        // The letters stay out, and a letter still goes in.
        assertTrue(Prefs.searchKeys)
        compose.onNodeWithContentDescription("Скрыть буквы").assertIsDisplayed()
        compose.onNodeWithTag("letter:ћ").performClick()
        compose.waitForIdle()
        field.assertIsFocused().assert(text("ћ"))
        clear.assertIsDisplayed()
    }

    @Test
    fun aClearedSearchByTranslationShowsNoResults() {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.onNodeWithContentDescription("Русский → Сербский").performClick()
        compose.waitForIdle()
        noClear()
        field.performTextInput("дом")
        compose.waitForIdle()
        checkButton()
        assertTrue(rows().isNotEmpty())
        tapClear()
        noClear()
        assertEquals(emptyList<String>(), rows())
    }

    // Gboard takes the word at the cursor back for composing after a change of the text, and
    // that edit can come just after a tap on the clear button, before the field has the empty
    // text. Made on the old text, taken it would bring the word back. Here it comes in the same
    // turn of the main thread as the tap. The region is not the whole word: Gboard may have
    // set that one already, and the same region again would change nothing.
    @Test
    fun aKeyboardsEditOnTheTextBeforeTheTapLeavesTheFieldEmpty() {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.onNodeWithContentDescription("Русский → Сербский").performClick()
        compose.waitForIdle()
        field.performTextInput("дом")
        compose.waitForIdle()
        assertTrue(rows().isNotEmpty())
        compose.tapUnderAKeyboardsEdit(activity, clear, 0, 2)
        field.assertIsFocused().assert(empty)
        noClear()
        assertEquals(emptyList<String>(), rows())
        // Typed text goes in again.
        field.performTextInput("кот")
        compose.waitForIdle()
        field.assert(text("кот"))
        clear.assertIsDisplayed()
    }

    @Test
    fun aWordListComesBackWhole() {
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.onNodeWithText("Что учим").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Список слов")[0].performClick()
        compose.waitForIdle()
        noClear()
        // Taken with the keyboard up, as it stays after the clear: it leaves fewer rows on screen.
        field.performClick()
        compose.waitForIdle()
        val all = rows().take(3)
        assertTrue(all.isNotEmpty())
        field.performTextInput("ку")
        compose.waitForIdle()
        checkButton()
        assertNotEquals("the query filters the list", all, rows().take(3))

        tapClear()
        noClear()
        assertEquals("the whole list is back", all, rows().take(3))
    }

    @Test
    fun theReferenceTabComesBackWhole() {
        compose.onNodeWithContentDescription("Грамматика").performClick()
        compose.waitForIdle()
        val phrases = Repo.words.count { it.pos == "phrase" }
        compose.onNodeWithText("Выражения · $phrases").performScrollTo().performClick()
        compose.waitForIdle()
        noClear()
        // Taken with the keyboard up, as it stays after the clear: it leaves fewer rows on screen.
        field.performClick()
        compose.waitForIdle()
        val all = rows().take(3)
        assertTrue(all.size > 1)
        field.performTextInput("мачка ти")
        compose.waitForIdle()
        checkButton()
        assertEquals(1, rows().size)

        tapClear()
        noClear()
        assertEquals("every phrase is back", all, rows().take(3))

        // Another tab starts with an empty field and no button.
        field.performTextInput("мачка")
        compose.onNodeWithText("Похожие", substring = true).performScrollTo().performClick()
        compose.waitForIdle()
        field.assert(empty)
        noClear()
    }

    // From a hardware keyboard Tab takes the focus to the button and Enter presses it. The button
    // goes with the text, so the field must take the focus back by itself.
    @OptIn(ExperimentalTestApi::class)
    private fun clearFromTheKeyboard(text: String) {
        field.performTextInput(text)
        compose.waitForIdle()
        // A key of a real keyboard takes the window out of touch mode, and only then does the
        // button take the focus; keys sent to the compose root do not, so the test does it, the
        // way the window does on such a key. Instrumentation.setInTouchMode() would not do: on
        // Android 9 it only sets the value new windows start with, and the shown one stays in
        // touch mode. The focused view is the compose root, which keeps its focus.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        activity.onActivity { checkNotNull(it.window.decorView.findFocus()).requestFocusFromTouch() }
        try {
            compose.waitForIdle()
            field.performKeyInput { pressKey(Key.Tab) }
            compose.waitForIdle()
            clear.assertIsFocused()
            clear.performKeyInput { pressKey(Key.Enter) }
            compose.waitForIdle()
            noClear()
            field.assertIsFocused().assert(empty)
        } finally {
            // Leaving touch mode set the value new windows start with: the next test must
            // start in touch mode.
            instrumentation.setInTouchMode(true)
        }
    }

    @Test
    fun theSearchTakesTheFocusBackFromTheKeyboardsPress() {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.waitForIdle()
        clearFromTheKeyboard("ку")
    }

    @Test
    fun aWordListTakesTheFocusBackFromTheKeyboardsPress() {
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.onNodeWithText("Что учим").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Список слов")[0].performClick()
        compose.waitForIdle()
        clearFromTheKeyboard("ку")
    }

    @Test
    fun theReferenceTakesTheFocusBackFromTheKeyboardsPress() {
        compose.onNodeWithContentDescription("Грамматика").performClick()
        compose.waitForIdle()
        val phrases = Repo.words.count { it.pos == "phrase" }
        compose.onNodeWithText("Выражения · $phrases").performScrollTo().performClick()
        compose.waitForIdle()
        clearFromTheKeyboard("мачка")
    }
}
