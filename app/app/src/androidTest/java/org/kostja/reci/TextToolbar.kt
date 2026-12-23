package org.kostja.reci

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.graphics.Rect
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.ActionMode
import android.view.MenuItem
import android.view.MotionEvent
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

    // What happened to the toolbar, in order, for the message of a check that failed and for
    // the log: the toolbars started and finished, the menus and the trees seen, the taps and the
    // way each went.
    private val events = CopyOnWriteArrayList<String>()
    private val born = SystemClock.uptimeMillis()

    private fun note(what: String) {
        val event = "+${SystemClock.uptimeMillis() - born} ms $what"
        events += event
        Log.i("TextToolbar", event)
    }

    // An item of a menu, told from the same item of a menu built again.
    private fun id(item: MenuItem) = item.run { "$title${if (isVisible) "" else " (hidden)"}@${System.identityHashCode(this).toString(16)}" }

    private fun ids(menu: android.view.Menu?): List<String> =
        menu?.let { m -> (0 until m.size()).map { id(m.getItem(it)) } }.orEmpty()

    private fun titles(menu: android.view.Menu?): List<String> =
        menu?.let { m -> (0 until m.size()).map { m.getItem(it).run { if (isVisible) "$title" else "$title (hidden)" } } }.orEmpty()

    init {
        activity.onActivity { a ->
            val app = a.window.callback
            a.window.callback = object : Window.Callback by app {
                override fun onActionModeStarted(mode: ActionMode) {
                    if (mode.type == ActionMode.TYPE_FLOATING) {
                        open = mode
                        note("started ${ids(mode.menu)}")
                    }
                    app.onActionModeStarted(mode)
                }

                // A real tap meant for the toolbar that reaches the window of the app instead
                // missed the toolbar: it is noted.
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_UP) {
                        note("the app window got ${MotionEvent.actionToString(event.actionMasked)} at (${event.rawX.toInt()}, ${event.rawY.toInt()})")
                    }
                    return app.dispatchTouchEvent(event)
                }

                override fun onActionModeFinished(mode: ActionMode) {
                    if (open === mode) open = null
                    if (mode.type == ActionMode.TYPE_FLOATING) {
                        closedMenus += (0 until mode.menu.size()).map { mode.menu.getItem(it).title.toString() }
                        note("finished ${titles(mode.menu)}")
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

    // On Android 17 the accessibility tree may never show the toolbar the system lends the app:
    // the window of the toolbar is on screen and its menu open, but the tree stays without it
    // (GitHub, a note card of sr-en). There the menu of the open toolbar counts as shown too.
    private val lent = Build.VERSION.SDK_INT >= 37

    // The items the open toolbar offers, its hidden ones left out. A menu built again (its items
    // new objects) or changed is noted: the app builds it again when the selection changes.
    private fun menu(): List<MenuItem> {
        var all = emptyList<MenuItem>()
        activity.onActivity { _ -> all = open?.menu?.let { m -> (0 until m.size()).map { m.getItem(it) } }.orEmpty() }
        val seen = all.map(::id)
        if (seen != lastMenu) {
            lastMenu = seen
            note("menu $seen")
        }
        return all.filter { it.isVisible }
    }

    @Volatile private var lastMenu: List<String>? = null
    @Volatile private var lastTap: Pair<Int, Int>? = null

    @Volatile private var lastTree: Set<String>? = null

    // The items of the toolbar in the accessibility tree.
    private fun tree(): Set<String> = nodes().map { it.text.toString() }.toSet().also {
        if (it != lastTree) {
            lastTree = it
            note("tree $it")
        }
    }

    // UiAutomation keeps the list of windows it read until it hears of a change. Before the
    // platform learnt to drop a list read while a window was changing, such a list stayed until the
    // next change: the toolbar was on screen, and the tree went without it. Setting the service
    // info makes UiAutomation forget what it keeps; a wait does so once a second.
    private fun readAnew() {
        val now = SystemClock.uptimeMillis()
        if (now - readAt < 1_000) return
        readAt = now
        automation.serviceInfo = automation.serviceInfo
    }

    private var readAt = born

    fun items(): Set<String> =
        tree() + if (lent) menu().map { "${it.title}" }.filter { it == copy || it == selectAll } else emptySet()

    // Waits for the window of the app to take the input focus. Until then a real touch goes to
    // the window under it, and the platform hides a text toolbar: a window just opened or
    // relaunched may not have the focus yet, and a system dialog over it keeps it away.
    fun awaitFocus() {
        val end = SystemClock.uptimeMillis() + 10_000
        var answered = false
        while (true) {
            var focused = false
            activity.onActivity { focused = it.hasWindowFocus() }
            if (focused) return
            if (!answered) answered = Focus.answerForeignAnr() != null
            if (SystemClock.uptimeMillis() >= end) fail("the window of the app has no focus (${Focus.holder()})")
            pause(50)
        }
    }

    // What the windows over the app show when a wait failed, each text with its bounds, and
    // where a touch at the last tap goes now: whether the item tapped is still where it was.
    private fun onScreen() {
        val all = automation.windows.filter { !it.isActive }.mapNotNull { w -> w.root?.let { w to it } }
            .flatMap { (w, r) -> walk(r).filter { it.text != null || it.contentDescription != null }.map { n -> "${w.title}: ${n.text ?: n.contentDescription} at ${Rect().also { n.getBoundsInScreen(it) }}" } }
        note("on screen $all")
        note("accessibility windows ${automation.windows.map { w -> "${w.id} «${w.title}» type ${w.type} at ${Rect().also { w.getBoundsInScreen(it) }}, ${if (w.root == null) "no root" else "root"}" }}")
        note("popup windows ${inputWindows().filter { "PopupWindow" in it.name }}")
        lastTap?.let { (x, y) -> note("input windows at the last tap $x, $y: ${inputWindowsAt(x, y)}") }
    }

    // Waits for [item] to show in the toolbar, or to leave it.
    fun await(shown: Boolean, why: String, item: String = selectAll) {
        val end = SystemClock.uptimeMillis() + 10_000
        while ((item in items()) != shown) {
            readAnew()
            if (SystemClock.uptimeMillis() >= end) runCatching { onScreen() }.onFailure { note("on screen not read: $it") }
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
        return "tree ${tree()}, open menu $menu, closed ${closedMenus.takeLast(3)}, events ${events.takeLast(12)}"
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
    // On Android 17, when the tree still has no item a while after the open menu offers it, the
    // item of the menu is performed as a tap on it would: the toolbar answers a tap on an item
    // by performing that item of its menu.
    fun tap(item: String) {
        awaitStill()
        val start = SystemClock.uptimeMillis()
        while (true) {
            val node = nodes().firstOrNull { it.text.toString() == item }
            if (node != null) {
                val bounds = Rect().also { node.getBoundsInScreen(it) }
                val window = node.window?.let { w -> "${w.title} type ${w.type} at ${Rect().also { w.getBoundsInScreen(it) }}" }
                var before = emptyList<String>()
                activity.onActivity { _ -> before = ids(open?.menu) }
                note("tap $item through the tree at $bounds, in window $window, menu $before; input windows there: ${inputWindowsAt(bounds.centerX(), bounds.centerY())}")
                input("tap ${bounds.centerX()} ${bounds.centerY()}")
                // The menu right after the tap: one built again around the tap tells a toolbar
                // replaced under it from one that got the tap and did nothing.
                lastTap = bounds.centerX() to bounds.centerY()
                var now = emptyList<String>()
                activity.onActivity { _ -> now = ids(open?.menu) }
                note("tapped; menu now $now")
                return
            }
            val now = SystemClock.uptimeMillis()
            if (lent && now > start + 2_000 && perform(item)) {
                note("tap $item through the menu")
                return
            }
            assertTrue("no $item in the toolbar (${state()})", now < start + 10_000)
            readAnew()
            pause(50)
        }
    }

    // Waits until the menu of the toolbar has stood still for a second. Compose asks the text
    // classifier about a selection as the toolbar shows, and the answer may come after it: the
    // system server waits up to about 180 ms for a personal context first. Compose then builds
    // the menu again, and its Translate item gets a new icon, so the platform has the toolbar
    // drawn anew. On Android 17 a tap that lands meanwhile was most likely lost: the menu was
    // built again within 40 ms of a tap on Copy, and Copy never ran.
    private fun awaitStill() {
        val end = SystemClock.uptimeMillis() + 10_000
        menu()
        var last = lastMenu
        var since = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() - since < 1_000) {
            pause(50)
            menu()
            if (lastMenu != last) {
                last = lastMenu
                since = SystemClock.uptimeMillis()
            }
            assertTrue("the menu of the toolbar did not stand still (${state()})", SystemClock.uptimeMillis() < end)
        }
    }

    // Performs [item] of the open menu, if it offers it.
    private fun perform(item: String): Boolean {
        var done = false
        var shared = false
        activity.onActivity { _ ->
            val m = open?.menu ?: return@onActivity
            val found = (0 until m.size()).map { m.getItem(it) }.firstOrNull { it.isVisible && "${it.title}" == item } ?: return@onActivity
            // The menu performs an item found by its id: another item with the same id would go instead.
            shared = m.findItem(found.itemId) !== found
            if (!shared) done = m.performIdentifierAction(found.itemId, 0)
        }
        assertTrue("another item of the menu has the id of $item", !shared)
        return done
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

    // A window as the input system has it. One that takes no touch is marked.
    private class InputWindow(val name: String, val frame: Rect, private val pid: String, private val touch: String?) {
        override fun toString() = "$name pid $pid" + if (touch == null) " (no touch)" else " touch $touch"
    }

    // The windows of the input system, the top one first, as its dump lists them.
    private fun inputWindows(): List<InputWindow> {
        val entry = Regex("""^\s+\d+: name=(.*?), id=\d+, displayId=0, inputConfig=([^,]*),.*? frame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\].*? touchableRegion=(\S*), ownerPid=(\d+)""")
        return shellOut("dumpsys input").lineSequence()
            .dropWhile { it.trim() != "Windows:" }.drop(1)
            .takeWhile { it.startsWith("      ") }
            .mapNotNull { entry.find(it)?.groupValues }
            .map { g ->
                val f = g.subList(3, 7).map(String::toInt)
                InputWindow(g[1], Rect(f[0], f[1], f[2], f[3]), g[8], g[7].takeIf { "NOT_TOUCHABLE" !in g[2] && it != "<empty>" })
            }
            .toList()
    }

    // Where a real touch at a point goes.
    private fun inputWindowsAt(x: Int, y: Int) = inputWindows().filter { it.frame.contains(x, y) }

    // A real touch through the input system, as a finger gives it.
    fun input(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand("input $command")).use { it.readBytes() }
    }

    private fun pause(ms: Long) {
        idle()
        SystemClock.sleep(ms)
    }
}
