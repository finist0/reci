package org.kostja.reci

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Repo
import org.kostja.reci.data.ShareApp
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.ShareAppScreen
import org.kostja.reci.ui.ShareQrScreen

// The tiles and the QR code of "Поделиться приложением" fit a narrow phone with a large font:
// nothing sticks out at the right, no text is cut. The screen size and the font scale are set
// inside the test, so it checks the same on any emulator.
@RunWith(AndroidJUnit4::class)
class ShareAppLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private var width by mutableIntStateOf(320)
    private var height by mutableIntStateOf(568)
    private var fontScale by mutableFloatStateOf(1f)

    private val sizes = listOf(320 to 568, 360 to 640, 411 to 891)
    private val scales = listOf(1f, 1.5f, 2f)

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
    }

    // A phone screen of that size and font scale. A tablet's own configuration would make the
    // theme lay the screen out a size larger.
    @Composable
    private fun Phone(content: @Composable () -> Unit) {
        val conf = Configuration(LocalConfiguration.current).apply {
            screenWidthDp = width
            screenHeightDp = height
            smallestScreenWidthDp = minOf(width, height)
        }
        CompositionLocalProvider(
            LocalConfiguration provides conf,
            LocalDensity provides Density(LocalDensity.current.density, fontScale),
        ) {
            // A new screen for each size and scale, as a phone makes it on a change of its
            // configuration: a text with autoSize keeps the one it was made with when only that
            // changes (Compose 1.12: TextAnnotatedStringElement.equals leaves autoSize out).
            key(width, height, fontScale) {
                ReciTheme { Box(Modifier.size(width.dp, height.dp)) { content() } }
            }
        }
    }

    private fun each(check: (String) -> Unit) {
        for ((w, h) in sizes) for (scale in scales) {
            width = w
            height = h
            fontScale = scale
            compose.waitForIdle()
            check("$w×$h dp, font $scale")
        }
    }

    private fun layout(node: SemanticsNodeInteraction): TextLayoutResult {
        val got = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(got) }
        return got.single()
    }

    // The text is whole: no line ellipsized, none lost past the last line or below its box, none
    // wider than its box. Not by hasVisualOverflow: for a Text of a plain string the action lays
    // the text out again as wide as its box could be (ParagraphLayoutCache.
    // slowCreateTextLayoutResultOrNull), and a text narrower than that counted as overflowing.
    private fun assertWhole(node: SemanticsNodeInteraction, what: String) {
        val l = layout(node)
        val lines = 0 until l.lineCount
        val wide = lines.filter { l.getLineRight(it) - l.getLineLeft(it) > l.size.width }
        assertTrue(
            "$what is cut: ${l.lineCount} lines in ${l.size}, over the last ${l.didOverflowHeight}, wider $wide",
            !l.didOverflowHeight && lines.none { l.isLineEllipsized(it) } && wide.isEmpty(),
        )
    }

    // Within the width of the screen.
    private fun assertInside(node: SemanticsNodeInteraction, what: String) {
        val b = node.getUnclippedBoundsInRoot()
        assertTrue("$what sticks out: $b", b.left >= 0.dp && b.right <= width.dp && b.width > 0.dp)
    }

    @Test
    fun theTilesFitANarrowPhoneWithALargeFont() {
        compose.setContent { Phone { ShareAppScreen(open = {}, back = {}) } }
        each { at ->
            assertWhole(compose.onNodeWithTag("headerTitle"), "the title at $at")
            assertInside(compose.onNodeWithContentDescription("Поделиться"), "the share icon at $at")
            for (target in ShareApp.targets) {
                val tile = compose.onNodeWithTag("share:${target.id}").performScrollTo().assertIsDisplayed()
                assertInside(tile, "the tile ${target.id} at $at")
                for (text in listOf(target.title, target.summary)) {
                    val node = compose.onNodeWithText(text, useUnmergedTree = true)
                    assertWhole(node, "«$text» at $at")
                    val t = node.getUnclippedBoundsInRoot()
                    val b = tile.getUnclippedBoundsInRoot()
                    assertTrue("«$text» leaves its tile at $at: $t in $b", t.left >= b.left && t.right <= b.right)
                }
            }
        }
    }

    @Test
    fun theCodeFitsANarrowPhoneWithALargeFont() {
        compose.setContent { Phone { ShareQrScreen("apk", back = {}) } }
        val target = ShareApp.target("apk")!!
        each { at ->
            assertWhole(compose.onNodeWithTag("headerTitle"), "the title at $at")
            assertInside(compose.onNodeWithContentDescription("Поделиться"), "the share icon at $at")
            val qr = compose.onNodeWithTag("qr").assertIsDisplayed()
            assertInside(qr, "the code at $at")
            val b = qr.getUnclippedBoundsInRoot()
            assertEquals("a square code at $at", b.width.value, b.height.value, 0.5f)
            assertTrue("a small code at $at: $b", b.width >= 160.dp)
            for (tag in listOf("shareUrl", "shareAbout")) {
                val node = compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                assertInside(node, "$tag at $at")
                assertWhole(node, "$tag at $at")
            }
            compose.onNodeWithText(target.url).assertIsDisplayed()
        }
    }
}
