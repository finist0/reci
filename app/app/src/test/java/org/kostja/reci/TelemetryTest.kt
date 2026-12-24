package org.kostja.reci

import android.content.Context
import android.os.Looper
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Env
import org.kostja.reci.data.Picture
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Telemetry
import org.kostja.reci.ui.WinterTheme
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild
import org.robolectric.shadows.ShadowSettings
import java.io.File
import java.util.Calendar

// The daily statistics and the message queue of Telemetry, with the server faked. The fields are
// checked against tests/telemetry.json, the list web/tests/telemetry.test.mjs checks too.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelemetryTest {
    private val app = RuntimeEnvironment.getApplication()
    private val fields = JSONObject(File("../../tests/telemetry.json").readText())
    private val posts = mutableListOf<Pair<String, JSONObject>>()
    private var reply: (String) -> Int = { 204 }
    private var clock = Calendar.getInstance().apply { set(2026, 10, 2, 12, 0, 0) }.timeInMillis

    @Before
    fun fresh() {
        app.getSharedPreferences("telemetry", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("telemetry_picture", Context.MODE_PRIVATE).edit().clear().commit()
        Telemetry.init(app)
        Telemetry.markNoticeShown()
        Telemetry.post = { url, body ->
            synchronized(posts) { posts.add(url to JSONObject(body)) }
            reply(url)
        }
        Telemetry.now = { clock }
    }

    @Test fun restoredPrivateLabelsAreAbsentFromDiagnostics() {
        Prefs.uiLang = "private-sentinel"
        Prefs.categories = setOf("L3","T:private-sentinel")
        assertFalse(Env.of(app).toString().contains("private-sentinel"))
        val ping = Telemetry.ping("2026-11-02",0)
        assertFalse(ping.toString().contains("private-sentinel"))
        assertEquals("[\"L3\"]",ping.getJSONArray("cats").toString())
    }

    // A list from tests/telemetry.json, e.g. names("ping", "required").
    private fun names(vararg path: String): List<String> {
        var o: Any = fields
        for (k in path) o = (o as JSONObject).get(k)
        val a = o as org.json.JSONArray
        return (0 until a.length()).map { a.getString(it) }
    }

    // Runs the background work and the results it posts back to the main thread.
    private fun <T> await(start: ((T) -> Unit) -> Unit): T {
        var result: T? = null
        var got = false
        start { result = it; got = true }
        for (i in 0 until 500) {
            shadowOf(Looper.getMainLooper()).idle()
            @Suppress("UNCHECKED_CAST")
            if (got) return result as T
            Thread.sleep(10)
        }
        error("no answer from the background")
    }

    private fun ping(learned: Int = 0): Boolean = await { done -> Telemetry.sendPing({ learned }, done) }

    private fun pingSkipped() {
        val before = posts.size
        Telemetry.sendPing({ 0 })
        for (i in 0 until 20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        assertEquals(before, posts.size)
    }

    private fun feedback(kind: String, text: String, card: JSONObject? = null, mail: String = "", env: JSONObject? = null,
                         image: JSONObject? = null): Boolean =
        await { done -> Telemetry.sendFeedback(kind, text, card, mail, env, image, done) }

    private fun flush(): Int = await { done -> Telemetry.flush(done) }

    private fun forget(): Boolean = await { done -> Telemetry.forget(done) }

    // A flush and a ping whose answers the main thread never ran, as when a Robolectric test
    // ends with them on their way: the app started again sends both as usual, not holding them
    // up behind the lost ones.
    @Test
    fun aSendCutShortHoldsNothingUpAfterTheAppStartsAgain() {
        reply = { -1 }
        feedback("app", "ждёт сети")
        Telemetry.flush()
        Telemetry.sendPing({ 0 })
        // The network thread answers, but the answers never run on the main thread.
        val io = Telemetry::class.java.getDeclaredField("io").apply { isAccessible = true }.get(Telemetry) as java.util.concurrent.ExecutorService
        io.submit {}.get()
        (Telemetry::class.java.getDeclaredField("main").apply { isAccessible = true }.get(Telemetry) as android.os.Handler).removeCallbacksAndMessages(null)
        Telemetry.init(app)
        reply = { 204 }
        // Past the hour a failed ping waits before the next try.
        clock += 2 * 60 * 60 * 1000L
        assertEquals(0, flush())
        assertTrue(ping())
    }

    @Test
    fun aDeadDeckOfTheCatalogueGoesWithTheNextPingOnceForEachFile() {
        val file = "https://raw.githubusercontent.com/ana/deck/1/a.apkg"
        assertTrue(Telemetry.deadDeck("sr-en-words", "404", file))
        assertFalse(Telemetry.deadDeck("sr-en-words", "404", file))
        assertTrue(ping())
        val p = posts.last().second
        assertEquals("{\"sr-en-words:404\":1}", p.getJSONObject("deaddecks").toString())
        assertTrue(p.keys().asSequence().all { it in names("ping", "required") + names("ping", "optional") })
        clock += 24 * 60 * 60 * 1000L
        assertTrue(ping())
        assertFalse(posts.last().second.has("deaddecks"))
        assertTrue("a mended link that died too", Telemetry.deadDeck("sr-en-words", "404", file.replace("/1/", "/2/")))
    }

    @Test
    fun aDeadDeckIsNotToldOfWithStatisticsOffNorBeyondWhatTheServerCounts() {
        Telemetry.enabled = false
        assertFalse(Telemetry.deadDeck("sr-en-words", "404", "a"))
        Telemetry.enabled = true
        for (i in 0 until 20) assertTrue(Telemetry.deadDeck("deck-$i", "sum", "file-$i"))
        assertFalse(Telemetry.deadDeck("deck-20", "sum", "file-20"))
        assertEquals(20, Telemetry.counts().getJSONObject("deaddecks").length())
        assertTrue(ping())
        assertTrue("left out then, told of another time", Telemetry.deadDeck("deck-20", "sum", "file-20"))
    }

    @Test
    fun forgetSendsBothIdsThenStartsAfreshWithNewOnes() {
        reply = { -1 }
        feedback("app", "ещё не ушло", mail = "me@example.org")
        val (id, feedbackId) = Telemetry.id to Telemetry.feedbackId
        reply = { 204 }
        assertTrue(forget())
        val (url, body) = posts.last()
        assertTrue(url.endsWith("/forget"))
        assertEquals(names("forget", "required").sorted(), body.keys().asSequence().toList().sorted())
        assertEquals(id, body.getString("id"))
        assertEquals(feedbackId, body.getString("feedbackId"))
        assertNotEquals(id, Telemetry.id)
        assertNotEquals(feedbackId, Telemetry.feedbackId)
        assertNotEquals(Telemetry.id, Telemetry.feedbackId)
        assertEquals(0, Telemetry.waiting)
        assertEquals("", Telemetry.email)
    }

    @Test
    fun aFailedForgetKeepsTheIdsAndTheWaitingMessages() {
        reply = { -1 }
        feedback("app", "ещё не ушло")
        val (id, feedbackId) = Telemetry.id to Telemetry.feedbackId
        assertFalse(forget())
        reply = { 503 }
        assertFalse(forget())
        assertEquals(id, Telemetry.id)
        assertEquals(feedbackId, Telemetry.feedbackId)
        assertEquals(1, Telemetry.waiting)
    }

    @Test
    fun aNewInstallHasTwoDifferentIdsAndStatisticsOn() {
        assertTrue(Regex("[0-9a-f-]{36}").matches(Telemetry.id))
        assertNotEquals(Telemetry.id, Telemetry.feedbackId)
        assertTrue(Telemetry.enabled)
    }

    @Test
    fun thePingCarriesOnlyTheFieldsTheServerAccepts() {
        Telemetry.count("cards")
        Telemetry.count("answers", "know")
        Telemetry.count("opened", "search")
        Prefs.lockEnabled = true
        assertTrue(ping(7))
        val (url, p) = posts.single()
        assertTrue(url.endsWith("/ping"))
        val allowed = names("ping", "required") + names("ping", "optional")
        assertEquals(emptyList<String>(), p.keys().asSequence().filter { it !in allowed }.toList())
        for (k in names("ping", "required")) assertTrue(k, p.getString(k).isNotEmpty())
        val answers = names("answers")
        assertTrue(p.getJSONObject("answers").keys().asSequence().all { it in answers })
        assertEquals("2026-11-02", p.getString("day"))
        assertEquals("android", p.getString("platform"))
        assertEquals("overlay", p.getString("lock"))
        assertEquals("sr-ru", p.getString("deck"))
        assertEquals("ru", p.getString("ui"))
        assertTrue(p.getString("lock") in names("lock"))
        assertEquals(listOf(1, 1, 1, 7), listOf(p.getInt("cards"), p.getJSONObject("answers").getInt("know"),
            p.getJSONObject("opened").getInt("search"), p.getInt("learned")))
        assertFalse(p.has("lockans"))
        assertFalse(p.getBoolean("overlay"))
    }

    @Test
    fun lockScreenAnswersGoApartFromTheAnswersInTheApp() {
        ShadowSettings.setCanDrawOverlays(true)
        Telemetry.count("answers", "know")
        Telemetry.count("lockans", "know")
        Telemetry.count("lockans", "know")
        Telemetry.count("lockans", "long")
        assertTrue(ping())
        val p = posts.single().second
        assertEquals("""{"know":1}""", p.getJSONObject("answers").toString())
        assertEquals("""{"know":2,"long":1}""", p.getJSONObject("lockans").toString())
        assertTrue(p.getJSONObject("lockans").keys().asSequence().all { it in names("answers") })
        assertTrue(p.getBoolean("overlay"))
        assertEquals(0, Telemetry.counts().length())
    }

    @Test
    fun onePingADayAndTheSumsStartAgainAfterIt() {
        Telemetry.count("cards")
        assertTrue(ping())
        assertEquals(0, Telemetry.counts().length())
        Telemetry.count("cards")
        clock += 2 * HOUR
        pingSkipped()
        clock += 24 * HOUR
        assertTrue(ping())
        assertEquals("2026-11-03", posts[1].second.getString("day"))
        assertEquals(1, posts[1].second.getInt("cards"))
    }

    @Test
    fun noPingFromAFirebaseTestLabPhone() {
        android.provider.Settings.System.putString(app.contentResolver, "firebase.test.lab", "true")
        try {
            Telemetry.init(app)
            pingSkipped()
        } finally {
            android.provider.Settings.System.putString(app.contentResolver, "firebase.test.lab", null)
            Telemetry.init(app)
        }
        assertTrue(ping())
    }

    @Test
    fun nothingIsSentOrCollectedWhileStatisticsAreOff() {
        Telemetry.enabled = false
        Telemetry.count("cards")
        pingSkipped()
        Telemetry.enabled = true
        assertTrue(ping())
        assertFalse(posts.single().second.has("cards"))
    }

    @Test
    fun nothingIsSentBeforeTheNoticeWasShown() {
        app.getSharedPreferences("telemetry", Context.MODE_PRIVATE).edit().remove("notice_shown").commit()
        pingSkipped()
        Telemetry.markNoticeShown()
        assertTrue(ping())
    }

    @Test
    fun aFailedPingKeepsTheSumsAndWaitsAnHour() {
        reply = { -1 }
        Telemetry.count("cards")
        assertFalse(ping())
        assertEquals(1, Telemetry.counts().getInt("cards"))
        reply = { 204 }
        clock += HOUR / 2
        pingSkipped()
        clock += HOUR / 2
        assertTrue(ping())
        assertEquals(1, posts[1].second.getInt("cards"))
    }

    @Test
    fun aRejectedPingIsNotSentAgainThatDay() {
        reply = { 400 }
        Telemetry.count("cards")
        assertFalse(ping())
        assertEquals("2026-11-02", Telemetry.sentDay)
        assertEquals(0, Telemetry.counts().length())
        assertEquals(null, Telemetry.last)
    }

    @Test
    fun theLastPacketIsKeptForTheSettings() {
        assertTrue(ping())
        assertEquals(Telemetry.id, Telemetry.last!!.getString("id"))
    }

    @Test
    fun aMessageGoesOutWithItsOwnIdAndOnlyTheAcceptedFields() {
        val card = JSONObject().put("key", "бити").put("word", "бити").put("problem", "stress").put("latin", false).put("stress", 1)
        assertTrue(feedback("card", "", card, "me@example.org"))
        val (url, m) = posts.single()
        assertTrue(url.endsWith("/feedback"))
        val allowed = names("feedback", "required") + names("feedback", "optional")
        assertEquals(emptyList<String>(), m.keys().asSequence().filter { it !in allowed }.toList())
        val cardFields = names("feedback", "card")
        assertTrue(m.getJSONObject("card").keys().asSequence().all { it in cardFields })
        assertEquals(Telemetry.feedbackId, m.getString("id"))
        assertNotEquals(Telemetry.id, m.getString("id"))
        assertFalse(m.has("text"))
        assertEquals("me@example.org", Telemetry.email)
        assertEquals(0, Telemetry.waiting)
    }

    @Test
    fun aMessageCarriesItsPictureAsTheServerTakesIt() {
        val jpeg = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe0.toByte(), 1, 2, 3)
        assertTrue(feedback("app", "смотрите на снимок", image = Picture.json(jpeg)))
        val image = posts.single().second.getJSONObject("image")
        val spec = fields.getJSONObject("feedback").getJSONObject("image")
        assertEquals(listOf("data", "type"), image.keys().asSequence().toList().sorted())
        val types = spec.getJSONArray("types")
        assertTrue((0 until types.length()).any { types.getString(it) == image.getString("type") })
        assertEquals(jpeg.toList(), java.util.Base64.getDecoder().decode(image.getString("data")).toList())
    }

    private fun picture(vararg b: Int) = Picture.json(ByteArray(b.size) { b[it].toByte() })
    private val storedQueue get() = app.getSharedPreferences("telemetry", Context.MODE_PRIVATE).getString("queue", "")!!

    @Test
    fun aWaitingPictureIsKeptApartFromTheCountersAndGoesOutLater() {
        reply = { -1 }
        val image = picture(0xff, 0xd8, 0xff, 1)
        assertFalse(feedback("app", "без сети", image = image))
        assertFalse("the picture is not in the queue", storedQueue.contains(image.getString("data")))
        reply = { 204 }
        assertEquals(0, flush())
        val m = posts.last().second
        assertEquals(image.toString(), m.getJSONObject("image").toString())
        assertFalse("the local name of the picture does not leave", m.has("picture"))
    }

    @Test
    fun oneWaitingPictureAtMostTheOlderMessageGoesWithoutIt() {
        reply = { -1 }
        feedback("app", "первое", image = picture(0xff, 0xd8, 0xff, 1))
        feedback("app", "второе", image = picture(0xff, 0xd8, 0xff, 2))
        posts.clear()
        reply = { 204 }
        assertEquals(0, flush())
        val sent = posts.filter { it.first.endsWith("/feedback") }.map { it.second }
        assertEquals(listOf("первое", "второе"), sent.map { it.getString("text") })
        assertFalse(sent[0].has("image"))
        assertTrue(sent[1].has("image"))
    }

    private fun sentTexts() = posts.filter { it.first.endsWith("/feedback") }.map { it.second.getString("text") to it.second.has("image") }

    @Test
    fun aPictureThatDoesNotGetThroughHoldsNoMessageUpAndGoesAloneAtLast() {
        // The server answers in time to a message without a picture only.
        reply = { if (it.endsWith("/feedback") && posts.last().second.has("image")) Telemetry.TIMED_OUT else 204 }
        assertFalse(feedback("app", "с картинкой", image = picture(0xff, 0xd8, 0xff, 1)))
        assertFalse(feedback("app", "без картинки"))
        assertEquals(listOf("с картинкой" to true, "с картинкой" to true, "без картинки" to false), sentTexts())
        assertEquals(1, Telemetry.waiting)
        reply = { if (it.endsWith("/feedback") && posts.last().second.has("image")) 503 else 204 }
        posts.clear()
        assertEquals(0, flush())
        assertEquals(listOf("с картинкой" to true, "с картинкой" to false), sentTexts())
    }

    @Test
    fun aMessageWrittenWhileAnotherUploadsGoesOutInTheSameRun() {
        val uploading = java.util.concurrent.CountDownLatch(1)
        val gate = java.util.concurrent.CountDownLatch(1)
        reply = {
            if (posts.size == 1) {
                uploading.countDown()
                gate.await()
            }
            204
        }
        Telemetry.sendFeedback("app", "первое", null, "", null, picture(0xff, 0xd8, 0xff, 1))
        for (i in 0 until 500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (uploading.count == 0L) break
            Thread.sleep(10)
        }
        assertEquals(0L, uploading.count)
        var second: Boolean? = null
        Telemetry.sendFeedback("app", "второе", null, "", null, null) { second = it }
        gate.countDown()
        for (i in 0 until 500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (second != null) break
            Thread.sleep(10)
        }
        assertEquals(true, second)
        assertEquals(listOf("первое" to true, "второе" to false), sentTexts())
    }

    @Test
    fun theServersLimitOnMessagesCostsAPictureNoTry() {
        reply = { 429 }
        feedback("app", "с картинкой", image = picture(0xff, 0xd8, 0xff, 1))
        repeat(5) { assertEquals(1, flush()) }
        reply = { 204 }
        posts.clear()
        assertEquals(0, flush())
        assertEquals(listOf("с картинкой" to true), sentTexts())
    }

    @Test
    fun aPictureWaitsOutAnyTimeWithoutNetwork() {
        reply = { -1 }
        feedback("app", "с картинкой", image = picture(0xff, 0xd8, 0xff, 1))
        repeat(5) { assertEquals(1, flush()) }
        reply = { 204 }
        posts.clear()
        assertEquals(0, flush())
        assertEquals(listOf("с картинкой" to true), sentTexts())
    }

    @Test
    fun aServerFromBeforePicturesGetsTheTextAlone() {
        var tries = 0
        reply = { if (it.endsWith("/feedback") && tries++ == 0) 413 else 204 }
        assertTrue(feedback("card", "не тот перевод", JSONObject().put("key", "бити").put("word", "бити").put("problem", "translation"),
                            image = picture(0xff, 0xd8, 0xff, 1)))
        val sent = posts.filter { it.first.endsWith("/feedback") }.map { it.second }
        assertEquals(2, sent.size)
        assertTrue(sent[0].has("image"))
        assertFalse(sent[1].has("image"))
        assertEquals("не тот перевод", sent[1].getString("text"))
    }

    @Test
    fun thePictureLimitOfTheAppIsWithinTheServers() {
        val spec = fields.getJSONObject("feedback").getJSONObject("image")
        assertTrue(Picture.MAX_BYTES <= spec.getInt("maxBytes"))
    }

    @Test
    fun aPictureIsScaledToItsLongerSideKeepingItsShape() {
        assertEquals(1080 to 1600, Picture.fit(1440, 2133))
        assertEquals(1600 to 900, Picture.fit(3200, 1800))
        assertEquals(800 to 600, Picture.fit(800, 600))
        assertEquals(1600 to 1, Picture.fit(40000, 10))
    }

    // The statistics count each winter theme of tests/winter-themes.json as statBase plus its place.
    @Test
    fun eachWinterThemeIsCountedOnItsOwn() {
        val winter = JSONObject(File("../../tests/winter-themes.json").readText())
        val modes = winter.getJSONArray("modes")
        assertEquals(winter.getInt("statBase"), WinterTheme.STAT_BASE)
        for (i in 0 until modes.length()) {
            Prefs.pickTheme(modes.getString(i), winter.getInt("fallback"))
            assertEquals(modes.getString(i), winter.getInt("statBase") + i, Telemetry.ping("2026-12-16", 0).getInt("theme"))
            assertEquals(modes.getString(i), (winter.getInt("statBase") + i).toString(), Env.of(app).get("theme").toString())
        }
        for (palette in listOf(0, 5, 7)) {
            Prefs.pickTheme("palette", palette)
            assertEquals(palette, Telemetry.ping("2026-12-16", 0).getInt("theme"))
        }
        Prefs.pickTheme("auto", 2)
        assertEquals(2, Telemetry.ping("2026-12-16", 0).getInt("theme"))
        Prefs.pickTheme("winter-future", winter.getInt("fallback"))
        assertEquals(winter.getInt("fallback"), Telemetry.ping("2026-12-16", 0).getInt("theme"))
    }

    @Test
    fun aMessageTellsWhereTheAppRunsWithinTheServerLimits() {
        Prefs.latinFirst = true
        assertTrue(feedback("app", "Карточка не помещается", env = Env.of(app)))
        val env = posts.single().second.getJSONObject("env")
        val rules = fields.getJSONObject("feedback").getJSONObject("env")
        val name = Regex(rules.getString("name"))
        assertTrue(env.length() <= rules.getInt("maxEntries"))
        for (k in env.keys()) {
            assertTrue(k, name.matches(k))
            when (val v = env.get(k)) {
                is Boolean, is Number -> {}
                is String -> assertTrue(k, v.length <= rules.getInt("maxString") && v.none { it < ' ' })
                else -> error("$k is $v")
            }
        }
        for (k in listOf("device", "screen", "font", "theme", "mode", "dict", "lock", "overlay")) assertTrue(k, env.has(k))
        assertEquals(true, env.getBoolean("latin"))
        assertEquals("ru", env.getString("ui"))
        assertEquals("built-in", env.getString("dict"))
    }

    @Test
    fun aCrashReportGoesOutWithoutTheRememberedEmail() {
        Telemetry.email = "me@example.org"
        assertTrue(feedback("crash", "java.lang.IllegalStateException: boom", env = Env.of(app)))
        val m = posts.single().second
        assertEquals("crash", m.getString("kind"))
        assertFalse(m.has("email"))
        assertEquals("me@example.org", Telemetry.email)
        assertTrue(m.getString("kind") in names("feedback", "kinds"))
    }

    @Test
    fun withoutNetworkAMessageWaitsAndGoesOutLater() {
        reply = { -1 }
        assertFalse(feedback("app", "Привет"))
        assertEquals(1, Telemetry.waiting)
        reply = { 204 }
        assertEquals(0, flush())
        assertEquals(2, posts.size)
    }

    @Test
    fun aMessageOverTheLimitWaitsARejectedOneIsDropped() {
        reply = { 429 }
        feedback("app", "один")
        assertEquals(1, Telemetry.waiting)
        reply = { 400 }
        assertEquals(0, flush())
    }

    @Test
    fun messagesGoOutInOrder() {
        reply = { -1 }
        feedback("app", "первое")
        feedback("app", "второе")
        posts.clear()
        reply = { 204 }
        flush()
        assertEquals(listOf("первое", "второе"), posts.map { it.second.getString("text") })
    }

    @Test
    fun messagesAreSentWithStatisticsOff() {
        Telemetry.enabled = false
        assertTrue(feedback("app", "Привет"))
    }

    @Test
    fun theEmailCheckMatchesTheServer() {
        for (ok in listOf("a@b.cd", "me.name+tag@mail.example.org")) assertTrue(ok, Telemetry.isEmail(ok))
        for (bad in listOf("", "a@b", "a b@c.de", "a\u00a0b@c.de", "@c.de", "a@.de", "<a>@c.de")) assertFalse(bad, Telemetry.isEmail(bad))
    }

    @Test
    fun controlCharactersAreDroppedFromAMessage() {
        feedback("app", "a\u000cb\nc\u0000")
        assertEquals("ab\nc", posts.single().second.getString("text"))
    }

    @Test
    fun anImportedCardLosesTheControlCharactersOfItsDeck() {
        val imported = JSONObject().put("deck", "D\u0007eck").put("raw", "Front: x\u001f")
        feedback("card", "", JSONObject().put("key", "t:\u0001x").put("word", "x\u000by").put("problem", "parse").put("imported", imported))
        assertEquals("""{"key":"t:x","word":"xy","problem":"parse","imported":{"deck":"Deck","raw":"Front: x"}}""",
            posts.single().second.getJSONObject("card").toString())
    }

    @Test
    fun countsMadeWhileAPingIsOnItsWayAreKept() {
        Telemetry.count("cards")
        reply = {
            Telemetry.count("cards")
            Telemetry.count("answers", "know")
            204
        }
        assertTrue(ping())
        assertEquals(1, posts.single().second.getInt("cards"))
        assertEquals(1, Telemetry.counts().getInt("cards"))
        assertEquals(1, Telemetry.counts().getJSONObject("answers").getInt("know"))
    }

    @Test
    fun anOddSystemVersionDoesNotGetThePingRefused() {
        ShadowBuild.setVersionRelease("12, beta*")
        assertTrue(ping())
        assertEquals("Android 12 beta", posts.single().second.getString("os"))
    }

    @Test
    fun theProgressFileCarriesNoStatisticsIds() {
        val file = Backup.export()
        assertFalse(file.contains(Telemetry.id))
        assertFalse(file.contains(Telemetry.feedbackId))
    }

    companion object {
        const val HOUR = 60 * 60 * 1000L
    }
}
