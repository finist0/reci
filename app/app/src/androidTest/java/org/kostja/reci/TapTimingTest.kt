package org.kostja.reci

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.LemmaCache
import org.kostja.reci.data.OtherDecks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.AppActivity
import org.kostja.reci.ui.WordCards
import org.kostja.reci.ui.plain

// How long the words of a card take to open cards: the first card's words after a start, and a
// tap on a Russian word until its card of ru-sr shows. The numbers go to the log, tagged
// ReciTiming, which the CI puts in the summary of the run; the test asserts only that each
// comes at all, within a minute, so that a slow emulator does not fail it. A measure to compare
// a change of the lookup with, on the same CI device:
// ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=
// org.kostja.reci.TapTimingTest
@RunWith(AndroidJUnit4::class)
class TapTimingTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var activity: ActivityScenario<AppActivity>? = null

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        // As after a start of the app: nothing of the lookups made, the Russian deck not held, the
        // indexes read anew beside the start (App.onCreate).
        LemmaCache.forget()
        OtherDecks.peekMs = -1
        LemmaCache.preload()
        compose.waitUntil(LIMIT) { OtherDecks.held("ru-sr") == null && !OtherDecks.loading("ru-sr") }
    }

    @After
    fun close() {
        activity?.close()
    }

    private fun log(what: String, ms: Long) {
        val line = "$what: $ms ms (${Build.MODEL}, API ${Build.VERSION.SDK_INT}, ${DictUpdate.describe()})"
        Log.i(TAG, line)
        InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply { putString("stream", "$TAG $line\n") })
    }

    private fun launch(key: String) {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        activity = ActivityScenario.launch(Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, "grammar:w:$key"))
    }

    private fun shows(shown: String) = SemanticsMatcher("shows «$shown»") { n ->
        n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == shown } == true
    }

    private fun textOf(shown: String): SemanticsNodeInteraction = compose.onNode(shows(shown), useUnmergedTree = true)

    private fun exists(shown: String) = compose.onAllNodes(shows(shown), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun links(shown: String) =
        runCatching { textOf(shown).fetchSemanticsNode().config.getOrElse(WordCards) { emptyList() } }.getOrDefault(emptyList())

    private fun shownPlain(word: String) = compose.onAllNodes(SemanticsMatcher("is «$word»") { n ->
        n.config.getOrNull(SemanticsProperties.Text)?.any { plain(it.text).lowercase() == word } == true
    }, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    // The first card's words after a start: from the launch to the card on screen, and to its
    // words opening cards (the lookup made for the whole deck).
    @Test
    fun theWordsOfTheFirstCardOpenCards() {
        val start = SystemClock.elapsedRealtime()
        launch("велики")
        // The cards may still be on their way at the launch.
        compose.waitUntil(LIMIT) { Repo.word("велики") != null }
        val w = Repo.word("велики")!!
        val example = Prefs.primary(Prefs.marked(w.examples[0].text.replace("[", "").replace("]", "")))
        compose.waitUntil(LIMIT) { exists(example) }
        val shown = SystemClock.elapsedRealtime() - start
        compose.waitUntil(LIMIT) { links(example).isNotEmpty() }
        val linked = SystemClock.elapsedRealtime() - start
        log("first card shown", shown)
        log("first card links", linked)
        LemmaCache.readMs["sr-ru"]?.let { log("index of sr-ru read", it) }
        assertTrue("the links came before the card: $linked < $shown", linked >= shown)
    }

    // A tap on a Russian word of the translation of an example: from the touch to its card of
    // ru-sr on screen, the Russian deck not held before.
    @Test
    fun aTapOnARussianWordOpensItsCard() {
        launch("захваљивати")
        compose.waitUntil(LIMIT) { Repo.word("захваљивати") != null }
        val tr = Prefs.native(Prefs.marked(Repo.word("захваљивати")!!.examples[0].tr))
        compose.waitUntil(LIMIT) { exists(tr) }
        val node = textOf(tr).performScrollTo()
        val i = Regex("(?<![\\p{L}\\p{M}])Благодарю(?![\\p{L}\\p{M}])").find(tr)!!.range.first
        val layout = ArrayList<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layout)
        val at = layout[0].getBoundingBox(i + 4).center
        val start = SystemClock.elapsedRealtime()
        node.performTouchInput { click(at) }
        compose.waitUntil(LIMIT) {
            compose.onAllNodesWithText("ru → sr", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() && shownPlain("благодарить")
        }
        log("Russian word tapped to its card", SystemClock.elapsedRealtime() - start)
        LemmaCache.readMs["ru-sr"]?.let { log("index of ru-sr read", it) }
        if (OtherDecks.peekMs >= 0) log("its card read alone", OtherDecks.peekMs)
        // The deck of the card, which its screen holds, comes in after it.
        compose.waitUntil(LIMIT) { OtherDecks.held("ru-sr") != null }
        log("Russian word tapped to its deck in", SystemClock.elapsedRealtime() - start)
    }

    private companion object {
        const val TAG = "ReciTiming"
        const val LIMIT = 60_000L
    }
}
