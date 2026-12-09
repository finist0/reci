package org.kostja.reci

import android.os.Looper
import org.junit.Assert.fail
import org.kostja.reci.data.Crash
import org.kostja.reci.data.Repo
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Waits until Repo has the dictionary of the deck, as its io thread loads it, then runs the main
// looper unless told not to. A load that throws never wakes the waiter, and nothing prints the
// exception: the crash handler of the app (Crash) takes it into its report. So a timeout tells
// that report, and what every thread was doing.
fun awaitLoad(seconds: Long = 60, idleMain: Boolean = true) {
    val done = CountDownLatch(1)
    Repo.afterLoad { done.countDown() }
    if (!done.await(seconds, TimeUnit.SECONDS)) {
        fail("dictionary did not load in $seconds s\ncrash report: ${Crash.pending ?: "none"}\nthreads:\n${threads()}")
    }
    if (idleMain) shadowOf(Looper.getMainLooper()).idle()
}

private fun threads() = Thread.getAllStackTraces().entries.joinToString("\n") { (t, stack) ->
    "\"${t.name}\" ${t.state}\n" + stack.take(30).joinToString("\n") { "    at $it" }
}
