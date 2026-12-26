package org.kostja.reci

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import org.kostja.reci.data.t
import org.kostja.reci.ui.WinterTheme

internal fun ComposeTestRule.openSettings(section: String? = null, label: String = t("Настройки")) {
    onNodeWithContentDescription(label).performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
    if (section != null) enterSettingsSection(section)
}

internal fun ComposeTestRule.enterSettingsSection(section: String) {
    onNodeWithText(t(section)).performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
}

// The row of the winter themes has only those in sight, so the theme is brought there first.
internal fun ComposeTestRule.winterTheme(mode: String): SemanticsNodeInteraction {
    onNodeWithTag("winterRow").performScrollToIndex(WinterTheme.entries.first { it.mode == mode }.ordinal)
    waitForIdle()
    return onNodeWithTag("theme:$mode")
}

// By the tag of a theme on its page. The row comes back first where the glass is open in its place.
internal fun ComposeTestRule.pickTheme(tag: String) {
    if (onAllNodesWithTag("applyTheme").fetchSemanticsNodes().isNotEmpty()) {
        onNodeWithTag("applyTheme").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
    }
    val mode = tag.removePrefix("theme:")
    val theme = if (WinterTheme.from(mode) != null) winterTheme(mode) else onNodeWithTag(tag)
    theme.performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
}
