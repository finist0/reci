import {readAnki} from "./anki/anki-reader.js";
import {mapNotes,cleanField,suggestType,senseLine,plainExample,rawNote,linkedWords} from "./anki/anki-text.js";
import {plainText} from "./anki/anki-markup.js";
import {deflateSync} from "./vendor/anki/fflate.mjs";
import {AnkiLanguages,Sample,Hints} from "./anki/anki-language.js";

import {Comparison,fieldsOf,sameLanguages} from "./import-review.js";
// What the last file told of itself, sent with every answer for a report of a failure.
let source, detector, reviewed, facts = {};
export async function describe(file,name,options,history = {}) {
    facts = {};
    if (file.size > 64*1024*1024) throw Error("limit");
    const bytes = new Uint8Array(await file.arrayBuffer());
    if (!/\.(apkg|colpkg|tsv|csv|txt)$/i.test(name)) {
        const zip = bytes[0] === 80 && bytes[1] === 75;
        if (!zip && bytes.includes(0)) throw Error("unsupportedFormat");
        name = zip ? "source.apkg" : "source.txt";
    }
    source?.close?.();
    source = reviewed = null;
    source = await readAnki(name,bytes,{...options,facts});
    const types = [], sections = source.summary.sections;
    if (sections.size > 512 || Object.keys(source.types).length > 512) throw Error("limit");
    for (const type of Object.values(source.types)) {
        const fields = type.fields;
        const mapping = suggestType(source,type);
        const old = Object.hasOwn(history,type.id) && history[type.id];
        if (old) {
            const roles = ["word","meaning","example","exampleTranslation","note"];
            const indices = old.map(label => label && fields.indexOf(label) === fields.lastIndexOf(label) ? fields.indexOf(label) : -1);
            if (indices[0] >= 0 && indices[1] >= 0) {
                for (const [i,role] of roles.entries()) {
                    if (indices[i] >= 0) mapping[role] = indices[i];
                    else delete mapping[role];
                }
            }
        }
        const row = source.summary.rows.get(type.id)?.[0] ?? [];
        types.push({...type,mapping,sample:row.map(s => cleanField(s,source.html).slice(0,100))});
    }
    return {types,sections:[...sections],text:/\.(csv|tsv|txt)$/i.test(name)};
}

export function sectionSamples(selected) {
    const ids = new Set(selected), samples = Object.create(null);
    source.scan(n => {
        if (!n.oversized && !Object.hasOwn(samples,n.notetypeId) && n.sections.some(s => ids.has(s.id)))
            samples[n.notetypeId] = n.fields.map(s => cleanField(s,source.html).slice(0,100));
    });
    return samples;
}

// What the page shows before saving; the cards are converted again to save them.
export function summary({replay,...packet}) {
    return packet;
}
// One pass keeps the counts, the first cards of each type, the language sample
// and the comparison with the family it updates, not the cards.
export function review(mappings,selected,profiles,progress,family,course = []) {
    const ids = new Set(selected), from = source;
    const select = n => {
        if (!Object.hasOwn(mappings,n.notetypeId)) return null;
        const sections = n.sections.filter(s => ids.has(s.id));
        return sections.length ? {...n,sections} : null;
    };
    const names = Object.create(null), sample = new Sample(), hints = new Hints(from,mappings);
    const groups = new Map(), comparison = new Comparison(family,names), noteWords = linkedWords(from,mappings,select);
    let count = 0;
    const {skipped} = mapNotes(from,mappings,{},progress,{select,keep:false,noteWords,each:(note,card) => {
        const type = note.notetypeId, fields = from.types[type].fields, map = mappings[type];
        hints.add(note);
        names[type] ??= ["word","meaning","example","exampleTranslation","note"].map(role => {
            const i = map[role], label = fields[i];
            return label && fields.indexOf(label) === fields.lastIndexOf(label) ? label : null;
        });
        if (card) {
            count++;
            sample.add(card);
            comparison.add(card);
            if (!groups.has(type)) groups.set(type,{id:type,count:0,samples:[]});
            const g = groups.get(type);
            if (++g.count <= 3) g.samples.push(fieldsOf({...card,meaning:senseLine(card.meaning),example:card.example && plainExample(card.example),note:card.note && plainText(card.note)}).filter(Boolean).map(s => s.slice(0,160)).join(" — "));
        }
    }});
    detector ??= new AnkiLanguages(profiles);
    const pair = course => detector.pair(sample,{learnedHint:hints.learned,translationHint:hints.translation,course});
    // Between close languages the columns are read as those of the family here, not of the course.
    const agree = !!family && sameLanguages(pair([family.learned,family.translation]),family);
    return {count,skipped,groups:[...groups.values()],names,guess:pair(course),sameLanguages:agree,
        comparison:comparison.result(agree),
        replay:each => mapNotes(from,mappings,{},null,{select,keep:false,noteWords,each:(note,card) => card && each(card,note,from.types[note.notetypeId])})};
}

// Each card takes its note along for a report of it read wrong: the note type, the fields mapped
// to the roles of a card and the note as the deck holds it, compressed.
const utf8 = new TextEncoder();
export const noteOf = (note,type,fields) => ({type:type.name,fields,raw:deflateSync(utf8.encode(rawNote(type.fields,note.fields)))});
// The cards a page commits, each with that note as its report: card.note is the card's own note.
export const reportedCards = (reviewed,each) =>
    reviewed.replay((card,note,type) => each({...card,report:noteOf(note,type,reviewed.names[type.id])}));

if (typeof WorkerGlobalScope !== "undefined" && self instanceof WorkerGlobalScope) self.onmessage = async ({data}) => {
    try {
        let result;
        if (data.file) result = await describe(data.file,data.name,data.options,data.history);
        else if (data.cards) {
            // The page holds the cards for its one library transaction; here only a batch.
            let batch = [];
            reportedCards(reviewed,card => {
                batch.push(card);
                if (batch.length < 256) return;
                self.postMessage({cards:batch});
                batch = [];
            });
            if (batch.length) self.postMessage({cards:batch});
            result = reviewed.count;
        }
        else if (data.samples) result = sectionSamples(data.samples);
        else {
            const profiles = detector ? null : await fetch(new URL("../../app/app/src/main/assets/anki-languages.json",import.meta.url)).then(r => r.json());
            reviewed = review(data.mappings,data.selected,profiles,(done,total) => self.postMessage({done,total}),data.family,data.course);
            result = summary(reviewed);
        }
        self.postMessage({result,facts});
    } catch (e) { self.postMessage({error:e.code || e.message,name:e.name,facts}); }
};
