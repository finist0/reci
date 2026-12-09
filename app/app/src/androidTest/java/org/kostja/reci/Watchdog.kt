package org.kostja.reci

import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.runner.Description
import org.junit.runner.notification.RunListener
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

// A test that hangs ends at the time limit of the runner (timeout_msec), and the hang often ends
// with it: on the Android 13 emulator of CI a theme test waited 5 minutes for a frame of the
// choreographer, the day mode its @After put back made the app draw again, and nothing was left
// to look at. A minute before the limit the watchdog writes to the log (tag Watchdog) how the
// app stands:
// - the stacks of the main thread and of the test;
// - whether the main thread runs a message posted to it, and whether a frame of the choreographer
//   comes after that: a main thread that runs no message is blocked; one that runs it but gets
//   no frame waits for a vsync that does not come;
// - whether an ordinary message runs too: Espresso posts ordinary ones, and a barrier left at
//   the head of the queue holds them while asynchronous ones pass;
// - the frames the app rendered before and after that probe;
// - the queue of the main thread, the head first, and the traversal state of each view root;
// - the windows of the app as the window manager and the input dispatcher hold them.
// The runner adds it to every run: watchdog_msec sets its delay instead, to try it.
class Watchdog : RunListener() {
    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "Watchdog").apply { isDaemon = true } }

    @Volatile
    private var pending: ScheduledFuture<*>? = null

    private val delay: Long by lazy {
        val args = InstrumentationRegistry.getArguments()
        args.getString("watchdog_msec")?.toLongOrNull()
            ?: args.getString("timeout_msec")?.toLongOrNull()?.let { if (it >= 120_000) it - 60_000 else it * 4 / 5 }
            ?: 240_000
    }

    override fun testStarted(description: Description) {
        pending?.cancel(false)
        pending = timer.schedule({ runCatching { report(description) }.onFailure { log("could not report: $it") } }, delay, TimeUnit.MILLISECONDS)
    }

    override fun testFinished(description: Description) {
        pending?.cancel(false)
        pending = null
    }

    private fun log(text: String) = text.chunked(3000).forEach { Log.w("Watchdog", it) }

    private fun stack(t: Thread) = "${t.state}: " + t.stackTrace.take(40).joinToString(" <- ")

    private fun rendered(): String = runCatching {
        shellOut("dumpsys gfxinfo ${InstrumentationRegistry.getInstrumentation().targetContext.packageName}")
            .lines().firstOrNull { "Total frames rendered" in it }?.trim() ?: "no frame count"
    }.getOrElse { "gfxinfo failed: $it" }

    // The messages waiting in the queue of the main thread, the head first: a barrier shows as
    // a message with barrier= and no target.
    private fun queue(): String {
        val lines = mutableListOf<String>()
        Looper.getMainLooper().dump({ lines.add(it.trim()) }, "")
        return "${lines.size} lines: " + lines.take(40).joinToString(" | ")
    }

    // The view roots of the app with their traversal state, read by reflection: a root whose
    // traversal is scheduled holds a barrier at the head of the queue until it runs. What
    // reflection cannot read it says so.
    private fun roots(): String = runCatching {
        val global = Class.forName("android.view.WindowManagerGlobal")
        val instance = global.getMethod("getInstance").invoke(null)
        val roots = global.getDeclaredField("mRoots").apply { isAccessible = true }.get(instance) as List<*>
        val vri = Class.forName("android.view.ViewRootImpl")
        fun field(root: Any?, name: String) = runCatching { vri.getDeclaredField(name).apply { isAccessible = true }.get(root) }.getOrElse { "?" }
        synchronized(roots) { roots.toList() }.joinToString("; ") { r ->
            val title = runCatching { vri.getMethod("getTitle").invoke(r) }.getOrElse { "?" }
            "$title added=${field(r, "mAdded")} removed=${field(r, "mRemoved")} stopped=${field(r, "mStopped")} " +
                "traversalScheduled=${field(r, "mTraversalScheduled")} barrier=${field(r, "mTraversalBarrier")} " +
                "layoutRequested=${field(r, "mLayoutRequested")} first=${field(r, "mFirst")}"
        }
    }.getOrElse { "roots unread: $it" }

    private fun report(d: Description) {
        val main = Looper.getMainLooper().thread
        log("${d.className}#${d.methodName} still runs after ${delay / 1000} s; main thread ${stack(main)}")
        Thread.getAllStackTraces().keys.filter { it.name.startsWith("Time-limited test") }.forEach { log("test thread ${it.name} ${stack(it)}") }
        val before = rendered()
        val ran = CountDownLatch(1)
        val framed = CountDownLatch(1)
        var ranAt = 0L
        var framedAt = 0L
        val asked = SystemClock.uptimeMillis()
        // Asynchronous, so that a barrier of a traversal at the head of the queue does not hold it.
        val probe = Message.obtain(Handler(Looper.getMainLooper())) {
            ranAt = SystemClock.uptimeMillis()
            ran.countDown()
            Choreographer.getInstance().postFrameCallback {
                framedAt = SystemClock.uptimeMillis()
                framed.countDown()
            }
        }
        probe.isAsynchronous = true
        probe.sendToTarget()
        log(
            if (!ran.await(5, TimeUnit.SECONDS)) {
                "the main thread ran no message in 5 s: ${stack(main)}"
            } else if (!framed.await(5, TimeUnit.SECONDS)) {
                "the main thread ran a message after ${ranAt - asked} ms, but no frame of the choreographer came in 5 s; main thread ${stack(main)}"
            } else {
                "the main thread ran a message after ${ranAt - asked} ms and a frame of the choreographer came ${framedAt - ranAt} ms later"
            },
        )
        // An ordinary message waits behind a barrier that an asynchronous one passes. Espresso
        // posts ordinary ones.
        val plain = CountDownLatch(1)
        var plainAt = 0L
        val posted = SystemClock.uptimeMillis()
        Handler(Looper.getMainLooper()).post {
            plainAt = SystemClock.uptimeMillis()
            plain.countDown()
        }
        log(if (plain.await(5, TimeUnit.SECONDS)) "an ordinary message ran after ${plainAt - posted} ms" else "an ordinary message did not run in 5 s")
        log("frames: $before before the probe, ${rendered()} after it")
        log("main looper: ${queue()}")
        log("view roots: ${roots()}")
        log(Focus.windowsOfApp())
    }
}
