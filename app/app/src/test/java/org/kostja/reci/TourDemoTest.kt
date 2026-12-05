package org.kostja.reci

import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.LemmaCache
import org.kostja.reci.data.Lemmas
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Tours
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The card the card tour is shown on, in each deck: it has all the tips of the tour speak of,
// so that no tip of a step is left out on it:
// ./gradlew testDebugUnitTest --tests org.kostja.reci.TourDemoTest
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [35])
class TourDemoTest(private val id: String) {
    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun decks(): List<Array<Any>> =
            Regex("\"id\":\\s*\"([^\"]*)\"").findAll(File("src/main/assets/decks.json").readText()).map { arrayOf<Any>(it.groupValues[1]) }.toList()
    }

    private fun waitIo() {
        val done = CountDownLatch(1)
        Repo.afterLoad { done.countDown() }
        assertTrue("dictionary did not load", done.await(120, TimeUnit.SECONDS))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Before
    fun deck() {
        DictUpdate.get = { null }
        Repo.switchDeck(id)
        waitIo()
        Grammar.preload()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun back() {
        Repo.switchDeck("sr-ru")
        waitIo()
    }

    @Test
    fun theDemoCardHasWhatTheTourSpeaksOf() {
        Tours.init(org.robolectric.RuntimeEnvironment.getApplication())
        val w = Tours.demoWord()
        assertNotNull("$id: no demo card", w)
        w!!
        assertTrue("$id: an article", !Repo.isArticle(w))
        val d = Decks.current
        val has = Tours.has(w, reader = false)
        if (Repo.words.any { it.pos == "compare" }) assertTrue("$id: no comparison", "compare" in has)
        if (Grammar.available()) assertTrue("$id: no topic", "topic" in has)
        if (d.target == "sr") assertTrue("$id: no stress marks", w.acc.isNotEmpty())
        val texts = w.examples.map { it.text }
        val asked = texts.flatMap { t -> Lemmas.pieces(t, true, d.target, d.native).filter { it.learned && !it.head }.map { it.text } }.toSet()
        val links = LemmaCache.resolve(Repo.words, d.target, asked, w.key)
        val word = Tours.wordToOpen(texts, d.target, d.native, links)
        assertNotNull("$id: no word of an example opens one other card", word)
        val keys = links.getValue(Lemmas.lookupKey(word!!.second, d.target))
        assertEquals(1, keys.size)
        assertTrue("$id: the word opens the demo card itself", keys[0] != w.key)
    }
}
