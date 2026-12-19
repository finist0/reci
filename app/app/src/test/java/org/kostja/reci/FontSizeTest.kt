package org.kostja.reci

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.FontSize
import org.kostja.reci.data.Prefs
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The rule of "Размер шрифта" against tests/font-size.json, which the iPhone app and the web
// version are checked against too: ./gradlew testDebugUnitTest --tests org.kostja.reci.FontSizeTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FontSizeTest {
    private val fixture = JSONObject(File("../../tests/font-size.json").readText())

    @Test
    fun theRangeAndTheDefaultAreTheSharedOnes() {
        assertEquals(fixture.getInt("default"), FontSize.DEFAULT)
        assertEquals(fixture.getInt("min"), FontSize.MIN)
        assertEquals(fixture.getInt("max"), FontSize.MAX)
        assertEquals(fixture.getDouble("phrase").toFloat(), FontSize.PHRASE, 0f)
    }

    @Test
    fun aFreshInstallHasTheDefaultSize() {
        assertEquals(FontSize.DEFAULT, Prefs.wordSize)
        assertEquals(1f, FontSize.scale(Prefs.wordSize), 0f)
    }

    @Test
    fun theCardTextScalesAsTheFixtureSays() {
        val cases = fixture.getJSONArray("scale")
        assertEquals("no cases", true, cases.length() >= 10)
        for (i in 0 until cases.length()) {
            val (size, factor) = cases.getJSONArray(i).let { it.getInt(0) to it.getDouble(1).toFloat() }
            assertEquals("size $size", factor, FontSize.scale(size), 0.00006f)
        }
    }

    // Not merely close: at the default the card must be drawn exactly as before.
    @Test
    fun theDefaultSizeLeavesTheCardTextAsItWas() {
        assertEquals(1f, FontSize.scale(FontSize.DEFAULT), 0f)
    }

    @Test
    fun theFactorGrowsWithTheSizeAndStopsAtTheEnds() {
        val all = (FontSize.MIN..FontSize.MAX).map(FontSize::scale)
        assertEquals(all.sorted(), all)
        assertEquals(all.size, all.distinct().size)
        assertEquals(FontSize.scale(FontSize.MIN), FontSize.scale(FontSize.MIN - 10), 0f)
        assertEquals(FontSize.scale(FontSize.MAX), FontSize.scale(FontSize.MAX + 10), 0f)
    }

    // A backup carries the size as it was set; the factor of an odd one stays in the range.
    @Test
    fun aSizeFromABackupOutsideTheRangeIsKeptWithinIt() {
        Prefs.importJson(JSONObject().put("wordSize", 120))
        assertEquals(120, Prefs.wordSize)
        assertEquals(FontSize.scale(FontSize.MAX), FontSize.scale(Prefs.wordSize), 0f)
    }

    @Test
    fun theHeadwordShrinksSoItsWidestWordFitsAsTheFixtureSays() {
        assertEquals(fixture.getDouble("head_shrink").toFloat(), FontSize.HEAD_SHRINK, 0f)
        assertEquals(fixture.getDouble("head_room").toFloat(), FontSize.HEAD_ROOM, 0f)
        val cases = fixture.getJSONArray("head")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONArray(i)
            val (size, widest, room, want) = List(4) { c.getDouble(it).toFloat() }
            assertEquals("$size, $widest on $room", want, FontSize.head(size, widest, room), 0.0001f)
        }
    }
}
