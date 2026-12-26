package org.kostja.reci.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.kostja.reci.data.Decks
import org.kostja.reci.data.Repo
import org.kostja.reci.data.TypedAnswer
import org.kostja.reci.data.Word
import org.kostja.reci.data.t

// «С клавиатуры» on the card: what TypedAnswer checks, as the card shows it.

internal val Word.learnedTag get() = importedLearned ?: Decks.current.target

fun typeable(w: Word) = TypedAnswer.typeable(w.cyr, w.pos, w.learnedTag)

fun checkTyped(typed: String, w: Word) = TypedAnswer.check(typed, w.cyr, w.learnedTag) { TypedAnswer.synonyms(w, Repo.words) }

// Whether [showing] came by turning the card on this screen. Not so the card the screen opens on,
// at the start or on the way back from another screen: a keyboard would jump up unasked.
@Composable
fun turnedTo(showing: String?): Boolean {
    val opened = remember { arrayOfNulls<String>(1) }
    if (opened[0] == null) opened[0] = showing
    return showing != opened[0]
}

// The field that stands where the word is hidden. An empty answer is «Не помню».
@Composable
fun TypingField(w: Word, focused: Boolean, onCheck: (String) -> Unit) {
    val p = LocalPalette.current
    val typed = rememberTextFieldState()
    val text by typed
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focused) focus.requestFocus() }
    val style = TextStyle(fontFamily = Serif, fontSize = 22.sp.card(), fontWeight = FontWeight.SemiBold, color = p.text)
    Column(Modifier.fillMaxWidth().padding(end = 40.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().border(1.dp, p.accent, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp)) {
            BasicTextField(
                state = typed,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = style,
                cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done,
                    hintLocales = LocaleList(Locale(w.learnedTag)),
                ),
                onKeyboardAction = { onCheck(text) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("typedWord"),
                // Inside the field, so that TalkBack names an empty one by it and reads what is typed after.
                decorator = { field ->
                    if (text.isEmpty()) Text(t("Напишите слово"), style = style.copy(color = p.faint))
                    field()
                },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                t("Проверить"),
                fontSize = 16.sp.card(),
                fontWeight = FontWeight.SemiBold,
                color = p.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(p.highlight)
                    .clickable { onCheck(text) }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            )
            DontRemember({ onCheck("") })
        }
    }
}

@Composable
fun DontRemember(onClick: () -> Unit, modifier: Modifier = Modifier) = Text(
    t("Не помню"),
    fontSize = 15.sp.card(),
    color = LocalPalette.current.accent,
    modifier = modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
)

// Above the word once it is checked: the verdict, and what was typed against the word.
@Composable
fun VerdictBox(v: TypedAnswer.Verdict, slips: Int = 0) {
    // slips: the wrong tiles taken, none where the word was typed.
    val verdict = if (slips == 1) t("Почти: одна ошибка") else if (slips > 1) t("Ошибок: %d", slips) else when (v.kind) {
        TypedAnswer.Kind.EMPTY -> return
        TypedAnswer.Kind.RIGHT -> t("Верно")
        TypedAnswer.Kind.LOOSE -> t("Верно, но пишется так:")
        TypedAnswer.Kind.WRONG -> t("Неверно")
        TypedAnswer.Kind.NEAR -> when (v.hint) {
            TypedAnswer.Hint.SE -> t("Почти: посмотрите на возвратную частицу")
            TypedAnswer.Hint.ARTICLE -> t("Почти: посмотрите на артикль")
            TypedAnswer.Hint.MARKS -> t("Почти: посмотрите на буквы")
            TypedAnswer.Hint.PART -> t("Почти: это одно из слов карточки")
            TypedAnswer.Hint.SYNONYM -> t("Тоже верно, но на этой карточке другое слово")
            else -> t("Почти: похоже на опечатку")
        }
    }
    val p = LocalPalette.current
    CardTextScale {
        Column(Modifier.fillMaxWidth().padding(end = 40.dp, bottom = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(
                verdict,
                fontSize = 16.sp.card(),
                fontWeight = FontWeight.SemiBold,
                color = when (v.kind) {
                    TypedAnswer.Kind.WRONG -> MarkDontKnow
                    TypedAnswer.Kind.NEAR -> p.accent
                    else -> p.known
                },
            )
            if (v.kind != TypedAnswer.Kind.RIGHT && v.diff.isNotEmpty()) {
                val letters = buildAnnotatedString {
                    for ((type, text) in v.diff) if (text == " " && type != TypedAnswer.Type.EQUAL) {
                        // A space alone would not be seen.
                        appendInlineContent(type.name, text)
                    } else when (type) {
                        TypedAnswer.Type.EQUAL -> append(text)
                        TypedAnswer.Type.MARKED -> withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { append(text) }
                        TypedAnswer.Type.EXTRA -> withStyle(SpanStyle(color = MarkDontKnow, textDecoration = TextDecoration.LineThrough)) { append(text) }
                        TypedAnswer.Type.MISSING -> withStyle(SpanStyle(color = p.secondary, textDecoration = TextDecoration.Underline)) { append(text) }
                    }
                }
                Text(
                    letters, fontFamily = Serif, fontSize = 22.sp.card(), lineHeight = 30.sp.card(), fontWeight = FontWeight.SemiBold, color = p.text,
                    inlineContent = TypedAnswer.Type.entries.associate { type ->
                        type.name to InlineTextContent(Placeholder(0.9.em, 0.4.em, PlaceholderVerticalAlign.AboveBaseline)) {
                            OpenBox(if (type == TypedAnswer.Type.EXTRA) MarkDontKnow else p.secondary, Modifier.fillMaxSize())
                        }
                    },
                    modifier = Modifier.testTag("compared"),
                )
            }
            if (v.kind == TypedAnswer.Kind.NEAR) {
                Text(t("Оцените сами: «Знаю» или «Не знаю»"), fontSize = 13.sp.card(), lineHeight = 18.sp.card(), color = p.secondary)
            }
        }
    }
}
