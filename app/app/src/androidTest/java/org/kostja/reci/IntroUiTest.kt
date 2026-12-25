package org.kostja.reci

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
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
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.Intro
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.WhatsNew
import org.kostja.reci.lock.LockService
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.DeckInput
import org.kostja.reci.ui.ImportActivity
import org.kostja.reci.ui.ImportSession
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The first start screens: the language pair, the lock screen offer and the steps it shows in
// the settings: ./gradlew connectedDebugAndroidTest.
@RunWith(AndroidJUnit4::class)
class IntroUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<AppActivity>? = null
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext

    // Earlier test classes may have left news open in this process.
    private fun start(intro: Intro.State, lockEnabled: Boolean = false, news: Boolean = false, crash: Boolean = false) {
        FakeServer.install(closeNotice = true)
        WhatsNew.close()
        Intro.leftScreen()
        freshPrefs { putBoolean("lock_enabled", lockEnabled) }
        Prefs.intro = intro
        if (news) {
            Prefs.whatsNewSeen = "9.8"
            WhatsNew.check("""[{"version": "9.9", "items": [{"text": "Новое в 9.9"}]}]""", "9.9", fresh = false)
        }
        if (crash) File(ctx.filesDir, "crash-v2.txt").writeText("java.lang.IllegalStateException: boom")
        Intro.showing.value = Intro.Show.NONE
        waitIo()
        activity = ActivityScenario.launch(AppActivity::class.java)
        // The app reads the decks an earlier class changed anew as it comes up, with no choice on screen.
        waitIo()
        compose.waitForIdle()
    }

    // The mode of drawing over other apps this test found: some tests change it, and it is put
    // back after each.
    private lateinit var overlayFound: String

    @Before
    fun readOverlay() {
        overlayFound = Overlay.mode()
    }

    @After
    fun close() {
        activity?.close()
        File(ctx.filesDir, "crash-v2.txt").delete()
        Intro.showing.value = Intro.Show.NONE
        // A test that failed before its offer was answered leaves it due: the next class that
        // starts the app without fresh settings would show it over its screens.
        Prefs.intro = Intro.done(Prefs.intro)
        Prefs.lockEnabled = false
        LockService.sync(ctx)
        Overlay.set(overlayFound)
        if (Prefs.deck != "sr-ru") {
            val switched = CountDownLatch(1)
            Repo.switchDeck("sr-ru") { switched.countDown() }
            assertTrue("deck did not switch", switched.await(60, TimeUnit.SECONDS))
            waitIo()
        }
    }

    private fun overlay(allowed: Boolean) = Overlay.allow(allowed)

    private fun click(text: String) {
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun has(tag: String) = runCatching { compose.onNodeWithTag(tag, useUnmergedTree = true).assertExists() }.isSuccess

    private fun hasText(text: String) = runCatching { compose.onNodeWithText(text, substring = true).assertExists() }.isSuccess

    // Away and back, as from the system settings: the screen reads the permissions again.
    private fun comeBack() {
        activity!!.moveToState(Lifecycle.State.CREATED)
        activity!!.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    @Test
    fun aNewUserChoosesTheLanguagesThenIsOfferedTheCardOnTheNextStartAndPutsItOff() {
        start(Intro.begin(fresh = true))
        assertTrue(has("pair"))
        assertFalse(has("lockOffer"))
        tap("target:ru")
        assertTrue("Russian is translated into Serbian", has("native:sr"))
        tap("target:sr")
        tap("native:en")
        assertTrue("the translations leave the interface alone", hasText("Начать"))
        tap("ui:en")
        assertTrue(hasText("Start"))
        tap("ui:ru")
        click("Начать")
        compose.waitUntil(30_000) { Prefs.deck == "sr-en" && Repo.current() != null }
        assertTrue(Prefs.intro.pairAsked)
        assertFalse(has("pair"))
        // Not over the card just chosen, where the tour of the card comes: on the next start.
        assertFalse("not on the start the languages were chosen on", has("lockOffer"))
        comeBack()
        assertTrue(has("lockOffer"))

        val now = System.currentTimeMillis()
        click("Позже")
        assertFalse(has("lockOffer"))
        assertEquals(1, Prefs.intro.offerLeft)
        assertTrue(Prefs.intro.offerAt in now + Intro.LATER - 60_000..now + Intro.LATER + 60_000)
        activity!!.recreate()
        compose.waitForIdle()
        assertFalse(has("pair") || has("lockOffer"))
    }

    private fun awaitText(text: String) = compose.waitUntil(60_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun importScreen(use: (ImportActivity) -> Unit) = inst.runOnMainSync {
        use(ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).filterIsInstance<ImportActivity>().single())
    }

    @Test
    fun theWayToTheImportAndBackLeavesTheChoiceOpen() {
        start(Intro.begin(fresh = true))
        assertTrue(hasText("Можно импортировать колоду Anki для любого языка"))
        tap("target:ru")
        tap("pairImport")
        awaitText("Выбрать колоду из готового каталога")
        assertFalse("a list would be of a pair nobody chose", hasText("Создать новый список"))
        importScreen { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(60_000) { has("pair") }
        assertFalse(Prefs.intro.pairAsked)
        assertTrue("the choice begun stays", has("native:sr"))
        click("Начать")
        compose.waitUntil(30_000) { Prefs.deck.startsWith("ru-") && Repo.current() != null }
    }

    @Test
    fun aDeckOfALanguageTheAppDoesNotHaveIsStudiedAtOnce() {
        val file = File(ctx.cacheDir, "route-fixtures/modern.apkg")
        file.parentFile!!.mkdirs()
        inst.context.assets.open("anki/modern.apkg").use { from -> file.outputStream().use { from.copyTo(it) } }
        try {
            start(Intro.begin(fresh = true))
            tap("pairImport")
            awaitText("Выбрать колоду из готового каталога")
            importScreen {
                val session = it.onRetainCustomNonConfigurationInstance() as ImportSession
                session.take(DeckInput.Document(FileProvider.getUriForFile(ctx, ctx.packageName + ".route-fixtures", file)))
            }
            awaitText("Предпросмотр")
            click("Предпросмотр")
            awaitText("Сохранить и учить")
            assertFalse(hasText("Сохранить колоду"))
            importScreen {
                val session = it.onRetainCustomNonConfigurationInstance() as ImportSession
                session.name = "First start"
                session.learned = "fi"
                session.translation = "ru"
            }
            compose.waitForIdle()
            click("Сохранить и учить")
            compose.waitUntil(60_000) { Prefs.deck == "pair.fi.ru" && Prefs.intro.pairAsked && Repo.current()?.imported == true }
            compose.waitUntil(60_000) {
                var back = false
                inst.runOnMainSync {
                    back = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).any { it is AppActivity }
                }
                back && !has("pair")
            }
            activity!!.recreate()
            compose.waitForIdle()
            assertFalse(has("pair"))
        } finally {
            file.delete()
            freshPrefs()
            ImportLibrary(ctx).use { db -> db.families().filter { it.name == "First start" }.forEach { db.delete(it.id, db.revision) } }
            Repo.refreshLibrary()
            waitIo()
        }
    }

    @Test
    fun startKeepsTheGuess() {
        start(Intro.begin(fresh = true))
        click("Начать")
        assertFalse(has("pair"))
        comeBack()
        assertTrue(has("lockOffer"))
        assertEquals("sr-ru", Prefs.deck)
    }

    @Test
    fun yesShowsTheStepsAndTheSettingsLightThemUpOneByOne() {
        if (Build.VERSION.SDK_INT >= 33) inst.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.POST_NOTIFICATIONS)
        overlay(false)
        start(Intro.begin(fresh = false))
        assertFalse("an update is not asked for the languages", has("pair"))
        click("Да, настроить")
        assertTrue(hasText("Два шага в настройках"))
        click("Открыть настройки")
        assertFalse(has("lockOffer"))
        assertEquals(0, Prefs.intro.offerLeft)
        assertTrue(has("lockGuide"))
        assertTrue(has("highlighted:Карточка при включении экрана"))

        click("Карточка при включении экрана")
        assertTrue(Prefs.lockEnabled)
        assertFalse(has("highlighted:Карточка при включении экрана"))
        assertTrue(has("highlighted:Поверх других окон"))

        overlay(true)
        comeBack()
        assertFalse(has("highlighted:Поверх других окон"))
        assertTrue(hasText("Готово!"))
    }

    @Test
    fun aTurnedScreenKeepsTheSettingsWithTheSteps() {
        start(Intro.begin(fresh = false))
        click("Да, настроить")
        click("Открыть настройки")
        activity!!.recreate()
        compose.waitForIdle()
        assertTrue(has("lockGuide"))
        assertTrue(has("highlighted:Карточка при включении экрана"))
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertFalse(has("lockGuide"))
        compose.onNodeWithText("Знаю").assertExists()
    }

    @Test
    fun aCrashReportPutsTheOfferOffToTheNextStart() {
        start(Intro.begin(fresh = false), crash = true)
        assertFalse(has("lockOffer"))
        click("Не отправлять")
        activity!!.recreate()
        compose.waitForIdle()
        assertFalse("not on the start that showed the report", has("lockOffer"))
        comeBack()
        assertTrue(has("lockOffer"))
    }

    @Test
    fun backPutsTheOfferOffLikeLater() {
        start(Intro.begin(fresh = false))
        assertTrue(has("lockOffer"))
        activity!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertFalse(has("lockOffer"))
        assertEquals(0, Prefs.intro.offerLeft)
    }

    @Test
    fun anUpdateWhoseCardWorksIsNotOfferedIt() {
        overlay(true)
        start(Intro.begin(fresh = false), lockEnabled = true)
        assertFalse(has("lockOffer"))
        assertEquals(0, Prefs.intro.offerLeft)
    }

    @Test
    fun theNewsOfAnUpdatePutTheOfferOffToTheNextStart() {
        start(Intro.begin(fresh = false), news = true)
        assertTrue(has("whatsNew"))
        assertFalse(has("lockOffer"))
        click("Понятно")
        activity!!.recreate()
        compose.waitForIdle()
        assertFalse("not on the start that showed the news", has("lockOffer"))
        assertEquals(1, Prefs.intro.offerLeft)
        comeBack()
        assertTrue(has("lockOffer"))
    }
}
