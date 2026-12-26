# Описание для Google Play

Готовые тексты для карточки приложения в Google Play Console на четырёх языках, для версии
2.25. Ограничения Google указаны в скобках, длина каждого текста проверена скриптом
(таблица после текстов).

Каждый язык обращается к своему читателю:

- **русский** (ru-RU): ловушки сербского для тех, кто говорит по-русски;
- **сербский** (sr): ловушки русского для тех, кто говорит по-сербски;
- **английский** (en-US): разборы и заметки, написанные для говорящих по-английски.

Как Play ищет:

- Поля для ключевых слов нет. Ищут по названию, краткому и полному описанию на языке
  страницы, но название общее, без языков: выучить можно любой.
  «Сербский» и «русский» стоят только в описаниях.
- Нужные запросы вписаны в описания обычными фразами, каждый один-два раза, главные в
  первом абзаце. Списки слов, повторы, «#1», «best» и эмодзи правила Google запрещают.
- Краткое описание в полном не повторяем.
- Пока приложение в закрытом тестировании, в поиске Play его нет: правки проявятся
  после выхода в production.

Правила для всех текстов:

- полное описание каждого языка начинается с языков: сербский и русский уже готовы, любой
  другой учат по своим спискам, колодам Anki и колодам из каталога. Рядом сказано, что есть
  только у сербского и русского;
- затем крупные функции, те же и в том же порядке, что в README; мелкие можно пропустить;
- на Android нет виджета, есть карточка на экране блокировки: слово «виджет» не пишем;
- не обещаем работу без интернета и не пишем, что приложение ничего не отправляет;
- из чужих названий есть только Anki и Викисловарь: чьи колоды импортируются и где ищутся
  переводы; в названии приложения их нет;
- тексты обновляются с каждым выпуском, где появилось что-то новое для человека.

Сербский и английский добавляются в Play Console → Store presence → Main store listing →
Manage translations → Add your own translations.

### Язык по умолчанию

Кто читает на языке, для которого перевода нет, видит язык по умолчанию (Google может
показать к нему машинный перевод).

- **Что стоит сейчас:** по плану выкладки приложение создавали с языком по умолчанию
  «Русский – ru-RU». Что стоит в консоли сейчас, не проверено.
- **Совет: английский (en-US).** Языки без своей страницы — хорватский, боснийский,
  немецкий, казахский и другие. Читатель такой страницы скорее поймёт английский, чем
  русский, а английское название «Nerodnaya Rech: Languages» записано латиницей.
  Русскоговорящий с телефоном на русском всё равно увидит ru-RU.
- Поменять, если консоль позволяет: Main store listing → Manage translations → Change
  default language.

## Русский (ru-RU)

### Название (до 30 символов)

```
НЕРодная речь: изучение языков
```

### Краткое описание (до 80 символов)

```
Карточки на экране блокировки: сербский, русский и ваши колоды Anki. Словарь
```

### Полное описание (до 4000 символов)

```
НЕРодная речь помогает учить языки по карточкам на экране блокировки. Для сербского и русского всё уже готово, а любой другой язык можно учить по своим спискам слов, колодам Anki и колодам из каталога.

Вы берёте телефон в руки десятки раз в день, и каждый раз на экране блокировки ждёт слово с переводом. Десять секунд, и слово остаётся с вами.

КАКИЕ ЯЗЫКИ МОЖНО УЧИТЬ

• Сербский и русский уже внутри: сербский с переводом на русский или английский, русский с переводом на сербский или английский.
• Любой другой язык, например английский, немецкий или испанский: возьмите колоду из каталога, загрузите свою колоду Anki или составьте список слов.
• Для любого языка работают карточки на экране блокировки, повторение, поиск, все способы ответа и упражнения. Слова читает голос телефона, если он есть для этого языка.
• Только для сербского и русского: ударения, таблицы форм, справочник по грамматике и разборы похожих слов.

ГЛАВНОЕ

• Карточка на экране блокировки: появляется, когда вы включаете экран.
• Каталог готовых колод Anki для разных языков.
• Импорт своей колоды: файл Anki (.apkg), таблица CSV, TSV, TXT или ссылка на файл. Аудио и картинки не импортируются.
• Свои списки слов: недостающий перевод на русский или английский приложение ищет в Викисловаре.
• Слова своих колод и списков можно исправлять, убирать и добавлять.
• Упражнения к уроку: столбик, выбор перевода и написания, змейка из букв, пропуск в примере.
• Четыре способа ответить: кнопками, буквами на экране, змейкой из букв или с клавиатуры. Можно несколько по очереди.
• Поиск как в словаре: по слову и по переводу, во встроенных и в своих колодах.
• Большой словарь: больше 12 000 сербских и около 9 000 русских слов, выражения, идиомы и примеры с переводом.
• Грамматика: склонение, спряжение и справочник с таблицами.
• Разборы похожих слов и заметки о языке и обычаях.
• «Мой прогресс»: выученное по дням, дни подряд, проверки впереди, трудные слова.
• Резервная копия одним файлом: колоды, избранное и прогресс.

ПОЧЕМУ ЭТО РАБОТАЕТ

• Не нужно выкраивать время: карточка уже на экране блокировки.
• Во встроенных колодах сначала самые частые слова живой речи.
• Новое слово нужно вспомнить по переводу, а не просто прочитать.
• Интервальное повторение: выученное слово возвращается на проверку сначала через неделю, потом всё реже, а то, которое вы забываете, приходит чаще.

ЛОВУШКИ ДЛЯ ТЕХ, КТО ГОВОРИТ ПО-РУССКИ

Сербский похож на русский, и сходство подводит. Сербские карточки с переводом на русский отмечают такие места.

• Ложные друзья: «празан» значит «пустой», а не «праздный».
• Похожие слова: русскому «договору» соответствует «уговор», а «договор» значит устную договорённость.
• Род не совпадает: «проблем» мужского рода, хотя «проблема» женского.

УДОБНО

• Интерфейс на русском, сербском или английском.
• Сербский кириллицей или латиницей.
• Уровни, темы и избранное: учите то, что нужно сейчас.
• Светлые, тёмные и зимние темы.
• Исправления встроенных карточек приходят сами, без обновления приложения.
• Во время звонка карточка не появляется, при выключенном экране батарея не тратится.

ЧЕСТНО

• Без регистрации и смс.
• Анонимную статистику можно отключить в настройках.
• Открытый код: github.com/finist0/reci
```

## Српски (sr)

### Назив (до 30 знакова)

```
НЕРодна реч: учење језика
```

### Кратак опис (до 80 знакова)

```
Картице на закључаном екрану: руски, српски и ваши Anki шпилови. Речник
```

### Пун опис (до 4000 знакова)

```
НЕРодна реч помаже да учите језике помоћу картица на закључаном екрану. За руски и српски све је већ спремно, а било који други језик можете да учите из својих спискова речи, Anki шпилова и шпилова из каталога.

Телефон узмете у руке десетине пута дневно, и сваки пут на закључаном екрану чека вас реч са преводом. Десет секунди, и реч остаје с вама. На руском се апликација зове „НЕРодная речь“, што значи „нематерњи говор“.

КОЈЕ ЈЕЗИКЕ МОЖЕТЕ ДА УЧИТЕ

• Руски и српски су већ унутра: руски са преводом на српски или енглески, српски са преводом на руски или енглески.
• Било који други језик, на пример енглески, немачки или шпански: узмите шпил из каталога, учитајте свој Anki шпил или саставите списак речи.
• За сваки језик раде картице на закључаном екрану, понављање, претрага, сви начини одговора и вежбе. Речи чита глас телефона, ако га има за тај језик.
• Само за руски и српски: акценти, табеле облика, приручник граматике и поређења сличних речи.

ГЛАВНЕ МОГУЋНОСТИ

• Картица на закључаном екрану: појављује се кад упалите екран.
• Каталог готових Anki шпилова за разне језике.
• Увоз вашег шпила: Anki датотека (.apkg), табела CSV, TSV, TXT или линк до датотеке. Звук и слике се не увозе.
• Ваши спискови речи: превод на руски или енглески који недостаје апликација тражи у Викиречнику.
• Речи својих шпилова и спискова можете да исправљате, уклањате и додајете.
• Вежбе за час: колона, избор превода и писања, змијица од слова, празно место у примеру.
• Четири начина да одговорите: дугмадима, словима на екрану, змијицом од слова или с тастатуре. Може и више њих редом.
• Претрага као у речнику: по речи и по преводу, у уграђеним и у вашим шпиловима.
• Велики речник: око 9.000 руских и више од 12.000 српских речи, изрази, идиоми и примери са преводом.
• Граматика: деклинација, конјугација и приручник са табелама.
• Поређења сличних речи, „идти или ехать?“, и белешке о језику и обичајима.
• „Мој напредак“: научено по данима, дани заредом, колико провера предстоји, најтеже речи.
• Резервна копија у једној датотеци: шпилови, омиљено и напредак.

ЗАШТО ТО ФУНКЦИОНИШЕ

• Не морате да одвајате време: картица је већ на закључаном екрану.
• У уграђеним шпиловима прво долазе најчешће речи живог говора.
• Нове речи треба да се сетите по преводу, а не само да је прочитате.
• Понављање у размацима: научена реч се враћа на проверу прво после недељу дана, затим све ређе, а реч коју заборављате враћа се чешће.

ЗАМКЕ ЗА ОНЕ КОЈИ ГОВОРЕ СРПСКИ

Руски личи на српски, и та сличност често вара. Руске картице са преводом на српски означавају таква места.

• Лажни пријатељи: руски „живот“ је стомак, а српском животу одговара „жизнь“.
• Руски „вредный“ значи „штетан“, а не „вредан“.
• Сличне речи: српски „сто“ је руски „стол“, српска „столица“ је „стул“, а руска „столица“ је престоница.
• У руском нема „је“ у садашњем времену: „Он врач.“ значи „Он је лекар.“

ПРАКТИЧНО

• Интерфејс на српском, руском или енглеском.
• Interfejs i latinicom: ruski jezik, ruske reči i rusko-srpski rečnik.
• Српски текст ћирилицом или латиницом.
• Нивои, теме и омиљено: учите оно што вам сада треба.
• Светле, тамне и зимске теме.
• Исправке уграђених картица стижу саме, без ажурирања апликације.
• Током позива картица се не појављује, а док је екран угашен, батерија се не троши.

ПОШТЕНО

• Без регистрације.
• Анонимна статистика може да се искључи у подешавањима.
• Отворен код: github.com/finist0/reci
```

## English (en-US)

### Title (up to 30 characters)

```
Nerodnaya Rech: Languages
```

### Short description (up to 80 characters)

```
Flashcards on your lock screen: Serbian, Russian or your Anki deck. Dictionary
```

### Full description (up to 4000 characters)

```
Nerodnaya Rech helps you learn languages with flashcards on your lock screen. Serbian and Russian are ready to learn, and any other language can be learned from your own word lists, Anki decks and decks from the catalog.

You pick up your phone dozens of times a day, and each time a word with its translation waits for you. Ten seconds, and the word stays with you. The name is Russian for "non-native speech".

LANGUAGES YOU CAN LEARN

• Serbian and Russian are built in: Serbian with English or Russian translations, Russian with English or Serbian translations.
• Any other language, such as Spanish, German or French: take a deck from the catalog, load your own Anki deck or make a word list.
• For any language: cards on the lock screen, repetition, search, all ways to answer and exercises. The phone's voice reads the words if it has one for the language.
• Only for Serbian and Russian: stress marks, tables of forms and comparisons of similar words. The grammar reference in English is for Serbian.

MAIN FEATURES

• A card on the lock screen: it appears when you turn the screen on.
• A catalog of ready-made Anki decks for different languages.
• Import of your own deck: an Anki file (.apkg), a CSV, TSV or TXT table, or a link to a file. Audio and pictures are not imported.
• Your own word lists: the app looks up a missing English or Russian translation in Wiktionary.
• Correct, remove and add the words of your decks and lists.
• Exercises for a lesson: a column, choosing the translation and the spelling, a letter snake, a gap in an example.
• Four ways to answer: buttons, letters on the screen, a letter snake or the keyboard. Several can take turns.
• Search as in a dictionary: by word and by translation, in the built-in decks and in your own.
• A large dictionary: over 12,000 Serbian and about 9,000 Russian words, phrases, idioms and examples with translations.
• Grammar: declension and conjugation tables, and a reference with tables.
• Comparisons of similar words, such as уговор or договор, идти or ехать, and notes on the language and customs.
• "My progress": words learned by day, days in a row, checks to come, the hardest words.
• A backup in one file: decks, favorites and progress.

WHY IT WORKS

• No time to set aside: the card is already on your lock screen.
• In the built-in decks, the most common words of everyday speech come first.
• Recall, not reread: you recall each new word from its translation.
• Spaced repetition: a learned word comes back for a check after a week, then less and less often, and a word you keep forgetting comes back sooner.

HANDY

• Interface in English, Serbian or Russian.
• Serbian in Cyrillic or Latin script.
• Levels, topics and favorites: learn what you need now.
• Light, dark and winter color themes.
• Corrections of the built-in cards arrive by themselves, without an app update.
• No card during a call, and no battery use while the screen is off.

HONEST

• No sign-up.
• Anonymous statistics can be turned off in the settings.
• Open source: github.com/finist0/reci
```

## Hrvatski (hr)

Сербские тексты латиницей (екавица), снимки сербские (`sr-`).

### Naziv (do 30 znakova)

```
Nerodna reč: učenje jezika
```

### Kratak opis (do 80 znakova)

```
Kartice na zaključanom ekranu: ruski, srpski i vaši Anki špilovi. Rečnik
```

### Pun opis (do 4000 znakova)

```
Nerodna reč pomaže da učite jezike pomoću kartica na zaključanom ekranu. Za ruski i srpski sve je već spremno, a bilo koji drugi jezik možete da učite iz svojih spiskova reči, Anki špilova i špilova iz kataloga.

Telefon uzmete u ruke desetine puta dnevno, i svaki put na zaključanom ekranu čeka vas reč sa prevodom. Deset sekundi, i reč ostaje s vama. Na ruskom se aplikacija zove „НЕРодная речь“, što znači „nematernji govor“.

KOJE JEZIKE MOŽETE DA UČITE

• Ruski i srpski su već unutra: ruski sa prevodom na srpski ili engleski, srpski sa prevodom na ruski ili engleski.
• Bilo koji drugi jezik, na primer engleski, nemački ili španski: uzmite špil iz kataloga, učitajte svoj Anki špil ili sastavite spisak reči.
• Za svaki jezik rade kartice na zaključanom ekranu, ponavljanje, pretraga, svi načini odgovora i vežbe. Reči čita glas telefona, ako ga ima za taj jezik.
• Samo za ruski i srpski: akcenti, tabele oblika, priručnik gramatike i poređenja sličnih reči.

GLAVNE MOGUĆNOSTI

• Kartica na zaključanom ekranu: pojavljuje se kad upalite ekran.
• Katalog gotovih Anki špilova za razne jezike.
• Uvoz vašeg špila: Anki datoteka (.apkg), tabela CSV, TSV, TXT ili link do datoteke. Zvuk i slike se ne uvoze.
• Vaši spiskovi reči: prevod na ruski ili engleski koji nedostaje aplikacija traži u Vikirečniku.
• Reči svojih špilova i spiskova možete da ispravljate, uklanjate i dodajete.
• Vežbe za čas: kolona, izbor prevoda i pisanja, zmijica od slova, prazno mesto u primeru.
• Četiri načina da odgovorite: dugmadima, slovima na ekranu, zmijicom od slova ili s tastature. Može i više njih redom.
• Pretraga kao u rečniku: po reči i po prevodu, u ugrađenim i u vašim špilovima.
• Veliki rečnik: oko 9.000 ruskih i više od 12.000 srpskih reči, izrazi, idiomi i primeri sa prevodom.
• Gramatika: deklinacija, konjugacija i priručnik sa tabelama.
• Poređenja sličnih reči, „идти или ехать?“, i beleške o jeziku i običajima.
• „Moj napredak“: naučeno po danima, dani zaredom, koliko provera predstoji, najteže reči.
• Rezervna kopija u jednoj datoteci: špilovi, omiljeno i napredak.

ZAŠTO TO FUNKCIONIŠE

• Ne morate da odvajate vreme: kartica je već na zaključanom ekranu.
• U ugrađenim špilovima prvo dolaze najčešće reči živog govora.
• Nove reči treba da se setite po prevodu, a ne samo da je pročitate.
• Ponavljanje u razmacima: naučena reč se vraća na proveru prvo posle nedelju dana, zatim sve ređe, a reč koju zaboravljate vraća se češće.

ZAMKE ZA ONE KOJI GOVORE SRPSKI

Ruski liči na srpski, i ta sličnost često vara. Ruske kartice sa prevodom na srpski označavaju takva mesta.

• Lažni prijatelji: ruski „живот“ je stomak, a srpskom životu odgovara „жизнь“.
• Ruski „вредный“ znači „štetan“, a ne „vredan“.
• Slične reči: srpski „sto“ je ruski „стол“, srpska „stolica“ je „стул“, a ruska „столица“ je prestonica.
• U ruskom nema „je“ u sadašnjem vremenu: „Он врач.“ znači „On je lekar.“

PRAKTIČNO

• Interfejs na srpskom, ruskom ili engleskom.
• Srpski tekst ćirilicom ili latinicom.
• Nivoi, teme i omiljeno: učite ono što vam sada treba.
• Svetle, tamne i zimske teme.
• Ispravke ugrađenih kartica stižu same, bez ažuriranja aplikacije.
• Tokom poziva kartica se ne pojavljuje, a dok je ekran ugašen, baterija se ne troši.

POŠTENO

• Bez registracije.
• Anonimna statistika može da se isključi u podešavanjima.
• Otvoren kod: github.com/finist0/reci
```

## Длина текстов

Проверено скриптом, который берёт тексты прямо из этого файла: символы Unicode, как их
считает Play Console.

| Текст | Предел | ru-RU | sr | en-US | hr |
|---|---|---|---|---|---|
| Название | 30 | 30 | 25 | 25 | 26 |
| Краткое описание | 80 | 76 | 71 | 78 | 72 |
| Полное описание | 4000 | 3225 | 3412 | 3053 | 3367 |

## Что ещё понадобится в Play Console

- **Категория:** «Образование».
- **Скриншоты:** `screenshots/*.png`, 1080×2160. Google Play не принимает снимки, у
  которых длинная сторона больше двух коротких, поэтому они сняты на экране 1:2. Снять
  заново — см. «Снимки экранов» в [development.md](development.md). У каждой страницы
  свои снимки:

  | Страница | Файлы | Колода | Интерфейс |
  |---|---|---|---|
  | ru-RU | `1-card.png` … | сербский с русским переводом | русский |
  | en-US | `en-1-card.png` … | сербский с английским переводом | английский |
  | sr | `sr-1-card.png` … | русский с сербским переводом | сербский |
- **Графический баннер** 1024×500, свой на каждой странице: `art/feature-graphic-ru.png`,
  `-sr.png` и `-en.png`. Они рисуются из `art/feature-graphic.html` командой
  `node art/feature-graphic.mjs`, нужен Google Chrome. Тексты баннеров записаны в самой
  странице.
- **Значок** 512×512: `web/icon-512.png` подходит.
- **Политика конфиденциальности:** https://finist0.github.io/reci/web/privacy.html
- **Раздел «Безопасность данных»:** ответы должны совпадать с политикой
  конфиденциальности и с тем, что приложение отправляет на самом деле:

  | Данные | Что это | Зачем |
  |---|---|---|
  | Действия в приложении | число карточек и ответов, открытые экраны, разделы и настройки | аналитика |
  | Идентификаторы устройства или другие | случайный номер установки | аналитика |
  | Сведения о приложении и его работе | версии приложения и Android | аналитика |
  | Сведения о приложении и его работе → Журналы сбоев | отчёт о падении, только если человек нажал «Отправить» | аналитика (поиск ошибок) |
  | Сведения о приложении и его работе → Другие диагностические данные | модель, экран, шрифт, тема, язык, настройки и разрешения в сообщении или отчёте | связь с разработчиком, аналитика |
  | Адрес электронной почты | только если человек сам оставил его в сообщении | связь с разработчиком |
  | Другой контент, созданный пользователем | текст сообщения разработчику | связь с разработчиком |
  | Фото и видео → Фотографии | картинка в сообщении, только если человек сам её приложил | связь с разработчиком |

  - Третьим лицам не передаются.
  - Шифруются при передаче: HTTPS.
  - Удалить можно по просьбе: так написано в политике.
  - Статистику можно отключить в настройках, сообщения уходят только по нажатию.
- **Разрешения, которые проверяет Google:** тексты ниже, в разделе «Объяснения для
  проверки».

## Объяснения для проверки

Тексты на английском: их читают проверяющие Google. Описание службы в манифесте тоже
английское.

### Служба переднего плана `specialUse`

Где: Play Console → App content → Foreground service permissions. Для каждой службы
Google просит описание, последствия её остановки, сценарий использования и ссылку на видео.

**Use case:** «Other», вписать вручную:

```
Vocabulary card on the lock screen when the screen turns on
```

**Description:**

```
The app shows a vocabulary card on the lock screen each time the user turns the screen on. The user turns this on in the app settings ("Card when the screen turns on"). A foreground service keeps a receiver for the SCREEN_OFF broadcast, which Android delivers only to receivers registered at run time by a running app. When the screen goes off, the service starts the card activity, so the card is already in place when the user turns the screen back on. The ongoing notification of the service can also show words the user marked for review. Turning the setting off stops the service.
```

**User impact if the task is deferred or interrupted:**

```
If the service is stopped, the card no longer appears when the user turns the screen on, and the feature the user turned on silently stops working. The work cannot be deferred: the card has to be started at the moment the screen goes off, and no scheduled or deferrable API (WorkManager, JobScheduler, alarms) runs at that moment.
```

**Видео:** запись экрана телефона, по шагам:

1. Открыть приложение → Настройки → «Экран блокировки и разрешения» → «Карточка при включении экрана».
2. Выдать «Поверх других окон».
3. Выключить экран и включить снова: на экране блокировки карточка со словом.
4. Ответить на карточку, нажать «Готово»: карточка закрывается.
5. Опустить шторку: видно уведомление службы.
6. Выключить настройку: после выключения и включения экрана карточки больше нет.

Видео выложить на YouTube с доступом по ссылке.

### «Поверх других окон» (`SYSTEM_ALERT_WINDOW`)

Отдельной формы для этого разрешения в документации Google нет. Если проверка спросит:

```
The app needs "Display over other apps" for one feature only: to show its vocabulary card on the lock screen when the screen turns on. Android allows an app to start an activity from a background service only when it holds this permission. The permission is never requested at install time: the user grants it in the system settings after turning the lock screen card on, and the app explains beforehand why it is needed. Without it, everything else in the app keeps working.
```

### «Звонки» (`READ_PHONE_STATE`)

Разрешение необязательное, его выдают в настройках приложения. Отдельной формы для него
нет. Если проверка спросит:

```
The phone permission is optional. The app uses it only to ask Android whether a call is going on (TelecomManager.isInCall), so that the lock screen card does not appear over a call. Without it the app falls back to the audio mode, and some messengers leave the ringing mode set after their calls end, which stops the cards. A talk in a messenger that does not report to Telecom is still told by the communication mode. The app does not make calls and does not read phone numbers.
```

### Исключение из оптимизации батареи

Приложение не запрашивает `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`: Google Play разрешает его
только приложениям, у которых без него не работает основная функция. Строка «Без
ограничений батареи» открывает страницу приложения в настройках Android, а подсказка под
ней ведёт дальше. Объяснять здесь ничего не нужно.
