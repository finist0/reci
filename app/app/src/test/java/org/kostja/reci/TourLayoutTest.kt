package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.TourLayout
import org.kostja.reci.data.TourLayout.Box
import org.kostja.reci.data.TourLayout.Size
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

// The tips of a tour never cover each other, a target or an arrow, on the screens and font
// scales of tests/tour-layout.json, with the sizes of the texts by its model:
// ./gradlew testDebugUnitTest --tests org.kostja.reci.TourLayoutTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TourLayoutTest {
    private val fixture = JSONObject(File("../../tests/tour-layout.json").readText())
    private val model = fixture.getJSONObject("model")

    private fun d(k: String) = model.getDouble(k).toFloat()

    // A block of text of n characters at a font scale, at most maxW wide with its padding.
    private fun lines(n: Int, scale: Float, maxW: Float): Int {
        val perLine = max(1, floor((maxW - 2 * d("padH")) / (d("charWidth") * scale)).toInt())
        return ceil(n / perLine.toFloat()).toInt()
    }

    private fun tip(n: Int, scale: Float, maxW: Float) = Size(
        min(maxW, n * d("charWidth") * scale + 2 * d("padH")),
        lines(n, scale, maxW) * d("lineHeight") * scale + 2 * d("padV"),
    )

    private fun main(texts: List<Int>, scale: Float, maxW: Float): Size {
        val blocks = texts.filter { it > 0 }
        val text = blocks.sumOf { lines(it, scale, maxW) * d("lineHeight").toDouble() * scale }.toFloat() +
            d("between") * max(0, blocks.size - 1) + if (blocks.isEmpty()) 0f else d("between")
        return Size(maxW, 2 * d("padV") + text + d("buttons") * scale)
    }

    private fun box(a: JSONArray) = Box(a.getDouble(0).toFloat(), a.getDouble(1).toFloat(), a.getDouble(2).toFloat(), a.getDouble(3).toFloat())

    private fun place(c: JSONObject): List<TourLayout.Placement> {
        val a = c.getJSONObject("area")
        val area = TourLayout.Area(a.getDouble("w").toFloat(), a.getDouble("h").toFloat(), a.optDouble("top", 0.0).toFloat(), a.optDouble("bottom", 0.0).toFloat())
        val scale = c.getDouble("scale").toFloat()
        val anchors = c.getJSONArray("anchors").let { arr -> List(arr.length()) { box(arr.getJSONArray(it)) } }
        val tips = c.getJSONArray("tips").let { arr -> List(arr.length()) { arr.getInt(it) } }
        return TourLayout.place(
            area, anchors,
            tip = { i, w -> tip(tips[i], scale, w) },
            main = { w, merged -> main(listOf(c.getInt("main")) + merged.map { tips[it] }, scale, w) },
            lone = c.getBoolean("lone"),
        )
    }

    private val cases = fixture.getJSONArray("cases").let { a -> List(a.length()) { a.getJSONObject(it) } }

    // How far the middle of an arrow is from the straight line between its ends.
    private fun bulge(a: TourLayout.Arrow) = hypot(a.via.x - (a.from.x + a.to.x) / 2, a.via.y - (a.from.y + a.to.y) / 2) / 2

    @Test
    fun nothingIsOverAnythingElseOnAnyScreen() {
        for (c in cases) {
            val a = c.getJSONObject("area")
            val area = TourLayout.Area(a.getDouble("w").toFloat(), a.getDouble("h").toFloat(), a.optDouble("top", 0.0).toFloat(), a.optDouble("bottom", 0.0).toFloat())
            for ((n, p) in place(c).withIndex()) {
                assertEquals("${c.getString("name")}, screen ${n + 1}", emptyList<String>(), TourLayout.problems(area, p))
            }
        }
    }

    @Test
    fun everyTargetIsShownOnceInItsOrder() {
        for (c in cases) {
            val all = place(c).flatMap { it.targets }
            val n = c.getJSONArray("anchors").length()
            assertEquals(c.getString("name"), n, all.size)
            assertEquals(c.getString("name"), (0 until n).toSet(), all.toSet())
        }
    }

    @Test
    fun anOrdinaryPhoneShowsEachStepOnOneScreen() {
        val ordinary = cases.filter { it.getBoolean("oneScreen") }
        assertTrue("the fixture has ordinary phones", ordinary.size >= 12)
        for (c in ordinary) {
            val p = place(c)
            assertEquals(c.getString("name"), 1, p.size)
        }
    }

    @Test
    fun aLoneTipIsToldInTheMainTip() {
        for (c in cases.filter { it.getBoolean("lone") }) {
            val p = place(c)
            assertEquals(c.getString("name"), listOf(listOf(0)), p.map { it.merged })
        }
    }

    // The largest font on the smallest phone still shows every target, some of them on further
    // screens or in the main tip.
    @Test
    fun theLargestFontOnTheSmallestPhoneSplitsTheStep() {
        val c = cases.first { it.getString("name") == "320x568 x2 card 1" }
        assertTrue(place(c).size > 1)
    }

    @Test
    fun aSegmentRunsThroughABoxOnlyInsideIt() {
        val b = Box(10f, 10f, 20f, 20f)
        assertTrue(TourLayout.cuts(TourLayout.Pt(0f, 15f), TourLayout.Pt(30f, 15f), b))
        assertTrue(!TourLayout.cuts(TourLayout.Pt(0f, 10f), TourLayout.Pt(30f, 10f), b))
        assertTrue(!TourLayout.cuts(TourLayout.Pt(0f, 0f), TourLayout.Pt(9f, 30f), b))
    }

    @Test
    fun aLoneTipToldInTheMainTipSitsNextToItsTarget() {
        for (c in cases) {
            for (p in place(c).filter { it.rings.size == 1 && it.tips[0] == null }) {
                val r = p.rings[0]
                assertTrue(c.getString("name"), abs(p.main.t - r.b - TourLayout.GAP) < 0.01f || abs(r.t - p.main.b - TourLayout.GAP) < 0.01f)
            }
        }
    }

    @Test
    fun nearlyEveryArrowGoesAlmostStraight() {
        val arrows = cases.flatMap { c -> place(c).flatMap { it.arrows } }
        assertTrue(arrows.count { bulge(it) <= 5.01f } >= 0.9 * arrows.size)
    }

    @Test
    fun anArrowWithNothingInItsWayGoesAlmostStraightOntoTheFlatEdgeOfTheRing() {
        val area = TourLayout.Area(390f, 844f)
        for ((x, y) in listOf(40f to 60f, 250f to 60f, 40f to 700f, 300f to 700f)) {
            val p = TourLayout.place(area, listOf(Box(x, y, x + 60, y + 44)), tip = { _, _ -> Size(0f, 0f) }, main = { w, _ -> Size(w, 120f) }, lone = true).single()
            val a = p.arrows.single()
            val r = p.rings.single()
            val inset = min(TourLayout.CORNER, r.h / 2)
            assertTrue("$x,$y", bulge(a) <= 5.01f)
            assertTrue("$x,$y", a.to.x >= r.l + inset - 0.01f && a.to.x <= r.r - inset + 0.01f)
            assertEquals(emptyList<String>(), TourLayout.problems(area, p))
        }
    }
}
