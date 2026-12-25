package org.kostja.reci.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.kostja.reci.data.*
import java.util.Locale
import kotlinx.coroutines.flow.dropWhile

@Composable
internal fun ImportScreen(s: ImportSession, pick: (CatalogueDeck?) -> Unit, close: () -> Unit, study: () -> Unit, columns: (String) -> Unit) {
    val ctx = LocalContext.current
    var deleting by remember { mutableStateOf(false) }
    // What to do once the unsaved list may be lost, while that is asked.
    var losing by remember { mutableStateOf<(() -> Unit)?>(null) }
    // Derived, or every letter typed into the list would compose the whole screen again.
    val unsaved by remember(s) { derivedStateOf { s.draft?.let { it.rows.isNotEmpty() || it.text.isNotBlank() } == true } }
    fun leave(go: () -> Unit) {
        if (unsaved) losing = {
            s.dropDraft()
            go()
        } else go()
    }
    fun back() { if (!s.saving && !s.back()) leave(close) }
    val inside = s.loading != null || !s.busy && s.source == null && (s.browsing != null || s.form != null)
    androidx.activity.compose.BackHandler(enabled = s.saving || unsaved || inside) { back() }
    Surface(color=LocalPalette.current.bg,contentColor=LocalPalette.current.text) {
        Box(Modifier.fillMaxSize()) {
            WinterTheme.from(Prefs.themeMode)?.let { WinterArtwork(it,Modifier.matchParentSize()) }
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Header(t("Мои колоды"), onBack = ::back)
                val scroll = rememberScrollState()
                // The message is at the top of each view.
                LaunchedEffect(s.browsing,s.browsing?.filter,s.form) { scroll.scrollTo(0) }
                val list = s.draft.takeIf { s.listing && !s.busy && s.review == null && s.source == null }
                if (list != null) ListDraftView(s,list)
                else Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.message.isNotEmpty()) Text(s.message)
                    s.mail?.let { MailOffer(it) }
                    if (s.counted) Text(t("Мы узнаем об этом: номер колоды в каталоге и код ошибки уйдут с анонимной статистикой."))
                    s.changedPage?.let { page -> TextButton(onClick={ openLink(ctx,page) },modifier=Modifier.testTag("changedPage")) { Text(t("Страница колоды")) } }
                    s.flag?.let { flag -> Button(onClick={ s.openForm(flag) }) { Text(t("Сообщить о проблеме")) } }
                    val source = s.source
                    val review = s.review
                    if (!s.busy && s.textFile != null && review == null) {
                        val separators = listOf(null,'\t',',',';','|',' ',':')
                        Panel(margin=0.dp) {
                            Field(t("Разделитель"),listOf(t("Автоматически"),"⇥",",",";","|","␣",":"),separators.indexOf(s.separator)) {
                                s.separator = separators[requireNotNull(it)]
                                s.reparse()
                            }
                        }
                        Row {
                            Checkbox(s.header,{ s.header=it; s.reparse() })
                            Text(t("Первая строка содержит названия полей"))
                        }
                    }
                    val form = s.form
                    val browsing = s.browsing
                    if (s.busy) {
                        s.loading?.let {
                            Text(it.title,style=MaterialTheme.typography.titleMedium)
                            Text(t("Загрузка колоды…"))
                        }
                        CircularProgressIndicator()
                        if (s.loading != null) TextButton(onClick=s::cancelLoading) { Text(t("Отмена")) }
                        if (s.previewCount.isNotEmpty()) Text(t("Подготовка предпросмотра…") + " " + s.previewCount)
                        if (s.wikiJob != null) TextButton(onClick=s::stopWiktionary) { Text(t("Отмена")) }
                    } else if (s.abandoned != null) {
                        Text(t("Незавершённый импорт"))
                        Button(onClick={ s.recover(true) }) { Text(t("Продолжить")) }
                        TextButton(onClick={ s.recover(false) }) { Text(t("Отмена")) }
                    } else if (review != null) {
                        val p = review.preview
                        Text(t("Карточек: %d",p.count))
                        if (p.cloze > 0) Text(t("Пропущены задания с пропусками: %d",p.cloze))
                        if (p.emptyAfterMedia > 0) Text(t("Пропущены записи только с медиа: %d",p.emptyAfterMedia))
                        if (p.emptyRequired > 0) Text(t("Пропущены записи с пустыми полями: %d",p.emptyRequired))
                        if (p.oversized > 0) Text(t("Пропущены записи с очень длинным полем: %d",p.oversized))
                        Text(t("Аудио и изображения не импортируются."))
                        p.first.forEach { card ->
                            Text(card.word.take(160) + " — " + senseLine(card.meaning).take(160))
                            listOfNotNull(card.example?.let(::plainExample),card.exampleTranslation,card.note?.let(AnkiMarkup::plain)).forEach { Text(it.take(160)) }
                        }
                        Text(t("Новых: %d, изменено: %d, сохранено прежних: %d",s.changes.first,s.changes.second,s.changes.third))
                        Text(t("Без изменений: %d",s.unchanged))
                        if (s.mappingChange == MappingChange.REVERSED) Text(t("Обратное направление будет сохранено в новой колоде без прогресса."))
                        if (s.mappingChange == MappingChange.UNCERTAIN) Text(t("Поля изменились. Карточки будут сохранены в новой колоде без прогресса."))
                        if (s.samples.size > 1) LazyColumn(Modifier.heightIn(max=220.dp)) {
                            items(s.samples) { (type,sample) -> Text(type + " · " + t("Карточек: %d",sample.first) + "\n" + sample.second) }
                        }
                        Name(s)
                        Text(t("Определено автоматически") + " · " + guess(review.learned))
                        Language(t("Учу"),s.learned) { s.learnedChosen = true; s.learned = it }
                        Text(t("Определено автоматически") + " · " + guess(review.translation))
                        Language(t("Перевод на"),s.translation) { s.translationChosen = true; s.translation = it }
                        if (s.changingPair)
                            s.affected?.let { Text(t("Карточек: %d, звёзд: %d, с прогрессом: %d",it.first,it.second,it.third)) }
                        val valid = (!s.changingPair || s.affected != null) && p.count > 0 && s.name.isNotBlank() && s.learned.isNotBlank() && s.translation.isNotBlank()
                        if (s.first) Button(onClick = { s.commit(study) }, enabled = valid) { Text(t("Сохранить и учить")) }
                        else {
                            Button(onClick = { s.commit() }, enabled = valid) { Text(t("Сохранить колоду")) }
                            TextButton(onClick = { s.commit(study) }, enabled = valid) { Text(t("Сохранить и учить")) }
                        }
                        TextButton(onClick = { s.review = null }) { Text(t("Выбор полей")) }
                    } else if (source != null) {
                        if (s.branches.size > 1) {
                            Text(t("Разделы"))
                            LazyColumn(Modifier.heightIn(max=260.dp)) {
                                items(s.branches.keys.toList()) { title ->
                                    val subtree = s.branches.getValue(title)
                                    Row {
                                        Checkbox(subtree.all { it in s.selected },{ on ->
                                            s.selected = if (on) s.selected + subtree else s.selected - subtree
                                        })
                                        Text(title)
                                    }
                                }
                            }
                        }
                        Text(t("Выбор полей"))
                        source.types.values.forEach { type ->
                            Panel(margin=0.dp) {
                                val m = s.mappings[type.id]
                                Text(type.name,Modifier.padding(start=16.dp,end=16.dp,top=12.dp))
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Checkbox(checked = m != null, onCheckedChange = {
                                        s.mappings = s.mappings + (type.id to if (it) AnkiReader.suggestType(source,type) else null)
                                    })
                                    Text(t("Импортировать"))
                                }
                                if (m != null) {
                                    fun change(mapping: AnkiMapping) { s.mappings = s.mappings + (type.id to mapping) }
                                    s.examples[type.id]?.let { (count,fields) ->
                                        Text(t("Карточек: %d",count),Modifier.padding(horizontal=16.dp))
                                        Text(fields.getOrNull(m.word).orEmpty() + " — " + fields.getOrNull(m.meaning).orEmpty(),Modifier.padding(horizontal=16.dp))
                                    }
                                    TextButton(onClick={ change(m.copy(word=m.meaning,meaning=m.word)) },modifier=Modifier.padding(horizontal=4.dp)) { Text(t("Поменять поля местами")) }
                                    Field(t("Слово"),type.fields,m.word,excluded=m.meaning) { index ->
                                        val i = requireNotNull(index)
                                        change(m.copy(word=i))
                                    }
                                    Field(t("Перевод"),type.fields,m.meaning,excluded=m.word) { index ->
                                        val i = requireNotNull(index)
                                        change(m.copy(meaning=i))
                                    }
                                    Field(t("Пример"),type.fields,m.example,true) { change(m.copy(example=it)) }
                                    Field(t("Перевод примера"),type.fields,m.exampleTranslation,true) { change(m.copy(exampleTranslation=it)) }
                                    Field(t("Примечание"),type.fields,m.note,true) { change(m.copy(note=it)) }
                                }
                            }
                        }
                        Button(onClick=s::preview,enabled=s.selected.isNotEmpty() && s.mappings.values.any { it != null }) { Text(t("Предпросмотр")) }
                        TextButton(onClick=s::discardFile) { Text(t("Отмена")) }
                    } else if (form != null) CatalogueFormView(s,form)
                    else if (browsing != null) CatalogueView(s,browsing,pick)
                    else {
                        val family = s.editing
                        val saved = s.savedList
                        if (family == null && saved != null) StudyColumns { leave { columns(saved) } }
                        if (family != null) {
                            Text(family.name)
                            s.affected?.let { Text(t("Карточек: %d, звёзд: %d, с прогрессом: %d",it.first,it.second,it.third)) }
                            // The columns read the cards the app has loaded, which are of the pair learned.
                            if (!s.first && Decks.current.pair == LanguagePair(family.learned,family.translation)) StudyColumns { leave { columns(family.id) } }
                            Name(s)
                            Button(onClick=s::rename,enabled=s.name.isNotBlank()) { Text(t("Переименовать")) }
                            Language(t("Учу"),s.learned) { s.learnedChosen = true; s.learned = it }
                            Language(t("Перевод на"),s.translation) { s.translationChosen = true; s.translation = it }
                            Button(onClick=s::correct,enabled=s.affected != null) { Text(t("Изменить языки")) }
                            TextButton(onClick={ s.confirmDeletion { deleting = true } },enabled=s.affected != null) { Text(t("Удалить колоду")) }
                        }
                        s.offer?.let { offer -> TextButton(onClick={ s.openForm(offer) }) { Text(t("Предложить эту колоду в каталог")) } }
                        if (family != null) Text(t("Обновить эту колоду"))
                        if (family == null && s.families.isEmpty()) Block("libraryIntro") {
                            Text(t("Выберите файл Anki (.apkg), CSV, TSV или TXT либо вставьте прямую HTTPS-ссылку на файл колоды."),style=MaterialTheme.typography.bodyLarge)
                        }
                        Block("libraryImport") {
                            Button(onClick={ pick(null) },modifier=Modifier.fillMaxWidth()) { Text(t("Выбрать файл")) }
                            OutlinedTextField(s.urlField,modifier=Modifier.fillMaxWidth(),lineLimits=TextFieldLineLimits.SingleLine,label={ Text(t("Ссылка HTTPS")) })
                            val host = remember(s.url) { runCatching { s.coordinator.address(s.url).host }.getOrNull() }
                            if (host != null) Text(host)
                            TextButton(onClick={ s.take(DeckInput.Link(s.url)) },enabled=s.url.isNotBlank()) { Text(t("Скачать и проверить")) }
                        }
                        if (family == null) {
                            val listing = s.job == null && !s.first
                            if (s.families.isNotEmpty() || listing) Block("libraryDecks") {
                                s.families.forEach {
                                    TextButton(onClick={ s.openFamily(it) }) { Text(it.name + " · " + it.learned + " → " + it.translation) }
                                }
                                if (listing) TextButton(onClick=s::openList) { Text(t("Создать список")) }
                            }
                            if (s.job == null) Block("libraryCatalogue") {
                                Text(t("Каталог колод"),style=MaterialTheme.typography.titleMedium)
                                Text(t("Готовые колоды Anki, которые сделали другие люди."))
                                Button(onClick=s::openCatalogue) { Text(t("Открыть каталог")) }
                            }
                        } else TextButton(onClick={ s.choose(null) }) { Text(t("Мои колоды")) }
                    }
                }
            }
        }
    }
    losing?.let { go ->
        AlertDialog(onDismissRequest={ losing=null },text={ Text(t("Список не сохранён. Закрыть и потерять его?")) },
            confirmButton={ TextButton(onClick={ losing=null; go() }) { Text(t("Закрыть")) } },
            dismissButton={ TextButton(onClick={ losing=null }) { Text(t("Отмена")) } })
    }
    val impact = s.affected
    if (deleting && impact != null) AlertDialog(onDismissRequest={ deleting=false },text={ Text(t("Удалить колоду вместе с её прогрессом и избранным?") + " " + t("Карточек: %d, звёзд: %d, с прогрессом: %d",impact.first,impact.second,impact.third)) },
        confirmButton={ TextButton(onClick={ deleting=false; s.delete() }) { Text(t("Удалить колоду")) } },
        dismissButton={ TextButton(onClick={ deleting=false }) { Text(t("Отмена")) } })
}

// A panel of the page with room around what it holds.
@Composable
internal fun Block(tag: String, content: @Composable () -> Unit) = Panel(Modifier.testTag(tag),margin=0.dp) {
    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun StudyColumns(open: () -> Unit) = Button(onClick=open) { Text(t("Учить столбиком")) }

@Composable
private fun ListDraftView(s: ImportSession, d: ListDraft) {
    val wiki = Wiktionary.source(d.pair.learned,d.pair.translation)
    val missing by remember(d) { derivedStateOf { SchoolList.needsTranslation(d.rows) } }
    // Above the list: the button that gave the message may stand at its far end.
    if (s.message.isNotEmpty()) Text(s.message,Modifier.padding(horizontal=18.dp,vertical=8.dp))
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        item {
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(t("Новый список"),style=MaterialTheme.typography.titleMedium)
                Text(d.pair.learned + " → " + d.pair.translation)
                OutlinedTextField(d.nameField,inputTransformation=remember { MessageLimit(256) },modifier=Modifier.fillMaxWidth(),lineLimits=TextFieldLineLimits.SingleLine,label={ Text(t("Название списка")) })
                Text(t("По слову в строке или через запятую. Перевод можно дать после тире."))
                OutlinedTextField(d.textField,modifier=Modifier.fillMaxWidth(),lineLimits=TextFieldLineLimits.MultiLine(5),label={ Text(t("Слова")) })
                Button(onClick=s::addWords) { Text(t("Добавить слова")) }
                TextButton(onClick=s::addFavourites) { Text(t("Добавить избранное")) }
                if (wiki != null && missing > 0) {
                    Text(t("Слова без перевода можно поискать в Викисловаре: по кнопке они будут отправлены на %s.",wiki.host))
                    TextButton(onClick=s::askWiktionary) { Text(t("Найти в Викисловаре: %d",missing)) }
                }
            }
        }
        if (d.rows.isNotEmpty()) item { Text(t("Слов: %d",d.rows.size),style=MaterialTheme.typography.titleSmall) }
        items(d.rows,key={ it.word }) { DraftRow(d,it) }
        item {
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Button(onClick=s::saveList) { Text(t("Сохранить список")) }
                TextButton(onClick={ s.listing = false }) { Text(t("Мои колоды")) }
            }
        }
    }
    val words = s.wikiWords
    if (wiki != null && words != null) AlertDialog(onDismissRequest={ s.wikiWords = null },
        text={ Text(t("Отправить эти слова на %s?",wiki.host) + "\n\n" + words.joinToString("\n"),Modifier.verticalScroll(rememberScrollState())) },
        confirmButton={ TextButton(onClick=s::findMissing) { Text(t("Отправить")) } },
        dismissButton={ TextButton(onClick={ s.wikiWords = null }) { Text(t("Отмена")) } })
}

@Composable
private fun DraftRow(d: ListDraft, row: SchoolList.Row) = Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
    // The text as typed: the row keeps it parted into senses, so a field showing the row would
    // drop a separator or a space the moment it is typed. Senses it did not give are shown instead.
    val field = rememberTextFieldState(row.meanings.joinToString("; "))
    val opened = remember { field.text.toString() }
    // The senses the field last agreed on with the row. The row is asked as it is now, not as it was
    // composed: the field may have been typed into since.
    var agreed by remember { mutableStateOf<List<String>?>(null) }
    fun senses() = d.rows.firstOrNull { it.word == row.word }?.meanings
    fun take(typed: String) {
        val now = senses()
        val own = SchoolList.retyped(row,typed).meanings
        val given = own != now && typed != now?.joinToString("; ")
        agreed = if (given) own else now
        if (given) d.retype(row.word,typed)
    }
    // The row takes an edit at once, as the list may be saved right after it. An undo passes this by.
    val taking = remember { InputTransformation { if (!asCharSequence().contentEquals(originalText)) take(toString()) } }
    LaunchedEffect(Unit) {
        snapshotFlow { field.text.toString() }.dropWhile { it == opened }.collect { take(it) }
    }
    LaunchedEffect(row.meanings) {
        val now = senses() ?: return@LaunchedEffect
        if (now != agreed && now != SchoolList.retyped(row,field.text.toString()).meanings) field.setTextAndPlaceCursorAtEnd(now.joinToString("; "))
    }
    OutlinedTextField(field,inputTransformation=taking,
        modifier=Modifier.fillMaxWidth().testTag("translation-" + row.word),label={ Text(row.word) },
        supportingText=if (row.meanings.isEmpty()) ({ Text(t("Нужен перевод")) }) else null)
    Row(verticalAlignment=Alignment.CenterVertically) {
        when (row.origin) {
            "deck" -> "Из словаря"
            "own" -> "Свой перевод"
            "private" -> "Из моей колоды"
            "wiki" -> "Викисловарь"
            else -> null
        }?.let { Text(t(it),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall) }
        val remove = t("Убрать")
        TextButton(onClick={ d.remove(row.word) },modifier=Modifier.semantics { contentDescription = remove + ": " + row.word }) { Text(remove) }
    }
}

@Composable
private fun MailOffer(text: String) {
    val ctx = LocalContext.current
    var note by remember(text) { mutableStateOf("") }
    Text(t("Расскажите нам, что не получилось: откроется черновик письма с названием файла, диагностикой и ссылкой на колоду, если она известна. В ссылке может быть ключ доступа. Прочитайте черновик, поправьте и отправьте сами. Файл колоды к письму не прикладывается."))
    Button(onClick={
        note = try {
            ctx.startActivity(Intent(Intent.ACTION_SENDTO,Uri.parse(ImportMail.mailto(text))))
            ""
        } catch (_: ActivityNotFoundException) { t("Нет почтовой программы. Скопируйте текст письма и отправьте его на адрес ниже.") }
    }) { Text(t("Написать нам письмо")) }
    if (note.isNotEmpty()) Text(note)
    SelectionContainer { Text(ImportMail.ADDRESS) }
    TextButton(onClick={
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text",text))
        note = t("Текст письма скопирован")
    }) { Text(t("Скопировать текст письма")) }
}

private fun guess(g: AnkiLanguages.Guess) = listOfNotNull(g.tag?.let(::languageName), t(when (g.confidence) {
    "likely" -> "Вероятно"; "possible" -> "Возможно"; else -> "Не определено"
})).joinToString(" · ")

@Composable
private fun Name(s: ImportSession) {
    OutlinedTextField(s.nameField,modifier=Modifier.testTag("deckName"),lineLimits=TextFieldLineLimits.SingleLine,label={ Text(t("Название колоды")) })
}

@Composable
internal fun Field(label: String, fields: List<String>, index: Int?, optional: Boolean = false, excluded: Int? = null, select: (Int?) -> Unit) {
    MenuChoice(label,"field:" + label,(if (optional) listOf<Int?>(null) else emptyList<Int?>()) + fields.indices.filter { it != excluded },index,
        { i -> i?.let(fields::getOrNull) ?: "—" },fields,select)
}

internal fun languageName(tag: String) = Locale.forLanguageTag(tag).getDisplayName(I18n.locale)

@Composable
internal fun Language(label: String, value: String, change: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val locale = I18n.locale
    // A list to search in, too long for a menu: the arrow of the rows that open a page.
    Panel(margin=0.dp) {
        ValueRow(label,if (value.isEmpty()) "—" else languageName(value),Modifier.testTag("language-" + label).clickable { open=true },end={ OpensArrow() })
    }
    if (!open) return
    val field = remember { TextFieldState() }
    val query by field
    val choices = remember(locale,value) {
        val preferred = listOf(value,"sr","ru","en","es","zh","de","fr","it","ja").filter { it.isNotEmpty() }.distinct()
        (preferred + Locale.getISOLanguages().toList() + Locale.getAvailableLocales().map { it.toLanguageTag() })
            .distinct().map { it to Locale.forLanguageTag(it).getDisplayName(locale) }.filter { it.first != "und" && (it.first in preferred || !it.first.equals(it.second,true)) }
            .sortedWith(compareBy({ preferred.indexOf(it.first).takeIf { n -> n >= 0 } ?: Int.MAX_VALUE },{ it.second }))
    }
    val custom = runCatching { inputLanguageTag(query.trim()) }.getOrNull()
    AlertDialog(onDismissRequest={ open=false },title={ Text(label) }, text={
        Column {
            OutlinedTextField(field,modifier=Modifier.testTag("languageQuery"),lineLimits=TextFieldLineLimits.SingleLine,label={ Text(t("Язык или код BCP 47")) })
            LazyColumn(Modifier.height(240.dp)) {
                items(choices.filter { it.first.contains(query,true) || it.second.contains(query,true) }) { (tag,name) ->
                    TextButton(onClick={ change(tag); open=false }) { Text(name + " · " + tag) }
                }
            }
        }
    },confirmButton={ if (custom != null && query.isNotBlank()) TextButton(onClick={ change(custom); open=false },modifier=Modifier.testTag("languageCode")) { Text(custom) } },
        dismissButton={ TextButton(onClick={ open=false }) { Text(t("Отмена")) } })
}
