package org.kostja.reci.ui

import android.os.PowerManager
import android.content.Context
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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.MotionDurationScale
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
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
import org.kostja.reci.data.I18n
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.State
import org.kostja.reci.data.Telemetry
import org.kostja.reci.data.TypedAnswer
import org.kostja.reci.data.Word
import java.text.SimpleDateFormat
import java.util.Date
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
    // The card of a tour, shown instead of the user's as a new word: not counted, not answered.
    demo: Word? = null,
    // No strip on the statistics: it would move the card under a tour.
    quiet: Boolean = false,
) {
    Repo.version.intValue
    Prefs.version.intValue
    val p = LocalPalette.current
    val winter = WinterTheme.from(Prefs.themeMode)
    val w = demo ?: Repo.current()

    // Fixed for one showing of a card: answering moves the word to its next stage, but the
    // card on screen keeps the layout it was shown with. A later answer replaces the earlier one.
    val showId: Number = Prefs.studyClock
    val recall = remember(w?.key, showId, demo) { demo == null && w != null && Repo.asksRecall(w) }
    val due = remember(w?.key, showId, demo) { demo == null && w != null && Repo.isDue(Repo.shownProgress(w)) }
    val stage = remember(w?.key, showId, demo) { if (demo != null) t("Новое слово") else w?.let { stageLabel(it) } }
    var revealed by rememberSaveable(w?.key, showId) { mutableStateOf(w != null && Repo.answerOf(w) != null) }
    var answered by remember(w?.key, showId, demo) { mutableStateOf(if (demo != null) null else w?.let { Repo.answerOf(it) }) }
    // «С клавиатуры»: what was typed for the word, once it is checked. Not on the lock card,
    // where a keyboard would open over the keyguard.
    var typed by rememberSaveable(w?.key, showId) { mutableStateOf<String?>(null) }
    val turned = turnedTo(w?.let { "${it.key}#$showId" })
    val typing = w != null && onDone == null && recall && !revealed && asksTyping(w)
    // «Буквами на экране» and «Змейкой из букв»: the word as it is built. A word the snake has no
    // field for gets the tiles.
    val keep = letterKeep()
    val gameId = w?.let { listOf(it.key, showId, it.cyr, it.learnedTag, Prefs.letterSnake, asksLatin(it)) }
    val lettered = w != null && onDone == null && recall && asksLetters(w) && (!revealed || keep.card?.first == gameId)
    val tileRoom = tileRoom()
    val snakeRoom = snakeRoom()
    // The other cards of the deck tell which letters are wrong, so there are none before they are read.
    val game = remember(gameId, lettered, Repo.isLoaded) {
        if (w == null || gameId == null || !lettered) return@remember null
        keep.card?.takeIf { it.first == gameId }?.let { return@remember it.second }
        if (!Repo.isLoaded) return@remember null
        val showing = "${w.key}#$showId"
        val begun = { game: LetterGame -> keep.card = gameId to game }
        val snake = if (Prefs.letterSnake) snakeOf(w, showing, snakeRoom, begun) else null
        snake ?: TileGame.of(w, showing, tileRoom, begun)
    }
    val building = lettered && !revealed && (game != null || !Repo.isLoaded)
    val built = game?.takeIf { it.done }
    val verdict = remember(w?.key, showId, typed, revealed, built) {
        if (w == null || !revealed) null else typed?.let { checkTyped(it, w) } ?: built?.verdict()
    }
    // Once checked, the buttons are there whatever the setting: a near miss is graded by them.
    val marks = (Prefs.useMarks || verdict != null) && !typing && !building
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
    var reporting by remember { mutableStateOf<Word?>(null) }
    val onAnswer = answer@{ a: State, learnedNow: Boolean ->
        if (demo != null) return@answer
        val check = w != null && Repo.isDue(Repo.shownProgress(w))
        if (w != null) {
            if (Repo.answer(w, a, learnedNow)) countAnswer(w, a, learnedNow, onLockScreen = onDone != null)
            answered = a
        }
        // The lock card sends the ping when it starts; an attempt that failed then is retried here.
        if (onDone != null) sendStats()
        revealed = true
        if (learnedNow) {
            checkToast = check
            learnedToast++
            onNext()
        }
    }

    // Opens the card if its word is put together and still green before that, and says whether it did.
    fun openBuilt(): Boolean {
        val whole = game?.takeIf { building && !revealed && it.done } ?: return false
        revealed = true
        TypedAnswer.knows(whole.verdict().kind)?.let { onAnswer(if (it) State.KNOWN else State.DONT_KNOW, false) }
        return true
    }
    // A step from such a word keeps its answer and goes on at once. After a near miss the card opens
    // and stays: the user is to say whether the word was known.
    val second = remember { SecondTap() }
    fun leave(step: () -> Unit) {
        if (!openBuilt()) return step()
        if (answered != null) step()
        second.stepped()
    }
    val toPrevious: () -> Unit = { leave { Repo.step(-1) } }
    val toNext: () -> Unit = { leave(onNext) }

    if (building && built != null) LaunchedEffect(w?.key, showId) {
        // The last letter lands before the card opens. No tile flies on a phone without animations.
        val still = coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        if (!still || built !is TileGame) delay(built.landing.toLong())
        openBuilt()
    }

    val backdrop = remember { WinterBackdrop() }
    Box(Modifier.fillMaxSize().background(p.bg).drops(second)) {
        if (winter != null) WinterArtwork(winter, Modifier.matchParentSize(), backdrop = backdrop)
        CompositionLocalProvider(LocalWinterBackdrop provides backdrop) {
            Column(
                Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    // The field is above the translation it asks by, which can be scrolled to only
                    // if the card ends where the keyboard starts.
                    .then(if (typing) Modifier.imePadding() else Modifier)
            ) {
                TopBar(w.takeIf { onDone == null && demo == null },onSearch, { onGrammar(null) }, onSettings, onCategories)
                val pad = if (short()) 5.dp else 8.dp
                val snake = (game as? SnakeBoard)?.takeIf { building }
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp, vertical = pad)
                                .shadow(3.dp, RoundedCornerShape(28.dp), clip = false)
                                .clip(RoundedCornerShape(28.dp))
                                .winterSurface(p, RoundedCornerShape(28.dp), large = true)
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
                                if (demo == null && !counted && ctx.getSystemService(PowerManager::class.java).isInteractive) {
                                    if (w.imported) {
                                        Repo.markShown(w) {
                                            counted = true
                                            Telemetry.count("cards")
                                        }
                                    } else {
                                        counted = true
                                        if (Repo.markShown(w)) Telemetry.count("cards")
                                    }
                                }
                                onPauseOrDispose {}
                            }
                            key(w.key, showId) {
                                CardText(
                                    top = if (short()) 16.dp else 22.dp,
                                    onReport = { if (onReport != null) onReport(w.key) else reporting = w },
                                    onSchools = onSchools,
                                    star = {
                                        Star(w, Modifier.tourAnchor("card.star"), onList = onFavorites)
                                    },
                                    selectable = onDone == null,
                                ) {
                                    if (stage != null) {
                                        Text(stage, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.accent, modifier = Modifier.tourAnchor("card.stage"))
                                        Spacer(Modifier.height(6.dp))
                                    }
                                    if (verdict != null) VerdictBox(verdict, if (typed == null) built?.slips ?: 0 else 0)
                                    WordBody(
                                        w,
                                        slide = demo == null && Prefs.cardMode == 2 && !Repo.isArticle(w),
                                        onGrammar = onGrammar,
                                        hideWord = recall && !revealed,
                                        onReveal = { revealed = true },
                                        typing = if (building) ({
                                            BuiltWord(game) {
                                                if (!openBuilt()) {
                                                    revealed = true
                                                    onAnswer(State.DONT_KNOW, false)
                                                }
                                            }
                                        }) else if (!typing) null else ({
                                            TypingField(w, turned) { text ->
                                                typed = text
                                                revealed = true
                                                TypedAnswer.knows(checkTyped(text, w).kind)?.let { onAnswer(if (it) State.KNOWN else State.DONT_KNOW, false) }
                                            }
                                        }),
                                        explainMarks = onDone == null,
                                    )
                                }
                            }
                            if (learnedToast > 0) LearnedToast(checkToast, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                    // Lying down, the field stands beside the card.
                    if (snake != null && lying()) BoxWithConstraints(
                        Modifier.fillMaxHeight().padding(end = 14.dp, top = pad, bottom = pad), contentAlignment = Alignment.Center,
                    ) {
                        // Half of the width is left to the card. A field of more rows than there is room for, made
                        // before the phone was turned, keeps all its cells in sight.
                        SnakeField(snake, snakeSide(snake, maxWidth / 2, maxHeight))
                    }
                }
                if (onDone == null && w != null && !quiet && Telemetry.enabled && !Telemetry.noticeClosed) StatsNotice()
                val tiles = (game as? TileGame)?.takeIf { building }
                // The card keeps room for the word so far and the translation, and the field stays clear
                // of the back gesture.
                if (snake != null && !lying()) BoxWithConstraints(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 2.dp)) {
                    SnakeField(snake, snakeSide(snake, maxWidth - 52.dp, maxHeight - 290.dp).coerceAtLeast(SMALLEST_CELL))
                }
                if (w != null && tiles != null && lying()) {
                    OneRow(onPrev = toPrevious, onNext = toNext) { TileRows(tiles, w, Modifier.weight(1f)) }
                } else if (short() && marks && w != null) {
                    // The lock card drops «›» here: «✓» shows the next word and closes the card.
                    OneRow(onPrev = { Repo.step(-1) }, onNext = onDone ?: onNext, done = onDone != null) {
                        MarksRow(answered, Repo.isArticle(w), Modifier.weight(1f), fixedText = true, check = due, onAnswer = onAnswer)
                    }
                } else {
                    if (w != null && tiles != null) TileRows(tiles, w, Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
                    if (marks && w != null) {
                        MarksRow(answered, Repo.isArticle(w), Modifier.padding(horizontal = 14.dp, vertical = 4.dp), check = due, onAnswer = onAnswer)
                    }
                    BottomNav(onPrev = toPrevious, onNext = toNext, onDone = onDone)
                }
            }
            if (building && game is TileGame) FlyingTile(game)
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
    onReport: (() -> Unit)?,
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
    onReport: (() -> Unit)?,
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
                if (onReport != null) ReportFlag(Modifier.tourAnchor("card.flag"), onClick = onReport)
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
        if (Repo.favSaved().isNotEmpty()) {
            Button(
                onClick = { Repo.learnFavSaved() },
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.buttonFill, contentColor = p.buttonLabel),
            ) { Text(t("Вернуть прежние слова")) }
            Spacer(Modifier.height(10.dp))
        }
        Button(
            onClick = onCategories,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = p.buttonFill, contentColor = p.buttonLabel),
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
private fun TopBar(word: Word?, onSearch: () -> Unit, onGrammar: () -> Unit, onSettings: () -> Unit, onCategories: () -> Unit) {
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
    val lang = I18n.lang
    val latin = Prefs.latinFirst
    val formats = remember(lang, latin) {
        val locale = I18n.localeOf(lang, latin)
        listOf("HH:mm", I18n.shortDatePattern(lang)).map { SimpleDateFormat(it, locale) }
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
        Column(Modifier.winterClock(p)) {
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
            DeckChip(word,onCategories, Modifier.weight(1f, fill = false).height(BAR_HEIGHT).widthIn(max = 150.dp).tourAnchor("card.deck"))
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier
                    .height(BAR_HEIGHT)
                    .clip(RoundedCornerShape(50))
                    .winterSurface(p, RoundedCornerShape(50))
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarIcon(R.drawable.ic_search, t("Поиск"), "card.search", onSearch)
                BarIcon(R.drawable.ic_book, t("Грамматика"), "card.reference", onGrammar)
                BarIcon(R.drawable.ic_settings, t("Настройки"), "card.settings", onSettings)
            }
        }
    }
}

@Composable
private fun BarIcon(icon: Int, description: String, anchor: String, onClick: () -> Unit) {
    Box(
        Modifier
            .tourAnchor(anchor)
            .size(if (narrow()) 40.dp else 42.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), description, tint = LocalPalette.current.secondary, modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun DeckChip(word: Word?, onCategories: () -> Unit, modifier: Modifier) {
    val p = LocalPalette.current
    val cats = Repo.categories
    val first = Decks.sectionOnCard(cats,word?.importedSections.orEmpty())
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
            .winterSurface(p, RoundedCornerShape(50))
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

// In the corner of a card, the one being learned or one opened from anywhere.
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun BoxScope.Star(w: Word, modifier: Modifier = Modifier, onList: () -> Unit) {
    val fav = Repo.starred(w)
    Box(
        Modifier
            .align(Alignment.TopEnd)
            .padding(top = 10.dp, end = 10.dp)
            .then(modifier)
            .size(44.dp)
            .clip(CircleShape)
            // A check box, as the star of a row in the list of starred cards: a screen reader says
            // whether the card is starred. Not toggleable(), which takes no hold.
            .combinedClickable(role = Role.Checkbox, onLongClickLabel = t("Список избранного"), onLongClick = onList) { Repo.toggleFav(w) }
            .semantics { toggleableState = ToggleableState(fav) },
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
        Icon(painterResource(R.drawable.ic_check), null, tint = LocalPalette.current.markLabel, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (check) t("Проверка пройдена") else t("Слово отмечено выученным"), color = LocalPalette.current.markLabel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

// TalkBack is on: a hold is then an item of the actions menu, not a gesture, and the help and
// the tours say so. Switched on or off while the screen is open, it is noticed at once. Tests set
// readerRuns and readerWatch, as no TalkBack runs on their devices.
@Composable
fun screenReader(): Boolean {
    val ctx = LocalContext.current
    var on by remember(ctx) { mutableStateOf(readerRuns(ctx)) }
    DisposableEffect(ctx) {
        val stop = readerWatch(ctx) { on = readerRuns(ctx) }
        // It may have changed between the first look and the watch.
        on = readerRuns(ctx)
        onDispose { stop() }
    }
    return on
}

internal var readerRuns: (Context) -> Boolean = {
    it.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
}

// Calls back on the main thread when the reader is switched on or off; gives what ends the watch.
internal var readerWatch: (Context, () -> Unit) -> () -> Unit = { ctx, changed ->
    val service = ctx.getSystemService(AccessibilityManager::class.java)
    val listener = AccessibilityManager.TouchExplorationStateChangeListener { changed() }
    service?.addTouchExplorationStateChangeListener(listener)
    val stop: () -> Unit = { service?.removeTouchExplorationStateChangeListener(listener) }
    stop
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
                .winterSurface(p, RoundedCornerShape(18.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Mark(
                if (article) t("Перечитать позже") else t("Не знаю"),
                if (article) fit(t("Перечитать позже"), t("Позже")) else t("Не знаю"),
                answered == State.DONT_KNOW,
                if (article) p.secondary else MarkDontKnow,
                if (article) p.markLabel else Color.White,
                Modifier.weight(1f),
                style,
            ) { onAnswer(State.DONT_KNOW, false) }
            val knowLabel = if (article) fit(t("Не показывать"), t("Скрыть")) else t("Знаю")
            Mark(
                if (article) t("Не показывать") else t("Знаю"),
                knowLabel,
                answered == State.KNOWN,
                p.known,
                p.markLabel,
                Modifier.weight(1f).tourAnchor(if (article) "card.hide" else "card.know", knowLabel),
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
    onColor: Color,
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
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (selected) onColor else color))
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            style = style,
            color = if (selected) onColor else LocalPalette.current.text,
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
                .winterSurface(p, RoundedCornerShape(height / 2), next = true, normal = p.buttonFill)
                .clickable(onClick = onDone ?: onNext),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onDone != null) {
                Icon(painterResource(R.drawable.ic_check), null, tint = p.buttonLabel, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(t("Готово"), color = p.buttonLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            } else {
                Text(t("Дальше"), color = p.buttonLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Icon(painterResource(R.drawable.ic_arrow_forward), null, tint = p.buttonLabel, modifier = Modifier.size(20.dp))
            }
        }
        if (onDone != null) NavCircle(R.drawable.ic_chevron_right, t("Следующее слово"), height, onNext)
    }
}

@Composable
private fun OneRow(onPrev: () -> Unit, onNext: () -> Unit, done: Boolean = false, content: @Composable RowScope.() -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavCircle(R.drawable.ic_chevron_left, t("Предыдущее слово"), 46.dp, onPrev)
        content()
        Box(
            Modifier.size(46.dp).clip(CircleShape).winterSurface(p, CircleShape, next = true, normal = p.buttonFill).clickable(onClick = onNext),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(if (done) R.drawable.ic_check else R.drawable.ic_arrow_forward),
                if (done) t("Готово") else t("Дальше"),
                tint = p.buttonLabel,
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
            .winterSurface(p, CircleShape)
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
