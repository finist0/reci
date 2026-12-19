package org.kostja.reci.ui

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import org.kostja.reci.R
import org.kostja.reci.data.Crash
import org.kostja.reci.data.Env
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Picture
import org.kostja.reci.data.Prefs
import org.kostja.reci.data.Translit
import org.kostja.reci.data.Repo
import org.kostja.reci.data.ShareApp
import org.kostja.reci.data.State
import org.kostja.reci.data.Telemetry
import org.kostja.reci.data.Word
import org.kostja.reci.data.t

// Sends the ping and the waiting messages when it is time; cheap to call on every start.
fun sendStats() {
    Telemetry.sendPing({ Repo.allProgress().values.count { it.state == State.KNOWN } })
    Telemetry.flush()
}

// A phone without a browser has nothing to open a link with.
fun openLink(ctx: Context, url: String) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, t("Нет приложения, чтобы открыть ссылку"), Toast.LENGTH_LONG).show()
    }
}

// Answers on the lock screen are counted apart from those in the app, never in both.
fun countAnswer(w: Word, a: State, learnedNow: Boolean, onLockScreen: Boolean = false) {
    val what = when {
        Repo.isArticle(w) -> if (a == State.KNOWN) "hide" else "later"
        learnedNow -> "long"
        a == State.KNOWN -> "know"
        else -> "dontknow"
    }
    Telemetry.count(if (onLockScreen) "lockans" else "answers", what)
}

@Composable
fun StatsNotice(modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    LaunchedEffect(Unit) {
        Telemetry.markNoticeShown()
        sendStats()
    }
    Row(
        Modifier
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .testTag("statsNotice")
            .then(modifier)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(p.highlight)
            .padding(start = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            t("Приложение раз в день отправляет анонимную статистику: сколько карточек показано, какие ") +
                t("разделы и настройки выбраны. Отключить: Настройки → «Анонимная статистика»."),
            fontSize = 13.sp,
            color = p.text,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable { Telemetry.closeNotice() },
            contentAlignment = Alignment.Center,
        ) {
            Text("✕", fontSize = 15.sp, color = p.secondary)
        }
    }
}

// Opens "Куда пойти учиться?"; sits next to the flag at the bottom of a card.
@Composable
fun SchoolsButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_school), t("Куда пойти учиться"), tint = LocalPalette.current.faint, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun ReportFlag(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_flag), t("Сообщить об ошибке"), tint = LocalPalette.current.faint, modifier = Modifier.size(22.dp))
    }
}

private val WORD_PROBLEMS get() = listOf("translation" to t("Перевод"), "stress" to t("Ударение"), "example" to t("Пример"), "forms" to t("Род или формы"), "other" to t("Другое"))
private val ARTICLE_PROBLEMS get() = listOf("text" to t("Ошибка в тексте"), "other" to t("Другое"))

@Composable
private fun sentToast(): (Boolean) -> Unit {
    val ctx = LocalContext.current
    return { sent ->
        Toast.makeText(ctx, if (sent) t("Спасибо! Сообщение отправлено") else t("Сообщение уйдёт, когда появится интернет"), Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun EmailField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange,
        placeholder = { Text(t("Почта для ответа, если нужен ответ")) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = Modifier.fillMaxWidth().testTag("email"),
    )
}

// An edit that would pass the limit keeps as much of the inserted text as fits, as a browser does
// with maxlength: the text around it stays whole, and no emoji is cut in half. The number is where
// the cursor goes: after what was kept.
internal fun fitToLimit(old: String, new: String, limit: Int): Pair<String, Int> {
    val head = old.commonPrefixWith(new).length
    val tail = old.drop(head).commonSuffixWith(new.drop(head)).length
    val inserted = new.substring(head, new.length - tail)
    // The field never holds more than the limit, so what stays around the edit fits in it.
    var keep = inserted.take(limit - head - tail)
    if (keep.isNotEmpty() && keep.last().isHighSurrogate()) keep = keep.dropLast(1)
    return new.take(head) + keep + new.takeLast(tail) to head + keep.length
}

private class MessageLimit(private val limit: Int) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        if (length <= limit) return
        val (text, cursor) = fitToLimit(originalText.toString(), toString(), limit)
        replace(0, length, text)
        selection = TextRange(cursor)
    }
}

// The server takes no longer text; the count under the field tells how much of it is used. The
// picture is seldom needed, so it takes no line of its own until there is one: its icon sits on the
// line of the count.
// The field keeps its text in a TextFieldState: a keyboard may send several edits as one batch, and
// a field fed back a String applies each of them to the text as it was before the batch.
@Composable
private fun MessageField(state: TextFieldState, limit: Int, placeholder: String, minLines: Int, maxLines: Int, tag: String, picture: PictureState) {
    Column {
        OutlinedTextField(
            state,
            inputTransformation = remember(limit) { MessageLimit(limit) },
            placeholder = { Text(placeholder) },
            lineLimits = TextFieldLineLimits.MultiLine(minLines, maxLines),
            modifier = Modifier.fillMaxWidth().testTag(tag),
        )
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            AttachPicture(picture)
            Text(
                "${state.text.length} / $limit", color = LocalPalette.current.secondary, fontSize = 12.sp, textAlign = TextAlign.End,
                modifier = Modifier.weight(1f).padding(vertical = 14.dp).testTag("$tag-count"),
            )
        }
        PictureField(picture)
    }
}

// A picture to send along, such as a screenshot, kept as the JPEG that will go out, so its size
// is what the message carries. Sending waits while it is being made.
private class PictureState {
    var jpeg by mutableStateOf<ByteArray?>(null)
    var busy by mutableStateOf(false)
    var failed by mutableStateOf(false)

    val json get() = jpeg?.let(Picture::json)
}

// The system photo picker gives the picture: it needs no permission. A photo of a modern camera
// takes a while to decode and compress, so that happens off the main thread.
@Composable
private fun AttachPicture(state: PictureState) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val take = { load: () -> Bitmap? ->
        state.busy = true
        state.failed = false
        scope.launch {
            val jpeg = withContext(Dispatchers.Default) { load()?.let { Picture.jpeg(Picture.scaled(it)) } }
            state.failed = jpeg == null
            if (jpeg != null) state.jpeg = jpeg
            state.busy = false
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) take { Picture.load(ctx, uri) }
    }
    if (state.busy) {
        Text(t("Готовлю картинку…"), color = p.secondary, fontSize = 14.sp, modifier = Modifier.testTag("preparing"))
    } else if (state.jpeg == null) {
        IconButton(onClick = {
            val fake = Picture.picked
            if (fake != null) take(fake) else launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }, modifier = Modifier.offset(x = (-12).dp).testTag("attach")) {
            Icon(painterResource(R.drawable.ic_add_photo), t("Приложить картинку"), tint = p.link)
        }
    }
}

// The picture that goes with the message, or why the chosen one could not.
@Composable
private fun PictureField(state: PictureState) {
    val p = LocalPalette.current
    val jpeg = state.jpeg
    if (jpeg == null && !state.failed) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (jpeg != null) {
            // A thumbnail needs an eighth of the picture's side, not a 10 MB bitmap.
            val thumb = remember(jpeg) {
                BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = 8 }).asImageBitmap()
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(thumb, t("Картинка"), contentScale = ContentScale.Crop,
                      modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).testTag("picture"))
                Text(t("%d КБ", (jpeg.size + 1023) / 1024), color = p.secondary, modifier = Modifier.padding(start = 12.dp).weight(1f))
                TextButton(
                    onClick = { state.jpeg = null },
                    modifier = Modifier.testTag("unattach").semantics { contentDescription = t("Убрать картинку") },
                ) { Text(t("Убрать")) }
            }
            Text(t("Картинка уйдёт только разработчику, на почту."), fontSize = 12.sp, color = p.secondary)
        }
        if (state.failed) Text(t("Эту картинку не удалось открыть"), color = MarkDontKnow, fontSize = 14.sp)
    }
}

@Composable
// deck: the deck of the card, another one for a card only looked at.
fun ReportDialog(w: Word, deck: String = Decks.current.id, onDismiss: () -> Unit) {
    if (w.imported) return
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val toast = sentToast()
    var problem by remember { mutableStateOf<String?>(null) }
    // Not saveable: some screens close the form when recreated, and the text would come back in the
    // next form opened there, maybe on another card.
    val text = remember { TextFieldState() }
    var email by remember { mutableStateOf(Telemetry.email) }
    val picture = remember { PictureState() }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("reportDialog").dialogFrame(),
        title = { Text(t("Что не так с карточкой?")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (w.pos == "note") Prefs.native(w.cyr) else Prefs.primary(w.cyr), color = p.secondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((k, t) in if (Repo.isArticle(w)) ARTICLE_PROBLEMS else WORD_PROBLEMS) {
                        SelectChip(t, problem == k) { problem = k }
                    }
                }
                MessageField(text, 2000, t("Что именно не так"), 4, 10, "comment", picture)
                EmailField(email) { email = it }
                if (error.isNotEmpty()) Text(error, color = MarkDontKnow, fontSize = 14.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = problem != null && !picture.busy, onClick = {
                val mail = email.trim()
                error = when {
                    text.text.isBlank() -> t("Напишите, что не так")
                    mail.isNotEmpty() && !Telemetry.isEmail(mail) -> t("Проверьте адрес почты")
                    else -> ""
                }
                if (error.isNotEmpty()) return@TextButton
                val card = JSONObject()
                    .put("key", w.key.take(120)).put("word", Translit.plain(w.cyr).take(120)).put("problem", problem)
                    .put("latin", Prefs.latinFirst).put("stress", Prefs.accentMode).put("deck", w.alternateTranslation?.let { Decks.pick(Decks.current.target, it).id } ?: deck)
                Telemetry.sendFeedback("card", text.text.trim().toString(), card, mail, Env.of(ctx), picture.json, toast)
                onDismiss()
            }) { Text(t("Отправить")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Отмена")) } },
    )
}

@Composable
fun WriteDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val toast = sentToast()
    // Not saveable: some screens close the form when recreated, and the text would come back in the
    // next form opened there, maybe on another card.
    val text = remember { TextFieldState() }
    var email by remember { mutableStateOf(Telemetry.email) }
    val picture = remember { PictureState() }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.dialogFrame(),
        title = { Text(t("Написать разработчику")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(t("Идея, ошибка, вопрос — что угодно."), color = LocalPalette.current.secondary)
                MessageField(text, 4000, t("Сообщение"), 6, 12, "message", picture)
                EmailField(email) { email = it }
                if (error.isNotEmpty()) Text(error, color = MarkDontKnow, fontSize = 14.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = !picture.busy, onClick = {
                val mail = email.trim()
                error = when {
                    text.text.isBlank() -> t("Напишите сообщение")
                    mail.isNotEmpty() && !Telemetry.isEmail(mail) -> t("Проверьте адрес почты")
                    else -> ""
                }
                if (error.isNotEmpty()) return@TextButton
                Telemetry.sendFeedback("app", text.text.trim().toString(), null, mail, Env.of(ctx), picture.json, toast)
                onDismiss()
            }) { Text(t("Отправить")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Отмена")) } },
    )
}

// Offers the report of the last crash once, at the next start of the app.
@Composable
fun CrashDialog() {
    val ctx = LocalContext.current
    val toast = sentToast()
    var report by remember { mutableStateOf(Crash.pending) }
    val r = report ?: return
    val close = {
        Crash.clear()
        report = null
    }
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.dialogFrame(),
        title = { Text(t("Приложение закрылось с ошибкой")) },
        text = {
            Text(
                t("В прошлый раз приложение неожиданно закрылось. Отправить разработчику отчёт, чтобы он мог ") +
                    t("это исправить? В отчёте место в коде, где случилась ошибка, модель телефона, версия Android ") +
                    t("и настройки приложения. Слова и прогресс не отправляются.")
            )
        },
        confirmButton = {
            TextButton(onClick = {
                Telemetry.sendFeedback("crash", r, null, "", Env.of(ctx), null, toast)
                close()
            }) { Text(t("Отправить")) }
        },
        dismissButton = { TextButton(onClick = close) { Text(t("Не отправлять")) } },
    )
}

@Composable
fun WhatSentDialog(onDismiss: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val last = Telemetry.last
    var forgetting by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.dialogFrame(),
        title = { Text(t("Анонимная статистика")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    t("Раз в день уходит: случайный номер этой установки, платформа, версии приложения и системы, ") +
                        t("язык, сколько карточек показано и ответов дано, сколько слов выучено, выбранные разделы ") +
                        t("и настройки, включена ли карточка на экране блокировки и есть ли у неё разрешение, сколько ответов дано на ней, какие экраны открывали.\n\n") +
                        t("Не уходит: слова и ответы по отдельным словам, имя, почта, точное местоположение. Адрес IP сервер не сохраняет."),
                    color = p.secondary,
                )
                Text(if (last != null) t("Последний пакет, %s", last.optString("day")) else t("Пока ничего не отправлялось"), color = p.text)
                if (last != null) {
                    Text(
                        last.toString(1),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(p.panel).padding(10.dp).testTag("packet"),
                    )
                }
                // Quoted when asking about a message or the deletion of the data.
                TextSelection {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(t("Номер этой установки, для статистики"), fontSize = 13.sp, color = p.secondary)
                        Text(Telemetry.id, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = p.text,
                             modifier = Modifier.testTag("installId"))
                        Text(t("Номер для сообщений разработчику"), fontSize = 13.sp, color = p.secondary,
                             modifier = Modifier.padding(top = 6.dp))
                        Text(Telemetry.feedbackId, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = p.text,
                             modifier = Modifier.testTag("feedbackId"))
                    }
                }
                Text(
                    t("Политика конфиденциальности"),
                    color = p.accent,
                    modifier = Modifier.clickable { openLink(ctx, Telemetry.PRIVACY) },
                )
                Text(
                    t("Удалить мои данные с сервера"),
                    fontSize = 13.sp,
                    color = p.secondary,
                    modifier = Modifier.clickable { forgetting = true },
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("Закрыть")) } },
    )
    if (forgetting) ForgetDialog { forgetting = false }
}

@Composable
private fun ForgetDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.dialogFrame(),
        title = { Text(t("Удалить данные с сервера?")) },
        text = {
            Text(
                t("С сервера разработчика удалятся статистика и сообщения, отправленные с этого телефона. Прогресс и ") +
                    t("настройки на телефоне останутся. Приложение получит новые номера и дальше будет отправлять ") +
                    t("статистику уже с ними, если она включена.")
            )
        },
        confirmButton = {
            TextButton(onClick = {
                Telemetry.forget { ok ->
                    Toast.makeText(
                        ctx,
                        if (ok) t("Данные удалены с сервера") else t("Не удалось связаться с сервером. Попробуйте позже"),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                onDismiss()
            }) { Text(t("Удалить")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Отмена")) } },
    )
}

private const val GITHUB = "https://github.com/finist0/reci"

// openShare: the screen of sharing the app, with the dialog closed.
@Composable
fun HelpDialog(onDismiss: () -> Unit, openShare: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    @Composable
    fun HelpRow(title: String, summary: String, onClick: () -> Unit) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
            Text(title, fontSize = 16.sp, color = p.text)
            Text(summary, fontSize = 13.sp, color = p.secondary)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.dialogFrame(),
        title = { Text(t("Помочь автору")) },
        text = {
            Column {
                Text(t("Приложение бесплатное. Вот чем можно помочь:"), color = p.secondary)
                HelpRow(t("Поделиться с другом"), t("QR-код и ссылки на Android, iPhone и компьютер"), openShare)
                HelpRow(t("Оценить приложение"), t("В Google Play")) {
                    Telemetry.count("opened", "rate")
                    // The Play Store app where it is installed, the web page elsewhere.
                    try {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=org.kostja.reci")))
                    } catch (e: ActivityNotFoundException) {
                        openLink(ctx, ShareApp.PLAY)
                    }
                }
                HelpRow(t("Поставить звезду на GitHub"), t("Там лежит код приложения")) {
                    Telemetry.count("opened", "star")
                    openLink(ctx, GITHUB)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("Закрыть")) } },
    )
}
