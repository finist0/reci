package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Tours
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// When a tour starts and when the lock screen offer waits for it, by the scenarios of
// tests/tours.json, which the iPhone app and the web will run too; the state kept between
// starts; and assets/tours.json itself:
// ./gradlew testDebugUnitTest --tests org.kostja.reci.ToursTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ToursTest {
    private val fixture = JSONObject(File("../../tests/tours.json").readText())
    private val content = Tours.parse(File("src/main/assets/tours.json").readText())

    private fun strings(a: JSONArray?) = if (a == null) null else List(a.length()) { a.getString(it) }

    private fun scene(o: JSONObject) = Tours.Scene(
        choosing = o.optBoolean("choosing"),
        crash = o.optBoolean("crash"),
        news = o.optBoolean("news"),
        onCard = o.optBoolean("onCard", true),
        ready = o.optBoolean("ready", true),
        article = o.optBoolean("article"),
        shown = strings(o.optJSONArray("shown"))?.toSet() ?: setOf(Tours.CARD, Tours.ARTICLE),
    )

    @Test
    fun scenarios() {
        val all = fixture.getJSONArray("scenarios")
        for (n in 0 until all.length()) {
            val sc = all.getJSONObject(n)
            val name = sc.getString("name")
            val off = sc.optBoolean("off")
            var s = sc.optJSONObject("state")?.let { Tours.State(strings(it.getJSONArray("done"))!!.toSet()) }
            val steps = sc.getJSONArray("steps")
            for (i in 0 until steps.length()) {
                val step = steps.getJSONObject(i)
                val at = "$name, step ${i + 1}"
                when (step.optString("do")) {
                    "finish" -> s = Tours.finished(s, step.getString("tour"))
                    "again" -> s = Tours.again()
                    "" -> {
                        val want = if (step.isNull("expect")) null else step.getString("expect")
                        assertEquals(at, want, Tours.due(s, off, scene(step.getJSONObject("scene"))))
                        if (step.has("offerHeld")) assertEquals("$at, offer", step.getBoolean("offerHeld"), Tours.holdsOffer(s, off))
                    }
                    else -> throw AssertionError("$at: unknown step")
                }
            }
        }
    }

    @Test
    fun theStateComesBackAsSaved() {
        val s = Tours.State(setOf("card", "article"))
        assertEquals(s, Tours.State.fromJson(s.toJson()))
        assertEquals(Tours.State(emptySet()), Tours.State.fromJson(Tours.State(emptySet()).toJson()))
        assertNull(Tours.State.fromJson("{\"start\": 3}"))
        assertNull(Tours.State.fromJson("not json"))
    }

    @Test
    fun aNeedIsMetByWhatIsThereAndANegatedOneByWhatIsNot() {
        assertTrue(Tours.meets(listOf("marks", "!review"), setOf("marks")))
        assertTrue(!Tours.meets(listOf("marks", "!review"), setOf("marks", "review")))
        assertTrue(!Tours.meets(listOf("marks"), emptySet()))
        assertTrue(Tours.meets(emptyList(), emptySet()))
    }

    // Every tip points at a target the screens mark and needs only what the app tells; the card
    // tour has a demo card for each deck; each step has one tip per target in any settings.
    @Test
    fun theToursPointAtTargetsTheScreensMark() {
        val decks = Regex("\"id\":\\s*\"([^\"]*)\"").findAll(File("src/main/assets/decks.json").readText()).map { it.groupValues[1] }.toSet()
        assertEquals(decks, content.demo.keys)
        assertEquals(setOf(Tours.CARD, Tours.ARTICLE), content.tours.map { it.id }.toSet())
        assertTrue(content.skip.isNotBlank())
        for (t in content.tours) for (s in t.steps) {
            for (need in s.needs + s.tips.flatMap { it.needs }) assertTrue("${t.id}.${s.id}: $need", need.removePrefix("!") in Tours.NEEDS)
            for (tip in s.tips) assertTrue("${t.id}.${s.id}: ${tip.anchor}", tip.anchor in Tours.ANCHORS)
        }
        val all = Tours.NEEDS.toList()
        for (mask in 0 until (1 shl all.size)) {
            val has = all.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.toSet()
            for (t in content.tours) for (s in Tours.steps(t, has)) {
                val anchors = s.tips.map { it.anchor }
                assertEquals("${t.id}.${s.id} with $has", anchors.distinct(), anchors)
            }
        }
    }

    // The first step speaks of the places the card leads to and comes in any deck and settings.
    @Test
    fun theCardTourAlwaysHasItsFirstStep() {
        val card = content.tours.first { it.id == Tours.CARD }
        assertEquals("places", Tours.steps(card, emptySet()).first().id)
        assertEquals(4, Tours.steps(card, emptySet()).first().tips.size)
        assertEquals(listOf("places", "icons", "text", "know", "accents"), Tours.steps(card, Tours.NEEDS).map { it.id })
    }

    // «Проверим через три недели» only where learned words are checked at all.
    @Test
    fun theCheckOfALearnedWordIsToldOnlyWithChecks() {
        val card = content.tours.first { it.id == Tours.CARD }
        val know = { has: Set<String> -> Tours.steps(card, has).first { it.id == "know" }.tips.first { it.anchor == "card.know" }.text }
        assertTrue(know(setOf("marks", "review")).contains("проверим"))
        assertTrue(!know(setOf("marks")).contains("провер"))
    }
}
