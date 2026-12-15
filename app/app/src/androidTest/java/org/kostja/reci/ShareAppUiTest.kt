package org.kostja.reci

import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Qr
import org.kostja.reci.data.Repo
import org.kostja.reci.data.ShareApp
import org.kostja.reci.data.Telemetry
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.Palettes
import org.kostja.reci.ui.QR_QUIET
import kotlin.math.abs
import kotlin.math.floor

// Settings → Помочь автору → Поделиться с другом: the four tiles in their places, the QR code of
// each link as the screen draws it read back by ZXing, the share icons, the way back, a dark
// theme and English. ShareAppLayoutTest checks a narrow phone with a large font.
@RunWith(AndroidJUnit4::class)
class ShareAppUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<AppActivity>? = null
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun freshStart() {
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
    }

    @After
    fun close() {
        activity?.close()
    }

    private fun launch() {
        FakeServer.install(closeNotice = true)
        activity = ActivityScenario.launch(Intent(ctx, AppActivity::class.java))
        compose.awaitCard()
    }

    private fun click(text: String) {
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun openShareApp(settings: String = "Настройки", help: String = "Помочь автору", row: String = "Поделиться с другом") {
        compose.onNodeWithContentDescription(settings).performClick()
        compose.waitForIdle()
        click(help)
        click(row)
    }

    private fun tile(id: String) = compose.onNodeWithTag("share:$id")

    private fun openTile(id: String) {
        tile(id).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun back() {
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
    }

    // The code as the screen shows it.
    private fun shot(): Bitmap = compose.onNodeWithTag("qr").captureToImage().asAndroidBitmap()

    // What ZXing reads from the code on the screen, as a camera would find it in the picture.
    private fun read(b: Bitmap): String {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        val source = RGBLuminanceSource(b.width, b.height, px)
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
    }

    // Inside the white square, past its rounded corners, every pixel is black or white, within the
    // few levels the capture of the screen moves a colour by: no smoothing at the edges of the
    // modules, and no colour of the theme. The modules are at least 3 pixels, enough for a camera
    // across a table.
    private fun assertSharp(b: Bitmap, url: String) {
        val n = Qr.encode(url).size + 2 * QR_QUIET
        val side = minOf(b.width, b.height)
        val cell = floor(side.toFloat() / n).toInt()
        assertTrue("a module of $cell px", cell >= 3)
        val from = (side - cell * n) / 2 + 2 * cell
        val to = side - from
        for (y in from until to) for (x in from until to) {
            val c = b.getPixel(x, y)
            assertTrue("pixel $x,$y of $url is ${Integer.toHexString(c)}", blackOrWhite(c))
        }
    }

    private fun blackOrWhite(c: Int): Boolean {
        val rgb = listOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF)
        return c ushr 24 == 0xFF && (rgb.all { it <= 8 } || rgb.all { it >= 247 })
    }

    // Catches the activity a tap would start, without starting it.
    private fun catchStart(tap: () -> Unit): Intent {
        var caught: Intent? = null
        val inst = InstrumentationRegistry.getInstrumentation()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult {
                caught = intent
                return Instrumentation.ActivityResult(0, null)
            }
        }
        inst.addMonitor(monitor)
        try {
            tap()
            compose.waitUntil(5_000) { caught != null }
        } finally {
            inst.removeMonitor(monitor)
        }
        return caught!!
    }

    // The text the system's share sheet gets: a chooser around a plain text ACTION_SEND.
    private fun shared(tap: () -> Unit): String {
        val chooser = catchStart(tap)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        return send.getStringExtra(Intent.EXTRA_TEXT)!!
    }

    @Test
    fun theFourTilesStandInTheirPlaces() {
        launch()
        // Counts left by an earlier test leave with the ping of the start; the open itself counts once.
        compose.waitUntil(10_000) { FakeServer.of("ping").isNotEmpty() }
        compose.waitForIdle()
        val shareapp = { Telemetry.counts().optJSONObject("opened")?.optInt("shareapp") ?: 0 }
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.waitForIdle()
        click("Помочь автору")
        val before = shareapp()
        click("Поделиться с другом")
        assertEquals("the tiles screen counted once", before + 1, shareapp())
        compose.onNodeWithText("Поделиться приложением").assertIsDisplayed()
        compose.onNodeWithText("Покажите QR-код другу: камера его телефона откроет ссылку.").assertIsDisplayed()
        val b = ShareApp.targets.associate { it.id to tile(it.id).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        // Google Play top left, App Store top right, the APK bottom left, the web app bottom right.
        assertTrue(b.toString(), b.getValue("play").right <= b.getValue("appstore").left)
        assertEquals(b.getValue("play").top, b.getValue("appstore").top)
        assertEquals(b.getValue("play").left, b.getValue("apk").left)
        assertTrue(b.toString(), b.getValue("apk").top >= b.getValue("play").bottom)
        assertEquals(b.getValue("appstore").left, b.getValue("web").left)
        assertEquals(b.getValue("apk").top, b.getValue("web").top)
        // One width, but for the pixel a row of odd width gives one tile more; one height in a row.
        val widths = b.values.map { it.width }
        assertTrue(b.toString(), widths.max() - widths.min() <= 1f)
        assertEquals(b.getValue("play").height, b.getValue("appstore").height)
        assertEquals(b.getValue("apk").height, b.getValue("web").height)
        for (label in listOf("Google Play", "App Store", "APK-файл", "Веб-версия", "iPhone и iPad", "Android без Google Play", "В браузере")) {
            compose.onNodeWithText(label).assertIsDisplayed()
        }
    }

    @Test
    fun eachTileShowsItsLinkAsAQrCodeThatReadsBack() {
        launch()
        openShareApp()
        for (target in ShareApp.targets) {
            openTile(target.id)
            compose.onNodeWithText(target.title).assertIsDisplayed()
            val qr = compose.onNodeWithTag("qr").assertIsDisplayed().fetchSemanticsNode()
            assertEquals(listOf("QR-код: ${target.url}"), qr.config.getOrNull(SemanticsProperties.ContentDescription))
            compose.onNodeWithTag("shareUrl").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(target.url).assertIsDisplayed()
            compose.onNodeWithText(target.about).performScrollTo().assertIsDisplayed()
            val b = shot()
            assertEquals(target.url, read(b))
            assertSharp(b, target.url)
            back()
            tile("play").assertIsDisplayed()
        }
        assertEquals(ShareApp.targets.size, Telemetry.counts().getJSONObject("opened").getInt("qr"))
    }

    @Test
    fun theShareIconOfACodeSendsItsLinkAlone() {
        launch()
        openShareApp()
        for (target in ShareApp.targets) {
            openTile(target.id)
            assertEquals(target.url, shared { compose.onNodeWithContentDescription("Поделиться").performClick() })
            back()
        }
        assertEquals(ShareApp.targets.size, Telemetry.counts().getJSONObject("opened").getInt("share"))
    }

    @Test
    fun theShareIconOverTheTilesSendsAllTheLinks() {
        launch()
        openShareApp()
        val text = shared { compose.onNodeWithContentDescription("Поделиться").performClick() }
        assertEquals(ShareApp.text, text)
        assertTrue(text, text.contains("\nAndroid: ${ShareApp.PLAY}\niPhone: ${ShareApp.APP_STORE}\nКомпьютер: ${ShareApp.WEB}"))
        assertEquals(1, Telemetry.counts().getJSONObject("opened").getInt("share"))
    }

    @Test
    fun backLeadsToTheTilesThenToTheSettings() {
        launch()
        openShareApp()
        openTile("web")
        compose.onNodeWithTag("qr").assertIsDisplayed()
        back()
        compose.onNodeWithTag("qr").assertDoesNotExist()
        tile("web").assertIsDisplayed()
        back()
        tile("web").assertDoesNotExist()
        compose.onNodeWithText("Помочь автору").performScrollTo().assertIsDisplayed()
    }

    // The screen keeps the dark background of the theme; the code stays black on white.
    @Test
    fun inADarkThemeTheCodeStaysBlackOnWhite() {
        val dark = Palettes.indexOfFirst { it.name == "Ноћ" }
        Prefs.pickTheme("palette", dark)
        launch()
        openShareApp()
        openTile("apk")
        val b = shot()
        assertEquals(ShareApp.APK, read(b))
        assertSharp(b, ShareApp.APK)
        // The quiet zone above the code is white.
        val quiet = b.getPixel(b.width / 2, b.height / 40)
        assertTrue(Integer.toHexString(quiet), blackOrWhite(quiet) && quiet and 0xFF > 0x80)
        // Beside the code, at the left edge of the screen, the background of the theme.
        val screen = compose.onRoot().captureToImage().asAndroidBitmap()
        val bg = Color(screen.getPixel(2, screen.height / 2))
        val want = Palettes[dark].bg
        assertTrue("the screen keeps the dark theme: $bg", listOf(bg.red - want.red, bg.green - want.green, bg.blue - want.blue).all { abs(it) <= 8 / 255f })
    }

    @Test
    fun theTilesAndTheCodeInEnglish() {
        freshPrefs { putString("ui_lang", "en") }
        launch()
        openShareApp("Settings", "Help the author", "Share with a friend")
        compose.onNodeWithText("Share the app").assertIsDisplayed()
        for (label in listOf("APK file", "Web app", "iPhone and iPad", "Android without Google Play", "In a browser")) {
            compose.onNodeWithText(label).assertIsDisplayed()
        }
        openTile("appstore")
        val qr = compose.onNodeWithTag("qr").fetchSemanticsNode()
        assertEquals(listOf("QR code: ${ShareApp.APP_STORE}"), qr.config.getOrNull(SemanticsProperties.ContentDescription))
        compose.onNodeWithText("The app's page on the App Store, for iPhone and iPad").performScrollTo().assertIsDisplayed()
        assertEquals(ShareApp.APP_STORE, shared { compose.onNodeWithContentDescription("Share").performClick() })
    }
}
