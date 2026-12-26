package org.kostja.reci

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.kostja.reci.data.WordJson
import org.kostja.reci.lock.LockActivity
import org.kostja.reci.ui.AppActivity

// «С клавиатуры» on the card. What passes for the word is the matter of TypedAnswerTest.
@RunWith(AndroidJUnit4::class)
class TypedAnswerUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<AppActivity>? = null

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        // Words only: an article after the first card has no field.
        Repo.setCategories(setOf("L3"))
        waitIo()
        Prefs.cardMode = 1
    }

    @After
    fun close() {
        activity?.close()
    }

    private fun open(typing: Boolean = true, word: String = "пробудити") {
        val w = Repo.word(word)!!
        Prefs.setCurrent(Prefs.position, w.key, WordJson.write(w))
        Prefs.answerWays = if (typing) "typing" else "buttons"
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.waitUntil(10_000) { Repo.current()?.key == word }
        compose.waitForIdle()
    }

    private fun field() = compose.onNodeWithTag("typedWord")

    private fun fields(n: Int) = compose.onAllNodesWithTag("typedWord").assertCountEquals(n)

    private fun answer() = Repo.answerOf(Repo.current()!!)

    @Test
    fun theSettingIsOffAndTurnsTheButtonIntoAField() {
        open(typing = false)
        fields(0)
        compose.onNodeWithText("Показать слово").assertExists()
        compose.onNodeWithText("Знаю").assertExists()

        compose.openSettings()
        compose.enterSettingsSection("Карточки и обучение")
        compose.onNodeWithText("С клавиатуры").performScrollTo().performClick()
        compose.onNodeWithText("Кнопками").performScrollTo().performClick()
        repeat(2) {
            compose.onNodeWithContentDescription("Назад").performClick()
            compose.waitForIdle()
        }
        // Back from another screen the keyboard stays down.
        field().assertIsNotFocused()
        compose.onAllNodesWithText("Показать слово").assertCountEquals(0)
        compose.onAllNodesWithText("Знаю").assertCountEquals(0)
    }

    @Test
    fun theRightWordIsKnowAndTheNextCardTakesTheFocus() {
        open()
        field().performTextInput("probuditi")
        field().performImeAction()
        compose.waitForIdle()
        compose.onNodeWithText("Верно").assertExists()
        compose.onAllNodesWithTag("compared").assertCountEquals(0)
        assertEquals(State.KNOWN, answer())
        compose.onNodeWithText("Дальше").performClick()
        compose.waitForIdle()
        assertNotEquals("пробудити", Repo.current()!!.key)
        field().assertIsFocused()
        assertEquals("", field().fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text)
    }

    @Test
    fun anotherWordIsDontKnowAndTheUserMayChangeIt() {
        open()
        field().performTextInput("море")
        compose.onNodeWithText("Проверить").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Неверно").assertExists()
        assertEquals(State.DONT_KNOW, answer())
        compose.onNodeWithText("Знаю").performClick()
        compose.waitForIdle()
        assertEquals(State.KNOWN, answer())
    }

    @Test
    fun aNearMissWaitsForTheButtonsAlsoWhereTheyAreTurnedOff() {
        Prefs.useMarks = false
        open()
        field().performTextInput("пробудити се")
        field().performImeAction()
        compose.waitForIdle()
        compose.onNodeWithText("Почти: посмотрите на возвратную частицу").assertExists()
        compose.onNodeWithTag("compared").assertTextEquals("пробудити се")
        assertEquals(null, answer())
        compose.onNodeWithText("Не знаю").performClick()
        compose.waitForIdle()
        assertEquals(State.DONT_KNOW, answer())
    }

    @Test
    fun theWordOfAnotherCardWithTheSameTranslationWaitsForTheButtons() {
        open(word = "пријатељ")
        field().performTextInput("другар")
        field().performImeAction()
        compose.waitForIdle()
        compose.onNodeWithText("Тоже верно, но на этой карточке другое слово").assertExists()
        compose.onAllNodesWithTag("compared").assertCountEquals(0)
        compose.onNodeWithText(Prefs.headword(Repo.current()!!)).assertExists()
        assertEquals(null, answer())
        compose.onNodeWithText("Знаю").performClick()
        compose.waitForIdle()
        assertEquals(State.KNOWN, answer())
    }

    // The same node: a screen reader names the empty field by it.
    @Test
    fun theEmptyFieldSaysWhatToType() {
        open()
        field().assert(hasText("Напишите слово"))
        field().performTextInput("про")
        compose.onAllNodesWithText("Напишите слово").assertCountEquals(0)
    }

    @Test
    fun dontRememberShowsTheWord() {
        open()
        compose.onNodeWithText("Не помню").performClick()
        compose.waitForIdle()
        fields(0)
        compose.onNodeWithText(Prefs.headword(Repo.current()!!)).assertExists()
        assertEquals(State.DONT_KNOW, answer())
    }

    @Test
    fun theLockCardKeepsTheButtons() {
        Prefs.answerWays = "typing"
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch<LockActivity>(Intent(ctx, LockActivity::class.java)).use {
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Показать слово").fetchSemanticsNodes().isNotEmpty() }
            fields(0)
            compose.onNodeWithText("Знаю").assertExists()
        }
    }
}
