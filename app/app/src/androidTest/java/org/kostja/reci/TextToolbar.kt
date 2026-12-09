package org.kostja.reci

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.ActionMode
import android.view.Window
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import java.util.concurrent.CopyOnWriteArrayList

// The floating toolbar of a text selection (Copy, Select all) in [activity]. It is a window of
// its own: UiAutomation sees it, the compose rule does not. Its labels are the platform's, in the
// language of the phone.
// [idle] lets Compose run what it has queued: with the test rules of Compose (v2) the coroutines
// of the app, the one that shows the toolbar among them, run only when the test waits for idle.
class TextToolbar(private val activity: ActivityScenario<out Activity>, private val idle: () -> Unit = {}) {
    private val automation = InstrumentationRegistry.getInstrumentation().uiAutomation.also {
        it.serviceInfo = it.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
    }

    private fun label(id: Int): String {
        var label = ""
        activity.onActivity { label = it.getString(id) }
        return label
    }

    val copy = label(android.R.string.copy)
    val selectAll = label(android.R.string.selectAll)

    // The menu of each toolbar as the platform closes it. Feedback #37 saw a lone "Select all"
    // there: the menu of an empty selection, rebuilt while the toolbar was closing.
    private val closedMenus = CopyOnWriteArrayList<List<String>>()

    // The toolbar open now, for the message of a wait that failed: its menu tells a toolbar
    // without the item from one the accessibility tree has not caught up with.
    @Volatile private var open: ActionMode? = null

    init {
        activity.onActivity { a ->
            val app = a.window.callback
            a.window.callback = object : Window.Callback by app {
                override fun onActionModeStarted(mode: ActionMode) {
                    if (mode.type == ActionMode.TYPE_FLOATING) open = mode
                    app.onActionModeStarted(mode)
                }

                override fun onActionModeFinished(mode: ActionMode) {
                    if (open === mode) open = null
                    if (mode.type == ActionMode.TYPE_FLOATING) {
                        closedMenus += (0 until mode.menu.size()).map { mode.menu.getItem(it).title.toString() }
                    }
                    app.onActionModeFinished(mode)
                }
            }
        }
    }

    // On Android 17 the system draws the toolbar and lends it to the app as an embedded view,
    // which a search by text does not enter: the tree is walked node by node. The window of
    // the app itself, the active one, holds no toolbar and is left out.
    private fun nodes(): List<AccessibilityNodeInfo> =
        automation.windows.filter { !it.isActive }.mapNotNull { it.root }.flatMap(::walk)
            .filter { it.text?.toString() in setOf(copy, selectAll) }

    private fun walk(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
        listOf(node) + (0 until node.childCount).mapNotNull { node.getChild(it) }.flatMap(::walk)

    fun items(): Set<String> = nodes().map { it.text.toString() }.toSet()

    // Waits for the window of the app to take the input focus. Until then a real touch goes to
    // the window under it, and the platform hides a text toolbar: a window just opened or
    // relaunched may not have the focus yet, and a system dialog over it keeps it away.
    fun awaitFocus() {
        val end = SystemClock.uptimeMillis() + 10_000
        while (true) {
            var focused = false
            activity.onActivity { focused = it.hasWindowFocus() }
            if (focused) return
            if (SystemClock.uptimeMillis() >= end) fail("the window of the app has no focus (${Focus.holder()})")
            pause(50)
        }
    }

    // Waits for [item] to show in the toolbar, or to leave it.
    fun await(shown: Boolean, why: String, item: String = selectAll) {
        val end = SystemClock.uptimeMillis() + 10_000
        while ((item in items()) != shown) {
            assertTrue("$why (${state()})", SystemClock.uptimeMillis() < end)
            pause(50)
        }
    }

    // Holds while the toolbar stays open with [item] in its menu for [ms]. The menu of the open
    // toolbar is read, not the accessibility tree: on Android 17 the toolbar leaves the tree for
    // a moment while it stays open.
    fun staysOpen(why: String, ms: Long, item: String = copy) {
        val before = closedMenus.size
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) {
            var menu: List<String>? = null
            activity.onActivity { _ -> menu = open?.menu?.let { m -> (0 until m.size()).map { m.getItem(it) }.filter { it.isVisible }.map { "${it.title}" } } }
            assertTrue("$why (${state()})", closedMenus.size == before && menu.orEmpty().contains(item))
            pause(100)
        }
    }

    // What the toolbar shows and showed, for the message of a check that failed.
    fun state(): String {
        var menu: List<String>? = null
        activity.onActivity { _ -> menu = open?.menu?.let { m -> (0 until m.size()).map { m.getItem(it).run { if (isVisible) "$title" else "$title (hidden)" } } } }
        return "seen ${items()}, open menu $menu, closed ${closedMenus.takeLast(3)}"
    }

    // Runs [action] and waits for the toolbar to close; it must close with Copy still in its
    // menu. Only the toolbars closed after the action count.
    fun closesWhole(why: String, action: () -> Unit) {
        val before = closedMenus.size
        action()
        await(false, why)
        val end = SystemClock.uptimeMillis() + 5_000
        while (closedMenus.size == before) {
            assertTrue("$why: the toolbar did not finish (${state()})", SystemClock.uptimeMillis() < end)
            pause(50)
        }
        for (menu in closedMenus.drop(before)) assertTrue("the toolbar closed showing $menu", copy in menu)
    }

    // The embedded toolbar takes no accessibility click: a real tap goes on the item. The toolbar
    // may be built again just after it showed, and its item is missing a moment: it is waited for.
    fun tap(item: String) {
        val end = SystemClock.uptimeMillis() + 10_000
        var node = nodes().firstOrNull { it.text.toString() == item }
        while (node == null) {
            assertTrue("no $item in the toolbar", SystemClock.uptimeMillis() < end)
            pause(50)
            node = nodes().firstOrNull { it.text.toString() == item }
        }
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        input("tap ${bounds.centerX()} ${bounds.centerY()}")
    }

    // Where a text or a description of the app is on screen. Compose answers no search by
    // text, and it builds its accessibility tree only once UiAutomation asks for it, so the
    // first walk may find nothing.
    fun bounds(text: String): Rect {
        val end = SystemClock.uptimeMillis() + 10_000
        while (true) {
            find(text)?.let { return it }
            assertTrue("no «$text» on screen", SystemClock.uptimeMillis() < end)
            pause(100)
        }
    }

    // The bounds of [text] on screen now, or null.
    private fun find(text: String): Rect? =
        automation.rootInActiveWindow?.let(::walk)?.firstOrNull { it.text?.toString() == text || it.contentDescription?.toString() == text }
            ?.let { node -> Rect().also { node.getBoundsInScreen(it) } }

    // The bounds of [text] once the screen stands still under it, or null when it is not on
    // screen. A swipe goes on moving the screen after it ends, and a tap on a screen that still
    // moves may only stop it.
    fun settled(text: String): Rect? {
        val end = SystemClock.uptimeMillis() + 5_000
        var last = find(text)
        while (true) {
            pause(250)
            val now = find(text)
            if (now == last) return now
            assertTrue("the screen did not stand still under «$text»", SystemClock.uptimeMillis() < end)
            last = now
        }
    }

    // A real touch through the input system, as a finger gives it.
    fun input(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand("input $command")).use { it.readBytes() }
    }

    private fun pause(ms: Long) {
        idle()
        SystemClock.sleep(ms)
    }
}
