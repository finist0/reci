package org.kostja.reci

import android.graphics.Rect
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.MainActivity

// The text toolbar of a card under real touches. No compose rule here: it runs the coroutines
// of the app its own way, and under it the toolbar always closes before its menu changes.
@RunWith(AndroidJUnit4::class)
class CardToolbarTest {
    private lateinit var activity: ActivityScenario<MainActivity>
    private lateinit var toolbar: TextToolbar

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        activity = ActivityScenario.launch(MainActivity::class.java)
        val end = SystemClock.uptimeMillis() + 10_000
        while (Repo.current() == null) {
            assertTrue("no card", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(50)
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        toolbar = TextToolbar(activity)
    }

    @After
    fun close() = activity.close()

    private fun selectMeaning() {
        toolbar.awaitFocus()
        val meaning = toolbar.bounds(Prefs.native(Repo.current()!!.meanings.first()))
        val x = meaning.left + 20
        toolbar.input("swipe $x ${meaning.centerY()} $x ${meaning.centerY()} 1000")
        toolbar.await(true, "no toolbar after a long press")
    }

    @Test
    fun copyClosesTheToolbarAsItWas() {
        selectMeaning()
        toolbar.closesWhole("the toolbar stayed after Copy") { toolbar.tap(toolbar.copy) }
    }

    @Test
    fun aTapUnderTheTextDropsTheSelection() {
        selectMeaning()
        // The row of the flag, at the end of the card, runs across it under the text; left of the
        // flag it is empty.
        val label = toolbar.bounds("Новое слово")
        val screen = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.heightPixels
        // Swipes up to the end of the card: the flag shows and a swipe moves it no more.
        var flag: Rect? = null
        var swipes = 0
        while (true) {
            assertTrue("the card did not come to its end, the flag at $flag", swipes++ < 8)
            toolbar.input("swipe ${label.centerX()} ${label.bottom + screen * 2 / 5} ${label.centerX()} ${label.bottom} 500")
            val now = toolbar.settled("Сообщить об ошибке")
            if (now != null && now == flag) break
            flag = now
        }
        val at = "${label.left} ${flag!!.centerY()}"
        toolbar.closesWhole("the toolbar stayed after a tap at $at, the flag at $flag") { toolbar.input("tap $at") }
    }

    // Select all keeps its toolbar: the links of the words, which come a moment after the card,
    // once changed the texts and so dropped the selection and closed the toolbar.
    @Test
    fun selectAllKeepsTheToolbar() {
        selectMeaning()
        toolbar.tap(toolbar.selectAll)
        toolbar.await(true, "no Copy after Select all", toolbar.copy)
        toolbar.staysOpen("the toolbar closed after Select all", 5_000)
    }

    @Test
    fun aTapAboveTheSelectionClosesTheToolbarAsItWas() {
        selectMeaning()
        val label = toolbar.bounds("Новое слово")
        toolbar.closesWhole("the toolbar stayed") { toolbar.input("tap ${label.centerX()} ${label.centerY()}") }
    }
}
