package org.kostja.reci

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.ExampleNotes
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Word
import org.kostja.reci.lock.LockActivity
import org.kostja.reci.ui.AppActivity
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The "?" at an example that has a note: the note opens in its place on the card, a note that did
// not come says so and is asked for again, an answer that comes late shows on no other card, and
// the lock card has no "?". The counterpart of web/tests/ui/example-notes.test.mjs and
// ExampleNoteUITests.swift; the loader itself is ExampleNotesTest's.
@RunWith(AndroidJUnit4::class)
class ExampleNoteUiTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val instr = InstrumentationRegistry.getInstrumentation()
    private val ctx = instr.targetContext
    private var activity: ActivityScenario<*>? = null
    private val site = ConcurrentHashMap<String, ByteArray>()

    // What the loader keeps, on disk and in the process, for no other test to find.
    private fun forget() {
        instr.waitForIdleSync()
        ExampleNotes.settle { instr.waitForIdleSync() }
        ctx.getSharedPreferences("notes", Context.MODE_PRIVATE).edit().clear().commit()
        File(ctx.filesDir, "notes").deleteRecursively()
    }

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        forget()
        DictUpdate.get = { url -> site[url.substringAfterLast('/')] }
    }

    @After
    fun close() {
        activity?.close()
        DictUpdate.get = { null }
        forget()
    }

    // The site with a note on each of the first [count] examples of the card.
    private fun publish(w: Word, text: String, count: Int = 1) {
        val s = ExampleNotes.shard(w.key)
        val examples = w.examples.take(count)
        val notes = JSONArray(examples.map { JSONObject().put("sr", it.text).put("note", text) })
        val shard = JSONObject().put("format", 1).put("notes", JSONObject().put(w.key, notes)).toString().toByteArray()
        site["$s.json"] = shard
        site["index.json"] = JSONObject().put("format", 1).put("shards", JSONObject().put(s, DictUpdate.sha(shard)))
            .put("ids", JSONArray(examples.map { ExampleNotes.id(w.key, it.text) })).toString().toByteArray()
    }

    private fun shardOf(w: Word) = ExampleNotes.shard(w.key) + ".json"

    private fun word(key: String) = Repo.word(key)!!

    private fun shown(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    private fun open(key: String) {
        activity = ActivityScenario.launch<AppActivity>(Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, "grammar:w:$key"))
        compose.waitUntil(20_000) { shown(ASK) > 0 }
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun awaitText(text: String) = compose.waitUntil(20_000) {
        compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun aTapOpensTheNoteAtItsExampleAndASecondOneClosesIt() {
        publish(word("велики"), "«{Кућа}» женского рода.")
        open("велики")
        compose.onAllNodesWithTag(ASK).assertCountEquals(1)
        compose.onAllNodesWithTag(NOTE).assertCountEquals(0)
        compose.onNodeWithTag(ASK).assertContentDescriptionEquals("Пояснение к примеру")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand))
        tap(ASK)
        // The braces of the note mark its Serbian words and are not shown.
        awaitText("«Кућа» женского рода.")
        compose.onNodeWithTag(ASK).assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Collapse))
        // Under its example, above the next one.
        val note = compose.onNodeWithTag(NOTE).fetchSemanticsNode().boundsInRoot
        val speakers = compose.onAllNodesWithTag("example-speaker").fetchSemanticsNodes().map { it.boundsInRoot.top }
        assertTrue("the note at $note, the examples at $speakers", note.top > speakers[0] && note.bottom < speakers[1])
        tap(ASK)
        compose.onAllNodesWithTag(NOTE).assertCountEquals(0)
    }

    @Test
    fun aNoteIsInTheScriptOfTheCards() {
        instr.runOnMainSync { Prefs.latinFirst = true }
        publish(word("велики"), "«{Кућа}» женского рода.")
        open("велики")
        tap(ASK)
        awaitText("«Kuća» женского рода.")
    }

    @Test
    fun aNoteThatDidNotComeSaysSoAndTheRetryBringsIt() {
        val w = word("велики")
        publish(w, "Пояснение.")
        val shard = site.remove(shardOf(w))!!
        open("велики")
        tap(ASK)
        awaitText("Не удалось загрузить пояснение")
        site[shardOf(w)] = shard
        tap("example-note-retry")
        awaitText("Пояснение.")
        compose.onAllNodesWithTag("example-note-retry").assertCountEquals(0)
    }

    // As a rotation does.
    @Test
    fun anOpenNoteStaysOpenOnAScreenMadeAnew() {
        publish(word("велики"), "Пояснение.")
        open("велики")
        tap(ASK)
        awaitText("Пояснение.")
        activity!!.recreate()
        awaitText("Пояснение.")
        tap(ASK)
        compose.onAllNodesWithTag(NOTE).assertCountEquals(0)
        activity!!.recreate()
        compose.waitUntil(20_000) { shown(ASK) > 0 }
        compose.onAllNodesWithTag(NOTE).assertCountEquals(0)
    }

    @Test
    fun notesPublishedAnewWhileTheCardIsOpenAreReadAtTheTap() {
        val w = word("велики")
        publish(w, "Пояснение.")
        open("велики")
        publish(w, "Другое пояснение.")
        tap(ASK)
        awaitText("Другое пояснение.")
    }

    @Test
    fun theQuestionMarkOfANoteGoneFromTheSiteGoesAtTheTap() {
        val w = word("велики")
        publish(w, "Пояснение.")
        open("велики")
        publish(w, "Пояснение.", count = 0)
        tap(ASK)
        compose.waitUntil(20_000) { shown(ASK) == 0 }
        compose.onAllNodesWithTag(NOTE).assertCountEquals(0)
    }

    @Test
    fun anAnswerThatComesAfterItsCardHasGoneShowsOnNoOtherOne() {
        val w = word("велики")
        publish(w, "Пояснение.")
        val go = CountDownLatch(1)
        val get = DictUpdate.get
        DictUpdate.get = { url ->
            if (url.endsWith("/" + shardOf(w))) go.await(60, TimeUnit.SECONDS)
            get(url)
        }
        try {
            open("велики")
            tap(ASK)
            awaitText("…")
            instr.runOnMainSync {
                ctx.startActivity(Intent(ctx, AppActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(AppActivity.EXTRA_ROUTE, "grammar:w:кућа"))
            }
            val other = Prefs.headword(word("кућа"))
            // While the screen takes the new route it may be no screen of the app for a moment.
            fun count(what: SemanticsMatcher) = compose.onAllNodes(what).fetchSemanticsNodes(atLeastOneRootRequired = false).size
            compose.waitUntil(20_000) { count(hasText(other)) > 0 && count(hasTestTag(ASK)) == 0 }
        } finally {
            go.countDown()
        }
        ExampleNotes.settle { instr.waitForIdleSync() }
        compose.waitForIdle()
        compose.onAllNodesWithTag(NOTE).assertCountEquals(0)
        compose.onAllNodes(hasText("Пояснение."), useUnmergedTree = true).assertCountEquals(0)
    }

    // Every example has a note, whichever card the lock screen shows, and the app has read which.
    @Test
    fun theLockCardHasNoQuestionMark() {
        compose.waitUntil(60_000) { Repo.isLoaded }
        val ids = Repo.words.flatMap { w -> w.examples.map { ExampleNotes.id(w.key, it.text) } }
        site["index.json"] = JSONObject().put("format", 1).put("shards", JSONObject()).put("ids", JSONArray(ids)).toString().toByteArray()
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.waitUntil(20_000) { shown(ASK) > 0 }
        activity!!.close()
        activity = ActivityScenario.launch<LockActivity>(Intent(ctx, LockActivity::class.java))
        compose.waitUntil(20_000) { shown("example-speaker") > 0 }
        compose.waitForIdle()
        compose.onAllNodesWithTag(ASK).assertCountEquals(0)
    }

    private companion object {
        const val ASK = "example-note-button"
        const val NOTE = "example-note"
    }
}
