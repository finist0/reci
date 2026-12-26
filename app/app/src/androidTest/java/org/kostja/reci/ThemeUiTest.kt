package org.kostja.reci

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.lock.LockActivity
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.Palette
import org.kostja.reci.ui.Palettes
import org.kostja.reci.ui.WinterPalette
import org.kostja.reci.ui.WinterTheme

// Авто and the palettes picked in the settings and seen on the screen as the system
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

    private fun tap(tag: String) = compose.pickTheme(tag)

    private fun openSettings() {
        compose.openSettings("Тема")
        compose.waitForIdle()
    }

    private fun back() {
        compose.onNodeWithContentDescription("Назад").performClick()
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

    // Своя тема as 2.14 kept it: its colours and the palette nearest to them, for older versions.
    private fun ownTheme(theme: Int, dark: Boolean, colors: List<String>) {
        val (bg, card, accent, word) = colors
        inst.targetContext.getSharedPreferences("prefs", android.content.Context.MODE_PRIVATE).edit()
            .putString("theme_mode", "custom").putInt("theme", theme).putBoolean("custom_dark", dark)
            .putString("custom_bg", bg).putString("custom_card", card).putString("custom_accent", accent).putString("custom_word", word)
            .commit()
        activity.recreate()
        compose.awaitCard()
    }

    // Своя тема is gone after 2.14: a phone that kept it shows the palette stored with it, the one
    // nearest to its colours, whatever the system, and the settings have no tile for it.
    @Test
    fun ownThemeOfAnOlderVersionShowsThePaletteNearestToIt() {
        ownTheme(5, true, listOf("#000000", "#1E1E1E", "#F2B84B", "#FFFFFF"))
        assertEquals("custom", Prefs.themeMode)
        shows(Palettes[5])
        night(true)
        shows(Palettes[5])
        night(false)
        openSettings()
        compose.onNodeWithTag("theme:Ноћ").assertExists()
        compose.onNodeWithTag("theme:Своя").assertDoesNotExist()
        compose.onNodeWithText("Своя").assertDoesNotExist()
        shows(Palettes[5])
        tap("theme:Липа")
        assertEquals("palette", Prefs.themeMode)
        shows(Palettes[2])
    }

    // A file saved by a version before the modes, with Ноћ picked, replaces the palette of Своя.
    @Test
    fun anOldFileBringsItsPalette() {
        ownTheme(1, false, listOf("#E9EEF6", "#FFFFFF", "#2F5DA8", "#1F3A5F"))
        shows(Palettes[1])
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
    fun theWinterScreensAreTheSharedOnes() {
        val modes = (0 until winter.getJSONArray("modes").length()).map { winter.getJSONArray("modes").getString(it) }
        val titles = (0 until winter.getJSONArray("titles").length()).map { winter.getJSONArray("titles").getString(it) }
        assertEquals(modes, WinterTheme.entries.map { it.mode })
        assertEquals(titles, WinterTheme.entries.map { it.title })
        assertEquals(winter.getJSONObject("palette").getString("name"), WinterPalette.name)
        openSettings()
        for ((i, mode) in modes.withIndex()) {
            compose.winterTheme(mode).assertContentDescriptionEquals("${titles[i]}, ${i + 1} / ${modes.size}")
            compose.onNodeWithText(titles[i], useUnmergedTree = true).assertExists()
        }
    }

    // A winter theme picked is marked, the picture lies under the card, and both stay when the
    // activity is made again.
    @Test
    fun aWinterThemeIsPickedAndStays() {
        openSettings()
        compose.winterTheme("winter-fir").assertIsNotSelected()
        tap("theme:winter-fir")
        assertEquals("winter-fir", Prefs.themeMode)
        compose.winterTheme("winter-fir").assertIsSelected()
        compose.winterTheme("winter-snow").assertIsNotSelected()
        tap("theme:winter-aurora")
        compose.winterTheme("winter-aurora").assertIsSelected()
        compose.winterTheme("winter-fir").assertIsNotSelected()
        activity.recreate()
        compose.waitForIdle()
        assertEquals("winter-aurora", Prefs.themeMode)
        compose.waitUntil(30_000) { runCatching { compose.winterTheme("winter-aurora").assertIsSelected() }.isSuccess }
        back()
        compose.waitUntil(30_000) { runCatching { compose.onNodeWithTag("winterArtwork").assertExists() }.isSuccess }
    }

    // The screen itself and the button under it both choose, and the row begins at the chosen theme.
    @Test
    fun aTapOnAScreenOrItsButtonChoosesAndTheRowBeginsThere() {
        openSettings()
        compose.winterTheme("winter-frost").performClick()
        compose.waitForIdle()
        assertEquals("winter-frost", Prefs.themeMode)
        compose.winterTheme("winter-snow")
        compose.onNodeWithContentDescription("Выбрать, Снегопад").performClick()
        compose.waitForIdle()
        assertEquals("winter-snow", Prefs.themeMode)
        Prefs.pickTheme("winter-drifts", WinterTheme.FALLBACK)
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        compose.enterSettingsSection("Тема")
        compose.onNodeWithTag("theme:winter-drifts").assertIsSelected()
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
