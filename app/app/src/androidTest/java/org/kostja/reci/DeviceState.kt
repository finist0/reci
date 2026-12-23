package org.kostja.reci

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.ActivityManager
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.kostja.reci.lock.LockActivity
import org.kostja.reci.lock.LockService

// Runs a shell command of the device and returns its output. The output is read to its end:
// the command has finished by then.
fun shellOut(cmd: String): String =
    ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd))
        .use { it.readBytes().decodeToString() }

// Fails as soon as what must not change does, and passes once it held for [ms].
fun holds(why: String, ms: Long, check: () -> Boolean) {
    val end = SystemClock.uptimeMillis() + ms
    while (SystemClock.uptimeMillis() < end) {
        assertTrue(why, check())
        SystemClock.sleep(50)
    }
    assertTrue(why, check())
}

// Waits until [done], [ms] at most, and tells whether it came.
fun comes(ms: Long, done: () -> Boolean): Boolean {
    val end = SystemClock.uptimeMillis() + ms
    while (!done()) {
        if (SystemClock.uptimeMillis() >= end) return false
        SystemClock.sleep(50)
    }
    return true
}

// Turns the screen off and on, as a user would, and returns the lock card once it is on screen,
// or null. The service that shows it must be on.
fun lockCardAfterScreenOff(): LockActivity? {
    val inst = InstrumentationRegistry.getInstrumentation()
    val ctx = inst.targetContext
    fun card(vararg stages: Stage): LockActivity? {
        var card: LockActivity? = null
        inst.runOnMainSync {
            card = stages.flatMap { ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(it) }.filterIsInstance<LockActivity>().firstOrNull()
        }
        return card
    }
    // The service listens for the screen once it has started.
    @Suppress("DEPRECATION")
    val started = comes(10_000) {
        ctx.getSystemService(ActivityManager::class.java).getRunningServices(Int.MAX_VALUE).any { it.service.className == LockService::class.java.name && it.foreground }
    }
    assertTrue("the service of the lock card did not start", started)
    inst.waitForIdleSync()
    shellOut("input keyevent KEYCODE_SLEEP")
    assertTrue("the screen did not go off", comes(10_000) { !ctx.getSystemService(PowerManager::class.java).isInteractive })
    // The card starts as the screen goes off. A device may start it only with the screen on again.
    comes(1_500) { card(Stage.CREATED, Stage.STARTED, Stage.RESUMED, Stage.PAUSED, Stage.STOPPED) != null }
    shellOut("input keyevent KEYCODE_WAKEUP")
    comes(10_000) { card(Stage.RESUMED) != null }
    return card(Stage.RESUMED)
}

// The permission to draw over other apps is an app op of the device, not a setting of the app:
// it outlives the test that changed it and the uninstall of the settings by freshPrefs. A class
// that changes it reads the mode it found first and puts that back after each test, so that a
// later class runs on what the device had, not on what the last test left.
object Overlay {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val line = Regex("""^SYSTEM_ALERT_WINDOW: (\w+)""")

    // "default" when the app has no mode of its own: Android then goes by the permission.
    fun mode(): String =
        shellOut("appops get ${ctx.packageName} SYSTEM_ALERT_WINDOW").lines().map { it.trim() }
            .filterNot { it.startsWith("Uid mode") }
            .firstNotNullOfOrNull { line.find(it)?.groupValues?.get(1) } ?: "default"

    fun set(mode: String) {
        shellOut("appops set ${ctx.packageName} SYSTEM_ALERT_WINDOW $mode")
        assertEquals("the mode of drawing over other apps", mode, mode())
    }

    fun allow(allowed: Boolean) {
        set(if (allowed) "allow" else "ignore")
        assertEquals("the permission to draw over other apps", allowed, Settings.canDrawOverlays(ctx))
    }
}

// Who holds the input focus of the device, for the message of a test that found the window of
// the app without it: the focused window and app of the window manager, and the windows on the
// screen as the accessibility service sees them, a dialog of the system among them. It never
// fails: what it cannot read it says so.
object Focus {
    private val anr = Regex("""mCurrentFocus=.*Application Not Responding: ([\w.:]+)""")

    private fun current(): String =
        shellOut("dumpsys window").lines().map { it.trim() }.firstOrNull { it.startsWith("mCurrentFocus=") }.orEmpty()

    // A slow emulator raises "System UI isn't responding" when SystemUI takes too long to start
    // after the boot: the local Android 15 images did on every boot. The dialog holds the focus
    // of the device until it is answered, and every test that needs the focus of the app fails.
    // An "isn't responding" dialog of another process that holds the focus is answered "Wait",
    // as a user would, which lets that process go on. One of this app is left alone, for the test
    // to fail on: that is a bug of the app. Returns what was done, null when nothing was.
    fun answerForeignAnr(): String? = runCatching {
        val process = anr.find(current())?.groupValues?.get(1) ?: return null
        val ours = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        if (process.startsWith(ours)) return null
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        val wait = automation.windows.mapNotNull { it.root }
            .flatMap { it.findAccessibilityNodeInfosByViewId("android:id/aerr_wait") }.firstOrNull()
        val done = if (wait == null) {
            "found no Wait button in the dialog of $process isn't responding"
        } else {
            wait.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            val end = SystemClock.uptimeMillis() + 5_000
            while (anr.containsMatchIn(current()) && SystemClock.uptimeMillis() < end) SystemClock.sleep(100)
            "answered Wait to the dialog of $process isn't responding; the focus is now ${current()}"
        }
        Log.w("Focus", done)
        done
    }.getOrElse { "could not answer the dialog of a process that isn't responding: $it" }

    fun holder(): String {
        val wm = runCatching {
            shellOut("dumpsys window").lines().map { it.trim() }
                .filter { it.startsWith("mCurrentFocus=") || it.startsWith("mFocusedApp=") }.distinct().joinToString(", ")
        }.getOrElse { "dumpsys window failed: $it" }
        val windows = runCatching {
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
            automation.windows.joinToString("; ") { w ->
                val type = when (w.type) {
                    AccessibilityWindowInfo.TYPE_APPLICATION -> "app"
                    AccessibilityWindowInfo.TYPE_SYSTEM -> "system"
                    AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "keyboard"
                    AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "accessibility overlay"
                    AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> "divider"
                    else -> "type ${w.type}"
                }
                "$type «${w.title}» of ${w.root?.packageName}" + (if (w.isFocused) ", focused" else "") + (if (w.isActive) ", active" else "")
            }
        }.getOrElse { "windows unread: $it" }
        return "focus of the device: $wm; windows on the screen: $windows"
    }

    private val windowStart = Regex("""^\s+Window #\d+ (Window\{.*\}):?\s*$""")
    private val windowKeys = Regex("""mViewVisibility=\S+|mHasSurface=\S+|isReadyForDisplay\(\)=\S+|Surface: shown=\S+|mDrawState=\S+|isOnScreen=\S+|isVisible=\S+|mSyncState=\S+|mPrepareSyncSeqId=\S+""")
    // The name of an input window is quoted up to Android 13, bare from Android 15 on.
    private val inputWindow = Regex("""name=(?:'([^']*)'|([^,]*)),.*?inputConfig=([^,]*),.*?frame=(\[[^\]]*\]\[[^\]]*\])""")

    // The windows of the app as the window manager and the input dispatcher hold them, for a test
    // that found a window of the app without the focus or waited in vain for its frame:
    // - the window manager: whether each window has a surface, is drawn and shown;
    // - the input dispatcher: which window has the focus, the focus asked for and why it waits
    //   (NOT_VISIBLE until the window is shown), and the input windows of the app with their
    //   flags (NOT_VISIBLE among them).
    // It never fails: what it cannot read it says so.
    fun windowsOfApp(): String {
        val pid = android.os.Process.myPid()
        val wm = runCatching {
            val blocks = mutableListOf<MutableList<String>>()
            shellOut("dumpsys window windows").lines().forEach { l ->
                val start = windowStart.find(l)
                if (start != null) blocks.add(mutableListOf(start.groupValues[1])) else blocks.lastOrNull()?.add(l)
            }
            blocks.filter { b -> b.any { "mSession=Session{" in it && " $pid:" in it } }
                .joinToString("; ") { b -> b[0] + " " + b.drop(1).flatMap { l -> windowKeys.findAll(l).map { it.value } }.joinToString(" ") }
        }.getOrElse { "dumpsys window failed: $it" }
        val input = runCatching {
            val lines = shellOut("dumpsys input").lines()
            val from = lines.indexOfFirst { it.trim().startsWith("FocusedWindows:") }
            val focus = if (from < 0) "no FocusedWindows" else lines.drop(from).take(12)
                .takeWhile { l -> l.trim().let { it.startsWith("Focus") || it.startsWith("displayId=") } }
                .joinToString(" ") { it.trim() }
            val ours = lines.filter { "ownerPid=$pid," in it }.mapNotNull { inputWindow.find(it) }
                .joinToString("; ") { m -> "${m.groupValues[1].ifEmpty { m.groupValues[2] }} ${m.groupValues[3].trim()} at ${m.groupValues[4]}" }
            "$focus; input windows of the app: $ours"
        }.getOrElse { "dumpsys input failed: $it" }
        return "windows of the app: $wm; input: $input"
    }
}
