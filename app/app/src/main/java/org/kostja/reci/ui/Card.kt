package org.kostja.reci.ui

import android.os.PowerManager
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import org.kostja.reci.data.Accents
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import android.content.ClipData
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.kostja.reci.R
import org.kostja.reci.data.Labels
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.kostja.reci.data.Telemetry
import org.kostja.reci.data.Tutorial
import org.kostja.reci.data.Word
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.kostja.reci.data.t

@Composable
fun CardScreen(
    onNext: () -> Unit,
    // Set on the lock screen: closes the card, while onNext only flips to the next word.
    onDone: (() -> Unit)? = null,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onCategories: () -> Unit,
    onFavorites: () -> Unit,
    onGrammar: (String?) -> Unit,
    // Set on the lock screen, where a report is written in the app after unlocking.
    onReport: ((String) -> Unit)? = null,
    onSchools: () -> Unit,
    onTour: () -> Unit = {},
) {
    Repo.version.intValue
    Prefs.version.intValue
    val p = LocalPalette.current
    val w = Repo.current()

    // Fixed for one showing of a card: answering moves the word to its next stage, but the
    // card on screen keeps the layout it was shown with. A later answer replaces the earlier one.
    val showId = Prefs.cardCount
    val recall = remember(w?.key, showId) { w != null && Repo.asksRecall(w) }
    val due = remember(w?.key, showId) { w != null && Repo.isDue(Repo.shownProgress(w)) }
    val stage = remember(w?.key, showId) { w?.let { stageLabel(it) } }
    var revealed by rememberSaveable(w?.key, showId) { mutableStateOf(w != null && Repo.answerOf(w) != null) }
    var answered by remember(w?.key, showId) { mutableStateOf(w?.let { Repo.answerOf(it) }) }
    val fresh = remember(w?.key, showId) {
        w != null && !Repo.isArticle(w) && Repo.shownProgress(w).let { it.phase <= Repo.INTRO && it.streak == 0 }
    }
    var hintCounted by remember(w?.key, showId) { mutableStateOf(false) }
    var hint by remember(w?.key, showId) { mutableStateOf(false) }
    // A long press on «Знаю» moves on at once, so a toast shows that it worked: the word learned,
    // or the check passed.
    var learnedToast by remember { mutableIntStateOf(0) }
    var checkToast by remember { mutableStateOf(false) }
    LaunchedEffect(learnedToast) {
        if (learnedToast > 0) {
            delay(2500)
            learnedToast = 0
        }
    }
    // A first star tells where the starred cards are; the list opens from the hint too.
    var favHint by remember { mutableIntStateOf(0) }
    LaunchedEffect(favHint) {
        if (favHint > 0) {
            delay(5000)
            favHint = 0
        }
    }
    // The invitation to the tour or a hint at a first meeting (Tutorial), one thing at a time:
    // asked once per showing of a card, never on the lock screen, and not while another hint is up.
    // What came up stays on a return from another screen and when the activity is recreated:
    // asking again would find the day's hint or invitation spent.
    var tutorialHint by rememberSaveable(w?.key, showId) { mutableStateOf<String?>(null) }
    var inviting by rememberSaveable(w?.key, showId) { mutableStateOf(false) }
    var tutorialAsked by rememberSaveable(w?.key, showId) { mutableStateOf(false) }
    LaunchedEffect(w?.key, showId) {
        if (w != null && onDone == null && !tutorialAsked) {
            tutorialAsked = true
            inviting = Tutorial.inviteNow(busy = hint || favHint > 0)
            val id = Tutorial.meets(w)
            if (!inviting && id != null && Tutorial.ask(id, busy = hint || favHint > 0)) tutorialHint = id
        }
    }
    var reporting by remember { mutableStateOf<Word?>(null) }
    val onAnswer = { a: State, learnedNow: Boolean ->
        val check = w != null && Repo.isDue(Repo.shownProgress(w))
        if (w != null) {
            if (Repo.answer(w, a, learnedNow)) countAnswer(w, a, learnedNow, onLockScreen = onDone != null)
            answered = a
        }
        // The lock card sends the ping when it starts; an attempt that failed then is retried here.
        if (onDone != null) sendStats()
        revealed = true
        if (learnedNow) {
            Prefs.hintDone = true
            hint = false
            checkToast = check
            learnedToast++
            onNext()
        } else if (a == State.KNOWN && fresh && !hintCounted) {
            hintCounted = true
            hint = Prefs.hintAfterNewKnown()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(p.bg)
            .systemBarsPadding()
    ) {
        TopBar(onSearch, { onGrammar(null) }, onSettings, onCategories)
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = if (short()) 5.dp else 8.dp)
                .shadow(3.dp, RoundedCornerShape(28.dp), clip = false)
                .clip(RoundedCornerShape(28.dp))
                .background(p.card)
        ) {
            if (w == null) {
                if (Repo.isLoaded) {
                    if (Repo.exhausted.value) Empty(onCategories) else LaunchedEffect(Unit) { Repo.step(1) }
                }
                return@Box
            }
            // The lock card is created and resumed while the screen is off; count the word
            // once the screen is actually on, and once only across activity recreation.
            val ctx = LocalContext.current
            var counted by rememberSaveable(w.key, showId) { mutableStateOf(false) }
            LifecycleResumeEffect(w.key, showId) {
                if (!counted && ctx.getSystemService(PowerManager::class.java).isInteractive) {
                    counted = true
                    if (Repo.markShown(w)) Telemetry.count("cards")
                }
                onPauseOrDispose {}
            }
            key(w.key, showId) {
                CardText(
                    top = if (short()) 16.dp else 22.dp,
                    onReport = { if (onReport != null) onReport(w.key) else reporting = w },
                    onSchools = onSchools,
                    star = {
                        Star(
                            w, Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp),
                            onStarred = { if (Prefs.favHintNow()) favHint++ },
                            onList = onFavorites,
                        )
                    },
                    selectable = onDone == null,
                ) {
                    if (stage != null) {
                        Text(stage, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.accent)
                        Spacer(Modifier.height(6.dp))
                    }
                    WordBody(
                        w,
                        slide = Prefs.cardMode == 2 && !Repo.isArticle(w),
                        onGrammar = onGrammar,
                        hideWord = recall && !revealed,
                        onReveal = { revealed = true },
                        explainMarks = onDone == null,
                    )
                }
            }
            // The toasts of an answer cover the hint for a while; it stays until closed or the card changes.
            if (learnedToast > 0) LearnedToast(checkToast, Modifier.align(Alignment.BottomCenter))
            else if (favHint > 0) FavHint(Modifier.align(Alignment.BottomCenter)) { favHint = 0; onFavorites() }
            else tutorialHint?.let { id ->
                TutorialHint(id, Modifier.align(Alignment.BottomCenter)) {
                    Tutorial.close(id)
                    tutorialHint = null
                }
            }
        }
        if (onDone == null && w != null && !Telemetry.noticeClosed) StatsNotice()
        if (Prefs.useMarks && w != null && hint) LongPressHint { hint = false; Prefs.hintDone = true }
        if (inviting) {
            TourInvite(
                onLater = {
                    Tutorial.later()
                    inviting = false
                },
                onShow = {
                    inviting = false
                    onTour()
                },
            )
        }
        if (short() && Prefs.useMarks && w != null) {
            // The lock card drops «›» here: «✓» shows the next word and closes the card.
            OneRow(
                answered,
                Repo.isArticle(w),
                due,
                onAnswer,
                onPrev = { Repo.step(-1) },
                onNext = onDone ?: onNext,
                done = onDone != null,
            )
        } else {
            if (Prefs.useMarks && w != null) {
                MarksRow(answered, Repo.isArticle(w), Modifier.padding(horizontal = 14.dp, vertical = 4.dp), check = due, onAnswer = onAnswer)
            }
            BottomNav(onPrev = { Repo.step(-1) }, onNext = onNext, onDone = onDone)
        }
    }
    reporting?.let { ReportDialog(it) { reporting = null } }
}

// The scrolling text of a card. The star, the flag and the school button scroll with it; the
// flag and the school button come after the text, in the bottom corner of a short card and at
// the end of a long one.
@Composable
fun CardText(
    top: Dp,
    onReport: () -> Unit,
    onSchools: (() -> Unit)?,
    star: @Composable BoxScope.() -> Unit = {},
    // In the app the text of a card can be selected and copied; not on the lock screen.
    selectable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (selectable) {
        // The container takes the whole card: a tap anywhere on it, below the text too, drops
        // the selection.
        val clipboard = LocalClipboard.current
        CompositionLocalProvider(LocalClipboard provides remember(clipboard) { Unstressed(clipboard) }) {
            TextSelection(Modifier.fillMaxSize()) { CardScroll(top, onReport, onSchools, star, content) }
        }
    } else {
        CardScroll(top, onReport, onSchools, star, content)
    }
}

@Composable
private fun CardScroll(
    top: Dp,
    onReport: () -> Unit,
    onSchools: (() -> Unit)?,
    star: @Composable BoxScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalPalette.current
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = maxHeight)) {
            Box(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 24.dp, end = 24.dp, top = top), content = content)
                star()
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp, end = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                if (onSchools != null && Decks.current.target == "sr") SchoolsButton(onClick = onSchools)
                ReportFlag(onClick = onReport)
            }
        }
        // Text cut by the card edge fades out instead of ending mid-line.
        if (scroll.canScrollForward) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(16.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, p.card)))
            )
        }
    }
}

// What the user is asked to do with this card, shown above it.
private fun stageLabel(w: Word): String? {
    if (Repo.isArticle(w)) return null
    val pr = Repo.shownProgress(w)
    val what = if (Prefs.cardMode == 2) t("перевод") else t("слово")
    return when {
        Repo.isDue(pr) -> t("Проверка: вспомните %s", what)
        pr.phase == Repo.RECALL -> t("Вспомните %s · «Знаю» %d из 3", what, pr.streak)
        pr.phase == Repo.LEARNED -> t("Выучено")
        pr.state == State.DONT_KNOW || pr.state == State.UNSURE -> t("Ещё раз: запомните слово")
        else -> t("Новое слово")
    }
}

@Composable
private fun Empty(onCategories: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(t("Здесь пока пусто"), fontFamily = Serif, fontSize = 24.sp, color = p.word)
        Spacer(Modifier.height(8.dp))
        Text(t("В выбранных разделах не осталось слов"), fontSize = 15.sp, color = p.secondary)
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onCategories,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = Color.White),
        ) { Text(t("Выбрать слова")) }
    }
}

private val BAR_HEIGHT = 44.dp

// On a small screen the bars around the card get tighter, so the card keeps room for its text.
@Composable
private fun narrow() = LocalConfiguration.current.screenWidthDp < 400

@Composable
private fun short() = LocalConfiguration.current.screenHeightDp < 700

@Composable
private fun TopBar(onSearch: () -> Unit, onGrammar: () -> Unit, onSettings: () -> Unit, onCategories: () -> Unit) {
    val p = LocalPalette.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // The clock ticks only while the card is visible, so it costs nothing with the screen off.
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1000L * (60 - (now / 1000) % 60))
            }
        }
    }
    val formats = remember {
        val ru = Locale.forLanguageTag("ru")
        listOf("HH:mm", "EEE, d MMM").map { SimpleDateFormat(it, ru) }
    }
    val date = Date(now)
    val narrow = narrow()
    val density = LocalDensity.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = if (narrow) 16.dp else 20.dp, end = 12.dp, top = if (short()) 2.dp else 6.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        // The clock and the date keep their size with a larger system font: the bar has no room
        // for them to grow.
        Column {
            Text(
                formats[0].format(date),
                fontSize = with(density) { (if (narrow) 26.dp else 32.dp).toSp() },
                fontWeight = FontWeight.Medium,
                color = p.text,
                lineHeight = with(density) { (if (narrow) 28.dp else 34.dp).toSp() },
                maxLines = 1,
            )
            Text(formats[1].format(date), fontSize = with(density) { 13.dp.toSp() }, color = p.secondary, maxLines = 1)
        }
        // The font's internal leading puts the clock digits a little below the box top. The
        // icons never shrink: the deck chip gives up its width first.
        Row(
            Modifier.weight(1f, fill = false).padding(start = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DeckChip(onCategories, Modifier.weight(1f, fill = false).height(BAR_HEIGHT).widthIn(max = 150.dp))
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier
                    .height(BAR_HEIGHT)
                    .clip(RoundedCornerShape(50))
                    .background(p.card)
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarIcon(R.drawable.ic_search, t("Поиск"), onSearch)
                BarIcon(R.drawable.ic_book, t("Грамматика"), onGrammar)
                BarIcon(R.drawable.ic_settings, t("Настройки"), onSettings)
            }
        }
    }
}

@Composable
private fun BarIcon(icon: Int, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(if (narrow()) 40.dp else 42.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), description, tint = LocalPalette.current.secondary, modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun DeckChip(onCategories: () -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    val cats = Prefs.categories
    val first = cats.minOrNull()
    val title = when {
        first == null -> "—"
        first.startsWith("L") -> Labels.category(first).substringBefore(' ')
        else -> Labels.category(first)
    }
    val more = if (cats.size > 1) " +${cats.size - 1}" else ""
    // Known words out of all words in the chosen sections, the marked ones included.
    val (known, total) = remember(Repo.version.intValue, cats) {
        var k = 0
        var t = 0
        for (w in Repo.words) {
            if (cats.none { Repo.inCategory(w, it) }) continue
            t++
            if (Repo.progress(w).state == State.KNOWN) k++
        }
        k to t
    }
    // Short of room, the chip drops the count, then the "+N" of further sections, and only
    // then cuts the title.
    val style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    Layout(
        content = {
            Text(
                title,
                style = style,
                color = p.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(painterResource(R.drawable.ic_expand_more), null, tint = p.accent, modifier = Modifier.size(18.dp))
            Text(more, style = style, color = p.accent, maxLines = 1)
            if (Repo.isLoaded) Text("  $known/$total", fontSize = 13.sp, color = p.secondary, maxLines = 1)
        },
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(p.card)
            .clickable(onClick = onCategories)
            .padding(start = 14.dp, end = 8.dp),
    ) { items, c ->
        val icon = items[1].measure(Constraints())
        val titleWidth = items[0].maxIntrinsicWidth(c.maxHeight)
        val moreWidth = items[2].maxIntrinsicWidth(c.maxHeight)
        val count = items.getOrNull(3)
            ?.takeIf { titleWidth + moreWidth + it.maxIntrinsicWidth(c.maxHeight) + icon.width <= c.maxWidth }
            ?.measure(Constraints())
        val plus = items[2].takeIf { titleWidth + moreWidth + icon.width <= c.maxWidth }?.measure(Constraints())
        val room = c.maxWidth - icon.width - (count?.width ?: 0) - (plus?.width ?: 0)
        val text = items[0].measure(Constraints(maxWidth = room.coerceAtLeast(0)))
        val height = maxOf(c.minHeight, text.height, icon.height)
        layout(text.width + (plus?.width ?: 0) + (count?.width ?: 0) + icon.width, height) {
            var x = 0
            for (item in listOfNotNull(text, plus, count, icon)) {
                item.placeRelative(x, (height - item.height) / 2)
                x += item.width
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun Star(w: Word, modifier: Modifier, onStarred: () -> Unit, onList: () -> Unit) {
    val fav = Repo.progress(w).fav
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .combinedClickable(onLongClickLabel = t("Список избранного"), onLongClick = onList) {
                Repo.toggleFav(w)
                if (!fav) onStarred()
            },
        contentAlignment = Alignment.Center,
    ) {
        StarIcon(fav, t("Избранное"))
    }
}

// The star of a card and of a row in the list of starred cards.
@Composable
fun StarIcon(fav: Boolean, label: String) {
    Icon(
        painterResource(if (fav) R.drawable.ic_star else R.drawable.ic_star_border),
        label,
        tint = if (fav) MarkUnsure else LocalPalette.current.faint,
        modifier = Modifier.size(24.dp),
    )
}

@Composable
private fun FavHint(modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MarkUnsure)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
            .testTag("favHint"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_star), null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(t("Добавлено в избранное. Весь список — удерживайте звёздочку"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun LearnedToast(check: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier
            .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
            .clip(RoundedCornerShape(50))
            .background(LocalPalette.current.known)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_check), null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (check) t("Проверка пройдена") else t("Слово отмечено выученным"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

// A hint at a first meeting (Tutorial), from assets/tutorial.json: a strip with a close button, read
// out by TalkBack when it appears.
@Composable
fun TutorialHint(id: String, modifier: Modifier = Modifier, onClose: () -> Unit) {
    val p = LocalPalette.current
    val text = Tutorial.hintText(id, Tutorial.context(screenReader())) ?: return
    Row(
        modifier
            .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
            .fillMaxWidth()
            .shadow(3.dp, RoundedCornerShape(14.dp), clip = false)
            .clip(RoundedCornerShape(14.dp))
            .background(p.highlight)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(start = 14.dp, top = 8.dp, bottom = 8.dp)
            .testTag("hint:$id"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            t(text),
            fontSize = 13.sp,
            color = p.text,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = t("Закрыть"), onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Text("✕", fontSize = 15.sp, color = p.secondary)
        }
    }
}

// The invitation to the tour (Tutorial), over the answer buttons until answered or the card changes.
@Composable
private fun TourInvite(onLater: () -> Unit, onShow: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(p.highlight)
            .padding(start = 14.dp, top = 4.dp, bottom = 4.dp, end = 4.dp)
            .testTag("tourInvite"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(t(Tutorial.content.invite?.text ?: ""), fontSize = 13.sp, color = p.text, lineHeight = 18.sp, modifier = Modifier.weight(1f))
        Text(
            t("Позже"),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = p.secondary,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onLater).padding(horizontal = 10.dp, vertical = 10.dp),
        )
        Text(
            t("Показать"),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = p.accent,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onShow).padding(horizontal = 10.dp, vertical = 10.dp)
                .testTag("tourInvite:show"),
        )
    }
}

// TalkBack is on: a hold is then an item of the actions menu, not a gesture, and hints say so.
@Composable
fun screenReader(): Boolean =
    LocalContext.current.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

@Composable
private fun LongPressHint(onClose: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(p.highlight)
            .padding(start = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (screenReader()) t("Слово уже знакомо? В действиях «Знаю» выберите «Отметить выученным».")
            else t("Слово уже знакомо? Удерживайте «Знаю» — оно сразу станет выученным."),
            fontSize = 13.sp,
            color = p.text,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Text("✕", fontSize = 15.sp, color = p.secondary)
        }
    }
}

// Long-press on «Знаю» marks a word the user already knows as learned at once. Articles are
// read, not learned, so their buttons only say whether to show them again.
@Composable
fun MarksRow(
    answered: State?,
    article: Boolean,
    modifier: Modifier = Modifier,
    // In the one-row bar of a small screen the labels keep their size with a larger system font.
    fixedText: Boolean = false,
    // A check of a learned word, where the hold of «Знаю» passes the check.
    check: Boolean = false,
    onAnswer: (State, Boolean) -> Unit,
) {
    val p = LocalPalette.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = if (fixedText) MARK_STYLE.copy(fontSize = with(density) { 14.dp.toSp() }) else MARK_STYLE
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // Each mark gets half the row; an article label that does not fit there gives way to
        // its short form.
        val half = (maxWidth - 12.dp) / 2
        fun fit(full: String, brief: String) =
            if (with(density) { measurer.measure(full, style).size.width.toDp() } + 27.dp <= half) full else brief
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(p.card)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Mark(
                if (article) t("Перечитать позже") else t("Не знаю"),
                if (article) fit(t("Перечитать позже"), t("Позже")) else t("Не знаю"),
                answered == State.DONT_KNOW,
                if (article) p.secondary else MarkDontKnow,
                Modifier.weight(1f),
                style,
            ) { onAnswer(State.DONT_KNOW, false) }
            Mark(
                if (article) t("Не показывать") else t("Знаю"),
                if (article) fit(t("Не показывать"), t("Скрыть")) else t("Знаю"),
                answered == State.KNOWN,
                p.known,
                Modifier.weight(1f),
                style,
                onLongClick = if (article) null else ({ onAnswer(State.KNOWN, true) }),
                onLongClickLabel = if (check) t("Проверка пройдена") else t("Отметить выученным"),
            ) { onAnswer(State.KNOWN, false) }
        }
    }
}

private val MARK_STYLE = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun Mark(
    name: String,
    label: String,
    selected: Boolean,
    color: Color,
    modifier: Modifier,
    style: TextStyle,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) color else Color.Transparent)
            // TalkBack offers the hold as a named action.
            .combinedClickable(onLongClickLabel = onLongClickLabel, onLongClick = onLongClick, onClick = onClick)
            .padding(vertical = if (short()) 8.dp else 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (selected) Color.White else color))
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            style = style,
            color = if (selected) Color.White else LocalPalette.current.text,
            maxLines = 1,
            // A short label still reads out in full.
            modifier = if (label == name) Modifier else Modifier.semantics { contentDescription = name },
        )
    }
}

@Composable
private fun BottomNav(onPrev: () -> Unit, onNext: () -> Unit, onDone: (() -> Unit)?) {
    val p = LocalPalette.current
    val short = short()
    val height = if (short) 46.dp else 54.dp
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = if (short) 4.dp else 6.dp, bottom = if (short) 8.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavCircle(R.drawable.ic_chevron_left, t("Предыдущее слово"), height, onPrev)
        Row(
            Modifier
                .weight(1f)
                .height(height)
                .clip(RoundedCornerShape(height / 2))
                .background(p.accent)
                .clickable(onClick = onDone ?: onNext),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onDone != null) {
                Icon(painterResource(R.drawable.ic_check), null, tint = Color.White, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(t("Готово"), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            } else {
                Text(t("Дальше"), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Icon(painterResource(R.drawable.ic_arrow_forward), null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        if (onDone != null) NavCircle(R.drawable.ic_chevron_right, t("Следующее слово"), height, onNext)
    }
}

@Composable
private fun OneRow(
    answered: State?,
    article: Boolean,
    check: Boolean,
    onAnswer: (State, Boolean) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    done: Boolean,
) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavCircle(R.drawable.ic_chevron_left, t("Предыдущее слово"), 46.dp, onPrev)
        MarksRow(answered, article, Modifier.weight(1f), fixedText = true, check = check, onAnswer = onAnswer)
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(p.accent).clickable(onClick = onNext),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(if (done) R.drawable.ic_check else R.drawable.ic_arrow_forward),
                if (done) t("Готово") else t("Дальше"),
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
internal fun NavCircle(icon: Int, description: String, size: Dp, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(p.card)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), description, tint = p.text, modifier = Modifier.size(28.dp))
    }
}

// Text copied from a card leaves its stress marks behind: pasted elsewhere they only get in the way.
private class Unstressed(private val base: Clipboard) : Clipboard by base {
    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val text = clipEntry?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
        base.setClipEntry(if (text == null) clipEntry else ClipData.newPlainText("text", Accents.copied(text.toString())).toClipEntry())
    }
}
