// The in-app help (Settings -> How to use): questions and their answers in sections, each
// section with the tour of its screen. The counterpart of data/Tutorial.kt and
// ReciCore/Tutorial.swift; tests/tutorial.json checks what each shows. The texts are in
// assets/tutorial.json, shared with Android and the iPhone app. The tours themselves are in
// tours.js and tour.js.

// The text of a line of the help, or null where it does not apply: another platform (`only`),
// another language learned (`target`), a deck or setting without what it speaks of (`needs`,
// one name or several). With a screen reader a line about a hold says where the action is
// instead (`reader`).
export function visible(item, { platform, target, has = [], reader = false }) {
    if (item.only && !item.only.includes(platform)) return null;
    if (item.target && item.target !== target) return null;
    const needs = item.needs === undefined ? [] : [].concat(item.needs);
    if (!needs.every(n => has.includes(n))) return null;
    return reader && item.reader ? item.reader : item.text;
}

// What the help shows here, section by section: the title, the tour its link «Показать на
// экране ›» starts (`show`: its id, filtered as a line; null where it does not apply) and the
// cards, each a question with the lines of its answer that apply. A card whose question or
// every line does not apply goes, and so does a section with no card left.
export function page(help, ctx) {
    return help.map(s => {
        const cards = s.cards.map(c => ({
            title: c.title,
            lines: visible({ ...c, text: c.title }, ctx) === null ? [] : c.lines.map(l => visible(l, ctx)).filter(t => t !== null),
        })).filter(c => c.lines.length);
        return { title: s.title, show: s.show ? visible({ ...s.show, text: s.show.tour }, ctx) : null, cards };
    }).filter(s => s.cards.length);
}
