package org.kostja.reci

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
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
import org.kostja.reci.data.ImportFamily
import org.kostja.reci.data.LanguagePair
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SchoolList
import org.kostja.reci.data.WordJson
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.ImportActivity
import org.kostja.reci.ui.ImportSession
import org.kostja.reci.ui.ListDrafts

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

    private fun openList(): ActivityScenario<ImportActivity> {
        val decks = openMyDecks()
        compose.waitUntil(60_000) { compose.onAllNodesWithText("Создать список").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Создать список").performClick()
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

    @Test
    fun aPasteStaysOnTheCard() {
        Prefs.cardMode = 1
        Prefs.typeAnswer = true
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
        compose.waitUntil(60_000) { compose.onAllNodesWithText("Ссылка HTTPS").fetchSemanticsNodes().isNotEmpty() }
        pasteStays(compose.onNodeWithText("Ссылка HTTPS"))
    }

    @Test
    fun aPasteStaysInTheNameAndTheLanguageOfADeck() {
        val decks = openMyDecks()
        lateinit var session: ImportSession
        decks.onActivity { session = session(it) }
        compose.waitUntil(60_000) { !session.busy }
        inst.runOnMainSync { session.choose(ImportFamily("none", "", "sr", "ru")) }
        compose.onNodeWithTag("deckName").performScrollTo()
        pasteStays(compose.onNodeWithTag("deckName"))
        compose.onNodeWithTag("language-Учу").performScrollTo().performClick()
        compose.waitForIdle()
        pasteStays(compose.onNodeWithTag("languageQuery"))
    }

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
