// An edit of the words of one's own deck or list, worked out on its rows before anything is written.
// The library stores the outcome in one transaction (revise in import-library.js).
// tests/deck-edits.json has the cases for all three apps.
import { plainText } from "./anki/anki-markup.js";
import { senseMark } from "./anki/anki-text.js";
import { fieldsOf } from "./import-review.js";
import { merge } from "./school-list.js";

// The translation of a card as its field for editing shows it: without the formatting, and without
// the marks of a dictionary entry.
export const shownMeaning = meaning => plainText(meaning).replaceAll(senseMark, " ").split("\n").map(s => s.trim()).join("\n");

const squeeze = text => plainText(text).replaceAll(senseMark, " ").trim().split(/\s+/).join(" ");
// Senses parted by semicolons or lines, as in a word list.
const senses = text => text.split(/\r\n|[\r\n]/).map(line => line.split(";").map(squeeze).filter(Boolean).join("; "))
    .filter(Boolean).join("\n");

// changed: {id, word, meaning}, either text left out when it stays. The card keeps its id, and by it
// the progress and the star. added: cards of a preview; a word the deck has is not added again.
// Gives the rows after the edit, the cards and sections gone and the sources that changed.
export function revised({cards, sections}, {changed = [], added = [], removed = []}, lang, guid = () => crypto.randomUUID()) {
    const edits = new Map(changed.map(c => [c.id, c])), gone = new Set(removed), have = new Set(cards.map(c => c.id));
    if ([...edits.keys(), ...gone].some(id => !have.has(id))) throw Error("staleRevision");
    const sources = [];
    const kept = cards.filter(c => !gone.has(c.id)).map(c => {
        const edit = edits.get(c.id);
        if (!edit) return c;
        const [word, meaning, ...rest] = c.fields;
        const texts = [edit.word === undefined ? word : squeeze(edit.word), edit.meaning === undefined ? meaning : senses(edit.meaning), ...rest];
        if (!texts[0] || !texts[1]) throw Error("emptyWord");
        if (texts[0] === word && texts[1] === meaning) return c;
        // A card known by its whole text would be another one in a backup, which rebuilds that text.
        const source = c.source.startsWith("t:") ? "g:" + guid() : c.source;
        if (source !== c.source) sources.push([c.source, source]);
        return {...c, source, fields:texts};
    });
    const known = kept.map(c => ({word:c.fields[0]}));
    const fresh = merge(known, added, lang).slice(known.length);
    // The end of the deck is the end of its last section.
    const last = sections.at(-1).id, next = cards.at(-1).ordinal + 1;
    const rows = kept.concat(fresh.map((c, i) => ({id:"I:" + guid(), source:"g:" + guid(), fields:fieldsOf(c), sections:[last], ordinal:next + i})));
    if (!rows.length) throw Error("lastWord");
    const used = new Set(rows.flatMap(c => c.sections));
    return {cards:rows, sections:sections.filter(s => used.has(s.id)), gone:[...gone],
        emptied:sections.filter(s => !used.has(s.id)).map(s => s.id), sources, added:fresh.length};
}

// The only section of a deck, when it has the name of the deck as that of a list has, follows a new
// name. One of several would take the name of another for good.
export const renamed = (sections, from, to) => sections.length === 1 && sections[0].name === from ? [{...sections[0], name:to}] : [];
