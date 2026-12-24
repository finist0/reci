package org.kostja.reci

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction

// The results of the search, for the tests that scroll or tap them.

// What is shown and told by TalkBack about the hits, empty while there is nothing to tell.
fun ComposeTestRule.searchLive(): String = onAllNodesWithTag("searchLive").fetchSemanticsNodes().firstOrNull()?.config
    ?.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()

// Waits for the number found. Until then the deck of the other direction or the hits of the text
// may still come in, and a section they add puts the list back at the top, with new rows.
fun ComposeTestRule.awaitFound() {
    // The number of the query or the setting before goes first.
    waitForIdle()
    waitUntil(60_000) { searchLive().isNotEmpty() }
    waitForIdle()
}

// Scrolls the results to a row, which the list composes only then.
fun ComposeTestRule.scrollToResult(row: SemanticsMatcher) {
    awaitFound()
    onNode(hasScrollToIndexAction(), useUnmergedTree = true).performScrollToNode(row)
    waitForIdle()
}

// Taps a row of the results. Scrolled to, it may lie under the letters, which take the tap.
fun ComposeTestRule.clickResult(row: SemanticsMatcher) {
    scrollToResult(row)
    val node = onAllNodes(row, useUnmergedTree = true)[0]
    onAllNodesWithTag("searchKeys").fetchSemanticsNodes().firstOrNull()?.let { letters ->
        val under = letters.positionInRoot.y + letters.size.height - node.fetchSemanticsNode().positionInRoot.y
        if (under > 0) onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -under) }
        waitForIdle()
    }
    node.performClick()
    waitForIdle()
}
