package org.kostja.reci

import android.view.inputmethod.EditorInfo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.SearchCore
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.KeyboardLanguage
import org.kostja.reci.ui.AppActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The letters of the search a phone keyboard lacks: they slide in from the right and away again,
// the results making room below them, and the search opens as it was left. The counterpart of
// web/tests/ui/search-keys.test.mjs; ./gradlew connectedDebugAndroidTest
// -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.SearchKeysTest
@RunWith(AndroidJUnit4::class)
class SearchKeysTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<AppActivity>

    private fun launch() {
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.awaitCard()
    }

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        // The rows follow the letters typed, as with a keyboard of no known language.
        KeyboardLanguage.source = { "" }
        KeyboardLanguage.last = ""
        launch()
    }

    @After
    fun close() = activity.close()

    private fun openSearch() {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.waitForIdle()
    }

    private val field get() = compose.onNode(hasSetTextAction())
    private val hide get() = compose.onNodeWithContentDescription("Скрыть буквы")
    private val show get() = compose.onNodeWithContentDescription("Показать буквы")
    private fun bounds(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot()
    private fun chip(label: String) = compose.onNodeWithContentDescription(label).getUnclippedBoundsInRoot()

    // The first Serbian word the search lists for a query.
    private fun firstWord(q: String): String {
        val ix = SearchCore.index(Decks.current, Repo.words, Grammar.topics)
        val hit = SearchCore.run(listOf(ix), SearchCore.Settings(learn = "sr"), q).first { it.lang == "sr" && it.type == "words" }.hits.first()
        return Prefs.primary(Repo.word(hit.removePrefix("sr-ru:"))!!.cyr)
    }
    private fun toggle() = compose.onNode(hasContentDescription("Скрыть буквы") or hasContentDescription("Показать буквы"))
        .getUnclippedBoundsInRoot()

    // TalkBack hears whether the letters are out.
    private fun state(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    @Test
    fun aFreshInstallOpensOnWordsWithTheLettersOut() {
        openSearch()
        hide.assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(state("Развёрнуто"))
        // A 48dp target around the 36dp circle.
        val target = toggle()
        assertEquals(48f, target.width.value, 0.5f)
        assertEquals(48f, target.height.value, 0.5f)
        compose.onAllNodesWithContentDescription("Показать буквы").assertCountEquals(0)
        for (letter in listOf("ђ", "ј", "љ", "њ", "ћ", "џ", "č", "ć", "đ", "š", "ž")) {
            compose.onAllNodesWithTag("letter:$letter").assertCountEquals(1)
        }
        compose.onNodeWithText("${Decks.wordHint} / ${Decks.meaningHint}").assertIsDisplayed()

        // The chips stay put as the icon goes with the translations and comes back.
        val chips = { listOf(chip("Оба направления"), chip("Русский → Сербский")) }
        val start = chips()
        compose.onNodeWithContentDescription("Русский → Сербский").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Скрыть буквы").assertCountEquals(0)
        assertEquals(start, chips())
        compose.onNodeWithContentDescription("Оба направления").performClick()
        compose.waitForIdle()
        hide.assertIsDisplayed()
        assertEquals(start, chips())
    }

    @Test
    fun theLettersSlideAwayAndBackTheResultsMakingRoomBelowThem() {
        openSearch()
        field.performTextInput("ку")
        compose.waitForIdle()
        val first = firstWord("ку")
        val fixed = { listOf(chip("Оба направления"), chip("Русский → Сербский"), toggle()) }
        val start = fixed()
        val keys = compose.onNodeWithTag("searchKeys").getUnclippedBoundsInRoot()
        val out = bounds(first)
        assertTrue("the first result is below the letters", out.top >= keys.bottom)

        compose.mainClock.autoAdvance = false
        hide.performClick()
        compose.mainClock.advanceTimeBy(100)
        val half = bounds(first)
        assertTrue("the results glide: ${half.top}", half.top < out.top && half.top > out.top - keys.height)
        assertEquals("halfway the chips and the icon stay", start, fixed())
        compose.mainClock.advanceTimeBy(1000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        // Hidden, nothing of them is left to focus or to tap.
        compose.onAllNodesWithTag("searchKeys").assertCountEquals(0)
        compose.onAllNodesWithTag("letter:ћ").assertCountEquals(0)
        assertEquals(start, fixed())
        // But for the pixel the list keeps of them.
        assertEquals((out.top - keys.height).value, bounds(first).top.value, 1f)
        show.assertIsDisplayed().assert(state("Свёрнуто"))
        field.assertIsFocused().assert(hasText("ку"))
        assertEquals(false, Prefs.searchKeys)

        show.performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("letter:ћ").assertIsDisplayed()
        assertEquals(start, fixed())
        assertEquals(out, bounds(first))
        hide.assertIsDisplayed()
        field.assertIsFocused()
        assertEquals(true, Prefs.searchKeys)
    }

    @Test
    fun theFirstResultOpensWithTheLettersOutAndWithThemHidden() {
        for (out in listOf(true, false)) {
            openSearch()
            if (!out) hide.performClick()
            field.performTextInput("кућа")
            compose.waitForIdle()
            val row = compose.onAllNodesWithText("кућа")[1].assertIsDisplayed()
            val area = compose.onNode(hasScrollToIndexAction()).getUnclippedBoundsInRoot()
            val r = row.getUnclippedBoundsInRoot()
            assertTrue("the first result is whole: $r in $area", r.top >= area.top && r.bottom <= area.bottom)
            row.performClick()
            compose.waitForIdle()
            compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
            // Back to the search, then to the cards.
            repeat(2) {
                compose.onAllNodesWithContentDescription("Назад")[0].performClick()
                compose.waitForIdle()
            }
        }
    }

    @Test
    fun aLetterStillGoesInAtTheCursorAfterTheLettersCameBack() {
        openSearch()
        field.performTextInput("куа")
        hide.performClick()
        show.performClick()
        field.performTextInputSelection(TextRange(2))
        compose.onNodeWithTag("letter:ћ").performClick()
        field.assert(hasText("кућа")).assertIsFocused()
    }

    // The cursor moved by the keyboard, and in the same turn of the main thread, before the field
    // composes again, an edit of the keyboard: a region of the word taken for composing, not the
    // whole word, which Gboard may have taken already. The cursor stays, and a letter goes in at it.
    @Test
    fun aKeyboardsEditJustAfterTheCursorMovedKeepsTheCursor() {
        openSearch()
        field.performTextInput("куа")
        compose.waitForIdle()
        var edited = false
        activity.onActivity { a ->
            val ic = a.window.decorView.findFocus()?.onCreateInputConnection(EditorInfo()) ?: return@onActivity
            edited = ic.setSelection(2, 2) && ic.setComposingRegion(0, 2)
        }
        assertTrue("an input connection of the focused field took both edits", edited)
        compose.waitForIdle()
        assertEquals(TextRange(2), field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        compose.onNodeWithTag("letter:ћ").performClick()
        field.assert(hasText("кућа")).assertIsFocused()
    }

    // The text before the cursor an input connection of the focused field gives: what the
    // keyboard sees of it.
    private fun beforeTheCursor(): String {
        var before: CharSequence? = null
        activity.onActivity { a -> before = a.window.decorView.findFocus()?.onCreateInputConnection(EditorInfo())?.getTextBeforeCursor(10, 0) }
        return checkNotNull(before) { "an input connection of the focused field" }.toString()
    }

    // A tap into the word puts the cursor where it came down, and typed text goes in there: a
    // real tap on the screen, not the SetSelection action, and the text through an input
    // connection of the field, as a keyboard types it.
    @Test
    fun aTapIntoTheWordPutsTheCursorThereAndTypingGoesInAtIt() {
        openSearch()
        field.performTextInput("куа")
        compose.waitForIdle()
        field.performTouchInput { click(field.cursorPoint(2)) }
        compose.waitForIdle()
        assertEquals(TextRange(2), field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        assertEquals("the keyboard sees the cursor the tap put", "ку", beforeTheCursor())
        var typed = false
        activity.onActivity { a ->
            val ic = a.window.decorView.findFocus()?.onCreateInputConnection(EditorInfo()) ?: return@onActivity
            // A keyboard lets go of the word it composed and types the letter.
            typed = ic.finishComposingText() && ic.commitText("ћ", 1)
        }
        assertTrue("an input connection of the focused field took the letter", typed)
        compose.waitForIdle()
        field.assert(hasText("кућа")).assertIsFocused()
        assertEquals(TextRange(3), field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
    }

    // A tap into the word and, in the same turn of the main thread, before the field composes
    // again, an edit of the keyboard: a region of the word taken for composing, as Gboard does
    // after a change. The field held its own buffer for the keyboard before and took a tap's
    // cursor into it only at the next frame; the edit then put the cursor back at the end. The
    // cursor stays where the tap put it, and a letter goes in at it.
    @Test
    fun aKeyboardsEditJustAfterATapKeepsTheCursorTheTapPut() {
        openSearch()
        field.performTextInput("куа")
        compose.waitForIdle()
        val node = field.fetchSemanticsNode()
        val point = node.positionInRoot + field.cursorPoint(2)
        var tapped = false
        var seen: CharSequence? = null
        var edited = false
        activity.onActivity { a ->
            val view = a.window.decorView.findFocus() ?: return@onActivity
            val ic = view.onCreateInputConnection(EditorInfo()) ?: return@onActivity
            tapped = tapView(view, point)
            seen = ic.getTextBeforeCursor(10, 0)
            edited = ic.setComposingRegion(0, 2)
        }
        assertTrue("the field took the tap", tapped)
        assertTrue("an input connection of the focused field took the edit", edited)
        assertEquals("the keyboard sees the cursor the tap put, in the same turn", "ку", seen.toString())
        compose.waitForIdle()
        assertEquals(TextRange(2), field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        compose.onNodeWithTag("letter:ћ").performClick()
        field.assert(hasText("кућа")).assertIsFocused()
    }

    // The same with the SetSelection action, as TalkBack moves the cursor: on the field of a
    // TextFieldValue these steps put the letter at the end of the word.
    @Test
    fun aKeyboardsEditJustAfterTheSetSelectionActionKeepsTheCursor() {
        openSearch()
        field.performTextInput("куа")
        compose.waitForIdle()
        val select = checkNotNull(field.fetchSemanticsNode().config[SemanticsActions.SetSelection].action)
        var selected = false
        var seen: CharSequence? = null
        var edited = false
        activity.onActivity { a ->
            val ic = a.window.decorView.findFocus()?.onCreateInputConnection(EditorInfo()) ?: return@onActivity
            selected = select(2, 2, false)
            seen = ic.getTextBeforeCursor(10, 0)
            edited = ic.setComposingRegion(0, 2)
        }
        assertTrue("the field took the cursor", selected)
        assertTrue("an input connection of the focused field took the edit", edited)
        assertEquals("the keyboard sees the cursor the action put, in the same turn", "ку", seen.toString())
        compose.waitForIdle()
        assertEquals(TextRange(2), field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        compose.onNodeWithTag("letter:ћ").performClick()
        field.assert(hasText("кућа")).assertIsFocused()
    }

    // An edit of the keyboard made on the text before a tap on a letter, coming in before the
    // field has the letter, as Gboard's taking the word at the cursor back for composing can:
    // taken, it would take the letter away again. The region is not the whole word, which
    // Gboard may have set already.
    @Test
    fun aKeyboardsEditOnTheTextBeforeTheTapKeepsTheLetter() {
        openSearch()
        field.performTextInput("ку")
        compose.waitForIdle()
        compose.tapUnderAKeyboardsEdit(activity, compose.onNodeWithTag("letter:ћ"), 0, 1)
        field.assert(hasText("кућ")).assertIsFocused()
        // Typed text goes in after it.
        field.performTextInput("а")
        field.assert(hasText("кућа"))
    }

    @Test
    fun theSearchIsAsLeftAfterARestart() {
        openSearch()
        hide.performClick()
        compose.onNodeWithContentDescription("Русский → Сербский").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag("letter:ћ").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("Показать буквы").assertCountEquals(0)

        activity.close()
        launch()
        openSearch()
        // Translations are looked for: the hint says so and there are no letters.
        compose.onNodeWithText(Decks.meaningHint).assertIsDisplayed()
        compose.onAllNodesWithTag("letter:ћ").assertCountEquals(0)
        // «Перевод»: the Serbian card is found by its translation.
        compose.onNodeWithContentDescription("Перевод: искать и в переводах, примерах и тексте статей").performScrollTo().performClick()
        field.performTextInput("кошка")
        // The headword of the Serbian card: the card «кошка» of ru-sr, searched along, may show
        // «мачка» as its meaning once its deck is in. The tag of the headword is on its own node,
        // not on the row it merges into: the tree is the unmerged one. The list is scrolled to
        // the card, wherever its section comes.
        val card = hasTestTag("hitWord") and hasText(Prefs.primary("мачка"))
        compose.waitUntil(10_000) { runCatching { compose.onNode(hasScrollToIndexAction(), useUnmergedTree = true).performScrollToNode(card) }.isSuccess }
        compose.onNode(card, useUnmergedTree = true).assertIsDisplayed()

        // Translations in between leave the letters as they were.
        compose.onNodeWithContentDescription("Оба направления").performClick()
        compose.waitForIdle()
        show.assertIsDisplayed()
        compose.onAllNodesWithTag("letter:ћ").assertCountEquals(0)
        show.performClick()

        activity.close()
        launch()
        openSearch()
        compose.onNodeWithText("${Decks.wordHint} / ${Decks.meaningHint}").assertIsDisplayed()
        compose.onNodeWithTag("letter:ћ").assertIsDisplayed()
        hide.assertIsDisplayed()
    }

    // The prefs written from elsewhere, as an imported progress file does: the open search
    // redraws with them.
    @Test
    fun theOpenSearchRedrawsWithTheChangedPrefs() {
        openSearch()
        compose.onNodeWithTag("letter:ћ").assertIsDisplayed()
        compose.runOnUiThread { Prefs.searchKeys = false }
        compose.waitForIdle()
        compose.onAllNodesWithTag("letter:ћ").assertCountEquals(0)
        show.assertIsDisplayed()
        compose.runOnUiThread { Prefs.searchDir = "ru" }
        compose.waitForIdle()
        compose.onNodeWithText(Decks.meaningHint).assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Показать буквы").assertCountEquals(0)
        compose.runOnUiThread {
            Prefs.searchDir = ""
            Prefs.searchKeys = true
        }
        compose.waitForIdle()
        compose.onNodeWithText("${Decks.wordHint} / ${Decks.meaningHint}").assertIsDisplayed()
        compose.onNodeWithTag("letter:ћ").assertIsDisplayed()
        hide.assertIsDisplayed()
    }

    // The letters stay at the top while the results scroll under them; at the top of the list
    // nothing is under them, and the last result comes out whole below them.
    @Test
    fun theLettersStayOverTheResultsThatScrollUnderThem() {
        openSearch()
        field.performTextInput("к")
        // The deck of the other direction comes in on its own time, and its hits put the list
        // back at the top. The number found is told once every deck searched is in.
        compose.waitUntil(30_000) {
            compose.onAllNodesWithTag("searchLive").fetchSemanticsNodes().firstOrNull()?.config
                ?.getOrNull(SemanticsProperties.Text)?.any { it.text.isNotEmpty() } == true
        }
        compose.waitForIdle()
        val panel = compose.onNodeWithTag("searchKeys")
        val rest = panel.getUnclippedBoundsInRoot()
        val rows = { compose.onAllNodesWithTag("hitWord", useUnmergedTree = true) }
        // The rows of one moment: the keyboard may come up meanwhile and leave fewer.
        val under = {
            val letters = panel.fetchSemanticsNode().let { it.positionInRoot.y..it.positionInRoot.y + it.size.height }
            rows().fetchSemanticsNodes().count { it.positionInRoot.y < letters.endInclusive && it.positionInRoot.y + it.size.height > letters.start }
        }
        assertTrue("enough results to scroll", rows().fetchSemanticsNodes().size > 3)
        assertEquals("at the top nothing is under the letters", 0, under())

        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(20)
        compose.waitForIdle()
        assertEquals("the letters stay where they were", rest, panel.getUnclippedBoundsInRoot())
        assertTrue("results pass under the letters", under() > 0)
        // A tap beside the letters stays with them: the search stays open.
        panel.performTouchInput { click(Offset(2f, height / 2f)) }
        compose.waitForIdle()
        field.assertExists()
        compose.onNodeWithTag("letter:ћ").performClick()
        compose.waitForIdle()
        field.assert(hasText("кћ"))
    }

    // The keyboard of the emulator may not come up at all: what the search does with the choice it
    // remembers is checked, by the focus, which is what brings the keyboard.
    @Test
    fun aKeyboardPutAwayStaysAwayUntilTheIconOrTheFieldIsTapped() {
        val hardware = KeyboardLanguage.hardware
        try {
            KeyboardLanguage.hardware = { false }
            compose.runOnUiThread { Prefs.searchIme = false }
            openSearch()
            field.assertIsNotFocused()
            // A letter goes in and calls no keyboard; the icon does.
            compose.onNodeWithTag("letter:ћ").performClick()
            compose.waitForIdle()
            field.assert(hasText("ћ"))
            field.assertIsNotFocused()
            hide.performClick()
            compose.waitForIdle()
            field.assertIsFocused()
            compose.onAllNodesWithContentDescription("Назад")[0].performClick()
            compose.waitForIdle()
            // With keys to type on, nothing covers the screen and typing needs the focus.
            KeyboardLanguage.hardware = { true }
            compose.runOnUiThread { Prefs.searchIme = false }
            openSearch()
            field.assertIsFocused()
        } finally {
            KeyboardLanguage.hardware = hardware
        }
    }

    @Test
    fun aDeckLearningRussianHasARowOfItsLettersWhichStaysWhateverIsTyped() {
        val icons = { compose.onAllNodes(hasContentDescription("Скрыть буквы") or hasContentDescription("Показать буквы")) }
        openSearch()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        compose.onNodeWithContentDescription("Оба направления").assertIsDisplayed()
        icons().assertCountEquals(1)
        compose.onAllNodesWithTag("searchKeys").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("Назад")[0].performClick()
        compose.waitForIdle()

        val switched = CountDownLatch(1)
        Repo.switchDeck("ru-sr") { switched.countDown() }
        assertTrue("deck did not switch", switched.await(60, TimeUnit.SECONDS))
        compose.waitForIdle()
        openSearch()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        compose.onNodeWithContentDescription("Оба направления").assertIsDisplayed()
        icons().assertCountEquals(1)
        val row = compose.onNodeWithTag("letters:кириллица")
        row.assertIsDisplayed()
        compose.onAllNodesWithTag("letter:ћ").assertCountEquals(0)
        // Latin letters find the Russian word; the row stays, though they are of another alphabet.
        field.performTextInput("jabloko")
        compose.waitUntil(30_000) {
            compose.onAllNodes(hasTestTag("hitWord") and hasText("яблоко"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        row.assertIsDisplayed()
        field.performTextClearance()
        compose.onNodeWithTag("letter:я").performScrollTo().performClick()
        field.assert(hasText("я"))
        row.assertIsDisplayed()
        // A Serbian query is not of the language learned: no letters for it.
        compose.onNodeWithContentDescription("Сербский → Русский").performClick()
        compose.waitForIdle()
        icons().assertCountEquals(0)
        compose.onAllNodesWithTag("searchKeys").assertCountEquals(0)
    }
}
