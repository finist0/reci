package org.kostja.reci

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.kostja.reci.data.*
import org.kostja.reci.ui.*
import java.io.File
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The catalogue of Anki decks in My decks, as web/tests/ui/catalogue.test.mjs: a deck added from it,
// one taken from its page by hand, a dead link and the two messages, against a fake server:
// ./gradlew connectedDebugAndroidTest.
@RunWith(AndroidJUnit4::class)
class CatalogueUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val factory = ImportActivity.createCoordinator
    private val bytes = inst.context.assets.open("anki/modern.apkg").use { it.readBytes() }
    private val asked = CopyOnWriteArrayList<String>()
    private var scenario: ActivityScenario<ImportActivity>? = null
    private var file: File? = null
    // The answer for the file of a deck.
    @Volatile private var status = 200
    @Volatile private var body = bytes
    @Volatile private var offline = false
    @Volatile private var hold: CountDownLatch? = null
    // A download nothing can end, as while the name of a host is looked up: its begin and its end.
    @Volatile private var deaf: Pair<CountDownLatch, CountDownLatch>? = null

    private val copy get() = File(ctx.filesDir, "dict/catalogue.json")
    private val raw = "https://raw.githubusercontent.com/ana/deck/0123456789abcdef0123456789abcdef01234567/words.apkg"
    private fun entry(id: String, from: String, title: String) = JSONObject().put("id", id).put("learn", "sr").put("from", from)
        .put("title", title).put("author", "Ana").put("licence", JSONObject.NULL).put("kind", "vocabulary")
        .put("about", JSONObject().put("ru", "Слова по темам").put("sr", "Речи по темама").put("en", "Words by topic"))
    // The fields are the other way round than the app would guess: the catalogue decides.
    private val added = entry("sr-ru-words", "ru", "Deck of Ana").put("licence", "CC BY 4.0").put("level", "A1").put("cards", 12)
        .put("page", "https://github.com/ana/deck").put("file", raw).put("size", bytes.size)
        .put("sha256", MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        .put("fields", JSONObject().put("word", "Back").put("meaning", "Front"))
    private val byHand = entry("sr-ru-hand", "ru", "Deck of Boris").put("page", "https://ankiweb.net/shared/info/1")
    // Listed first with the same page: only the id tells the two apart.
    private val other = entry("sr-en-hand", "en", "Deck of Vera").put("page", "https://ankiweb.net/shared/info/1")
    private val list = JSONObject().put("format", 1).put("decks", JSONArray(listOf(other, added, byHand))).toString()

    @Before fun open() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        copy.delete()
        DictUpdate.get = { url -> list.toByteArray().takeIf { url.endsWith("/catalogue.json") } }
        ImportActivity.createCoordinator = { context ->
            ImportCoordinator(context) { uri ->
                asked.add(uri.toString())
                object : HttpURLConnection(uri.toURL()) {
                    override fun getResponseCode(): Int {
                        hold?.await(60, TimeUnit.SECONDS)
                        deaf?.let { (begun, end) ->
                            begun.countDown()
                            while (end.count > 0) try { end.await() } catch (_: InterruptedException) { }
                        }
                        if (offline) throw java.io.IOException("no network")
                        return status
                    }
                    override fun getInputStream() = body.inputStream()
                    override fun getContentLengthLong() = -1L
                    override fun connect() {}
                    override fun disconnect() { hold?.countDown() }
                    override fun usingProxy() = false
                }
            }
        }
        scenario = ActivityScenario.launch(ImportActivity::class.java)
    }

    @After fun close() {
        hold?.countDown()
        deaf?.second?.countDown()
        scenario?.close()
        ImportActivity.createCoordinator = factory
        DictUpdate.get = { null }
        copy.delete()
        file?.delete()
        ImportLibrary(ctx).use { db -> db.families().filter { it.name in listOf("Deck of Ana", "Deck of Boris", "Mine") }.forEach { db.delete(it.id, db.revision) } }
        Repo.refreshLibrary()
        waitIo()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun await(text: String) = compose.waitUntil(60_000) { shown(text) }
    private fun row(id: String) = hasAnyAncestor(hasTestTag("deck:$id"))
    private fun tap(text: String, inside: SemanticsMatcher? = null) =
        tap((hasText(text) and hasClickAction() and isEnabled()).let { if (inside == null) it else it and inside })
    // The page or the flag of a deck, an icon.
    private fun tapIcon(name: String, id: String) = tap(hasContentDescription(name) and hasClickAction() and row(id))
    private fun tapIcon(name: String) = tap(hasContentDescription(name) and hasClickAction())
    private fun tap(button: SemanticsMatcher) {
        compose.waitUntil(60_000) { compose.onAllNodes(button).fetchSemanticsNodes().size == 1 }
        compose.onNode(button).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }
    private fun catalogue() {
        tap("Выбрать колоду из готового каталога")
        compose.waitUntil(60_000) { compose.onAllNodesWithTag("deck:sr-ru-words").fetchSemanticsNodes().isNotEmpty() }
    }
    // A filter unfolds from its field, which then shows what was chosen.
    private fun unfold(side: String, tag: String) {
        compose.onNodeWithTag("filter:$side").performScrollTo().performClick()
        compose.waitUntil(60_000) { compose.onAllNodesWithTag("filter:$side:$tag").fetchSemanticsNodes().size == 1 }
    }
    private fun pick(side: String, tag: String) {
        unfold(side, tag)
        compose.onNodeWithTag("filter:$side:$tag").performClick()
        compose.waitForIdle()
    }
    // My decks from a view one step from them.
    private fun toDecks() {
        compose.onNodeWithContentDescription("Назад").performClick()
        await("Выбрать колоду из готового каталога")
    }
    // The end of an open deck exists once it is scrolled to.
    private fun inDeck(text: String) = compose.waitUntil(60_000) {
        runCatching { compose.onNodeWithTag("deck").performScrollToNode(hasText(text)) }.isSuccess
    }
    private fun language(side: DeckSide, tag: String) {
        compose.onNodeWithTag("language:$side").performScrollTo().performClick()
        compose.waitUntil(60_000) { compose.onAllNodesWithTag("language:$side:rows").fetchSemanticsNodes().size == 1 }
        // The entry for a language that is not in the list stands under it.
        if (tag != DeckLanguages.OTHER) compose.onNodeWithTag("language:$side:rows").performScrollToNode(hasTestTag("language:$side:$tag"))
        compose.onNodeWithTag("language:$side:$tag").performClick()
        compose.waitUntil(60_000) { compose.onAllNodesWithTag("language:$side:menu").fetchSemanticsNodes().isEmpty() }
    }
    private fun session(use: (ImportSession) -> Unit) = scenario!!.onActivity { use(it.onRetainCustomNonConfigurationInstance() as ImportSession) }
    // The file the system picker would give.
    private fun document(name: String = "modern.apkg", content: ByteArray = bytes): Uri {
        val f = File(ctx.cacheDir, "route-fixtures/$name").also { file = it }
        f.parentFile!!.mkdirs()
        f.writeBytes(content)
        return FileProvider.getUriForFile(ctx, ctx.packageName + ".route-fixtures", f)
    }
    private fun choose(deck: String?) {
        val uri = document()
        session { s -> s.take(DeckInput.Document(uri, deck = deck?.let { id -> s.browsing!!.decks.first { it.id == id } })) }
    }
    private fun counted() = Telemetry.counts().optJSONObject("deaddecks")?.toString()
    private fun message(): JSONObject {
        compose.waitUntil(60_000) { FakeServer.of("feedback").isNotEmpty() }
        return FakeServer.of("feedback").single()
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    // The panels share both edges, and the round corner is clear of the text.
    @Test fun thePanelsOfAPageHaveOneWidthAndRoomInside() {
        await("Выбрать колоду из готового каталога")
        fun together(tags: List<String>) {
            val first = bounds(tags.first())
            for (tag in tags) bounds(tag).let { assertEquals(tag, first.left to first.right, it.left to it.right) }
        }
        fun inside(text: String, tag: String) {
            val at = compose.onNodeWithText(text).getUnclippedBoundsInRoot()
            assertTrue("$text in $tag", at.left - bounds(tag).left >= 15.dp && at.top - bounds(tag).top >= 9.dp)
        }
        val plates = listOf("newList", "fromFile", "fromCatalogue")
        together(plates)
        for (tag in plates) bounds(tag).let { assertEquals(tag, bounds("newList").run { bottom - top }.value, (it.bottom - it.top).value, 1f) }
        assertTrue(shown("Своих колод и списков пока нет."))
        tap("Загрузить колоду из файла")
        await("Скачать и проверить")
        inside("Выбрать файл", "fileImport")
        toDecks()
        catalogue()
        together(listOf("ankiWeb", "deck:sr-ru-words", "deck:sr-ru-hand", "catalogueEnd"))
        inside("Открыть AnkiWeb", "ankiWeb")
        inside("Deck of Ana", "deck:sr-ru-words")
    }

    @Test fun theCatalogueOpensWithTheDecksOfAllLanguages() {
        catalogue()
        assertTrue(shown("Слова · A1 · Карточек: 12 · "))
        assertTrue(shown("Автор: Ana · Лицензия: CC BY 4.0"))
        assertTrue(shown("Лицензия: не указана"))
        assertTrue(shown("Deck of Vera"))
        compose.onNode(hasText("Скачать и добавить") and row("sr-ru-hand")).assertDoesNotExist()
        compose.onNode(hasText("Выбрать скачанный файл") and row("sr-ru-hand")).assertExists()
        assertTrue(shown("сербский → русский"))
        pick("FROM", "en")
        await("Deck of Vera")
        assertFalse(shown("Deck of Ana"))
        // Any translation: the English one stands before the Russian one.
        pick("FROM", "")
        await("Deck of Ana")
        val tops = listOf("deck:sr-en-hand", "deck:sr-ru-words", "deck:sr-ru-hand").map { bounds(it).top }
        assertEquals(tops.sorted(), tops)
        // Back leaves the catalogue for My decks.
        compose.onNodeWithContentDescription("Назад").performClick()
        await("Выбрать колоду из готового каталога")
        assertTrue(asked.isEmpty())
    }

    @Test fun thePageOfADeckStandsBesideItsTitleAndTheFlagBesideItsMainButton() {
        val links = CopyOnWriteArrayList<String>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent) =
                if (intent.action == Intent.ACTION_VIEW) Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null).also { links.add(intent.dataString!!) } else null
        }
        val title = "Deck of a name so long that no phone and no tablet, held in either hand, has room for all of it on one line of its screen"
        val long = JSONObject(added.toString()).put("id", "sr-ru-long").put("title", title)
        DictUpdate.get = { url -> JSONObject().put("format", 1).put("decks", JSONArray(listOf(added, byHand, long))).toString().toByteArray().takeIf { url.endsWith("/catalogue.json") } }
        catalogue()
        fun at(what: SemanticsMatcher, id: String) = compose.onNode(what and row(id)).getUnclippedBoundsInRoot()
        for ((id, name, main) in listOf(Triple("sr-ru-words", "Deck of Ana", "Скачать и добавить"), Triple("sr-ru-hand", "Deck of Boris", "Выбрать скачанный файл"),
            Triple("sr-ru-long", title, "Скачать и добавить"))) {
            val page = at(hasContentDescription("Страница колоды"), id)
            val flag = at(hasContentDescription("Сообщить о проблеме"), id)
            // 48 dp, less the part of a pixel a screen may round off.
            for ((beside, icon) in listOf(at(hasText(name), id) to page, at(hasText(main), id) to flag)) {
                assertTrue("$id: $beside | $icon", beside.right <= icon.left && beside.top < icon.bottom && icon.top < beside.bottom)
                assertTrue("$id: $icon", icon.right - icon.left >= 47.dp && icon.bottom - icon.top >= 47.dp && icon.right <= bounds("deck:$id").right)
            }
            assertTrue(page.bottom <= flag.top)
        }
        inst.addMonitor(monitor)
        try {
            tapIcon("Страница колоды", "sr-ru-hand")
            compose.waitUntil(60_000) { links.toList() == listOf("https://ankiweb.net/shared/info/1") }
        } finally { inst.removeMonitor(monitor) }
        tapIcon("Сообщить о проблеме", "sr-ru-hand")
        await("Проблема с колодой")
        assertTrue(shown("Deck of Boris"))
    }

    @Test fun aFilterOffersTheLanguagesWithDecksUnderTheOther() {
        val french = entry("fr-uk-hand", "uk", "Deck of Denis").put("learn", "fr").put("page", "https://ankiweb.net/shared/info/2")
        val more = JSONObject().put("format", 1).put("decks", JSONArray(listOf(french, other, added, byHand))).toString()
        DictUpdate.get = { url -> more.toByteArray().takeIf { url.endsWith("/catalogue.json") } }
        catalogue()
        // Side by side, of one width.
        val (learn, from) = listOf("LEARN", "FROM").map { bounds("filter:$it:field") }
        assertEquals(learn.top, from.top)
        assertTrue(learn.right < from.left)
        assertEquals((learn.right - learn.left).value, (from.right - from.left).value, 1f)
        pick("FROM", "ru")
        unfold("LEARN", "sr")
        compose.onNodeWithTag("filter:LEARN:fr").assertDoesNotExist()
        compose.onNodeWithTag("filter:LEARN:sr").performClick()
        compose.waitForIdle()
        pick("LEARN", "")
        pick("FROM", "")
        await("Deck of Denis")
        pick("LEARN", "fr")
        compose.waitUntil(60_000) { !shown("Deck of Ana") }
        assertTrue(shown("Deck of Denis") && shown("французский (1)") && shown("любой (1)"))
    }

    @Test fun aDeckIsAddedWithTheFieldsTheLanguagesAndTheNameOfTheCatalogue() {
        catalogue()
        tap("Скачать и добавить", row("sr-ru-words"))
        await("livre — كتاب")
        assertEquals(listOf(raw), asked.toList())
        tap("Предпросмотр")
        await("Сохранить колоду")
        session { assertEquals(listOf("Deck of Ana", "sr", "ru"), listOf(it.name, it.learned, it.translation)) }
        tap("Сохранить колоду")
        await("Изменения сохранены")
        inDeck("Удалить колоду")
        assertFalse(shown("Предложить эту колоду в каталог"))
        toDecks()
        catalogue()
        compose.onNode(hasText("Эта колода уже есть в «Моих колодах»") and row("sr-ru-words")).assertExists()
        compose.onNode(hasText("Эта колода уже есть в «Моих колодах»") and row("sr-ru-hand")).assertDoesNotExist()
    }

    @Test fun aDeckOfAPageIsAddedFromTheFileChosenByHand() {
        catalogue()
        choose("sr-ru-hand")
        tap("Предпросмотр")
        await("Сохранить колоду")
        session { assertEquals(listOf("Deck of Boris", "sr-ru-hand"), listOf(it.name, it.coordinator.deck(it.job!!))) }
        tap("Сохранить колоду")
        inDeck("Удалить колоду")
        assertFalse(shown("Предложить эту колоду в каталог"))
        assertTrue(asked.isEmpty())
    }

    @Test fun theWayToAnkiWebStandsWithTheListOrWithoutItAndAFileFromThereIsOfNoDeckListed() {
        val file = document()
        val links = CopyOnWriteArrayList<String>()
        val picked = CopyOnWriteArrayList<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? = when (intent.action) {
                Intent.ACTION_VIEW -> { links.add(intent.dataString!!); Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null) }
                Intent.ACTION_OPEN_DOCUMENT -> { picked.add(intent); Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(file)) }
                else -> null
            }
        }
        inst.addMonitor(monitor)
        try {
            catalogue()
            assertTrue(bounds("ankiWeb").top < bounds("filter:LEARN").top)
            tap("Открыть AnkiWeb")
            compose.waitUntil(60_000) { links.size == 1 }
            toDecks()
            DictUpdate.get = { null }
            copy.delete()
            tap("Выбрать колоду из готового каталога")
            await("Каталог не загрузился")
            assertFalse(shown("Ничего не найдено"))
            tap("Открыть AnkiWeb")
            compose.waitUntil(60_000) { links.size == 2 }
            assertEquals(List(2) { "https://ankiweb.net/shared/decks" }, links.toList())
            tap("Выбрать скачанный файл", hasAnyAncestor(hasTestTag("ankiWeb")))
            await("Предпросмотр")
            assertEquals(1, picked.size)
            session { s -> assertNull(s.coordinator.deck(s.job!!)) }
            assertTrue(asked.isEmpty())
        } finally { inst.removeMonitor(monitor) }
    }

    // The process ended with a job in hand: its files stay, and a new session starts from the saved state.
    private fun startedAgain(prepare: (File) -> Unit, check: (ImportSession) -> Unit) {
        catalogue()
        val coordinator = ImportActivity.createCoordinator(ctx)
        val dir = coordinator.newJob().also(prepare)
        val state = Bundle().apply { putString("job", dir.name) }
        lateinit var s: ImportSession
        inst.runOnMainSync { s = ImportSession(ctx, coordinator); s.start(null, state) }
        try {
            compose.waitUntil(60_000) { !s.busy }
            check(s)
        } finally { inst.runOnMainSync { s.close() } }
    }

    @Test fun anImportTakenUpAgainIsStillOfTheDeckOfTheCatalogue() {
        val page = "https://ankiweb.net/shared/info/1"
        // The last one ended before the check, with the name of the file as its origin.
        for ((origin, id, title) in listOf(Triple(raw, null, "Deck of Ana"), Triple(page, "sr-ru-hand", "Deck of Boris"), Triple("words.apkg", "sr-ru-hand", "Deck of Boris")))
            startedAgain({ dir ->
                dir.resolve("source.apkg").writeBytes(bytes)
                dir.resolve("origin").writeText(origin)
                id?.let { dir.resolve("deck").writeText(it) }
            }) { s ->
                assertEquals("", s.message)
                assertEquals(listOf(title, "sr", "ru"), listOf(s.name, s.learned, s.translation))
                assertEquals(if (origin == raw) raw else page, s.coordinator.origin(s.job!!))
                val fields = s.mappings.entries.associate { (type, m) ->
                    s.source!!.types.getValue(type).let { it.name to m?.let { m -> it.fields[m.word] to it.fields[m.meaning] } }
                }
                // The types without the fields of the catalogue keep their own.
                if (origin == raw) assertEquals(mapOf("Basic" to ("Back" to "Front"), "Basic (and reversed card)" to ("Back" to "Front"),
                    "Vocabulary" to ("Back" to "Front"), "Cloze" to ("Text" to "Back Extra"), "Image Occlusion" to ("Occlusion" to "Image")), fields)
                scenario!!.onActivity { a -> (a.onRetainCustomNonConfigurationInstance() as ImportSession).back() }
                await("Выбрать колоду из готового каталога")
            }
    }

    @Test fun aFileLeftBeforeItsCheckIsNotAdded() = startedAgain({ dir ->
        dir.resolve("source.apkg").writeText("another file")
        dir.resolve("origin").writeText(raw)
    }) { s ->
        assertEquals(t("Файл колоды изменился после нашей проверки, поэтому он не загружен. Новый файл можно взять на странице колоды."), s.message)
        assertNull(s.job)
        assertEquals("{\"sr-ru-words:sum\":1}", counted())
    }

    @Test fun aLinkLeftByADownloadIsCheckedLikeANewOne() = startedAgain({ it.resolve("download").writeText(raw) }) { s ->
        assertEquals(raw, s.url)
        body = "another file".toByteArray()
        inst.runOnMainSync { s.take(DeckInput.Link(s.url)) }
        compose.waitUntil(60_000) { !s.busy }
        assertNull(s.job)
        assertEquals("{\"sr-ru-words:sum\":1}", counted())
        body = bytes
        inst.runOnMainSync { s.take(DeckInput.Link(raw)) }
        compose.waitUntil(60_000) { !s.busy }
        assertEquals(listOf("Deck of Ana", "sr", "ru"), listOf(s.name, s.learned, s.translation))
        // The page of a deck is not its file.
        status = 404
        inst.runOnMainSync { s.take(DeckInput.Link("https://ankiweb.net/shared/info/1")) }
        compose.waitUntil(60_000) { !s.busy }
        assertNull(s.flag)
    }

    @Test fun theFormsKeepWhatIsWrittenWhenTheScreenTurns() {
        catalogue()
        tapIcon("Сообщить о проблеме", "sr-ru-hand")
        compose.onNodeWithTag("problem:other").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("comment").performTextReplacement("Половина карточек пустая")
        compose.onNodeWithTag("email").performTextReplacement("ana@example.org")
        scenario!!.recreate()
        await("Половина карточек пустая")
        assertTrue(shown("ana@example.org"))
        tap("Отправить")
        assertEquals("Каталог колод: проблема с колодой\nКолода: sr-ru-hand, Deck of Boris\nЧто не так: Другое\n" +
            "Ссылка: https://ankiweb.net/shared/info/1\n\nПоловина карточек пустая", message().getString("text"))
        tap("Предложить колоду")
        compose.onNodeWithTag("offerLink").performTextReplacement("https://github.com/me/deck")
        scenario!!.recreate()
        await("https://github.com/me/deck")
        assertFalse("another form starts empty", shown("Половина карточек пустая"))
        language(DeckSide.LEARN, DeckLanguages.OTHER)
        compose.onNodeWithTag("otherLanguage:LEARN").performTextReplacement("Язык жестов")
        language(DeckSide.FROM, "de")
        scenario!!.recreate()
        await("Язык жестов")
        assertTrue(shown("немецкий"))
    }

    @Test fun aDeadLinkIsToldOfByItselfAndAMessageHasTheAnswerChosen() {
        status = 404
        catalogue()
        for (i in 1..2) {
            tap("Скачать и добавить", row("sr-ru-words"))
            compose.waitUntil(60_000) { asked.size == i && shown("по ссылке больше нет") }
            assertEquals("{\"sr-ru-words:404\":1}", counted())
            assertEquals("said once", i == 1, shown("уйдут с анонимной статистикой"))
        }
        assertTrue(FakeServer.of("feedback").isEmpty())
        tap("Сообщить о проблеме", !hasAnyAncestor(hasTestTag("deck:sr-ru-words")) and !hasAnyAncestor(hasTestTag("deck:sr-ru-hand")))
        await("Проблема с колодой")
        compose.onNodeWithTag("comment").performTextReplacement("Страница тоже пропала")
        tap("Отправить")
        val m = message()
        assertEquals("app", m.getString("kind"))
        assertEquals("Каталог колод: проблема с колодой\nКолода: sr-ru-words, Deck of Ana\nЧто не так: Ссылка не работает\nСсылка: $raw\n\nСтраница тоже пропала",
            m.getString("text"))
        compose.waitUntil(60_000) { compose.onAllNodesWithTag("deck:sr-ru-words").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aFileOtherThanTheOneCheckedIsNotAdded() {
        body = "another file".toByteArray()
        catalogue()
        tap("Скачать и добавить", row("sr-ru-words"))
        await("изменился после нашей проверки")
        compose.onNodeWithTag("changedPage").assertExists()
        assertEquals("{\"sr-ru-words:sum\":1}", counted())
        session { assertNull(it.job) }
    }

    @Test fun withoutAnAnswerNothingIsToldAndACancelComesBack() {
        offline = true
        catalogue()
        tap("Скачать и добавить", row("sr-ru-words"))
        await("Не удалось скачать колоду")
        assertNull(counted())
        offline = false
        hold = CountDownLatch(1)
        tap("Скачать и добавить", row("sr-ru-words"))
        await("Загрузка колоды…")
        tap("Отмена")
        compose.waitUntil(60_000) { compose.onAllNodesWithTag("deck:sr-ru-words").fetchSemanticsNodes().isNotEmpty() }
        session { assertNull(it.job) }
        assertFalse(shown("Не удалось"))
    }

    @Test fun aProblemIsChosenBeforeItIsSentAndAWrongEmailIsCaught() {
        catalogue()
        tapIcon("Сообщить о проблеме", "sr-ru-hand")
        tap("Отправить")
        await("Выберите, что не так")
        compose.onNodeWithTag("problem:other").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("email").performTextReplacement("ana@")
        tap("Отправить")
        await("Проверьте адрес почты")
        assertTrue(FakeServer.of("feedback").isEmpty())
        // What is chosen and typed is left only after a question.
        for (yes in listOf(false, true)) {
            tapIcon("Назад")
            await("Сообщение не отправлено. Закрыть без него?")
            tap(if (yes) "Закрыть" else "Отмена", hasAnyAncestor(isDialog()))
            compose.waitUntil(60_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
            assertEquals(!yes, shown("ana@"))
        }
        await("Deck of Boris")
    }

    // The launcher icon finishes the screen without a question.
    @Test fun aMessageBegunIsThereAgainAfterTheScreenIsFinished() {
        fun openedAgain() {
            scenario!!.close()
            // As the app opens it. Launched by its class alone it gets an action, which it takes for a file.
            scenario = ActivityScenario.launch(Intent(ctx, ImportActivity::class.java))
        }
        catalogue()
        tapIcon("Сообщить о проблеме", "sr-ru-hand")
        compose.onNodeWithTag("problem:other").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("comment").performTextReplacement("Половина карточек пустая")
        openedAgain()
        await("Половина карточек пустая")
        tap("Отправить")
        assertEquals("Каталог колод: проблема с колодой\nКолода: sr-ru-hand, Deck of Boris\nЧто не так: Другое\n" +
            "Ссылка: https://ankiweb.net/shared/info/1\n\nПоловина карточек пустая", message().getString("text"))
        // Sent, it does not come back.
        openedAgain()
        await("Выбрать колоду из готового каталога")
        assertFalse(shown("Половина карточек пустая"))
    }

    @Test fun aDeckOfOnesOwnIsOfferedAfterItsImportByTheButtonAlone() {
        await("Выбрать колоду из готового каталога")
        choose(null)
        tap("Предпросмотр")
        await("Сохранить колоду")
        session { it.name = "Mine"; it.learned = "fr"; it.translation = "ar" }
        compose.waitForIdle()
        tap("Сохранить колоду")
        inDeck("Предложить эту колоду в каталог")
        tap("Предложить эту колоду в каталог")
        await("Коротко о колоде")
        compose.onNodeWithContentDescription("Назад").performClick()
        inDeck("Предложить эту колоду в каталог")
        tap("Предложить эту колоду в каталог")
        // The languages of the deck are there from the start.
        await("французский")
        assertFalse(shown("Выберите язык"))
        tap("Отправить")
        await("Введите прямую ссылку HTTPS")
        compose.onNodeWithTag("offerLink").performTextReplacement("https://github.com/me/deck")
        assertTrue(FakeServer.of("feedback").isEmpty())
        tap("Отправить")
        assertEquals("Каталог колод: предложена колода\nСсылка: https://github.com/me/deck\nЯзыки: fr → ar", message().getString("text"))
        inDeck("Удалить колоду")
    }

    @Test fun aDeckOfAnyLanguageIsOfferedAndTheLanguageMissingIsNamed() {
        catalogue()
        tap("Предложить колоду")
        await("Предложить можно колоду для любого языка")
        assertEquals("neither language is chosen", 2, compose.onAllNodesWithText("Выберите язык").fetchSemanticsNodes().size)
        compose.onNodeWithTag("offerLink").performTextReplacement("https://github.com/me/deck")
        tap("Отправить")
        await("Не указан язык: Учу, Перевод на")
        language(DeckSide.FROM, "de")
        tap("Отправить")
        await("Не указан язык: Учу")
        assertFalse(shown("Не указан язык: Учу, "))
        language(DeckSide.LEARN, DeckLanguages.OTHER)
        await("Учу: какой язык?")
        tap("Отправить")
        await("Не указан язык: Учу")
        assertTrue(FakeServer.of("feedback").isEmpty())
        compose.onNodeWithTag("otherLanguage:LEARN").performTextReplacement(" Язык   жестов ")
        tap("Отправить")
        assertEquals("Каталог колод: предложена колода\nСсылка: https://github.com/me/deck\nЯзыки: Язык жестов → de", message().getString("text"))
        await("Deck of Ana")
    }

    // Names of languages the oldest Android has too: such a language is found and chosen.
    @Test fun aRareLanguageIsFoundInTheMenuOfAnOffer() {
        catalogue()
        tap("Предложить колоду")
        await("Предложить можно колоду для любого языка")
        compose.onNodeWithTag("language:LEARN").performScrollTo().performClick()
        compose.waitUntil(60_000) { compose.onAllNodesWithTag("language:LEARN:search").fetchSemanticsNodes().size == 1 }
        val line = compose.onNodeWithTag("language:LEARN:search")
        for ((text, tag) in listOf("Чечен" to "ce", "башкир" to "ba", "церковнослав" to "cu", "древнегреч" to "grc", "ελλην" to "el")) {
            line.performTextReplacement(text)
            compose.waitUntil(60_000) { compose.onAllNodesWithTag("language:LEARN:$tag").fetchSemanticsNodes().size == 1 }
            compose.onNodeWithTag("language:LEARN:other").assertIsDisplayed()
        }
        line.performTextReplacement("ъъъ")
        compose.waitUntil(60_000) { compose.onAllNodesWithTag("language:LEARN:none").fetchSemanticsNodes().size == 1 }
        compose.onNodeWithTag("language:LEARN:other").assertIsDisplayed()
        line.performTextReplacement("grc")
        compose.waitUntil(60_000) { compose.onAllNodesWithTag("language:LEARN:grc").fetchSemanticsNodes().size == 1 }
        compose.onNodeWithTag("language:LEARN:grc").performClick()
        await("древнегреческий")
    }

    @Test fun backTakesOneStepThroughEveryViewOfMyDecks() {
        await("Выбрать колоду из готового каталога")
        choose(null)
        tap("Предпросмотр")
        await("Сохранить колоду")
        session { it.name = "Mine"; it.learned = "fr"; it.translation = "ar" }
        compose.waitForIdle()
        tap("Сохранить колоду")
        inDeck("Удалить колоду")
        toDecks()
        for (arrow in listOf(true, false)) {
            fun back(view: String) {
                if (arrow) compose.onNodeWithContentDescription("Назад").performClick()
                else scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                await(view)
            }
            fun deck() { compose.waitUntil(60_000) { compose.onAllNodesWithTag("deck").fetchSemanticsNodes().isNotEmpty() } }
            // The preview, then the fields, then where the file was chosen, without the import.
            fun backFromAFile(deck: String?, from: String) {
                choose(deck)
                tap("Предпросмотр")
                await("Сохранить колоду")
                back("Поменять поля местами")
                back(from)
                session { assertNull(it.job) }
            }
            await("Mine")
            catalogue()
            pick("FROM", "en")
            tapIcon("Сообщить о проблеме", "sr-en-hand")
            await("Проблема с колодой")
            back("Deck of Vera")
            backFromAFile("sr-en-hand", "Deck of Vera")
            assertFalse("at the same filters", shown("Deck of Ana"))
            back("Выбрать колоду из готового каталога")

            tap("Mine")
            inDeck("Предложить эту колоду в каталог")
            tap("Предложить эту колоду в каталог")
            await("Коротко о колоде")
            back("Mine")
            deck()
            compose.onNodeWithTag("deck").performScrollToIndex(0)
            backFromAFile(null, "Добавить слова")
            deck()
            tap("Добавить слова")
            await("Сохранить в колоду")
            back("Mine")
            deck()
            tapIcon("Переименовать")
            compose.waitUntil(60_000) { compose.onAllNodesWithTag("deckName").fetchSemanticsNodes().isNotEmpty() }
            back("Mine")
            deck()
            compose.onNodeWithTag("deckName").assertDoesNotExist()
            back("Выбрать колоду из готового каталога")

            tap("Загрузить колоду из файла")
            await("Скачать и проверить")
            backFromAFile(null, "Скачать и проверить")
            back("Выбрать колоду из готового каталога")

            tap("Создать новый список")
            await("Новый список")
            back("Выбрать колоду из готового каталога")
            backFromAFile(null, "Выбрать колоду из готового каталога")
        }
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(60_000) { scenario!!.state == Lifecycle.State.DESTROYED }
    }

    @Test fun backGoesOnStepByStepWhileADownloadGivenUpHasNotEnded() {
        fun back() = scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        fun toMyDecks(): CountDownLatch {
            val (begun, end) = Pair(CountDownLatch(1), CountDownLatch(1)).also { deaf = it }
            catalogue()
            tap("Скачать и добавить", row("sr-ru-words"))
            assertTrue(begun.await(60, TimeUnit.SECONDS))
            await("Отмена")
            back()
            session { assertTrue(it.busy); assertNotNull(it.browsing) }
            back()
            scenario!!.onActivity { assertFalse(it.isFinishing) }
            session { assertTrue(it.busy); assertNull(it.browsing); assertNull(it.job) }
            return end
        }
        toMyDecks().countDown()
        await("Выбрать колоду из готового каталога")
        session { assertEquals("", it.message); assertNull(it.flag) }
        toMyDecks()
        back()
        compose.waitUntil(60_000) { scenario!!.state == Lifecycle.State.DESTROYED }
    }

    @Test fun backGivesUpTheListOfTheCatalogue() {
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        val get = DictUpdate.get
        DictUpdate.get = { url ->
            asked.countDown()
            answer.await(60, TimeUnit.SECONDS)
            get(url)
        }
        try {
            tap("Выбрать колоду из готового каталога")
            assertTrue(asked.await(60, TimeUnit.SECONDS))
            await("Отмена")
            compose.onNodeWithContentDescription("Назад").performClick()
            await("Выбрать колоду из готового каталога")
            session {
                assertEquals("", it.message)
                assertNull(it.flag)
                assertNull(it.browsing)
            }
        } finally { answer.countDown() }
        catalogue()
    }

    @Test fun backClosesAFormBeforeItDropsAFileThatCouldNotBeRead() {
        catalogue()
        val uri = document("one.txt", "chat\nchien\n".toByteArray())
        session { it.take(DeckInput.Document(uri)) }
        await("Первая строка содержит названия полей")
        tap("Предложить колоду")
        await("Коротко о колоде")
        for ((form, options) in listOf(false to true, false to false)) {
            compose.onNodeWithContentDescription("Назад").performClick()
            compose.waitForIdle()
            assertEquals(form, shown("Коротко о колоде"))
            assertEquals(options, shown("Первая строка содержит названия полей"))
            assertTrue(shown("Deck of Ana"))
        }
    }

    @Test fun theListKeptFromBeforeStandsInForOneThatDoesNotCome() {
        catalogue()
        toDecks()
        DictUpdate.get = { null }
        catalogue()
        assertTrue(shown("Показан тот, что загрузился раньше"))
        toDecks()
        copy.delete()
        tap("Выбрать колоду из готового каталога")
        await("Каталог не загрузился")
    }
}
