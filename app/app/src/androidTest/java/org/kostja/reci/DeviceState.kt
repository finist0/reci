package org.kostja.reci

import android.accessibilityservice.AccessibilityServiceInfo
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals

// Runs a shell command of the device and returns its output. The output is read to its end:
// the command has finished by then.
fun shellOut(cmd: String): String =
    ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd))
        .use { it.readBytes().decodeToString() }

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
}
