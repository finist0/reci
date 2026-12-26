package org.kostja.reci

import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.graphics.toPixelMap
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Glass
import org.kostja.reci.data.GlassDim
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.WinterTheme

// "Матовость стекла" and "Затемнение карточки" in the settings: the two sliders of the
// chosen winter theme, opened by «Изменить» in the place of the row, which set the stored values and the blur and the
// tint of the mock card over the picture. tests/glass.json and tests/glass-dim.json are shared with the JVM, iPhone and web tests (copied into the test APK by the
// copyFixtures task of the build). The blur is drawn on every Android: from 12 on by a render
// effect, before that from a copy of the picture blurred once. Run it by hand on an emulator or a
// phone:
//   cd app && ./gradlew connectedDebugAndroidTest \
//     -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.GlassBlurUiTest
@RunWith(AndroidJUnit4::class)
class GlassBlurUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<AppActivity>
    private val inst get() = InstrumentationRegistry.getInstrumentation()

    private val glass by lazy {
        JSONObject(inst.context.assets.open("glass.json").use { it.readBytes().decodeToString() })
    }

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.awaitCard()
    }

    @After
    fun close() {
        activity.close()
    }

    private fun tap(tag: String) {
        compose.pickTheme(tag)
        if (Prefs.themeMode.startsWith("winter-")) {
            compose.onNodeWithTag("glassBlurRow").assertDoesNotExist()
            compose.enterSettingsSection("Изменить")
        }
    }

    private fun openSettings() {
        compose.openSettings("Тема")
        compose.waitForIdle()
    }

    private fun slide(to: Int) {
        compose.onNodeWithTag("glassBlurSlider").performSemanticsAction(SemanticsActions.SetProgress) { it(to.toFloat()) }
        compose.waitForIdle()
    }

    private fun shownValue(): Float =
        compose.onNodeWithTag("glassBlurSlider").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

    private val dimFixture by lazy {
        JSONObject(inst.context.assets.open("glass-dim.json").use { it.readBytes().decodeToString() })
    }

    private fun slideDim(to: Int) {
        compose.onNodeWithTag("glassDimSlider").performSemanticsAction(SemanticsActions.SetProgress) { it(to.toFloat()) }
        compose.waitForIdle()
    }

    private fun dimShown(): Float =
        compose.onNodeWithTag("glassDimSlider").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

    private fun preview(): IntArray {
        compose.onNodeWithTag("glassBlurPreview").performScrollTo()
        val map = compose.onNodeWithTag("glassBlurPreview").captureToImage().toPixelMap()
        return IntArray(map.width * map.height) { map.buffer[it] }
    }

    @Test
    fun theRangeIsTheSharedOne() {
        assertEquals(glass.getString("key"), "glassBlur")
        assertEquals(glass.getInt("default"), Glass.DEFAULT)
        assertEquals(glass.getInt("min"), Glass.MIN)
        assertEquals(glass.getInt("max"), Glass.MAX)
        assertEquals(glass.getInt("maxRadius"), Glass.MAX_RADIUS)
        openSettings()
        tap("theme:winter-snow")
        compose.onNodeWithText(glass.getString("label")).assertExists()
        compose.onNodeWithTag("glassBlurSlider").assert(hasContentDescription(glass.getString("label")))
        assertEquals(glass.getInt("min").toFloat()..glass.getInt("max").toFloat(),
            compose.onNodeWithTag("glassBlurSlider").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].range)
    }

    // The sliders take the place of the row at its height, and «Применить» brings the row back.
    @Test
    fun theGlassOpensInThePlaceOfTheRow() {
        Prefs.pickTheme("winter-aurora", WinterTheme.FALLBACK)
        openSettings()
        fun height() = compose.onNodeWithTag("row:winterThemes", useUnmergedTree = true).fetchSemanticsNode().size.height
        val row = height()
        compose.enterSettingsSection("Изменить")
        compose.onNodeWithTag("winterRow").assertDoesNotExist()
        assertEquals(row.toFloat(), height().toFloat(), row / 10f)
        slide(70)
        compose.onNodeWithText("Применить").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("glassBlurRow").assertDoesNotExist()
        compose.onNodeWithTag("theme:winter-aurora").assertIsSelected()
        assertEquals(70, Prefs.glassBlur)
        // The page left with the sliders open begins with the row again.
        compose.enterSettingsSection("Изменить")
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        compose.enterSettingsSection("Тема")
        compose.onNodeWithTag("winterRow").assertExists()
    }

    // Away from the finger, as with a keyboard or TalkBack, the focus goes on to what replaced the
    // pressed button.
    @Test
    fun theFocusGoesToTheSliderAndBack() {
        activity.close()
        inst.setInTouchMode(false)
        try {
            Prefs.pickTheme("winter-snow", WinterTheme.FALLBACK)
            activity = ActivityScenario.launch(AppActivity::class.java)
            compose.awaitCard()
            openSettings()
            compose.enterSettingsSection("Изменить")
            compose.onNodeWithTag("glassBlurSlider").assertIsFocused()
            compose.onNodeWithTag("applyTheme").performSemanticsAction(SemanticsActions.OnClick)
            compose.waitForIdle()
            compose.onNodeWithTag("row:Изменить").assertIsFocused()
            compose.pickTheme("theme:winter-flurries")
            compose.onNodeWithTag("row:Изменить").assertIsFocused()
        } finally {
            inst.setInTouchMode(true)
        }
    }

    @Test
    fun theRowIsShownOnlyForWinterThemes() {
        openSettings()
        compose.onNodeWithTag("glassBlurRow").assertDoesNotExist()
        for (theme in WinterTheme.entries) {
            tap("theme:${theme.mode}")
            compose.onNodeWithTag("glassBlurRow").assertExists()
        }
        tap("theme:Ноћ")
        compose.onNodeWithTag("glassBlurRow").assertDoesNotExist()
        compose.onNodeWithTag("glassBlurSlider").assertDoesNotExist()
        compose.onNodeWithTag("glassBlurPreview").assertDoesNotExist()
        tap("theme:winter-aurora")
        compose.onNodeWithTag("glassBlurRow").assertExists()
    }

    @Test
    fun theSliderStartsAtTheDefaultAndSetsTheStoredValue() {
        openSettings()
        tap("theme:winter-fir")
        compose.onNodeWithTag("glassBlurSlider").performScrollTo()
        assertEquals(Glass.DEFAULT, Prefs.glassBlur)
        assertEquals(Glass.DEFAULT.toFloat(), shownValue(), 0f)
        for (v in listOf(0, 100, 30)) {
            slide(v)
            assertEquals(v, Prefs.glassBlur)
            assertEquals(v.toFloat(), shownValue(), 0.5f)
        }
    }

    @Test
    fun theValueStaysWhenTheActivityIsMadeAgain() {
        openSettings()
        tap("theme:winter-frost")
        compose.onNodeWithTag("glassBlurSlider").performScrollTo()
        slide(77)
        activity.recreate()
        compose.waitForIdle()
        assertEquals(77, Prefs.glassBlur)
    }

    // The mock card shows what the slider does: with no blur and with the most, the picture
    // under it differs, before Android 12 too.
    @Test
    fun thePreviewFollowsTheSlider() {
        openSettings()
        tap("theme:winter-snow")
        compose.onNodeWithTag("glassBlurSlider").performScrollTo()
        slide(Glass.MIN)
        val plain = preview()
        slide(Glass.MAX)
        // The picture may still be decoded when the slider moves.
        compose.waitUntil(30_000) { !preview().contentEquals(plain) }
        val frosted = preview()
        slide(Glass.MIN)
        compose.waitUntil(10_000) { preview().contentEquals(plain) }
        assertTrue("the preview must change with the slider", !frosted.contentEquals(plain))
    }

    // The slider is on on every Android: before 12 it was off.
    @Test
    fun theSliderIsOnOnEveryAndroid() {
        openSettings()
        tap("theme:winter-drifts")
        compose.onNodeWithTag("glassBlurSlider").performScrollTo()
        compose.onNodeWithTag("glassBlurSlider").assertIsEnabled()
    }

    @Test
    fun theDimRangeIsTheSharedOne() {
        assertEquals("glassDim", dimFixture.getString("key"))
        assertEquals(dimFixture.getInt("default"), GlassDim.DEFAULT)
        assertEquals(dimFixture.getInt("min"), GlassDim.MIN)
        assertEquals(dimFixture.getInt("max"), GlassDim.MAX)
        openSettings()
        tap("theme:winter-snow")
        compose.onNodeWithText(dimFixture.getString("label")).assertExists()
        compose.onNodeWithTag("glassDimSlider").assert(hasContentDescription(dimFixture.getString("label")))
        assertEquals(dimFixture.getInt("min").toFloat()..dimFixture.getInt("max").toFloat(),
            compose.onNodeWithTag("glassDimSlider").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].range)
    }

    // The shading is only the tint: it works before Android 12 too.
    @Test
    fun theDimSliderSetsTheStoredValue() {
        openSettings()
        tap("theme:winter-fir")
        compose.onNodeWithTag("glassDimSlider").performScrollTo()
        compose.onNodeWithTag("glassDimSlider").assertIsEnabled()
        assertEquals(GlassDim.DEFAULT, Prefs.glassDim)
        assertEquals(GlassDim.DEFAULT.toFloat(), dimShown(), 0f)
        for (v in listOf(0, 100, 30)) {
            slideDim(v)
            assertEquals(v, Prefs.glassDim)
            assertEquals(v.toFloat(), dimShown(), 0.5f)
            compose.onNodeWithTag("glassDimValue").assertTextEquals("$v")
        }
        assertEquals("the other slider is not moved", Glass.DEFAULT, Prefs.glassBlur)
    }

    @Test
    fun theDimIsShownOnlyForWinterThemes() {
        openSettings()
        compose.onNodeWithTag("glassDimSlider").assertDoesNotExist()
        tap("theme:winter-snow")
        compose.onNodeWithTag("glassDimSlider").assertExists()
        tap("theme:Ноћ")
        compose.onNodeWithTag("glassDimSlider").assertDoesNotExist()
    }

    @Test
    fun theValuesAreShownBesideTheSliders() {
        openSettings()
        tap("theme:winter-frost")
        compose.onNodeWithTag("glassBlurSlider").performScrollTo()
        compose.onNodeWithTag("glassBlurValue").assertTextEquals("${Glass.DEFAULT}")
        compose.onNodeWithTag("glassDimValue").assertTextEquals("${GlassDim.DEFAULT}")
    }

    // The mock card follows the shading on every Android: the darkest and the lightest tint
    // differ over the same picture.
    @Test
    fun thePreviewFollowsTheDim() {
        openSettings()
        tap("theme:winter-snow")
        compose.onNodeWithTag("glassDimSlider").performScrollTo()
        slideDim(GlassDim.MIN)
        val light = preview()
        slideDim(GlassDim.MAX)
        compose.waitUntil(30_000) { !preview().contentEquals(light) }
        val dark = preview()
        slideDim(GlassDim.MIN)
        compose.waitUntil(10_000) { preview().contentEquals(light) }
        assertTrue("the preview must change with the shading", !dark.contentEquals(light))
    }
}
