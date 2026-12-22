import {readAnki} from "./anki/anki-reader.js";
import {mapNotes,cleanField,suggestType} from "./anki/anki-text.js";
import {AnkiLanguages} from "./anki/anki-language.js";

import {compare,fieldsOf} from "./import-review.js";
let source, detector, reviewed;
export async function describe(file,name,options,history = {}) {
    if (file.size > 64*1024*1024) throw Error("limit");
    const bytes = new Uint8Array(await file.arrayBuffer());
    if (!/\.(apkg|colpkg|tsv|csv|txt)$/i.test(name)) {
        const zip = bytes[0] === 80 && bytes[1] === 75;
        if (!zip && bytes.includes(0)) throw Error("unsupportedFormat");
        name = zip ? "source.apkg" : "source.txt";
    }
    source = await readAnki(name,bytes,options);
    const types = [], sections = new Map(), first = new Map();
    for (const n of source.notes) {
        if (!n.oversized && !first.has(n.notetypeId)) first.set(n.notetypeId,n);
        for (const s of n.sections) sections.set(s.id,s.name);
    }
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
        const note = first.get(type.id);
        types.push({...type,mapping,sample:(note?.fields ?? []).map(s => cleanField(s,source.html).slice(0,100))});
    }
    return {types,sections:[...sections],text:/\.(csv|tsv|txt)$/i.test(name)};
}

export function sectionSamples(selected) {
    const ids = new Set(selected), samples = Object.create(null);
    for (const n of source.notes) {
        if (!n.oversized && !Object.hasOwn(samples,n.notetypeId) && n.sections.some(s => ids.has(s.id)))
            samples[n.notetypeId] = n.fields.map(s => cleanField(s,source.html).slice(0,100));
    }
    return samples;
}

export function summary(reviewed,family) {
    const {preview,names,guess} = reviewed;
    const groups = new Map();
    for (const c of preview.cards) {
        if (!groups.has(c.notetypeId)) groups.set(c.notetypeId,{id:c.notetypeId,count:0,samples:[]});
        const g = groups.get(c.notetypeId);
        if (++g.count <= 3) g.samples.push(fieldsOf(c).filter(Boolean).map(s => s.slice(0,160)).join(" — "));
    }
    return {count:preview.cards.length,skipped:preview.skipped,groups:[...groups.values()],names,guess,
        comparison:compare(family,preview,names)};
}
export function review(mappings,selected,profiles,progress) {
    const ids = new Set(selected);
    const notes = source.notes.filter(n => Object.hasOwn(mappings,n.notetypeId)).map(n =>
        ({...n,sections:n.sections.filter(s => ids.has(s.id))})).filter(n => n.sections.length);
    const preview = mapNotes({...source,notes},mappings,{},progress);
    const names = Object.create(null), hints = [[],[]];
    const samples = new Map();
    for (const note of notes) {
        if (!samples.has(note.notetypeId)) samples.set(note.notetypeId,[]);
        const group = samples.get(note.notetypeId);
        if (group.length < 200) group.push(note);
    }
    for (const [type,sample] of samples) {
        const fields = source.types[type].fields, map = mappings[type];
        names[type] = ["word","meaning","example","exampleTranslation","note"].map(role => {
            const i = map[role], label = fields[i];
            return label && fields.indexOf(label) === fields.lastIndexOf(label) ? label : null;
        });
        for (const [side,idx] of [map.word,map.meaning].entries()) {
            const field = fields[idx];
            hints[side].push(field,source.hints?.[type]?.[field] ?? "");
            if (source.html) for (const n of sample) {
                const lang = /<[a-z][^<>]*?\s(?:xml:)?lang\s*=\s*["']?([a-z]{2,8})\b/i.exec(n.fields[idx] ?? "");
                if (lang) hints[side].push(lang[1]);
            }
        }
    }
    detector ??= new AnkiLanguages(profiles);
    return {preview,names,guess:detector.pair(preview.cards,{learnedHint:hints[0].join(" "),translationHint:hints[1].join(" ")})};
}

if (typeof WorkerGlobalScope !== "undefined" && self instanceof WorkerGlobalScope) self.onmessage = async ({data}) => {
    try {
        let result;
        if (data.file) result = await describe(data.file,data.name,data.options,data.history);
        else if (data.page !== undefined) result = reviewed.preview.cards.slice(data.page,data.page+256);
        else if (data.samples) result = sectionSamples(data.samples);
        else {
            const profiles = detector ? null : await fetch(new URL("../../app/app/src/main/assets/anki-languages.json",import.meta.url)).then(r => r.json());
            reviewed = review(data.mappings,data.selected,profiles,(done,total) => self.postMessage({done,total}));
            result = summary(reviewed,data.family);
        }
        self.postMessage({result});
    } catch (e) { self.postMessage({error:e.code || e.message}); }
};
