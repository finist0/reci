# Описание для App Store

Готовые тексты и ответы для страницы приложения в App Store Connect, четыре локализации,
тексты для версии 2.18. Ограничения Apple указаны в скобках, длина каждого текста проверена
скриптом (таблица после текстов). Как собирается и загружается сама сборка, написано в
[ios.md](ios.md).

Правила для всех текстов:

- другие мобильные платформы не упоминаем (Apple, 2.3.10), поэтому в текстах нет Android;
- из чужих названий есть только Anki и Викисловарь: чьи колоды импортируются и где ищутся
  переводы; в названии, подзаголовке и ключевых словах их нет (2.3.7);
- тексты обновляются с каждым выпуском, где появилось что-то новое для человека; описание
  меняется только вместе с новой версией, рекламный текст в любое время;
- не обещаем работу без интернета и не пишем, что приложение ничего не отправляет;
- описание каждой локализации начинается с того, что приложение в первую очередь для
  сербского и русского, но учить можно любой язык, если загрузить свои карточки Anki.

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
НЕРодная речь помогает учить языки по карточкам на экране блокировки. В первую очередь приложение рассчитано на сербский и русский: для них есть готовые карточки. Но учить можно любой язык, если загрузить свои карточки Anki.

Переводы есть на сербский, русский и английский. Поиск по слову и по переводу работает как словарь.

Вы берёте телефон в руки десятки раз в день. Приложение превращает каждый такой момент в маленький урок: виджет на экране блокировки показывает слово с переводом, а круглые виджеты «Знаю» и «Не знаю» отвечают прямо оттуда. Десять секунд, и слово остаётся с вами.

ПОЧЕМУ ЭТО РАБОТАЕТ

• Не нужно выкраивать время. Карточка уже на экране блокировки, учёба встраивается в ваш обычный день.
• Сначала самое нужное. Слова идут в том порядке, в каком они чаще всего звучат в живой речи.
• Вспоминать, а не перечитывать. После знакомства слово нужно вспомнить по переводу. Выученное возвращается на проверку сначала через неделю, потом всё реже, до раза в год; слово, которое забывается, приходит чаще.
• Забыли — повторим сразу. Слово с ответом «Не знаю» вернётся через пять карточек, пока оно ещё свежее.

ЛОВУШКИ ДЛЯ ТЕХ, КТО ГОВОРИТ ПО-РУССКИ

Сербский похож на русский, и сходство подводит. Сербские карточки с переводом на русский отмечают такие места.

• Ложные друзья: «празан» значит «пустой», а не «праздный».
• Похожие слова: русскому «договору» соответствует «уговор», а «договор» значит устную договорённость.
• Род не совпадает: «проблем» мужского рода, хотя «проблема» женского.

СЕРБСКИЙ

• 16 600 карточек: 12 900 слов, 2 600 выражений и идиом, 380 разборов похожих слов, 690 заметок о языке.
• Больше 30 000 примеров с переводом, синонимы, антонимы, связанные слова.
• Справочник по грамматике: 27 тем с таблицами склонений и спряжений.

РУССКИЙ

• Почти 9 000 слов с ударениями, формами и примерами.
• 510 разборов похожих слов и заметок о языке и обычаях.
• Больше 19 000 примеров с переводом.

В ОБОИХ ЯЗЫКАХ

• Ударения и таблицы форм: склонение и спряжение.
• Уровни от A1 до C1 и 30 тем: еда, транспорт, работа, семья и другие.

ЧЕТЫРЕ ПАРЫ ЯЗЫКОВ

• Сербский с переводом на русский или английский.
• Русский с переводом на сербский или английский.
• Выученное слово остаётся выученным и с другим переводом.
• Интерфейс на русском, сербском или английском.

СВОИ КОЛОДЫ НА ЛЮБОМ ЯЗЫКЕ

• Импорт колод Anki (.apkg) и таблиц CSV, TSV, TXT: английский, немецкий и любой другой язык.
• Свои карточки повторяются так же, как встроенные, и находятся в поиске.
• Слова читает голос телефона, если он есть для этого языка.
• Свой список слов: недостающие переводы ищутся в Викисловаре, учить можно столбиком и упражнениями.
• Слова можно исправлять, убирать и добавлять.
• Каталог готовых колод Anki.
• Аудио и картинки из колод не импортируются.

ЭКРАН БЛОКИРОВКИ

• Виджеты: широкий с карточкой и круглые «Знаю» и «Не знаю». Ответ сразу показывает следующее слово.
• Или обои: действие для «Быстрых команд» рисует текущую карточку картинкой, автоматизация ставит её на экран блокировки.
• Приложение показывает шаги настройки для вашей версии iOS и подсказывает, работают ли обои.

УДОБНО

• Сербский кириллицей или латиницей, подпись другим алфавитом.
• Произношение голосом телефона.
• Ответ: кнопками, буквами на экране, змейкой из букв или с клавиатуры.
• Долгое нажатие на «Знаю» сразу отмечает знакомое слово выученным.
• Ошиблись — кнопка «назад» вернёт карточку, и ответ можно поменять.
• Режимы «только перевод» и «только слово».
• Поиск по слову и по переводу, сербские слова находятся и по иекавскому написанию.
• «Мой прогресс»: выученное по дням, дни подряд, проверки впереди, трудные слова.
• Избранное.
• Восемь цветовых тем, светлые и тёмные.
• Исправления карточек приходят сами, без обновления приложения.
• Работает и на iPad.
• Прогресс можно сохранить в файл и перенести на другой телефон или компьютер.

ЧЕСТНО

• Без регистрации и смс.
• Анонимную статистику можно отключить в настройках.
• Открытый исходный код: github.com/finist0/reci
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
Nerodna reč pomaže da učite jezike pomoću kartica na zaključanom ekranu. Aplikacija je pre svega namenjena ruskom i srpskom: za njih ima gotove kartice. Ali možete da učite bilo koji jezik ako učitate svoje Anki kartice.

Prevodi su na srpski, ruski i engleski. Pretraga po reči i po prevodu radi kao rečnik. Na ruskom se aplikacija zove „НЕРодная речь“, što znači „nematernji govor“.

Telefon uzmete u ruke desetine puta dnevno. Aplikacija svaki taj trenutak pretvara u kratak čas: vidžet na zaključanom ekranu pokazuje reč sa prevodom, a okrugli vidžeti „Znam“ i „Ne znam“ odgovaraju pravo odatle. Deset sekundi, i reč ostaje s vama.

ZAŠTO TO FUNKCIONIŠE

• Ne morate da odvajate vreme. Kartica je već na zaključanom ekranu, učenje se uklapa u vaš običan dan.
• Prvo ono najpotrebnije. Reči idu redom kojim se najčešće čuju u živom govoru.
• Prisećanje, a ne ponovno čitanje. Novu reč treba da se setite po prevodu. Naučene reči se vraćaju na proveru prvo posle nedelju dana, zatim sve ređe, do jednom godišnje; reč koju zaboravljate vraća se češće.
• Zaboravili ste? Reč na koju odgovorite „Ne znam“ vraća se posle pet kartica, dok je još sveža.

ZAMKE ZA ONE KOJI GOVORE SRPSKI

Ruski liči na srpski, i ta sličnost često vara. Ruske kartice sa prevodom na srpski označavaju takva mesta.

• Lažni prijatelji: ruski „живот“ je stomak, a srpskom životu odgovara „жизнь“.
• Ruski „вредный“ znači „štetan“, a ne „vredan“.
• Slične reči: srpski „sto“ je ruski „стол“, srpska „stolica“ je „стул“, a ruska „столица“ je prestonica.
• U ruskom nema „je“ u sadašnjem vremenu: „Он врач.“ znači „On je lekar.“

RUSKI

• Skoro 9.000 reči sa akcentima, oblicima i primerima.
• 510 poređenja sličnih reči i beleški o jeziku i običajima: „идти ili ехать?“
• Više od 19.000 primera sa prevodom.
• Priručnik ruske gramatike na srpskom: 25 tema sa tabelama.

SRPSKI

• 16.600 kartica: 12.900 reči, 2.600 izraza i idioma.
• Priručnik srpske gramatike na ruskom i engleskom.

U OBA JEZIKA

• Sinonimi, antonimi i srodne reči, sve sa akcentima.
• Tabele oblika: deklinacija i konjugacija.
• Nivoi od A1 do C1 i 30 tema: hrana, prevoz, posao, porodica i druge.

ČETIRI JEZIČKA PARA

• Ruski sa prevodom na srpski ili engleski.
• Srpski sa prevodom na ruski ili engleski.
• Naučena reč ostaje naučena i sa drugim prevodom.
• Interfejs na srpskom, ruskom ili engleskom.

VAŠI ŠPILOVI, ZA BILO KOJI JEZIK

• Uvoz Anki špilova (.apkg) i tabela CSV, TSV, TXT: engleski, nemački, španski ili bilo koji drugi jezik.
• Vaše kartice se ponavljaju isto kao ugrađene, i pretraga ih nalazi.
• Reči čita glas telefona, ako ga ima za taj jezik.
• Vaš spisak reči: prevode koji nedostaju aplikacija traži u Vikirečniku, a uči se u koloni i kroz vežbe.
• Reči možete da ispravljate, uklanjate i dodajete.
• Katalog gotovih Anki špilova za razne jezike.
• Zvuk i slike iz špilova se ne uvoze.

ZAKLJUČANI EKRAN

• Vidžeti: široki sa karticom i okrugli „Znam“ i „Ne znam“. Odgovor odmah pokazuje sledeću reč.
• Ili pozadina: radnja za aplikaciju Shortcuts crta trenutnu karticu kao sliku, a automatizacija je stavlja na zaključani ekran.
• Aplikacija pokazuje korake podešavanja za vašu verziju iOS-a i govori da li pozadina radi.

PRAKTIČNO

• Srpski tekst ćirilicom ili latinicom.
• Izgovor glasom telefona.
• Odgovor: dugmadima, slovima na ekranu, zmijicom od slova ili s tastature.
• Dug pritisak na „Znam“ odmah označava poznatu reč kao naučenu.
• Pogrešili ste? Dugme „nazad“ vraća karticu, i odgovor može da se promeni.
• Pretraga po reči i po prevodu, srpske reči se nalaze i po ijekavskom obliku.
• „Moj napredak“: naučeno po danima, dani zaredom, koliko provera predstoji, koje su reči najteže.
• Omiljeno.
• Osam tema boja, svetle i tamne.
• Ispravke kartica stižu same, bez ažuriranja aplikacije.
• Radi i na iPad-u.
• Napredak može da se sačuva u datoteku i prenese na drugi telefon ili računar.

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
Nerodnaya Rech helps you learn languages with flashcards on your lock screen. It is made first of all for Serbian and Russian, with ready-made cards for both. You can learn any other language too: just load your own Anki cards.

Translations are into Serbian, Russian and English. Search by word or by translation works as a dictionary. The name is Russian for "non-native speech".

You pick up your phone dozens of times a day. The app turns each of those moments into a short lesson: a widget on the lock screen shows a word with its translation, and the round "Know" and "Don't know" widgets answer right from there. Ten seconds, and the word stays with you.

WHY IT WORKS

• No time to set aside. The card is already on your lock screen, so learning fits into your day.
• The most useful words first. Words come in the order in which they are most common in everyday speech.
• Recall, not reread. You recall each new word from its translation. Learned words come back for a check first after a week, then less and less often, up to once a year; a word you keep forgetting comes back sooner.
• Forgot it? A word you answer "Don't know" returns five cards later, while it is still fresh.

SERBIAN WITH ENGLISH TRANSLATIONS

• 16,600 cards: 12,900 words, 2,600 phrases and idioms.
• 380 comparisons of similar words, such as уговор or договор.
• 650 short notes on the language and customs.
• Over 30,000 examples with translations.
• A grammar reference in English: 27 topics with tables.
• Cyrillic or Latin script.

RUSSIAN WITH ENGLISH TRANSLATIONS

• Almost 9,000 words with stress marks, forms and examples.
• 400 comparisons and notes: идти or ехать, and why Russian has no "is" in the present tense.
• Over 18,000 examples with translations.

ALSO INSIDE

• Serbian with Russian translations and Russian with Serbian translations.
• A learned word stays learned with any translation.
• Interface in English, Serbian or Russian.
• Levels from A1 to C1 and 30 topics: food, transport, work, family and more.
• Synonyms, antonyms and related words, all stressed.
• Tables of forms: declension and conjugation.

YOUR OWN DECKS, ANY LANGUAGE

• Import Anki decks (.apkg) and CSV, TSV or TXT tables: Spanish, German, French or any other language.
• Your cards are repeated like the built-in ones, and the search finds them.
• The phone's voice reads the words if it has one for the language.
• Your own word list: the app looks up missing translations in Wiktionary, and you study it as a column or with exercises.
• Correct, remove and add the words of your decks and lists.
• A catalog of ready-made Anki decks for different languages.
• Audio and pictures of a deck are not imported.

LOCK SCREEN

• Widgets: a wide one with the card and the round "Know" and "Don't know". An answer shows the next word at once.
• Or a wallpaper: an action for the Shortcuts app draws the current card as a picture, and an automation puts it on the lock screen.
• The app shows the setup steps for your iOS version and tells you whether the wallpaper works.

HANDY

• Pronunciation in the phone's voice.
• Four ways to answer: buttons, letters on the screen, a letter snake or the keyboard.
• A long press on "Know" marks a word you already know as learned.
• Answered by mistake? The back button brings the card back, and the answer can be changed.
• Search by word or by translation; Serbian words are found by their Ijekavian spelling too.
• "My progress": words learned by day, days in a row, checks to come, the hardest words.
• Favorites.
• Eight color themes, light and dark.
• Card fixes arrive by themselves, without an app update.
• Works on iPad too.
• Save your progress to a file and move it to another phone or a computer.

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
| Описание | 4000 символов | 3999 | 3999 | 3849 | 3845 |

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
