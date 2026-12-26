package org.kostja.reci

import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import org.kostja.reci.ui.WordBody
import org.kostja.reci.data.Prefs
import androidx.compose.ui.unit.width
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.ImportLibrary
import org.kostja.reci.data.Labels
import org.kostja.reci.data.Repo
import org.kostja.reci.data.SchoolList
import org.kostja.reci.data.Telemetry
import org.kostja.reci.data.Word
import org.kostja.reci.data.WordJson
import org.kostja.reci.ui.CardScreen
import org.kostja.reci.ui.CardText
import org.kostja.reci.ui.DrillScreen
import org.kostja.reci.ui.KeyboardLanguage
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.SearchScreen

// How the card screen fits small and ordinary screens. The screen size and the font scale are
// set inside the test, so it checks the same on any emulator.
@RunWith(AndroidJUnit4::class)
class CardLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private var settings = false
    private var done = false
    private var reported = false
    private var fontScale by mutableFloatStateOf(1f)

    @Before
    fun freshStart() {
        FakeServer.install(closeNotice = true)
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
        Repo.resetPosition()
        // Both rows of letters, as with a keyboard of no known language: the keyboard of the
        // device, or the one a test before this one faked, would leave one row only.
        KeyboardLanguage.source = { "" }
        KeyboardLanguage.last = ""
    }

    // A phone screen of that size and font scale. A tablet's own configuration would make the
    // theme lay the screen out a size larger, in a column in the middle of the screen.
    @Composable
    private fun Phone(width: Int, height: Int, scale: Float, content: @Composable () -> Unit) {
        val conf = Configuration(LocalConfiguration.current).apply {
            screenWidthDp = width
            screenHeightDp = height
            smallestScreenWidthDp = minOf(width, height)
        }
        CompositionLocalProvider(
            LocalConfiguration provides conf,
            LocalDensity provides Density(LocalDensity.current.density, scale),
            content = content,
        )
    }

    private fun show(width: Int, height: Int, scale: Float = 1f, lock: Boolean = false) {
        fontScale = scale
        compose.setContent {
            Phone(width, height, fontScale) {
                ReciTheme {
                    Box(Modifier.size(width.dp, height.dp)) {
                        CardScreen(
                            onNext = { Repo.step(1) },
                            onDone = if (lock) ({ done = true }) else null,
                            onSearch = {},
                            onSettings = { settings = true },
                            onCategories = {},
                            onFavorites = {},
                            onGrammar = {},
                            onSchools = {},
                        )
                    }
                }
            }
        }
        compose.awaitCard()
    }

    private fun showSearch(width: Int, height: Int, scale: Float = 1f) {
        compose.setContent {
            Phone(width, height, scale) {
                ReciTheme {
                    Box(Modifier.size(width.dp, height.dp)) { SearchScreen(open = { _, _, _ -> }, openTopic = { _, _ -> }, back = {}) }
                }
            }
        }
    }

    private fun bounds(description: String) = compose.onNodeWithContentDescription(description).getBoundsInRoot()

    private fun sameRow(a: DpRect, b: DpRect) = a.top < b.bottom && b.top < a.bottom

    private val count = SemanticsMatcher("the known/total count") { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { Regex("""\s*\d+/\d+""").matches(it.text) } == true
    }

    @Test
    fun aSmallScreenScrollsTheSearchLettersToTheLastOne() {
        showSearch(320, 568)
        val last = compose.onNodeWithTag("letter:џ")
        assertTrue("the last letter ends within 320dp: the row fits or is squeezed", last.getUnclippedBoundsInRoot().right > 320.dp)
        last.performScrollTo().assertIsDisplayed().performClick()
        compose.onNode(hasSetTextAction()).assert(hasText("џ"))
    }

    @Test
    fun theLetterIconKeepsToTheEdgeOfASmallScreen() {
        showSearch(320, 568)
        val icon = bounds("Скрыть буквы")
        assertTrue("the icon ends at ${icon.right}", icon.right <= 320.dp && icon.right > 290.dp)
        assertTrue("the icon covers a chip", icon.left >= compose.onNodeWithContentDescription("Русский → Сербский").getBoundsInRoot().right)
        compose.onNodeWithContentDescription("Скрыть буквы").performClick()
        compose.onNodeWithContentDescription("Показать буквы").performClick()
        compose.onNodeWithTag("letter:џ").performScrollTo().assertIsDisplayed().performClick()
        compose.onNode(hasSetTextAction()).assert(hasText("џ"))
    }

    @Test
    fun withALargeFontTheChipsScrollAndTheLetterIconKeepsItsSize() {
        showSearch(320, 568, scale = 1.3f)
        val icon = bounds("Скрыть буквы")
        assertEquals(48f, (icon.right - icon.left).value, 0.5f)
        assertTrue("the icon ends at ${icon.right}", icon.right <= 320.dp)
        compose.onNodeWithContentDescription("Скрыть буквы").performClick()
        compose.onNodeWithContentDescription("Показать буквы").performClick()
        compose.onNodeWithTag("letter:ћ").assertIsDisplayed()
        compose.onNodeWithContentDescription("Русский → Сербский").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        compose.onAllNodesWithTag("letter:ћ").assertCountEquals(0)
    }

    @Test
    fun theTopBarIconsStayOnASmallScreenWithALargeFont() {
        show(320, 568, scale = 1.3f)
        for (icon in listOf("Поиск", "Грамматика", "Настройки")) {
            compose.onNodeWithContentDescription(icon).assertIsDisplayed()
            assertTrue("$icon sticks out of the screen", bounds(icon).right <= 320.dp)
        }
        compose.onNodeWithContentDescription("Настройки").performTouchInput { click() }
        assertTrue(settings)
    }

    @Test
    fun theDeckChipDropsTheCountBeforeItCutsTheTitle() {
        show(340, 605, scale = 1.3f)
        compose.onNode(count, useUnmergedTree = true).assertIsNotDisplayed()
        val layout = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(Labels.category("L3").substringBefore(' '), useUnmergedTree = true)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        assertFalse("the level is cut", layout.single().isLineEllipsized(0))
    }

    @Test
    fun aSmallScreenPutsTheAnswersAndTheArrowsInOneRow() {
        show(340, 605)
        compose.onNodeWithText("Дальше").assertDoesNotExist()
        val know = compose.onNodeWithText("Знаю").getBoundsInRoot()
        assertTrue(sameRow(know, bounds("Дальше")))
        assertTrue(sameRow(know, bounds("Предыдущее слово")))
        val first = Repo.current()!!.key
        compose.onNodeWithContentDescription("Дальше").performClick()
        compose.waitForIdle()
        assertNotEquals(first, Repo.current()!!.key)
    }

    @Test
    fun theLockCardOnASmallScreenKeepsBackAndDoneButNotForward() {
        show(340, 605, lock = true)
        compose.onNodeWithContentDescription("Следующее слово").assertDoesNotExist()
        compose.onNodeWithContentDescription("Предыдущее слово").assertIsDisplayed()
        assertTrue(sameRow(bounds("Готово"), compose.onNodeWithText("Знаю").getBoundsInRoot()))
        compose.onNodeWithContentDescription("Готово").performClick()
        assertTrue(done)
    }

    @Test
    fun articleButtonsTakeShortLabelsWhenTheFullOnesDoNotFit() {
        Repo.setCategories(setOf("X:compare"))
        show(340, 605)
        compose.waitUntil(10_000) { Repo.isArticle(Repo.current()!!) }
        compose.onNodeWithText("Позже").assertIsDisplayed()
        compose.onNodeWithText("Скрыть").assertIsDisplayed()
        compose.onNodeWithContentDescription("Перечитать позже").assertExists()
        compose.onNodeWithContentDescription("Не показывать").performClick()
        compose.waitForIdle()
        assertEquals(1, Repo.hiddenArticles(Repo.current()!!.pos))
    }

    @Test
    fun theOneRowLabelsKeepTheirSizeWithALargerFont() {
        show(340, 605)
        val label = compose.onNodeWithText("Знаю", useUnmergedTree = true).getBoundsInRoot()
        val stage = compose.onNodeWithText("Новое слово", useUnmergedTree = true).getBoundsInRoot()
        fontScale = 1.3f
        compose.waitForIdle()
        assertEquals(label.height.value, compose.onNodeWithText("Знаю", useUnmergedTree = true).getBoundsInRoot().height.value, 0.5f)
        assertTrue(
            "the card text did not grow",
            compose.onNodeWithText("Новое слово", useUnmergedTree = true).getBoundsInRoot().height > stage.height,
        )
    }

    @Test
    fun anOrdinaryScreenKeepsTwoRowsAndTheCount() {
        show(411, 823)
        compose.onNodeWithText("Дальше").assertIsDisplayed()
        compose.onNode(count, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Перечитать позже").assertDoesNotExist()
    }

    @Test
    fun theLockCardOnAnOrdinaryScreenKeepsBothArrows() {
        show(411, 823, lock = true)
        compose.onNodeWithText("Готово").assertIsDisplayed()
        compose.onNodeWithContentDescription("Следующее слово").assertIsDisplayed()
        compose.onNodeWithContentDescription("Предыдущее слово").assertIsDisplayed()
    }

    @Test
    fun answersOnTheLockCardAreCountedApartAndSendTheDailyPingOnce() {
        show(411, 823, lock = true)
        compose.onNodeWithText("Знаю").performClick()
        compose.waitUntil(10_000) { FakeServer.of("ping").isNotEmpty() }
        val p = FakeServer.of("ping").single()
        assertEquals("""{"know":1}""", p.getJSONObject("lockans").toString())
        assertFalse(p.has("answers"))
        compose.onNodeWithText("Не знаю").performClick()
        compose.waitUntil(10_000) { Telemetry.counts().has("lockans") }
        holds("a second ping", 500) { FakeServer.of("ping").size == 1 }
        assertFalse(Telemetry.counts().has("answers"))
    }

    // The bars of a phone, whatever those of the device: a tablet has larger ones.
    private fun Modifier.bars() = consumeWindowInsets(WindowInsets(top = 1000, bottom = 1000)).padding(vertical = 24.dp)

    // What a phone shows of «Буквами на экране»: the word so far, the translation and all the
    // tiles, large enough, without scrolling.
    @Test
    fun theTilesAreLargeAndInSight() {
        val w = Repo.word("пробудити")!!
        Repo.setCategories(setOf("L3"))
        waitIo()
        Prefs.setCurrent(Prefs.position, w.key, WordJson.write(w))
        Prefs.cardMode = 1
        Prefs.answerWays = "tiles"
        class Case(val width: Int, val height: Int, val scale: Float, val count: Int, val rows: Int)
        var case by mutableStateOf(Case(320, 568, 1f, 6, 2))
        compose.setContent {
            key(case) {
                Phone(case.width, case.height, case.scale) {
                    ReciTheme {
                        Box(Modifier.requiredSize(case.width.dp, case.height.dp).testTag("phone").bars()) {
                            CardScreen(onNext = {}, onSearch = {}, onSettings = {}, onCategories = {}, onFavorites = {}, onGrammar = {}, onSchools = {})
                        }
                    }
                }
            }
        }
        val tile = SemanticsMatcher("a tile") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("tile:") == true }
        for (c in listOf(case, Case(360, 740, 1f, 9, 3), Case(390, 844, 1f, 9, 3), Case(390, 844, 1.6f, 6, 2), Case(740, 360, 1f, 6, 1))) {
            case = c
            compose.waitForIdle()
            val what = "${c.width}x${c.height} at ${c.scale}"
            val tiles = compose.onAllNodes(tile)
            val boxes = tiles.fetchSemanticsNodes().indices.map { tiles[it].getUnclippedBoundsInRoot() }
            assertEquals(what, c.count, boxes.size)
            assertEquals(what, c.rows, boxes.distinctBy { it.top }.size)
            val phone = compose.onNodeWithTag("phone").getUnclippedBoundsInRoot()
            for (b in boxes) {
                assertTrue("$what: a tile of ${b.width}x${b.height}", b.width >= 56.dp && b.height >= 55.5.dp)
                assertTrue("$what: a tile at $b in $phone", b.left >= phone.left && b.right <= phone.right && b.bottom <= phone.bottom)
            }
            for (text in listOf(compose.onNodeWithTag("built"), compose.onNode(hasText(w.meanings[0], substring = true), useUnmergedTree = true))) {
                val b = text.getUnclippedBoundsInRoot()
                assertTrue("$what: a text at $b", b.top >= phone.top && b.bottom <= boxes.minOf { it.top })
            }
        }
    }

    // The same of «Змейкой из букв», with the field beside the card on a phone lying down.
    @Test
    fun theSnakeIsLargeAndInSight() = snakeInSight(
        Repo.word("пробудити")!!,
        listOf(Triple(320, 568, 1f), Triple(360, 640, 1f), Triple(390, 844, 1f), Triple(390, 844, 1.6f), Triple(1024, 768, 1f), Triple(740, 360, 1f), Triple(568, 320, 1f)),
    )

    @Test
    fun thePhraseInTheSnakeIsLargeAndInSight() = snakeInSight(
        Repo.word("phr:бог те видео")!!,
        listOf(Triple(390, 844, 1f), Triple(320, 700, 1f), Triple(1024, 768, 1f), Triple(740, 360, 1f)),
    )

    private fun snakeInSight(w: Word, cases: List<Triple<Int, Int, Float>>) {
        Repo.setCategories(setOf("L${w.level}"))
        waitIo()
        Prefs.setCurrent(Prefs.position, w.key, WordJson.write(w))
        Prefs.cardMode = 1
        Prefs.answerWays = "snake"
        var case by mutableStateOf(cases.first())
        compose.setContent {
            key(case) {
                Phone(case.first, case.second, case.third) {
                    ReciTheme {
                        Box(Modifier.requiredSize(case.first.dp, case.second.dp).testTag("phone").bars()) {
                            CardScreen(onNext = {}, onSearch = {}, onSettings = {}, onCategories = {}, onFavorites = {}, onGrammar = {}, onSchools = {})
                        }
                    }
                }
            }
        }
        val cell = SemanticsMatcher("a cell") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("cell:") == true }
        for (c in cases) {
            case = c
            compose.waitForIdle()
            val what = "${c.first}x${c.second} at ${c.third}"
            val cells = compose.onAllNodes(cell)
            val boxes = cells.fetchSemanticsNodes().indices.map { cells[it].getUnclippedBoundsInRoot() }
            val phone = compose.onNodeWithTag("phone").getUnclippedBoundsInRoot()
            val field = compose.onNodeWithTag("letterSnake").getUnclippedBoundsInRoot()
            assertTrue("$what: ${boxes.size} cells", boxes.size >= 9)
            for (b in boxes) assertTrue("$what: a cell of ${b.width}x${b.height}", b.width >= 33.5.dp && b.height >= 33.5.dp)
            // Clear of the edges, where a phone takes a drag for the way back.
            assertTrue("$what: the field at $field in $phone", field.left >= phone.left + 24.dp && field.right <= phone.right - 14.dp && field.bottom <= phone.bottom)
            val end = if (c.second <= 480) phone.bottom else field.top
            for (text in listOf(compose.onNodeWithTag("built"), compose.onNode(hasText(w.meanings[0], substring = true), useUnmergedTree = true))) {
                val b = text.getUnclippedBoundsInRoot()
                assertTrue("$what: a text at $b beside $field", b.top >= phone.top && b.bottom <= end && (c.second > 480 || b.right <= field.left))
            }
        }
    }

    // The snake of the exercises on the smallest phone: its button comes under the field, which stays
    // where it was, and is in reach at once.
    @Test
    fun theButtonAfterASnakeOfTheExercisesIsInReachOnTheSmallestPhone() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val rows = SchoolList.rowsOf(SchoolList.splitWords("kuća, ćerka, džep", "sr"), SchoolList.dictionaryIndex(Repo.words, "sr"), "sr")
        val family = ImportLibrary(ctx).use { it.commit("Урок", "sr", "ru", SchoolList.previewOf(rows, "Урок")) }
        try {
            Repo.refreshLibrary()
            waitIo()
            compose.setContent {
                Phone(320, 568, fontScale) {
                    ReciTheme { Box(Modifier.requiredSize(320.dp, 568.dp).testTag("phone")) { DrillScreen("snake", family) {} } }
                }
            }
            for ((i, scale) in listOf(1f, 1.6f).withIndex()) {
                fontScale = scale
                compose.waitUntil(60_000) { compose.onAllNodesWithText("${i + 1} / 3").fetchSemanticsNodes().isNotEmpty() }
                val prompt = compose.onNodeWithTag("drillPrompt").fetchSemanticsNode().config[SemanticsProperties.Text].single().text
                val word = mapOf("дом; здание" to "кућа", "дочь" to "ћерка", "карман" to "џеп").getValue(prompt)
                val size = 3
                val names = List(size * size) { compose.onNodeWithTag("cell:$it").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single() }
                fun walk(trail: List<Int>): List<Int>? = if (trail.size == word.length) trail else names.indices.firstNotNullOfOrNull {
                    val near = abs(trail.last() / size - it / size) + abs(trail.last() % size - it % size) == 1
                    if (near && it !in trail && names[it].substringBefore(",") == word[trail.size].toString()) walk(trail + it) else null
                }
                val left = compose.onNodeWithTag("letterSnake").getUnclippedBoundsInRoot().left
                for (c in checkNotNull(walk(listOf(names.indexOfFirst { "Начало слова" in it }))) { "no $word in $names" })
                    compose.onNodeWithTag("cell:$c").performSemanticsAction(SemanticsActions.OnClick)
                compose.waitForIdle()
                assertEquals(left, compose.onNodeWithTag("letterSnake").getUnclippedBoundsInRoot().left)
                val button = compose.onNodeWithText("Дальше").performScrollTo().assertIsDisplayed().getUnclippedBoundsInRoot()
                val phone = compose.onNodeWithTag("phone").getUnclippedBoundsInRoot()
                assertTrue("$button in $phone at $scale", button.top >= phone.top && button.bottom <= phone.bottom)
                compose.onNodeWithText("Дальше").performClick()
            }
        } finally {
            ImportLibrary(ctx).use { it.delete(family, it.revision) }
            Repo.refreshLibrary()
            waitIo()
        }
    }

    // A long phrase in a list of words, and its translation, at the normal and the largest font:
    // the speaker after the phrase keeps its size, and the translation its width.
    @Test
    fun aLongPhraseKeepsItsSpeakerAndItsTranslation() {
        val note = Repo.words.first { it.key == "note:renting-questions" }
        val r = note.related.filter { Repo.wordByCyr(it.word) == null }.maxBy { it.word.length }
        val phrase = Prefs.linked(r.word, r.acc)
        compose.setContent {
            Phone(360, 720, fontScale) {
                ReciTheme {
                    Box(Modifier.size(360.dp, 720.dp)) {
                        CardText(top = 16.dp, onReport = {}, onSchools = null) { WordBody(note, slide = false, onGrammar = {}) }
                    }
                }
            }
        }
        for (scale in listOf(1f, 2f)) {
            fontScale = scale
            compose.waitForIdle()
            val row = compose.onNode(hasText(phrase, substring = true) and hasClickAction()).performScrollTo().getUnclippedBoundsInRoot()
            // In the dp of the nodes themselves, as the row is: the theme may change the density.
            val speakers = compose.onAllNodesWithTag("speaker", useUnmergedTree = true)
            val speaker = speakers.fetchSemanticsNodes().indices.map { speakers[it].getBoundsInRoot() }
                .single { it.top >= row.top && it.bottom <= row.bottom }
            val tr = compose.onNode(hasText(Prefs.native(r.tr), substring = true), useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("no speaker at $scale: $speaker", speaker.width > 8.dp && speaker.right <= row.right)
            assertTrue("a squeezed translation at $scale: $tr", tr.width > 80.dp && tr.height > 0.dp && tr.right <= row.right)
            assertTrue("a row too tall at $scale: $row", row.height < 360.dp)
        }
    }

    // The speaker of the word keeps to the top of the grammar beside it, right under the word:
    // centred on the grammar and the forms of захваљивати, several lines at a large font, it stood
    // far below the word it says.
    @Test
    fun theSpeakerOfTheWordKeepsToTheTopOfItsGrammar() {
        val w = Repo.word("захваљивати")!!
        compose.setContent {
            Phone(411, 891, fontScale) {
                ReciTheme {
                    Box(Modifier.size(411.dp, 891.dp)) {
                        CardText(top = 16.dp, onReport = {}, onSchools = null) { WordBody(w, slide = false, onGrammar = {}) }
                    }
                }
            }
        }
        for (scale in listOf(1f, 2f)) {
            fontScale = scale
            compose.waitForIdle()
            val speaker = compose.onNodeWithTag("word-speaker", useUnmergedTree = true).getBoundsInRoot()
            val grammar = compose.onNodeWithTag("word-grammar", useUnmergedTree = true).getBoundsInRoot()
            assertTrue("the grammar at $scale is no taller than the speaker: $grammar", grammar.height > speaker.height + 8.dp)
            assertEquals("the speaker at $scale: $speaker, the grammar: $grammar", grammar.top.value, speaker.top.value, 1f)
        }
    }

    // A plain Row squeezed this chip into a column of letters on a 411 dp phone.
    @Test
    fun theFormsChipGoesBelowALongGenderMarkWhole() {
        var key by mutableStateOf("хлад")
        var width by mutableIntStateOf(411)
        var height by mutableIntStateOf(891)
        compose.setContent {
            Phone(width, height, fontScale) {
                ReciTheme {
                    Box(Modifier.size(width.dp, height.dp)) {
                        CardText(top = 16.dp, onReport = {}, onSchools = null) { WordBody(Repo.word(key)!!, slide = false, onGrammar = {}) }
                    }
                }
            }
        }
        for ((w, h) in listOf(411 to 891, 277 to 492)) for (scale in listOf(1f, 2f)) for (k in listOf("хлад", "злоупотреба")) {
            width = w
            height = h
            key = k
            fontScale = scale
            compose.waitForIdle()
            val chip = compose.onNodeWithTag("forms-link", useUnmergedTree = true)
            val b = chip.getUnclippedBoundsInRoot()
            val layout = mutableListOf<TextLayoutResult>()
            chip.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
            assertTrue("a squeezed chip of $k at $w dp, $scale: $b", b.width > b.height && b.right <= w.dp)
            assertTrue("the chip of $k at $w dp, $scale is cut", layout.single().lineCount == 1 && !layout.single().hasVisualOverflow)
        }
    }

    private fun showText(lines: Int) {
        compose.setContent {
            Phone(300, 500, 1f) {
                ReciTheme {
                    Box(Modifier.size(300.dp, 500.dp)) {
                        CardText(
                            top = 16.dp,
                            onReport = { reported = true },
                            onSchools = {},
                            star = { Box(Modifier.align(Alignment.TopEnd).size(44.dp).semantics { contentDescription = "Звезда" }) },
                        ) {
                            repeat(lines) { Text("Строка $it") }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun aShortCardKeepsTheFlagAndTheSchoolInTheBottomCorner() {
        showText(3)
        compose.onNodeWithContentDescription("Сообщить об ошибке").assertIsDisplayed()
        compose.onNodeWithContentDescription("Куда пойти учиться").assertIsDisplayed()
        val flag = bounds("Сообщить об ошибке")
        assertTrue("the flag is not at the bottom", flag.bottom > 480.dp)
        assertTrue("the flag is not on the right", flag.right > 280.dp)
    }

    @Test
    fun aLongCardShowsTheFlagOnlyAtTheEndAndScrollsTheStarAway() {
        showText(80)
        compose.onNodeWithContentDescription("Звезда").assertIsDisplayed()
        compose.onNodeWithContentDescription("Сообщить об ошибке").assertIsNotDisplayed()
        compose.onNodeWithContentDescription("Куда пойти учиться").assertIsNotDisplayed()
        compose.onNodeWithContentDescription("Сообщить об ошибке").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Звезда").assertIsNotDisplayed()
        compose.onNodeWithText("Строка 79").assertIsDisplayed()
        compose.onNodeWithContentDescription("Сообщить об ошибке").performClick()
        assertTrue(reported)
    }
}
