package org.kostja.reci.data

import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject

// The tours: on a real screen, dimmed, arrows to what can be tapped and floating tips that say
// what a tap does. The texts are in assets/tours.json; their keys are in ui.json, as t() wants.
// tests/tours.json checks when a tour starts.
//
// - The card tour comes once, as soon as the card is on screen with nothing else over it: right
//   after the languages are chosen, and on the first start of an update from a version without
//   it. The tour of an article comes the first time an article is on the card after that.
// - Skipped or done, a tour is done; "Show the tours again" makes them all wait again.
// - The state stays on this device, not in the progress file. Without it no tour comes, so the
//   instrumented tests, which clear the settings, see none; the test runner also sets `off`.
// - While the card tour waits or runs, the lock screen offer waits for a later start.
object Tours {
    // Set by the instrumented tests' runner before the app starts: the tests of other things
    // must not find a tour over their screen. The tests of the tours clear it.
    @Volatile
    @JvmStatic
    var off = false

    const val CARD = "card"
    const val ARTICLE = "article"

    // The targets the screens mark (Modifier.tourAnchor); the tips of assets/tours.json point at them.
    val ANCHORS = setOf(
        "card.deck", "card.search", "card.reference", "card.settings", "card.star", "card.topic", "card.compare",
        "card.forms", "card.word", "card.flag", "card.know", "card.stage", "card.headword", "card.hide",
    )

    // What a step or a tip may need: what the deck, the settings and the card of the tour have.
    val NEEDS = setOf("reference", "topic", "compare", "forms", "word", "marks", "review", "accents", "reader")

    // A tip of a step: the target it points at, its text with **bold** parts, the text a screen
    // reader gets instead, and what the deck, the settings or the card must have for it.
    data class Tip(val anchor: String, val text: String, val reader: String? = null, val needs: List<String> = emptyList())

    data class Step(val id: String, val main: String?, val tips: List<Tip>, val needs: List<String> = emptyList())

    data class Tour(val id: String, val steps: List<Step>)

    data class Content(val demo: Map<String, String> = emptyMap(), val tours: List<Tour> = emptyList(), val skip: String = "")

    private fun strings(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) { a.getString(it) }

    private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null

    private fun <T> list(a: JSONArray?, f: (JSONObject) -> T): List<T> =
        if (a == null) emptyList() else List(a.length()) { f(a.getJSONObject(it)) }

    fun parse(json: String): Content {
        val o = JSONObject(json)
        return Content(
            demo = o.optJSONObject("demo")?.let { d -> d.keys().asSequence().associateWith { d.getString(it) } } ?: emptyMap(),
            tours = list(o.optJSONArray("tours")) { t ->
                Tour(t.getString("id"), list(t.optJSONArray("steps")) { s ->
                    Step(
                        s.getString("id"),
                        s.str("main"),
                        list(s.optJSONArray("tips")) { p -> Tip(p.getString("anchor"), p.getString("text"), p.str("reader"), strings(p.optJSONArray("needs"))) },
                        strings(s.optJSONArray("needs")),
                    )
                })
            },
            skip = o.optString("skip"),
        )
    }

    // Whether what `needs` asks for is here: "x" must be in `has`, "!x" must not.
    fun meets(needs: List<String>, has: Set<String>) = needs.all { if (it.startsWith("!")) it.drop(1) !in has else it in has }

    // The steps of a tour here, each with the tips that apply; a step left with neither tips nor
    // text of its own is dropped.
    fun steps(t: Tour, has: Set<String>): List<Step> = t.steps.filter { meets(it.needs, has) }
        .map { s -> s.copy(tips = s.tips.filter { meets(it.needs, has) }) }
        .filter { it.tips.isNotEmpty() || !it.main.isNullOrBlank() }

    // The tours done, skipped ones too.
    data class State(val done: Set<String>) {
        fun toJson(): String = JSONObject().put("done", JSONArray(done.sorted())).toString()

        companion object {
            fun fromJson(s: String): State? = runCatching {
                State(JSONObject(s).getJSONArray("done").let { a -> List(a.length()) { a.getString(it) }.toSet() })
            }.getOrNull()
        }
    }

    // What is on screen when a tour may start. `choosing`: the choice of the languages, or the
    // cards of the pair chosen loading; `crash`, `news`: the report of a crash, the news of an
    // update; `onCard`: the card screen in front, not under another screen; `ready`: the cards and
    // the reference loaded; `article`: the card is an article; `shown`: the tours that have steps
    // with this deck and these settings.
    data class Scene(
        val choosing: Boolean = false,
        val crash: Boolean = false,
        val news: Boolean = false,
        val onCard: Boolean = true,
        val ready: Boolean = true,
        val article: Boolean = false,
        val shown: Set<String> = setOf(CARD, ARTICLE),
    )

    // The tour to start now, if any: never two things at once, and the card tour first.
    fun due(s: State?, off: Boolean, scene: Scene): String? {
        if (s == null || off) return null
        if (scene.choosing || scene.crash || scene.news || !scene.onCard || !scene.ready) return null
        if (CARD !in s.done) return CARD.takeIf { it in scene.shown }
        if (scene.article && ARTICLE !in s.done && ARTICLE in scene.shown) return ARTICLE
        return null
    }

    // Whether the lock screen offer waits: the card tour has yet to come.
    fun holdsOffer(s: State?, off: Boolean) = s != null && !off && CARD !in s.done

    fun finished(s: State?, id: String) = s?.copy(done = s.done + id)

    // Settings → How to use → Show the tours again.
    fun again() = State(emptySet())

    // --- In the app ---

    var content = Content()
        private set

    fun init(ctx: android.content.Context) {
        content = parse(ctx.assets.open("tours.json").bufferedReader().use { it.readText() })
    }

    fun tour(id: String) = content.tours.firstOrNull { it.id == id }

    // A tour on screen: its step, the turn of the step when its targets are too far apart to be
    // in view together, the screen of the turn when the layout splits it, and whether
    // the tip on how to see it again is up after a skip. Kept for the process, so a turned screen
    // keeps it; a process that died starts the tour anew, as it was not done.
    data class Run(val id: String, val step: Int = 0, val part: Int = 0, val skipped: Boolean = false, val group: Int = 0)

    val running = mutableStateOf<Run?>(null)

    // What the card of the tour has and what the settings make of it, for the needs of its tips.
    fun has(w: Word?, reader: Boolean): Set<String> = buildSet {
        if (Grammar.available()) add("reference")
        if (Prefs.useMarks) add("marks")
        if (Prefs.reviewKnown) add("review")
        if (reader) add("reader")
        if (w == null) return@buildSet
        if (Grammar.inlineLinkFor(w) != null || Grammar.linksFor(w).isNotEmpty()) add("topic")
        if (Repo.comparesFor(w).isNotEmpty()) add("compare")
        if (Forms.of(w) != null) add("forms")
        if (w.examples.isNotEmpty()) add("word")
        if (Decks.current.target == "sr" && Prefs.accentMode == 0 && Prefs.accentKey && w.acc.isNotEmpty()) add("accents")
    }

    // The card the card tour is shown on: one of the deck's with all the steps speak of, short
    // enough to show its flag without a scroll. Any card on screen will do if the deck lacks it.
    fun demoWord(): Word? = content.demo[Decks.current.id]?.let { Repo.word(it) }

    // The word of an example the tip on taps points at: one that opens exactly one other card,
    // so that a tap on it does what the tip says; a longer one first, as a form of a word shows
    // best that any form leads to its card. The index of the example and the word, or null.
    fun wordToOpen(examples: List<String>, target: String, native: String, links: Map<String, List<String>>): Pair<Int, String>? {
        for ((i, text) in examples.withIndex()) {
            val words = Lemmas.pieces(text, true, target, native)
                .filter { it.learned && !it.head && links[Lemmas.lookupKey(it.text, target)]?.size == 1 }
                .map { it.text }
            (words.firstOrNull { it.length >= 4 } ?: words.firstOrNull())?.let { return i to it }
        }
        return null
    }

    fun start(id: String) {
        running.value = Run(id)
    }

    // "Next": the next screen of the turn, the next turn of the step, or the next step. `parts`:
    // the screens of this turn; `more`: targets of the step are left for another turn.
    fun next(parts: Int, steps: Int, more: Boolean = false) {
        val r = running.value ?: return
        running.value = when {
            r.part + 1 < parts -> r.copy(part = r.part + 1)
            more -> r.copy(group = r.group + 1, part = 0)
            r.step + 1 < steps -> r.copy(step = r.step + 1, part = 0, group = 0)
            else -> return end()
        }
    }

    // Done: the tour does not come again.
    fun end() {
        val r = running.value ?: return
        Prefs.tours = finished(Prefs.tours, r.id)
        running.value = null
    }

    // Skipped: done as well, and the tip on how to see it again comes up.
    fun skip() {
        val r = running.value ?: return
        Prefs.tours = finished(Prefs.tours, r.id)
        running.value = r.copy(skipped = true)
    }

    // The tip after a skip is closed.
    fun close() {
        running.value = null
    }

    fun showAgain() {
        Prefs.tours = again()
        running.value = null
    }
}
