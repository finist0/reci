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
    // What is open on the card on screen, by the sentence of the example: {text} once the note is
    // in, {failed} when it did not come, neither while it is asked for. Another card starts with
    // none, so an answer that comes after its card has gone is shown nowhere.
    const opened = new Map();
    let card = "";

    async function load(deck, key, sentence) {
        const state = {};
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
        redraw(sentence);
    }

    return {
        // The card drawn from now on.
        show(deck, key) {
            const id = deck.id + "\n" + key;
            if (card !== id) opened.clear();
            card = id;
            void notes.check(deck).then(changed => changed && redraw());
        },
        button: (deck, key, sentence) => (notes.has(deck, key, sentence)
            ? `<button class="ask-ex" ${act("examplenote", sentence)} aria-label="${t("Пояснение к примеру")}" aria-expanded="${opened.has(sentence)}">?</button>` : ""),
        note(key, sentence) {
            const state = opened.get(sentence);
            if (!state) return "";
            if (state.failed) return `${t("Не удалось загрузить пояснение")} <button class="retry-ex" ${act("retrynote", sentence)}>${t("Повторить")}</button>`;
            return state.text === undefined ? "…" : linked(key, state.text);
        },
        toggle(deck, key, sentence) {
            if (!opened.delete(sentence)) return void load(deck, key, sentence);
            redraw(sentence);
        },
        load,
    };
}
