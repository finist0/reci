package org.kostja.reci.data

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// A crash is written down as it happens, in the app and in the lock card alike, and offered
// to the developer at the next start. Nothing leaves the phone without the user's yes.
object Crash {
    // The server takes up to 12000 characters.
    private const val MAX = 11000

    private lateinit var file: File
    private var version = ""

    fun init(ctx: Context) {
        File(ctx.filesDir, "crash.txt").delete()
        file = File(ctx.filesDir, "crash-v2.txt")
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        @Suppress("DEPRECATION")
        version = "${info.versionName} (${info.versionCode})"
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { file.writeText(report(t, e)) }
            previous?.uncaughtException(t, e)
        }
    }

    fun report(t: Thread, e: Throwable): String {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT).format(Date())
        return buildString {
            appendLine("$time, version $version, thread ${t.id}")
            val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable,Boolean>())
            var cause: Throwable? = e
            while (cause != null && length < MAX && seen.add(cause)) {
                appendLine(cause.javaClass.name)
                for (frame in cause.stackTrace) {
                    if (length >= MAX) break
                    appendLine("  at ${frame.className}.${frame.methodName}:${frame.lineNumber}")
                }
                cause = cause.cause
            }
        }.take(MAX)
    }

    // The report of the last crash, until it is sent or declined.
    val pending: String? get() = runCatching { file.readText() }.getOrNull()?.ifBlank { null }

    // Bumped when the report is sent or declined, for the screens that wait for its dialog.
    private val cleared = mutableIntStateOf(0)

    // A report waits for its dialog: a tour does not start over it.
    val waiting: Boolean
        get() {
            cleared.intValue
            return pending != null
        }

    fun clear() {
        file.delete()
        cleared.intValue++
    }
}
