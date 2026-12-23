// The "?" at an example that has a note (example-notes.js) and the note under the example, opened
// by a tap in its place on the card. The page draws both with the card, and draws them again in
// place (redraw) when an answer comes: the rest of the card, its scroll and what is open over it
// stay as they are.

import { t } from "./decks.js";
import { createNotes } from "./example-notes.js";

// act(name, arg) gives the attributes of a button of the page, linked(key, text) the HTML of a
// note of the card key; redraw(sentence) draws the example with that sentence again, without one
// every example of the card.
export function createNoteView({ act, linked, redraw }) {
    const notes = createNotes();
    // What is open on the card on screen: {card, opened}, kept on its entry in the history of the
    // page, so that it is open again on the way back to it. opened holds by the sentence of the
    // example {text} once the note is in, {failed} when it did not come, neither while it is asked
    // for. An answer goes to the entry it was asked in, and shows only when that is on screen.
    let shown = { card: "", opened: new Map() };

    async function load(deck, key, sentence) {
        const state = {}, from = shown, { opened } = from;
        opened.set(sentence, state);
        redraw(sentence);
        const text = await notes.note(deck, key, sentence);
        if (opened.get(sentence) !== state) return;
        if (text === null && !notes.has(deck, key, sentence)) {
            // The site has other notes now, and none on this example: its "?" goes.
            opened.delete(sentence);
            return void redraw();
        }
        if (text === null) state.failed = true;
        else state.text = text;
        if (from === shown) redraw(sentence);
    }

    return {
        // The card drawn from now on, on the entry of its screen. The next card on the same
        // screen starts with nothing open.
        show(entry, deck, key) {
            const card = deck.id + "\n" + key;
            if (entry.notes?.card !== card) entry.notes = { card, opened: new Map() };
            shown = entry.notes;
            void notes.check(deck).then(changed => changed && redraw());
        },
        button: (deck, key, sentence) => (notes.has(deck, key, sentence)
            ? `<button class="ask-ex" ${act("examplenote", sentence)} aria-label="${t("Пояснение к примеру")}" aria-expanded="${shown.opened.has(sentence)}">?</button>` : ""),
        note(key, sentence) {
            const state = shown.opened.get(sentence);
            if (!state) return "";
            if (state.failed) return `${t("Не удалось загрузить пояснение")} <button class="retry-ex" ${act("retrynote", sentence)}>${t("Повторить")}</button>`;
            return state.text === undefined ? "…" : linked(key, state.text);
        },
        toggle(deck, key, sentence) {
            if (!shown.opened.delete(sentence)) return void load(deck, key, sentence);
            redraw(sentence);
        },
        load,
    };
}
