package org.kostja.reci

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.requestFocus
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.AnkiLanguages
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.LanguagePair
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SchoolList
import org.kostja.reci.data.WordJson
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.CatalogueForm
import org.kostja.reci.ui.DeckLanguages
import org.kostja.reci.ui.ImportActivity
import org.kostja.reci.ui.ImportReview
import org.kostja.reci.ui.ImportSession
import org.kostja.reci.ui.ListDrafts
import org.kostja.reci.ui.PORTION

// Text pasted from a hardware keyboard while the soft one still attaches to the field:
// ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.FieldKeysTest
@RunWith(AndroidJUnit4::class)
class FieldKeysTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private var opened: ActivityScenario<out Activity>? = null

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
    }

    @After
    fun close() {
        opened?.close()
        ListDrafts.delete(ctx, LanguagePair("sr", "ru"))
    }

    private fun <A : Activity> launch(intent: Intent) = ActivityScenario.launch<A>(intent).also { opened = it }

    private fun openMyDecks() = launch<ImportActivity>(Intent(ctx, ImportActivity::class.java))

    private fun awaitText(text: String) = compose.waitUntil(60_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun openList(): ActivityScenario<ImportActivity> {
        val decks = openMyDecks()
        awaitText("Создать новый список")
        compose.onNodeWithText("Создать новый список").performClick()
        compose.waitUntil(60_000) { compose.onAllNodesWithText("Название списка").fetchSemanticsNodes().isNotEmpty() }
        return decks
    }

    private fun copied(text: String) = inst.runOnMainSync {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", text))
    }

    // Ctrl+V and, in the same turn of the main thread, a keyboard that attaches to the field and
    // lets go of the word it composes, as Gboard does when it starts.
    private fun pasteStays(field: SemanticsNodeInteraction) {
        field.requestFocus()
        compose.waitForIdle()
        field.assertIsFocused()
        copied("кућа")
        val now = SystemClock.uptimeMillis()
        fun ctrlV(action: Int) = KeyEvent(now, now, action, KeyEvent.KEYCODE_V, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        var connected = false
        var pasted = false
        val view = (field.fetchSemanticsNode().root as ViewRootForTest).view
        inst.runOnMainSync {
            pasted = view.dispatchKeyEvent(ctrlV(KeyEvent.ACTION_DOWN))
            view.dispatchKeyEvent(ctrlV(KeyEvent.ACTION_UP))
            connected = view.onCreateInputConnection(EditorInfo())?.finishComposingText() == true
        }
        assertTrue("the field took Ctrl+V", pasted)
        assertTrue("a keyboard attached to the field", connected)
        compose.waitForIdle()
        assertEquals("кућа", field.fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
    }

    // A tap after a paste: the keyboard of that field still moves the page.
    private fun press(tag: String) {
        compose.settleKeyboard(up = true)
        val node = compose.onNodeWithTag(tag).performScrollTo()
        compose.still(node)
        node.performClick()
    }

    @Test
    fun aPasteStaysOnTheCard() {
        Prefs.cardMode = 1
        Prefs.answerWays = "typing"
        val w = Repo.word("пробудити")!!
        Prefs.setCurrent(Prefs.position, w.key, WordJson.write(w))
        launch<AppActivity>(Intent(ctx, AppActivity::class.java))
        compose.waitUntil(10_000) { Repo.current()?.key == w.key }
        pasteStays(compose.onNodeWithTag("typedWord"))
    }

    @Test
    fun aPasteStaysInAWordList() {
        inst.runOnMainSync { Repo.toggleFav(Repo.word("пробудити")!!) }
        launch<AppActivity>(Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, "favorites"))
        compose.waitForIdle()
        pasteStays(compose.onNode(hasSetTextAction()))
    }

    @Test
    fun aPasteStaysInTheReference() {
        launch<AppActivity>(Intent(ctx, AppActivity::class.java))
        compose.awaitCard()
        compose.onNodeWithContentDescription("Грамматика").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Выражения · ${Repo.words.count { it.pos == "phrase" }}").performScrollTo().performClick()
        compose.waitForIdle()
        pasteStays(compose.onNode(hasSetTextAction()))
    }

    @Test
    fun aPasteStaysInTheEmailOfAMessage() {
        launch<AppActivity>(Intent(ctx, AppActivity::class.java))
        compose.awaitCard()
        compose.openSettings()
        compose.waitForIdle()
        compose.onNodeWithText("Написать разработчику").performScrollTo().performClick()
        compose.waitForIdle()
        pasteStays(compose.onNodeWithTag("email"))
    }

    @Test
    fun aPasteStaysInTheLinkOfADeck() {
        openMyDecks()
        awaitText("Загрузить колоду из файла")
        compose.onNodeWithText("Загрузить колоду из файла").performClick()
        awaitText("Ссылка HTTPS")
        pasteStays(compose.onNodeWithText("Ссылка HTTPS"))
    }

    @Test
    fun aPasteStaysInTheNameAndTheLanguageOfAnImport() {
        val decks = openMyDecks()
        lateinit var session: ImportSession
        decks.onActivity { session = session(it) }
        compose.waitUntil(60_000) { !session.busy }
        val guess = AnkiLanguages.Guess("sr", "likely")
        inst.runOnMainSync { session.review = ImportReview(SchoolList.previewOf(listOf(row("voda")), "Deck"), guess, guess) }
        compose.onNodeWithTag("deckName").performScrollTo()
        pasteStays(compose.onNodeWithTag("deckName"))
        press("language-Учу")
        compose.waitUntil(60_000) { compose.onAllNodesWithTag("languageQuery").fetchSemanticsNodes().isNotEmpty() }
        pasteStays(compose.onNodeWithTag("languageQuery"))
    }

    @Test
    fun aPasteStaysInEveryFieldOfAnOpenDeck() {
        // The field of the search stands over a deck of more words than are drawn at once.
        val id = ImportLibrary(ctx).use { it.commit("Keys", "sr", "ru", SchoolList.previewOf(List(PORTION + 1) { i -> row("reč$i") }, "Keys")) }
        try {
            val decks = openMyDecks()
            awaitText("Keys")
            compose.onNodeWithText("Keys").performScrollTo().performClick()
            awaitText("Найти слово")
            pasteStays(compose.onNodeWithTag("findWord"))
            press("language:LEARN")
            compose.waitUntil(60_000) { compose.onAllNodesWithTag("language:LEARN:search").fetchSemanticsNodes().isNotEmpty() }
            pasteStays(compose.onNodeWithTag("language:LEARN:search"))
            compose.onNodeWithTag("language:LEARN:sr").performClick()
            compose.waitUntil(60_000) { compose.onAllNodesWithTag("language:LEARN:menu").fetchSemanticsNodes().isEmpty() }
            compose.settleKeyboard(up = false)
            decks.onActivity { session(it).run { query = ""; rename(); renaming!!.setTextAndPlaceCursorAtEnd("") } }
            compose.waitForIdle()
            pasteStays(compose.onNodeWithTag("deckName"))
            compose.settleKeyboard(up = true)
            decks.onActivity {
                session(it).run {
                    openWord(deck!!.words.first())
                    for (field in listOf(edit!!.wordField, edit!!.meaningField)) field.setTextAndPlaceCursorAtEnd("")
                }
            }
            // The field of the name is gone, and its keyboard goes after it.
            compose.settleKeyboard(up = false)
            for (tag in listOf("editWord", "editMeaning")) {
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("editor"))
                pasteStays(compose.onNodeWithTag(tag).performScrollTo())
                compose.settleKeyboard(up = true)
            }
            decks.onActivity { session(it).run { endEdit(); openForm(CatalogueForm.Offer("", DeckLanguages.OTHER, "ru")) } }
            compose.settleKeyboard(up = false)
            pasteStays(compose.onNodeWithTag("otherLanguage:LEARN").performScrollTo())
        } finally {
            ImportLibrary(ctx).use { it.delete(id, it.revision) }
            Repo.refreshLibrary()
            waitIo()
        }
    }

    private fun row(word: String) = SchoolList.Row(word, listOf("вода"), "", "", "", "")

    @Test
    fun aPasteStaysInEveryFieldOfAList() {
        val list = openList()
        pasteStays(compose.onNodeWithText("Название списка"))
        list.onActivity { draft(it).rows = listOf(SchoolList.Row("pospanko", emptyList(), "", "", "", "")) }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("translation-pospanko"))
        pasteStays(compose.onNodeWithTag("translation-pospanko"))
        list.onActivity { assertEquals(listOf("кућа"), draft(it).rows.single().meanings) }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Слова"))
        pasteStays(compose.onNodeWithText("Слова"))
    }

    private fun session(a: ImportActivity) = a.onRetainCustomNonConfigurationInstance() as ImportSession
    private fun draft(a: ImportActivity) = session(a).draft!!
}
