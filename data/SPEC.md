# Serbian word cards: generation spec

Audience: Russian speakers learning Serbian. All Serbian text is standard Serbian,
**ekavian**, in **Cyrillic** (the app transliterates to Latin itself). All explanations and
translations are Russian. Everything is written from scratch; do not copy any dictionary or
app content.

## Input

`data/raw/candidates.tsv`: `rank<TAB>lemma(latin)<TAB>upos<TAB>freq<TAB>sample forms`.
The list comes from a subtitle corpus lemmatized automatically, so it is noisy.

For each candidate, decide:
- **Skip**:
  - personal and place names, brand names, foreign words (`henri`, `džono`, `piter`);
  - lemmatizer garbage, onomatopoeia and filler interjections (`ha`, `eh`, `hm`, `oh`);
  - strong profanity and slurs.
- **Normalize** a Croatian, Bosnian or ijekavian lemma to standard Serbian ekavian
  (`tko` -> `ко`, `nevjerovatno` -> `невероватно`, `kćerka` -> `ћерка`). Skip it if that
  standard form is already a candidate elsewhere in the list.
- **Fix** a wrong lemma or part of speech (`reći/ADJ` is garbage, skip it).
- **Keep** function words (`бити`, `да`, `се`, `и`, `у`, `на`). They need good cards too.

Output one card per kept word. Several candidates that normalize to the same Serbian word
produce one card, with the smallest rank.

## Card format (one JSON object per line, UTF-8, no pretty-printing)

| field | content |
|---|---|
| `key` | the Cyrillic lemma; for homonyms add `#2` (`кључ`, `кључ#2`) |
| `cyr` | the Cyrillic lemma as shown |
| `pos` | `noun verb adj adv pron prep conj num part interj phrase` |
| `gram` | noun: `м. р.` / `ж. р.` / `ср. р.` (`мн.` for plural-only); verb: `несов.` / `сов.` / `двувид.`; empty otherwise |
| `forms` | short Serbian forms that a learner needs, see below; may be empty |
| `anim` | noun only, required: `true` if it names a living being (a person, an animal, a being of tales: `брат`, `мачка`, `дете`), `false` otherwise; the forms of the noun depend on it (`видим брата`, `видим град`) |
| `meanings` | 1-4 Russian equivalents, most common first, each a few words |
| `topic` | one of: basic people family body health home food clothes city transport travel nature weather animals time numbers colors work education money communication emotions character leisure culture tech society actions qualities abstract |
| `rank` | the candidate's rank (integer) |
| `level` | optional, 1 to 5: a card added to a deck already in use names its level itself and takes no slot in the count, so that the levels of the other cards stay; without it the build gives the level by rank |
| `examples` | 2 objects `{"sr", "ru"}` (3 for the most frequent 300 words when the word has distinct senses) |
| `syn` | 0-3 Serbian synonyms, only real ones |
| `ant` | 0-3 Serbian antonyms, only real ones |
| `related` | 0-3 objects `{"sr", "ru"}`: common words of the same root (`радити` -> `рад`, `радник`) |
| `note` | optional short Russian note, usually empty (see below) |
| `recall` | optional: `meanings` with the forms of the word turned into `…`, shown while the card hides the word; the build makes it, give it only where the build misses a form (see below) |
| `was` | optional: keys of cards merged into this one, such as a misspelt twin (`"was":["ињекција"]` on `инјекција`); the apps move the progress of those keys to this card, so the old card is deleted and its key never comes back as a card |

Forms:
- noun: genitive singular when it is not obvious, plural when irregular: `ген. човека; мн. људи`
- verb: present 1st person singular and 3rd person plural, and the aspect pair: `радим, раде; сов. урадити`
  - the apps conjugate a verb from its infinitive and this pair, and the tests check a labelled
    form against theirs: `прош. рекао` the l-participle, `прич. рођен` the passive participle; a
    verb only of the 3rd person gives that: `3 л. боли, боле`
- adjective: feminine and neuter, comparative when irregular: `добра, добро; сравн. бољи`
  - the apps decline an adjective from its feminine and neuter, and the tests check a labelled
    form against theirs, so each thing has one label: `сравн. бољи` a comparative, `одр. нови` the
    definite form, `неизм.` an indeclinable adjective, `нареч. физички` an adverb that is not the
    neuter; a card of a comparative names its positive: `боља, боље; сравн. от «добар»`
- pronoun, numeral: key case forms if useful

A translation may quote the word itself, or one of its forms: `войска (мн. трупе)`. While a card
hides the word, the app shows `recall` instead: the build turns the forms into `…`, telling them
from Russian words by pymorphy3 and by what quotes them. A form that is also a Russian word in a
Russian context (`трупе`, `на челу`) it cannot tell: the card then gives `recall` itself, each
meaning with only words turned into `…` (`"recall":["войска (мн. …)","труппа"]`). The build stops
when a given `recall` no longer matches the meanings.

The app shows the translations of the examples there too, so they must not spell the word: the
build stops on a translation with a form of it that `recall` hides (`гибаницу`, `кец-тройка`,
`gibanica`). Say what the thing is instead (`слоёный пирог с сыром`). A form `recall` shows anyway
(`тофу`, `принц`) may stay.

The labels (`ген.`, `сов.`) and Russian glosses in the forms are wrapped in braces by the build, so
the app keeps them in Cyrillic when it shows Serbian in Latin. A Serbian word in a Russian text
(a note, a translation) may be wrapped in braces by hand, `«{јесте}»`: the app then shows it in
the script the user reads Serbian in.

Examples:
- natural everyday Serbian, 4-12 words, ekavian, Cyrillic, correct grammar and punctuation;
- the headword's form in the sentence is wrapped in square brackets: `Наша [кућа] је близу мора.`
  Mark exactly one occurrence, the inflected form as it appears;
- each example shows a different meaning or typical use where possible;
- the Russian translation is natural Russian, not word-for-word;
- the bracketed words may carry stress marks, nothing else in the sentence does. They come from
  `data/scripts/accent_examples.py <sh.jsonl>` (the kaikki.org dump), which marks a bracket only
  when every word in it has one agreed accented form; words left bare are better than guesses.

`note` is for things a Russian speaker gets wrong:
- false friends: `позориште` is theatre, not «позорище»; `право` also means «прямо»;
- case government: `+ ген.`;
- register: `разг.`, `книжн.`;
- a stress or meaning trap.

Keep it under 80 characters, and leave it empty when there is nothing important to say.

Topic: the main area of meaning. Use `basic` for function words and very general words,
`actions` for general verbs that fit no specific topic, and `qualities` for general
adjectives.

## Comparisons and notes (`articles.jsonl`)

A comparison (`pos` `compare`, key `cmp:<words>`) sets similar words side by side:
- `cyr` lists them with ` · `, `meanings` holds the question shown as the title;
- `related` has one object per compared word: its translation and, after ` — `, when to use it;
- `examples`: at least one per compared word, the word in brackets;
- `note` adds what `related` does not say (a trap, a false friend), never repeats it.

A note (`pos` `note`, key `note:<slug>`) has a Russian title in `cyr` and its text in `note`:
- `related` translates every Serbian word or phrase the text mentions;
- `examples` are optional.

The text of both is written to be read on a phone:
- short paragraphs separated by an empty line (`\n\n`);
- parallel facts as lines starting with `• `, steps as `1. `, `2. `;
- the Serbian words it discusses may carry stress marks, a phrase either on all its words or on
  none.

## Gold examples

```
{"key":"кућа","cyr":"кућа","pos":"noun","gram":"ж. р.","forms":"мн. куће","anim":false,"meanings":["дом","здание"],"topic":"home","rank":120,"examples":[{"sr":"Наша [кућа] је близу мора.","ru":"Наш дом недалеко от моря."},{"sr":"Идем [кући], уморан сам.","ru":"Я иду домой, я устал."}],"syn":["дом"],"ant":[],"related":[{"sr":"кућни","ru":"домашний"},{"sr":"домаћица","ru":"домохозяйка"}],"note":"«идем кући» - иду домой"}
{"key":"радити","cyr":"радити","pos":"verb","gram":"несов.","forms":"радим, раде; сов. урадити","meanings":["работать","делать"],"topic":"work","rank":45,"examples":[{"sr":"Где [радиш] сада?","ru":"Где ты сейчас работаешь?"},{"sr":"Шта [радите] вечерас?","ru":"Что вы делаете сегодня вечером?"}],"syn":[],"ant":["одмарати се"],"related":[{"sr":"рад","ru":"работа, труд"},{"sr":"радник","ru":"рабочий"}],"note":""}
{"key":"добар","cyr":"добар","pos":"adj","gram":"","forms":"добра, добро; сравн. бољи","meanings":["хороший","добрый"],"topic":"qualities","rank":88,"examples":[{"sr":"Он је [добар] човек.","ru":"Он хороший человек."},{"sr":"[Добар] дан, како сте?","ru":"Добрый день, как поживаете?"}],"syn":["ваљан"],"ant":["лош","зао"],"related":[{"sr":"доброта","ru":"доброта"}],"note":""}
{"key":"врло","cyr":"врло","pos":"adv","gram":"","forms":"","meanings":["очень"],"topic":"basic","rank":300,"examples":[{"sr":"Ово је [врло] важно.","ru":"Это очень важно."},{"sr":"Била је [врло] љубазна.","ru":"Она была очень любезна."}],"syn":["веома","јако"],"ant":[],"related":[],"note":""}
{"key":"позориште","cyr":"позориште","pos":"noun","gram":"ср. р.","forms":"мн. позоришта","anim":false,"meanings":["театр"],"topic":"culture","rank":1900,"examples":[{"sr":"Вечерас идемо у [позориште].","ru":"Сегодня вечером мы идём в театр."},{"sr":"Народно [позориште] је у центру града.","ru":"Народный театр находится в центре города."}],"syn":["театар"],"ant":[],"related":[{"sr":"позоришни","ru":"театральный"}],"note":"ложный друг: не «позорище», а «театр»"}
```

## Validation

`python3 data/scripts/build_json.py --check` checks every file in `data/words/`. It
reports Latin letters in Serbian text, Russian-only letters (ы э ъ ё щ), a missing
`[headword]` mark, bad pos or topic values, and invalid JSON.

A refused card stops the build of its deck, `--deck` any of the four, and nothing is written. So
does a card the built deck has and the sources have no more. To take a card out on purpose, name
its key in the `was` of the card that takes its place, or write the key and the reason into
`data/removed-keys.tsv`.

## Example notes (`data/example-notes/<deck>.jsonl`)

A note says why one example is built the way it is: a tense, a case, a numeral, an aspect, the
place of an unstressed word. The apps fetch the notes from the site when asked
(`data/scripts/build_example_notes.py` writes `dict/notes/`), so they may be many.

One note per line: `{"key", "sr", "note"}`, `sr` the example as the card has it.
- Only what a Russian speaker would find surprising in this sentence; most examples get none.
  Never repeat the card's `note` or `tips`, never explain the headword's meaning.
- 1-3 short sentences, at most 250 characters, in Russian.
- Every Serbian word in braces inside guillemets, `«{хоћу да идем}»`, ekavian Cyrillic, no
  stress marks, no square brackets; the Russian gloss outside them.
- Never «only X» where the norm allows two forms (`се је` / `се`, `код` + genitive of
  direction): say which is usual.

`build_example_notes.py --check` stops on a note whose example is gone or reworded (stress
marks and brackets do not count), on letters of the wrong language inside or outside braces,
and on a note too long.
