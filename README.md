[Русский](README.ru.md) · [Српски](README.sr.md) · **English**

# Nerodnaya Rech

**Flashcards on your lock screen: Serbian, Russian and any other language.**

You turn your screen on dozens of times a day. Now each of those moments brings a word of
the language you learn to the lock screen. Ten seconds, and you go on with your day, but the
word stays with you.

**Languages you can learn:**

- **Serbian and Russian are built in.** Ready-made cards: Serbian with English or Russian
  translations, Russian with English or Serbian translations.
- **Any other language** is learned from cards of your own: take a ready-made deck from the
  catalogue, load an Anki deck or make your own word list.

| What works | Serbian and Russian | Any other language |
|---|---|---|
| Cards on the lock screen, repetition, search | yes | yes |
| Answering with letters, the letter snake or the keyboard | yes | yes |
| Exercises | in your own lists and decks | in your own lists and decks |
| Pronunciation | the phone's or browser's voice, if it has one | the phone's or browser's voice, if it has one |
| Ready-made words with examples | yes | in the deck you add |
| Stress marks, tables of forms, comparisons of similar words | yes | no |
| Grammar reference | yes, except Russian with English translations | no |

<p align="center">
  <img src="screenshots/en-1-card.png" width="250" alt="A new word card">
  <img src="screenshots/en-2-lock-phrase.png" width="250" alt="A phrase on the lock screen">
  <img src="screenshots/en-3-compare.png" width="250" alt="Two similar words compared">
</p>
<p align="center">
  <img src="screenshots/en-4-dark.png" width="250" alt="Winter theme">
  <img src="screenshots/en-5-grammar.png" width="250" alt="Reference: similar words and notes">
  <img src="screenshots/en-6-settings.png" width="250" alt="Settings">
</p>

<a id="why-it-works"></a>
## Why it works

- **No time to set aside.** The card is already on the lock screen: learning fits into
  something you do all day anyway.
- **The most useful words first.** Words come in the order in which they are most common in
  everyday speech.
- **Recall, not reread.** After the first look, you have to recall the word from its
  translation. Learned words come back for a check: first after a week, then less and less
  often, up to once a year. A word you keep forgetting comes back sooner.
- **Written for English speakers.** The English decks have their own comparisons and
  notes:
  - comparisons of similar words in the language you learn: Serbian *уговор* or
    *договор*, Russian *синий* or *голубой*;
  - notes on usage: Russian *идти* or *ехать*, and why Russian has no "is" in the
    present tense.

<a id="whats-inside"></a>
## Main features

- **A card on the lock screen.** On Android it appears when the screen turns on; on the iPhone
  it is widgets or a wallpaper with the card. The web version has none.
- **A catalogue of ready-made decks.** Anki decks for different languages, with filters by
  language and translation.
- **Import of your own deck.** An Anki deck (`.apkg`), a table (`.csv`, `.tsv`, `.txt`) or a
  link to a file: [how to do it](#own-decks).
- **Your own word lists.** Type or paste words; the app looks up a missing English or Russian
  translation in Wiktionary.
- **Words you can change.** Correct, remove and add words in any deck or list of your own; a
  corrected word keeps its progress.
- **Exercises for a lesson.** Study a list as a column and with tasks: choose the translation,
  the word or the right spelling, draw the word as a snake, put it into an example.
- **Four ways to answer.** Buttons, letters on the screen, a letter snake or the keyboard.
  Turn on several, and the cards take them in turn.
- **Search as in a dictionary.** By word and by translation, in any built-in pair of languages
  and in your own decks.
- **A large dictionary of Serbian and Russian.** Over 12,000 Serbian and about 9,000 Russian
  words, phrases and idioms, tens of thousands of examples with translations, all stressed.
- **Grammar.** Tables of declension and conjugation, and a reference with tables: Serbian in
  English and Russian, Russian in Serbian.
- **Comparisons of similar words.** *Уговор* or *договор*, *идти* or *ехать*, and notes on the
  language and customs.
- **My progress.** Words learned by day, days in a row, how many checks are coming and which
  words are the hardest.
- **A backup in one file.** Your decks, favourites and progress: Settings → "Data and
  progress" → "Export full library".

<a id="small-features"></a>
## And also

**The card**

- A tap on a word in the text opens its card, if there is one.
- Three ways to show stress; Serbian in Cyrillic or Latin script.
- A "?" button next to examples of frequent Serbian words with Russian translations explains
  the difficult part.
- Copied text comes without stress marks.

**Choosing words**

- Levels, topics and sections; in a list of words a tick marks a learned one.
- Favourites: a star on the card and on the page of a word. You can learn them alone.
- A learned word stays learned with any translation.

**Search**

- Serbian words are found by their Ijekavian spelling too: *vrijeme* finds *време*.
- A Russian word can be typed on a Serbian keyboard: *jabloko* finds *яблоко*.

**Appearance**

- Interface in English, Serbian or Russian.
- Light, dark and winter themes, and the font size of the card.

**Help**

- The first start asks what to learn and the language of the translations, and leads to an
  import for any other language.
- A short tour of each screen and the help "How to use".
- On Android, words to review can come to the notification shade.
- TalkBack and VoiceOver open the cards of words in a text.
- Corrections of the built-in cards arrive by themselves, without an app update.
- No sign-up, no text messages. Open source.

<a id="how-to-learn"></a>
## How learning works

- A new word is shown in full. After "Know" you recall it from the translation; after three
  "Know" in a row it is learned.
- "Don't know" brings the word back five cards later, while it is still fresh.
- A word you already know: a long press on "Know" marks it learned at once.
- Answered by mistake? The "‹" button brings back the previous card, and the answer can be
  changed.
- Comparisons and notes can be put off with "Read again later" or removed with "Don't
  show".
- "Translation" and "Word" modes show only one side of the card.

How the next card is chosen, in detail (in Russian): [docs/learning.md](docs/learning.md).

<a id="own-decks"></a>
## Your own decks

1. Settings → "My decks", or "What to learn" → "My decks".
   Your decks and lists are at the top.
2. Choose how to add one:
   - "Make a new list": type or paste words;
   - "Load a deck from a file": a file or a direct link to one. The "Share" menu of another
     app can send a file too;
   - "Choose a ready deck from the catalogue": Anki decks made by other people, for different
     languages. Some download in the app, for the others you get the file from the deck's
     page.
3. For a deck, check the languages and which field is the word and which the translation.
4. Save. The sections of the deck appear in "What to learn", next to the built-in ones.

Files can be up to 64 MiB. Audio and pictures of a deck are left out. A backup of a whole Anki
collection does not open: export a deck.

To change a deck or a list, open it in "My decks":

- the pencil changes its name, the two menus under it change the languages;
- a tap on a word opens it for a correction or removal. A corrected word keeps its progress;
- new words are added the same way as to a new list.

Words for a school lesson:

1. Find a word with the search, open it and tap the star. Do the same with the others.
2. "My decks" → "Make a new list", type a name → "Add favourites" → "Save list".
3. Before the next lesson, tap "Clear" at the end of the favourites. The list stays.

<a id="install"></a>
## Installing

<table>
<tr>
<td align="center"><a href="https://play.google.com/store/apps/details?id=org.kostja.reci"><img src="art/badges/google-play-en.png" alt="Google Play" height="44"></a><br><sub>Android: Google Play</sub></td>
<td align="center"><a href="https://apps.apple.com/app/id6831608708"><img src="art/badges/app-store-en.svg" alt="App Store" height="44"></a><br><sub>iPhone and iPad: App Store</sub></td>
<td align="center"><a href="#install-apk"><img src="art/badges/apk-en.svg" alt="Android APK" height="44"></a><br><sub>APK from the Releases page</sub></td>
<td align="center"><a href="#install-web"><img src="art/badges/web-en.svg" alt="Web version" height="44"></a><br><sub>Web version in a browser</sub></td>
</tr>
</table>

<a id="install-google-play"></a>
### Android: Google Play

Install Nerodnaya Rech from Google Play: <https://play.google.com/store/apps/details?id=org.kostja.reci>.
Updates then come from Google Play by themselves.

Then [set it up on Android](#android-setup).

<a id="install-app-store"></a>
### iPhone and iPad: App Store

1. Install Nerodnaya Rech from the App Store: <https://apps.apple.com/app/id6831608708>.
2. Open the app → Settings → Lock screen and permissions → "Card on the lock screen" → "Wallpaper". The card becomes the
   lock screen wallpaper: the Card Wallpaper action (НЕРодная речь) for the Shortcuts app
   draws it.
3. Build the shortcut: the "Create the shortcut" button there opens Shortcuts.
   1. New Shortcut → Rename → Card Wallpaper.
   2. Add Action → Card Wallpaper (НЕРодная речь).
   3. Add Action → Set Wallpaper Photo: Lock Screen, turn off Show Preview and
      Crop to Subject.
4. Let the shortcut run by itself.
   - iOS 17, 18 and 26: Automation → New Automation → Time of Day (Daily) →
     Run Immediately → Next → Card Wallpaper. A second automation the same way:
     App → НЕРодная речь → Is Closed.
   - iOS 27: in the shortcut itself add the Time of Day and
     App → НЕРодная речь → Is Closed triggers from Automation, then Info (ⓘ) → Privacy →
     Allow Running When Locked.
5. Add the round "Know" and "Don't know" widgets under the clock: touch and hold the lock
   screen → Customize (on iOS 17 and 18 also → Lock Screen) →
   Add Widgets.

A new wallpaper appears when the automation runs, not right after an answer.

The app shows these steps for your iOS version, when the shortcut last drew the card and
which widgets iOS does not see on the lock screen yet.

Widgets alone work too: choose "Widgets" in the same switch and also add the wide "Card"
widget under the clock. Then an answer from a round widget shows the next word at
once.

iOS 17 or later is required.

<a id="install-apk"></a>
### Android APK

1. Download `reci-release.apk` from the
   [Releases](https://github.com/finist0/reci/releases/latest) page and open it on the phone.
2. Android asks to allow installs from this source.

New versions are downloaded from the Releases page the same way and installed over the old
one; the progress is kept. Then [set it up on Android](#android-setup).

<a id="android-setup"></a>
### Setting up on Android

1. Open the app's settings, the "Lock screen and permissions" section:
   - turn on "A card when the screen turns on";
   - grant "Over other windows" (Android calls it "Display over other apps"); without it
     Android shows no card.

   Android also asks for permission to post notifications. The background service needs it,
   and it shows words to review in the notification shade.

2. If the "Display over other apps" switch does not turn on, Android has restricted the
   settings. This happens to apps installed outside Google Play. Lift the restriction:
   1. Settings → Apps → the app; its name is written in Cyrillic.
   2. ⋮ at the top right → Allow restricted settings.
   3. Confirm with your PIN or fingerprint.
   4. Go back to the app and grant the permission again.

   If the menu has no Allow restricted settings, first try to turn the permission on, then
   open the menu again.

3. If cards stop appearing, in the same section:
   - turn on "No battery restrictions";
   - grant "Calls". Without it a call is told by the audio mode, and a messenger
     that forgets to reset the ringing mode after its call turns the cards off. With it,
     Android itself reports phone calls and such a mode no longer matters. The app makes no
     calls and sees no numbers.

Android 9 or later is required.

<a id="install-web"></a>
### Web version

The same cards, learning, search and reference, in a browser:
**[finist0.github.io/reci/web](https://finist0.github.io/reci/web/)**

There is no lock screen card there: browsers do not allow it. On the iPhone it comes with the
app from the App Store.

To install the web version as an app:

- **iPhone:** open the link in Safari → Share → Add to Home Screen. In iOS 26 the Share
  button is in the "⋯" menu next to the address bar. The app then opens full screen from its
  icon.
- **Android:** Chrome → ⋮ menu → Install app.
- **Desktop:** Chrome or Edge → the install icon in the address bar. A plain tab works too.

<a id="moving-progress"></a>
## Moving your progress

Progress is kept on the device: in the app or in the browser. It can be moved to another
device, including between Android, iPhone and a computer:

1. Settings → Data and progress → "Save progress to a file".
2. Get the file to the other device: cloud storage, email, a messenger.
3. On the other device: Settings → Data and progress → "Load progress from a file".

Favourites and the learning and appearance settings move along with the progress. Lock
screen settings stay on the phone.

<a id="stats-and-feedback"></a>
## Statistics and feedback

- **Anonymous statistics.** Once a day the app sends how many cards were shown and answers
  given, how many words are learned, and which languages, sections and settings are
  chosen. No words, no answers about single words and no personal data.
  - To turn them off: Settings → Feedback → "Anonymous statistics".
  - To see what is sent: Settings → Feedback → "What is sent".
  - [Privacy policy](https://finist0.github.io/reci/web/privacy.html) (in Russian).
- **A mistake in a card:** the flag at the bottom of the card, below the text.
- **Anything else:** Settings, "Write to the developer". Leave an email if you want a reply.
- **Help the author:** Settings → Feedback → "Help the author": rate the app, star it on
  GitHub.
- **Share with a friend nearby:** Settings → "Share":
  1. pick Google Play, App Store, the APK file or the web app;
  2. show your friend the QR code: their phone's camera opens the link;
  3. or send the link with the Share icon at the top right.

<a id="for-developers"></a>
## For developers

Building, signing, the dictionary, the web version and tests (in Russian):
[docs/development.md](docs/development.md).

The cards were written with the help of a language model and spot-checked. Mistakes are
possible; corrections are welcome, most easily through the flag on the card.

<a id="licenses"></a>
## Licenses

| What | License |
|---|---|
| App and script code | GNU GPL v3 or later, `LICENSE` |
| Dictionary (`data/`, `assets/words*.json`, `assets/grammar.json`, `assets/index-*.txt`) | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) |
| Literata and Ruslan Display fonts | SIL Open Font License 1.1, `licenses/OFL.txt` |
| Interface icons after Material Icons | Apache 2.0, `licenses/Apache-2.0.txt` |
| QR code library [ZXing](https://github.com/zxing/zxing) (`com.google.zxing:core`, Android) | Apache 2.0, `licenses/Apache-2.0.txt` |
| sql.js (SQLite WASM) | MIT, `licenses/sql.js-1.17.0.txt` |
| fflate (ZIP) | MIT, `licenses/fflate-0.8.4.txt` |
| fzstd (JS, Kotlin) | MIT, `licenses/fzstd-0.1.1.txt` |
| Zstandard (iOS) | BSD, `licenses/zstd-1.5.7.txt` |
| Snowball stemmers (search in imported decks) | BSD, `licenses/snowball-3.2.1.txt` |
| Python html.entities | PSF, `licenses/python-entities.txt` |
| Unicode CLDR | Unicode, `licenses/unicode-cldr.txt` |
| [QR Code generator library](https://www.nayuki.io/page/qr-code-generator-library) by Project Nayuki (`web/js/qrcodegen.js`, web version) | MIT, the notice in the file header |

Dictionary sources:

- Serbian and Russian word frequencies: [FrequencyWords](https://github.com/hermitdave/FrequencyWords) by
  Hermit Dave, from OpenSubtitles subtitles, CC BY-SA 4.0;
- stress: [Wiktionary](https://en.wiktionary.org/) through the
  [kaikki.org](https://kaikki.org/) dumps, CC BY-SA; where they have none, a model set it;
- the tables of forms of Russian words: Wiktionary through the same dumps, with corrections;
- false friends of the Russian deck: [False Friends of the Slavist](https://en.wikibooks.org/wiki/False_Friends_of_the_Slavist)
  on Wikibooks, CC BY-SA;
- the forms of Russian words by which a tap on a word finds its card: the morphological
  dictionary of [OpenCorpora](https://opencorpora.org/) from the pymorphy3 package, CC BY-SA 3.0;
- some cards and tips draw on openly available materials.

© 2026 Konstantin Khorenko
