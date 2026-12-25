package org.kostja.reci

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect as ScreenRect
import android.os.Bundle
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.kostja.reci.data.*
import org.kostja.reci.ui.*

private val inst = InstrumentationRegistry.getInstrumentation()
private val ctx = inst.targetContext
private const val DECK = "Мои слова"

private fun row(word: String, meaning: String) = SchoolList.Row(word, listOf(meaning), "", "", "", "")
private fun add(rows: List<SchoolList.Row>, name: String = DECK) =
    ImportLibrary(ctx).use { it.commit(name, "sr", "ru", SchoolList.previewOf(rows, name)) }
private fun words(id: String) = ImportLibrary(ctx).use { db -> db.words(id).map { it.word to it.meaning } }
private fun clean() {
    ImportLibrary(ctx).use { db -> db.families().filter { it.name.startsWith(DECK) }.forEach { db.delete(it.id, db.revision) } }
    ListDrafts.delete(ctx, LanguagePair("sr", "ru"))
    Repo.refreshLibrary()
    waitIo()
}

private fun ComposeTestRule.shown(what: SemanticsMatcher) = onAllNodes(what).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
private fun ComposeTestRule.await(text: String) = waitUntil(60_000) { shown(hasText(text, substring = true)) }
private fun ComposeTestRule.gone(what: SemanticsMatcher) = waitUntil(60_000) { !shown(what) }
// A node of an open deck or of a list being made, both lazy: it exists once it is scrolled to.
private fun ComposeTestRule.inDeck(what: SemanticsMatcher): SemanticsNodeInteraction {
    waitUntil(60_000) { runCatching { onNode(hasScrollToIndexAction()).performScrollToNode(what) }.isSuccess }
    return onNode(what)
}
private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)
private fun ComposeTestRule.tap(text: String) {
    val button = hasText(text) and hasClickAction() and isEnabled()
    waitUntil(60_000) { onAllNodes(button).fetchSemanticsNodes().size == 1 }
    onNode(button).tap()
    waitForIdle()
}

// One's own decks and lists in My decks, each changed in its place, as web/tests/ui/decks.test.mjs:
// ./gradlew connectedDebugAndroidTest.
@RunWith(AndroidJUnit4::class)
class MyDecksUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private var scenario: ActivityScenario<ImportActivity>? = null

    @Before fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        clean()
    }
    @After fun close() {
        scenario?.close()
        clean()
    }

    private fun open(name: String = DECK) {
        scenario = ActivityScenario.launch(ImportActivity::class.java)
        compose.tap(name)
        compose.waitUntil(60_000) { compose.shown(hasTestTag("deckTitle") and hasText(name)) }
    }
    private fun session(use: (ImportSession) -> Unit) = scenario!!.onActivity { use(it.onRetainCustomNonConfigurationInstance() as ImportSession) }
    private fun back() {
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }
    private fun word(text: String) = compose.inDeck(hasText(text) and hasClickAction()).tap()
    private fun type(tag: String, text: String) = compose.inDeck(hasTestTag(tag)).performTextReplacement(text)
    private fun saved(text: String = "Изменения сохранены") = compose.await(text)
    // In a question over the screen.
    private fun answer(question: String, yes: Boolean, button: String) {
        compose.await(question)
        compose.onNode(hasText(if (yes) button else "Отмена") and hasClickAction() and hasAnyAncestor(isDialog())).tap()
        compose.gone(isDialog())
    }

    @Test fun aWordIsCorrectedInItsPlaceAndKeepsItsProgressAndStar() {
        val id = add(listOf(row("kuca", "дом"), row("voda", "вода")))
        val card = ImportLibrary(ctx).use { db ->
            db.words(id).first().id.also { db.update(it, Progress(), Progress(fav = true, seen = 3)) }
        }
        open()
        // What a screen reader hears of a word, and of the pencil.
        compose.inDeck(hasTestTag("word:$card")).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher("told as a change") { it.config[SemanticsActions.OnClick].label == "Изменить" })
        compose.onNodeWithContentDescription("Переименовать").assertHasClickAction()
        word("kuca")
        type("editWord", "")
        compose.tap("Сохранить")
        compose.await("Впишите и слово, и перевод")
        type("editWord", "кућа")
        compose.tap("Сохранить")
        saved()
        compose.gone(hasTestTag("editor"))
        assertEquals(listOf("кућа" to "дом", "voda" to "вода"), words(id))
        ImportLibrary(ctx).use { db ->
            val kept = db.cards("sr").single { it.id == card }.progress!!
            assertEquals(true to 3, kept.fav to kept.seen)
        }
    }

    @Test fun aCorrectionNotSavedIsNotLostWithoutAQuestion() {
        val id = add(listOf(row("kuca", "дом"), row("voda", "вода")))
        val question = "Исправление не сохранено. Закрыть без него?"
        open()
        word("kuca")
        type("editMeaning", "здание")
        word("voda")
        answer(question, false, "Закрыть")
        compose.inDeck(hasTestTag("editMeaning")).assert(hasText("здание"))
        back()
        answer(question, true, "Закрыть")
        compose.gone(hasTestTag("editor"))
        assertTrue("still in the deck", compose.shown(hasTestTag("deckTitle")))
        // An editor with nothing typed closes at once.
        word("kuca")
        compose.inDeck(hasTestTag("editor"))
        back()
        compose.gone(hasTestTag("editor"))
        compose.onNodeWithTag("deck").performScrollToIndex(0)
        compose.onNodeWithContentDescription("Переименовать").tap()
        type("deckName", "$DECK 2")
        back()
        answer(question, true, "Закрыть")
        back()
        compose.await("Создать новый список")
        assertEquals(listOf("kuca" to "дом", "voda" to "вода"), words(id))
    }

    @Test fun aWordIsRemovedAfterAQuestionThatTellsWhatGoesWithItAndTheLastOneStays() {
        val id = add(listOf(row("кућа", "дом"), row("вода", "вода"), row("хлеб", "хлеб")))
        ImportLibrary(ctx).use { db -> db.update(db.words(id).first().id, Progress(), Progress(fav = true)) }
        open()
        val lost = "Прогресс и звезда этого слова пропадут."
        for ((text, starred) in listOf("кућа" to true, "вода" to false)) {
            word(text)
            compose.inDeck(hasTestTag("editor"))
            compose.tap("Убрать")
            compose.await("Убрать «$text» из колоды?")
            assertEquals(text, starred, compose.shown(hasText(lost, substring = true)))
            answer("Убрать «$text» из колоды?", true, "Убрать")
            saved()
            compose.gone(hasTestTag("editor"))
        }
        assertEquals(listOf("хлеб" to "хлеб"), words(id))
        word("хлеб")
        compose.inDeck(hasTestTag("editor"))
        compose.tap("Убрать")
        compose.await("В колоде должно остаться хотя бы одно слово")
        assertFalse(compose.shown(isDialog()))
        assertEquals(1, words(id).size)
    }

    @Test fun wordsAreAddedToADeckAsToANewListAndOneItHasIsNotAddedTwice() {
        val id = add(listOf(row("кућа", "дом")))
        open()
        compose.tap("Добавить слова")
        compose.inDeck(hasText("Сохранить в колоду"))
        compose.inDeck(hasText(DECK))
        compose.onNodeWithText("Название списка").assertDoesNotExist()
        compose.inDeck(hasText("Слова")).performTextReplacement("kuća – здание")
        compose.inDeck(hasText("Сохранить в колоду")).tap()
        compose.await("Уже есть в колоде: 1")
        compose.inDeck(hasText("Слова")).performTextReplacement("pospanko – соня")
        // A step back keeps what is written, apart from the draft of a new list.
        back()
        compose.waitUntil(60_000) { compose.shown(hasTestTag("deckTitle")) }
        back()
        compose.tap("Создать новый список")
        compose.await("Новый список")
        assertFalse(compose.shown(hasText("pospanko", substring = true)))
        back()
        compose.tap(DECK)
        compose.tap("Добавить слова")
        compose.inDeck(hasText("pospanko – соня"))
        compose.inDeck(hasText("Сохранить в колоду")).tap()
        saved("Добавлено слов: 1")
        compose.waitUntil(60_000) { compose.shown(hasTestTag("deckTitle")) }
        assertEquals(listOf("кућа" to "дом", "pospanko" to "соня"), words(id))
        session { assertNull(it.draft) }
        compose.tap("Добавить слова")
        compose.inDeck(hasText("Сохранить в колоду"))
        assertFalse(compose.shown(hasText("pospanko", substring = true)))
    }

    @Test fun theScreenIsNotLeftWithWordsNotAddedWithoutAQuestion() {
        add(listOf(row("кућа", "дом")))
        open()
        compose.tap("Добавить слова")
        compose.inDeck(hasText("Сохранить в колоду"))
        compose.inDeck(hasText("Слова")).performTextReplacement("pospanko – соня")
        for (yes in listOf(false, true)) {
            if (!yes) repeat(2) { back() }
            compose.await("Создать новый список")
            back()
            answer("Слова не добавлены. Закрыть и потерять их?", yes, "Закрыть")
        }
        compose.waitUntil(60_000) { scenario!!.state == Lifecycle.State.DESTROYED }
    }

    @Test fun theLanguagesStandInOneRowAndTheOneOfTheOtherSideTradesPlaces() {
        val id = add(listOf(row("кућа", "дом")))
        open()
        val (learn, from) = listOf("LEARN", "FROM").map { compose.onNodeWithTag("language:$it").getUnclippedBoundsInRoot() }
        assertTrue("$learn | $from", learn.top == from.top && learn.right < from.left)
        fun pick(side: String, tag: String, pair: Pair<String, String>) {
            compose.onNodeWithTag("language:$side").tap()
            compose.waitUntil(60_000) { compose.shown(hasTestTag("language:$side:rows")) }
            compose.onNodeWithTag("language:$side:rows").performScrollToNode(hasTestTag("language:$side:$tag"))
            compose.onNodeWithTag("language:$side:$tag").tap()
            compose.gone(hasTestTag("language:$side:menu"))
            compose.waitUntil(60_000) { ImportLibrary(ctx).use { db -> db.families().single { it.id == id }.let { it.learned to it.translation } } == pair }
            saved()
        }
        pick("LEARN", "ru", "ru" to "sr")
        pick("FROM", "de", "ru" to "de")
    }

    // The launcher icon finishes the screen without a question.
    @Test fun aCorrectionBegunIsThereAgainAfterTheScreenIsFinished() {
        val id = add(listOf(row("kuca", "дом"), row("voda", "вода")))
        fun openedAgain() {
            scenario!!.close()
            // As the app opens it. Launched by its class alone it gets an action, which it takes for a file.
            scenario = ActivityScenario.launch(Intent(ctx, ImportActivity::class.java))
        }
        open()
        word("kuca")
        type("editMeaning", "здание")
        openedAgain()
        compose.inDeck(hasTestTag("editMeaning")).assert(hasText("здание"))
        assertEquals(listOf("kuca" to "дом", "voda" to "вода"), words(id))
        compose.tap("Сохранить")
        saved()
        assertEquals(listOf("kuca" to "здание", "voda" to "вода"), words(id))
        // Saved, it does not come back.
        openedAgain()
        compose.await("Создать новый список")
    }

    @Test fun wordsFoundInTheSearchBecomeAListByWayOfTheFavouritesWhichAreThenCleared() {
        Repo.resetAll()
        waitIo()
        val picked = listOf("кућа", "пас")
        fun app(route: String? = null) =
            ActivityScenario.launch<AppActivity>(Intent(ctx, AppActivity::class.java).putExtra(AppActivity.EXTRA_ROUTE, route))
        app().use {
            compose.awaitCard()
            compose.onNodeWithContentDescription("Поиск").tap()
            for (word in picked) {
                compose.awaitSearch()
                compose.onNode(hasSetTextAction()).performTextReplacement(word)
                compose.clickResult(hasText(word) and !hasSetTextAction())
                compose.waitUntil(60_000) { compose.shown(hasContentDescription("Избранное")) }
                compose.onNodeWithContentDescription("Избранное").assertIsOff().tap()
                compose.onNodeWithContentDescription("Избранное").assertIsOn()
                compose.onNodeWithContentDescription("Назад").tap()
                compose.waitForIdle()
            }
        }
        scenario = ActivityScenario.launch(ImportActivity::class.java)
        compose.tap("Создать новый список")
        compose.inDeck(hasText("Название списка")).performTextReplacement(DECK)
        compose.inDeck(hasText("Добавить избранное")).tap()
        compose.inDeck(hasText("Слов: 2"))
        compose.inDeck(hasText("Сохранить список")).tap()
        compose.waitUntil(60_000) { compose.shown(hasTestTag("deckTitle") and hasText(DECK)) }
        val id = ImportLibrary(ctx).use { db -> db.families().single { it.name == DECK }.id }
        val list = words(id)
        assertEquals(picked, list.map { it.first }.sorted())
        scenario!!.close()

        app("favorites").use {
            compose.await("Избранное · 2")
            for (yes in listOf(false, true)) {
                compose.tap("Очистить")
                answer("Убрать из избранного 2 карточки?", yes, "Очистить")
            }
            compose.await("Избранное · 0")
            compose.gone(hasTestTag("clearFav"))
        }
        assertEquals(emptyList<String>(), Repo.words.filter(Repo::starred).map { it.key })
        assertEquals(list, words(id))
    }

    // Where the system has the keyboard on the screen, or null.
    private fun keyboard(): ScreenRect? = inst.uiAutomation.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        ?.let { w -> ScreenRect().also(w::getBoundsInScreen) }?.takeIf { !it.isEmpty }

    @Test fun theLanguagesAreSearchedOverTheKeyboard() {
        val id = add(listOf(row("кућа", "дом")))
        open()
        val automation = inst.uiAutomation
        val flags = automation.serviceInfo.flags
        automation.serviceInfo = automation.serviceInfo.apply { this.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        try {
            compose.onNodeWithTag("language:LEARN").tap()
            compose.waitUntil(60_000) { compose.shown(hasTestTag("language:LEARN:search")) }
            compose.waitForIdle()
            assertNull("the list is seen first", keyboard())
            compose.onNodeWithTag("language:LEARN:search").performClick()
            fun box(tag: String) = compose.onNodeWithTag("language:LEARN:$tag", useUnmergedTree = true).fetchSemanticsNode()
                .let { it.positionOnScreen.y to it.positionOnScreen.y + it.size.height }
            fun state() = "keyboard ${keyboard()}, box ${box("menu")}, line ${box("search")}, list ${box("rows")}, field ${box("field")}"
            val row = 44 * ctx.resources.displayMetrics.density
            try {
                compose.waitUntil(30_000) {
                    val top = keyboard()?.top ?: return@waitUntil false
                    box("menu").second <= top && box("rows").let { it.second - it.first } >= row &&
                        kotlin.math.abs(box("menu").first - box("field").first) < 2
                }
            } catch (e: ComposeTimeoutException) {
                throw AssertionError(state(), e)
            }
            compose.onNodeWithTag("language:LEARN:search").performTextReplacement("немец")
            compose.waitUntil(60_000) { compose.shown(hasTestTag("language:LEARN:de")) }
            assertTrue(state(), box("de").second <= keyboard()!!.top)
            compose.onNodeWithTag("language:LEARN:de").performClick()
            saved()
            compose.waitUntil(30_000) { keyboard() == null }
            assertEquals("de", ImportLibrary(ctx).use { db -> db.families().single { it.id == id }.learned })
        } finally {
            automation.serviceInfo = automation.serviceInfo.apply { this.flags = flags }
        }
    }

    @Test fun aNameIsTypedOverInItsPlace() {
        val id = add(listOf(row("кућа", "дом")))
        open()
        compose.onNodeWithContentDescription("Переименовать").tap()
        type("deckName", "  ")
        compose.onNodeWithContentDescription("Сохранить").tap()
        compose.await("Введите название колоды")
        type("deckName", "$DECK к пятнице ")
        compose.onNodeWithTag("deckName").performImeAction()
        saved()
        compose.waitUntil(60_000) { compose.shown(hasTestTag("deckTitle") and hasText("$DECK к пятнице")) }
        assertEquals("$DECK к пятнице", ImportLibrary(ctx).use { db -> db.families().single { it.id == id }.name })
    }

    @Test fun aLongDeckIsDrawnInPortionsIsSearchedAndStaysInItsPlaceAfterACorrection() {
        val id = add(List(2 * PORTION + 1) { i -> row("reč$i", "слово $i") })
        open()
        compose.inDeck(hasText("Показать ещё: $PORTION")).tap()
        compose.inDeck(hasText("Показать ещё: 1"))
        word("reč${PORTION + 20}")
        type("editMeaning", "исправлено")
        compose.tap("Сохранить")
        saved()
        compose.waitUntil(60_000) { compose.shown(hasText("исправлено")) }
        assertFalse("not at the top again", compose.shown(hasTestTag("deckTitle")))
        assertEquals("исправлено", words(id)[PORTION + 20].second)
        type("findWord", "реч100")
        compose.gone(hasText("reč1"))
        compose.inDeck(hasText("reč100")).assertExists()
        type("findWord", "слово 77")
        compose.inDeck(hasText("reč77")).assertExists()
        type("findWord", "нет такого")
        compose.await("Ничего не найдено")
    }

    @Test fun whatIsTypedStaysWhenTheScreenTurnsAndWhenTheProcessEnds() {
        val id = add(List(PORTION + 1) { i -> row("reč$i", "слово $i") })
        open()
        type("findWord", "слово 7")
        word("reč7")
        type("editMeaning", "семь")
        compose.onNodeWithTag("deck").performScrollToIndex(0)
        session { it.rename() }
        type("deckName", "$DECK 2")
        fun check(s: ImportSession) {
            assertEquals(MyDecks.DECK, s.view)
            assertEquals(listOf(id, "слово 7", "$DECK 2"), listOf(s.deck!!.family.id, s.query, s.renaming!!.text.toString()))
            assertEquals(listOf(null, "семь"), s.edit!!.let { listOf(it.typedWord, it.typedMeaning) })
        }
        scenario!!.recreate()
        compose.inDeck(hasTestTag("editMeaning")).assert(hasText("семь"))
        session(::check)
        // Only the saved state is left after the end of the process.
        val state = Bundle()
        // Not by the activity: it would take itself for stopped and draw nothing more.
        session { it.save(state) }
        fun startedAgain(state: Bundle, check: (ImportSession) -> Unit) {
            lateinit var s: ImportSession
            inst.runOnMainSync { s = ImportSession(ctx, ImportCoordinator(ctx)).also { it.start(null, state) } }
            try {
                compose.waitUntil(60_000) { !s.busy }
                check(s)
            } finally { inst.runOnMainSync { s.close() } }
        }
        startedAgain(state, ::check)

        session { it.endEdit(); it.openList() }
        compose.inDeck(hasText("Сохранить в колоду"))
        compose.inDeck(hasText("Слова")).performTextReplacement("pospanko – соня")
        val adding = Bundle()
        scenario!!.onActivity { inst.callActivityOnSaveInstanceState(it, adding) }
        scenario!!.close()
        startedAgain(adding) { s ->
            assertEquals(MyDecks.LIST, s.view)
            assertEquals(id to "pospanko – соня", s.draft!!.let { it.deck to it.text })
        }
        // Deleted meanwhile: the decks are shown, and nothing of it is written anywhere.
        ImportLibrary(ctx).use { it.delete(id, it.revision) }
        startedAgain(adding) { s ->
            assertEquals(MyDecks.DECKS, s.view)
            assertNull(s.deck)
            assertNull(s.draft)
        }
    }
}

// The views of My decks on the screens they must fit: a small phone, large letters, a tablet.
@RunWith(AndroidJUnit4::class)
class MyDecksFitTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var session: ImportSession

    @Before fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        clean()
        add(listOf(row("кућа", "дом"), row("вода", "вода")), "$DECK с очень длинным названием, которому мало одной строки")
        inst.runOnMainSync { session = ImportSession(ctx, ImportCoordinator(ctx)).also { it.start(null, null) } }
    }
    @After fun close() {
        inst.runOnMainSync { session.close() }
        clean()
    }

    private fun show(width: Int, height: Int, scale: Float) {
        compose.setContent {
            val conf = Configuration(LocalConfiguration.current).apply {
                screenWidthDp = width
                screenHeightDp = height
                smallestScreenWidthDp = minOf(width, height)
            }
            CompositionLocalProvider(LocalConfiguration provides conf, LocalDensity provides Density(LocalDensity.current.density, scale)) {
                ReciTheme { Box(Modifier.requiredSize(width.dp, height.dp).testTag("screen")) { ImportScreen(session, {}, {}, {}, {}) } }
            }
        }
        compose.waitUntil(60_000) { !session.busy && compose.shown(hasTestTag("fromCatalogue")) }
    }

    private fun fits(node: SemanticsNodeInteraction, what: String) {
        val screen = compose.onNodeWithTag("screen").getUnclippedBoundsInRoot()
        val at = node.getUnclippedBoundsInRoot()
        assertTrue("$what: $at in $screen", at.left >= screen.left && at.right <= screen.right && at.right > at.left)
    }

    private fun check(width: Int, height: Int, scale: Float) {
        show(width, height, scale)
        val plates = listOf("newList", "fromFile", "fromCatalogue")
        for (tag in plates) fits(compose.onNodeWithTag(tag).performScrollTo(), tag)
        val heights = plates.map { tag -> compose.onNodeWithTag(tag).getUnclippedBoundsInRoot().let { (it.bottom - it.top).value } }
        assertTrue("plates of one height: $heights", heights.max() - heights.min() <= 1 && heights.min() >= 63)
        compose.runOnIdle { session.openFamily(session.families.single { it.name.startsWith(DECK) }) }
        compose.waitUntil(60_000) { compose.shown(hasTestTag("deckTitle")) }
        for (what in listOf(hasTestTag("deckTitle"), hasContentDescription("Переименовать"), hasTestTag("language:LEARN"), hasTestTag("language:FROM"),
            hasText("Добавить слова") and hasClickAction(), hasText("Удалить колоду"))) fits(compose.inDeck(what), what.description)
        val name = compose.inDeck(hasTestTag("deckTitle")).getUnclippedBoundsInRoot()
        val pencil = compose.onNodeWithContentDescription("Переименовать").getUnclippedBoundsInRoot()
        assertTrue("$name | $pencil", name.right <= pencil.left && pencil.right - pencil.left >= 47.dp)
        // At the first line of a name of several lines.
        assertTrue("$name | $pencil", pencil.top <= name.top && pencil.bottom > name.top)
        compose.inDeck(hasText("кућа") and hasClickAction()).tap()
        compose.inDeck(hasTestTag("editor"))
        for (what in listOf(hasTestTag("editWord"), hasTestTag("editMeaning"), hasText("Сохранить"), hasText("Отмена"), hasText("Убрать")))
            fits(compose.onNode(what), what.description)
        compose.runOnIdle { session.endEdit(); session.openList() }
        compose.inDeck(hasText("Сохранить в колоду"))
        compose.runOnIdle { session.back(); session.openForm(CatalogueForm.Offer("", "", "")) }
        compose.await("Коротко о колоде")
        for (side in DeckSide.entries) fits(compose.onNodeWithTag("language:$side").performScrollTo(), "$side")
    }

    @Test fun aSmallPhone() = check(320, 568, 1f)
    @Test fun aSmallPhoneWithLargeLetters() = check(320, 568, 2f)
    @Test fun aTablet() = check(800, 1280, 1.3f)
}
