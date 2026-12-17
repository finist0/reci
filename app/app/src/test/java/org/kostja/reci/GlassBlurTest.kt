package org.kostja.reci

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Glass
import org.kostja.reci.data.Prefs
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// The rule of "Матовость стекла" against tests/glass.json, which the iPhone app and the web
// version are checked against too: ./gradlew testDebugUnitTest --tests org.kostja.reci.GlassBlurTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GlassBlurTest {
    private val fixture = JSONObject(File("../../tests/glass.json").readText())

    @Test
    fun theRangeAndTheDefaultAreTheSharedOnes() {
        assertEquals(fixture.getInt("default"), Glass.DEFAULT)
        assertEquals(fixture.getInt("min"), Glass.MIN)
        assertEquals(fixture.getInt("max"), Glass.MAX)
        assertEquals(fixture.getInt("maxRadius"), Glass.MAX_RADIUS)
        assertEquals(fixture.getInt("curve"), Glass.CURVE)
        assertEquals(fixture.getDouble("middleRadius").toFloat(), Glass.MIDDLE_RADIUS, 0f)
    }

    @Test
    fun aFreshInstallHasTheDefault() {
        assertEquals(Glass.DEFAULT, Prefs.glassBlur)
    }

    @Test
    fun eachHalfIsTheCurvedShareOfItsTravel() {
        val max = fixture.getDouble("maxRadius")
        val middle = fixture.getDouble("middleRadius")
        val curve = fixture.getDouble("curve")
        for (v in listOf(0, 1, 25, 49, 50, 51, 73, 100)) {
            val r = if (v <= 50) middle * Math.pow(v / 50.0, curve) else middle + (max - middle) * Math.pow((v - 50) / 50.0, curve)
            assertEquals("value $v", r.toFloat(), Glass.radius(v), 0.0001f)
        }
        assertEquals(0f, Glass.radius(0), 0f)
        assertEquals(max.toFloat(), Glass.radius(fixture.getInt("max")), 0f)
        assertEquals(Glass.MIDDLE_RADIUS, Glass.radius(Glass.DEFAULT), 0f)
    }

    // The middle of the slider must never look more frosted than the end.
    @Test
    fun noValueIsMoreFrostedThanAHigherOne() {
        for (v in Glass.MIN until Glass.MAX) assertTrue("value $v", Glass.radius(v) < Glass.radius(v + 1))
    }

    @Test
    fun theRadiusGrowsWithTheValueAndStopsAtTheEnds() {
        val all = (Glass.MIN..Glass.MAX).map(Glass::radius)
        assertEquals(all.sorted(), all)
        assertEquals(all.size, all.distinct().size)
        assertEquals(Glass.radius(Glass.MIN), Glass.radius(Glass.MIN - 10), 0f)
        assertEquals(Glass.radius(Glass.MAX), Glass.radius(Glass.MAX + 10), 0f)
        assertEquals(Glass.MAX_RADIUS.toFloat(), Glass.radius(Glass.MAX + 10), 0f)
    }

    @Test
    fun theValueIsStoredAsItIsSet() {
        Prefs.glassBlur = 0
        assertEquals(0, Prefs.glassBlur)
        Prefs.glassBlur = 83
        assertEquals(83, Prefs.glassBlur)
    }

    // The progress file carries the value under the key of the fixture, as the font size travels.
    @Test
    fun theValueGoesWithTheProgressFile() {
        val key = fixture.getString("key")
        assertFalse("a phone that never set it exports none", Prefs.exportJson().has(key))
        for (v in listOf(0, 17, 100)) {
            Prefs.glassBlur = v
            val out = Prefs.exportJson()
            assertEquals(v, out.getInt(key))
            Prefs.glassBlur = Glass.DEFAULT
            Prefs.importJson(out)
            assertEquals(v, Prefs.glassBlur)
        }
    }

    // A file that has no value (an older version, or a phone that never set it) leaves the
    // value of this phone alone.
    @Test
    fun aFileWithoutTheValueKeepsTheOneOnThePhone() {
        Prefs.glassBlur = 12
        Prefs.importJson(JSONObject().put("wordSize", 40))
        assertEquals(12, Prefs.glassBlur)
    }

    // A backup carries the value as it was set; the radius of an odd one stays in the range.
    @Test
    fun aValueFromABackupOutsideTheRangeIsKeptWithinIt() {
        Prefs.importJson(JSONObject().put(fixture.getString("key"), 250))
        assertEquals(250, Prefs.glassBlur)
        assertEquals(Glass.MAX_RADIUS.toFloat(), Glass.radius(Prefs.glassBlur), 0f)
        Prefs.importJson(JSONObject().put(fixture.getString("key"), -5))
        assertEquals(0f, Glass.radius(Prefs.glassBlur), 0f)
        assertTrue(Glass.radius(Prefs.glassBlur) >= 0f)
    }
}
