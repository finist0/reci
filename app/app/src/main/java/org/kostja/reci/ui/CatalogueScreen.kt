package org.kostja.reci.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import org.kostja.reci.R
import org.kostja.reci.data.*
import java.text.Collator

// The catalogue of decks in My decks, and the forms of its two messages.
@Composable
internal fun CatalogueView(s: ImportSession, b: Browsing, pick: (CatalogueDeck?) -> Unit) {
    val names = remember(I18n.locale) {
        val alphabet = Collator.getInstance(I18n.locale)
        Comparator<String> { x, y -> alphabet.compare(languageName(x),languageName(y)) }
    }
    Text(t("Каталог колод"),style=MaterialTheme.typography.titleMedium)
    val ctx = LocalContext.current
    Block("ankiWeb") {
        Text(t("Ещё больше колод есть на сайте AnkiWeb. Выберите там нужную, скачайте файл и откройте его здесь."))
        TextButton(onClick={ openLink(ctx,Catalogue.ANKIWEB) }) { Text(t("Открыть AnkiWeb")) }
        Button(onClick={ pick(null) }) { Text(t("Выбрать скачанный файл")) }
    }
    if (!b.failed) {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            for ((side,title) in DeckLanguages.SIDES) {
                val counts = Catalogue.languages(b.decks,side,b.filter,names).toMap()
                MenuColumn(t(title),"filter:$side",counts.keys.toList(),side.of(b.filter),
                    { tag -> (if (tag == Catalogue.ANY) t("любой") else languageName(tag)) + " (${counts[tag]})" },Modifier.weight(1f)) { b.filter = side.put(b.filter,it) }
            }
        }
        val listed = Catalogue.listed(b.decks,b.filter,names)
        if (listed.isEmpty()) Text(t("Ничего не найдено"))
        for (deck in listed) key(deck.id) { DeckRow(s,deck,deck.source in b.origins,pick) }
    }
    Block("catalogueEnd") {
        Text(t("Знаете хорошую колоду или сделали свою? Расскажите нам."))
        TextButton(onClick={ s.openForm(CatalogueForm.Offer("","","")) }) { Text(t("Предложить колоду")) }
    }
}

// What fills a line of a deck, with an icon at its end.
@Composable
private fun DeckLine(@DrawableRes icon: Int, name: String, open: () -> Unit, content: @Composable () -> Unit) =
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { content() }
        IconButton(onClick=open,modifier=Modifier.size(48.dp)) { Icon(painterResource(icon),name,tint=LocalPalette.current.faint,modifier=Modifier.size(22.dp)) }
    }

@Composable
private fun DeckRow(s: ImportSession, deck: CatalogueDeck, added: Boolean, pick: (CatalogueDeck?) -> Unit) {
    val ctx = LocalContext.current
    val small = MaterialTheme.typography.bodySmall
    Panel(Modifier.testTag("deck:" + deck.id),margin=0.dp) {
        Column(Modifier.padding(horizontal=16.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            DeckLine(R.drawable.ic_open_in_new,t("Страница колоды"),{ openLink(ctx,deck.page) }) { Text(deck.title,style=MaterialTheme.typography.titleSmall) }
            Text(languageName(deck.learn) + " → " + languageName(deck.from),style=small)
            Text(I18n.of(deck.about))
            val about = listOfNotNull(Catalogue.KINDS[deck.kind]?.let(::t),deck.level,deck.cards?.let { t("Карточек: %d",it) },
                deck.size?.let { t("%s МБ","%.1f".format(I18n.locale,(it / 1048576.0).coerceAtLeast(0.1))) }).joinToString(" · ")
            if (about.isNotEmpty()) Text(about,style=small)
            Text(t("Автор: %s",deck.author) + " · " + t("Лицензия: %s",deck.licence ?: t("не указана")),style=small)
            if (added) Text(t("Эта колода уже есть в «Моих колодах»"),style=small)
            if (deck.file == null) {
                Text(t("Откройте страницу колоды, скачайте с неё файл и выберите его здесь."))
                TextButton(onClick={ openLink(ctx,deck.page) }) { Text(t("Открыть страницу колоды")) }
            }
            DeckLine(R.drawable.ic_flag,t("Сообщить о проблеме"),{ s.openForm(CatalogueForm.Flag(deck,null)) }) {
                if (deck.file != null) Button(onClick={ s.take(DeckInput.Link(deck.file,deck)) },modifier=Modifier.fillMaxWidth()) { Text(t("Скачать и добавить")) }
                else Button(onClick={ pick(deck) },modifier=Modifier.fillMaxWidth()) { Text(t("Выбрать скачанный файл")) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatalogueFormView(s: ImportSession, edit: FormEdit) {
    val ctx = LocalContext.current
    val toast = sentToast()
    var error by rememberSaveable { mutableStateOf("") }
    // The message, or null with the reason in `error`.
    val text: () -> String?
    val label: String
    val goes: String
    when (val form = edit.form) {
        is CatalogueForm.Flag -> {
            Text(t("Проблема с колодой"),style=MaterialTheme.typography.titleMedium)
            Text(form.deck.title)
            Text(t("Что не так?"))
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                for ((k,v) in Catalogue.PROBLEMS) SelectChip(t(v),edit.problem == k,modifier=Modifier.testTag("problem:$k")) { edit.problem = k }
            }
            label = t("Подробнее, если нужно")
            goes = t("название и ссылка колоды, версия приложения, устройство и настройки")
            text = {
                edit.problem?.let { Catalogue.flagText(form.deck,it,edit.comment.text.toString()) }.also { if (it == null) error = t("Выберите, что не так") }
            }
        }
        is CatalogueForm.Offer -> {
            val choices = remember(I18n.locale,s.families) {
                DeckLanguages.choices(s.families.flatMap { listOf(it.learned,it.translation) },I18n.locale)
            }
            Text(t("Предложить колоду"),style=MaterialTheme.typography.titleMedium)
            Text(t("Предложить можно колоду для любого языка, даже если его нет в приложении."))
            Text(t("Нужна ссылка на страницу или файл колоды в интернете. Перед тем как добавить её в каталог, мы проверим колоду и лицензию."))
            OutlinedTextField(edit.link,inputTransformation=remember { MessageLimit(Catalogue.LONGEST) },modifier=Modifier.fillMaxWidth().testTag("offerLink"),lineLimits=TextFieldLineLimits.SingleLine,
                label={ Text(t("Ссылка HTTPS")) })
            val pair = edit.pair
            LanguageRow(pair,choices,other=true) { side,tag ->
                error = ""
                edit.pair = side.put(edit.pair,tag)
            }
            for ((side,title) in DeckLanguages.SIDES) if (side.of(pair) == DeckLanguages.OTHER)
                OutlinedTextField(edit.names.getValue(side),inputTransformation=remember { MessageLimit(60) },modifier=Modifier.fillMaxWidth().testTag("otherLanguage:$side"),
                    lineLimits=TextFieldLineLimits.SingleLine,label={ Text(t("%s: какой язык?",t(title))) })
            label = t("Коротко о колоде")
            goes = t("ссылка и языки колоды, версия приложения, устройство и настройки")
            text = {
                val address = runCatching { s.coordinator.address(edit.link.text.trim().toString()).toASCIIString() }.getOrNull()
                fun named(side: DeckSide) = side.of(pair).let { if (it == DeckLanguages.OTHER) Catalogue.languageText(edit.names.getValue(side).text.toString()) else it }
                val missing = DeckLanguages.SIDES.filter { (side) -> named(side).isEmpty() }
                if (address == null) error = s.errorText("invalidURL")
                else if (missing.isNotEmpty()) error = t("Не указан язык: %s",missing.joinToString(", ") { (_,title) -> t(title) })
                if (address == null || missing.isNotEmpty()) null
                else Catalogue.offerText(address,named(DeckSide.LEARN),named(DeckSide.FROM),edit.comment.text.toString())
            }
        }
    }
    OutlinedTextField(edit.comment,inputTransformation=remember { MessageLimit(Catalogue.LONGEST) },label={ Text(label) },
        lineLimits=TextFieldLineLimits.MultiLine(3,8),modifier=Modifier.fillMaxWidth().testTag("comment"))
    EmailField(edit.email)
    Text(t("Вместе с сообщением уйдёт: %s.",goes),style=MaterialTheme.typography.bodySmall)
    if (error.isNotEmpty()) Text(error,color=MarkDontKnow)
    Button(onClick={
        error = ""
        val mail = edit.email.text.trim().toString()
        val message = text()
        if (message != null && mail.isNotEmpty() && !Telemetry.isEmail(mail)) error = t("Проверьте адрес почты")
        else if (message != null) {
            Telemetry.sendFeedback("app",message,null,mail,Env.of(ctx),null,toast)
            s.openForm(null)
        }
    }) { Text(t("Отправить")) }
}
