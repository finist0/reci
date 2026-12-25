@file:OptIn(ExperimentalLayoutApi::class)

package org.kostja.reci.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.kostja.reci.R
import org.kostja.reci.data.*

// The views of My decks that show one's own decks: all of them, and an open one with its words. The
// counterpart of decksView and deckView in web/v225/import-screen.js.

// A way to another view, with an icon before its name.
@Composable
private fun Plate(tag: String, @DrawableRes icon: Int, title: String, modifier: Modifier, open: () -> Unit) = Panel(modifier.testTag(tag),margin=0.dp) {
    Row(Modifier.fillMaxSize().clickable(role=Role.Button,onClick=open).heightIn(min=64.dp).padding(horizontal=16.dp,vertical=12.dp),
        horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
        Icon(painterResource(icon),null,tint=LocalPalette.current.accent,modifier=Modifier.size(26.dp))
        Text(title,Modifier.weight(1f),fontSize=16.sp,fontWeight=FontWeight.SemiBold)
        OpensArrow()
    }
}

@Composable
internal fun DecksView(s: ImportSession) {
    if (!s.loaded) Button(onClick=s::reload) { Text(t("Повторить")) }
    else if (s.families.isEmpty()) Text(t("Своих колод и списков пока нет."))
    for (f in s.families) key(f.id) {
        Panel(Modifier.testTag("family:" + f.id),margin=0.dp) {
            Row(Modifier.fillMaxWidth().clickable(role=Role.Button) { s.openFamily(f) }.padding(horizontal=16.dp,vertical=12.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                    Text(f.name,fontSize=17.sp,fontWeight=FontWeight.Bold)
                    Text(pairText(LanguagePair(f.learned,f.translation)) + " · " + t("Карточек: %d",s.sizes[f.id] ?: 0),
                        style=MaterialTheme.typography.bodySmall,color=LocalPalette.current.secondary)
                }
                OpensArrow()
            }
        }
    }
    s.unfinished?.let { left ->
        Block("unfinished") {
            Text(t("Незавершённый импорт"),style=MaterialTheme.typography.titleMedium)
            if (left.name.isNotEmpty()) Text(left.name)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Button(onClick={ s.recover(true) }) { Text(t("Продолжить")) }
                TextButton(onClick={ s.recover(false) }) { Text(t("Отмена")) }
            }
        }
    }
    // All as high as the one whose name takes the most lines.
    Column(Modifier.height(IntrinsicSize.Min),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        val equal = Modifier.weight(1f)
        // A list goes by the languages learned, and the first start has not asked for them yet.
        if (!s.first) Plate("newList",R.drawable.ic_add,t("Создать новый список"),equal,s::openList)
        Plate("fromFile",R.drawable.ic_folder_open,t("Загрузить колоду из файла"),equal,s::openFile)
        Plate("fromCatalogue",R.drawable.ic_book,t("Выбрать колоду из готового каталога"),equal,s::openCatalogue)
    }
}

@Composable
internal fun FileView(s: ImportSession, pick: (CatalogueDeck?) -> Unit) {
    Text(t("Колода из файла"),Modifier.semantics { heading() },style=MaterialTheme.typography.titleMedium)
    Text(t("Выберите файл Anki (.apkg), CSV, TSV или TXT либо вставьте прямую HTTPS-ссылку на файл колоды."),style=MaterialTheme.typography.bodyLarge)
    Block("fileImport") {
        Button(onClick={ pick(null) },modifier=Modifier.fillMaxWidth()) { Text(t("Выбрать файл")) }
        OutlinedTextField(s.urlField,modifier=Modifier.fillMaxWidth(),lineLimits=TextFieldLineLimits.SingleLine,label={ Text(t("Ссылка HTTPS")) })
        val host = remember(s.url) { runCatching { s.coordinator.address(s.url).host }.getOrNull() }
        if (host != null) Text(host)
        TextButton(onClick={ s.take(DeckInput.Link(s.url)) },enabled=s.url.isNotBlank()) { Text(t("Скачать и проверить")) }
    }
}

// An open deck or list: its name, languages and words, each changed in its place. `ask` puts a
// question and does the act after a yes.
@Composable
internal fun DeckView(s: ImportSession, deck: OpenDeck, list: LazyListState, ask: (String,String,() -> Unit) -> Unit, columns: () -> Unit) {
    val family = deck.family
    val pair = LanguagePair(family.learned,family.translation)
    val query = s.query
    val found = remember(deck,query) { deck.matching(query) }
    val shown = found.take(s.shown)
    val choices = remember(I18n.locale,s.families) {
        DeckLanguages.choices(s.families.flatMap { listOf(it.learned,it.translation) },I18n.locale)
    }
    LazyColumn(Modifier.fillMaxSize().testTag("deck"),list,PaddingValues(18.dp)) {
        item("head") {
            Column(Modifier.padding(bottom=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                DeckName(s,family)
                LanguageRow(pair,choices,pick=s::setLanguage)
                Text(countsText(deck.counts),style=MaterialTheme.typography.bodySmall,color=LocalPalette.current.secondary)
                if (s.learning(pair)) Button(onClick=columns) { Text(t("Учить столбиком")) }
                FlowRow(Modifier.fillMaxWidth(),Arrangement.SpaceBetween,itemVerticalAlignment=Alignment.CenterVertically) {
                    Text(t("Слова"),Modifier.semantics { heading() },style=MaterialTheme.typography.titleMedium)
                    Button(onClick=s::openList) { Text(t("Добавить слова")) }
                }
                if (deck.words.size > PORTION) OutlinedTextField(s.queryField,modifier=Modifier.fillMaxWidth().testTag("findWord"),
                    lineLimits=TextFieldLineLimits.SingleLine,label={ Text(t("Найти слово")) })
                if (found.isEmpty()) Text(t("Ничего не найдено"))
            }
        }
        itemsIndexed(shown,key={ _,word -> word.id }) { i,word ->
            val top = if (i == 0) 20.dp else 0.dp
            val bottom = if (i == shown.lastIndex) 20.dp else 0.dp
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top,top,bottom,bottom)).background(LocalPalette.current.card)) {
                if (i > 0) HorizontalDivider(color=LocalPalette.current.divider)
                val edit = s.edit
                if (edit != null && edit.id == word.id) WordEditor(s,edit,word,ask)
                else WordRow(word) {
                    if (s.unsaved) ask(t("Исправление не сохранено. Закрыть без него?"),t("Закрыть")) { s.openWord(word) } else s.openWord(word)
                }
            }
        }
        item("foot") {
            Column(Modifier.padding(top=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                val more = found.size - shown.size
                if (more > 0) TextButton(onClick=s::showMore) { Text(t("Показать ещё: %d",more.coerceAtMost(PORTION))) }
                deck.offer?.let { offer -> TextButton(onClick={ s.openForm(offer) }) { Text(t("Предложить эту колоду в каталог")) } }
                TextButton(onClick={
                    s.askDeletion { counts ->
                        ask(t("Удалить колоду вместе с её прогрессом и избранным?") + " " + countsText(counts),t("Удалить колоду")) { s.delete(counts) }
                    }
                },enabled=!s.busy) { Text(t("Удалить колоду"),color=LocalPalette.current.secondary) }
            }
        }
    }
}

private fun countsText(counts: Triple<Int,Int,Int>) = t("Карточек: %d, звёзд: %d, с прогрессом: %d",counts.first,counts.second,counts.third)

// The pencil stands at the first line of a long name.
@Composable
private fun DeckName(s: ImportSession, family: ImportFamily) = Row(horizontalArrangement=Arrangement.spacedBy(8.dp),
    verticalAlignment=if (s.renaming == null) Alignment.Top else Alignment.CenterVertically) {
    val field = s.renaming
    if (field == null) {
        Text(family.name,Modifier.weight(1f).padding(vertical=9.dp).semantics { heading() }.testTag("deckTitle"),fontSize=24.sp,lineHeight=30.sp,fontWeight=FontWeight.Bold)
        IconButton(onClick=s::rename,enabled=!s.busy,modifier=Modifier.size(48.dp)) { Icon(painterResource(R.drawable.ic_edit),t("Переименовать"),tint=LocalPalette.current.link) }
    } else {
        val focus = remember { FocusRequester() }
        // Only as it opens, not each time it is scrolled into view again.
        LaunchedEffect(field) { if (s.reached(field)) focus.requestFocus() }
        OutlinedTextField(field,inputTransformation=remember { MessageLimit(256) },modifier=Modifier.weight(1f).focusRequester(focus).testTag("deckName"),
            readOnly=s.busy,lineLimits=TextFieldLineLimits.SingleLine,label={ Text(t("Название колоды")) },
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),onKeyboardAction={ s.saveName() })
        IconButton(onClick=s::saveName,enabled=!s.busy) { Icon(painterResource(R.drawable.ic_check),t("Сохранить"),tint=LocalPalette.current.link) }
    }
}

@Composable
private fun WordRow(word: DeckWord, open: () -> Unit) =
    Column(Modifier.fillMaxWidth().clickable(onClickLabel=t("Изменить"),role=Role.Button,onClick=open).testTag("word:" + word.id)
        .heightIn(min=48.dp).padding(horizontal=16.dp,vertical=10.dp),Arrangement.Center) {
        Text(word.word,fontSize=16.sp,fontWeight=FontWeight.SemiBold)
        Text(remember(word) { senseLine(word.meaning) },fontSize=15.sp,color=LocalPalette.current.secondary)
    }

@Composable
private fun WordEditor(s: ImportSession, edit: WordEdit, word: DeckWord, ask: (String,String,() -> Unit) -> Unit) {
    val place = remember { BringIntoViewRequester() }
    // It is higher than the row it opened from, which may stand at the edge of the screen.
    LaunchedEffect(edit) { if (s.reached(edit)) place.bringIntoView() }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(place).testTag("editor").semantics { contentDescription = word.word }
        .padding(horizontal=16.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(edit.wordField,modifier=Modifier.fillMaxWidth().testTag("editWord"),readOnly=s.busy,lineLimits=TextFieldLineLimits.SingleLine,
            label={ Text(t("Слово")) },keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),onKeyboardAction={ s.saveWord() })
        OutlinedTextField(edit.meaningField,modifier=Modifier.fillMaxWidth().testTag("editMeaning"),readOnly=s.busy,
            lineLimits=TextFieldLineLimits.MultiLine(1,6),label={ Text(t("Перевод")) })
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button(onClick=s::saveWord,enabled=!s.busy) { Text(t("Сохранить")) }
            TextButton(onClick={ s.back() }) { Text(t("Отмена")) }
            TextButton(onClick={
                s.askRemoval { begun ->
                    ask(t("Убрать «%s» из колоды?",word.word) + (if (begun) "\n" + t("Прогресс и звезда этого слова пропадут.") else ""),t("Убрать"),s::removeWord)
                }
            },enabled=!s.busy) { Text(t("Убрать")) }
        }
    }
}
