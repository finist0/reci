package org.kostja.reci

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.SemanticsMatcher.Companion.keyIsDefined
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.ui.ChoiceChip
import org.kostja.reci.ui.Field
import org.kostja.reci.ui.MenuChoice
import org.kostja.reci.ui.MenuColumn
import org.kostja.reci.ui.MenuSearch
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A choice is a field that unfolds over itself: ./gradlew testDebugUnitTest --tests
// '*MenuChoiceTest'. The counterpart of ChoiceUITests.swift and web/tests/ui/drop-menu.test.mjs.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MenuChoiceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val names = mapOf("ru" to "Русский", "sr" to "Српски", "en" to "English")
    private var picked by mutableStateOf("en")

    // A page that scrolls, with [above] and [below] the row; a column in the middle on a tablet.
    private fun show(above: Int = 0, below: Int = 2000, row: @Composable () -> Unit = {
        MenuChoice("Язык интерфейса", "uilang", names.keys.toList(), picked, { names.getValue(it) }) { picked = it }
    }) = compose.setContent {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 500.dp).fillMaxWidth().verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(above.dp))
                row()
                Spacer(Modifier.height(below.dp))
            }
        }
    }

    // The box is a window of its own: compare positions on the screen.
    private fun bounds(tag: String, i: Int = 0) = compose.onAllNodesWithTag(tag, useUnmergedTree = true)
        .fetchSemanticsNodes()[i].let { Rect(it.positionOnScreen, it.size.toSize()) }

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun tap(tag: String = "uilang") {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    // The bottom of a small screen, on which the box must end.
    private val low get() = with(compose.density) { 569.dp.toPx() }

    // The box lies on the field to the pixel, and its entries are lines of the same height below.
    private fun assertOverTheField(chosen: String, others: List<String>, tag: String = "uilang") {
        val field = bounds("$tag:field")
        val box = bounds("$tag:menu")
        assertEquals("the box starts at the field", field.topLeft, box.topLeft)
        assertEquals("one width", field.width, box.width, 0f)
        assertEquals("the first line is the field", field, bounds("$tag:$chosen"))
        assertEquals("the arrow has not moved", bounds("$tag:chevron", 0), bounds("$tag:chevron", 1))
        compose.onNodeWithTag("$tag:$chosen").assertIsSelected()
        var above = field.bottom
        for (v in others) {
            val row = bounds("$tag:$v")
            assertTrue("$v at ${row.top} right under $above", row.top - above in 0f..2 * compose.density.density)
            assertEquals(field.left, row.left, 0f)
            assertEquals(field.height, row.height, 1f)
            compose.onNodeWithTag("$tag:$v").assertIsNotSelected()
            above = row.bottom
        }
        assertEquals("nothing in the box but these", box.bottom, above, 1f)
    }

    @Test
    fun theFieldUnfoldsOverItselfWithTheValueFirst() {
        show()
        val before = bounds("uilang:field")
        tap()
        assertEquals("the page stays where there is room", before, bounds("uilang:field"))
        assertOverTheField("en", listOf("ru", "sr"))
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun onATabletToo() {
        show()
        tap()
        assertOverTheField("en", listOf("ru", "sr"))
    }

    @Test
    @Config(qualifiers = "w320dp-h569dp", fontScale = 2f)
    fun withLargeLettersTheFieldGoesBelowItsTitle() {
        show()
        assertTrue(bounds("uilang:field").top >= bounds("row:Язык интерфейса").bottom)
        tap()
        assertOverTheField("en", listOf("ru", "sr"))
    }

    @Test
    @Config(qualifiers = "w320dp-h569dp")
    fun nearTheBottomThePageGoesUpAndTheBoxStillGoesDown() {
        show(above = 480)
        val before = bounds("uilang:field")
        tap()
        assertOverTheField("en", listOf("ru", "sr"))
        assertTrue("up from $before", bounds("uilang:field").top < before.top)
        assertTrue(bounds("uilang:menu").bottom <= low)
    }

    @Test
    @Config(qualifiers = "w320dp-h569dp")
    fun atTheEndOfAPageRoomIsMadeWhileTheBoxIsOpen() {
        show(above = 2000, below = 0)
        compose.onNodeWithTag("uilang").performScrollTo()
        val before = bounds("uilang:field")
        tap()
        assertOverTheField("en", listOf("ru", "sr"))
        assertTrue(bounds("uilang:menu").bottom <= low)
        tap("uilang:en")
        assertEquals("the page is as long as before", before, bounds("uilang:field"))
    }

    @Test
    @Config(qualifiers = "w320dp-h569dp")
    fun aListLongerThanTheScreenScrollsUnderItsFirstLine() {
        show(above = 300) { MenuChoice("Языки", "uilang", (1..40).toList(), 7, { "Язык $it" }) {} }
        val before = bounds("uilang:field")
        tap()
        val head = bounds("uilang:7")
        assertEquals(bounds("uilang:field"), head)
        assertTrue("the first line goes up to the top of the page: $head", head.top < before.top / 2)
        assertTrue(bounds("uilang:menu").bottom <= low)
        compose.onNodeWithTag("uilang:40").performScrollTo().assertIsDisplayed()
        assertEquals("the first line stays", head, bounds("uilang:7"))
    }

    // Hundreds of languages: only the lines in sight are drawn, under the first line as ever.
    @Test
    @Config(qualifiers = "w320dp-h569dp")
    fun aVeryLongListOfTwoColumnsDrawsTheLinesInSight() {
        var chosen by mutableStateOf(7)
        show(above = 300) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (tag in listOf("a", "b")) MenuColumn(tag, tag, (1..300).toList(), chosen, { "Язык $it" }, Modifier.weight(1f)) { chosen = it }
            }
        }
        assertEquals("of one width", bounds("a:field").width, bounds("b:field").width, 1f)
        tap("b")
        val head = bounds("b:7")
        assertEquals(bounds("b:field"), head)
        assertTrue(bounds("b:menu").bottom <= low)
        assertTrue("room for several lines", bounds("b:menu").height > 5 * head.height)
        assertFalse(exists("b:300"))
        compose.onNodeWithTag("b:rows").performScrollToNode(hasTestTag("b:300"))
        compose.onNodeWithTag("b:300").assertIsDisplayed()
        assertEquals("the first line stays", head, bounds("b:7"))
        tap("b:300")
        assertFalse(exists("b:menu"))
        assertEquals(300, chosen)
    }

    // The search of a long list stands under its first line, and the entry kept at its end, whatever
    // is typed.
    @Test
    @Config(qualifiers = "w320dp-h569dp")
    fun aLongListIsSearchedUnderItsFirstLine() {
        var chosen by mutableStateOf(7)
        val search = MenuSearch("Найти", "Нет такого", 0) { text -> (1..300).filter { text in "$it" }.sortedByDescending { "$it" == text } }
        show(above = 300) { MenuColumn("Язык", "a", (1..300).toList(), chosen, { "Язык $it" }, Modifier, search) { chosen = it } }
        fun type(text: String) {
            compose.onNodeWithTag("a:search").performTextReplacement(text)
            compose.waitForIdle()
        }
        tap("a")
        val head = bounds("a:7")
        val line = bounds("a:search")
        assertEquals(bounds("a:field"), head)
        assertTrue("$line right under $head", line.top - head.bottom in 0f..2 * compose.density.density)
        assertTrue("no lower than a finger needs: $line", line.height >= with(compose.density) { 44.dp.toPx() } - 1)
        compose.onNodeWithTag("a:search").assert(hasText("Найти")).assertIsNotFocused()
        compose.onNodeWithTag("a:0").assertIsDisplayed()
        assertTrue(bounds("a:menu").bottom <= low)

        compose.onNodeWithTag("a:rows").performScrollToNode(hasTestTag("a:250"))
        type("12")
        compose.onNodeWithTag("a:12").assertIsDisplayed()
        assertTrue("the best is the first", bounds("a:12").top < bounds("a:112").top)
        assertFalse(exists("a:13"))
        assertEquals("the lines above stay", head to line, bounds("a:7") to bounds("a:search"))
        // The value chosen is above the list.
        type("7")
        assertFalse(exists("a:none"))
        type("x")
        compose.onNodeWithTag("a:none").assert(hasText("Нет такого")).assertIsDisplayed()
        compose.onNodeWithTag("a:0").assertIsDisplayed()

        tap("a:7")
        assertFalse(exists("a:menu"))
        tap("a")
        compose.onNodeWithTag("a:search").assert(hasText("Найти"))
        compose.onNodeWithTag("a:1").assertIsDisplayed()
        // The key of the keyboard takes the first of what is found, and nothing while nothing is typed.
        compose.onNodeWithTag("a:search").performImeAction()
        compose.waitForIdle()
        assertTrue(exists("a:menu"))
        // The value chosen is the best match here: the box folds, and the next one is not taken for it.
        type("7")
        compose.onNodeWithTag("a:search").performImeAction()
        compose.waitForIdle()
        assertFalse(exists("a:menu"))
        assertEquals(7, chosen)
        tap("a")
        type("12")
        compose.onNodeWithTag("a:search").performImeAction()
        compose.waitForIdle()
        assertFalse(exists("a:menu"))
        assertEquals(12, chosen)
        tap("a")
        tap("a:0")
        assertEquals(0, chosen)
        tap("a")
        assertEquals("the entry kept is not there twice", 1, compose.onAllNodesWithTag("a:0").fetchSemanticsNodes().size)
    }

    // A phone on its side with the keyboard open: 200dp are left, and a header stands over the page.
    @Test
    @Config(qualifiers = "w569dp-h200dp")
    fun withLittleRoomTheSearchAndAnEntryAreStillInSight() {
        val search = MenuSearch("Найти", "Нет такого", 0) { text -> (1..300).filter { text in "$it" } }
        compose.setContent {
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.height(80.dp))
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(300.dp))
                    MenuColumn("Язык", "a", (1..300).toList(), 7, { "Язык $it" }, Modifier, search) {}
                    Spacer(Modifier.height(2000.dp))
                }
            }
        }
        compose.onNodeWithTag("a").performScrollTo()
        tap("a")
        val box = bounds("a:menu")
        val line = bounds("a:search")
        val rows = bounds("a:rows")
        val finger = with(compose.density) { 44.dp.toPx() } - 1
        assertTrue("on the screen: $box", box.top >= 0 && box.bottom <= with(compose.density) { 200.dp.toPx() })
        assertTrue("$line and $rows in $box", line.height >= finger && rows.height >= finger && rows.bottom <= box.bottom + 1)
        compose.onNodeWithTag("a:rows").performScrollToNode(hasTestTag("a:0"))
        compose.onNodeWithTag("a:0").assertIsDisplayed()
    }

    @Test
    fun anEntryPickedMovesToTheField() {
        show()
        tap()
        tap("uilang:sr")
        assertFalse(exists("uilang:menu"))
        assertEquals("sr", picked)
        compose.onNodeWithTag("uilang").assert(hasText("Српски"))
        tap()
        assertOverTheField("sr", listOf("ru", "en"))
    }

    @Test
    fun theFirstLineAndTheWayBackFoldTheBoxWithNoChange() {
        var picks = 0
        show { MenuChoice("Язык интерфейса", "uilang", names.keys.toList(), "en", { names.getValue(it) }) { picks++ } }
        tap()
        tap("uilang:en")
        assertFalse(exists("uilang:menu"))
        tap()
        Espresso.pressBack()
        compose.waitForIdle()
        assertFalse(exists("uilang:menu"))
        assertEquals(0, picks)
    }

    // TalkBack tells of the row its title, its value and that it unfolds, and of the box the title.
    @Test
    fun theRowTellsItsValueAndThatItUnfolds() {
        show()
        compose.onNodeWithTag("uilang").assert(hasText("Язык интерфейса")).assert(hasText("English"))
            .assert(keyIsDefined(SemanticsActions.Expand)).assert(expectValue(SemanticsProperties.Role, Role.DropdownList))
        tap()
        compose.onNodeWithTag("uilang").assert(keyIsDefined(SemanticsActions.Collapse))
        compose.onNodeWithTag("uilang:menu").assert(expectValue(SemanticsProperties.PaneTitle, "Язык интерфейса"))
    }

    @Test
    fun theFieldsOfOneGroupAreOfOneWidth() {
        val all = listOf("Русский", "English", "Очень длинный язык")
        show {
            MenuChoice("Учу", "a", listOf("Русский"), "Русский", { it }, all) {}
            MenuChoice("Перевод на", "b", listOf("English"), "English", { it }, all) {}
        }
        assertEquals(bounds("a:field").left, bounds("b:field").left, 0f)
        assertEquals(bounds("a:field").right, bounds("b:field").right, 0f)
    }

    // The chip of the search shows its value only open: its box starts at its place and is wider.
    private fun assertTheChipUnfoldsFromItsPlace(edge: Int) {
        val pairs = listOf("Сербский → Русский", "Русский → Сербский", "Сербский → Английский")
        show { Box(Modifier.padding(start = 14.dp)) { ChoiceChip("Словарь поиска", "pair", pairs, pairs[0], { it }, R.drawable.ic_language, on = false, Modifier.testTag("pair")) {} } }
        val chip = bounds("pair:field")
        tap("pair")
        val box = bounds("pair:menu")
        assertEquals("the page stays", chip, bounds("pair:field"))
        assertEquals(chip.topLeft, box.topLeft)
        assertEquals(chip.topLeft, bounds("pair:${pairs[0]}").topLeft)
        assertTrue("$box is wider than $chip", box.width > chip.width)
        assertTrue("$box ends before the edge of the screen", box.right <= with(compose.density) { (edge - 8).dp.toPx() } + 1)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun theChipUnfoldsFromItsPlace() = assertTheChipUnfoldsFromItsPlace(411)

    // With no limit the box would be wider than the room right of the chip.
    @Test
    @Config(qualifiers = "w320dp-h569dp", fontScale = 1.5f)
    fun withLargeLettersTheChipStillUnfoldsFromItsPlace() = assertTheChipUnfoldsFromItsPlace(320)

    // The other column of the card cannot be taken twice; "—" stands for none.
    @Test
    fun aFieldOfTheImportOffersWhatIsNotTaken() {
        var chosen: Int? = 1
        show { Field("Пример", listOf("Front", "Back", "Note"), 1, optional = true, excluded = 0) { chosen = it } }
        compose.onNodeWithTag("field:Пример").assert(hasText("Back"))
        tap("field:Пример")
        assertOverTheField("1", listOf("null", "2"), "field:Пример")
        assertFalse(exists("field:Пример:0"))
        compose.onNodeWithTag("field:Пример:null").assert(hasText("—"))
        tap("field:Пример:null")
        assertEquals(null, chosen)
    }
}
