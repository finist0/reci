package org.kostja.reci

import android.content.Context
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Decks
import org.kostja.reci.data.DictUpdate
import org.kostja.reci.data.LemmaCache
import org.kostja.reci.data.OtherDecks
import org.kostja.reci.data.Grammar
import org.kostja.reci.data.Example
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Word
import org.kostja.reci.data.WordIndex
import org.kostja.reci.data.WordJson
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest
import java.util.Calendar
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Card fixes without a new release (DictUpdate): the shared cases of tests/dict-patches.json, which
// data/scripts/test_build_patches.py and the iPhone tests run too, and the updater against a fake
// site: what is fetched when, what is refused, and that the cards never wait for the network.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DictUpdateTest {
    private val app = RuntimeEnvironment.getApplication()
    private val fixture = JSONObject(File("../../tests/dict-patches.json").readText())
    private val site = HashMap<String, ByteArray>()
    private val gets = CopyOnWriteArrayList<String>()
    private val getThreads = CopyOnWriteArrayList<Thread>()
    private var clock = Calendar.getInstance().apply { set(2026, 10, 2, 9, 0, 0) }.timeInMillis
    private lateinit var base: String
    private val realGet = DictUpdate.get
    private val realNow = DictUpdate.now

    private fun waitIo() = awaitLoad(idleMain = false)

    // A look of an earlier test, or of another test class, ends before this test starts.
    private fun settle() = DictUpdate.settle { shadowOf(Looper.getMainLooper()).idle() }

    private val prefs get() = app.getSharedPreferences("dict", Context.MODE_PRIVATE)

    private fun deck(id: String) = Decks.all.first { it.id == id }

    // Switches the deck as the settings do and lets the look for its patch end.
    private fun switchTo(id: String) {
        Repo.switchDeck(id)
        waitIo()
        shadowOf(Looper.getMainLooper()).idle()
        settle()
        assertEquals(id, Decks.current.id)
    }

    @Before
    fun fresh() {
        settle()
        prefs.edit().clear().commit()
        File(app.filesDir, "dict").deleteRecursively()
        DictUpdate.get = { url ->
            gets += url.substringAfterLast('/')
            getThreads += Thread.currentThread()
            site[url.substringAfterLast('/')]
        }
        DictUpdate.now = { clock }
        waitIo()
        Repo.swap(Repo.builtIn())
        shadowOf(Looper.getMainLooper()).idle()
        base = DictUpdate.baseId()
    }

    @After
    fun backToBuiltIn() {
        settle()
        // Repo and Grammar outlive a test: the next one starts in the first deck.
        if (Decks.current.id != Decks.FIRST) {
            DictUpdate.get = { null }
            switchTo(Decks.FIRST)
        }
        Decks.allOverride = null
        DictUpdate.get = realGet
        DictUpdate.now = realNow
        Repo.swap(Repo.builtIn())
        Grammar.swap(Grammar.parseAll(null))
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    // The patches on the fake site by the id of the dictionary they are for, as in the manifest.
    private val entries = JSONObject()

    // Puts a patch of a deck on the fake site next to those of the other decks.
    private fun publish(
        words: List<String>, removed: List<String> = emptyList(), grammar: String? = null,
        forBase: String = base, under: String = base, index: ByteArray? = null,
    ): ByteArray {
        val p = JSONObject().put("format", 1).put("base", forBase)
            .put("words", JSONArray(words.map { JSONObject(it) })).put("removed", JSONArray(removed))
            .put("grammar", grammar?.let { JSONArray(it) } ?: JSONObject.NULL)
        val data = p.toString().toByteArray()
        site["patch-$forBase.json"] = data
        val entry = JSONObject().put("file", "patch-$forBase.json").put("sha256", sha(data)).put("size", data.size)
        // The word index named with the patch, as build_patches.py names it.
        if (index != null) {
            val name = "index-sr-${sha(index).take(16)}.txt"
            site[name] = index
            entry.put("index", JSONObject().put("file", name).put("sha256", sha(index)).put("size", index.size))
        }
        entries.put(under, entry)
        site["manifest.json"] = JSONObject().put("format", 1).put("patches", entries).toString().toByteArray()
        return data
    }

    // The same for the dictionary of another deck.
    private fun publishFor(deck: String, words: List<String>, removed: List<String> = emptyList(), grammar: String? = null): ByteArray {
        val id = DictUpdate.baseId(deck(deck))
        return publish(words, removed, grammar, forBase = id, under = id)
    }

    // Runs a look to its end, however slow the machine.
    private fun check(): Boolean {
        var result: Boolean? = null
        DictUpdate.check { result = it }
        val end = System.nanoTime() + 60_000_000_000L
        while (result == null) {
            assertTrue("no answer from the look in a minute: skipped, or hung", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        return result!!
    }

    // A check that decided not to look at all comes back without a callback.
    private fun checkSkipped() {
        val before = gets.size
        DictUpdate.check()
        for (i in 0 until 20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        assertEquals(before, gets.size)
    }

    private fun first() = Repo.words.first { it.level > 0 }

    private fun fixed(meaning: String) = WordJson.write(first().copy(meanings = listOf(meaning)))

    // A card as the build writes it for another deck: its examples keyed by that deck's languages.
    @Suppress("TestFunctionName")
    private fun WordJsonIn(deck: String, w: Word): String {
        val was = Prefs.deck
        Prefs.deck = deck
        try {
            return WordJson.write(w)
        } finally {
            Prefs.deck = was
        }
    }

    @Test
    fun theSharedCases() {
        val baseWords = fixture.getJSONArray("base").let { a -> List(a.length()) { WordJson.parse(a.getJSONObject(it).toString())!! } }
        val cases = fixture.getJSONArray("cases")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val p = DictUpdate.parse(JSONObject(c.getJSONObject("patch").toString()).put("base", "b").toString().toByteArray(), "b")!!
            val words = DictUpdate.apply(baseWords, p)
            val keys = c.getJSONArray("keys")
            assertEquals(c.getString("name"), List(keys.length()) { keys.getString(it) }, words.map { it.key })
            val changed = c.getJSONObject("changed")
            for (k in changed.keys()) {
                val m = changed.getJSONArray(k)
                assertEquals(List(m.length()) { m.getString(it) }, words.first { it.key == k }.meanings)
            }
            val grammar = p.grammar ?: Grammar.parseAll(fixture.getJSONArray("grammar").toString())
            assertEquals(c.getString("grammar"), grammar[0].blocks[0].text)
        }
    }

    @Test
    fun theBaseIdIsTheOneTheBuildGives() {
        val b = fixture.getJSONObject("baseId")
        assertEquals(b.getString("id"), DictUpdate.baseIdOf(b.getString("words").byteInputStream(), b.getString("grammar").byteInputStream()))
    }

    @Test
    fun aPatchFixesACardWhileTheAppRuns() {
        val key = first().key
        publish(listOf(fixed("исправленный перевод")))
        assertTrue(check())
        assertEquals(listOf("исправленный перевод"), Repo.word(key)!!.meanings)
        assertNotNull(DictUpdate.stored())
        assertEquals(Repo.builtIn().size, Repo.words.size)
    }

    @Test
    fun theKeptPatchIsAppliedOnTheNextLoad() {
        val key = first().key
        publish(listOf(fixed("из файла")))
        check()
        val words = DictUpdate.stored()!!.let { DictUpdate.apply(Repo.builtIn(), it) }
        assertEquals(listOf("из файла"), words.first { it.key == key }.meanings)
    }

    @Test
    fun aDayAfterACheckOnlyTheManifestIsAskedAndAnUnchangedPatchIsNotFetched() {
        publish(listOf(fixed("раз")))
        check()
        assertEquals(listOf("manifest.json", "patch-$base.json"), gets.toList())
        checkSkipped()
        clock += 24 * HOUR
        check()
        assertEquals(listOf("manifest.json", "patch-$base.json", "manifest.json"), gets.toList())
    }

    @Test
    fun aDifferentHashIsRefused() {
        val key = first().key
        val meanings = first().meanings
        publish(listOf(fixed("подменено")))
        site["patch-$base.json"] = site["patch-$base.json"]!! + " ".toByteArray()
        assertFalse(check())
        assertEquals(meanings, Repo.word(key)!!.meanings)
        assertNull(DictUpdate.stored())
    }

    @Test
    fun aPatchForAnotherDictionaryIsRefused() {
        publish(listOf(fixed("чужой")), forBase = "0".repeat(32))
        assertFalse(check())
        assertNull(DictUpdate.stored())
    }

    @Test
    fun brokenJsonWithTheRightHashIsRefused() {
        publish(listOf(fixed("x")))
        val broken = "{\"format\":1,\"base\":\"$base\",\"words\":[{\"key\":".toByteArray()
        site["patch-$base.json"] = broken
        site["manifest.json"] = JSONObject().put("patches", JSONObject().put(base, JSONObject()
            .put("file", "patch-$base.json").put("sha256", sha(broken)))).toString().toByteArray()
        assertFalse(check())
        assertNull(DictUpdate.stored())
    }

    @Test
    fun noNetworkKeepsTheCardsAndTriesAgainAnHourLater() {
        val meanings = first().meanings
        assertFalse(check())
        assertEquals(meanings, first().meanings)
        publish(listOf(fixed("позже")))
        clock += HOUR / 2
        checkSkipped()
        clock += HOUR / 2
        assertTrue(check())
    }

    @Test
    fun noPatchForThisDictionaryChangesNothing() {
        site["manifest.json"] = """{"format":1,"patches":{}}""".toByteArray()
        assertFalse(check())
        assertEquals(listOf("manifest.json"), gets.toList())
        assertNull(DictUpdate.stored())
    }

    @Test
    fun aPatchTakenBackReturnsTheBuiltInCards() {
        val key = first().key
        val meanings = first().meanings
        publish(listOf(fixed("временно")))
        check()
        site["manifest.json"] = """{"format":1,"patches":{}}""".toByteArray()
        clock += 24 * HOUR
        assertTrue(check())
        assertEquals(meanings, Repo.word(key)!!.meanings)
        assertNull(DictUpdate.stored())
    }

    @Test
    fun aRemovedCardOnScreenGivesWayToTheNextOne() {
        Repo.resetPosition()
        Repo.step(1)
        val shown = Repo.current()!!.key
        publish(emptyList(), removed = listOf(shown))
        check()
        assertNull(Repo.word(shown))
        assertNull(Repo.current())
        Repo.step(1)
        assertNotEquals(shown, Repo.current()!!.key)
    }

    @Test
    fun aPatchedGrammarReplacesTheReference() {
        val g = JSONArray().put(JSONObject().put("id", "test").put("group", "Г").put("title", "Новая тема")
            .put("blocks", JSONArray().put(JSONObject().put("type", "p").put("text", "текст")))).toString()
        publish(emptyList(), grammar = g)
        check()
        assertEquals("Новая тема", Grammar.topic("test")!!.title)
    }

    @Test
    fun aGrammarTheAppCannotReadRefusesThePatch() {
        val key = first().key
        val meanings = first().meanings
        publish(listOf(fixed("с чужой грамматикой")), grammar = """[{"id":"test","heading":"Новый формат"}]""")
        assertFalse(check())
        assertEquals(meanings, Repo.word(key)!!.meanings)
        assertNull(DictUpdate.stored())
    }

    @Test
    fun aKeptPatchThatDidNotReachTheDiskIsFetchedAgain() {
        publish(listOf(fixed("снова")))
        check()
        File(app.filesDir, "dict/patch.json").writeBytes(ByteArray(0))
        clock += 24 * HOUR
        assertTrue(check())
        assertEquals(listOf("manifest.json", "patch-$base.json", "manifest.json", "patch-$base.json"), gets.toList())
        assertNotNull(DictUpdate.stored())
    }

    @Test
    fun aLookThatThrowsIsTriedAgainAnHourLater() {
        DictUpdate.get = { error("network stack failed") }
        assertFalse(check())
        publish(listOf(fixed("после сбоя")))
        DictUpdate.get = { url -> site[url.substringAfterLast('/')] }
        clock += HOUR
        assertTrue(check())
    }

    @Test
    fun aPatchKeptForAnotherInstallIsNotApplied() {
        publish(listOf(fixed("старая сборка")))
        check()
        assertNotNull(DictUpdate.stored())
        shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).lastUpdateTime += 1000
        assertNull(DictUpdate.stored())
    }

    @Test
    fun aTooLargePatchIsRefused() {
        publish(listOf(fixed("x")))
        val big = ByteArray(17 * 1024 * 1024) { ' '.code.toByte() }
        site["patch-$base.json"] = big
        site["manifest.json"] = JSONObject().put("patches", JSONObject().put(base, JSONObject()
            .put("file", "patch-$base.json").put("sha256", sha(big)))).toString().toByteArray()
        assertFalse(check())
    }

    @Test
    fun aFileNameFromTheManifestCannotLeaveTheSite() {
        site["manifest.json"] = JSONObject().put("patches", JSONObject().put(base, JSONObject()
            .put("file", "../../evil.json").put("sha256", "0"))).toString().toByteArray()
        assertFalse(check())
        assertEquals(listOf("manifest.json"), gets.toList())
    }

    @Test
    fun aSlowNetworkHoldsUpNothing() {
        val release = CountDownLatch(1)
        publish(listOf(fixed("медленно")))
        DictUpdate.get = { url ->
            getThreads += Thread.currentThread()
            release.await(30, TimeUnit.SECONDS)
            site[url.substringAfterLast('/')]
        }
        try {
            val started = System.nanoTime()
            DictUpdate.check()
            // Waiting for the network would take the 30 s the fake network holds out.
            assertTrue("check() waited for the network", System.nanoTime() - started < 10_000_000_000L)
            Repo.resetPosition()
            Repo.step(1)
            assertNotNull("no card while the network hangs", Repo.current())
        } finally {
            release.countDown()
        }
        val end = System.nanoTime() + 60_000_000_000L
        while (first().meanings != listOf("медленно") && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals(listOf("медленно"), first().meanings)
        assertTrue("the network was used on the main thread", getThreads.none { it == Looper.getMainLooper().thread })
    }

    @Test
    fun theBaseIdOfADeckWithoutAReferenceHashesItsCardsAndANewline() {
        val b = fixture.getJSONObject("baseIdNoGrammar")
        assertEquals("", b.getString("grammar"))
        assertEquals(b.getString("id"), DictUpdate.baseIdOf(b.getString("words").byteInputStream(), b.getString("grammar").byteInputStream()))
        val ruSr = deck("ru-sr").copy(grammar = "")
        assertEquals(DictUpdate.baseIdOf(app.assets.open(ruSr.words), ByteArray(0).inputStream()), DictUpdate.baseId(ruSr))
        assertNotEquals("each deck has its own dictionary", DictUpdate.baseId(deck("sr-ru")), DictUpdate.baseId(ruSr))
    }

    // Read as cards of sr-ru, the Serbian of a ru-sr example would come out as its text.
    @Test
    fun aPatchOfAnotherDeckIsReadAsCardsOfThatDeck() {
        assertEquals("sr-ru", Decks.current.id)
        val o = fixture.getJSONObject("otherDeck")
        val d = deck(o.getString("deck"))
        val baseWords = o.getJSONArray("base").let { a -> List(a.length()) { WordJson.parse(a.getJSONObject(it).toString(), d)!! } }
        val data = JSONObject(o.getJSONObject("patch").toString()).put("base", "b").toString().toByteArray()
        val p = DictUpdate.parse(data, "b", d)!!
        val words = DictUpdate.apply(baseWords, p)
        val keys = o.getJSONArray("keys")
        assertEquals(List(keys.length()) { keys.getString(it) }, words.map { it.key })
        val examples = o.getJSONObject("examples")
        for (k in examples.keys()) {
            val e = examples.getJSONArray(k)
            assertEquals(k, Example(e.getString(0), e.getString(1)), words.first { it.key == k }.examples.first())
        }
        val topics = o.getJSONArray("topics")
        assertEquals(List(topics.length()) { topics.getString(it) }, p.grammar!!.map { it.id })
        val ex = p.grammar!!.flatMap { it.blocks }.first { it.type == "ex" }
        val want = o.getJSONArray("ex")
        assertEquals(want.getString(0) to want.getString(1), Grammar.exLines(ex, d.target, d.native, false, 0, false))
        // The same patch read as cards of the deck in use swaps the lines: what the deck must avoid.
        val wrong = DictUpdate.parse(data, "b")!!
        assertNotEquals(words.first { it.key == "кот" }.examples, wrong.words.first { it.key == "кот" }.examples)
    }

    @Test
    fun theFirstDeckKeepsTheNamesOfItsPatch() {
        publish(listOf(fixed("старые имена")))
        assertTrue(check())
        assertTrue(File(app.filesDir, "dict/patch.json").exists())
        for (k in listOf("patch_sha", "patch_base", "patch_of", "base", "base_of", "checked_day", "tried_at")) assertTrue(k, prefs.contains(k))
        assertTrue(prefs.all.keys.none { '.' in it })
        assertEquals(listOf("patch.json"), File(app.filesDir, "dict").list()!!.toList())
    }

    @Test
    fun aPatchOfAnotherDeckIsKeptApartAndAppliedToThatDeckOnly() {
        DictUpdate.get = { null }
        switchTo("ru-sr")
        DictUpdate.get = { url -> gets += url.substringAfterLast('/'); site[url.substringAfterLast('/')] }
        clock += 2 * HOUR
        val key = first().key
        val builtIn = first().meanings
        publishFor("ru-sr", listOf(fixed("исправлено в ru-sr")))
        assertTrue(check())
        assertEquals(listOf("исправлено в ru-sr"), Repo.word(key)!!.meanings)
        assertTrue(File(app.filesDir, "dict/ru-sr.patch.json").exists())
        assertFalse(File(app.filesDir, "dict/patch.json").exists())
        assertTrue(prefs.contains("ru-sr.patch_sha"))
        assertTrue(prefs.contains("ru-sr.checked_day"))
        assertFalse(prefs.contains("patch_sha"))
        assertFalse(prefs.contains("checked_day"))
        assertTrue(DictUpdate.describe().startsWith("patch "))
        assertNull(DictUpdate.stored(deck("sr-ru")))
        assertNotNull(DictUpdate.stored(deck("ru-sr")))

        switchTo("sr-ru")
        assertEquals("built-in", DictUpdate.describe())
        assertEquals(Repo.builtIn().first { it.level > 0 }.meanings, first().meanings)
        assertNull(Repo.word(key))

        switchTo("ru-sr")
        assertEquals("the kept patch comes back with the deck", listOf("исправлено в ru-sr"), Repo.word(key)!!.meanings)
        assertNotEquals(builtIn, Repo.word(key)!!.meanings)
    }

    @Test
    fun aSwitchToAnotherDeckLooksForItsPatchTheSameDay() {
        publish(listOf(fixed("сербский")))
        val srKey = first().key
        assertTrue(check())
        assertEquals(listOf("manifest.json", "patch-$base.json"), gets.toList())
        checkSkipped()

        val ruBase = DictUpdate.baseId(deck("ru-sr"))
        val ruFirst = Repo.builtIn(deck("ru-sr")).first { it.level > 0 }
        val ruFix = JSONObject(WordJsonIn("ru-sr", ruFirst.copy(meanings = listOf("русский")))).toString()
        publishFor("ru-sr", listOf(ruFix))
        gets.clear()
        switchTo("ru-sr")
        assertEquals("the switch looked for the patch of the new deck", listOf("manifest.json", "patch-$ruBase.json"), gets.toList())
        assertEquals(listOf("русский"), Repo.word(ruFirst.key)!!.meanings)
        assertNull("no card of the other deck", Repo.word(srKey))

        gets.clear()
        switchTo("sr-ru")
        assertEquals("the first deck was looked at today", emptyList<String>(), gets.toList())
        assertEquals(listOf("сербский"), Repo.word(srKey)!!.meanings)
        assertNull(Repo.word(ruFirst.key))
    }

    @Test
    fun aLookOfADeckLeftMeanwhileIsKeptForItButNotApplied() {
        publish(listOf(fixed("пока ехали")))
        val srKey = first().key
        val ruFirst = Repo.builtIn(deck("ru-sr")).first { it.level > 0 }
        publishFor("ru-sr", listOf(JSONObject(WordJsonIn("ru-sr", ruFirst.copy(meanings = listOf("тоже")))).toString()))
        val release = CountDownLatch(1)
        DictUpdate.get = { url ->
            val name = url.substringAfterLast('/')
            if (name == "patch-$base.json") release.await(30, TimeUnit.SECONDS)
            gets += name
            site[name]
        }
        DictUpdate.check()
        Repo.switchDeck("ru-sr")
        waitIo()
        // The switch starts the look of the new deck while the old one is still running.
        shadowOf(Looper.getMainLooper()).idle()
        release.countDown()
        settle()
        assertEquals("ru-sr", Decks.current.id)
        assertEquals("both decks were looked at", 2, gets.count { it == "manifest.json" })
        assertNull("the cards of the deck left are not put in", Repo.word(srKey))
        assertEquals(listOf("тоже"), Repo.word(ruFirst.key)!!.meanings)
        assertNotNull("the patch of the deck left is kept", DictUpdate.stored(deck("sr-ru")))

        DictUpdate.get = { null }
        switchTo("sr-ru")
        assertEquals(listOf("пока ехали"), Repo.word(srKey)!!.meanings)
    }

    @Test
    fun aReferenceArrivingByPatchSwitchesItOnInADeckWithoutOne() {
        // Made up without a reference: the real ru-sr is to get its own.
        Decks.allOverride = Decks.all.map { if (it.id == "ru-sr") it.copy(grammar = "") else it }
        DictUpdate.get = { null }
        switchTo("ru-sr")
        DictUpdate.get = { url -> gets += url.substringAfterLast('/'); site[url.substringAfterLast('/')] }
        clock += 2 * HOUR
        Grammar.preload()
        assertFalse(Grammar.available())
        assertTrue(Grammar.topics.isEmpty())
        val verb = Repo.words.first { it.pos == "verb" && it.key != "быть" }
        assertNull(Grammar.inlineLinkFor(verb))

        val g = fixture.getJSONObject("otherDeck").getJSONObject("patch").getJSONArray("grammar").toString()
        publishFor("ru-sr", emptyList(), grammar = g)
        assertTrue(check())
        assertTrue(Grammar.available())
        assertTrue(DictUpdate.bringsGrammar(deck("ru-sr")))
        assertEquals(listOf("aspect"), Grammar.topics.map { it.id })
        assertEquals("aspect", Grammar.inlineLinkFor(verb))

        // On the next start the reference comes from the kept patch.
        Grammar.reset()
        assertTrue("known before the reference is parsed", Grammar.available())
        Grammar.preload()
        assertEquals(listOf("aspect"), Grammar.topics.map { it.id })

        // Taken back, the deck has no reference again.
        site["manifest.json"] = """{"format":1,"patches":{}}""".toByteArray()
        clock += 24 * HOUR
        assertTrue(check())
        assertFalse(Grammar.available())
        assertTrue(Grammar.topics.isEmpty())
    }

    // The card tour waits for the reference to be parsed. A kept patch whose file no longer reads
    // brings the tab but no topics: that must not hold the tour back for good.
    @Test
    fun aKeptReferenceThatNoLongerReadsLetsNothingWait() {
        Decks.allOverride = Decks.all.map { if (it.id == "ru-sr") it.copy(grammar = "") else it }
        DictUpdate.get = { null }
        switchTo("ru-sr")
        DictUpdate.get = { url -> gets += url.substringAfterLast('/'); site[url.substringAfterLast('/')] }
        clock += 2 * HOUR
        val g = fixture.getJSONObject("otherDeck").getJSONObject("patch").getJSONArray("grammar").toString()
        publishFor("ru-sr", emptyList(), grammar = g)
        assertTrue(check())

        // The next start: the file is damaged, and nothing of it is in memory.
        File(app.filesDir, "dict/ru-sr.patch.json").writeBytes(ByteArray(0))
        prefs.edit().putString("ru-sr.patch_sha", "another start").commit()
        Grammar.reset()
        assertTrue(Grammar.available())
        assertFalse("not parsed yet", Grammar.settled())
        Grammar.preload()
        assertTrue(Grammar.topics.isEmpty())
        assertTrue(Grammar.settled())
    }

    @Test
    fun aPatchWithoutAReferenceKeepsTheBuiltInOne() {
        publish(listOf(fixed("без справочника")))
        assertTrue(check())
        assertFalse(DictUpdate.bringsGrammar(deck("sr-ru")))
        assertTrue(Grammar.available())
        assertEquals(Grammar.parseAll(null).map { it.id }, Grammar.topics.map { it.id })
    }

    @Test
    fun theKeptPatchIsReadOnceForTheCardsAndTheReference() {
        publish(listOf(fixed("один раз")))
        check()
        val p = DictUpdate.stored()
        assertNotNull(p)
        assertSame(p, DictUpdate.stored())
        // A new patch is read anew.
        publish(listOf(fixed("другой")))
        clock += 24 * HOUR
        assertTrue(check())
        assertNotSame(p, DictUpdate.stored())
        assertEquals(listOf("другой"), DictUpdate.stored()!!.words.first().meanings)
    }

    companion object {
        const val HOUR = 60 * 60 * 1000L
    }

    // A card of another deck read alone, as a tap opens it before its deck is in, carries the patch
    // of that deck: a card it fixes is the fixed one, one it removes is not there, the others are
    // as shipped. The index of a patched deck, made of other cards, is not used.
    @Test
    fun aCardOfAnotherDeckReadAloneCarriesThePatchOfItsDeck() {
        val ru = deck("ru-sr")
        val shipped = Repo.builtIn(ru).filter { it.level > 0 }
        val (fixedOne, gone, kept) = Triple(shipped[0], shipped[1], shipped[2])
        publishFor("ru-sr", listOf(JSONObject(WordJsonIn("ru-sr", fixedOne.copy(meanings = listOf("русский")))).toString()), removed = listOf(gone.key))
        switchTo("ru-sr")
        switchTo("sr-ru")
        assertNotNull(DictUpdate.stored(ru))
        val alone = OtherDecks.peek("ru-sr", listOf(fixedOne.key, gone.key, kept.key))!!
        assertEquals(listOf(fixedOne.key, kept.key), alone.words.map { it.key })
        assertEquals(listOf("русский"), alone.byKey[fixedOne.key]!!.meanings)
        assertEquals(kept, alone.byKey[kept.key])
        assertNull("the index of a patched deck was used", LemmaCache.shipped(ru))
    }

    // A card of its own for a patch to add, and the word index of the cards with it, as the build
    // makes it from the patched cards.
    private fun added() = first().copy(key = "пробна", cyr = "пробна", acc = "", rank = first().rank)

    private fun indexWith(vararg cards: Word): ByteArray {
        val d = deck("sr-ru")
        val patched = DictUpdate.apply(Repo.builtIn(d), DictUpdate.Patch(base, cards.toList(), emptyList(), null))
        val forms = WordIndex.FormData.parse(File("src/main/assets/forms.json").readText())
        return WordIndex.write(WordIndex.build(d, patched, forms, null)).toByteArray()
    }

    // The word index named with a patch comes and is kept with it: the patched cards are looked up
    // in it, a card the patch adds too, which the index the app carries has not got.
    @Test
    fun theWordIndexComesWithItsPatch() {
        val index = indexWith(added())
        publish(listOf(WordJson.write(added())), index = index)
        assertTrue(check())
        val d = deck("sr-ru")
        assertEquals(sha(index), DictUpdate.indexId(d))
        assertEquals(String(index), DictUpdate.index(d))
        assertEquals(listOf("пробна"), LemmaCache.shipped(d)!!.resolve(listOf("пробна"))["probna"])
        assertTrue("patch-$base.json" in gets && gets.any { it.startsWith("index-sr-") })
    }

    // An index that does not come whole, or is not one of the deck, is not kept: the patch is, and
    // its cards are looked up in themselves, as before there were indexes.
    @Test
    fun aPatchWhoseIndexFailsIsKeptWithoutOne() {
        val d = deck("sr-ru")
        for (broken in listOf<(ByteArray) -> Unit>(
            { site.remove("index-sr-${sha(it).take(16)}.txt") },
            { site["index-sr-${sha(it).take(16)}.txt"] = it + "x".toByteArray() },
        )) {
            fresh()
            val index = indexWith(added())
            publish(listOf(WordJson.write(added())), index = index)
            broken(index)
            assertTrue(check())
            assertNotNull(DictUpdate.stored(d))
            assertNull(DictUpdate.indexId(d))
            assertNull(LemmaCache.shipped(d))
            assertEquals(listOf("пробна"), LemmaCache.resolve(Repo.words, d, listOf("пробна"), "")["probna"])
        }
        // Whole, with its hash, but the index of another language.
        fresh()
        val other = "reci-index 2 ru ru-sr\nдом\t\t\n".toByteArray()
        publish(listOf(WordJson.write(added())), index = other)
        assertTrue(check())
        assertNotNull(DictUpdate.stored(d))
        assertNull(DictUpdate.indexId(d))
    }

    // A new patch without an index drops the index of the old one: an index goes with its patch
    // only. A patch taken back takes its index along.
    @Test
    fun anIndexNeverOutlivesItsPatch() {
        val d = deck("sr-ru")
        publish(listOf(WordJson.write(added())), index = indexWith(added()))
        assertTrue(check())
        assertNotNull(DictUpdate.indexId(d))
        clock += 24 * 3600 * 1000L
        publish(listOf(WordJson.write(added().copy(meanings = listOf("друго")))))
        assertTrue(check())
        assertNull(DictUpdate.indexId(d))
        assertTrue(File(app.filesDir, "dict").listFiles()!!.none { it.name.startsWith("index-") })
        clock += 24 * 3600 * 1000L
        publish(listOf(WordJson.write(added())), index = indexWith(added()))
        assertTrue(check())
        assertNotNull(DictUpdate.indexId(d))
        clock += 24 * 3600 * 1000L
        entries.remove(base)
        site["manifest.json"] = JSONObject().put("format", 1).put("patches", entries).toString().toByteArray()
        assertTrue(check())
        assertNull(DictUpdate.indexId(d))
        assertTrue(File(app.filesDir, "dict").listFiles().orEmpty().none { it.name.startsWith("index-") })
    }

    // The same patch, which the manifest now names with an index: the index is fetched, the patch
    // not again.
    @Test
    fun anIndexNamedLaterWithTheSamePatchIsFetched() {
        val d = deck("sr-ru")
        publish(listOf(WordJson.write(added())))
        assertTrue(check())
        assertNull(DictUpdate.indexId(d))
        clock += 24 * 3600 * 1000L
        val index = indexWith(added())
        publish(listOf(WordJson.write(added())), index = index)
        gets.clear()
        check()
        assertEquals(sha(index), DictUpdate.indexId(d))
        assertFalse("the same patch was fetched again", "patch-$base.json" in gets)
    }
}
