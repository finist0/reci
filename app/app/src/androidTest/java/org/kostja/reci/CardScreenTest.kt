package org.kostja.reci

import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextRange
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
import org.kostja.reci.data.Accents
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.kostja.reci.data.Word
import org.kostja.reci.data.WordJson
import org.kostja.reci.data.t
import org.kostja.reci.lock.LockActivity
import org.kostja.reci.ui.AppActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// UI tests of the card screen on a device or emulator: ./gradlew connectedDebugAndroidTest.
// The rules themselves are covered by LearningScenariosTest; these check what the user sees.
@RunWith(AndroidJUnit4::class)
class CardScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<AppActivity>

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.awaitCard()
    }

    @After
    fun close() = activity.close()

    private fun current() = Repo.current()!!.key

    // A word whose tap says it aloud, as a screen reader announces the tap.
    private val saysAloud = SemanticsMatcher("a tap says the word") { it.config.getOrNull(SemanticsActions.OnClick)?.label == t("Произнести") }

    private fun withoutReference(f: () -> Unit) {
        Decks.allOverride = Decks.all.map { if (it.id == "sr-en") it.copy(grammar = "") else it }
        try {
            f()
        } finally {
            val back = CountDownLatch(1)
            Repo.switchDeck("sr-ru") { back.countDown() }
            assertTrue("deck did not switch back", back.await(60, TimeUnit.SECONDS))
            Decks.allOverride = null
        }
    }

    private fun known() = Repo.words.count { Repo.progress(it).state == State.KNOWN }

    @Test
    fun opensOnTheMostFrequentWordOfTheDefaultLevels() {
        assertEquals(Repo.words.first { it.level == 3 || it.level == 4 }.key, current())
    }

    @Test
    fun longPressOnKnowShowsToastMovesOnAndCanBeUndone() {
        val first = current()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Знаю").performTouchInput { longClick() }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Слово отмечено выученным").assertIsDisplayed()
        assertNotEquals(first, current())
        assertEquals(1, known())
        compose.mainClock.advanceTimeBy(3000)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Слово отмечено выученным").assertDoesNotExist()

        compose.onNodeWithContentDescription("Предыдущее слово").performClick()
        compose.waitForIdle()
        assertEquals(first, current())
        assertEquals(State.KNOWN, Repo.answerOf(Repo.current()!!))
        compose.onNodeWithText("Не знаю").performClick()
        compose.waitForIdle()
        assertEquals(0, known())
    }

    @Test
    fun longPressOnADueCheckSaysTheCheckPassed() {
        val first = current()
        compose.onNodeWithText("Знаю").performTouchInput { longClick() }
        compose.waitForIdle()
        val later = System.currentTimeMillis() + 22 * 24 * 60 * 60 * 1000L
        Repo.now = { later }
        try {
            repeat(8) {
                if (current() != first) {
                    compose.onNodeWithText("Дальше").performClick()
                    compose.waitForIdle()
                }
            }
            assertEquals(first, current())
            compose.mainClock.autoAdvance = false
            compose.onNodeWithText("Знаю").performTouchInput { longClick() }
            compose.mainClock.advanceTimeBy(500)
            compose.onNodeWithText("Проверка пройдена").assertIsDisplayed()
            compose.mainClock.autoAdvance = true
            assertEquals(1, Repo.progress(Repo.word(first)!!).step)
        } finally {
            Repo.now = System::currentTimeMillis
        }
    }

    @Test
    fun anAnswerCanBeChangedWithTaps() {
        val w = Repo.current()!!
        compose.onNodeWithText("Знаю").performClick()
        compose.waitForIdle()
        assertEquals(State.KNOWN, Repo.answerOf(w))
        compose.onNodeWithText("Не знаю").performClick()
        compose.waitForIdle()
        assertEquals(State.DONT_KNOW, Repo.answerOf(w))
        assertEquals(Repo.INTRO, Repo.progress(w).phase)
    }

    private fun longClickLabel(label: String?) = SemanticsMatcher("hold named $label") {
        val action = it.config.getOrNull(SemanticsActions.OnLongClick)
        if (label == null) action == null else action?.label == label
    }

    // TalkBack offers every hold as a named action that does what the hold does.
    @Test
    fun everyHoldIsANamedActionForTalkBack() {
        val know = compose.onNode(hasText("Знаю") and hasClickAction())
        know.assert(longClickLabel("Отметить выученным"))
        know.performClick()
        compose.onNodeWithText("Дальше").performClick()
        compose.waitForIdle()
        val second = current()
        know.performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        assertNotEquals(second, current())
        assertEquals(State.KNOWN, Repo.progress(Repo.word(second)!!).state)
        compose.onNodeWithContentDescription("Избранное").assert(longClickLabel("Список избранного"))

        compose.openSettings("Что учим")
        compose.onNode(hasText("По частоте") and hasClickAction()).assert(longClickLabel(null))
        compose.onNode(hasText("Избранное", substring = true) and hasClickAction()).assert(longClickLabel("Список слов"))
        compose.onAllNodes(longClickLabel("Список слов"))[0].performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        compose.onNodeWithText("найти в списке").assertIsDisplayed()
    }

    @Test
    fun aVerbLinksItsAspectFromTheGrammarLineAndNotThePresentTense() {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput("погинути")
        compose.onAllNodesWithText("погинути")[1].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("§ Вид глагола").assertIsDisplayed()
        compose.onAllNodesWithText("§ Настоящее время").assertCountEquals(0)
        compose.onNodeWithText("§ Вид глагола").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Виды те же, что в русском", substring = true).assertIsDisplayed()
    }

    @Test
    fun theReferenceListsThePhrasesWithTheirMeaning() {
        compose.onNodeWithContentDescription("Грамматика").performClick()
        compose.waitForIdle()
        val phrases = Repo.words.count { it.pos == "phrase" }
        // The tabs say which is open, for TalkBack.
        val tab = compose.onNodeWithText("Выражения · $phrases")
        tab.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).assertIsNotSelected()
        tab.performScrollTo().performClick()
        tab.assertIsSelected()
        compose.onNode(hasSetTextAction()).performTextInput("мачка ти")
        compose.onNodeWithText("Кошка язык съела", substring = true).assertIsDisplayed()
        compose.onNodeWithText("мачка ти је појела језик").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Что такое, кошка язык съела?").assertIsDisplayed()
    }

    @Test
    fun aHoldOnTheStarOpensTheFavouritesToLearnOnTheirOwn() {
        val star = compose.onNodeWithContentDescription("Избранное")
        val word = current()
        star.performClick()
        star.performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 1").assertIsDisplayed()
        compose.onNodeWithText("Учить только их").performClick()
        compose.waitForIdle()
        assertEquals(setOf("M:fav"), Prefs.categories)
        compose.waitUntil(5_000) { Repo.current()?.key == word }
        star.performClick()
        assertTrue(Repo.starred(Repo.word(word)!!).not())
        star.performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 0").assertIsDisplayed()
    }

    // TalkBack reads the star of the card as a check box, on or off with the card starred.
    @Test
    fun theStarSaysWhetherTheCardIsStarred() {
        val star = compose.onNodeWithContentDescription("Избранное")
        val w = Repo.word(current())!!
        assertFalse(Repo.starred(w))
        star.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)).assertIsOff()
        star.performClick()
        compose.waitForIdle()
        assertTrue(Repo.starred(w))
        star.assertIsOn()
        star.performClick()
        compose.waitForIdle()
        assertFalse(Repo.starred(w))
        star.assertIsOff()
    }

    @Test
    fun aLearntWordIsTickedInAList() {
        val w = Repo.current()!!
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            Repo.toggleFav(w)
            Repo.answer(w, State.KNOWN, learned = true)
        }
        compose.onNodeWithContentDescription("Избранное").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Избранное · 1").assertIsDisplayed()
        compose.onNodeWithTag("learnedTick:${w.key}").assertIsDisplayed().assertIsOn()
            .assert(hasContentDescription("Выучено: ${Prefs.headword(w)}"))
    }

    @Test
    fun aNoteThatOnlyListsWordsShowsNoEmptyText() {
        compose.onNodeWithContentDescription("Грамматика").performClick()
        compose.waitForIdle()
        val notes = Repo.words.count { it.pos == "note" }
        compose.onNodeWithText("Заметки · $notes").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextInput("спортзал")
        compose.onNodeWithText("В спортзале").performClick()
        compose.waitForIdle()
        // The words follow the title with the usual gap, not one widened by an empty line of text.
        val title = compose.onNodeWithText("В спортзале").getUnclippedBoundsInRoot()
        val words = compose.onNodeWithText("СЛОВА").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("gap ${words.top - title.bottom}", words.top - title.bottom < 24.dp)
    }

    @Test
    fun searchOffersTheSerbianLettersAKeyboardLacks() {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput("куа")
        // The letter goes where the cursor is, and the field keeps the focus and the keyboard.
        compose.onNode(hasSetTextAction()).performTextInputSelection(TextRange(2))
        compose.onNodeWithTag("letter:ћ").performClick()
        compose.onNode(hasSetTextAction()).assert(hasText("кућа")).assertIsFocused()
        compose.onAllNodesWithText("кућа")[1].assertIsDisplayed()
        compose.onNodeWithContentDescription("Русский → Сербский").performClick()
        compose.onAllNodesWithTag("letter:ћ").assertCountEquals(0)
    }

    @Test
    fun withFullAccentuationATapOnTheWordOpensTheArticleOnTheMarks() {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput("кућа")
        compose.onAllNodesWithText("кућа")[1].performClick()
        compose.waitForIdle()
        // With the place of the stress only there is nothing to explain.
        compose.onNodeWithText("ку́ћа").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("ку́ћа").assertIsDisplayed()
        Prefs.accentMode = 0
        compose.waitForIdle()
        // The text can be selected: a second tap on the same place soon after is a double tap.
        compose.mainClock.advanceTimeBy(android.view.ViewConfiguration.getDoubleTapTimeout() + 300L)
        compose.onNodeWithText("ку̏ћа").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Знаки ударения").assertCountEquals(0)
        compose.onNodeWithText("кажется сдвинутым на следующий слог", substring = true).performScrollTo().assertIsDisplayed()
    }

    // A Serbian deck made up without a reference: the real ones get theirs over time.
    @Test
    fun withoutTheReferenceATapOnTheWordShowsAShortKey() = withoutReference {
        val switched = CountDownLatch(1)
        Repo.switchDeck("sr-en") { switched.countDown() }
        assertTrue("deck did not switch", switched.await(60, TimeUnit.SECONDS))
        Prefs.accentMode = 0
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput("кућа")
        compose.onAllNodesWithText("кућа")[1].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("ку̏ћа").performClick()
        compose.onNodeWithText("Знаки ударения").assertIsDisplayed()
        compose.onNodeWithText("долгий безударный гласный").assertIsDisplayed()
        val ok = compose.onNode(hasText("Понятно") and hasAnyAncestor(isDialog()))
        val dialog = compose.onNode(isDialog() and hasAnyDescendant(hasText("Знаки ударения"))).getUnclippedBoundsInRoot()
        val button = ok.getUnclippedBoundsInRoot()
        assertEquals("the button is centred", ((dialog.left + dialog.right) / 2).value, ((button.left + button.right) / 2).value, 2f)
        compose.onAllNodes(hasClickAction() and hasAnyAncestor(isDialog())).assertCountEquals(1)
        ok.performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Знаки ударения").assertCountEquals(0)
        compose.onNodeWithText("ку̏ћа").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theLockScreenCardDoesNotExplainTheMarks() {
        Prefs.accentMode = 0
        activity.close()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val lock = ActivityScenario.launch<LockActivity>(Intent(ctx, LockActivity::class.java))
        compose.awaitCard()
        compose.onNodeWithText(Prefs.headword(Repo.current()!!)).performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Знаки ударения").assertCountEquals(0)
        // Nor does its text get selected: copying belongs to the app, after unlocking.
        val clipboard = ctx.getSystemService(android.content.ClipboardManager::class.java)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { clipboard.clearPrimaryClip() }
        val meaning = Prefs.native(Repo.current()!!.meanings.first())
        compose.onNodeWithText(meaning).performTouchInput { longClick() }
        compose.onNodeWithText(meaning).performKeyInput {
            keyDown(Key.CtrlLeft)
            pressKey(Key.C)
            keyUp(Key.CtrlLeft)
        }
        compose.waitForIdle()
        assertEquals(null, clipboard.primaryClip?.getItemAt(0)?.text)
        lock.close()
    }

    @Test
    fun wordsWithACardReadAsLinksTheOthersAsSounds() {
        activity.close()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        activity = ActivityScenario.launch(Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, "grammar:w:note:macka-mace"))
        compose.waitForIdle()
        // Seven words: five with a card of their own, two only to hear.
        compose.onAllNodesWithText(" ›", substring = true).assertCountEquals(5)
        compose.onAllNodesWithText("ма́чићи ›", substring = true).assertCountEquals(0)
        // A screen reader hears the speaker's action at the two words without a card.
        compose.onAllNodes(saysAloud).assertCountEquals(2)
        compose.onNodeWithText("ма́чка ›", substring = true).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("ма́чка").assertIsDisplayed()
    }

    @Test
    fun aWordsOwnCardDoesNotLinkToItself() {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput("нарочито")
        compose.onAllNodesWithText("нарочито")[1].performClick()
        compose.waitForIdle()
        val self = Prefs.linked("нарочито")
        compose.onAllNodesWithText("$self ›", substring = true).assertCountEquals(0)
        compose.onNode(hasText(self) and saysAloud).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aHiddenWordKeepsItsSerbianFormsOutOfTheTranslations() {
        activity.close()
        val w = Repo.word("пробудити")!!
        Prefs.cardMode = 1
        Prefs.setCurrent(Prefs.position, w.key, WordJson.write(w))
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.waitUntil(10_000) { Repo.current()?.key == w.key }
        compose.onNodeWithText("проснуться (…)").assertIsDisplayed()
        compose.onAllNodesWithText("пробудити", substring = true).assertCountEquals(0)
        compose.onNodeWithText("Показать слово").performClick()
        compose.onNodeWithText("проснуться (пробудити се)").assertIsDisplayed()
    }

    @Test
    fun aReferenceTabTheNewDeckLacksGivesWayToOneItHas() {
        compose.onNodeWithContentDescription("Грамматика").performClick()
        compose.onNodeWithText("Выражения", substring = true).performClick()
        compose.waitForIdle()
        // The settings, opened over the reference, switch to the Russian deck. Each deck has phrases
        // of its own, so they are taken out of this one: the deck then opens on its
        // own grammar.
        val switched = CountDownLatch(1)
        Repo.switchDeck("ru-sr") { switched.countDown() }
        assertTrue(switched.await(60, TimeUnit.SECONDS))
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            Repo.swap(Repo.words.filter { it.pos != "phrase" })
        }
        compose.waitUntil(10_000) { Repo.words.none { it.pos == "phrase" } }
        compose.waitForIdle()
        compose.onAllNodesWithText("Выражения", substring = true).assertCountEquals(0)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Азбука и читање").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Азбука и читање").assertIsDisplayed()
        val back = CountDownLatch(1)
        Repo.switchDeck("sr-ru") { back.countDown() }
        assertTrue(back.await(60, TimeUnit.SECONDS))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theTextOfACardCanBeSelectedAndCopied() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val clipboard = ctx.getSystemService(android.content.ClipboardManager::class.java)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { clipboard.clearPrimaryClip() }
        val meaning = Prefs.native(Repo.current()!!.meanings.first())
        compose.onNodeWithText(meaning).performTouchInput { longClick() }
        compose.waitForIdle()
        // The selection takes the word pressed; Ctrl+C copies it, as the toolbar's Copy does.
        compose.onNodeWithText(meaning).performKeyInput {
            keyDown(Key.CtrlLeft)
            pressKey(Key.C)
            keyUp(Key.CtrlLeft)
        }
        compose.waitForIdle()
        val clip = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        assertTrue("copied «$clip» from «$meaning»", !clip.isNullOrBlank() && meaning.contains(clip.trim()))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aCopiedWordLeavesItsStressMarksBehind() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val clipboard = ctx.getSystemService(android.content.ClipboardManager::class.java)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { clipboard.clearPrimaryClip() }
        // A one-word card that shows a stress mark.
        var tries = 0
        while (Repo.current()!!.let { Repo.isArticle(it) || ' ' in it.acc || Prefs.marked(it.acc) == Accents.copied(it.acc) }) {
            assertTrue("no such card", ++tries < 30)
            compose.onNodeWithText("Дальше").performClick()
            compose.waitForIdle()
        }
        val shown = Prefs.primary(Prefs.marked(Repo.current()!!.acc))
        assertNotEquals(shown, Accents.copied(shown))
        compose.onAllNodesWithText(shown, substring = true)[0].performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onAllNodesWithText(shown, substring = true)[0].performKeyInput {
            keyDown(Key.CtrlLeft)
            pressKey(Key.C)
            keyUp(Key.CtrlLeft)
        }
        compose.waitForIdle()
        assertEquals(Accents.copied(shown), clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.trim())
    }

    private val toolbar by lazy { TextToolbar(activity) { compose.waitForIdle() } }

    private val clipboard by lazy {
        InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(android.content.ClipboardManager::class.java)
    }

    private fun clearClipboard() = InstrumentationRegistry.getInstrumentation().runOnMainSync { clipboard.clearPrimaryClip() }

    private fun clip() = clipboard.primaryClip?.getItemAt(0)?.text?.toString()

    // The app writes the clipboard from a coroutine, so Copy can hide the toolbar before the text
    // is there; on a loaded emulator that takes seconds. Nothing copied tells what [bar] showed:
    // the menu it closed with says whether Copy went through, or the toolbar closed under it.
    private fun copied(bar: TextToolbar = toolbar): String {
        val end = SystemClock.uptimeMillis() + 15_000
        while (clip().isNullOrEmpty()) {
            assertTrue("nothing copied (${bar.state()})", SystemClock.uptimeMillis() < end)
            compose.waitForIdle()
            SystemClock.sleep(100)
        }
        return clip()!!
    }

    // Ctrl+C copies the selection, if there is one; the clipboard tells what it was.
    @OptIn(ExperimentalTestApi::class)
    private fun copyWithKeys(node: SemanticsNodeInteraction): String? {
        node.performKeyInput {
            keyDown(Key.CtrlLeft)
            pressKey(Key.C)
            keyUp(Key.CtrlLeft)
        }
        compose.waitForIdle()
        return clip()
    }

    private fun meaning(w: Word = Repo.current()!!) = compose.onNodeWithText(Prefs.native(w.meanings.first()))

    private fun selectWithToolbar(node: SemanticsNodeInteraction) {
        toolbar.awaitFocus()
        node.performTouchInput { longClick() }
        toolbar.await(true, "no toolbar after a long press")
        assertTrue("no «${toolbar.copy}» in the toolbar", toolbar.copy in toolbar.items())
        // A tap soon after the press, close to it, would count as its second tap.
        compose.mainClock.advanceTimeBy(android.view.ViewConfiguration.getDoubleTapTimeout() + 300L)
    }

    @Test
    fun aTapOnTheEmptyCardUnderTheTextDropsTheSelection() {
        clearClipboard()
        selectWithToolbar(meaning())
        // The row of the flag runs across the card under the text; left of the flag it is empty.
        val flag = compose.onNodeWithContentDescription("Сообщить об ошибке").performScrollTo()
        val card = compose.onNode(hasScrollAction() and hasAnyDescendant(hasContentDescription("Сообщить об ошибке")))
        val y = flag.getUnclippedBoundsInRoot().let { (it.top + it.bottom) / 2 } - card.getUnclippedBoundsInRoot().top
        card.performTouchInput { click(Offset(24.dp.toPx(), y.toPx())) }
        toolbar.await(false, "the toolbar stayed")
        assertEquals(null, copyWithKeys(meaning()))
    }

    @Test
    fun aTapOnOtherTextDropsTheSelectionAndItsToolbar() {
        clearClipboard()
        selectWithToolbar(meaning())
        compose.onNodeWithText("Новое слово").performClick()
        toolbar.await(false, "the toolbar stayed")
        assertEquals(null, copyWithKeys(meaning()))
    }

    // A word of a meaning that opens a card does so even under a selection: "проволока" opens none.
    @Test
    fun aTapOnTheSelectedWordItselfDropsTheSelection() {
        activity.close()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        activity = ActivityScenario.launch(Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, "grammar:w:жица"))
        compose.waitForIdle()
        val wire = Repo.words.first { it.key == "жица" }
        clearClipboard()
        selectWithToolbar(meaning(wire))
        meaning(wire).performClick()
        toolbar.await(false, "the toolbar stayed")
        assertEquals(null, copyWithKeys(meaning(wire)))
    }

    // The note on nicknames (feedback #42): seven of its nine words have no card of their own and
    // a speaker after them.
    private fun openNicknames(): Word {
        activity.close()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        activity = ActivityScenario.launch(Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, "grammar:w:note:nadimci-izgled"))
        compose.waitForIdle()
        return Repo.words.first { it.key == "note:nadimci-izgled" }
    }

    @Test
    fun aLongPressAlongARowNeverTakesItsSpeaker() {
        Prefs.accentMode = 0
        val note = openNicknames()
        val heard = note.related.filter { Repo.wordByCyr(it.word) == null }
        assertTrue("no word to hear", heard.isNotEmpty())
        for (r in heard) {
            val word = Prefs.linked(r.word, r.acc)
            // The row of the word, not the note's text that names it too.
            val row = compose.onNode(hasText(word, substring = true) and hasClickAction()).performScrollTo()
            // Presses from the word over its speaker to the translation: each selects at most a
            // word, and a press on the speaker selects nothing.
            for (at in listOf(0.02f, 0.08f, 0.14f, 0.2f, 0.26f, 0.32f, 0.38f, 0.44f)) {
                clearClipboard()
                row.performTouchInput { longClick(Offset(width * at, height / 2f)) }
                compose.waitForIdle()
                val copied = copyWithKeys(row).orEmpty()
                if (at == 0.02f) assertEquals("a press on «$word»", Accents.copied(word), copied.trim())
                assertFalse("a press at $at of «$word» took the speaker: $copied", t("Произнести") in copied)
                compose.mainClock.advanceTimeBy(android.view.ViewConfiguration.getDoubleTapTimeout() + 300L)
                compose.onNodeWithText(Prefs.native(note.cyr)).performClick()
                compose.waitForIdle()
                compose.mainClock.advanceTimeBy(android.view.ViewConfiguration.getDoubleTapTimeout() + 300L)
            }
        }
    }

    @Test
    fun selectAllCopiesNoSpeaker() {
        Prefs.accentMode = 0
        val note = openNicknames()
        clearClipboard()
        selectWithToolbar(compose.onNodeWithText(Prefs.native(note.cyr)))
        toolbar.tap(toolbar.selectAll)
        // With everything selected, the toolbar has no Select all left to offer.
        toolbar.await(false, "Select all stayed in the toolbar")
        toolbar.await(true, "no Copy after Select all", toolbar.copy)
        toolbar.tap(toolbar.copy)
        toolbar.await(false, "the toolbar stayed after Copy", toolbar.copy)
        val copied = copied()
        for (r in note.related) assertTrue("«${r.word}» not copied: $copied", Accents.copied(Prefs.linked(r.word, r.acc)) in copied)
        assertFalse("the speaker copied: $copied", t("Произнести") in copied)
    }

    // Every kind of row that puts a speaker after a word, in every deck: Select all and Copy
    // take the words, never the speaker's spoken label. Twenty cards, each opened afresh, take
    // longer than the 5 minutes the runner gives a test.
    @Test(timeout = 600_000)
    fun noRowPutsItsSpeakerIntoTheSelection() {
        val seen = mutableSetOf<String>()
        for (deck in listOf("sr-ru", "sr-en", "ru-sr", "ru-en")) {
            if (Prefs.deck != deck) {
                val switched = CountDownLatch(1)
                Repo.switchDeck(deck) { switched.countDown() }
                assertTrue("deck did not switch", switched.await(60, TimeUnit.SECONDS))
            }
            val heard = { w: Word, s: String -> Repo.wordByCyr(s)?.takeIf { it.key != if (Repo.isArticle(w)) "" else w.key } == null }
            val cards = mapOf<String, (Word) -> String?>(
                "related" to { w -> w.related.firstOrNull { !Repo.isArticle(w) && heard(w, it.word) }?.let { Prefs.linked(it.word, it.acc) } },
                "syn" to { w -> w.syn.withIndex().firstOrNull { !Repo.isArticle(w) && heard(w, it.value) }?.let { Prefs.linked(it.value, w.synAcc.getOrElse(it.index) { "" }) } },
                "ant" to { w -> w.ant.withIndex().firstOrNull { !Repo.isArticle(w) && heard(w, it.value) }?.let { Prefs.linked(it.value, w.antAcc.getOrElse(it.index) { "" }) } },
                "compare" to { w -> w.related.firstOrNull { w.pos == "compare" && heard(w, it.word) }?.let { Prefs.linked(it.word, it.acc) } },
                "note" to { w -> w.related.firstOrNull { w.pos == "note" && heard(w, it.word) }?.let { Prefs.linked(it.word, it.acc) } },
            )
            for ((kind, find) in cards) {
                val w = Repo.words.firstOrNull { find(it) != null } ?: continue
                seen += kind
                activity.close()
                val ctx = InstrumentationRegistry.getInstrumentation().targetContext
                activity = ActivityScenario.launch(Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, "grammar:w:${w.key}"))
                compose.waitForIdle()
                val rowToolbar = TextToolbar(activity) { compose.waitForIdle() }
                clearClipboard()
                // The text that starts with the word: the word alone, or its whole row before the
                // fix. Any word of it starts a selection for Select all.
                val word = find(w)!!
                rowToolbar.awaitFocus()
                val text = SemanticsMatcher("starts with $word") { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith(word) } == true }
                compose.onAllNodes(text, useUnmergedTree = true)[0].performScrollTo()
                    .performTouchInput { longClick(center) }
                rowToolbar.await(true, "no toolbar on $deck $kind ${w.key}")
                rowToolbar.tap(rowToolbar.selectAll)
                rowToolbar.await(false, "Select all stayed on $deck $kind ${w.key}")
                rowToolbar.await(true, "no Copy after Select all on $deck $kind ${w.key}", rowToolbar.copy)
                // The toolbar of Select all stays until a tap closes it, as on a card.
                rowToolbar.staysOpen("the toolbar of Select all closed by itself on $deck $kind ${w.key}", 2_000)
                rowToolbar.tap(rowToolbar.copy)
                rowToolbar.await(false, "the toolbar stayed on $deck $kind ${w.key}", rowToolbar.copy)
                val copied = copied(rowToolbar)
                val expected = Accents.copied(find(w)!!)
                // The label tells the app's own copy ("text") from a clip someone else put there.
                val label = clipboard.primaryClipDescription?.label
                assertTrue("«$expected» not copied on $deck $kind ${w.key}: «$copied» (label «$label»)", expected in copied)
                assertFalse("the speaker copied on $deck $kind ${w.key}: $copied", t("Произнести") in copied)
            }
        }
        assertEquals(setOf("related", "syn", "ant", "compare", "note"), seen)
    }

    @Test
    fun copyInTheToolbarLeavesTheStressMarksBehind() {
        clearClipboard()
        var tries = 0
        while (Repo.current()!!.let { Repo.isArticle(it) || ' ' in it.acc || Prefs.marked(it.acc) == Accents.copied(it.acc) }) {
            assertTrue("no such card", ++tries < 30)
            compose.onNodeWithText("Дальше").performClick()
            compose.waitForIdle()
        }
        val shown = Prefs.primary(Prefs.marked(Repo.current()!!.acc))
        selectWithToolbar(compose.onAllNodesWithText(shown, substring = true)[0])
        toolbar.tap(toolbar.copy)
        toolbar.await(false, "the toolbar stayed after Copy")
        assertEquals(Accents.copied(shown), copied().trim())
    }

    @Test
    fun scrollingTheCardKeepsTheSelectionAndItsToolbar() {
        clearClipboard()
        val card = compose.onNode(hasScrollAction() and hasAnyDescendant(hasContentDescription("Сообщить об ошибке")))
        val scroll = { card.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange] }
        // A word card longer than the screen: the swipe needs something to scroll, the test a meaning.
        var tries = 0
        while (Repo.isArticle(Repo.current()!!) || scroll().maxValue() <= 0f) {
            assertTrue("no long word card", ++tries < 30)
            compose.onNodeWithText("Дальше").performClick()
            compose.waitForIdle()
        }
        selectWithToolbar(meaning())
        card.performTouchInput { swipeUp(startY = bottom * 0.8f, endY = bottom * 0.5f) }
        assertTrue("the card did not scroll", scroll().value() > 0f)
        toolbar.await(true, "the toolbar went with the scroll")
        val copied = copyWithKeys(meaning())
        assertTrue("copied «$copied»", !copied.isNullOrBlank() && Prefs.native(Repo.current()!!.meanings.first()).contains(copied.trim()))
    }

    @Test
    fun withASelectionATapOnTheWordStillOpensTheArticleOnTheMarks() {
        Prefs.accentMode = 0
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput("кућа")
        compose.onAllNodesWithText("кућа")[1].performClick()
        compose.waitForIdle()
        selectWithToolbar(meaning(Repo.wordByCyr("кућа")!!))
        compose.onNodeWithText("ку̏ћа").performClick()
        toolbar.await(false, "the toolbar stayed over the article")
        compose.onNodeWithText("кажется сдвинутым на следующий слог", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun articleCardsAskWhetherToShowThemAgain() {
        repeat(6) {
            if (!Repo.isArticle(Repo.current()!!)) {
                compose.onNodeWithText("Дальше").performClick()
                compose.waitForIdle()
            }
        }
        assertTrue("no article in the first cards", Repo.isArticle(Repo.current()!!))
        compose.onNodeWithText("Перечитать позже").assertIsDisplayed()
        compose.onNodeWithText("Не показывать").performClick()
        compose.waitForIdle()
        assertEquals(1, Repo.hiddenArticles(Repo.current()!!.pos))
    }

    @Test
    fun settingsOfferToShowHiddenArticlesAgain() {
        compose.openSettings("Данные и прогресс")
        compose.onNodeWithText("Снова показывать разборы").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Снова показывать заметки").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Скрытых нет").assertCountEquals(2)
    }
}
