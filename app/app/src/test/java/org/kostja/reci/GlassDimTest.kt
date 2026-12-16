package org.kostja.reci

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.GlassDim
import org.kostja.reci.data.Prefs
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The rule of "Затемнение карточки" against tests/glass-dim.json, which the iPhone app and the
// web version are checked against too: ./gradlew testDebugUnitTest --tests org.kostja.reci.GlassDimTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GlassDimTest {
    private val fixture = JSONObject(File("../../tests/glass-dim.json").readText())
    private val floor = fixture.getDouble("floor").toFloat()
    private val alphas = listOf(0.1f, 0.35f, 0.68f, 0.8f, 0.9f)

    @Test
    fun theRangeAndTheDefaultAreTheSharedOnes() {
        assertEquals(fixture.getInt("default"), GlassDim.DEFAULT)
        assertEquals(fixture.getInt("min"), GlassDim.MIN)
        assertEquals(fixture.getInt("max"), GlassDim.MAX)
        assertEquals(floor, GlassDim.FLOOR, 0f)
    }

    @Test
    fun aFreshInstallHasTheDefault() {
        assertEquals(GlassDim.DEFAULT, Prefs.glassDim)
    }

    // Not merely close: at the default the tint must be drawn exactly as before.
    @Test
    fun theDefaultLeavesTheTintAsItWas() {
        for (a in alphas) assertEquals(a, GlassDim.alpha(a, fixture.getInt("default")), 0f)
    }

    @Test
    fun theEndsAreTheFloorAndOpaque() {
        for (a in alphas) {
            assertEquals(a * floor, GlassDim.alpha(a, GlassDim.MIN), 0.0001f)
            assertEquals(1f, GlassDim.alpha(a, GlassDim.MAX), 0.0001f)
        }
    }

    @Test
    fun theMiddlesFollowTheFormula() {
        for (a in alphas) {
            assertEquals(a * (floor + (1 - floor) * 0.5f), GlassDim.alpha(a, 25), 0.0001f)
            assertEquals(a + (1 - a) * 0.5f, GlassDim.alpha(a, 75), 0.0001f)
        }
    }

    @Test
    fun theTintGrowsWithTheValueAndStopsAtTheEnds() {
        for (a in alphas) {
            val all = (GlassDim.MIN..GlassDim.MAX).map { GlassDim.alpha(a, it) }
            assertEquals(all.sorted(), all)
            assertEquals(all.size, all.distinct().size)
            assertTrue(all.all { it in 0f..1f })
            assertEquals(GlassDim.alpha(a, GlassDim.MIN), GlassDim.alpha(a, GlassDim.MIN - 10), 0f)
            assertEquals(GlassDim.alpha(a, GlassDim.MAX), GlassDim.alpha(a, GlassDim.MAX + 10), 0f)
        }
    }

    @Test
    fun theValueGoesWithTheProgressFile() {
        val key = fixture.getString("key")
        assertFalse("a phone that never set it exports none", Prefs.exportJson().has(key))
        for (v in listOf(0, 17, 100)) {
            Prefs.glassDim = v
            val out = Prefs.exportJson()
            assertEquals(v, out.getInt(key))
            Prefs.glassDim = GlassDim.DEFAULT
            Prefs.importJson(out)
            assertEquals(v, Prefs.glassDim)
        }
    }

    // The two settings are separate: one in a file moves the other not.
    @Test
    fun aFileWithOneSettingLeavesTheOtherAlone() {
        Prefs.glassBlur = 12
        Prefs.glassDim = 80
        Prefs.importJson(JSONObject().put("glassDim", 20))
        assertEquals(12, Prefs.glassBlur)
        assertEquals(20, Prefs.glassDim)
        Prefs.importJson(JSONObject().put("glassBlur", 90))
        assertEquals(90, Prefs.glassBlur)
        assertEquals(20, Prefs.glassDim)
    }
}
