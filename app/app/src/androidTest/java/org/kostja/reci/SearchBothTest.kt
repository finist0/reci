package org.kostja.reci

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.AnkiMapping
import org.kostja.reci.data.AnkiReader
import org.kostja.reci.data.AnkiText
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.OtherDecks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.FOUND
import org.kostja.reci.ui.KeyboardLanguage
import org.kostja.reci.ui.WordCards
import org.kostja.reci.ui.AppActivity

// The search over the deck learned and the deck of the two languages the other way round, the
// marks of what was searched on the card it opens, and the look of the search screen: no tick on
// a chip, arrows at the middle of the letters, one alphabet of letters. The counterpart of
// web/tests/ui/search-both.test.mjs. Run: ./gradlew connectedDebugAndroidTest
// -Pandroid.testInstrumentationRunnerArguments.class=org.kostja.reci.SearchBothTest
@RunWith(AndroidJUnit4::class)
class SearchBothTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var activity: ActivityScenario<AppActivity>

    @Before
    fun fresh() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        // The keyboard of the emulator is of no known language unless a test says.
        KeyboardLanguage.source = { "" }
        KeyboardLanguage.last = ""
        activity = ActivityScenario.launch(AppActivity::class.java)
        compose.awaitCard()
    }

    @After
    fun close() = activity.close()

    private fun openSearch() {
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.awaitSearch()
        compose.waitForIdle()
    }

    private val field get() = compose.onNode(hasSetTextAction())

    private fun type(text: String) {
        field.performTextInput(text)
        compose.awaitFound()
    }

    private fun exists(text: String, substring: Boolean = false) =
        compose.onAllNodesWithText(text, substring = substring, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    // The words of the rows of the hits.
    private fun words(): List<String> = compose.onAllNodesWithTag("hitWord", useUnmergedTree = true).fetchSemanticsNodes()
        .map { n -> n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty() }

    // The word of a row, not the field or a translation, which may hold the same text.
    private fun openRow(text: String) = compose.clickResult(hasTestTag("hitWord") and hasText(text))

    // The menu is a window of its own: its items come a frame or more after the tap.
    private fun openPairs() {
        compose.onNodeWithTag("searchPair").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("searchPair:sr-ru").fetchSemanticsNodes().isNotEmpty() }
    }

    // The whole texts that have a mark.
    private fun markedTexts(): List<String> = compose.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes()
        .flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty() }
        .filter { a -> a.getStringAnnotations(FOUND, 0, a.length).isNotEmpty() }
        .map { it.text }

    private val chip get() = compose.onNodeWithContentDescription("Перевод: искать и в переводах, примерах и тексте статей")

    // The stretches of text marked as found.
    private fun marked(): List<String> = compose.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes()
        .flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty() }
        .flatMap { a -> a.getStringAnnotations(FOUND, 0, a.length).map { a.text.substring(it.start, it.end) } }

    // The card or the topic opened from the search, once marked: the rows of the search have
    // marks of their own, and are gone first.
    private fun awaitMarks() = compose.waitUntil(10_000) { words().isEmpty() && marked().isNotEmpty() }

    // The marks of the row of a word: those of its headword, those of its translation.
    private fun rowMarks(word: String): Pair<List<String>, List<String>> {
        val head = compose.onAllNodes(hasTestTag("hitWord") and hasText(word), useUnmergedTree = true)[0].fetchSemanticsNode()
        // The row is the node that opens the card; its other texts are the translation and the level.
        var row = head
        while (row.config.getOrNull(SemanticsActions.OnClick) == null) row = row.parent!!
        fun all(n: androidx.compose.ui.semantics.SemanticsNode): List<androidx.compose.ui.semantics.SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }
        fun marks(n: androidx.compose.ui.semantics.SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text).orEmpty()
            .flatMap { a -> a.getStringAnnotations(FOUND, 0, a.length).map { a.text.substring(it.start, it.end) } }
        return marks(head) to all(row).filter { it.id != head.id }.flatMap { marks(it) }
    }

    // What is typed is marked in the rows found as on the cards they open: a headword by its
    // start, a translation in its language, only in the direction searched.
    @Test
    fun theRowsFoundMarkWhatIsTypedAsTheCardsDo() {
        openSearch()
        type("дом")
        compose.waitUntil(20_000) { exists("ru → sr") }
        assertEquals(listOf("дом"), rowMarks("дом").first)
        // Russian only, with «Перевод»: кућа, found by its translation, is marked there, not in
        // its headword.
        compose.onNodeWithContentDescription("Русский → Сербский").performClick()
        chip.performScrollTo().performClick()
        field.performTextClearance()
        field.performTextInput("дом")
        compose.scrollToResult(hasTestTag("hitWord") and hasText("кућа"))
        val (head, sub) = rowMarks("кућа")
        assertEquals(emptyList<String>(), head)
        assertTrue(sub.toString(), sub.isNotEmpty() && sub.all { plain(it) == "дом" })
    }

    @Test
    fun aRussianWordFindsTheCardOfTheRussianDeckWhichOpensForALookOnly() {
        openSearch()
        type("помощь")
        compose.waitUntil(20_000) { exists("ru → sr") }
        // The row of ru-sr shows помоћ as its translation; no row has it as its word.
        assertTrue("no Serbian card by its translation without «Перевод»", "помоћ" !in words())
        openRow("помощь")
        awaitMarks()
        assertTrue(exists("ru → sr"))
        assertTrue("no answers on a card only looked at", !exists("Знаю"))
        assertTrue("no star on a card only looked at", compose.onAllNodesWithContentDescription("Избранное").fetchSemanticsNodes().isEmpty())
        assertEquals("sr-ru", Prefs.deck)
        assertTrue(marked().toString(), marked().isNotEmpty() && marked().all { it == "по́мощь" || it == "помощь" })
        // Away from the search, the deck searched along goes.
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(10_000) { OtherDecks.held("ru-sr") == null }
        assertNull(OtherDecks.held("ru-sr"))
    }

    @Test
    fun theDirectionOfTheDeckLearnedLooksInItAloneTheOtherOneInBoth() {
        openSearch()
        chip.performScrollTo().performClick()
        // The Russian card is found by its Serbian translation while both directions are searched.
        field.performTextInput("помоћ")
        compose.waitUntil(30_000) { "помощь" in words() }
        compose.onNodeWithContentDescription("Сербский → Русский").performClick()
        compose.waitUntil(30_000) { "помоћ" in words() && "помощь" !in words() }
        // Russian to Serbian: the card of the dictionary of that direction, and the user's own
        // by its translation.
        compose.onNodeWithContentDescription("Русский → Сербский").performClick()
        field.performTextClearance()
        field.performTextInput("помощь")
        compose.waitUntil(30_000) { "помощь" in words() && "помоћ" in words() }
    }

    // With the list the app carries, not that of the unit tests.
    @Test
    fun anIjekavianSpellingFindsTheEkavianCard() {
        openSearch()
        type("vrijeme")
        compose.waitUntil(30_000) { "време" in words() }
    }

    @Test
    fun aCardImportedForThePairPickedIsFoundAndOpenedForALookOnly() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val rows = "#columns:Word\tMeaning\tExample\nšljokica\ta sequin\tHaljina i resica.\nresica\ta tassel\t\n"
        val cards = AnkiReader.map(AnkiText.read(rows.toByteArray()), mapOf("Text" to AnkiMapping(0, 1, 2)))
        val families = ImportLibrary(ctx).use { lib -> listOf("en", "de").map { lib.commit("Mine", "sr", it, cards) } }
        try {
            openSearch()
            openPairs()
            compose.onNodeWithTag("searchPair:sr-en").performClick()
            compose.waitUntil(10_000) { Prefs.searchPair == "sr-en" }
            compose.waitForIdle()
            type("шљокица")
            compose.waitUntil(30_000) { "šljokica" in words() }
            assertEquals("the card of the pair picked alone", listOf("šljokica"), words().filter { it == "šljokica" })
            openRow("šljokica")
            compose.waitUntil(30_000) { exists("a sequin") && words().isEmpty() }
            assertTrue("no answers on a card only looked at", !exists("Знаю"))
            // A word of its example opens the card of its own deck, for a look too.
            val example = compose.onNodeWithText("Haljina i resica.", useUnmergedTree = true)
            compose.waitUntil(10_000) { example.fetchSemanticsNode().config.getOrNull(WordCards).orEmpty().isNotEmpty() }
            val at = ArrayList<TextLayoutResult>().also { example.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(it) }[0]
                .getBoundingBox("Haljina i res".length).center
            example.performTouchInput { click(at) }
            compose.waitUntil(10_000) { exists("a tassel") }
            assertTrue(exists("sr → en"))
            assertTrue("no answers on a card only looked at", !exists("Знаю"))
            assertEquals("the deck learned stays", "sr-ru", Prefs.deck)
        } finally {
            ImportLibrary(ctx).use { lib -> for (f in families) lib.delete(f, lib.revision) }
        }
    }

    @Test
    fun anotherPairOfLanguagesIsSearchedWithoutChangingTheDeckLearned() {
        openSearch()
        openPairs()
        for (id in listOf("sr-ru", "sr-en", "ru-sr")) compose.onNodeWithTag("searchPair:$id").assertExists()
        compose.onNodeWithTag("searchPair:ru-en").performClick()
        compose.waitUntil(10_000) { Prefs.searchPair == "ru-en" }
        compose.waitForIdle()
        compose.onNodeWithTag("letters:кириллица").assertExists()
        // Its own direction looks in that deck alone; a card of it is only looked at.
        compose.onNodeWithContentDescription("Русский → Английский").performClick()
        field.performTextInput("помощь")
        compose.waitUntil(30_000) { "помощь" in words() }
        assertTrue(exists("ru → en"))
        openRow("помощь")
        awaitMarks()
        assertTrue("no answers on a card only looked at", !exists("Знаю"))
        assertEquals("the deck learned stays", "sr-ru", Prefs.deck)
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        // The deck learned is no choice of a pair: the search follows it again.
        openPairs()
        compose.onNodeWithTag("searchPair:sr-ru").performClick()
        compose.waitUntil(10_000) { Prefs.searchPair == null }
        compose.waitUntil(10_000) { OtherDecks.held("ru-en") == null }
    }

    @Test
    fun aCardOfTheRussianDeckIsReportedAsACardOfThatDeck() {
        openSearch()
        type("помощь")
        compose.waitUntil(20_000) { exists("ru → sr") }
        openRow("помощь")
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("Сообщить об ошибке").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithContentDescription("Сообщить об ошибке")[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Перевод").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("comment").performTextInput("перевод неполный")
        compose.onNodeWithText("Отправить").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(10_000) { FakeServer.of("feedback").isNotEmpty() }
        val m = FakeServer.of("feedback")[0]
        assertEquals("помощь", m.getJSONObject("card").getString("key"))
        assertEquals("the card of ru-sr", "ru-sr", m.getJSONObject("card").getString("deck"))
        assertEquals("sent from sr-ru", "sr-ru", m.getJSONObject("env").getString("deck"))
        assertEquals("sr-ru", Prefs.deck)
    }

    @Test
    fun aSerbianCardOpenedFromTheSearchMarksWhatWasSearchedAsTheSearchFoldsIt() {
        openSearch()
        type("kuc")
        compose.onNodeWithContentDescription("Перевод: искать и в переводах, примерах и тексте статей").performScrollTo().performClick()
        compose.waitUntil(30_000) { exists("кућа") }
        openRow("кућа")
        awaitMarks()
        val marks = marked()
        assertTrue(marks.toString(), marks.size >= 2)
        for (m in marks) {
            val plain = java.text.Normalizer.normalize(m, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()
            assertTrue(marks.toString(), plain.matches(Regex("ку[ћч]|ku[cćč]")))
        }
    }

    @Test
    fun oneLetterMarksOnlyTheHeadword() {
        openSearch()
        type("к")
        compose.waitUntil(10_000) { exists("ко") }
        openRow("ко")
        awaitMarks()
        assertEquals(listOf("к"), marked().map { it.lowercase() }.distinct())
        // In the headword, and in no other text of the card, which has many a word with к.
        assertEquals(listOf("ко"), markedTexts().map { plain(it) }.distinct())
    }

    @Test
    fun aCardMarksWhatWasSearchedOnlyInTheLanguageAndTheDirectionSearched() {
        openSearch()
        chip.performScrollTo().performClick()
        // Plain Latin finds Serbian only: the Russian домашний of домаћи is not marked, though
        // it starts with the same letters read as Serbian. The text of both decks is folded on
        // this first search of it: the count may take a while, the row of the headword not.
        field.performTextInput("doma")
        compose.waitUntil(30_000) { "домаћи" in words() }
        openRow("домаћи")
        awaitMarks()
        assertTrue(markedTexts().toString(), markedTexts().any { plain(it).startsWith("домаћи") })
        assertTrue(markedTexts().toString(), markedTexts().none { "домашн" in plain(it) })
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.awaitSearch()
        // Russian to Serbian: the Serbian card found by its translation is marked in its
        // translations, not in its headword.
        compose.onNodeWithContentDescription("Русский → Сербский").performClick()
        field.performTextClearance()
        field.performTextInput("дом")
        openRow("кућа")
        awaitMarks()
        assertTrue(marked().toString(), marked().all { plain(it) == "дом" })
        assertTrue(markedTexts().toString(), markedTexts().none { plain(it) == "кућа" })
    }

    @Test
    fun aTopicOpenedFromTheSearchMarksItsTitleAndTheCellsOfItsTables() {
        openSearch()
        type("падеж")
        compose.scrollToResult(hasText("Падежи: обзор"))
        // The row is marked as the topic is once opened.
        assertTrue("the row: ${markedTexts()}", "Падежи: обзор" in markedTexts())
        compose.clickResult(hasText("Падежи: обзор"))
        awaitMarks()
        assertTrue("the title: ${markedTexts()}", "Падежи: обзор" in markedTexts())
        activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.awaitSearch()
        // A Serbian word of a table, typed plain, with «Перевод».
        chip.performScrollTo().performClick()
        field.performTextClearance()
        field.performTextInput("srbij")
        compose.clickResult(hasText("Падежи: обзор"))
        awaitMarks()
        assertTrue(marked().toString(), marked().all { it.matches(Regex("Србиј|Srbij")) })
        assertTrue("the title is not marked: ${markedTexts()}", "Падежи: обзор" !in markedTexts())
    }

    @Test
    fun nothingFoundIsNotToldWhileTheCardsOfTheDeckSearchedAlongAreOnTheirWay() {
        // The cards of ru-sr come only when the test lets them.
        val gate = java.util.concurrent.CountDownLatch(1)
        OtherDecks.io.execute { gate.await() }
        try {
            openSearch()
            // Only the deck searched along has the Russian word.
            field.performTextInput("помощь")
            holds("told before the cards came", 2_000) {
                // The line is told after a pause on the clock of Compose, which stands still by itself.
                compose.mainClock.advanceTimeBy(100)
                compose.waitForIdle()
                compose.searchLive().isEmpty()
            }
        } finally {
            gate.countDown()
        }
        compose.waitUntil(20_000) { compose.searchLive().isNotEmpty() }
        assertTrue(compose.searchLive(), compose.searchLive().startsWith("Найдено: "))
        assertTrue(exists("ru → sr"))
    }

    private fun plain(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()

    @Test
    fun aTranslationFoundIsMarkedInTheTranslations() {
        openSearch()
        type("дом")
        compose.onNodeWithContentDescription("Перевод: искать и в переводах, примерах и тексте статей").performScrollTo().performClick()
        openRow("кућа")
        awaitMarks()
        assertTrue(marked().toString(), marked().any { plain(it) == "дом" })
    }

    @Test
    fun aCardOpenedFromTheMarkedCardMarksNothing() {
        openSearch()
        type("кућ")
        compose.waitUntil(10_000) { "кућа" in words() }
        openRow("кућа")
        awaitMarks()
        // Its synonym дом opens its own card, which is no longer the one searched.
        val link = compose.onAllNodes(SemanticsMatcher("дом ›") { n ->
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { plain(it.text) == "дом ›" }
        }, useUnmergedTree = true)
        link[0].performScrollTo().performClick()
        compose.waitUntil(10_000) { marked().isEmpty() }
        compose.waitForIdle()
        assertEquals(emptyList<String>(), marked())
        assertTrue("on the card of дом", compose.onAllNodes(SemanticsMatcher("до") { n ->
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { plain(it.text) == "дом" }
        }, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun anArticleOrATopicOpenedFromTheSearchMarksWhatWasSearched() {
        openSearch()
        type("падеж")
        // The Russian article of sr-ru on cases; the field holds падеж in small letters.
        compose.waitUntil(10_000) { exists("Падеж", substring = true) }
        compose.onAllNodesWithText("Падеж", substring = true, useUnmergedTree = true)[0].performClick()
        awaitMarks()
        assertTrue(marked().toString(), marked().all { plain(it) == "падеж" })
    }

    @Test
    fun noChipHasATickTheTranslationChipLooksAsTheOthers() {
        openSearch()
        val chip = compose.onNodeWithContentDescription("Перевод: искать и в переводах, примерах и тексте статей")
        val off = chip.getUnclippedBoundsInRoot()
        chip.performClick()
        compose.waitForIdle()
        val on = chip.getUnclippedBoundsInRoot()
        assertEquals("the chip grows no tick", off.right - off.left, on.right - on.left)
    }

    @Test
    fun theLettersShowTheAlphabetOfTheLastLetterTypedElseOfTheKeyboard() {
        val rows = { listOf("ћирилица", "latinica").filter { compose.onAllNodesWithTag("letters:$it").fetchSemanticsNodes().isNotEmpty() } }
        openSearch()
        assertEquals(listOf("ћирилица", "latinica"), rows())
        field.performTextInput("k")
        compose.waitForIdle()
        assertEquals(listOf("latinica"), rows())
        field.performTextInput("у")
        compose.waitForIdle()
        assertEquals(listOf("ћирилица"), rows())
        field.performTextClearance()
        compose.waitForIdle()
        assertEquals("an empty field keeps the row", listOf("ћирилица"), rows())
        // A keyboard of a known language, before any letter: its alphabet.
        KeyboardLanguage.source = { "sr-Latn" }
        field.performTextInput("1")
        compose.waitForIdle()
        assertEquals(listOf("latinica"), rows())
        // A letter typed tells more than the keyboard.
        field.performTextInput("ж")
        compose.waitForIdle()
        assertEquals(listOf("ћирилица"), rows())
        field.performTextClearance()
        compose.waitForIdle()
        assertEquals(listOf("latinica"), rows())
        KeyboardLanguage.source = { "ru" }
        field.performTextInput("z")
        compose.waitForIdle()
        assertEquals(listOf("latinica"), rows())
        field.performTextClearance()
        compose.waitForIdle()
        assertEquals(listOf("ћирилица"), rows())
    }

    // The middle of the ink of the letters of a direction chip and of its arrow, in pixels from
    // its top. A column is ink where a pixel differs from the background beside the text; the
    // widest run of ink columns is the arrow.
    private fun arrowInk(label: String): Pair<Float, Float> {
        val b: Bitmap = compose.onNodeWithContentDescription(label).captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        val bg = b.getPixel(b.width / 20, b.height / 2)
        fun ink(x: Int, y: Int): Boolean {
            val c = b.getPixel(x, y)
            return abs((c shr 16 and 255) - (bg shr 16 and 255)) + abs((c shr 8 and 255) - (bg shr 8 and 255)) + abs((c and 255) - (bg and 255)) > 120
        }
        val inner = (b.height / 6) until (b.height - b.height / 6)
        val cols = (b.width / 10 until b.width - b.width / 10).filter { x -> inner.any { y -> ink(x, y) } }
        val runs = mutableListOf<IntRange>()
        for (x in cols) if (runs.isNotEmpty() && runs.last().last == x - 1) runs[runs.lastIndex] = runs.last().first..x else runs += x..x
        val arrow = runs.maxBy { it.last - it.first }
        fun middle(xs: List<Int>): Float {
            val ys = xs.flatMap { x -> inner.filter { y -> ink(x, y) } }
            return (ys.min() + ys.max()) / 2f
        }
        return middle(cols.filter { it !in arrow }) to middle(arrow.toList())
    }

    @Test
    fun theArrowOfEachDirectionStandsAtTheMiddleOfTheLetters() {
        openSearch()
        val density = activity.let { var d = 0f; it.onActivity { a -> d = a.resources.displayMetrics.density }; d }
        for (label in listOf("Оба направления", "Сербский → Русский", "Русский → Сербский")) {
            val (letters, arrow) = arrowInk(label)
            assertTrue("$label: the arrow at $arrow, the letters at $letters", abs(arrow - letters) <= 0.75f * density)
        }
    }
}
