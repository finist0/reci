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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// The season of a date by tests/seasons.json, which season.test.mjs and ReciCore's SeasonTests
// read too, the setting that turns it off and the launcher entry of each season.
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
    fun theSeasonShowsByTheDayUnlessTheSettingIsOff() {
        assertEquals(true, Prefs.seasonal)
        for ((date, season) in dates) {
            Season.today = { date }
            Prefs.seasonal = true
            assertEquals("$date", season, Season.current())
            Prefs.seasonal = false
            assertEquals("$date", Season.NONE, Season.current())
        }
    }

    @Test
    fun theSettingGoesWithTheProgressFile() {
        Prefs.seasonal = false
        val out = Prefs.exportJson()
        assertEquals(false, out.getBoolean("seasonal"))
        Prefs.seasonal = true
        Prefs.importJson(out)
        assertEquals(false, Prefs.seasonal)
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
    fun theIconFollowsTheDayAndTheSetting() {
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
        Prefs.seasonal = false
        Season.showIcon(app)
        assertShows(Season.NONE)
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

    // A first start in winter through the usual entry: the screen opens again through AppActivity
    // before it switches anything, and that one puts up the icon and stays.
    @Test
    fun aFirstStartInWinterOpensTheScreenAgainBeforeTheSwitch() {
        prepared()
        Season.switchIcon = true
        Season.today = { LocalDate.of(2026, 12, 20) }
        val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(Season.launcher(app, Season.NONE))
        val first = Robolectric.buildActivity(AppActivity::class.java, launch).setup().get()
        assertTrue("the screen of the usual entry goes", first.isFinishing)
        assertEquals("nothing switched yet", Season.NONE, Season.icon(app))
        val again = shadowOf(first).nextStartedActivity
        assertNotNull(again)
        assertEquals(AppActivity::class.java.name, again.component!!.className)
        assertTrue(again.hasCategory(Intent.CATEGORY_LAUNCHER))
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
        assertEquals(flags, again.flags and flags)
        val second = Robolectric.buildActivity(AppActivity::class.java, again).setup().get()
        assertFalse("the screen opened through AppActivity stays", second.isFinishing)
        assertShows(Season.GARLAND)
        // Started again through the entry of the season, it stays: that entry does not go off.
        val third = Robolectric.buildActivity(AppActivity::class.java, Intent(launch).setComponent(Season.launcher(app, Season.GARLAND))).setup().get()
        assertFalse(third.isFinishing)
    }

    @Test
    fun theTestsLeaveTheIconAsItIs() {
        Season.today = { LocalDate.of(2026, 12, 20) }
        Season.showIcon(app)
        assertShows(Season.NONE)
    }
}
