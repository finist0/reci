package org.kostja.reci

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Wiktionary
import org.kostja.reci.ui.ImportCoordinator
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Translations from Wiktionary over saved answers: ./gradlew testDebugUnitTest --tests '*WiktionaryTest'.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WiktionaryTest {
    private val fx = JSONObject(File("../../tests/school-lists-wiktionary.json").readText())

    private fun objects(a: JSONArray) = List(a.length()) { a.getJSONObject(it) }
    private fun strings(a: JSONArray) = List(a.length()) { a.getString(it) }
    private fun case(kind: String, title: String) = objects(fx.getJSONArray(kind)).first { it.getString("title") == title }
    private fun expected(c: JSONObject) = c.optJSONObject("expect")?.let {
        Wiktionary.Found(strings(it.getJSONArray("senses")), it.getString("example"), it.getString("exampleTr"))
    }
    private fun page(url: String) = URLDecoder.decode(url.substringAfter("&page="), "UTF-8")

    @Test
    fun theEnglishEditionGivesTheSensesOfTheLanguageLearnedNeverAFormOfAnotherWord() {
        for (c in objects(fx.getJSONArray("rest")))
            assertEquals(c.getString("title") + " " + c.getString("learned"), expected(c), Wiktionary.parseRest(c.getJSONObject("response"), c.getString("learned")))
    }

    @Test
    fun theRussianEditionGivesTheNumberedSensesOfTheLanguagesSection() {
        for (c in objects(fx.getJSONArray("wikitext")))
            assertEquals(c.getString("title") + " " + c.getString("learned"), expected(c), Wiktionary.parseWikitext(c.getJSONObject("response"), c.getString("learned")))
    }

    @Test
    fun aSerbianWordInCyrillicIsAskedInLatinLettersToo() {
        val cases = fx.getJSONArray("titles")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONArray(i)
            assertEquals(c.getString(0), strings(c.getJSONArray(2)), Wiktionary.titles(c.getString(0), c.getString(1)))
        }
    }

    @Test
    fun onlyTheEnglishAndRussianEditionsAreAskedForAnotherLanguageThanTheirOwn() {
        val cases = fx.getJSONArray("sources")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONArray(i)
            val host = if (c.isNull(2)) null else c.getString(2)
            assertEquals(c.getString(0) + "-" + c.getString(1), host, Wiktionary.source(c.getString(0), c.getString(1))?.host)
        }
    }

    @Test
    fun aWordMissingInOneScriptIsAskedInTheOther() {
        val asked = ArrayList<String>()
        val kuca = case("wikitext", "kuća")
        val missing = case("wikitext", "кућа").getJSONObject("response").toString()
        val found = Wiktionary.lookUp("кућа", "sr", "ru") { url ->
            asked += url
            200 to if (page(url) == "кућа") missing else kuca.getJSONObject("response").toString()
        }
        assertEquals(listOf("кућа", "kuća"), asked.map(::page))
        assertTrue(asked.all { URL(it).host == "ru.wiktionary.org" })
        assertEquals(expected(kuca)!!.copy(url = "https://ru.wiktionary.org/wiki/ku%C4%87a"), found)
    }

    @Test
    fun aTitleTheSiteLacksOrCannotHaveIsNoFailureABusySiteAndABrokenOneAre() {
        val cases = fx.getJSONArray("failures")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONArray(i)
            val outcome = c.getString(4)
            var asked = 0
            val lookUp = { Wiktionary.lookUp("кућа", c.getString(0), c.getString(1)) { asked++; c.getInt(2) to c.getJSONObject(3).toString() } }
            if (outcome == "none") assertNull(c.toString(), lookUp())
            else assertEquals(c.toString(), outcome, assertThrows(IOException::class.java) { lookUp() }.message)
            assertEquals("a failure stops the lookup, a missing title does not", if (outcome == "none") 2 else 1, asked)
        }
    }

    @Test
    fun theEnglishEditionIsAskedUnderBothSpellingsAndGivesTheAddressOfTheArticle() {
        val asked = ArrayList<String>()
        assertNull(Wiktionary.lookUp("кућа", "sr", "en") { asked += it; 404 to "" })
        assertEquals(listOf("https://en.wiktionary.org/api/rest_v1/page/definition/%D0%BA%D1%83%D1%9B%D0%B0",
            "https://en.wiktionary.org/api/rest_v1/page/definition/ku%C4%87a"), asked)
        assertEquals("network", assertThrows(IOException::class.java) { Wiktionary.lookUp("kuća", "sr", "en") { throw IOException("offline") } }.message)
        val kuca = case("rest", "kuća")
        assertEquals(expected(kuca)!!.copy(url = "https://en.wiktionary.org/wiki/ku%C4%87a"),
            Wiktionary.lookUp("kuća", "sr", "en") { 200 to kuca.getJSONObject("response").toString() })
    }

    @Test
    fun aRequestGivesItsBodyOnlyOnSuccessAndIsCutAtTheDeadlineOfItsWord() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        fun answering(status: Int) = ImportCoordinator(ctx) { uri ->
            object : HttpURLConnection(uri.toURL()) {
                override fun getResponseCode() = status
                override fun getInputStream() = if (status == 200) "{}".byteInputStream() else throw AssertionError("body of a failure read")
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
            }
        }
        val far = android.os.SystemClock.elapsedRealtime() + 15000
        assertEquals(200 to "{}", answering(200).wiktionary("https://ru.wiktionary.org/w/api.php", far))
        // The site is told the app and where to find it, nothing of the phone.
        val agents = ArrayList<String?>()
        ImportCoordinator(ctx) { uri ->
            object : HttpURLConnection(uri.toURL()) {
                override fun getResponseCode() = 404.also { agents += getRequestProperty("User-Agent") }
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
            }
        }.wiktionary("https://ru.wiktionary.org/w/api.php", far)
        assertEquals(listOf("Reci/${BuildConfig.VERSION_NAME} (https://finist0.github.io/reci/web/)"), agents)
        assertEquals(404 to "", answering(404).wiktionary("https://ru.wiktionary.org/w/api.php", far))

        val stalled = ImportCoordinator(ctx) { uri ->
            object : HttpURLConnection(uri.toURL()) {
                val cut = CountDownLatch(1)
                override fun getResponseCode(): Int {
                    if (!cut.await(10, TimeUnit.SECONDS)) throw AssertionError("not cut at the deadline")
                    throw IOException("disconnected")
                }
                override fun connect() {}
                override fun disconnect() = cut.countDown()
                override fun usingProxy() = false
            }
        }
        assertThrows(IOException::class.java) { stalled.wiktionary("https://ru.wiktionary.org/w/api.php", android.os.SystemClock.elapsedRealtime() + 100) }
    }
}
