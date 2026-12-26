package org.kostja.reci.ui

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.kostja.reci.R
import org.kostja.reci.data.AnswerWays
import org.kostja.reci.data.LibraryBackup
import org.kostja.reci.data.Backup
import org.kostja.reci.data.Decks
import org.kostja.reci.data.FontSize
import org.kostja.reci.data.I18n
import org.kostja.reci.data.Labels
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Repo
import org.kostja.reci.data.Speaker
import org.kostja.reci.data.StudyDays
import org.kostja.reci.data.Telemetry
import org.kostja.reci.lock.LockActivity
import org.kostja.reci.lock.LockService
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Calendar
import java.util.Date
import java.util.Locale
import org.kostja.reci.data.t
import org.kostja.reci.data.plural

private fun canNotify(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
    PackageManager.PERMISSION_GRANTED

// After two refusals Android stops asking, so the row leads to the app's system page instead.
internal fun afterCallsRequest(activity: Activity, granted: Boolean) {
    if (granted || ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.READ_PHONE_STATE)) return
    activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}")))
}


private fun ignoresBattery(ctx: Context) =
    ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

enum class SettingsPage(val title: String) {
    Root("Настройки"),
    Progress("Мой прогресс"),
    Learning("Карточки и обучение"),
    Themes("Тема"),
    Lock("Экран блокировки и разрешения"),
    Data("Данные и прогресс"),
    Feedback("Обратная связь"),
    About("О приложении"),
}

@Composable
fun SettingsScreen(
    openCategories: () -> Unit,
    openSchools: () -> Unit,
    back: () -> Unit,
    lockGuide: Boolean = false,
    openHelp: () -> Unit = {},
    showTours: () -> Unit = {},
    page: SettingsPage = if (lockGuide) SettingsPage.Lock else SettingsPage.Root,
    openPage: (SettingsPage) -> Unit = {},
    openShare: () -> Unit = {},
    openWord: (String) -> Unit = {},
) {
    Prefs.version.intValue
    Repo.version.intValue
    val p = LocalPalette.current
    val ctx = LocalContext.current
    // System permission state can change while the user is away in system settings.
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose {}
    }
    tick
    val overlay = Settings.canDrawOverlays(ctx)
    val notify = canNotify(ctx)
    val battery = ignoresBattery(ctx)
    val calls = LockActivity.canReadCalls(ctx)
    val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val callsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        tick++
        (ctx as? Activity)?.let { afterCallsRequest(it, granted) }
    }
    val scope = rememberCoroutineScope()
    val toast = { text: String -> Toast.makeText(ctx, text, Toast.LENGTH_LONG).show() }
    var confirmReset by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    var whatSent by remember { mutableStateOf(false) }
    var helping by remember { mutableStateOf(false) }
    var confirmArticles by remember { mutableStateOf<String?>(null) }
    var showPermissions by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Speaker.connect() }

    Column(Modifier.fillMaxSize().background(p.bg).systemBarsPadding()) {
        Header(t(page.title), back, wrap = page != SettingsPage.Root)
        val scroll = rememberScrollState()
        BoxWithConstraints(Modifier.weight(1f).testTag("settingsViewport")) {
            val previewHeight = maxHeight / 2
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                when (page) {
                    SettingsPage.Root -> SettingsRoot(openCategories, openHelp, showTours, openShare, openPage) { writing = true }
                    SettingsPage.Progress -> SettingsProgress(tick, openWord)
                    SettingsPage.Learning -> SettingsLearning()
                    SettingsPage.Lock -> {
                        if (lockGuide) LockGuide(Prefs.lockEnabled && overlay)
                        Panel {
                            Toggle(
                                t("Карточка при включении экрана"), null, Prefs.lockEnabled, highlight = lockGuide && !Prefs.lockEnabled,
                            ) {
                                Prefs.lockEnabled = it
                                if (it && !notify && Build.VERSION.SDK_INT >= 33) {
                                    notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                LockService.sync(ctx)
                            }
                            if (Prefs.lockEnabled) {
                                Line()
                                Permission(t("Поверх других окон"), t("Без этого Android не покажет карточку"), overlay, highlight = lockGuide && !overlay) {
                                    ctx.startActivity(
                                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                                    )
                                }
                                if (!overlay) RestrictedHint()
                                Line()
                                Permission(t("Уведомления"), t("Для слов на повторение в шторке"), notify) {
                                    if (Build.VERSION.SDK_INT >= 33) notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                Line()
                                Permission(t("Без ограничений батареи"), t("Нужно, только если карточки пропадают"), battery) {
                                    ctx.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                                    )
                                }
                                if (!battery) BatteryHint()
                                if (Prefs.skipDuringCalls) {
                                    Line()
                                    Permission(t("Звонки"), t("Надёжнее понять, идёт ли звонок"), calls) {
                                        callsLauncher.launch(Manifest.permission.READ_PHONE_STATE)
                                    }
                                    if (!calls) CallsHint()
                                }
                            }
                            Line()
                            Pause()
                            Line()
                            Toggle(t("Не показывать во время звонков"), null, Prefs.skipDuringCalls) { Prefs.skipDuringCalls = it }
                            Line()
                            Toggle(t("Новое слово при каждом включении"), t("Иначе слово меняется по кнопке «Готово»"), Prefs.newWordEachTime) {
                                Prefs.newWordEachTime = it
                            }
                            Line()
                            Toggle(t("Слова на повторение в шторке"), t("Показывает слова с «Не знаю»"), Prefs.reviewNotification) {
                                Prefs.reviewNotification = it
                                LockService.refresh(ctx)
                            }
                            Line()
                            NavRow(t("Зачем эти разрешения"), null) { showPermissions = true }
                        }
                    }
                    SettingsPage.Data -> {
                        Panel {
                            BackupActions()
                            Line()
                            for ((pos, title) in listOf("compare" to t("Снова показывать разборы"), "note" to t("Снова показывать заметки"))) {
                                val hidden = Repo.hiddenArticles(pos)
                                NavRow(
                                    title,
                                    if (hidden == 0) t("Скрытых нет") else t("Скрыто: %d", hidden),
                                ) { if (hidden > 0) confirmArticles = pos }
                                Line()
                            }
                            Text(
                                t("Сбросить прогресс"),
                                fontSize = 16.sp,
                                color = MarkDontKnow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("row:Сбросить прогресс").clickable { confirmReset = true }
                                    .padding(horizontal = 18.dp, vertical = 15.dp),
                            )
                        }
                    }
                    SettingsPage.Feedback -> {
                        Panel {
                            Toggle(
                                t("Анонимная статистика"),
                                t("Раз в день: сколько карточек показано и ответов дано, сколько слов выучено, разделы и настройки"),
                                Telemetry.enabled,
                            ) { Telemetry.enabled = it }
                            Line()
                            val last = Telemetry.last
                            NavRow(t("Что отправляется"), if (last != null) t("Последний раз: %s", last.optString("day")) else t("Ещё ничего не отправлялось")) {
                                whatSent = true
                            }
                            Line()
                            NavRow(t("Помочь автору"), t("Оценить приложение") + " · " + t("Поставить звезду на GitHub")) { helping = true }
                        }
                    }
                    SettingsPage.About -> SettingsAbout(openSchools)
                    SettingsPage.Themes -> {
                        Panel { ThemePicker(previewHeight) }
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }

    confirmArticles?.let { pos ->
        val what = if (pos == "compare") t("разборы похожих слов") else t("заметки")
        AlertDialog(
            onDismissRequest = { confirmArticles = null },
            modifier = Modifier.dialogFrame(),
            title = { Text(t("Снова показывать %s?", what)) },
            text = { Text(t("Скрытые кнопкой «Не показывать» станут новыми и снова будут приходить на карточках.")) },
            confirmButton = { TextButton(onClick = { Repo.showArticlesAgain(pos); confirmArticles = null }) { Text(t("Показывать")) } },
            dismissButton = { TextButton(onClick = { confirmArticles = null }) { Text(t("Отмена")) } },
        )
    }

    if (writing) WriteDialog { writing = false }
    if (whatSent) WhatSentDialog { whatSent = false }
    if (helping) {
        HelpDialog { helping = false }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            modifier = Modifier.dialogFrame(),
            title = { Text(t("Сбросить прогресс?")) },
            text = { Text(t("Все слова снова станут новыми, избранное очистится.")) },
            confirmButton = { TextButton(onClick = { Repo.resetAll(); confirmReset = false }) { Text(t("Сбросить")) } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(t("Отмена")) } },
        )
    }

    if (showPermissions) {
        AlertDialog(
            onDismissRequest = { showPermissions = false },
            modifier = Modifier.dialogFrame(),
            title = { Text(t("Зачем эти разрешения")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PermissionNote(
                        t("Поверх других окон"),
                        t("Чтобы показать карточку на экране блокировки, когда включается экран. ") +
                            t("Без него карточка не появится."),
                    )
                    PermissionNote(
                        t("Уведомления"),
                        t("Android требует, чтобы у службы, которая ждёт включения экрана, было уведомление. ") +
                            t("В нём же показываются слова на повторение. Если запретить, карточки всё равно ") +
                            t("будут, но слов в шторке не будет."),
                    )
                    PermissionNote(
                        t("Без ограничений батареи"),
                        t("Некоторые телефоны останавливают фоновые службы, и карточки перестают появляться. ") +
                            t("Тогда это поможет. Пока экран выключен, приложение ничего не делает и батарею не тратит."),
                    )
                    PermissionNote(
                        t("Звонки"),
                        t("Необязательно. Без него звонок определяется по режиму звука, и мессенджер, который ") +
                            t("после своего звонка забыл вернуть режим «звонит», выключает карточки. С ним о ") +
                            t("телефонных звонках сообщает Android, а забытый режим «звонит» не мешает. Звонить ") +
                            t("приложение не будет, номеров не видит."),
                    )
                    PermissionNote(
                        t("Чего приложение не просит"),
                        t("Контакты, микрофон, местоположение."),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showPermissions = false }) { Text(t("Понятно")) } },
        )
    }
}

private val WEEKDAYS = listOf("Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье")

// How many hard words the screen lists.
private const val HARD_SHOWN = 20

// Rows of numbers in words. returned: how many times the screen came back to the front, where the
// day may be another.
@Composable
internal fun SettingsProgress(returned: Int, openWord: (String) -> Unit) {
    val s = remember(returned, Repo.version.intValue, Prefs.version.intValue) { Repo.progressStats() }
    val h = remember(returned, Repo.version.intValue, Prefs.version.intValue) { Repo.progressDays() }
    var period by rememberSaveable { mutableIntStateOf(1) }
    GroupTitle(Decks.name(Decks.current.target))
    Panel {
        NumberRow(t("Выучено"), "${s.known}")
        Line()
        NumberRow(t("Из них знаю прочно"), "${s.strong}", t("Проверяются раз в три недели или реже"))
        Line()
        NumberRow(t("В работе"), "${s.working}")
        Line()
        NumberRow(t("Ещё не начато"), "${s.fresh}")
    }
    GroupTitle(t("Выучено по дням"))
    Panel {
        val learned = h.learned[period]
        val p = LocalPalette.current
        // With a large text the periods go one under another: side by side their names are cut.
        val columns = if (LocalDensity.current.fontScale > 1.15f) 1 else StudyDays.PERIODS.size
        Choice(
            null, listOf(t("7 дней"), t("30 дней"), t("12 месяцев")), period,
            Modifier.testTag("row:Выучено по дням").semantics { contentDescription = t("За какое время") }, columns,
        ) { period = it }
        Row(Modifier.padding(horizontal = 18.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom) {
            Text("${learned.sum()}", fontFamily = Serif, fontSize = 40.sp, fontWeight = FontWeight.SemiBold, color = p.word)
            Spacer(Modifier.width(8.dp))
            Text(t("выучено за это время"), fontSize = 15.sp, color = p.secondary, modifier = Modifier.weight(1f).padding(bottom = 8.dp))
        }
        LearnedBars(learned, period, h.today, Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 12.dp))
        Line()
        NumberRow(t("Раньше"), "${s.known - s.undated - learned.sum()}")
        if (s.undated > 0) {
            Line()
            NumberRow(t("Дата неизвестна"), "${s.undated}", t("Выучены до того, как приложение стало запоминать день"))
        }
    }
    GroupTitle(t("Дни с карточками"))
    Panel {
        if (h.row > 0) {
            val today = h.weeks.any { it.on && it.day == h.today }
            NumberRow(t("Дней подряд"), if (h.atLeast) t("не меньше %d", h.row) else "${h.row}", if (today) null else t("По вчерашний день"))
            Line()
        } else if (h.last != null) {
            NumberRow(t("Последний день с карточками"), dayName(h.last))
            Line()
        }
        DayWeeks(h.weeks, h.today, Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
        if (h.partial) Note(t("Карточка помнит только последний показ, поэтому дней с карточками могло быть больше."))
    }
    GroupTitle(t("Проверки"))
    Panel {
        val r = s.reviews
        if (r == null) Note(t("Проверка выученных слов выключена в «Карточки и обучение»."), top = 12.dp)
        else {
            NumberRow(t("Ждут сейчас"), "${r.now}")
            r.days.forEachIndexed { i, n ->
                Line()
                when (i) {
                    0 -> NumberRow(t("Ещё сегодня"), "$n")
                    1 -> NumberRow(t("Завтра"), "$n")
                    else -> NumberRow(t(WEEKDAYS[(s.weekday + i) % 7]), "$n", row = "day $i")
                }
            }
            Line()
            NumberRow(t("Всего за 30 дней"), t("не меньше %d", r.month))
            Note(t("Считаются выученные слова выбранных разделов. Новые и забытые слова добавят проверок."))
        }
    }
    GroupTitle(t("Трудные слова"))
    Panel {
        val shown = s.hard.take(HARD_SHOWN)
        shown.forEachIndexed { i, hard ->
            val w = Repo.word(hard.key) ?: return@forEachIndexed
            if (i > 0) Line()
            val lapses = t("не вспомнили: %d", hard.lapses)
            NavRow(Prefs.primary(w.cyr), w.meanings.firstOrNull()?.let { Prefs.native(it) + " · " + lapses } ?: lapses) { openWord(w.key) }
        }
        if (shown.isEmpty()) Note(t("Здесь появятся слова, которые вы не вспомнили на проверке три раза или больше."), top = 12.dp)
        else if (s.hard.size > shown.size) Note(t("Показано %d из %d", shown.size, s.hard.size))
    }
}

// A number with its name, which a screen reader reads together.
@Composable
private fun NumberRow(title: String, value: String, summary: String? = null, row: String = title) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = p.text, modifier = Modifier.testTag("row:$row"))
            if (summary != null) Text(summary, fontSize = 13.sp, color = p.secondary, lineHeight = 17.sp)
        }
        Spacer(Modifier.width(12.dp))
        Text(value, fontSize = 16.sp, color = p.secondary)
    }
}

@Composable
private fun Note(text: String, top: Dp = 0.dp) = Text(
    text, fontSize = 13.sp, color = LocalPalette.current.secondary, lineHeight = 18.sp,
    modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = top, bottom = 12.dp),
)

@Composable
private fun SettingsLearning() {
    val p = LocalPalette.current
    Panel {
        Choice(t("Карточки"), listOf(t("Обучение"), t("Перевод"), t("Слово")), Prefs.cardMode) { Prefs.cardMode = it }
        Text(
            when (Prefs.cardMode) {
                1 -> t("Видно только перевод: вспомните слово и откройте его кнопкой или ответом.")
                2 -> t("Видно только слово: перевод открывается по нажатию.")
                else -> t("Слово учится по шагам: сначала показано целиком, после «Знаю» ") +
                    t("надо вспомнить его по переводу, после трёх «Знаю» подряд оно выучено. ") +
                    t("«Не знаю» вернёт слово через пять карточек. Удерживайте «Знаю», если слово уже знакомо.")
            },
            fontSize = 13.sp,
            color = p.secondary,
            lineHeight = 18.sp,
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
        )
        Line()
        val ways = AnswerWays.chosen(Prefs.answerWays)
        WayPlates(ways) { Prefs.answerWays = AnswerWays.tapped(Prefs.answerWays, it) }
        Note(
            if (Prefs.cardMode == 2) t("В режиме «Слово» вводить нечего")
            else if (ways.size > 1) t("Карточки берут эти способы по очереди. Если способ не подходит слову, оно берёт следующий.")
            else when (ways.single()) {
                AnswerWays.Way.BUTTONS -> t("Вспомните слово и откройте его кнопкой.")
                AnswerWays.Way.TILES -> t("Соберите слово из букв и слогов: среди них есть лишние.")
                AnswerWays.Way.SNAKE -> t("Проведите по буквам слова: следующая всегда рядом, сбоку, сверху или снизу.")
                AnswerWays.Way.TYPING -> t("Напишите слово в поле.")
            }
        )
        Line()
        Choice(
            t("Слов в работе одновременно"), listOf("10", "15", "20", "30"), listOf(10, 15, 20, 30).indexOf(Prefs.activeSize).coerceAtLeast(0),
        ) {
            Prefs.activeSize = listOf(10, 15, 20, 30)[it]
        }
        Line()
        Toggle(t("Кнопки «Не знаю / Знаю»"), null, Prefs.useMarks) { Prefs.useMarks = it }

        Line()
        Toggle(
            t("Проверять выученные слова"),
            t("Через неделю, потом всё реже, до раза в год; забытые слова\u00A0— чаще"),
            Prefs.reviewKnown,
        ) { Prefs.reviewKnown = it }
        Line()
        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
            Row {
                Text(
                    t("Размер шрифта: %d", Prefs.wordSize),
                    fontSize = 16.sp,
                    color = p.text,
                    modifier = Modifier.weight(1f).alignByBaseline().testTag("row:wordSize"),
                )
                Text(
                    Decks.sample,
                    fontFamily = Serif,
                    fontSize = (Prefs.wordSize * 0.6f).sp,
                    color = p.word,
                    modifier = Modifier.alignByBaseline(),
                )
            }
            Slider(
                value = Prefs.wordSize.toFloat(),
                onValueChange = { Prefs.wordSize = it.toInt() },
                valueRange = FontSize.MIN.toFloat()..FontSize.MAX.toFloat(),
                colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.panel),
            )
        }
    }
}

// Plates that are on or off each by itself; the last one on stays.
@Composable
private fun WayPlates(on: List<AnswerWays.Way>, tap: (AnswerWays.Way) -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
        Text(t("Как отвечать"), fontSize = 16.sp, color = p.text, modifier = Modifier.testTag("row:Как отвечать"))
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.panel).padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // With a large text the plates go one under another: side by side their words are cut.
            val columns = if (LocalDensity.current.fontScale > 1.15f) 1 else 2
            for (row in AnswerWays.Way.entries.chunked(columns)) Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (way in row) {
                    val chosen = way in on
                    val shape = RoundedCornerShape(11.dp)
                    Row(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .heightIn(min = 48.dp)
                            .clip(shape)
                            .background(if (chosen) p.card else Color.Transparent)
                            .border(1.dp, if (chosen) p.accent else p.divider, shape)
                            .toggleable(chosen, enabled = !chosen || on.size > 1, role = Role.Checkbox) { tap(way) }
                            .testTag("way:${way.id}")
                            .padding(horizontal = 4.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (chosen) {
                            Icon(painterResource(R.drawable.ic_check), null, tint = p.accent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            when (way) {
                                AnswerWays.Way.BUTTONS -> t("Кнопками")
                                AnswerWays.Way.TILES -> t("Буквами на экране")
                                AnswerWays.Way.SNAKE -> t("Змейкой из букв")
                                AnswerWays.Way.TYPING -> t("С клавиатуры")
                            },
                            fontSize = 15.sp,
                            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (chosen) p.accent else p.secondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsAbout(openSchools: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    Panel {
        val version = remember {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty()
        }
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = p.titleRed)) { append("НЕ") }
                    append("РОДНАЯ РЕЧЬ")
                },
                fontFamily = Display,
                fontSize = 26.sp,
                color = p.word,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            Text(t("Версия %s", version), fontSize = 14.sp, color = p.secondary)
            Text(t("Автор: Константин Хоренко"), fontSize = 14.sp, color = p.secondary)
            Text(
                t("Лицензии и источники"),
                fontSize = 14.sp,
                color = p.accent,
                modifier = Modifier.testTag("row:Лицензии и источники").padding(top = 8.dp, bottom = 18.dp).clickable { openLink(ctx, Telemetry.LICENSES) },
            )
        }
        if (Decks.current.target == "sr") {
            Line()
            NavRow(t("Куда пойти учиться?"), t("Школы сербского языка"), openSchools)
        }
    }
}

@Composable
private fun SettingsRoot(
    openCategories: () -> Unit,
    openHelp: () -> Unit,
    showTours: () -> Unit,
    openShare: () -> Unit,
    openPage: (SettingsPage) -> Unit,
    write: () -> Unit,
) {
    val ctx = LocalContext.current
    val sectionRow: @Composable (SettingsPage, String?) -> Unit = { target, summary ->
        NavRow(t(target.title), summary) { openPage(target) }
    }
    ProgressCard()
    Panel { sectionRow(SettingsPage.Progress, null) }

    // First, so that the help is found before the settings it explains.
    Spacer(Modifier.height(14.dp))
    Panel(Modifier.tourAnchor("settings.help")) {
        NavRow(t("Как пользоваться"), t("Все неочевидные приёмы"), openHelp)
        Line()
        NavRow(t("Показать туры заново"), null, showTours)
    }

    GroupTitle(t("Язык"))
    Panel {
        val deck = Decks.current
        val natives = Decks.natives(deck.target)
        // The three fields are of one width.
        val widths = (Decks.targets + natives).map(Decks::name) + Decks.uiLangs.map(Decks::uiName)
        MenuChoice(t("Учу"), "target", Decks.targets, deck.target, Decks::name, widths) {
            Repo.switchDeck(Prefs.pickLearned(it).id)
        }
        Line()
        MenuChoice(t("Перевод на"), "native", natives, deck.native, Decks::name, widths) {
            Repo.switchDeck(Decks.pick(deck.target, it).id)
        }
        Line()
        MenuChoice(t("Язык интерфейса"), "uilang", Decks.uiLangs, Prefs.uiLang, Decks::uiName, widths) {
            Prefs.uiLang = it
        }
    }

    GroupTitle(t("Учёба"))
    Panel {
        NavRow(t("Мои колоды"), null) { ctx.startActivity(Intent(ctx, ImportActivity::class.java)) }
        Line()
        val cats = Repo.categories
        NavRow(
            t("Что учим"),
            (if (cats.size == 1) Labels.category(cats.first()) else t("Разделов: %d", cats.size)) + " · " + Prefs.order.label,
            openCategories,
        )
        Line()
        Column(Modifier.tourAnchor("settings.activeSize")) { sectionRow(SettingsPage.Learning, null) }
    }
    Panel(Modifier.tourAnchor("settings.lock")) { sectionRow(SettingsPage.Lock, null) }
    GroupTitle(t("Оформление"))
    Panel {
        sectionRow(SettingsPage.Themes, themeTitle(selectedThemePage()))
        Line()
        if (Decks.hasSerbian) {
            Choice(t("Алфавит"), listOf(t("Кириллица"), "Latinica"), if (Prefs.latinFirst) 1 else 0) { Prefs.latinFirst = it == 1 }
            Line()
        }
        if (Decks.current.target == "sr") {
            Toggle(t("Подпись другим алфавитом"), null, Prefs.showBothScripts) { Prefs.showBothScripts = it }
            Line()
            // The tour names the choice with all the marks as it is shown.
            Choice(t("Ударения"), Decks.accentSamples, Prefs.accentMode, Modifier.tourAnchor("settings.accents", Decks.accentSamples[0])) {
                Prefs.accentMode = it
            }
            if (Prefs.accentMode == 0) {
                Line()
                Toggle(t("Пояснять ударения по тапу на слово"), null, Prefs.accentKey, modifier = Modifier.tourAnchor("settings.accentKey")) {
                    Prefs.accentKey = it
                }
            }
        } else {
            // One kind of mark only: "with" is mode 1, "without" is mode 2.
            Choice(t("Ударения"), Decks.accentSamples, if (Prefs.accentMode == 2) 1 else 0) { Prefs.accentMode = it + 1 }
        }
    }

    GroupTitle(t("Звук"))
    Panel {
        Toggle(t("Произносить слово сразу"), null, Prefs.autoSpeak) { Prefs.autoSpeak = it }
        Line()
        val voice = Speaker.voice.value?.getDisplayName(Locale.forLanguageTag(I18n.lang))
        NavRow(
            t("Голос"),
            when {
                voice != null -> voice.replaceFirstChar { it.uppercase() }
                Speaker.failed.value -> Decks.noVoice
                else -> t("Проверяю…")
            },
        ) { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
    }

    Panel {
        sectionRow(SettingsPage.Data, null)
        Line()
        val waiting = Telemetry.waiting
        NavRow(t("Написать разработчику"), if (waiting > 0) t("Ждут отправки: %d", waiting) else t("Идея, ошибка или вопрос")) {
            write()
        }
        Line()
        sectionRow(SettingsPage.Feedback, null)
        Line()
        NavRow(t("Поделиться"), null, openShare)
        Line()
        sectionRow(SettingsPage.About, null)
    }
}

@Composable
private fun CallsHint() {
    val p = LocalPalette.current
    Text(
        t("Без этого разрешения звонок определяется по режиму звука. Некоторые мессенджеры после своего ") +
            t("звонка забывают вернуть режим «звонит», и карточки перестают появляться. С разрешением о ") +
            t("телефонных звонках сообщает сам Android, и забытый режим «звонит» не мешает. Разговор в ") +
            t("мессенджере по-прежнему прячет карточку. Android назовёт разрешение «звонки», но звонить ") +
            t("приложение не будет и номеров не видит."),
        fontSize = 12.sp,
        color = p.secondary,
        lineHeight = 17.sp,
        modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
    )
}

@Composable
private fun BatteryHint() {
    val p = LocalPalette.current
    val steps = listOf(
        "App battery usage.",
        "Allow background usage → Unrestricted.",
        t("Вернитесь сюда: вместо «выдать» будет «есть»."),
    )
    Column(
        Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(t("Откроется страница приложения в настройках Android. Там:"), fontSize = 12.sp, color = p.secondary, lineHeight = 17.sp)
        steps.forEachIndexed { i, step ->
            Row {
                Text("${i + 1}.", fontSize = 12.sp, color = p.accent, fontWeight = FontWeight.SemiBold, lineHeight = 17.sp, modifier = Modifier.width(18.dp))
                Text(step, fontSize = 12.sp, color = p.text, lineHeight = 17.sp)
            }
        }
        Text(
            t("На старых версиях Android и на некоторых телефонах путь другой: Battery → Battery optimization → ") +
                t("All apps → НЕРодная речь → Don't optimize."),
            fontSize = 12.sp,
            color = p.secondary,
            lineHeight = 17.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun RestrictedHint() {
    val p = LocalPalette.current
    val steps = listOf(
        t("Settings → Apps → НЕРодная речь."),
        t("⋮ справа вверху → Allow restricted settings."),
        t("Подтвердите PIN-кодом или отпечатком."),
        t("Вернитесь сюда и снова нажмите «выдать»."),
    )
    Column(
        Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            t("Если переключатель не включается, Android ограничил настройки. Так бывает у приложений, ") +
                t("установленных не из Google Play. Снимите ограничение:"),
            fontSize = 12.sp,
            color = p.secondary,
            lineHeight = 17.sp,
        )
        steps.forEachIndexed { i, step ->
            Row {
                Text("${i + 1}.", fontSize = 12.sp, color = p.accent, fontWeight = FontWeight.SemiBold, lineHeight = 17.sp, modifier = Modifier.width(18.dp))
                Text(step, fontSize = 12.sp, color = p.text, lineHeight = 17.sp)
            }
        }
        Text(
            t("Если пункта Allow restricted settings в меню нет, сначала попробуйте включить разрешение, ") +
                t("а потом откройте меню ещё раз."),
            fontSize = 12.sp,
            color = p.secondary,
            lineHeight = 17.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun PermissionNote(title: String, text: String) {
    Column {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(text, fontSize = 14.sp, lineHeight = 19.sp)
    }
}

@Composable
private fun ProgressCard() {
    val p = LocalPalette.current
    val stats = remember(Repo.version.intValue, Prefs.version.intValue) { Repo.progressStats() }
    val known = stats.known
    val all = known + stats.working + stats.fresh
    Column(
        Modifier
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(p.card)
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$known", fontFamily = Serif, fontSize = 40.sp, fontWeight = FontWeight.SemiBold, color = p.word)
            Spacer(Modifier.width(8.dp))
            Text(t("из %d слов знаю", all), fontSize = 15.sp, color = p.secondary, modifier = Modifier.padding(bottom = 8.dp))
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(p.panel)) {
            if (all > 0) Box(Modifier.fillMaxWidth(known.toFloat() / all).fillMaxHeight().background(p.known))
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Count(t("не знаю"), stats.unknown, MarkDontKnow)
            TodayCount()
        }
    }
}

// The day may end while the screen is open: it is read each minute, as the clock of the card is.
@Composable
private fun TodayCount() {
    var day by remember { mutableIntStateOf(Repo.today()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                day = Repo.today()
                delay(1000L * (60 - (Repo.now() / 1000) % 60))
            }
        }
    }
    Count(t("сегодня"), Prefs.shownOn(day), LocalPalette.current.accent)
}

@Composable
private fun Count(label: String, value: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text("$value $label", fontSize = 14.sp, color = LocalPalette.current.text)
    }
}

// The step of the lock screen offer to take next.
private fun Modifier.highlighted(on: Boolean, title: String, p: Palette): Modifier {
    if (!on) return this
    val shape = RoundedCornerShape(14.dp)
    return testTag("highlighted:$title").padding(4.dp).clip(shape).background(p.highlight).border(2.dp, p.accent, shape)
}

// Over the lock screen section when the offer opened the settings: what is left to do.
@Composable
private fun LockGuide(ready: Boolean) {
    val p = LocalPalette.current
    Text(
        if (ready) t("Готово! Заблокируйте телефон и включите экран — там будет карточка.")
        else t("Включите подсвеченный пункт — и карточка готова."),
        fontSize = 14.sp,
        color = p.text,
        lineHeight = 19.sp,
        modifier = Modifier
            .testTag("lockGuide")
            .padding(start = 14.dp, end = 14.dp, top = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.highlight)
            .padding(14.dp),
    )
}

@Composable
private fun Line() = HorizontalDivider(Modifier.padding(start = 18.dp), color = LocalPalette.current.divider)

@Composable
private fun Toggle(
    title: String,
    summary: String?,
    value: Boolean,
    highlight: Boolean = false,
    modifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit,
) {
    val p = LocalPalette.current
    Row(
        modifier
            .fillMaxWidth()
            .highlighted(highlight, title, p)
            .clickable { onChange(!value) }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = p.text, modifier = Modifier.testTag("row:$title"))
            if (summary != null) Text(summary, fontSize = 13.sp, color = p.secondary, lineHeight = 17.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = value,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = p.buttonLabel, checkedTrackColor = p.buttonFill, uncheckedTrackColor = p.panel),
        )
    }
}

@Composable
private fun NavRow(title: String, summary: String?, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = p.text, modifier = Modifier.testTag("row:$title"))
            if (summary != null) Text(summary, fontSize = 13.sp, color = p.secondary)
        }
        OpensArrow()
    }
}

@Composable
private fun Choice(title: String?, options: List<String>, selected: Int, modifier: Modifier = Modifier, columns: Int = options.size, onSelect: (Int) -> Unit) {
    val p = LocalPalette.current
    Column(modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
        if (title != null) {
            Text(title, fontSize = 16.sp, color = p.text, modifier = Modifier.testTag("row:$title"))
            Spacer(Modifier.height(8.dp))
        }
        val rows = options.indices.chunked(columns)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(p.panel)
                .padding(3.dp)
        ) {
            // In two rows a long option may take a second line, and its neighbour that height.
            for (row in rows) Row(if (rows.size > 1) Modifier.height(IntrinsicSize.Min) else Modifier) {
                for (i in row) {
                    val on = i == selected
                    Box(
                        Modifier
                            .weight(1f)
                            .then(if (rows.size > 1) Modifier.fillMaxHeight() else Modifier)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (on) p.card else Color.Transparent)
                            .semantics { this.selected = on }
                            .clickable { onSelect(i) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            options[i],
                            fontSize = 15.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (on) p.accent else p.secondary,
                            textAlign = TextAlign.Center,
                            maxLines = rows.size,
                        )
                    }
                }
            }
        }
    }
}

private fun selectedThemePage(): Int {
    val mode = Prefs.themeMode
    val winter = WinterTheme.from(mode)
    return when {
        winter != null -> 1 + Palettes.size + winter.ordinal
        mode == "auto" -> 0
        else -> 1 + Palettes.indexOf(themePalette(false))
    }
}

private fun themeTitle(page: Int): String = when {
    page == 0 -> t("Авто")
    page <= Palettes.size -> Palettes[page - 1].name
    else -> t(WinterTheme.entries[page - Palettes.size - 1].title)
}

@Composable
private fun ThemePicker(height: Dp) {
    val chosen = selectedThemePage()
    val pager = rememberPagerState(initialPage = chosen) { 1 + Palettes.size + WinterTheme.entries.size }
    var editing by rememberSaveable(chosen) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun choose(index: Int) {
        val winter = WinterTheme.entries.getOrNull(index - Palettes.size - 1)
        when {
            winter != null -> Prefs.pickTheme(winter.mode, WinterTheme.FALLBACK)
            index == 0 -> Prefs.pickTheme("auto", 2)
            else -> Prefs.pickTheme("palette", index - 1)
        }
    }
    Box(Modifier.testTag("row:themePager")) {
        HorizontalPager(pager, Modifier.fillMaxWidth().height(height).testTag("themePager")) { page ->
            val winter = WinterTheme.entries.getOrNull(page - Palettes.size - 1)
            val palette = when {
                winter != null -> WinterPalette
                page == 0 -> Palettes[if (isSystemInDarkTheme()) 7 else 2]
                else -> Palettes[page - 1]
            }
            val backdrop = remember(winter) { WinterBackdrop() }
            Box(Modifier.fillMaxSize().background(palette.bg), contentAlignment = Alignment.Center) {
                if (winter != null) {
                    // Lay out the artwork and its glass backdrop in the same portrait frame.
                    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
                        val artHeight = maxOf(maxHeight, maxWidth * (2340f / 1080f))
                        WinterArtwork(winter, Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                            .offset(y = (maxHeight - artHeight) * (winter.glassFocus / 100f))
                            .requiredSize(maxWidth, artHeight).testTag("previewArt:${winter.mode}"),
                                backdrop = backdrop, tagged = false)
                    }
                }
                CompositionLocalProvider(LocalWinterBackdrop provides backdrop) {
                    ThemeSample(palette, Modifier.fillMaxWidth().padding(24.dp).height(height / 3))
                }
            }
        }
    }
    val page = pager.currentPage
    val winter = WinterTheme.entries.getOrNull(page - Palettes.size - 1)
    Row(Modifier.testTag("row:chooseTheme").fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(themeTitle(page), Modifier.weight(1f), color = LocalPalette.current.text, fontSize = 18.sp)
        val label = t(if (page == chosen) "Выбрано" else "Выбрать")
        TextButton(
            modifier = Modifier.testTag("chooseTheme").semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "${themeTitle(page)}, $label, ${page + 1} / ${pager.pageCount}"
            },
            enabled = page != chosen,
            onClick = { choose(page) },
        ) { Text(label, color = LocalPalette.current.accent) }
    }
    if (page == chosen && winter != null) {
        NavRow(t("Изменить"), null) { editing = !editing }
        if (editing) Box(Modifier.testTag("row:glassEditor")) { GlassBlurRow(winter) }
    }
    Box(Modifier.testTag("row:palettes")) { Themes { index -> scope.launch { pager.scrollToPage(index) } } }
    Box(Modifier.testTag("row:winterThemes")) {
        WinterThemesRow { theme -> scope.launch { pager.scrollToPage(1 + Palettes.size + theme.ordinal) } }
    }
}

// Авто first, then the palettes.
@Composable
private fun Themes(choose: (Int) -> Unit) {
    val mode = Prefs.themeMode
    Column(Modifier.padding(vertical = 12.dp)) {
        val scroll = rememberScrollState()
        Row(
            Modifier.edgeFade(scroll).horizontalScroll(scroll).padding(horizontal = 14.dp).testTag("themes"),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val auto = listOf(Palettes[2], Palettes[7])
            ThemeSwatch(t("Авто"), mode == "auto", auto.map { it.bg }, auto.map { it.accent }) { choose(0) }
            Palettes.forEachIndexed { i, pal ->
                val on = WinterTheme.from(mode) == null && mode != "auto" && Prefs.theme == i
                ThemeSwatch(pal.name, on, listOf(pal.bg), listOf(pal.accent)) { choose(i + 1) }
            }
        }
    }
}

// A circle of the background with one of the accent; Авто shows its two palettes side by side.
@Composable
private fun ThemeSwatch(name: String, on: Boolean, bg: List<Color>, accent: List<Color>, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.testTag("theme:$name").semantics { selected = on }.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).border(if (on) 3.dp else 1.dp, if (on) p.accent else p.divider, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Halves(bg, Modifier.fillMaxSize())
            Halves(accent, Modifier.size(26.dp).clip(CircleShape))
        }
        Spacer(Modifier.height(4.dp))
        Text(name, fontSize = 12.sp, color = if (on) p.accent else p.secondary)
    }
}

@Composable
private fun Halves(colors: List<Color>, modifier: Modifier) {
    Row(modifier) { colors.forEach { Box(Modifier.weight(1f).fillMaxHeight().background(it)) } }
}


@Composable
private fun Permission(title: String, hint: String, granted: Boolean, highlight: Boolean = false, onGrant: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .highlighted(highlight, title, p)
            .clickable(enabled = !granted, onClick = onGrant)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = p.text, modifier = Modifier.testTag("row:$title"))
            Text(hint, fontSize = 12.sp, color = p.secondary)
        }
        Text(
            if (granted) t("есть") else t("выдать"),
            color = if (granted) p.known else p.buttonLabel,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .testTag("permission:$title")
                .clip(RoundedCornerShape(50))
                .background(if (granted) p.known.copy(alpha = 0.12f) else p.buttonFill)
                .padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun Pause() {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val now = System.currentTimeMillis()
    val endOfDay = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
    }.timeInMillis
    val until = Prefs.pausedUntil
    val paused = until > now
    Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
        Text(t("Пауза"), modifier = Modifier.testTag("row:Пауза"), fontSize = 16.sp, color = p.text)
        Text(
            if (paused) t("Карточки не показываются до ") + SimpleDateFormat("HH:mm", I18n.locale).format(Date(until))
            else t("Не показывать карточки:"),
            fontSize = 13.sp,
            color = p.secondary,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (paused) {
                SelectChip(t("Снять паузу"), true, role = Role.Button) { Prefs.pausedUntil = 0 }
            } else {
                SelectChip(t("1 час"), false, role = Role.Button) { Prefs.pausedUntil = now + 60 * 60_000L }
                SelectChip(t("3 часа"), false, role = Role.Button) { Prefs.pausedUntil = now + 3 * 60 * 60_000L }
                SelectChip(t("До конца дня"), false, role = Role.Button) { Prefs.pausedUntil = endOfDay }
            }
        }
        Spacer(Modifier.height(8.dp))
        // Switching off stops the service as well, unlike a timed pause.
        SelectChip(t("Отключить совсем"), false, role = Role.Button) {
            Prefs.lockEnabled = false
            LockService.sync(ctx)
        }
    }
}


@Composable
private fun BackupActions() {
    val ctx = LocalContext.current
    val work = rememberCoroutineScope()
    val tags = Decks.all.map { it.target }.distinct()
    var tag by rememberSaveable { mutableStateOf(Decks.current.target.takeIf { it in tags } ?: tags.first()) }
    var full by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<LibraryBackup.Image?>(null) }
    var busy by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { pending?.close() } }
    fun run(block: () -> Unit, cleanup: () -> Unit = {}, error: String = "Не удалось сохранить файл.", done: () -> Unit = {}) {
        if (busy) return
        busy = true
        work.launch {
            try {
                val result = withContext(Dispatchers.IO) { runCatching(block) }
                if (result.isSuccess) done() else Toast.makeText(ctx,t(error),Toast.LENGTH_LONG).show()
            } finally { cleanup(); busy = false }
        }
    }
    fun save(uri: android.net.Uri?, all: Boolean) {
        if (uri != null) run({
            Repo.backupWork { app ->
                requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use { out ->
                    if (all) LibraryBackup.export(app,out)
                    else out.write(Backup.projection(app,tag).toString().toByteArray())
                }
            }
        }) { Toast.makeText(ctx,t("Прогресс сохранён."),Toast.LENGTH_LONG).show() }
    }
    val saveFull = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.finist.reci.backup")) { save(it,true) }
    val saveScope = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { save(it,false) }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            var result: LibraryBackup.Image? = null
            run({
                result = requireNotNull(ctx.contentResolver.openInputStream(uri)).use {
                    if (full) LibraryBackup.read(ctx,it)
                    else LibraryBackup.compatible(it,tag)
                }
            }, { result?.close() }, "Это не файл с прогрессом.") { pending = result; result = null }
        }
    }
    NavRow(t("Сохранить всю библиотеку"),t("Файл содержит текст ваших колод. Для восстановления нужна версия с импортом колод.")) {
        if (!busy) saveFull.launch("reci.recibackup")
    }
    Line()
    NavRow(t("Восстановить всю библиотеку"),".recibackup") {
        if (!busy) { full = true; load.launch(arrayOf("application/vnd.finist.reci.backup","application/zip","application/octet-stream")) }
    }
    Line()
    Choice(t("Язык совместимого файла"),tags.map(Decks::name),tags.indexOf(tag)) { if (!busy) tag = tags[it] }
    NavRow(t("Сохранить прогресс в файл"),t("Только встроенные слова выбранного языка")) {
        if (!busy) saveScope.launch("reci-progress-$tag.json")
    }
    Line()
    NavRow(t("Загрузить прогресс из файла"),Decks.name(tag)) {
        if (!busy) { full = false; load.launch(arrayOf("application/json","application/octet-stream","text/plain")) }
    }
    pending?.let { image ->
        val count = image.count
        AlertDialog(onDismissRequest = { image.close(); pending = null },
            title = { Text(if (image.library != null) t("Заменить всю библиотеку?") else t("Заменит прогресс на этом устройстве")) },
            text = { Text((if (image.library == null) Decks.name(tag) + " · " else "") + t("Карточек: %d",count)) },
            confirmButton = { TextButton(onClick = {
                pending = null
                run({ image.use { Repo.restoreBackup(it) } }) {
                    Toast.makeText(ctx,t("Прогресс сохранён."),Toast.LENGTH_LONG).show()
                }
            }) { Text(t("Заменить")) } },
            dismissButton = { TextButton(onClick = { image.close(); pending = null }) { Text(t("Отмена")) } })
    }
}
