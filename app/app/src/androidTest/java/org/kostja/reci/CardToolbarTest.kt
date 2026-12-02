package org.kostja.reci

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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The text toolbar of a card under real touches. No compose rule here: it runs the coroutines
// of the app its own way, and under it the toolbar always closes before its menu changes.
@RunWith(AndroidJUnit4::class)
class CardToolbarTest {
    private lateinit var activity: ActivityScenario<MainActivity>
    private lateinit var toolbar: TextToolbar

    private fun waitIo() {
        val done = CountDownLatch(1)
        Repo.afterLoad { done.countDown() }
        assertTrue("dictionary did not load", done.await(60, TimeUnit.SECONDS))
    }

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
        val meaning = toolbar.bounds(Prefs.native(Repo.current()!!.meanings.first()))
        val x = meaning.left + 20
        toolbar.input("swipe $x ${meaning.centerY()} $x ${meaning.centerY()} 1000")
        toolbar.await(true, "no toolbar after a long press")
    }

    @Test
    fun copyClosesTheToolbarAsItWas() {
        selectMeaning()
        toolbar.tap(toolbar.copy)
        toolbar.awaitClosedWhole("the toolbar stayed after Copy")
    }

    @Test
    fun aTapUnderTheTextDropsTheSelection() {
        selectMeaning()
        // The row of the flag, at the end of the card, runs across it under the text; left of the
        // flag it is empty.
        val label = toolbar.bounds("Новое слово")
        val screen = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.heightPixels
        repeat(3) { toolbar.input("swipe ${label.centerX()} ${label.bottom + screen * 2 / 5} ${label.centerX()} ${label.bottom} 500") }
        val flag = toolbar.bounds("Сообщить об ошибке")
        toolbar.input("tap ${label.left} ${flag.centerY()}")
        toolbar.awaitClosedWhole("the toolbar stayed")
    }

    @Test
    fun aTapAboveTheSelectionClosesTheToolbarAsItWas() {
        selectMeaning()
        val label = toolbar.bounds("Новое слово")
        toolbar.input("tap ${label.centerX()} ${label.centerY()}")
        toolbar.awaitClosedWhole("the toolbar stayed")
    }
}
