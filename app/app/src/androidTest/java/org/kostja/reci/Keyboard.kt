package org.kostja.reci

import android.os.SystemClock
import android.view.Choreographer
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The keyboard comes and goes over several frames, on its own clock, and the screen is laid out
// anew with it: a node scrolled into view can leave it before a tap lands, and an item of a lazy
// list can be gone by the time its action runs.

private val inst = InstrumentationRegistry.getInstrumentation()

private fun twoFrames() = repeat(2) {
    val drawn = CountDownLatch(1)
    inst.runOnMainSync { Choreographer.getInstance().postFrameCallback { drawn.countDown() } }
    drawn.await(5, TimeUnit.SECONDS)
}

// How far the keyboard reaches up the screen; null while a field is edited and it is not up, or
// while a dialog that closes still has the focus: the keyboard comes back after it.
private fun keyboard(): Int? {
    var height: Int? = 0
    inst.runOnMainSync {
        val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull() ?: return@runOnMainSync
        val ime = WindowInsetsCompat.Type.ime()
        val insets = ViewCompat.getRootWindowInsets(activity.window.decorView)
        val editing = activity.getSystemService(InputMethodManager::class.java).isAcceptingText
        height = if (insets?.isVisible(ime) == true) insets.getInsets(ime).bottom
            else if (editing || !activity.hasWindowFocus()) null else 0
    }
    return height
}

// Waits until the keyboard keeps its place: up, down, or with null either of them. After a dialog
// it may stay away from a field edited, and a device may show none, so the wait has an end.
fun ComposeTestRule.settleKeyboard(up: Boolean? = null) {
    val end = SystemClock.elapsedRealtime() + 5_000
    var before = keyboard()
    waitUntil(60_000) {
        twoFrames()
        val after = keyboard()
        (after == before && (after != null && (up == null || up == after > 0) || SystemClock.elapsedRealtime() > end)).also { before = after }
    }
}

// Waits until the node keeps its place over two frames.
fun ComposeTestRule.still(node: SemanticsNodeInteraction) {
    var before = node.fetchSemanticsNode().boundsInWindow
    waitUntil(60_000) {
        twoFrames()
        val after = node.fetchSemanticsNode().boundsInWindow
        (after == before).also { before = after }
    }
}
