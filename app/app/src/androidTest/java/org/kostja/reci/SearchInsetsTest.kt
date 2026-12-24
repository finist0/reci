package org.kostja.reci

import android.app.Activity
import android.app.Application
import android.app.UiAutomation
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.AppActivity

// The search of a tablet turned with the keyboard open keeps below the status bar. Every turn is
// written down with the time: what the window was told of the bars and of the keyboard, and where
// each frame drew the screen, so that a failure says who was late, the system or the screen.
//
// Run: ./gradlew connectedDebugAndroidTest
// -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.SearchInsetsTest
@RunWith(AndroidJUnit4::class)
class SearchInsetsTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Application
    private var activity: ActivityScenario<AppActivity>? = null
    private val rotation = listOf("accelerometer_rotation", "user_rotation")
    private var found = emptyList<String>()

    @Before
    fun fresh() {
        assumeTrue("a phone stays upright", app.resources.configuration.smallestScreenWidthDp >= 600)
        assumeTrue("the metrics of a window tell its bars since Android 11", Build.VERSION.SDK_INT >= 30)
        found = rotation.map { shellOut("settings get system $it").trim() }
        rotate(UiAutomation.ROTATION_FREEZE_0)
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        Prefs.searchInText = true
        app.registerActivityLifecycleCallbacks(Watch)
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.awaitCard()
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.onNode(hasSetTextAction()).performTextInput("дом")
        compose.awaitFound()
        settle("before the first turn")
    }

    @After
    fun close() {
        activity?.close()
        app.unregisterActivityLifecycleCallbacks(Watch)
        rotation.zip(found).forEach { (key, value) -> shellOut(if (value == "null") "settings delete system $key" else "settings put system $key $value") }
    }

    @Test
    fun aTurnedTabletKeepsTheSearchBelowTheStatusBar() = turns { i ->
        rotate(if (i % 2 == 0) UiAutomation.ROTATION_FREEZE_90 else UiAutomation.ROTATION_FREEZE_0)
    }

    @Test
    fun aRecreatedSearchKeepsBelowTheStatusBar() = turns { activity!!.recreate() }

    // Every turn is made, a late one too: how often it comes tells as much as that it came.
    private fun turns(turn: (Int) -> Unit) {
        val late = mutableListOf<String>()
        repeat(TURNS) { i ->
            val before = Watch.count
            Watch.start()
            turn(i)
            wait("turn $i made no new screen") { Watch.count > before }
            settle("after turn $i")
            val (ms, story) = Watch.story()
            Log.i(TAG, "turn $i: above its place for $ms ms")
            story.forEach { Log.i(TAG, it) }
            if (ms > LATE_MS) late += "turn $i, $ms ms:\n" + story.joinToString("\n")
        }
        assertTrue("under the status bar after ${late.size} of $TURNS turns\n" + late.joinToString("\n"), late.isEmpty())
    }

    // Until the keyboard is up and the screen has stood in its place for a second.
    private fun settle(what: String) = wait("the search did not settle $what") { Watch.settled() }

    private fun wait(why: String, done: () -> Boolean) {
        try {
            compose.waitUntil(30_000) { done() }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("$why\n" + Watch.story().second.joinToString("\n"), e)
        }
    }

    private fun rotate(to: Int) = assertTrue("the display did not take the turn", inst.uiAutomation.setRotation(to))

    // Follows the newest AppActivity. Its content view sees the insets on their way to Compose, whose
    // own listeners stay as they are. Used on the main thread, but for the calls of the test.
    private object Watch : Application.ActivityLifecycleCallbacks {
        private val lines = mutableListOf<String>()
        private var from = 0L
        private var content: ViewGroup? = null
        private var bar = 0
        private var place: Int? = null
        private var placed = 0L
        private var above = 0L
        private var worst = 0L

        @Volatile
        var count = 0
            private set

        fun start() = main {
            lines.clear()
            from = SystemClock.uptimeMillis()
            worst = 0
        }

        fun story(): Pair<Long, List<String>> = main { maxOf(worst, lateNow()) to lines.toList() }

        fun settled(): Boolean = main {
            val insets = content?.let { ViewCompat.getRootWindowInsets(it) }
            val now = SystemClock.uptimeMillis()
            insets?.isVisible(Type.ime()) == true && place != null && now - placed > 1_000 && (above == 0L || now - above > GIVEN_UP_MS)
        }

        private fun lateNow() = if (above == 0L) 0 else SystemClock.uptimeMillis() - above

        private fun note(what: String) {
            lines += "${SystemClock.uptimeMillis() - from} ms #$count $what"
        }

        private fun <T> main(what: () -> T): T {
            var result: Result<T>? = null
            InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(what) }
            return result!!.getOrThrow()
        }

        private fun WindowInsetsCompat.told() =
            "status bar ${getInsets(Type.statusBars()).top}, keyboard ${getInsets(Type.ime()).bottom}${if (isVisible(Type.ime())) " up" else ""}"

        override fun onActivityPostCreated(activity: Activity, state: Bundle?) {
            if (activity !is AppActivity) return
            count++
            val view = activity.findViewById<ViewGroup>(android.R.id.content)
            content = view
            place = null
            above = 0
            val metrics = activity.windowManager.currentWindowMetrics
            bar = Insets.toCompatInsets(metrics.windowInsets.getInsetsIgnoringVisibility(Type.statusBars())).top
            note("created, ${metrics.bounds.width()}x${metrics.bounds.height()}, the bar takes $bar")
            ViewCompat.setOnApplyWindowInsetsListener(view) { _, insets ->
                if (view === content) note("applied: ${insets.told()}")
                insets
            }
            ViewCompat.setWindowInsetsAnimationCallback(view, object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                fun say(what: String) {
                    if (view === content) note(what)
                }

                fun name(a: WindowInsetsAnimationCompat) = "animation ${System.identityHashCode(a) % 1000} of ${a.typeMask}, ${a.durationMillis} ms"

                override fun onPrepare(animation: WindowInsetsAnimationCompat) = say("prepared: ${name(animation)}")

                override fun onStart(animation: WindowInsetsAnimationCompat, bounds: WindowInsetsAnimationCompat.BoundsCompat): WindowInsetsAnimationCompat.BoundsCompat {
                    say("started: ${name(animation)}")
                    return bounds
                }

                override fun onProgress(insets: WindowInsetsCompat, running: MutableList<WindowInsetsAnimationCompat>): WindowInsetsCompat {
                    say("progress: ${insets.told()}")
                    return insets
                }

                override fun onEnd(animation: WindowInsetsAnimationCompat) = say("ended: ${name(animation)}")
            })
            view.viewTreeObserver.addOnDrawListener { if (view === content) drawn(view) }
        }

        // The top of the back button in a frame about to be drawn. A place holds until another frame.
        private fun drawn(view: ViewGroup) {
            val root = (view.getChildAt(0) as? ViewGroup)?.getChildAt(0) as? RootForTest ?: return
            val top = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true, skipDeactivatedNodes = true)
                .firstOrNull { "Назад" in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                ?.boundsInWindow?.top?.toInt()
            if (top == place) return
            val now = SystemClock.uptimeMillis()
            note("drawn at $top; the window has ${ViewCompat.getRootWindowInsets(view)?.told()}")
            place = top
            placed = now
            if (top != null && top < bar) {
                if (above == 0L) above = now
            } else {
                worst = maxOf(worst, lateNow())
                above = 0
            }
        }

        override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private companion object {
        const val TAG = "ReciInsets"
        const val TURNS = 3

        // The keyboard slides in for less than a second; a slow emulator takes longer.
        const val LATE_MS = 2_000L

        // A screen above its place for so long is not waited for any longer.
        const val GIVEN_UP_MS = 10_000L
    }
}
