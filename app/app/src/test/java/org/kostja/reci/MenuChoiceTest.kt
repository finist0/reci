package org.kostja.reci

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.ui.MenuChoice
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A Settings row with a value and a chevron opens its menu there, not at the row's start:
// ./gradlew testDebugUnitTest --tests '*MenuChoiceTest'.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MenuChoiceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theMenuOpensUnderTheValueEndingAtTheChevron() {
        val names = mapOf("ru" to "Русский", "sr" to "Српски", "en" to "English")
        compose.setContent {
            Column(Modifier.fillMaxWidth()) {
                MenuChoice("Язык интерфейса", "uilang", names.keys.toList(), "en", { names.getValue(it) }) {}
            }
        }
        compose.onNodeWithTag("uilang").performClick()
        compose.waitForIdle()
        // The menu is a window of its own: compare positions on the screen.
        fun bounds(tag: String, unmerged: Boolean = false) = compose.onNodeWithTag(tag, useUnmergedTree = unmerged)
            .fetchSemanticsNode().let { Rect(it.positionOnScreen, it.size.toSize()) }
        val row = bounds("uilang")
        val chevron = bounds("uilang:chevron", unmerged = true)
        val item = bounds("uilang:ru")
        val slack = with(compose.density) { 8.dp.toPx() }
        assertTrue("menu $item ends at the chevron $chevron", kotlin.math.abs(item.right - chevron.right) <= slack)
        assertTrue("menu $item lies right of the row's middle ${row.center}", item.left > row.center.x)
        assertTrue("menu $item opens below the value $chevron", item.top >= chevron.top)
    }
}
