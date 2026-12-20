package org.kostja.reci

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import org.kostja.reci.data.t

internal fun ComposeTestRule.openSettings(section: String? = null, label: String = t("Настройки")) {
    onNodeWithContentDescription(label).performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
    if (section != null) enterSettingsSection(section)
}

internal fun ComposeTestRule.enterSettingsSection(section: String) {
    onNodeWithText(t(section)).performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
}

internal fun ComposeTestRule.confirmThemePreview() {
    val choose = onNodeWithTag("chooseTheme")
    if (isEnabled().matches(choose.fetchSemanticsNode())) {
        choose.performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
    }
}
