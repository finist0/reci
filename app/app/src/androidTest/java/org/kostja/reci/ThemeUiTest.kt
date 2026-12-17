package org.kostja.reci

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.lock.LockActivity
import org.kostja.reci.ui.CustomTheme
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.Palette
import org.kostja.reci.ui.Palettes
import org.kostja.reci.ui.WinterPalette
import org.kostja.reci.ui.WinterTheme

// Авто, the palettes and Своя тема picked in the settings and seen on the screen as the system
// goes dark and light: `cmd uimode night` switches it for the whole emulator, as the quick
// settings tile does.
@RunWith(AndroidJUnit4::class)
class ThemeUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<AppActivity>
    private val inst get() = InstrumentationRegistry.getInstrumentation()

    private fun night(on: Boolean) {
        val mask = Configuration.UI_MODE_NIGHT_MASK
        val want = if (on) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        // The activity on screen is made again if its mode changes.
        var old: Activity? = null
        inst.runOnMainSync {
            old = monitor.getActivitiesInStage(Stage.RESUMED).firstOrNull()?.takeIf { it.resources.configuration.uiMode and mask != want }
        }
        ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand("cmd uimode night ${if (on) "yes" else "no"}"))
            .use { it.readBytes() }
        compose.waitUntil(10_000) { inst.targetContext.applicationContext.resources.configuration.uiMode and mask == want }
        // No compose call may run until the old activity is gone: waitForIdle() takes the first
        // compose root still attached and waits for a post on it. If that root is detached
        // between the two, the post stays in the queue of the detached view, and the test waits
        // until it is timed out.
        old?.let { gone ->
            compose.waitUntil(30_000) {
                var done = false
                inst.runOnMainSync {
                    done = monitor.getLifecycleStageOf(gone) == Stage.DESTROYED && monitor.getActivitiesInStage(Stage.RESUMED).isNotEmpty()
                }
                done
            }
        }
        inst.waitForIdleSync()
    }

    // The night mode of the device before the test, put back after it: it outlives the run.
    private lateinit var nightFound: String

    @Before
    fun freshStart() {
        nightFound = shellOut("cmd uimode night").substringAfter("Night mode:").trim()
        night(false)
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.awaitCard()
    }

    // A test that fails halfway must not leave the next ones in the dark.
    @After
    fun close() {
        night(false)
        activity.close()
        when (nightFound) {
            "no" -> {}
            "yes" -> night(true)
            else -> {
                shellOut("cmd uimode night $nightFound")
                inst.waitForIdleSync()
            }
        }
    }

    private fun background() = compose.onRoot().captureToImage().toPixelMap().let { it[2, it.height / 2] }

    private fun shows(p: Palette) {
        // The activity is recreated for the new theme; the old one may still be on screen.
        runCatching { compose.waitUntil(30_000) { runCatching { background() == p.bg }.getOrDefault(false) } }
        assertEquals(p.name, p.bg, compose.screenColour())
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun openSettings() {
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
    }

    @Test
    fun aNewInstallFollowsTheSystem() {
        assertEquals("auto", Prefs.themeMode)
        shows(Palettes[2])
        night(true)
        shows(Palettes[7])
        openSettings()
        shows(Palettes[7])
        night(false)
        shows(Palettes[2])
    }

    @Test
    fun theLockCardFollowsTheSystemToo() {
        activity.close()
        night(true)
        val ctx = inst.targetContext
        val lock = ActivityScenario.launch<LockActivity>(Intent(ctx, LockActivity::class.java))
        compose.awaitCard()
        shows(Palettes[7])
        night(false)
        shows(Palettes[2])
        lock.close()
    }

    @Test
    fun aPickedPaletteStaysWhateverTheSystem() {
        openSettings()
        tap("theme:Ноћ")
        assertEquals("palette", Prefs.themeMode)
        assertEquals(5, Prefs.theme)
        shows(Palettes[5])
        night(true)
        shows(Palettes[5])
        tap("theme:Липа")
        shows(Palettes[2])
        night(false)
        shows(Palettes[2])
        tap("theme:Авто")
        assertEquals("auto", Prefs.themeMode)
        night(true)
        shows(Palettes[7])
    }

    @Test
    fun theEditorAppliesTheColoursPicked() {
        openSettings()
        tap("theme:Своя")
        compose.onNodeWithText("Своя тема").assertExists()
        // It starts from the palette on screen.
        tap("swatch:bg:#EEF2E6")
        compose.onNodeWithTag("warning:word").assertDoesNotExist()
        compose.onNodeWithText("Тёмная").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        for (s in listOf("bg:#000000", "card:#14305A", "accent:#C89B22", "word:#8E96A3")) tap("swatch:$s")
        compose.onNodeWithTag("warning:word").assertExists()
        compose.onNodeWithTag("warning:accent").assertDoesNotExist()
        tap("swatch:word:#FFFFFF")
        compose.onNodeWithTag("warning:word").assertDoesNotExist()
        // Nothing changes until the button.
        assertEquals("auto", Prefs.themeMode)
        shows(Palettes[2])
        compose.onNodeWithText("Применить").performClick()
        compose.waitForIdle()
        val c = CustomTheme(true, 0x000000, 0x14305A, 0xC89B22, 0xFFFFFF)
        assertEquals("custom", Prefs.themeMode)
        assertEquals(c, CustomTheme.stored)
        assertEquals(5, Prefs.theme)
        compose.onNodeWithText("Настройки").assertExists()
        shows(c.palette)
        night(true)
        night(false)
        shows(c.palette)
        activity.recreate()
        shows(c.palette)

        // Opened again, it shows the colours applied.
        tap("theme:Своя")
        tap("swatch:accent:#51B296")
        back()
        assertEquals(c, CustomTheme.stored)
        tap("theme:Своя")
        compose.onNodeWithTag("warning:word").assertDoesNotExist()
        tap("swatch:word:#8E96A3")
        compose.onNodeWithTag("warning:word").assertExists()
    }

    // Colours applied from the swatches of an older version show picked, first in their rows,
    // and stay there to be picked back.
    @Test
    fun theEditorKeepsColoursOfOldSwatches() {
        val old = CustomTheme(true, 0x121212, 0x241A1F, 0x8A4E7A, 0x7D8594)
        Prefs.saveCustomTheme(old.dark, old.hex, old.nearest)
        shows(old.palette)
        openSettings()
        tap("theme:Своя")
        for (s in listOf("bg:#121212", "card:#241A1F", "accent:#8A4E7A", "word:#7D8594")) {
            compose.onNodeWithTag("swatch:$s").assertIsSelected()
        }
        compose.onNodeWithTag("warning:accent").assertExists()
        tap("swatch:bg:#0B2245")
        compose.onNodeWithTag("swatch:bg:#121212").assertIsNotSelected()
        compose.onNodeWithTag("swatch:bg:#0B2245").assertIsSelected()
        tap("swatch:bg:#121212")
        tap("swatch:accent:#D880B6")
        compose.onNodeWithTag("warning:accent").assertDoesNotExist()
        tap("swatch:accent:#8A4E7A")
        // The light base has none of them; back on the dark one they are offered again.
        compose.onNodeWithText("Светлая").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("swatch:bg:#121212").assertDoesNotExist()
        compose.onNodeWithText("Тёмная").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithTag("swatch:bg:#111612").assertIsSelected()
        tap("swatch:bg:#121212")
        tap("swatch:card:#241A1F")
        tap("swatch:accent:#8A4E7A")
        tap("swatch:word:#7D8594")
        compose.onNodeWithText("Применить").performClick()
        compose.waitForIdle()
        assertEquals(old, CustomTheme.stored)
        shows(old.palette)
    }

    // Applied untouched, a theme of old swatches stays as it was.
    @Test
    fun theEditorAppliesOldColoursUntouched() {
        val old = CustomTheme(true, 0x000000, 0x1E1E1E, 0xF2B84B, 0xFFFFFF)
        Prefs.saveCustomTheme(old.dark, old.hex, old.nearest)
        openSettings()
        tap("theme:Своя")
        compose.onNodeWithTag("swatch:card:#1E1E1E").assertIsSelected()
        compose.onNodeWithTag("swatch:bg:#000000").assertIsSelected()
        compose.onNodeWithTag("swatch:accent:#F2B84B").assertIsSelected()
        compose.onNodeWithText("Применить").performClick()
        compose.waitForIdle()
        assertEquals(old, CustomTheme.stored)
        assertEquals(5, Prefs.theme)
        shows(old.palette)
    }

    @Test
    fun theEditorKeepsItsColoursThroughANightSwitch() {
        openSettings()
        tap("theme:Своя")
        compose.onNodeWithText("Тёмная").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        tap("swatch:bg:#000000")
        night(true)
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithText("Применить").assertExists() }.isSuccess }
        compose.onNodeWithText("Применить").performClick()
        compose.waitForIdle()
        assertEquals(0x000000, CustomTheme.stored!!.bg)
        assertTrue(CustomTheme.stored!!.dark)
    }

    // A file saved by a version before the modes, with Ноћ picked, replaces Своя.
    @Test
    fun anOldFileBringsItsPalette() {
        Prefs.saveCustomTheme(false, listOf("#E9EEF6", "#FFFFFF", "#2F5DA8", "#1F3A5F"), 1)
        shows(CustomTheme.stored!!.palette)
        Backup.import("""{"app": "reci", "format": 1, "prefs": {"theme": 5}, "progress": {}}""")
        shows(Palettes[5])
        night(true)
        shows(Palettes[5])
    }

    // tests/winter-themes.json is shared with the JVM, iPhone and web tests (copied into the test
    // APK by the copyFixtures task of the build).
    private val winter by lazy {
        JSONObject(inst.context.assets.open("winter-themes.json").use { it.readBytes().decodeToString() })
    }

    @Test
    fun theWinterTilesAreTheSharedOnes() {
        val modes = (0 until winter.getJSONArray("modes").length()).map { winter.getJSONArray("modes").getString(it) }
        val titles = (0 until winter.getJSONArray("titles").length()).map { winter.getJSONArray("titles").getString(it) }
        assertEquals(modes, WinterTheme.entries.map { it.mode })
        assertEquals(titles, WinterTheme.entries.map { it.title })
        assertEquals(winter.getJSONObject("palette").getString("name"), WinterPalette.name)
        openSettings()
        for (mode in modes) compose.onNodeWithTag("theme:$mode").assertExists()
        for (title in titles) compose.onNodeWithText(title.replaceFirst(' ', '\n')).assertExists()
    }

    // A winter tile picked is marked, the picture lies under the card, and both stay when the
    // activity is made again.
    @Test
    fun aWinterThemeIsPickedAndStays() {
        openSettings()
        compose.onNodeWithTag("theme:winter-fir").assertIsNotSelected()
        tap("theme:winter-fir")
        assertEquals("winter-fir", Prefs.themeMode)
        compose.onNodeWithTag("theme:winter-fir").assertIsSelected()
        compose.onNodeWithTag("theme:winter-snow").assertIsNotSelected()
        tap("theme:winter-aurora")
        compose.onNodeWithTag("theme:winter-aurora").assertIsSelected()
        compose.onNodeWithTag("theme:winter-fir").assertIsNotSelected()
        activity.recreate()
        compose.waitForIdle()
        assertEquals("winter-aurora", Prefs.themeMode)
        compose.waitUntil(30_000) { runCatching { compose.onNodeWithTag("theme:winter-aurora").assertIsSelected() }.isSuccess }
        back()
        compose.waitUntil(30_000) { runCatching { compose.onNodeWithTag("winterArtwork").assertExists() }.isSuccess }
    }

    @Test
    fun aPaletteTakesTheArtworkAway() {
        Prefs.pickTheme("winter-snow", WinterTheme.FALLBACK)
        activity.recreate()
        compose.waitUntil(30_000) { runCatching { compose.onNodeWithTag("winterArtwork").assertExists() }.isSuccess }
        openSettings()
        tap("theme:Ноћ")
        back()
        compose.waitForIdle()
        compose.onNodeWithTag("winterArtwork").assertDoesNotExist()
        shows(Palettes[5])
    }

    // A mode of a later version is no winter tile: the card shows Мастило, as it did before.
    @Test
    fun anUnknownModeShowsMastilo() {
        Prefs.pickTheme("winter-future", winter.getInt("fallback"))
        activity.recreate()
        shows(Palettes[winter.getInt("fallback")])
        compose.onNodeWithTag("winterArtwork").assertDoesNotExist()
    }
}
