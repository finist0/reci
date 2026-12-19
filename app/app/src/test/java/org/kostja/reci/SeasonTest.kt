package org.kostja.reci

import android.content.Context
import android.content.pm.PackageManager
import java.io.File
import java.time.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Season
import org.kostja.reci.ui.AppActivity
import android.content.ComponentName
import android.content.Intent
import android.media.AudioManager
import android.os.PowerManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// The season of a date by tests/seasons.json, which season.test.mjs and ReciCore's SeasonTests
// read too, and the launcher entry of each season.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SeasonTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val pm get() = app.packageManager
    private val fixture = JSONObject(File("../../tests/seasons.json").readText()).getJSONArray("dates")
    private val dates = (0 until fixture.length()).map { fixture.getJSONArray(it).let { d -> LocalDate.parse(d.getString(0)) to d.getString(1) } }

    @Before
    fun fresh() {
        app.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs.init(app)
    }

    @Test
    fun eachDateOfTheFixtureGetsItsSeason() {
        assertTrue(dates.size > 15)
        for ((date, season) in dates) assertEquals("$date", season, Season.of(date))
    }

    @Test
    fun theTestsRunOnASummerDayWithTheIconLeftAlone() {
        assertEquals(SUMMER, Season.today())
        assertEquals(Season.NONE, Season.current())
        assertEquals(false, Season.switchIcon)
    }

    @Test
    fun theSeasonShowsByTheDay() {
        for ((date, season) in dates) {
            Season.today = { date }
            assertEquals("$date", season, Season.current())
        }
    }

    // The switch of the seasonal look is gone: one left on the phone or in a progress file of an
    // older version turns nothing off, and a new file has none.
    @Test
    fun anOldSwitchOfTheSeasonalLookTurnsNothingOff() {
        Season.today = { LocalDate.of(2026, 12, 20) }
        app.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().putBoolean("seasonal", false).commit()
        assertEquals(Season.GARLAND, Season.current())
        Prefs.importJson(Prefs.exportJson().put("seasonal", false))
        assertEquals(Season.GARLAND, Season.current())
        assertEquals(false, Prefs.exportJson().has("seasonal"))
    }

    private fun state(season: String) = pm.getComponentEnabledSetting(Season.launcher(app, season))

    private fun assertShows(season: String) {
        assertEquals(season, Season.icon(app))
        for (s in Season.ALL) {
            val on = state(s) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (s == Season.NONE && state(s) == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            assertEquals("the entry of '$s' with the icon of '$season' up", s == season, on)
        }
    }

    @Test
    fun eachSeasonPutsUpItsOwnLauncherEntryAndTheUsualOneComesBack() {
        Season.switchIcon = true
        assertEquals("org.kostja.reci.ui.MainActivity", Season.launcher(app, Season.NONE).className)
        assertShows(Season.NONE)
        for (season in listOf(Season.SNOW, Season.GARLAND, Season.SNOW, Season.NONE, Season.GARLAND, Season.NONE)) {
            Season.showIcon(app, season)
            assertShows(season)
        }
        // Back to the usual one, every entry is as the manifest has it.
        for (s in Season.ALL) assertEquals(s, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, state(s))
    }

    @Test
    fun theIconFollowsTheDay() {
        Season.switchIcon = true
        for ((date, season) in listOf(LocalDate.of(2026, 11, 30) to "", LocalDate.of(2026, 12, 1) to "snow",
            LocalDate.of(2026, 12, 15) to "garland", LocalDate.of(2027, 1, 16) to "snow", LocalDate.of(2027, 3, 1) to "")) {
            Season.today = { date }
            Season.showIcon(app)
            assertShows(season)
        }
        Season.today = { LocalDate.of(2026, 12, 20) }
        Season.showIcon(app)
        assertShows(Season.GARLAND)
    }

    // Only the usual entry going off closes the screen opened through it; no other switch does.
    @Test
    fun onlyTheUsualEntryGoingOffClosesTheScreenOpenedThroughIt() {
        Season.switchIcon = true
        val own = ComponentName(app, AppActivity::class.java)
        val usual = Season.launcher(app, Season.NONE)
        val snow = Season.launcher(app, Season.SNOW)
        val garland = Season.launcher(app, Season.GARLAND)
        assertTrue(Season.closes(app, usual, Season.SNOW))
        assertTrue(Season.closes(app, usual, Season.GARLAND))
        for (opened in listOf(own, snow, garland, null)) assertFalse("$opened", Season.closes(app, opened, Season.SNOW))
        Season.showIcon(app, Season.SNOW)
        assertFalse("nothing to switch", Season.closes(app, usual, Season.SNOW))
        for (opened in listOf(usual, snow, garland, own)) {
            assertFalse("snow to garland, $opened", Season.closes(app, opened, Season.GARLAND))
            assertFalse("snow to none, $opened", Season.closes(app, opened, Season.NONE))
        }
        Season.showIcon(app, Season.GARLAND)
        for (opened in listOf(usual, snow, garland, own)) assertFalse("garland to none, $opened", Season.closes(app, opened, Season.NONE))
        Season.switchIcon = false
        Season.showIcon(app, Season.NONE)
        assertFalse("the tests switch nothing", Season.closes(app, usual, Season.SNOW))
    }

    private fun prepared() {
        Prefs.intro = org.kostja.reci.data.Intro.State(pairAsked = true, offerLeft = 0, offerAt = 0)
        org.kostja.reci.data.Intro.showing.value = org.kostja.reci.data.Intro.Show.NONE
    }

    private val winter get() = dates.first { it.second == Season.GARLAND }.first

    private fun through(season: String?) = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(if (season == null) ComponentName(app, AppActivity::class.java) else Season.launcher(app, season))

    // A first start in winter through the usual entry: turning that entry off would close the
    // screen, so the icon waits while the app is on the screen, also through a screen going off,
    // and goes up as the user leaves the app.
    @Test
    fun theIconThatClosesTheScreenGoesUpAsTheUserLeavesTheApp() {
        prepared()
        Season.switchIcon = true
        Season.today = { winter }
        val screen = Robolectric.buildActivity(AppActivity::class.java, through(Season.NONE)).setup()
        assertFalse("the screen stays", screen.get().isFinishing)
        assertNull("nothing opens again", shadowOf(screen.get()).nextStartedActivity)
        assertShows(Season.NONE)
        // The screen of the phone goes off, or a call rings over the app: the user has not left.
        val power = shadowOf(app.getSystemService(PowerManager::class.java))
        power.setIsInteractive(false)
        screen.pause().stop()
        assertShows(Season.NONE)
        power.setIsInteractive(true)
        screen.restart().resume()
        val audio = app.getSystemService(AudioManager::class.java)
        audio.mode = AudioManager.MODE_RINGTONE
        screen.pause().stop()
        assertShows(Season.NONE)
        audio.mode = AudioManager.MODE_NORMAL
        screen.restart().resume()
        assertShows(Season.NONE)
        // The home screen, the recent apps, another app.
        screen.userLeaving().pause().stop()
        assertShows(Season.GARLAND)
    }

    // An activity the app starts itself over the screen (here the share sheet) leaves the icon
    // as it is: switching it would take the task, that activity with it, and Back would not come
    // back to the app. The icon goes up as the user leaves the app afterwards.
    @Test
    fun anActivityTheAppStartsLeavesTheIconAsItIs() {
        prepared()
        Season.switchIcon = true
        Season.today = { winter }
        val screen = Robolectric.buildActivity(AppActivity::class.java, through(Season.NONE)).setup()
        val share = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "kuća"), "share")
        screen.get().startActivity(share)
        assertNotNull(shadowOf(screen.get()).nextStartedActivity)
        screen.userLeaving().pause().stop()
        assertShows(Season.NONE)
        // Back from the share sheet: the same screen again.
        screen.restart().resume()
        assertFalse(screen.get().isFinishing)
        assertShows(Season.NONE)
        screen.userLeaving().pause().stop()
        assertShows(Season.GARLAND)
    }

    // A switch that closes no screen goes up as the app comes on the screen, as before: a screen
    // the lock card opened through AppActivity itself, and the entry of the snow giving way to
    // the one of the garland.
    @Test
    fun aSwitchThatClosesNothingGoesUpAtOnce() {
        prepared()
        Season.switchIcon = true
        Season.today = { dates.first { it.second == Season.SNOW }.first }
        val lock = Robolectric.buildActivity(AppActivity::class.java, through(null)).setup()
        assertFalse(lock.get().isFinishing)
        assertShows(Season.SNOW)
        Season.today = { winter }
        val snow = Robolectric.buildActivity(AppActivity::class.java, through(Season.SNOW)).setup()
        assertFalse(snow.get().isFinishing)
        assertShows(Season.GARLAND)
    }

    @Test
    fun theTestsLeaveTheIconAsItIs() {
        Season.today = { LocalDate.of(2026, 12, 20) }
        Season.showIcon(app)
        assertShows(Season.NONE)
    }
}
