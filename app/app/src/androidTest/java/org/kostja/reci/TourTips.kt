package org.kostja.reci

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule

// Whether a tip or the card of the tour lies over a point of the screen: a tap there could hit its
// buttons.
internal fun ComposeTestRule.tourTipAt(point: Offset): Boolean {
    val tour = SemanticsMatcher("a tip or the card of the tour") { n ->
        n.config.getOrNull(SemanticsProperties.TestTag).let { it == "tour.main" || it?.startsWith("tour.tip:") == true }
    }
    return onAllNodes(tour, useUnmergedTree = true).fetchSemanticsNodes().any { point in it.boundsInRoot }
}
