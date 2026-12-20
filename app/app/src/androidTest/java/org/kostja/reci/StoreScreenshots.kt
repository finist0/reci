package org.kostja.reci

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.WordJson
import org.kostja.reci.data.t
import org.kostja.reci.lock.LockActivity
import org.kostja.reci.lock.LockService
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.WinterTheme
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The screenshots for Google Play and the README, at 1080x2160: Google Play takes no phone
// screenshot longer than twice its width. The density gives the width of a large phone, as the
// iPhone shots have. Skipped unless asked for, see docs/development.md.
// By hand the lang argument picks the store page: ru, en or sr, each with its own deck and
// interface. On CI a run of only this class ("tests: StoreScreenshots") takes every deck, the
// Russian one with English translations too, and the workflow keeps the files.
@RunWith(AndroidJUnit4::class)
class StoreScreenshots {
    companion object {
        const val PULL = "/data/local/tmp/reci-shots"

        // Cards with much to read (a literal sense, examples, notes), each shown in a theme of
        // its own: the two light palettes and three winter pictures. Each theme takes the first
        // of its cards that fits on the screen whole, so no block is cut in half; the same as
        // ScreenshotUITests on the iPhone.
        private val themes = listOf(
            "fir" to ("winter-fir" to WinterTheme.FALLBACK),
            "lipa" to ("palette" to 2),
            "suncokret" to ("palette" to 4),
            "aurora" to ("winter-aurora" to WinterTheme.FALLBACK),
            "flurries" to ("winter-flurries" to WinterTheme.FALLBACK),
        )
        private val serbianCards = listOf(
            listOf("phr:кнедла у грлу", "phr:проћи као бос по трњу"),
            listOf("phr:бацити хрчка", "phr:пуцати од здравља"),
            listOf("phr:коштати као светог петра кајгана", "phr:паук ми је однео кола"),
            listOf("phr:немој да ми солиш памет", "phr:мува без главе"),
            listOf("phr:клизи као маче низ олук", "phr:киша лије као из кабла"),
        )
        private val russianCards = listOf(
            listOf("фонарь", "халат"),
            listOf("анекдот", "кресло"),
            listOf("банка", "пора"),
            listOf("температура", "ничего"),
            listOf("шишка", "фишка"),
        )
    }

    @get:Rule
    val compose = createEmptyComposeRule()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val out = File(ctx.getExternalFilesDir(null), "shots")
    private var lang = InstrumentationRegistry.getArguments().getString("lang") ?: "ru"
    private var deck = deckOf(lang)
    // The Russian shots keep the names they had before there were others.
    private var prefix = if (lang == "ru") "" else "$lang-"
    private var size = InstrumentationRegistry.getArguments().getString("size") ?: "1080x2160"
    private var density = InstrumentationRegistry.getArguments().getString("density") ?: "360"

    private fun deckOf(lang: String) = when (lang) {
        "en" -> "sr-en"
        "sr" -> "ru-sr"
        else -> "sr-ru"
    }

    private fun shell(cmd: String) {
        inst.uiAutomation.executeShellCommand(cmd).use { pfd ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).readBytes()
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        awaitFrame()
        Thread.sleep(1200)
        val bmp = inst.uiAutomation.takeScreenshot()
        val file = File(out, "$prefix$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // The test run uninstalls the app and its files; this copy stays for adb pull.
        shell("mkdir -p $PULL")
        shell("cp ${file.absolutePath} $PULL/")
    }

    // Waits until the window in front has drawn a frame asked for now, and so every frame before
    // it: the render thread draws them in turn. Compose is idle once a frame is recorded, but the
    // render thread may draw it much later: the first frame with a winter picture took seconds on
    // the emulator, and a screenshot meanwhile showed the frame before, with the theme and the
    // card of the previous shot.
    private fun awaitFrame() {
        if (Build.VERSION.SDK_INT < 29) return
        val drawn = CountDownLatch(1)
        val began = SystemClock.uptimeMillis()
        inst.runOnMainSync {
            val decor = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .firstOrNull()?.window?.decorView
            if (decor == null) {
                drawn.countDown()
            } else {
                decor.viewTreeObserver.registerFrameCommitCallback { drawn.countDown() }
                decor.invalidate()
            }
        }
        check(drawn.await(30, TimeUnit.SECONDS)) { "the window drew no frame in 30 s" }
        Log.i("StoreScreenshots", "a frame drawn after ${SystemClock.uptimeMillis() - began} ms")
    }

    private fun click(text: String) {
        compose.onNodeWithText(t(text)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun demoStatusBar() {
        shell("settings put global sysui_demo_allowed 1")
        for (args in listOf(
            "enter", "battery -e level 100 -e plugged false",
            "network -e wifi show -e level 4 -e mobile show -e datatype none -e level 4", "notifications -e visible false",
        )) {
            shell("am broadcast -a com.android.systemui.demo -e command ${args.substringBefore(' ')} ${args.substringAfter(' ', "")}")
        }
    }

    // The card screens alone, for checking the layout on a given screen and font size.
    private fun cardShots() {
        compose.onAllNodesWithContentDescription(t("Сообщить об ошибке"))[0].performScrollTo()
        shot("1-card-end")
        Repo.setCategories(setOf("X:phrase"))
        compose.waitUntil(10_000) { Repo.current()?.key?.startsWith("cmp:") == false }
        shot("1-short")
        Repo.setCategories(setOf("X:compare"))
        compose.waitUntil(10_000) { Repo.current()?.key?.startsWith("cmp:") == true }
        shot("1-article")
    }

    // Each chosen card in its theme, named card-<theme>.
    private fun themedCards() {
        val keys = if (deck.startsWith("sr-")) serbianCards else russianCards
        val log = File(out, "fit.txt")
        for ((choice, theme) in keys.zip(themes)) {
            Prefs.pickTheme(theme.second.first, theme.second.second)
            val winter = theme.second.first.startsWith("winter-")
            // The card and its theme on screen, not only in the settings: once the first themed
            // card was shot before either had been drawn.
            val show = { key: String ->
                val w = Repo.word(key) ?: error("no card $key in $deck")
                Prefs.setCurrent(Prefs.position, w.key, WordJson.write(w))
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText(Prefs.headword(w)).fetchSemanticsNodes().isNotEmpty() &&
                        compose.onAllNodesWithTag("winterArtwork").fetchSemanticsNodes().isNotEmpty() == winter
                }
                overflow()
            }
            val tried = mutableListOf<Pair<String, Float>>()
            for (key in choice) {
                tried += key to show(key)
                if (tried.last().second == 0f) break
            }
            // None fits: the one cut least.
            val best = tried.minBy { it.second }
            if (best != tried.last()) show(best.first)
            log.appendText("$prefix${theme.first} ${tried.joinToString { "${it.first}=${it.second}" }} -> ${best.first}\n")
            shot("card-${theme.first}")
        }
        shell("mkdir -p $PULL")
        shell("cp ${log.absolutePath} $PULL/")
        Prefs.pickTheme("palette", 2)
        Repo.resetPosition()
        compose.awaitCard()
    }

    // How far the card scrolls: above 0 its end is below the buttons.
    private fun overflow(): Float {
        compose.waitForIdle()
        return compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .fetchSemanticsNodes().maxOfOrNull { it.config[SemanticsProperties.VerticalScrollAxisRange].maxValue() } ?: 0f
    }

    private fun storeShots(theme: Pair<String, Int>) {
        compose.onAllNodesWithContentDescription(t("Сообщить об ошибке"))[0].performScrollTo().performClick()
        click("Ударение")
        shot("7-report")
        click("Отмена")

        compose.onNodeWithContentDescription(t("Грамматика")).performClick()
        compose.waitForIdle()
        // A deck with a reference shows its overview of the cases, the others the comparisons.
        val cases = Grammar.topic("cases")
        if (cases != null) {
            compose.onNodeWithText(Grammar.shownTitle(cases)).performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
            shot("5-grammar")
            compose.onNodeWithContentDescription(t("Назад")).performClick()
        } else {
            shot("5-grammar")
        }
        compose.onNodeWithContentDescription(t("Назад")).performClick()

        compose.openSettings()
        shot("6-settings")
        compose.enterSettingsSection("Обратная связь")
        compose.onNodeWithText(t("Помочь автору")).performScrollTo()
        shot("8-feedback")
        compose.onNodeWithContentDescription(t("Назад")).performClick()
        compose.onNodeWithContentDescription(t("Назад")).performClick()

        Repo.setCategories(setOf("X:compare"))
        compose.waitUntil(10_000) { Repo.current()?.key?.startsWith("cmp:") == true }
        shot("3-compare")

        Repo.setCategories(setOf("L3", "L4"))
        Prefs.pickTheme("palette", 5)
        compose.waitUntil(10_000) { Repo.current()?.key?.startsWith("cmp:") == false }
        shot("4-dark")
        Prefs.pickTheme(theme.first, theme.second)
    }

    @Test
    fun takeScreenshots() {
        // A skipped test shows as failed in the Gradle report, so without the argument it passes empty.
        if (InstrumentationRegistry.getArguments().getString("screenshots") != "true") return
        take()
    }

    // Only a run that names this class takes these: a full run passes them empty. A tablet is
    // the same device with the screen of one: 9:16 as Google Play wants, 720 dp wide for a
    // 10-inch tablet and 640 dp for a 7-inch one.
    private fun onCi(lang: String, deck: String, prefix: String, tablet: String? = null) {
        if (InstrumentationRegistry.getArguments().getString("only")?.contains("StoreScreenshots") != true) return
        this.lang = lang
        this.deck = deck
        this.prefix = (tablet?.let { "$it-" } ?: "") + prefix
        when (tablet) {
            "tab10" -> { size = "1440x2560"; density = "320" }
            "tab7" -> { size = "1080x1920"; density = "270" }
        }
        take()
    }

    @Test
    fun serbianWithRussian() = onCi("ru", "sr-ru", "")

    @Test
    fun serbianWithEnglish() = onCi("en", "sr-en", "en-")

    @Test
    fun russianWithSerbian() = onCi("sr", "ru-sr", "sr-")

    // The English page of the App Store that offers Russian.
    @Test
    fun russianWithEnglish() = onCi("en", "ru-en", "enru-")

    @Test
    fun serbianWithRussianTablet() {
        onCi("ru", "sr-ru", "", "tab10")
        onCi("ru", "sr-ru", "", "tab7")
    }

    @Test
    fun serbianWithEnglishTablet() {
        onCi("en", "sr-en", "en-", "tab10")
        onCi("en", "sr-en", "en-", "tab7")
    }

    @Test
    fun russianWithSerbianTablet() {
        onCi("sr", "ru-sr", "sr-", "tab10")
        onCi("sr", "ru-sr", "sr-", "tab7")
    }

    private fun take() {
        out.mkdirs()
        val args = InstrumentationRegistry.getArguments()
        // What the device had, put back at the end: these outlive the run.
        val overlayFound = Overlay.mode()
        val demoFound = shellOut("settings get global sysui_demo_allowed").trim()
        val fontFound = shellOut("settings get system font_scale").trim()
        shell("wm size $size")
        shell("wm density $density")
        shell("settings put system font_scale ${args.getString("fontScale") ?: "1.0"}")
        val cardOnly = args.getString("cardOnly") == "true"
        demoStatusBar()
        val theme = Prefs.themeMode to Prefs.theme
        try {
            FakeServer.install(closeNotice = true)
            // The settings keep naming the deck the dictionary was loaded for: else the switch to
            // the deck shot may find nothing to do and leave another deck's cards.
            ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().clear()
                .putString("ui_lang", lang).putString("deck", Prefs.deck).commit()
            Repo.switchDeck(deck)
            waitIo()
            Repo.resetAll()
            waitIo()
            Repo.resetPosition()
            var activity = ActivityScenario.launch(AppActivity::class.java)
            compose.awaitCard()
            shot("1-card")
            if (cardOnly) cardShots() else {
                themedCards()
                storeShots(theme)
            }

            // The Russian decks have no phrases: their lock screen shows a word with much to
            // read, not the first word of the level.
            if (deck.startsWith("ru-")) {
                Repo.setCategories(setOf("L3"))
                val w = Repo.word("ерунда") ?: error("no card ерунда in $deck")
                Prefs.setCurrent(Prefs.position, w.key, WordJson.write(w))
            } else {
                Repo.setCategories(setOf("X:phrase"))
            }
            activity.close()
            if (Build.VERSION.SDK_INT >= 33) {
                inst.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.POST_NOTIFICATIONS)
            }
            Overlay.allow(true)
            Prefs.lockEnabled = true
            LockService.sync(ctx)
            Thread.sleep(1000)
            shell("input keyevent KEYCODE_SLEEP")
            Thread.sleep(1500)
            shell("input keyevent KEYCODE_WAKEUP")
            var card: LockActivity? = null
            for (i in 0 until 50) {
                inst.runOnMainSync {
                    card = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                        .filterIsInstance<LockActivity>().firstOrNull()
                }
                if (card != null) break
                Thread.sleep(200)
            }
            shot("2-lock-phrase")
            inst.runOnMainSync { card?.finish() }
        } finally {
            Prefs.pickTheme(theme.first, theme.second)
            Prefs.lockEnabled = false
            LockService.sync(ctx)
            shell("wm dismiss-keyguard")
            shell("am broadcast -a com.android.systemui.demo -e command exit")
            putBack("global", "sysui_demo_allowed", demoFound)
            shell("wm size reset")
            shell("wm density reset")
            putBack("system", "font_scale", fontFound)
            Overlay.set(overlayFound)
            // The next test of the run, a screenshot of another deck too, starts from the first deck.
            Repo.switchDeck("sr-ru")
            waitIo()
        }
    }

    // A setting the device did not have ("null") is deleted rather than set.
    private fun putBack(table: String, key: String, value: String) =
        shell(if (value == "null") "settings delete $table $key" else "settings put $table $key $value")
}
