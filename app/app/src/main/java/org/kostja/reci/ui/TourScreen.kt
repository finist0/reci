package org.kostja.reci.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.kostja.reci.R
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Labels
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.State
import org.kostja.reci.data.Tutorial
import org.kostja.reci.data.t

// The tour of the hidden tricks: a step to a screen, with what is hidden and the one live part of
// the card it is about. The parts are the app's own components, but their taps and holds change
// only this screen: never the progress, the favourites or the settings, and they open no other
// screen. The steps and their texts come from assets/tutorial.json; the step number is kept in
// the route, so a turned screen stays on it.
@Composable
fun TourScreen(step: Int, onStep: (Int) -> Unit, close: () -> Unit) {
    Prefs.version.intValue
    val p = LocalPalette.current
    val ctx = Tutorial.context(screenReader())
    val steps = Tutorial.steps(ctx)
    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        if (steps.isEmpty()) {
            Header(t("Тур по скрытым приёмам"), close)
            return@Column
        }
        val i = step.coerceIn(0, steps.lastIndex)
        val s = steps[i]
        var feedback by rememberSaveable(i) { mutableStateOf<String?>(null) }
        Row(
            Modifier.fillMaxWidth().padding(start = 26.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(t("Шаг %d из %d", i + 1, steps.size), fontSize = 13.sp, color = p.secondary, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(p.card).clickable(onClick = close).testTag("tour:close"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_clear), t("Закрыть"), tint = p.text, modifier = Modifier.size(20.dp))
            }
        }
        // TalkBack starts each step at its title.
        val title = remember { FocusRequester() }
        LaunchedEffect(i) { runCatching { title.requestFocus() } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(
                t(s.title),
                fontFamily = Serif,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = p.word,
                modifier = Modifier
                    .padding(start = 26.dp, end = 26.dp, top = 8.dp, bottom = 10.dp)
                    .focusRequester(title)
                    .focusable()
                    .semantics { heading() }
                    .testTag("tour:${s.id}"),
            )
            for (line in s.lines.mapNotNull { Tutorial.visible(it, ctx) }) {
                Row(Modifier.padding(start = 26.dp, end = 26.dp, top = 4.dp, bottom = 4.dp)) {
                    Text("•", fontSize = 16.sp, color = p.accent, modifier = Modifier.width(16.dp))
                    Text(t(line), fontSize = 16.sp, lineHeight = 23.sp, color = p.text)
                }
            }
            Box(
                Modifier
                    .padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 10.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(p.card)
                    .padding(horizontal = 12.dp, vertical = 16.dp)
                    .testTag("tour:demo"),
            ) {
                key(i) { TourDemo(s.id) { feedback = it } }
            }
            feedback?.let {
                Text(
                    it,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    color = p.accent,
                    modifier = Modifier.padding(start = 26.dp, end = 26.dp, bottom = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }
                        .testTag("tour:feedback"),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (i > 0) NavCircle(R.drawable.ic_chevron_left, t("Назад"), 54.dp) { onStep(i - 1) }
            val last = i == steps.lastIndex
            Box(
                Modifier
                    .weight(1f)
                    .height(54.dp)
                    .clip(RoundedCornerShape(27.dp))
                    .background(p.accent)
                    .clickable { if (last) close() else onStep(i + 1) }
                    .testTag("tour:next"),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (last) t("Готово") else t("Дальше"), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// The live part of a step. `tell` shows what the gesture would do on a real card.
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun TourDemo(id: String, tell: (String) -> Unit) {
    val p = LocalPalette.current
    when (id) {
        "hold" -> {
            var answered by remember { mutableStateOf<State?>(null) }
            MarksRow(answered, article = false) { a, learnedNow ->
                answered = a
                if (learnedNow) tell(t("Так слово сразу стало бы выученным. Здесь прогресс не меняется."))
            }
        }
        "back" -> {
            var answered by remember { mutableStateOf(State.DONT_KNOW) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NavCircle(R.drawable.ic_chevron_left, t("Предыдущее слово"), 54.dp) { tell(t("Так возвращается прошлая карточка.")) }
                Box(Modifier.weight(1f)) { MarksRow(answered, article = false) { a, _ -> answered = a } }
            }
        }
        "links" -> {
            val w = Tutorial.demoWord() ?: return
            Column(Modifier.padding(horizontal = 6.dp)) {
                WordBody(w, slide = false, onGrammar = { ref ->
                    tell(
                        when {
                            ref.startsWith("forms:") -> t("Так открывается таблица форм.")
                            ref.startsWith("w:") || ref.startsWith("cmp:") -> t("Так открывается карточка слова.")
                            else -> t("Так открывается статья справочника.")
                        }
                    )
                }, explainMarks = false)
            }
        }
        "star" -> {
            var fav by remember { mutableStateOf(false) }
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        onLongClickLabel = t("Список избранного"),
                        onLongClick = { tell(t("Так открывается список избранного.")) },
                    ) { fav = !fav }
                    .testTag("tour:demoStar"),
                contentAlignment = Alignment.Center,
            ) {
                StarIcon(fav, t("Избранное"))
            }
        }
        "learn" -> {
            var sel by remember { mutableStateOf(listOf("L1")) }
            val toggle = { c: String -> sel = if (c in sel) sel - c else sel + c }
            val list = { tell(t("Так открывается список слов.")) }
            val level = Labels.levels.entries.first()
            val topic = Labels.topics.entries.first()
            val mark = Labels.lists.entries.first()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectChip(level.value, "L${level.key}" in sel, onLongClick = list) { toggle("L${level.key}") }
                SelectChip(topic.value, "T:${topic.key}" in sel, onLongClick = list) { toggle("T:${topic.key}") }
                SelectChip(mark.value, mark.key in sel, onLongClick = list) { toggle(mark.key) }
            }
        }
        "search" -> {
            val d = Decks.current
            var dir by remember { mutableStateOf("") }
            var off by remember { mutableStateOf(listOf<String>()) }
            var inText by remember { mutableStateOf(false) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DirChip("${d.target} ⇄ ${d.native}", t("Оба направления"), dir == "") { dir = "" }
                    DirChip("${d.target} → ${d.native}", "${Decks.name(d.target)} → ${Decks.name(d.native)}", dir == d.target) { dir = d.target }
                    DirChip("${d.native} → ${d.target}", "${Decks.name(d.native)} → ${Decks.name(d.target)}", dir == d.native) { dir = d.native }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((type, name) in listOf("words" to "Слова и выражения", "compare" to "Похожие слова", "articles" to "Статьи")) {
                        ToggleChip(t(name), null, type !in off) { off = if (type in off) off - type else off + type }
                    }
                    ToggleChip(t("Перевод"), t("Перевод: искать и в переводах, примерах и тексте статей"), inText, check = true) { inText = !inText }
                }
            }
        }
    }
}
