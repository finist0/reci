package org.kostja.reci.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Tutorial
import org.kostja.reci.data.t

// Settings → How to use: each question a card of its own, its answer under it, the cards in
// sections, from assets/tutorial.json (Tutorial.page leaves out what is of another platform,
// another language learned, or something this deck or these settings lack; with TalkBack a line
// about a hold names the action instead). A section with a tour has «Показать на экране ›»: it
// opens the screen and starts its tour (`show`, by the id of the tour). "Show the tours again"
// makes the tours wait again and goes to the card, where the first of them starts.
@Composable
fun HelpScreen(showTours: () -> Unit, show: (String) -> Unit, back: () -> Unit) {
    Prefs.version.intValue
    // A star added or taken away brings or drops the link to the tour of the favourites.
    Repo.version.intValue
    val p = LocalPalette.current
    val page = Tutorial.page(Tutorial.content.help, Tutorial.context(screenReader()))
    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Header(t("Как пользоваться"), back)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Spacer(Modifier.height(6.dp))
            Panel { HelpAction(t("Показать туры заново"), "help:tours", showTours) }
            for (section in page) {
                SectionTitle(t(section.title), section.show, show)
                Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (card in section.cards) HelpCard(card)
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

// The name of a section over its cards, and the link to its tour at the other end of the line.
@Composable
private fun SectionTitle(title: String, tour: String?, show: (String) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(start = 26.dp, end = 12.dp, top = 14.dp, bottom = 4.dp).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title.uppercase(),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
            color = p.accent,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (tour != null) {
            Box(
                Modifier
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable { show(tour) }
                    .padding(horizontal = 12.dp)
                    // TalkBack reads the section with the link: a row of bare links says nothing.
                    .semantics { contentDescription = "${t("Показать на экране")}: $title" }
                    .testTag("help.show:$tour"),
                contentAlignment = Alignment.Center,
            ) {
                Text(t("Показать на экране") + " ›", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = p.link)
            }
        }
    }
}

// A question in bold with the lines of its answer, read by TalkBack as one.
@Composable
private fun HelpCard(card: Tutorial.ShownCard) {
    val p = LocalPalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.card)
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) {}
            .testTag("help.card"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(t(card.title), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = p.text)
        for (line in card.lines) Text(t(line), fontSize = 15.sp, lineHeight = 21.sp, color = p.text)
    }
}
