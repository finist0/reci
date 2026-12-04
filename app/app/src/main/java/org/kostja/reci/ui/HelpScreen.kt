package org.kostja.reci.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Tutorial
import org.kostja.reci.data.t

// Settings → How to use: every trick that is easy to miss, from assets/tutorial.json. Lines about
// another platform, another language learned or something this deck or these settings lack are
// left out; with TalkBack a line about a hold names the action instead. "Show" opens the screen
// the line speaks of.
@Composable
fun HelpScreen(show: (String) -> Unit, back: () -> Unit) {
    Prefs.version.intValue
    val p = LocalPalette.current
    val ctx = Tutorial.context(screenReader())
    var reset by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Header(t("Как пользоваться"), back)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Spacer(Modifier.height(6.dp))
            Panel {
                HelpAction(t("Пройти тур заново"), "help:tour") { show("tour:") }
                HorizontalDivider(Modifier.padding(start = 18.dp), color = p.divider)
                HelpAction(t("Снова показывать подсказки"), "help:hints") {
                    Prefs.showHintsAgain()
                    reset = true
                }
            }
            if (reset) {
                Text(
                    t("Подсказки снова будут показываться."),
                    fontSize = 13.sp,
                    color = p.secondary,
                    modifier = Modifier.padding(start = 26.dp, end = 26.dp, top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            for (section in Tutorial.content.help) {
                val lines = section.items.mapNotNull { item -> Tutorial.visible(item, ctx)?.let { item to it } }
                if (lines.isEmpty()) continue
                GroupTitle(t(section.title))
                Panel {
                    lines.forEachIndexed { i, (item, text) ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 18.dp), color = p.divider)
                        HelpLine(t(text), item.show, show)
                    }
                }
            }
        }
    }
}

@Composable
private fun HelpAction(title: String, tag: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Text(
        title,
        fontSize = 16.sp,
        fontWeight = FontWeight.Medium,
        color = p.accent,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp).testTag(tag),
    )
}

@Composable
private fun HelpLine(text: String, target: String?, show: (String) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 15.sp, lineHeight = 21.sp, color = p.text, modifier = Modifier.weight(1f))
        if (target != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                t("Показать"),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.accent,
                // TalkBack reads the line with the button: a row of bare "Show" buttons says nothing.
                modifier = Modifier.clickable { show(target) }.padding(horizontal = 8.dp, vertical = 8.dp).testTag("show:$target")
                    .semantics { contentDescription = "${t("Показать")}: $text" },
            )
        }
    }
}
