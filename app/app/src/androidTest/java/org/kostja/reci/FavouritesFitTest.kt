package org.kostja.reci

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kostja.reci.data.Repo
import org.kostja.reci.ui.DetailScreen
import org.kostja.reci.ui.ReciTheme
import org.kostja.reci.ui.WordListScreen

// The star on the page of a word and «Очистить» under the favourites on the smallest phone with
// the largest letters.
@RunWith(AndroidJUnit4::class)
class FavouritesFitTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun freshStart() {
        freshPrefs()
        waitIo()
        Repo.resetAll()
        waitIo()
    }

    @After
    fun clear() {
        Repo.resetAll()
        waitIo()
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    @Test
    fun onTheSmallestPhoneWithTheLargestLettersBothAreInReach() {
        // A long headword, which has to leave the corner to the star.
        val word = Repo.words.filter { it.pos == "noun" && ' ' !in it.cyr }.maxBy { it.cyr.length }
        val stars = listOf(word) + Repo.words.filter { it.pos == "verb" }.take(9)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { stars.forEach(Repo::toggleFav) }
        var page by mutableStateOf(true)
        compose.setContent {
            val conf = Configuration(LocalConfiguration.current).apply {
                screenWidthDp = 320
                screenHeightDp = 568
                smallestScreenWidthDp = 320
            }
            CompositionLocalProvider(LocalConfiguration provides conf, LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                ReciTheme {
                    Box(Modifier.requiredSize(320.dp, 568.dp).testTag("screen")) {
                        if (page) DetailScreen(word.key, back = {}) {} else WordListScreen("M:fav", open = {}, back = {}, home = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        val screen = bounds("screen")
        val star = compose.onNodeWithContentDescription("Избранное").assertIsDisplayed().assertIsOn().getUnclippedBoundsInRoot()
        val head = bounds("headword")
        assertTrue("$star in $screen", star.right <= screen.right && star.right - star.left >= 43.dp)
        assertTrue("$head beside $star", head.right <= star.left || head.top >= star.bottom)

        page = false
        compose.waitForIdle()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("clearFav"))
        compose.onNodeWithTag("clearFav").assertIsDisplayed().assertHasClickAction().assert(hasText("Очистить"))
        val button = bounds("clearFav")
        val learn = compose.onNodeWithText("Учить только их").getUnclippedBoundsInRoot()
        assertTrue("$button over $learn", button.bottom <= learn.top && button.bottom - button.top >= 47.dp)
    }
}
