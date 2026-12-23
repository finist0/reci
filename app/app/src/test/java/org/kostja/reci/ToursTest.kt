package org.kostja.reci

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.Intro
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Telemetry
import org.kostja.reci.data.Tours
import org.kostja.reci.ui.AppActivity
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
                    "finish" -> s = Tours.finished(s, step.getString("tour"), strings(step.optJSONArray("also")).orEmpty().toSet())
                    "again" -> s = Tours.again()
                    "" -> if (step.has("open")) {
                        val want = if (step.isNull("expect")) null else step.getString("expect")
                        assertEquals(at, want, Tours.opened(s, off, step.getString("open"), step.getBoolean("own")))
                    } else {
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
        assertEquals(setOf(Tours.CARD, Tours.ARTICLE) + Tours.SCREENS, content.tours.map { it.id }.toSet())
        assertTrue(content.skip.isNotBlank())
        for (t in content.tours) for (s in t.steps) {
            for (need in s.needs + s.tips.flatMap { it.needs }) assertTrue("${t.id}.${s.id}: $need", need.removePrefix("!") in Tours.NEEDS)
            for (tip in s.tips) assertTrue("${t.id}.${s.id}: ${tip.anchor}", tip.anchor in Tours.ANCHORS)
            for (tip in s.tips) for (c in tip.covers) assertTrue("${t.id}.${s.id}: covers $c", c in Tours.SCREENS && c != t.id)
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

    // The tours of the screens, in the order their steps come, with every need met and with
    // none: what a user of each deck and settings may see.
    private fun ids(id: String, has: Set<String>) = Tours.steps(content.tours.first { it.id == id }, has).map { s -> s.id to s.tips.map { it.anchor } }

    @Test
    fun theScreenToursHaveTheirSteps() {
        val all = Tours.NEEDS - "listDone"
        assertEquals(listOf("choose" to listOf("cats.levelCheck", "cats.levelList"), "lists" to listOf("cats.section", "cats.marks"), "learn" to listOf("cats.learn")), ids(Tours.CATEGORIES, emptySet()))
        assertEquals(listOf("tick" to listOf("list.tick")), ids(Tours.LIST, setOf("listWord")))
        // A list of articles only has no tick: nothing to show.
        assertEquals(emptyList<Pair<String, List<String>>>(), ids(Tours.LIST, all - "listWord"))
        assertEquals(listOf("row" to listOf("fav.star", "list.tick"), "learn" to listOf("fav.learn")), ids(Tours.FAVOURITES, all))
        // The tick once the tour of a list was seen, or with no word starred, is not told again.
        assertEquals(listOf("row" to listOf("fav.star"), "learn" to listOf("fav.learn")), ids(Tours.FAVOURITES, all + "listDone"))
        assertEquals(listOf("row" to listOf("fav.star"), "learn" to listOf("fav.learn")), ids(Tours.FAVOURITES, all - "favWord"))
        assertEquals(emptyList<Pair<String, List<String>>>(), ids(Tours.FAVOURITES, all - "favs"))
        assertEquals(listOf("dir", "types", "keys"), ids(Tours.SEARCH, all).map { it.first })
        assertEquals(listOf("dir", "types"), ids(Tours.SEARCH, all - "letters").map { it.first })
        assertEquals(listOf("tabs" to listOf("ref.tabs")), ids(Tours.REFERENCE, all))
        // The phrases are named only where the deck has them.
        val tabs = { has: Set<String> -> Tours.steps(content.tours.first { it.id == Tours.REFERENCE }, has).single().tips.single().text }
        assertTrue(tabs(all).contains("выражения"))
        assertTrue(!tabs(all - "phrases").contains("выражения"))
        // The decks without grammar have two tabs, which say what they are.
        assertEquals(emptyList<Pair<String, List<String>>>(), ids(Tours.REFERENCE, all - "reference"))
        assertEquals(listOf("table" to listOf("topic.table")), ids(Tours.TOPIC, emptySet()))
        // One tip on a tap on a case, which tells of the article only where the deck has one.
        assertEquals(listOf("case" to listOf("forms.case")), ids(Tours.FORMS, all))
        assertEquals(listOf("case" to listOf("forms.case")), ids(Tours.FORMS, emptySet()))
        assertEquals(
            listOf("help" to listOf("settings.help"), "active" to listOf("settings.activeSize"), "lock" to listOf("settings.lock"), "accents" to listOf("settings.accents")),
            ids(Tours.SETTINGS, setOf("sr", "accentKey")),
        )
        assertEquals(listOf("help", "active", "lock"), ids(Tours.SETTINGS, all - "sr").map { it.first })
        assertEquals("settings.accentKey", ids(Tours.SETTINGS, setOf("sr", "fullAccents")).last().second.single())
    }

    // The tick works as a long press on «Знаю» only where there is a «Знаю» to hold.
    @Test
    fun theTickNamesKnowOnlyWithTheAnswerButtons() {
        val tick = { has: Set<String> -> Tours.steps(content.tours.first { it.id == Tours.LIST }, has).single().tips.single().text }
        assertTrue(tick(setOf("listWord", "marks")).contains("«Знаю»"))
        assertTrue(!tick(setOf("listWord")).contains("«Знаю»"))
        assertTrue(tick(setOf("listWord")).contains("отменит первый"))
    }

    @Before
    fun prefs() {
        Prefs.init(RuntimeEnvironment.getApplication())
        Tours.off = false
        Tours.resetForTest()
    }

    @After
    fun clean() {
        Tours.running.value = null
        Tours.disarm()
    }

    // A screen the user opens starts its tour over that screen, at its depth in the stack.
    @Test
    fun openingAScreenStartsItsTourOverIt() {
        Prefs.tours = Tours.State(setOf(Tours.CARD))
        Tours.open(Tours.SEARCH, 2)
        assertEquals(Tours.Run(Tours.SEARCH, depth = 2), Tours.running.value)
        // Another screen opened meanwhile does not take its place.
        Tours.open(Tours.SETTINGS, 3)
        assertEquals(Tours.SEARCH, Tours.running.value!!.id)
        Tours.end()
        assertEquals(setOf(Tours.CARD, Tours.SEARCH), Prefs.tours!!.done)
        Tours.open(Tours.SEARCH, 2)
        assertNull(Tours.running.value)
        Tours.open(null, 2)
        assertNull(Tours.running.value)
    }

    // An article of the reference starts its tour only once a wide table shows, on the article
    // the user opened.
    @Test
    fun anArticleWaitsForAWideTable() {
        Prefs.tours = Tours.State(setOf(Tours.CARD))
        Tours.open(Tours.TOPIC, 3)
        assertNull(Tours.running.value)
        Tours.wideTable()
        assertEquals(Tours.Run(Tours.TOPIC, depth = 3), Tours.running.value)
        Tours.close()
        // Not done: the next article with a wide table brings it again, but not one left by
        // Back or a route of the lock card.
        Tours.open(Tours.TOPIC, 3)
        Tours.disarm()
        Tours.wideTable()
        assertNull(Tours.running.value)
        // Nor a wide table after the tour was done.
        Prefs.tours = Tours.State(setOf(Tours.CARD, Tours.TOPIC))
        Tours.open(Tours.TOPIC, 3)
        Tours.wideTable()
        assertNull(Tours.running.value)
    }

    // A tip of the favourites covers the tour of a list: done or skipped, both are done.
    @Test
    fun aTipCoversAnotherTour() {
        Prefs.tours = Tours.State(setOf(Tours.CARD))
        Tours.open(Tours.FAVOURITES, 2)
        Tours.cover(listOf(Tours.LIST))
        Tours.skip()
        assertEquals(setOf(Tours.CARD, Tours.FAVOURITES, Tours.LIST), Prefs.tours!!.done)
        assertTrue(Tours.running.value!!.skipped)
        Tours.close()
        assertNull(Tours.running.value)
    }

    // The targets of the turns shown are kept with the run: a turned screen goes on with the
    // turn it was at, and the next step starts afresh.
    @Test
    fun theTurnsOfAStepOutliveTheScreen() {
        Prefs.tours = Tours.State(setOf(Tours.CARD))
        Tours.open(Tours.CATEGORIES, 2)
        Tours.next(parts = 1, steps = 3, more = true, shown = listOf("cats.levelCheck"))
        assertEquals(Tours.Run(Tours.CATEGORIES, group = 1, depth = 2, seen = listOf("cats.levelCheck")), Tours.running.value)
        Tours.next(parts = 1, steps = 3, more = false, shown = listOf("cats.levelList"))
        assertEquals(Tours.Run(Tours.CATEGORIES, step = 1, depth = 2), Tours.running.value)
    }

    // The task of the app was swept away from the recent apps in the middle of the tour of the
    // settings, and the service of the lock card kept the process. The new activity starts on the
    // card with a stack of its own: the tour of the old one is not left running, unseen, to hold
    // every other tour and the lock screen offer, or to come up over the next screen opened at
    // its depth. A turned screen keeps its tour.
    @Test
    fun aNewActivityDropsTheTourOfTheOldOne() {
        Telemetry.post = { _, _ -> 204 }
        DictUpdate.get = { null }
        Prefs.intro = Intro.State(pairAsked = true, offerLeft = 0, offerAt = 0)
        Intro.showing.value = Intro.Show.NONE
        Prefs.tours = Tours.State(setOf(Tours.CARD, Tours.ARTICLE))
        Tours.running.value = Tours.Run(Tours.SETTINGS, step = 1, depth = 2)
        val main = Robolectric.buildActivity(AppActivity::class.java).setup()
        assertNull("the tour of the old activity", Tours.running.value)
        assertFalse(Tours.SETTINGS in Prefs.tours!!.done)
        Tours.open(Tours.SEARCH, 2)
        assertEquals(Tours.Run(Tours.SEARCH, depth = 2), Tours.running.value)
        main.recreate()
        assertEquals(Tours.Run(Tours.SEARCH, depth = 2), Tours.running.value)
    }

    // A tour none of whose targets came goes, not done, and does not come again by itself while
    // the process lives: the card tour, still due, would else close and start again at once,
    // forever. The help brings it, and so does "Show the tours again". A tour that only gave way
    // to a route of the lock card comes again.
    @Test
    fun aTourThatFoundNoTargetDoesNotComeAgainByItself() {
        Prefs.tours = Tours.State(setOf(Tours.CARD))
        Tours.open(Tours.SEARCH, 2)
        Tours.close()
        Tours.open(Tours.SEARCH, 2)
        Tours.miss()
        assertNull(Tours.running.value)
        assertFalse(Tours.SEARCH in Prefs.tours!!.done)
        Tours.open(Tours.SEARCH, 2)
        assertNull(Tours.running.value)
        Tours.start(Tours.SEARCH, 2)
        assertEquals(Tours.Run(Tours.SEARCH, depth = 2), Tours.running.value)
        Tours.close()
        Tours.open(Tours.SEARCH, 2)
        assertEquals(Tours.Run(Tours.SEARCH, depth = 2), Tours.running.value)
        Tours.close()
        Prefs.tours = Tours.State(emptySet())
        Tours.start(Tours.CARD)
        Tours.miss()
        assertTrue(Tours.isMissed(Tours.CARD))
        Tours.showAgain()
        assertFalse(Tours.isMissed(Tours.CARD))
    }

    // The setup of the next test forgets a tour this one left missed.
    @Test
    fun theResetForTheNextTestForgetsAMissedTour() {
        Prefs.tours = Tours.State(setOf(Tours.CARD))
        Tours.open(Tours.SEARCH, 2)
        Tours.miss()
        Tours.resetForTest()
        assertFalse(Tours.isMissed(Tours.SEARCH))
        Tours.open(Tours.SEARCH, 2)
        assertEquals(Tours.Run(Tours.SEARCH, depth = 2), Tours.running.value)
    }

    // Show the tours again: every tour waits again, the screens' too.
    @Test
    fun showAgainMakesEveryTourWait() {
        Prefs.tours = Tours.State(setOf(Tours.CARD, Tours.ARTICLE) + Tours.SCREENS)
        Tours.showAgain()
        assertEquals(emptySet<String>(), Prefs.tours!!.done)
        assertNull(Tours.running.value)
    }
}

