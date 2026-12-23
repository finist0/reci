package org.kostja.reci.data

import androidx.annotation.VisibleForTesting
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
// - Each other screen with a tour (Что учим, a list of words, the favourites, the search, the
//   reference, an article of the reference, the forms of a noun, the settings) gets it the first
//   time the user opens the screen after the card tour, by a tap in the app: a route of the lock
//   card brings none. The tour of an article of the reference waits for an article with a table
//   wider than the screen.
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
    const val CATEGORIES = "categories"
    const val LIST = "list"
    const val FAVOURITES = "favourites"
    const val SEARCH = "search"
    const val REFERENCE = "reference"
    const val TOPIC = "topic"
    const val FORMS = "forms"
    const val SETTINGS = "settings"

    // The tours of the screens other than the card, which come when the user opens the screen.
    val SCREENS = setOf(CATEGORIES, LIST, FAVOURITES, SEARCH, REFERENCE, TOPIC, FORMS, SETTINGS)

    // The targets the screens mark (Modifier.tourAnchor); the tips of assets/tours.json point at them.
    val ANCHORS = setOf(
        "card.deck", "card.search", "card.reference", "card.settings", "card.star", "card.topic", "card.compare",
        "card.forms", "card.word", "card.flag", "card.know", "card.stage", "card.headword", "card.hide",
        "cats.levelCheck", "cats.levelList", "cats.section", "cats.marks", "cats.learn",
        "list.tick", "fav.star", "fav.learn",
        "search.dir", "search.types", "search.keys",
        "ref.tabs", "topic.table", "forms.case",
        "settings.help", "settings.activeSize", "settings.lock", "settings.accents", "settings.accentKey",
    )

    // What a step or a tip may need: what the deck, the settings and the card of the tour have.
    // The card: reference, topic, compare, forms, word, accents. The settings: marks (the answer
    // buttons), review (checks of learned words), sr (Serbian learned), fullAccents, accentKey
    // (a tap on the headword explains the marks), letters (the search offers the letters a
    // keyboard lacks), listDone (the tour of a list was seen). The deck: phrases (its reference
    // has them). The screen: listWord (a list
    // with a word, not only articles), favs (a starred card), favWord (a starred word).
    val NEEDS = setOf(
        "reference", "topic", "compare", "forms", "word", "marks", "review", "accents", "reader",
        "sr", "fullAccents", "accentKey", "letters", "listDone", "listWord", "favs", "favWord", "otherDeck",
        "phrases",
    )

    // A tip of a step: the target it points at, its text with **bold** parts, the text a screen
    // reader gets instead, and what the deck, the settings or the card must have for it.
    // `covers`: tours that need not come any more once this tip was seen (the favourites tell
    // of the tick of the lists).
    data class Tip(
        val anchor: String,
        val text: String,
        val reader: String? = null,
        val needs: List<String> = emptyList(),
        val covers: List<String> = emptyList(),
    )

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
                        list(s.optJSONArray("tips")) { p ->
                            Tip(p.getString("anchor"), p.getString("text"), p.str("reader"), strings(p.optJSONArray("needs")), strings(p.optJSONArray("covers")))
                        },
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

    // The tour of a screen just opened, if it comes now: `own`, the user opened it in the app,
    // not a route of the lock card; only after the card tour, and once.
    fun opened(s: State?, off: Boolean, id: String, own: Boolean): String? {
        if (s == null || off || !own || id !in SCREENS) return null
        if (CARD !in s.done || id in s.done) return null
        return id
    }

    // Whether the lock screen offer waits: the card tour has yet to come.
    fun holdsOffer(s: State?, off: Boolean) = s != null && !off && CARD !in s.done

    fun finished(s: State?, id: String, also: Set<String> = emptySet()) = s?.copy(done = s.done + id + also)

    // Settings → How to use → Show the tours again.
    fun again() = State(emptySet())

    // --- In the app ---

    var content = Content()
        private set

    fun init(ctx: android.content.Context) {
        content = parse(ctx.assets.open("tours.json").bufferedReader().use { it.readText() })
    }

    fun tour(id: String) = content.tours.firstOrNull { it.id == id }

    // A tour on screen: the depth of its screen in the stack (1, the card), its step, the turn of
    // the step when its targets are too far apart to be in view together, the targets the
    // earlier turns of the step showed, the screen of the turn when the layout splits it, and
    // whether the tip on how to see it again is up after a skip; the tours the steps seen cover.
    // Kept for the process, so a turned screen keeps it, turn and all; a process that died
    // starts the tour anew, as it was not done.
    data class Run(
        val id: String,
        val step: Int = 0,
        val part: Int = 0,
        val skipped: Boolean = false,
        val group: Int = 0,
        val depth: Int = 1,
        val seen: List<String> = emptyList(),
        val covers: Set<String> = emptySet(),
    )

    val running = mutableStateOf<Run?>(null)

    // What the card of the tour has and what the deck and the settings make of it, for the
    // needs of its tips.
    fun has(w: Word?, reader: Boolean): Set<String> = buildSet {
        val d = Decks.current
        if (Grammar.available()) add("reference")
        if (Repo.words.any { it.pos == "phrase" }) add("phrases")
        if (Prefs.useMarks) add("marks")
        if (Prefs.reviewKnown) add("review")
        if (reader) add("reader")
        if (d.target == "sr") add("sr")
        if (Prefs.accentMode == 0) add("fullAccents")
        if (Prefs.accentKey) add("accentKey")
        if (Decks.searchLetters.isNotEmpty() && Decks.searched.let { SearchCore.effectiveDir(Prefs.searchDir, Prefs.searchByMeaning, it.target, it.native) != it.native }) {
            add("letters")
        }
        if (Prefs.tours?.done?.contains(LIST) == true) add("listDone")
        if (Lemmas.otherDeck(d, Decks.all) != null) add("otherDeck")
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

    // `depth`: of the screen it runs over in the stack.
    fun start(id: String, depth: Int = 1) {
        armed = null
        missed -= id
        running.value = Run(id, depth = depth)
    }

    // The tours left without being done, as none of their targets came on screen: not started
    // again while the process lives, or a card tour still due would close and start at once,
    // forever. The help and "Show the tours again" bring them.
    private val missed = mutableSetOf<String>()

    fun isMissed(id: String) = id in missed

    // The user opened a screen in the app, at that depth of the stack: its tour starts if it is
    // due. The tour of an article of the reference only waits for a wide table (wideTable).
    fun open(id: String?, depth: Int) {
        armed = null
        if (id == null || running.value != null || id in missed) return
        if (opened(Prefs.tours, off, id, own = true) == null) return
        if (id == TOPIC) armed = depth else start(id, depth)
    }

    // The depth of the article of the reference opened, whose tour waits for a wide table.
    private var armed: Int? = null

    // A route of the lock card or Back changed the screen: the article waits no more.
    fun disarm() {
        armed = null
    }

    // A table of the article on screen is wider than the screen.
    fun wideTable() {
        val at = armed ?: return
        if (running.value == null) start(TOPIC, at)
    }

    // "Next": the next screen of the turn, the next turn of the step, or the next step. `parts`:
    // the screens of this turn; `more`: targets of the step are left for another turn; `shown`:
    // the targets this turn showed.
    fun next(parts: Int, steps: Int, more: Boolean = false, shown: List<String> = emptyList()) {
        val r = running.value ?: return
        running.value = when {
            r.part + 1 < parts -> r.copy(part = r.part + 1)
            more -> r.copy(group = r.group + 1, part = 0, seen = r.seen + shown)
            r.step + 1 < steps -> r.copy(step = r.step + 1, part = 0, group = 0, seen = emptyList())
            else -> return end()
        }
    }

    // A tip on screen marks the tours it covers, to be done with this one.
    fun cover(ids: List<String>) {
        val r = running.value ?: return
        if (!r.covers.containsAll(ids)) running.value = r.copy(covers = r.covers + ids)
    }

    // Done: the tour does not come again.
    fun end() {
        val r = running.value ?: return
        Prefs.tours = finished(Prefs.tours, r.id, r.covers)
        running.value = null
    }

    // Skipped: done as well, and the tip on how to see it again comes up.
    fun skip() {
        val r = running.value ?: return
        Prefs.tours = finished(Prefs.tours, r.id, r.covers)
        running.value = r.copy(skipped = true)
    }

    // The tip after a skip is closed; or a tour is left without being done: nothing of it is on
    // this screen, or a route of the lock card put another screen over it. It comes again.
    fun close() {
        running.value = null
    }

    // The tour is left without being done, as none of its targets came: it does not come again
    // by itself while the process lives.
    fun miss() {
        val r = running.value ?: return
        missed += r.id
        running.value = null
    }

    fun showAgain() {
        Prefs.tours = again()
        armed = null
        missed.clear()
        running.value = null
    }

    // The tests share the process: a tour one of them left missed would not come in the next.
    @VisibleForTesting
    fun resetForTest() {
        armed = null
        missed.clear()
        running.value = null
    }
}
