package org.kostja.reci

import android.Manifest
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Accents
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Order
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Speaker
import org.kostja.reci.data.State
import org.kostja.reci.data.Translit
import org.kostja.reci.lock.LockActivity
import org.kostja.reci.lock.LockService
import org.kostja.reci.ui.MainActivity
import org.kostja.reci.ui.Palettes
import java.text.Collator
import java.util.Locale

// Every setting of the app, changed on the settings screen and checked on the card.
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<MainActivity>

    // The mode of drawing over other apps this test found: the tests of the lock card set the
    // one they need, and it is put back after each.
    private lateinit var overlayFound: String

    @Before
    fun freshStart() {
        overlayFound = Overlay.mode()
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        activity = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(10_000) { Repo.current() != null }
    }

    @After
    fun close() {
        Speaker.say = Speaker::speak
        Prefs.lockEnabled = false
        LockService.sync(InstrumentationRegistry.getInstrumentation().targetContext)
        activity.close()
        Overlay.set(overlayFound)
    }

    // Notifications became a runtime permission in Android 13; before it there is nothing to grant.
    private fun grant(permission: String) {
        if (permission == Manifest.permission.POST_NOTIFICATIONS && Build.VERSION.SDK_INT < 33) return
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.uiAutomation.grantRuntimePermission(inst.targetContext.packageName, permission)
    }

    // The output is read to its end: the command has finished by then.
    private fun shell(cmd: String) {
        ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)).use { it.readBytes() }
    }

    private fun word() = Repo.current()!!

    // Through the click action, so a row needs no scrolling into view, not even sideways.
    private fun click(text: String, substring: Boolean = false) {
        compose.onNodeWithText(text, substring = substring).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun exists(text: String, substring: Boolean = false) =
        runCatching { compose.onNodeWithText(text, substring = substring).assertExists() }.isSuccess

    private fun next() {
        compose.onNodeWithText("Дальше").performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
    }

    // Opens the settings, taps the given rows in turn and goes back to the card.
    private fun settings(vararg taps: String) {
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.waitForIdle()
        for (t in taps) click(t)
        back()
    }

    @Test
    fun aSerbLearningRussianGetsASerbianInterfaceAndRussianCards() {
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("target").assert(hasText("Сербский"))
        compose.onNodeWithTag("native").assert(hasText("Русский"))
        tap("target")
        compose.onNodeWithTag("target:sr").assert(hasText("Сербский"))
        tap("target:ru")
        try {
            compose.waitUntil(10_000) { Decks.current.id == "ru-sr" && Repo.isLoaded }
            compose.onNodeWithText("Настройки").assertExists()
            compose.onNodeWithTag("uilang").assert(hasText("Русский"))
            tap("uilang")
            for (l in listOf("ru", "sr", "en")) compose.onNodeWithTag("uilang:$l").assertExists()
            compose.onNodeWithTag("uilang:").assertDoesNotExist()
            tap("uilang:sr")
            compose.onNodeWithText("Подешавања").assertExists()
            compose.onNodeWithTag("target").assert(hasText("Учим")).assert(hasText("Руски"))
            // No deck translates Russian into Russian.
            compose.onNodeWithTag("native").assert(hasText("Српски"))
            tap("native")
            compose.onNodeWithTag("native:sr").assertExists()
            compose.onNodeWithTag("native:ru").assertDoesNotExist()
            tap("native:sr")
            assertEquals("ru-sr", Decks.current.id)
            compose.onNodeWithText("Писмо").assertExists()
            click("Latinica")
            compose.onNodeWithText("Podešavanja").assertExists()
            compose.onNodeWithContentDescription("Nazad").performClick()
            compose.waitForIdle()
            compose.waitUntil(10_000) { Repo.current() != null }
            val w = Repo.current()!!
            assertFalse("a Russian card has no Serbian-only letters", Regex("[ђјљњћџ]").containsMatchIn(w.cyr))
        } finally {
            Prefs.latinFirst = false
            Prefs.uiLang = "ru"
            Repo.switchDeck("sr-ru")
            compose.waitUntil(10_000) { Decks.current.id == "sr-ru" && Repo.isLoaded }
        }
    }

    @Test
    fun whatToLearnOneLevelInAlphabeticalOrder() {
        compose.onNodeWithContentDescription("Настройки").performClick()
        click("Что учим")
        for (t in listOf("Средний", "Выше среднего", "Выражения", "Похожие слова", "Заметки", "Начальный")) {
            click(t, substring = true)
        }
        click("По алфавиту")
        click("Учить", substring = true)
        assertEquals(setOf("L1"), Prefs.categories)
        assertEquals(Order.ALPHA, Prefs.order)
        compose.onNodeWithText("A1 · Начальный · По алфавиту").assertExists()
        back()
        val coll = Collator.getInstance(Locale.forLanguageTag("sr"))
        val first = Repo.words.filter { it.level == 1 && it.pos != "phrase" }.minWith { a, b -> coll.compare(a.cyr, b.cyr) }
        assertEquals(first.key, word().key)
    }

    // A check box of what to learn, on or off, turns over on a tap.
    private fun turnsOver(text: String) {
        val box = compose.onNodeWithText(text, substring = true)
        box.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
        val before = box.fetchSemanticsNode().config[SemanticsProperties.ToggleableState]
        click(text, substring = true)
        box.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, if (before == ToggleableState.On) ToggleableState.Off else ToggleableState.On))
        click(text, substring = true)
        box.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, before))
    }

    // TalkBack hears what is chosen to learn: a section is a check box on or off, the order a
    // choice of one.
    @Test
    fun theChipsOfWhatToLearnSayWhichAreChosen() {
        compose.onNodeWithContentDescription("Настройки").performClick()
        click("Что учим")
        turnsOver("Выражения")
        val other = Order.entries.first { it != Prefs.order }
        compose.onNodeWithText(Prefs.order.label).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).assertIsSelected()
        compose.onNodeWithText(other.label).assertIsNotSelected()
        click(other.label)
        compose.onNodeWithText(other.label).assertIsSelected()
        compose.onNodeWithText(Prefs.order.label).assertIsNotSelected()
    }

    // TalkBack hears which levels are chosen: each is a check box on or off.
    @Test
    fun theLevelsOfWhatToLearnSayWhichAreChosen() {
        compose.onNodeWithContentDescription("Настройки").performClick()
        click("Что учим")
        turnsOver("Средний")
    }

    @Test
    fun withNothingLeftTheCardSaysSoAndOffersAChoice() {
        compose.onNodeWithContentDescription("Настройки").performClick()
        click("Что учим")
        for (t in listOf("Средний", "Выше среднего", "Выражения", "Похожие слова", "Заметки", "Избранное")) {
            click(t, substring = true)
        }
        click("Учить", substring = true)
        back()
        compose.onNodeWithText("Здесь пока пусто").assertExists()
        click("Выбрать слова")
        compose.onNodeWithText("Что учим").assertExists()
    }

    @Test
    fun cardModesApplyToTheCardOnScreen() {
        settings("Перевод")
        assertTrue(exists("Показать слово"))
        assertFalse(exists(Prefs.headword(word())))
        click("Показать слово")
        assertTrue(exists(Prefs.headword(word())))

        settings("Слово")
        assertTrue(exists(Prefs.headword(word())))
        click("Показать перевод")
        assertFalse(exists("Показать перевод"))

        settings("Обучение")
        assertTrue(exists(Prefs.headword(word())))
        assertFalse(exists("Показать перевод"))
    }

    @Test
    fun wordsAtATimeLimitWhichWordsComeUp() {
        settings("10")
        val seen = HashSet<String>()
        repeat(30) {
            if (!Repo.isArticle(word())) seen += word().key
            next()
        }
        assertEquals(10, seen.size)
    }

    @Test
    fun knowButtonsCanBeHidden() {
        assertTrue(exists("Знаю"))
        settings("Кнопки «Не знаю / Знаю»")
        assertFalse(exists("Знаю"))
        settings("Кнопки «Не знаю / Знаю»")
        assertTrue(exists("Знаю"))
    }

    @Test
    fun checkLearnedWordsCanBeTurnedOff() {
        settings("Проверять выученные слова")
        assertFalse(Prefs.reviewKnown)
    }

    @Test
    fun aDarkThemeRecoloursTheScreen() {
        val dark = Palettes.indexOfFirst { it.name == "Ноћ" }
        settings("Ноћ")
        assertEquals(dark, Prefs.theme)
        // In a full run the screen is now and then still dimmed at 60%, as behind a closing dialog.
        runCatching { compose.waitUntil(5_000) { runCatching { compose.screenColour() == Palettes[dark].bg }.getOrDefault(false) } }
        assertEquals(Palettes[dark].bg, compose.screenColour())
    }

    @Test
    fun alphabetAndTheSecondScriptLine() {
        val w = word()
        assertTrue(exists(Prefs.headword(w)))
        assertTrue(exists(Translit.toLatin(w.cyr)))

        settings("Latinica")
        val latin = Prefs.headword(w)
        assertFalse(latin, Regex("[\u0400-\u04FF]").containsMatchIn(latin))
        assertTrue(exists(latin))
        assertTrue(exists(w.cyr))

        settings("Подпись другим алфавитом")
        assertFalse(exists(w.cyr))
    }

    @Test
    fun theKeyOfTheMarksIsOfferedAndCanBeTurnedOffWithFullAccentuationOnly() {
        repeat(20) { if (word().acc.isEmpty() || Repo.isArticle(word())) next() }
        assertTrue("no word with stress marks in the first cards", word().acc.isNotEmpty() && !Repo.isArticle(word()))
        val key = "Пояснять ударения по тапу на слово"
        val tapHeadword = {
            // Taps apart, or the text selection takes the second one for a double tap.
            compose.mainClock.advanceTimeBy(android.view.ViewConfiguration.getDoubleTapTimeout() + 300L)
            compose.onNodeWithText(Prefs.headword(word())).performClick()
            compose.waitForIdle()
            val shown = exists("Ударение и долгота")
            if (shown) back()
            shown
        }
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.waitForIdle()
        assertFalse("no switch with the stressed syllable only", exists(key))
        click("кућа")
        assertFalse("no switch without marks", exists(key))
        click("ку̏ћа")
        assertTrue(exists(key))
        back()
        assertTrue("the key is on by default", tapHeadword())

        settings(key)
        assertFalse(Prefs.accentKey)
        assertFalse("the key is off", tapHeadword())
        assertFalse("no short key either", exists("Знаки ударения"))
        settings(key)
        assertTrue(tapHeadword())

        settings("ку́ћа")
        assertFalse("no key with the stressed syllable only", tapHeadword())
    }

    @Test
    fun stressMarksInAllThreeModes() {
        repeat(20) { if (word().acc.isEmpty()) next() }
        val w = word()
        assertTrue("no word with stress marks in the first cards", w.acc.isNotEmpty())
        settings("ку̏ћа")
        assertTrue(exists(w.acc))
        settings("ку́ћа")
        assertTrue(exists(Accents.placeOnly(w.acc)))
        settings("кућа")
        compose.onNodeWithText(w.cyr).assertExists()
        assertFalse(exists(w.acc))
    }

    @Test
    fun examplesFollowTheStressSetting() {
        val marked = { word().examples.map { it.text }.firstOrNull { Accents.strip(it) != it } }
        repeat(20) { if (marked() == null) next() }
        val sr = marked()
        assertTrue("no example with stress marks in the first cards", sr != null)
        val text = sr!!.replace("[", "").replace("]", "")
        settings("ку̏ћа")
        assertTrue(exists(text))
        settings("ку́ћа")
        assertTrue(exists(Accents.placeOnly(text)))
        settings("кућа")
        assertTrue(exists(Accents.strip(text)))
        assertFalse(exists(text))
    }

    @Test
    fun schoolsOpenFromTheCardAndFromSettings() {
        val ad = "Здесь могла быть реклама вашей школы сербского языка"
        compose.onNodeWithContentDescription("Куда пойти учиться").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(exists(ad))
        back()
        assertFalse(exists(ad))
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.waitForIdle()
        click("Куда пойти учиться?")
        assertTrue(exists(ad))
    }

    @Test
    fun fontSizeReachesTheHeadword() {
        val w = word()
        val before = compose.onNodeWithText(Prefs.headword(w)).fetchSemanticsNode().size.height
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(72f) }
        compose.onNodeWithText("Размер шрифта: 72").assertExists()
        back()
        val after = compose.onNodeWithText(Prefs.headword(w)).fetchSemanticsNode().size.height
        assertTrue("headword grew from $before to $after", after > before * 1.4)
    }

    @Test
    fun sayTheWordAtOnceSkipsAWordToRecall() {
        val spoken = ArrayList<String>()
        Speaker.say = { spoken += it }
        next()
        assertEquals(emptyList<String>(), spoken)

        settings("Произносить слово сразу")
        spoken.clear()
        do next() while (Repo.isArticle(word()))
        assertEquals(listOf(word().cyr), spoken)

        settings("Перевод")
        spoken.clear()
        next()
        assertEquals(emptyList<String>(), spoken)
    }

    @Test
    fun theCardKeepsItsTranslationAndIsNotSaidAgainAfterTheArticleOnTheMarks() {
        repeat(20) { if (word().acc.isEmpty() || Repo.isArticle(word())) next() }
        val spoken = ArrayList<String>()
        Speaker.say = { spoken += it }
        settings("Произносить слово сразу", "Слово", "ку̏ћа")
        click("Показать перевод")
        spoken.clear()
        compose.mainClock.advanceTimeBy(android.view.ViewConfiguration.getDoubleTapTimeout() + 300L)
        compose.onNodeWithText(Prefs.headword(word())).performClick()
        compose.waitForIdle()
        assertTrue(exists("Ударение и долгота"))
        back()
        assertFalse("the translation is covered again", exists("Показать перевод"))
        assertEquals(emptyList<String>(), spoken)
    }

    @Test
    fun hiddenArticlesAreCountedAndShownAgain() {
        repeat(6) { if (!Repo.isArticle(word())) next() }
        val pos = word().pos
        click("Не показывать")
        val row = if (pos == "compare") "Снова показывать разборы" else "Снова показывать заметки"
        compose.onNodeWithContentDescription("Настройки").performClick()
        click(row)
        click("Отмена")
        compose.onNodeWithText("Скрыто: 1").performScrollTo().assertExists()
        click(row)
        click("Показывать")
        assertEquals(0, Repo.hiddenArticles(pos))
        assertFalse(exists("Скрыто: 1"))
    }

    @Test
    fun resetClearsTheProgress() {
        compose.onNodeWithText("Знаю").performClick()
        compose.waitForIdle()
        assertTrue(Repo.words.any { Repo.progress(it).phase > 0 })
        compose.onNodeWithContentDescription("Настройки").performClick()
        click("Сбросить прогресс")
        click("Сбросить")
        waitIo()
        assertTrue(Repo.words.none { Repo.progress(it).state != State.NEW || Repo.progress(it).phase > Repo.INTRO })
    }

    @Test
    fun lockScreenRowsChangeTheirSettings() {
        compose.onNodeWithContentDescription("Настройки").performClick()
        val now = System.currentTimeMillis()
        click("1 час")
        assertTrue(Prefs.pausedUntil in now + 59 * 60_000L..now + 61 * 60_000L)
        click("Снять паузу")
        assertEquals(0L, Prefs.pausedUntil)
        click("Не показывать во время звонков")
        assertFalse(Prefs.skipDuringCalls)
        click("Новое слово при каждом включении")
        assertTrue(Prefs.newWordEachTime)
        click("Слова на повторение в шторке")
        assertTrue(Prefs.reviewNotification)
    }

    @Test
    fun theCallsRowShowsTheGrantedPermission() {
        val inst = InstrumentationRegistry.getInstrumentation()
        grant(Manifest.permission.POST_NOTIFICATIONS)
        grant(Manifest.permission.READ_PHONE_STATE)
        // The card can show: the rows under it are those of a card that works.
        Overlay.allow(true)
        compose.onNodeWithContentDescription("Настройки").performClick()
        click("Карточка при включении экрана")
        compose.onNodeWithTag("permission:Звонки", useUnmergedTree = true).assertTextEquals("есть")
        assertFalse(exists("Без этого разрешения звонок определяется по режиму звука", substring = true))
        click("Не показывать во время звонков")
        assertFalse(exists("Надёжнее понять, идёт ли звонок"))
    }

    @Test
    fun theLockCardAppearsWhenTheScreenTurnsBackOn() {
        val inst = InstrumentationRegistry.getInstrumentation()
        grant(Manifest.permission.POST_NOTIFICATIONS)
        Overlay.allow(true)
        compose.onNodeWithContentDescription("Настройки").performClick()
        click("Карточка при включении экрана")
        assertTrue(Prefs.lockEnabled)
        Thread.sleep(1000)

        shell("input keyevent KEYCODE_SLEEP")
        Thread.sleep(1500)
        shell("input keyevent KEYCODE_WAKEUP")
        var card: LockActivity? = null
        for (i in 0 until 50) {
            inst.runOnMainSync {
                card = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<LockActivity>().firstOrNull()
            }
            if (card != null) break
            Thread.sleep(200)
        }
        assertTrue("no card on the lock screen", card != null)
        inst.runOnMainSync { card!!.finish() }
        shell("wm dismiss-keyguard")
        // A keyguard still fading out dims the screen of the test that runs next.
        val keyguard = inst.targetContext.getSystemService(android.app.KeyguardManager::class.java)
        for (i in 0 until 50) {
            if (!keyguard.isKeyguardLocked) break
            Thread.sleep(100)
        }
        Thread.sleep(500)
    }
}
