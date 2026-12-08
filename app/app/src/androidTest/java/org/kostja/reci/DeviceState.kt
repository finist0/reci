package org.kostja.reci

import android.os.ParcelFileDescriptor
import android.provider.Settings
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
