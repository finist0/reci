# Описание для App Store

Готовые тексты и ответы для страницы приложения в App Store Connect, четыре локализации,
тексты для версии 2.25. Ограничения Apple указаны в скобках, длина каждого текста проверена
скриптом (таблица после текстов). Как собирается и загружается сама сборка, написано в
[ios.md](ios.md).

Правила для всех текстов:

- другие мобильные платформы не упоминаем (Apple, 2.3.10), поэтому в текстах нет Android;
- из чужих названий есть только Anki и Викисловарь: чьи колоды импортируются и где ищутся
  переводы; в названии, подзаголовке и ключевых словах их нет (2.3.7);
- тексты обновляются с каждым выпуском, где появилось что-то новое для человека; описание
  меняется только вместе с новой версией, рекламный текст в любое время;
- не обещаем работу без интернета и не пишем, что приложение ничего не отправляет;
- описание каждой локализации начинается с языков: сербский и русский уже готовы, любой
  другой учат по своим спискам, колодам Anki и колодам из каталога. Рядом сказано, что есть
  только у сербского и русского;
- затем крупные функции, те же и в том же порядке, что в README; мелкие можно пропустить.

## Языки страницы

Каждая локализация обращается к своему читателю:

- **русский** (Russian, основной язык): ловушки сербского для тех, кто говорит по-русски;
- **сербский** (Croatian, латиница): ловушки русского для тех, кто говорит по-сербски;
- **английский** (English (U.K.) и English (U.S.)): разборы и заметки для говорящих
  по-английски.

Витрину человека определяет страна его Apple ID, а не язык телефона. Каждая витрина
показывает и ищет только свои языки (таблица Apple на 2026-12-02):

| Витрина | По умолчанию | Дополнительно |
|---|---|---|
| Россия | Russian | English (U.K.), Ukrainian |
| США | English (U.S.) | Russian и ещё 8 |
| Украина | English (U.K.) | Russian, Ukrainian |
| Сербия, Черногория, Босния и Герцеговина, Хорватия | English (U.K.) | Croatian |
| Германия, Австрия | German | English (U.K.) |
| Казахстан, Грузия, Армения, Прибалтика, Израиль, Турция и другие | English (U.K.) | свой язык или нет |

Отсюда:

- **Сербский** кладём в Croatian: сербского среди языков App Store Connect нет, а
  читатель хорватского сербскую латиницу поймёт.
- **English (U.K.)** читают 172 витрины из 175, в 135 это язык по умолчанию. Её страницу
  видят русскоговорящие в Сербии, Черногории, Казахстане и других странах, поэтому её
  ключевые слова русские (раздел English (U.K.)).
- **English (U.S.)** остаются США и Япония.
- **Основной язык** (Primary Language) Russian. Его видят только там, где нет ни одной
  нашей локализации, а с English (U.K.) таких витрин почти нет.

Название в каждой локализации должно быть своим: имя, которое уже занято (в том числе
другой локализацией), App Store Connect не сохраняет. Название и подзаголовок общие, без
языков: выучить можно любой. «Сербский» и «русский» стоят в ключевых словах и в описании.
На иконке везде «НЕРодная речь», название с ней сходится (2.3.8).

| Локализация | Название | Где читается |
|---|---|---|
| Russian | НЕРодная речь: изучение языков | Россия, США, Украина |
| Croatian | Nerodna reč: učenje jezika | Сербия, Черногория, Босния, Хорватия |
| English (U.K.) | Nerodnaya Rech: Languages | почти все витрины, кроме США и Японии |
| English (U.S.) | Nerodnaya Rech: Flashcards | США, Япония |

Ключевые слова:

- Apple считает их в байтах UTF-8: буква кириллицы или латиница с диакритикой
  (č, ć, š, ž, đ) занимает два байта.
- Слова через запятую без пробелов, каждое длиннее двух символов.
- Слова из названия и подзаголовка Apple ищет и так, в ключевых словах их не повторяем.
- Фразы Apple собирает внутри одной локализации (название + подзаголовок + ключевые
  слова), но не между локализациями.
- Из английских локализаций русские слова стоят в ключевых словах только English (U.K.).
  Сербские «srpski», «ruski» в английских локализациях и «руски» в Croatian — слова
  сербского, которые набирают их читатели.
- Название, подзаголовок и ключевые слова меняются только с новой версией, рекламный текст
  в любой момент.

## Русский (Russian)

### Название (до 30 символов)

```
НЕРодная речь: изучение языков
```

### Подзаголовок (до 30 символов)

```
Карточки на экране блокировки
```

### Рекламный текст (до 170 символов)

Его можно менять без новой версии и без проверки.

```
Карточки на экране блокировки: сербский, русский или любой язык из вашей колоды Anki. Десять секунд, и слово остаётся с вами. Поиск работает как словарь.
```

### Ключевые слова (до 100 байт, через запятую)

```
сербский,русский,словарь,слова,учить,фразы,srpski,идиомы
```

- Названий языков в названии и подзаголовке нет, поэтому «сербский» и «русский» стоят здесь
  первыми.
- «Разговорник» не пишем: разговорника по ситуациям в приложении нет, есть выражения и
  идиомы.

### Описание (до 4000 символов)

```
НЕРодная речь помогает учить языки по карточкам на экране блокировки. Для сербского и русского всё уже готово, а любой другой язык можно учить по своим спискам слов, колодам Anki и колодам из каталога.

Вы берёте телефон в руки десятки раз в день, и каждый раз на экране блокировки ждёт слово с переводом. Десять секунд, и слово остаётся с вами.

КАКИЕ ЯЗЫКИ МОЖНО УЧИТЬ

• Сербский и русский уже внутри: сербский с переводом на русский или английский, русский с переводом на сербский или английский.
• Любой другой язык, например английский, немецкий или испанский: возьмите колоду из каталога, загрузите свою колоду Anki или составьте список слов.
• Для любого языка работают карточки на экране блокировки, повторение, поиск, все способы ответа и упражнения. Слова читает голос телефона, если он есть для этого языка.
• Только для сербского и русского: ударения, таблицы форм, справочник по грамматике и разборы похожих слов.

ГЛАВНОЕ

• Карточка на экране блокировки: виджеты с кнопками «Знаю» и «Не знаю» или обои с карточкой. Приложение показывает шаги настройки для вашей версии iOS.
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
• Работает и на iPad.

ЧЕСТНО

• Без регистрации и смс.
• Анонимную статистику можно отключить в настройках.
• Открытый код: github.com/finist0/reci
```

## Srpski (Croatian)

### Naziv (do 30 znakova)

```
Nerodna reč: učenje jezika
```

### Podnaslov (do 30 znakova)

```
Kartice na zaključanom ekranu
```

### Promotivni tekst (do 170 znakova)

```
Kartice na zaključanom ekranu: ruski, srpski ili bilo koji jezik iz vašeg Anki špila. Deset sekundi, i reč ostaje s vama. Pretraga radi kao rečnik.
```

### Ključne reči (do 100 bajtova, odvojene zarezom)

```
ruski,srpski,rečnik,rječnik,reči,riječi,učiti,početnike,akcenat,ćirilica,руски,gramatika
```

- Названий языков в названии и подзаголовке нет, поэтому «ruski» и «srpski» стоят здесь
  первыми, «руски» ещё и кириллицей.
- Иекавские «rječnik» и «riječi» — для тех, кто ищет так в Хорватии, Боснии и
  Черногории.
- «Gramatika»: в 2.18 есть справочник по русской грамматике на сербском.

### Opis (do 4000 znakova)

```
Nerodna reč pomaže da učite jezike pomoću kartica na zaključanom ekranu. Za ruski i srpski sve je već spremno, a bilo koji drugi jezik možete da učite iz svojih spiskova reči, Anki špilova i špilova iz kataloga.

Telefon uzmete u ruke desetine puta dnevno, i svaki put na zaključanom ekranu čeka vas reč sa prevodom. Deset sekundi, i reč ostaje s vama. Na ruskom se aplikacija zove „НЕРодная речь“, što znači „nematernji govor“.

KOJE JEZIKE MOŽETE DA UČITE

• Ruski i srpski su već unutra: ruski sa prevodom na srpski ili engleski, srpski sa prevodom na ruski ili engleski.
• Bilo koji drugi jezik, na primer engleski, nemački ili španski: uzmite špil iz kataloga, učitajte svoj Anki špil ili sastavite spisak reči.
• Za svaki jezik rade kartice na zaključanom ekranu, ponavljanje, pretraga, svi načini odgovora i vežbe. Reči čita glas telefona, ako ga ima za taj jezik.
• Samo za ruski i srpski: akcenti, tabele oblika, priručnik gramatike i poređenja sličnih reči.

GLAVNE MOGUĆNOSTI

• Kartica na zaključanom ekranu: vidžeti sa dugmadima „Znam“ i „Ne znam“ ili pozadina sa karticom. Aplikacija pokazuje korake podešavanja za vašu verziju iOS-a.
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
• Radi i na iPad-u.

POŠTENO

• Bez registracije.
• Anonimna statistika može da se isključi u podešavanjima.
• Otvoren kod: github.com/finist0/reci
```

## English (U.S.)

### Name (up to 30 characters)

```
Nerodnaya Rech: Flashcards
```

### Subtitle (up to 30 characters)

```
Learn words on the lock screen
```

### Promotional text (up to 170 characters)

```
Flashcards on your lock screen: Serbian, Russian, or any language from your own Anki deck. Ten seconds, and a word stays with you. The search works as a dictionary.
```

### Keywords (up to 100 bytes, comma-separated)

```
serbian,russian,language,dictionary,vocabulary,cyrillic,beginners,phrases,widget,srpski,ruski
```

- Названий языков в названии и подзаголовке нет, поэтому «serbian» и «russian» стоят здесь
  первыми.
- Без «grammar»: на английском есть только справочник по сербской грамматике, а страница
  учит и русскому. Без «stress»: оно приводит запросы про стресс.

### Description (up to 4000 characters)

```
Nerodnaya Rech helps you learn languages with flashcards on your lock screen. Serbian and Russian are ready to learn, and any other language can be learned from your own word lists, Anki decks and decks from the catalog.

You pick up your phone dozens of times a day, and each time a word with its translation waits for you. Ten seconds, and the word stays with you. The name is Russian for "non-native speech".

LANGUAGES YOU CAN LEARN

• Serbian and Russian are built in: Serbian with English or Russian translations, Russian with English or Serbian translations.
• Any other language, such as Spanish, German or French: take a deck from the catalog, load your own Anki deck or make a word list.
• For any language: cards on the lock screen, repetition, search, all ways to answer and exercises. The phone's voice reads the words if it has one for the language.
• Only for Serbian and Russian: stress marks, tables of forms and comparisons of similar words. The grammar reference in English is for Serbian.

MAIN FEATURES

• A card on the lock screen: widgets with "Know" and "Don't know", or a wallpaper with the card. The app shows the setup steps for your iOS version.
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
• Works on iPad too.

HONEST

• No sign-up.
• Anonymous statistics can be turned off in the settings.
• Open source: github.com/finist0/reci
```

## English (U.K.)

Новая локализация с версии 2.7. Английский текст для показа, русские ключевые слова для
поиска: по ним приложение находят русскоговорящие в витринах, где русской локализации не
читают (Сербия, Черногория, Босния, Казахстан, Грузия, Армения, Израиль, Турция,
Прибалтика, Германия и другие).

### Name (up to 30 characters)

```
Nerodnaya Rech: Languages
```

### Subtitle (up to 30 characters)

```
Flashcards on your lock screen
```

### Promotional text (up to 170 characters)

Как у English (U.S.).

```
Flashcards on your lock screen: Serbian, Russian, or any language from your own Anki deck. Ten seconds, and a word stays with you. The search works as a dictionary.
```

### Keywords (up to 100 bytes, comma-separated)

```
serbian,russian,learn,сербский,русский,учить,словарь,srpski,ruski,jezik
```

- Русские слова — для русскоговорящих в 172 витринах, `srpski,ruski,jezik` — для сербов в
  Германии, Австрии и Швейцарии, где Croatian не читается.
- Это приём «чужой язык в дополнительной локализации»: Apple его не любит, отказов за него
  пока не видно. Если проверка спросит, ответ: приложение учит сербскому русскоговорящих,
  а в этих витринах русская локализация не читается.

### Description (up to 4000 characters)

Как у English (U.S.), но с британским написанием: favorites → favourites,
color → colour, catalog → catalogue.

## Длина текстов

Проверено скриптом, который берёт тексты прямо из этого файла: символы Unicode, а у
ключевых слов байты UTF-8. Он же проверяет правила ключевых слов и что описание каждой
локализации начинается с обоих языков. Описание English (U.K.) считается с британским
написанием.

| Текст | Предел | Russian | Croatian (сербский) | English (U.K.) | English (U.S.) |
|---|---|---|---|---|---|
| Название | 30 символов | 30 | 26 | 25 | 26 |
| Подзаголовок | 30 символов | 29 | 29 | 30 | 30 |
| Рекламный текст | 170 символов | 153 | 147 | 164 | 164 |
| Ключевые слова | 100 байт | 99 | 100 | 98 | 93 |
| Описание | 4000 символов | 3242 | 3396 | 3094 | 3085 |

## Что ещё понадобится в App Store Connect

| Поле | Что указать |
|---|---|
| Основная категория | Education (Образование) |
| Дополнительная категория | Reference (Справочники) |
| Цена | бесплатно |
| Privacy Policy URL | https://finist0.github.io/reci/web/privacy.html; для Croatian (сербский текст) https://finist0.github.io/reci/web/privacy-sr.html |
| Support URL | https://github.com/finist0/reci |
| Copyright | 2026 Konstantin Khorenko |
| Вход для проверки | не нужен: в приложении нет аккаунтов |

### Скриншоты

Apple просит снимки iPhone с Dynamic Island среднего размера (6,1 и 6,3 дюйма) и, раз
приложение работает на iPad, iPad 13 дюймов. Снимки iPhone среднего размера Apple показывает
на всех iPhone. Их снимает сценарий `ios.yml`, артефакты на странице запуска:

| Устройство | Артефакт | Размер снимка | Размер в App Store |
|---|---|---|---|
| iPhone 6,9 дюйма | `ios-screenshots-iphone-17-pro-max` | 1320×2868 | 1206×2622 |
| iPad 13 дюймов | `ios-screenshots-ipad-pro-13` | 2064×2752 | 2064×2752 |

Снимки iPhone перед загрузкой уменьшаем до 1206×2622: пропорции те же. Альфа-канал
убираем.

Порядок: `3-card`, `10-lock-widgets`, `10-lock-wallpaper`, `5-grammar`, `4-search`,
`6-settings`.

Тесты снимают свежую установку на телефоне с тремя языками, и приложение само выбирает
колоду и язык интерфейса по языку телефона. Снимки каждой страницы различаются приставкой:

| Страница | Приставка | Колода | Интерфейс |
|---|---|---|---|
| Russian | нет, `3-card.png` | сербский с русским переводом | русский |
| English (U.S.) | `en-`, `en-3-card.png` | сербский с английским переводом | английский |
| English (U.K.) | те же `en-` | сербский с английским переводом | английский |
| Croatian (сербский) | `sr-`, `sr-3-card.png` | русский с сербским переводом | сербский, кириллица |

Без своих снимков English (U.K.) показала бы русские снимки основного языка.

### English (U.K.) в версии 2.7

Название, подзаголовок и ключевые слова меняются только с новой версией, поэтому всё
вводится вместе с 2.7:

1. Добавить локализацию English (U.K.) с названием «Nerodnaya Rech: Learn Serbian».
2. В English (U.S.) поменять название на «Nerodnaya Rech: Learn Russian»: два одинаковых
   названия App Store Connect не сохранит.
3. Вставить в English (U.K.) рекламный текст и ключевые слова из её раздела, описание
   взять у English (U.S.) и поменять favorites → favourites,
   color → colour, catalog → catalogue.
4. Загрузить `en-` снимки iPhone и iPad.
5. Обновить тексты остальных локализаций и отправить всё вместе с версией.

Проверить до и после: на iPhone с Apple ID витрины Сербии поискать «сербский язык» и
«неродная речь». Не проверено, какую страницу эта витрина показывает телефону с русским
языком: английскую или русскую.

Как мерить: App Store Connect → App Analytics → Sources → App Store Search, до и после
версии. Через 4–6 недель заменить слова, которые не дали показов.

### Возрастной рейтинг

Все ответы None, рейтинг 4+:

- грубых слов, которые стоило бы отметить, в словаре нет;
- в приложении нет общения между людьми, покупок и доступа к интернету в браузере;
- раздел «Куда пойти учиться?» отведён под рекламу школ сербского языка.

Итоговый возраст Apple считает сама.

### Конфиденциальность приложения (App Privacy)

Что приложение отправляет, описано в политике конфиденциальности. В ответах Apple это так:

| Тип данных | Зачем | Связаны с человеком | Для слежки |
|---|---|---|---|
| Usage Data → Product Interaction (ежедневная статистика: сколько карточек, какие разделы и настройки) | Analytics | нет | нет |
| Identifiers → Device ID (случайный номер установки, который создаёт само приложение) | Analytics | нет | нет |
| Diagnostics → Crash Data (отчёт о падении, только если человек согласился) | App Functionality | нет | нет |
| Diagnostics → Other Diagnostic Data (устройство, экран и настройки в сообщениях) | App Functionality | нет | нет |
| User Content → Customer Support (текст сообщения разработчику) | App Functionality | да | нет |
| User Content → Photos or Videos (картинка в сообщении, только если человек сам её приложил) | App Functionality | да | нет |
| Contact Info → Email Address (только если человек сам указал её для ответа) | App Functionality | да | нет |

Tracking (слежка между приложениями и сайтами других компаний): нет.

### Шифрование

`ITSAppUsesNonExemptEncryption = NO` уже стоит в `Info.plist`: приложение пользуется только
HTTPS, поэтому App Store Connect не спрашивает про экспортные ограничения.

### Заметка для проверяющих (App Review Notes)

```
The app teaches Serbian and Russian words with flashcards: Serbian with Russian or English translations, and Russian with Serbian or English translations. No account or login is needed. The interface follows the device language (English, Serbian or Russian) and can be changed in Settings.

The main feature is on the lock screen: add the "Card" widget and the round "Know" and "Don't know" widgets to the Lock Screen. Settings -> "Lock screen and permissions" -> "Card on the lock screen" shows the steps for the iOS version of the device. Answering from a round widget shows the next word in the card widget. The same switch also offers a wallpaper made by the app's Card Wallpaper action for Shortcuts.

The app sends a daily anonymous usage count (cards shown, languages and sections chosen) that can be turned off in Settings, and messages the user writes to the developer. A message may carry a picture the user attaches, such as a screenshot: it is mailed only to the developer and is not stored on the server. Details: https://finist0.github.io/reci/web/privacy.html
```
