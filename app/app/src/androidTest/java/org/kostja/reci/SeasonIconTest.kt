package org.kostja.reci

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Intro
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Season
import org.kostja.reci.ui.AppActivity

// The icon of the season on the device, where the launcher entry going off closes the screen
// opened through it: started through the usual entry in winter, the app keeps the usual icon
// while it is on the screen, also through the screen of the phone going off and an activity
// it starts itself (Back comes back to the same screen), and puts up the icon of the season as
// the user leaves it: for the home screen, by Back on the card, for another app. SeasonTest
// checks the same steps on Robolectric. The icon goes back to the usual one after each test;
// the runner keeps it as it is for the others.
@RunWith(AndroidJUnit4::class)
class SeasonIconTest {
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = inst.targetContext
    private val monitor get() = ActivityLifecycleMonitorRegistry.getInstance()

    // A day of the garland in tests/seasons.json.
    private val winter = LocalDate.of(2026, 12, 20)

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        // No intro over the card: it would take Back.
        Prefs.intro = Intro.State(pairAsked = true, offerLeft = 0, offerAt = 0)
        Season.switchIcon = true
        Season.showIcon(ctx, Season.NONE)
        assertEquals(Season.NONE, Season.icon(ctx))
        Season.today = { winter }
    }

    @After
    fun usualIconAgain() {
        inst.runOnMainSync {
            for (st in listOf(Stage.RESUMED, Stage.PAUSED, Stage.STOPPED)) monitor.getActivitiesInStage(st).forEach(Activity::finish)
        }
        Season.showIcon(ctx, Season.NONE)
        Season.switchIcon = false
        Season.today = { ReciTestRunner.SUMMER }
    }

    private fun shell(cmd: String) = shellOut(cmd)

    // Waits for a condition, looking at it every 100ms, at most `ms`.
    private fun until(what: String, ms: Long = 15_000, ok: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + ms
        while (!ok()) {
            assertTrue("waited ${ms}ms for $what", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(100)
        }
    }

    private fun stage(a: Activity): Stage {
        var s: Stage? = null
        inst.runOnMainSync { s = monitor.getLifecycleStageOf(a) }
        return s!!
    }

    private fun opened(): AppActivity {
        var screen: AppActivity? = null
        until("the screen of the app") {
            inst.runOnMainSync { screen = monitor.getActivitiesInStage(Stage.RESUMED).filterIsInstance<AppActivity>().firstOrNull() }
            screen != null
        }
        return screen!!
    }

    // The app started as from its icon on the home screen, through the entry of a season.
    private fun launch(season: String): AppActivity {
        ctx.startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(Season.launcher(ctx, season)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        val screen = opened()
        inst.waitForIdleSync()
        // A key sent before the window has the focus goes to the window before it.
        until("the focus on the window of the app") {
            var focused = false
            inst.runOnMainSync { focused = screen.hasWindowFocus() }
            focused
        }
        assertEquals("the screen opened through the entry", Season.launcher(ctx, season).className, screen.componentName.className)
        return screen
    }

    @Test
    fun theIconGoesUpAsTheUserLeavesTheAppNotWhileItIsOnTheScreen() {
        assertTrue(Prefs.seasonal)
        val screen = launch(Season.NONE)
        assertEquals("on the screen", Season.NONE, Season.icon(ctx))

        // The screen of the phone goes off and on: the user has not left the app.
        shell("input keyevent KEYCODE_SLEEP")
        until("the screen stopped") { stage(screen) == Stage.STOPPED }
        assertEquals("with the screen of the phone off", Season.NONE, Season.icon(ctx))
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        until("the screen back") { stage(screen) == Stage.RESUMED }
        assertEquals(Season.NONE, Season.icon(ctx))

        // An activity the app starts, as the settings do with the page of the app in the
        // settings of the phone: the icon stays, and Back comes back to the same screen.
        inst.runOnMainSync {
            screen.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        }
        until("the screen under the settings of the phone") { stage(screen) == Stage.STOPPED }
        assertEquals("under an activity the app started", Season.NONE, Season.icon(ctx))
        shell("input keyevent KEYCODE_BACK")
        until("the same screen after Back") { stage(screen) == Stage.RESUMED }
        assertFalse(screen.isFinishing)
        assertEquals(Season.NONE, Season.icon(ctx))

        // The home screen.
        shell("input keyevent KEYCODE_HOME")
        until("the icon of the garland") { Season.icon(ctx) == Season.GARLAND }

        // The task of the screen goes with its entry (Android 17); a system that kept it would
        // bring the same screen up again.
        val gone = SystemClock.uptimeMillis() + 5_000
        while (stage(screen) != Stage.DESTROYED && SystemClock.uptimeMillis() < gone) SystemClock.sleep(100)
        val kept = stage(screen) != Stage.DESTROYED
        // The next start, through the entry of the garland, finds the app on the card.
        ctx.startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(Season.launcher(ctx, Season.GARLAND)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        val again = opened()
        assertEquals(kept, again === screen)
        assertFalse(again.isFinishing)
        assertEquals(Season.GARLAND, Season.icon(ctx))
    }

    // Back on the card leaves the app for the home screen too, though the app hears nothing of
    // it on Android 16 and later (predictive Back).
    @Test
    fun backOnTheCardLeavesTheAppToo() {
        val screen = launch(Season.NONE)
        assertEquals(Season.NONE, Season.icon(ctx))
        shell("input keyevent KEYCODE_BACK")
        until("the icon of the garland") { Season.icon(ctx) == Season.GARLAND }
        assertTrue(stage(screen) == Stage.STOPPED || stage(screen) == Stage.DESTROYED)
    }

    // Another app started over the app, as from a notification.
    @Test
    fun anotherAppOverTheAppIsALeaveToo() {
        val screen = launch(Season.NONE)
        shell("am start -a ${Settings.ACTION_SETTINGS}")
        until("the screen under the other app") { stage(screen) == Stage.STOPPED }
        until("the icon of the garland") { Season.icon(ctx) == Season.GARLAND }
    }
}
