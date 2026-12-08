package org.kostja.reci

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
import org.kostja.reci.data.t
import org.kostja.reci.lock.LockActivity
import org.kostja.reci.lock.LockService
import org.kostja.reci.ui.MainActivity
import java.io.File

// The screenshots for Google Play and the README, at 1080x2160: Google Play takes no phone
// screenshot longer than twice its width. Skipped unless asked for, see docs/development.md.
// The lang argument picks the store page: ru, en or sr, each with its own deck and interface.
@RunWith(AndroidJUnit4::class)
class StoreScreenshots {
    companion object {
        const val PULL = "/data/local/tmp/reci-shots"
    }

    @get:Rule
    val compose = createEmptyComposeRule()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val out = File(ctx.getExternalFilesDir(null), "shots")
    private val lang = InstrumentationRegistry.getArguments().getString("lang") ?: "ru"
    private val deck = when (lang) {
        "en" -> "sr-en"
        "sr" -> "ru-sr"
        else -> "sr-ru"
    }
    // The Russian shots keep the names they had before there were others.
    private val prefix = if (lang == "ru") "" else "$lang-"

    private fun shell(cmd: String) {
        inst.uiAutomation.executeShellCommand(cmd).use { pfd ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).readBytes()
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(1200)
        val bmp = inst.uiAutomation.takeScreenshot()
        val file = File(out, "$prefix$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // The test run uninstalls the app and its files; this copy stays for adb pull.
        shell("mkdir -p $PULL")
        shell("cp ${file.absolutePath} $PULL/")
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

        compose.onNodeWithContentDescription(t("Настройки")).performClick()
        shot("6-settings")
        compose.onNodeWithText(t("Помочь автору")).performScrollTo()
        shot("8-feedback")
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
        out.mkdirs()
        val args = InstrumentationRegistry.getArguments()
        // What the device had, put back at the end: these outlive the run.
        val overlayFound = Overlay.mode()
        val demoFound = shellOut("settings get global sysui_demo_allowed").trim()
        val fontFound = shellOut("settings get system font_scale").trim()
        shell("wm size ${args.getString("size") ?: "1080x2160"}")
        shell("wm density ${args.getString("density") ?: "420"}")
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
            var activity = ActivityScenario.launch(MainActivity::class.java)
            compose.waitUntil(10_000) { Repo.current() != null }
            shot("1-card")
            if (cardOnly) cardShots() else storeShots(theme)

            // The Russian deck has no phrases: its lock screen shows a word.
            Repo.setCategories(if (deck == "ru-sr") setOf("L1") else setOf("X:phrase"))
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
        }
    }

    // A setting the device did not have ("null") is deleted rather than set.
    private fun putBack(table: String, key: String, value: String) =
        shell(if (value == "null") "settings delete $table $key" else "settings put $table $key $value")
}
