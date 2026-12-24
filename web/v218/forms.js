// The forms of a Serbian noun, made from its card when they are shown: the gender, the word and
// the stems its "forms" gives (gen. посла, pl. послови). Words the rules get wrong come ready
// from assets/forms.json. Ported to data/Forms.kt and ReciCore's Forms.swift; tests/forms.json
// keeps the three in step.

import { strip } from "./data.js";

export const CASES = ["nom", "gen", "dat", "acc", "voc", "ins", "loc"];

const VOWELS = "аеиоуАЕИОУ";
const SOFT = "јљњћђчџшжц";
const VELAR = { к: "ц", г: "з", х: "с" };
const PALATAL = { к: "ч", г: "ж", х: "ш", ц: "ч" };
const VOICELESS = { б: "п", з: "с" };
// The instrumental of ствар, ноћ, смрт, мисао: стварју, ноћу, смрћу, мишљу.
const JOTATED = [["ст", "шћ"], ["сл", "шљ"], ["сн", "шњ"], ["т", "ћ"], ["д", "ђ"], ["л", "љ"], ["н", "њ"]];
const TAGS = {
    ген: "gen", gen: "gen", мн: "pl", pl: "pl", ед: "sg", sg: "sg", дат: "dat", dat: "dat",
    вин: "acc", acc: "acc", твор: "ins", instr: "ins", зв: "voc", вок: "voc",
    зват: "voc", voc: "voc", нескл: "indecl", неизм: "indecl", "не склоняется": "indecl", "не мења се": "indecl",
    indecl: "indecl", зб: "coll", собир: "coll", coll: "coll", collective: "coll",
    м: "m", m: "m", ж: "f", f: "f", ср: "n", n: "n", р: "gender",
};

const last = s => s.at(-1);
const isVowel = ch => VOWELS.includes(ch);
// Vowels and the р that makes a syllable of its own (прст, врба).
const vocalic = (s, i) => isVowel(s[i]) || (s[i] === "р" && !isVowel(s[i - 1] ?? "а") && !isVowel(s[i + 1] ?? "а"));
const syllables = s => [...s].filter((_, i) => vocalic(s, i)).length;

// к, г, х before -и: јунак -> јунаци; т and д go before the ц: тренутак -> тренуци.
function sibilarized(stem) {
    if (!VELAR[last(stem)]) return stem;
    const s = stem.slice(0, -1);
    return (/[тд]$/.test(s) && last(stem) === "к" ? s.slice(0, -1) : s) + VELAR[last(stem)];
}

// Two consonants close the stem and a vowel stands before them: девојк, but not дн or брд.
function cluster(stem) {
    const n = stem.length;
    return n > 2 && !isVowel(stem[n - 1]) && !isVowel(stem[n - 2]) && !vocalic(stem, n - 2)
        && [...stem.slice(0, -2)].some((_, i) => vocalic(stem, i));
}

const inserted = stem => stem.slice(0, -1) + "а" + last(stem) + "а";
// Clusters that take no а between them in the gen. pl.: звезда, пошта, гошћа, грожђе.
const SPIRANT = /(ст|зд|шт|жд|шћ|жђ|шц)$/;
// The clusters other than one before к that take the а too: трешања, песама, молитава.
const INSERTED = /(гњ|шњ|см|чм|[^р]в)$/;

// The stems a card's "forms" gives, by the tags before each: "{ген}. посла; {мн}. послови" or, in
// the English deck, "gen. посла; pl. послови". A gen. after a pl. in the same part is the gen. pl.
// A bracket with a word is a part of its own, (gen. чварака); one with labels only, (f.) or
// ({собир}.), tells about the word before it and is dropped.
export function hints(forms) {
    const out = {};
    const parts = strip(forms ?? "").replace(/\(([^)]*)\)/g, (_, inner) => (/\p{Script=Cyrillic}/u.test(inner.replace(/\{[^}]*\}/g, "")) ? `;${inner};` : ""));
    for (const part of parts.split(";")) {
        let plural = false;
        for (const piece of part.split(/,(?=\s*(?:\{|[a-z]+\.))/)) {
            const tags = [];
            let rest = piece.trim();
            for (let m; (m = rest.match(/^(?:\{([^}]+)\}|([a-z]+|не мења се))\.?\s*(?:\/\s*)?/)) && TAGS[m[1] ?? m[2]];) {
                tags.push(TAGS[m[1] ?? m[2]]);
                rest = rest.slice(m[0].length);
            }
            if (!tags.length) continue;
            if (tags.includes("indecl")) out.indecl = true;
            if (tags.includes("pl")) plural = true;
            const words = rest.split(/[,/]/).map(s => s.trim()).filter(s => /^\p{L}+$/u.test(s) && s !== "only");
            const key = tags.includes("gen") && plural ? "genPl" : tags.includes("pl") ? "pl" : tags[0];
            if (!words.length) {
                // {мн}. alone: a plural word, {ж}. {р}. {мн}. with its gender; {зб}. or {ед}. {ч}.
                // (sg. only): no plural.
                if (key === "pl") out.bare = true;
                if (key === "coll" || key === "sg") out.sgOnly = true;
                const g = tags.find(t => ["m", "f", "n"].includes(t));
                if (g) out.gender ??= g;
                continue;
            }
            if (["coll", "m", "f", "n", "gender", "indecl"].includes(key)) continue;
            for (const t of tags.includes("acc") && key !== "acc" ? [key, "acc"] : [key]) out[t] ??= words;
        }
    }
    return out;
}

// A row of the ready tables: the seven cases in CASES order, variants joined by "/".
const row = s => Object.fromEntries(s.split(" ").map((f, i) => [CASES[i], f.split("/")]));

function gender(gram) {
    const g = gram.replace(/мн|pl|[.\s]/g, "");
    if (/^(м|m)/.test(g)) return "m";
    if (/^(ж|f)/.test(g)) return "f";
    if (/^(ср|n)/.test(g)) return "n";
    return null;
}

// A masculine without a gen. on its card: посао -> посл, пепео -> пепел, радио -> радиј, and the
// fleeting а of -ац and -изам (странац -> странц, врабац -> врапц, читалац -> читаоц).
function masculineStem(nom, data) {
    if (/ао$/.test(nom)) return nom.slice(0, -2) + "л";
    if (/ео$/.test(nom)) return nom.slice(0, -1) + "л";
    if (/ио$/.test(nom)) return nom.slice(0, -1) + "ј";
    if (isVowel(last(nom))) return null;
    const fleeting = data.fleeting.includes(nom)
        || (/[^аеиоу]ац$/.test(nom) && syllables(nom) > 1) || /[аи]зам$/.test(nom);
    if (!fleeting) return nom;
    const before = nom.at(-3), end = last(nom);
    const moved = before === "л" ? "о" : "кцчћтпсшфх".includes(end) && VOICELESS[before] ? VOICELESS[before] : before;
    return nom.slice(0, -3) + moved + end;
}

// бог -> боже, писац -> пишче; посао -> после, but ауто stays; Енглезу; лекару and лекаре. Where
// the change would lose a т or ч of the stem, the vocative is the nominative: патак, хрчак.
function masculineVocative(stem, nom) {
    const ch = last(stem);
    if (isVowel(last(nom))) return [last(stem) === "л" && stem !== nom.slice(0, -1) ? stem + "е" : nom];
    if (PALATAL[ch]) {
        const s = stem.slice(0, -1);
        if ("тч".includes(last(s))) return [nom];
        return [(last(s) === "с" ? s.slice(0, -1) + "ш" : s) + PALATAL[ch] + "е"];
    }
    if (SOFT.includes(ch) || /^\p{Lu}.*(ез|уз)$/u.test(nom)) return [stem + "у"];
    if (/ар$/.test(stem) && syllables(stem) > 1) return [stem + "у", stem + "е"];
    if (/[еи]р$/.test(stem) && syllables(stem) > 1) return [stem + "у"];
    return [stem + "е"];
}

// -ом after a hard consonant, -ем after a soft one but -ом again after е (месецом, јежом) and on
// a ц that keeps no fleeting а (блицом, плацом, but мудрацем); радио -> радиом.
function masculineInstrumental(stem, nom, data) {
    if (/ио$/.test(nom)) return nom + "м";
    if (!SOFT.includes(last(stem))) return stem + "ом";
    const c = last(stem) === "ц" && (!/ац$/.test(stem) || data.hardC.includes(nom));
    if (stem === nom && ((stem.at(-2) === "е" && !/тељ$/.test(stem)) || c)) return stem + "ом";
    return stem + "ем";
}

function masculine(nom, h, animate, data) {
    const gen = h.gen?.[0];
    if (gen && !gen.endsWith("а")) return null;
    const stem = gen ? gen.slice(0, -1) : masculineStem(nom, data);
    if (!stem) return null;
    const sg = {
        nom: [nom], gen: [stem + "а"], dat: [stem + "у"], acc: [animate ? stem + "а" : nom],
        voc: h.voc ?? masculineVocative(stem, nom), ins: h.ins ?? [masculineInstrumental(stem, nom, data)],
        loc: [stem + "у"],
    };
    let base;
    const pl = h.pl?.[0];
    if (pl?.endsWith("а") && isVowel(last(nom))) {
        // евро, евра: the plural of a loanword in -о, declined and agreeing as a neuter one.
        const p = pl.slice(0, -1);
        const plural = { nom: [pl], gen: h.genPl ?? [pl], dat: [p + "има"], acc: [pl], voc: [pl], ins: [p + "има"], loc: [p + "има"] };
        return { sg, pl: plural, agree: { pl: "n.pl" } };
    }
    if (pl) {
        if (!pl.endsWith("и")) {
            const o = otherPlural(pl);
            return o ? { sg, pl: o.pl, agree: { pl: o.agree }, collective: o.collective } : { sg, pl: null };
        }
        const p = pl.slice(0, -1);
        base = p === sibilarized(stem) ? stem : p;
    } else if (/[^аеи]о$/.test(nom)) {
        // авокадо, танго: some loanwords in -о make the plural in -а, others in -и.
        return { sg, pl: null };
    } else if (/анин$/.test(nom)) {
        base = stem.slice(0, -2);
    } else if (syllables(nom) === 1 || /ао$/.test(nom) ? !data.noOv.includes(nom) : data.ov.includes(nom)) {
        base = SOFT.includes(last(stem)) ? (data.hardC.includes(nom) ? stem : stem.replace(/ц$/, "ч")) + "ев" : stem + "ов";
    } else {
        base = stem;
    }
    // момак, момка: the gen. pl. brings the а back, момака; агент -> агената.
    const fleeting = base === stem && stem !== nom && !isVowel(last(nom));
    const genPl = fleeting ? nom + "а" : base === stem && /(нт|кт|пт|ерт)$/.test(base) ? inserted(base) : base + "а";
    const many = sibilarized(base);
    return {
        sg,
        pl: {
            nom: [many + "и"], gen: h.genPl ?? [genPl], dat: [many + "има"], acc: [base + "е"], voc: [many + "и"],
            ins: [many + "има"], loc: [many + "има"],
        },
    };
}

// Gen. pl. of a feminine in -а: кућа; after two consonants an а goes between them before к
// (тачака, but наркоманки of a woman), in гњ, шњ, см, чм and before в (молитава, but
// конзерви), elsewhere -и (вожњи, лампи); after -дб- both примедаба and примедби. The words
// against it (сестара, оставки) are in "cells" of forms.json.
function feminineGenPl(stem, person) {
    if (/[дџ]б$/.test(stem)) return [inserted(stem), stem + "и"];
    if (!cluster(stem) || SPIRANT.test(stem)) return [stem + "а"];
    const a = (/к$/.test(stem) && !person) || INSERTED.test(stem);
    return [a ? inserted(stem) : stem + "и"];
}

// Dat. and loc. sg.: девојци, књизи; but мачки, тезги, психи, тетки, and a living being in -ка
// (новинарки, баки) unless it is in sibAnimate (мајци); приповеци and приповетки.
function aDative(nom, stem, animate, data) {
    const living = animate && /к$/.test(stem) && !data.sibAnimate.includes(nom);
    if (/тк$/.test(stem) && syllables(nom) > 2 && !living) return [sibilarized(stem) + "и", stem + "и"];
    const keep = /([чћцт]к|зг|сх)$/.test(stem) || living;
    return [(keep ? stem : sibilarized(stem)) + "и"];
}

function aDeclension(nom, h, masc, animate, data) {
    const stem = nom.slice(0, -1);
    const dat = h.dat ?? aDative(nom, stem, animate, data);
    // -ице for a woman (учитељице), -ицо for one said of men and women alike (кукавицо).
    const ica = /ица$/.test(nom) && syllables(nom) > 2 && !data.vocIco.includes(nom);
    const voc = stem + (!masc && ica ? data.rules.vocIca : "о");
    return {
        sg: {
            nom: [nom], gen: [stem + "е"], dat, acc: h.acc ?? [stem + "у"],
            voc: h.voc ?? [voc], ins: h.ins ?? [stem + "ом"], loc: dat,
        },
        pl: {
            nom: [stem + "е"], gen: h.genPl ?? feminineGenPl(stem, animate), dat: [stem + "ама"],
            acc: [stem + "е"], voc: [stem + "е"], ins: [stem + "ама"], loc: [stem + "ама"],
        },
    };
}

function jotated(stem) {
    const [from, to] = JOTATED.find(([a]) => stem.endsWith(a)) ?? ["", ""];
    if (from) return stem.slice(0, -from.length) + to + "у";
    if ("пбвмф".includes(last(stem))) return stem + "љу";
    if ("ћђљњ".includes(last(stem))) return stem + "у";
    return stem + "ју";
}

// ствар, мисао (мисли), со (соли): the i-declension.
function iDeclension(nom, h) {
    const gen = h.gen?.[0];
    const stem = gen ? gen.slice(0, -1) : /ао$/.test(nom) ? nom.slice(0, -2) + "л" : nom;
    return {
        sg: {
            nom: [nom], gen: [stem + "и"], dat: [stem + "и"], acc: [nom], voc: [stem + "и"],
            ins: h.ins ?? [jotated(stem)], loc: [stem + "и"],
        },
        pl: {
            nom: [stem + "и"], gen: h.genPl ?? [stem + "и"], dat: [stem + "има"], acc: [stem + "и"],
            voc: [stem + "и"], ins: [stem + "има"], loc: [stem + "има"],
        },
    };
}

// The plural a card gives that is another word, declined as itself: телад as a feminine on a
// consonant, камење and дрвеће as a neuter in the singular, мачићи as a masculine plural. The first
// two are collective nouns; collective says so.
function otherPlural(pl) {
    const s = pl.slice(0, -1);
    if (/ад$/.test(pl)) return { pl: iDeclension(pl, {}).sg, agree: "f", collective: true };
    if (/[^аеиоу]е$/.test(pl)) {
        return { pl: { nom: [pl], gen: [s + "а"], dat: [s + "у"], acc: [pl], voc: [pl], ins: [s + "ем"], loc: [s + "у"] }, agree: "n", collective: true };
    }
    if (/ићи$/.test(pl)) return { pl: { nom: [pl], gen: [s + "а"], dat: [s + "има"], acc: [s + "е"], voc: [pl], ins: [s + "има"], loc: [s + "има"] }, agree: "m.pl" };
    return null;
}

// писмо -> писама, друштво -> друштава, but место -> места, поље -> поља.
function neuterGenPl(stem) {
    return [cluster(stem) && !SPIRANT.test(stem) && !/[јљњ]$/.test(stem) ? inserted(stem) : stem + "а"];
}

const EXTENDED = ["време", "име", "раме", "семе", "племе", "виме", "бреме", "теме"];

// село, поље, време (времена); теле (телета) and маче with the plural of another word, телад,
// мачићи.
function neuter(nom, h) {
    const gen = h.gen?.[0];
    if (gen && !gen.endsWith("а")) return null;
    if (!/[ое]$/.test(nom)) return null;
    const pl = h.pl?.[0];
    const other = pl && !pl.endsWith("а") ? otherPlural(pl) : null;
    const stem = gen ? gen.slice(0, -1)
        : EXTENDED.some(e => nom.endsWith(e)) ? nom.slice(0, -1) + "ен" : other ? nom.slice(0, -1) + "ет" : nom.slice(0, -1);
    const extended = stem.length > nom.length - 1;
    const sg = {
        nom: [nom], gen: [stem + "а"], dat: [stem + "у"], acc: [nom], voc: [nom],
        ins: [stem + (!extended && nom.endsWith("е") ? "ем" : "ом")], loc: [stem + "у"],
    };
    if (other) return { sg, pl: other.pl, agree: { pl: other.agree }, collective: other.collective };
    if (pl ? !pl.endsWith("а") : stem.endsWith("ет") && extended) return { sg, pl: null };
    const many = pl ? pl.slice(0, -1) : stem;
    return {
        sg,
        pl: {
            nom: [many + "а"], gen: h.genPl ?? neuterGenPl(many), dat: [many + "има"], acc: [many + "а"], voc: [many + "а"],
            ins: [many + "има"], loc: [many + "има"],
        },
    };
}

// Pluralia tantum: новине, врата, сватови, груди. The gender comes from the card or, failing
// that, from the ending; a plural in -и with the same gen. is a feminine one (чини).
function pluralOnly(nom, h, g) {
    const genPl = h.genPl ?? h.gen;
    const stem = nom.slice(0, -1);
    const gender = g ?? h.gender ?? (nom.endsWith("и") && genPl?.[0] === nom ? "f" : { и: "m", е: "f", а: "n" }[last(nom)]);
    const pl = (gen, obl, acc) => ({ gender, pl: { nom: [nom], gen, dat: [obl], acc: [acc], voc: [nom], ins: [obl], loc: [obl] } });
    if (gender === "f" && nom.endsWith("е")) return pl(genPl ?? feminineGenPl(stem), stem + "ама", nom);
    if (gender === "f" && nom.endsWith("и")) return pl(genPl ?? [nom], stem + "има", nom);
    if (gender === "n" && nom.endsWith("а")) return pl(genPl ?? neuterGenPl(stem), stem + "има", nom);
    if (gender !== "m" || !nom.endsWith("и") || (!genPl && "цзс".includes(last(stem)))) return null;
    if (!genPl) return pl([stem + "а"], stem + "има", stem + "е");
    // The gen. shows the stem the nominative sibilarized: чварци, чварака -> чварке; подаци,
    // података -> податке.
    const back = genPl[0].slice(0, -1).replace(/([^аеиоу])а([кгх])$/, "$1$2");
    return pl(genPl, stem + "има", (VELAR[last(back)] === last(stem) ? back : stem) + "е");
}

// нов agreeing with the noun in each cell: новог брата but нови град.
function agreement(p, animate, data) {
    const adj = (key, anim) => {
        const r = row(data.agree[key]);
        if (anim) r.acc = r.gen;
        return r;
    };
    return {
        sgAdj: p.sg ? adj(p.agree?.sg ?? p.gender, p.gender === "m" && animate) : null,
        plAdj: p.pl ? adj(p.agree?.pl ?? p.gender + ".pl", false) : null,
    };
}

// 1 кућа, 2-4 куће, 5 кућа: after 2-4 the form of the gen. sg. (града, куће, the nom. pl. of a
// feminine too); men named by a masculine in -а take двојица, тројица, четворица and the gen. pl.
// (двојица судија). A collective plural is counted with двоје, петоро: no forms here.
function counting(p) {
    if (!p.sg || !p.pl || p.pluralCollective) return null;
    const few = p.collective ? p.pl.gen : p.sg.gen;
    return { one: p.sg.nom[0], few: few[0], many: p.pl.gen[0], collective: !!p.collective };
}

function generated(w, nom, animate, data) {
    const h = hints(w.forms);
    // божић, gen. Божића: the forms follow the case of the word.
    const lower = nom[0] === nom[0].toLowerCase();
    for (const k in h) if (Array.isArray(h[k])) h[k] = h[k].map(f => (lower ? f[0].toLowerCase() + f.slice(1) : f));
    if (h.indecl) return null;
    const g = gender(w.gram);
    const plural = /(мн|pl)\.?$/.test(w.gram.trim()) || !g || (!h.sgOnly && (h.sg || (g === "f" && nom.endsWith("е"))
        || (g === "m" && nom.endsWith("и") && (h.bare || (h.genPl && !h.pl)))));
    if (plural) {
        // близанци, sg. близанац: the plural of the singular, when it gives this word.
        const one = h.sg && generated({ cyr: h.sg[0], gram: { и: "m", е: "f", а: "n" }[last(nom)] ?? "", forms: "" }, h.sg[0], animate, data);
        if (one?.pl?.nom[0] === nom) return { ...one, sg: null };
        const q = pluralOnly(nom, h, g);
        return q && { gender: q.gender, sg: null, pl: q.pl };
    }
    if (g === "m" && (nom.endsWith("а") || h.gen?.[0]?.endsWith("е"))) {
        // тата, судија: declined as a feminine, agreeing as a masculine in the singular; туриста
        // has the plural of a masculine, туристи.
        const r = aDeclension(nom, h, true, animate, data);
        const p = h.pl?.[0]?.endsWith("и") && h.pl[0].slice(0, -1);
        const pl = p ? { nom: [p + "и"], gen: [p + "а"], dat: [p + "има"], acc: [p + "е"], voc: [p + "и"], ins: [p + "има"], loc: [p + "има"] } : r.pl;
        return { gender: "m", agree: { sg: "m", pl: p ? "m.pl" : data.rules.aPluralAgree }, collective: animate && !data.notPersons.includes(nom), sg: r.sg, pl };
    }
    const r = g === "m" ? masculine(nom, h, animate, data)
        : g === "f" ? (nom.endsWith("а") ? aDeclension(nom, h, false, animate, data) : iDeclension(nom, h)) : neuter(nom, h);
    if (!r) return null;
    const pl = h.sgOnly || data.sgOnly.includes(nom) ? null : r.pl;
    return { gender: g, agree: r.agree, pluralCollective: !!(pl && r.collective), sg: r.sg, pl };
}

// The paradigm of a noun card, or null where the rules cannot be trusted: an indeclinable, a
// noun declined as an adjective (дежурни), a word of two, an ending the rules do not know. An
// irregular word names its special cell (nom.pl of брат: браћа).
// The card says whether the noun names a living being: only such a noun is called, so only it
// gets a vocative, and the few others people are called by (душо, народе) in vocAlways.
export function nounForms(w, data) {
    if (w.pos !== "noun") return null;
    const nom = strip(w.cyr);
    if (!/^\p{L}+$/u.test(nom)) return null;
    const animate = !!w.anim;
    const ready = data.irregular[nom];
    const p = ready
        ? {
            gender: ready.gender, irregular: ready.mark !== false, special: ready.special ?? null,
            sg: ready.sg ? row(ready.sg) : null, pl: ready.pl ? row(ready.pl) : null, agree: ready.agree,
        }
        : generated(w, nom, animate, data);
    if (!p) return null;
    for (const [cell, f] of Object.entries(data.cells[nom] ?? {})) {
        const [c, num] = cell.split(".");
        if (p[num]) p[num][c] = f.split("/");
    }
    const out = {
        gender: p.gender, animate, irregular: !!p.irregular, special: p.special ?? null, pluralCollective: !!p.pluralCollective,
        sg: p.sg, pl: p.pl, ...agreement(p, animate, data), count: counting(p),
    };
    if (!animate && !data.vocAlways.includes(nom)) for (const r of [out.sg, out.pl, out.sgAdj, out.plAdj]) if (r) r.voc = [];
    return out;
}

// The rows of the table a card shows: each case with its question and, in each number, the word
// that typically governs the case, нов and the noun (без нове куће, у новој кући, о новом брату,
// новом оловком but са новим братом); a living being has its own question and word where the
// case gives them. No vocative row where the noun has none. A number the noun lacks is null.
export function nounTable(p, data) {
    const rows = [];
    for (const c of CASES) {
        const meta = data.cases[c];
        const before = p.animate ? meta.living ?? meta.with : meta.with;
        const phrase = (forms, adj) => (forms && forms[c].length ? { before, adj: adj[c][0], noun: forms[c].join(" / ") } : null);
        const sg = phrase(p.sg, p.sgAdj), pl = phrase(p.pl, p.plAdj);
        if (sg || pl) rows.push({ case: c, question: p.animate ? meta.qLiving ?? meta.q : meta.q, sg, pl });
    }
    return rows;
}

// The adjective: the card gives the feminine and the neuter first, "нова, ново"; labelled forms
// may follow ("{сравн}. бољи", "{одр}. нови"), and an indeclinable has a label alone ("{неизм}.").
// null for a card without the pair.
export function adjHints(forms) {
    const pair = strip(forms ?? "").replace(/[{}]/g, "").split(";")[0].trim().match(/^(\p{L}+), (\p{L}+)$/u);
    return pair ? { fem: pair[1], neut: pair[2] } : null;
}

// The endings of the definite declension after the stem (Klajn 6.3, table 9), in CASES order,
// variants joined by "/": новог/новога, новом/новоме; after a soft consonant врућег/врућега,
// врућем/врућему. The plural dat., ins. and loc. -има is said only without a noun: not shown.
const ADJ_ENDINGS = {
    hard: { m: "и ог/ога ом/оме и и им ом/оме", n: "о ог/ога ом/оме о о им ом/оме" },
    soft: { m: "и ег/ега ем/ему и и им ем/ему", n: "е ег/ега ем/ему е е им ем/ему" },
    f: "а е ој у а ом ој",
    pl: { m: "и их им е и им им", n: "а их им а а им им", f: "е их им е е им им" },
};

const declined = (stem, endings) => Object.fromEntries(endings.split(" ").map((e, i) => [CASES[i], e.split("/").map(x => stem + x)]));

// новији -> новије: the neuter of a comparative, and the comparative of an adverb (Klajn 10.6).
const neuterOf = comp => comp.slice(0, -1) + "е";

// The forms of an adjective card, or null where the rules cannot be trusted: a card without its
// feminine and neuter (an indeclinable, a word only of the feminine as трудна), a word in noTable.
// The cases are those of the definite aspect, which alone is declined today; the indefinite one
// is left only in the nom. sg. m. (and the acc. of a lifeless noun): short, "град је нов"
// (Klajn 6.3.2). An adjective in -и has only the definite aspect (енглески, мали), a possessive
// one only the indefinite nominative (мамин, but маминог). sg.m.acc is that of a lifeless noun;
// accLiving that of a living being, the genitive.
// Comparison: the comp list or the stem + -ији, the superlative with нај-; none for a possessive,
// an adjective in noComp or one only definite unless comp names it. The adverb (Klajn 10.3) does
// not follow the comparison: it is the neuter of an adjective with a short form (брзо, јавно)
// unless noAdverb names it (златан); of one only definite, it is there only where the adverb list
// names it, the masculine of one in -ски, -чки, -шки (енглески), else the neuter (лево, мало).
// The adverb is compared where both it and the adjective are, with the comparative's neuter
// (брже, мање; Klajn 10.6).
export function adjForms(w, data) {
    if (w.pos !== "adj") return null;
    const lemma = strip(w.cyr);
    const h = adjHints(w.forms);
    if (!/^\p{L}+$/u.test(lemma) || !h?.fem.endsWith("а") || data.noTable.includes(lemma)) return null;
    const stem = h.fem.slice(0, -1);
    const soft = h.neut.endsWith("е");
    if (h.neut !== stem + (soft ? "е" : "о")) return null;
    const definiteOnly = lemma.endsWith("и");
    if (definiteOnly && lemma !== stem + "и") return null;
    const possessive = data.possessive.includes(lemma);
    const short = definiteOnly ? data.short[lemma] ?? null : lemma;
    const long = possessive ? null : stem + "и";
    const e = soft ? ADJ_ENDINGS.soft : ADJ_ENDINGS.hard;
    const m = declined(stem, e.m);
    if (possessive) m.nom = m.acc = m.voc = [lemma];
    const sg = { m, n: declined(stem, e.n), f: declined(stem, ADJ_ENDINGS.f) };
    const pl = Object.fromEntries(["m", "n", "f"].map(g => [g, declined(stem, ADJ_ENDINGS.pl[g])]));
    const listed = data.comp[lemma]?.[0].split("/");
    const comp = listed ?? (possessive || definiteOnly || data.noComp.includes(lemma) ? null : [stem + "ији"]);
    const adverb = possessive ? null
        : definiteOnly ? (data.adverb.includes(lemma) ? [/(ски|чки|шки)$/.test(lemma) ? lemma : h.neut] : null)
        : data.noAdverb.includes(lemma) ? null : [h.neut];
    return {
        short, long, possessive, sg, accLiving: m.gen, pl,
        comp, sup: comp && comp.map(c => "нај" + c),
        adverb, adverbComp: adverb && comp && comp.map(neuterOf),
    };
}

// The verb: the card gives the 1st person sg. and the 3rd pl. of the present first, "радим, раде"
// (with се after each of a reflexive verb). A verb said only in the 3rd person gives that, labelled
// before or after ("3 {л}. боли, боле", "цури, цуре (3 {л}.)") or not at all ("деси се"). Labelled
// forms may follow: the l-participle "{прош}. рекао" ("past рекао" in the English deck). sg1 is
// null for a verb only of the 3rd person, which gives sg3 instead; a verb said with a dative
// pronoun (свиђа ми се) gives nothing.
export function verbHints(forms) {
    const parts = strip(forms ?? "").replace(/[{}]/g, "").split(";").map(s => s.trim());
    const first = parts[0].replace(/^(3 л\.|3rd pers\.|безл\.:|impers\.:)\s*/, "").replace(/\s*\([^)]*\)/g, "").trim();
    const words = first.split(",").map(s => s.trim().replace(/\s+се$/, ""));
    const lp = parts.slice(1).map(p => p.match(/^(?:прош\.|past)\s+(\p{L}+)(?:\s+се)?$/u)?.[1]).find(Boolean) ?? null;
    const one = s => (s && /^\p{L}+$/u.test(s) ? s : null);
    if (words.length === 2 && /м$/.test(words[0])) return one(words[0]) && one(words[1]) ? { sg1: words[0], pl3: words[1], sg3: null, lp } : null;
    // деси се; боли, боле; захладни, захладнело је: the 3rd sg. ends in a vowel (могу, хоћу and
    // свиђа ми are none), and a second form is the 3rd pl. only as one word of the present, not the
    // past.
    const pl3 = one(words[1]) && !/о$/.test(words[1]) ? words[1] : null;
    return one(words[0]) && /[аеи]$/.test(words[0]) ? { sg1: null, pl3, sg3: words[0], lp } : null;
}

const PERSONS = 6;
const SPLIT = s => s.split(",").map(c => (c.trim() === "-" ? [] : c.trim().split("/")));
const PALATAL_AOR = { к: "ч", г: "ж", х: "ш" };
const SIBILANT_IMP = { к: "ц", г: "з", х: "с" };

// The stem of the past and the aorist of a verb in -сти or -ћи: the 3rd pl. without -у, and
// without the н of -нем (падну -> пад, стигну -> стиг; Klajn 9.6.2.1, 9.8.1).
function consonantStem(pl3, sg1) {
    let b = pl3.slice(0, -1);
    if (b.endsWith("н") && sg1?.endsWith("нем")) b = b.slice(0, -1);
    return b;
}

// The l-participle from its stem: -о after a vowel or the р that makes a syllable (умр-о), -ао
// after a consonant, and бо of бости (*бо-о); the other genders and numbers with -ла, -ло, -ли,
// -ле, -ла (Klajn 9.8.1, 9.11.2.1).
function participle(stem) {
    const m = isVowel(last(stem)) ? (last(stem) === "о" ? stem : stem + "о") : /[^аеиоу]р$/.test(stem) ? stem + "о" : stem + "ао";
    return [m, stem + "ла", stem + "ло", stem + "ли", stem + "ле", stem + "ла"];
}

// The stems of the l-participle (Klajn 9.8.1): the infinitive without -ти where a vowel ends it
// (писа-о, виде-о, but умре -> умр-о where the present has -рем); otherwise the 3rd pl. without -у
// and without the т or д before it (плет-у -> пле-о, пад-ну -> па-о), but -раст-ао, -рас-ла.
function lpStems(inf, sg1, pl3, data) {
    const listed = data.lp[inf]?.[0];
    if (listed) return listed.split("/").map(s => [s, s]);
    if (/[аеиоу]ти$/.test(inf)) {
        const b = inf.slice(0, -2);
        return [sg1.endsWith("рем") && b.endsWith("ре") ? [b.slice(0, -1), b.slice(0, -1)] : [b, b]];
    }
    if (!/(сти|ћи)$/.test(inf) || !pl3) return null;
    if (/раст$/.test(pl3.slice(0, -1))) return [[pl3.slice(0, -1), pl3.slice(0, -2)]];
    const b = consonantStem(pl3, sg1);
    const s = /[дт]$/.test(b) ? b.slice(0, -1) : b;
    return [[s, s]];
}

// The aorist (Klajn 9.6.2): a stem on a vowel takes -х, -, -, -смо, -сте, -ше (урадих, уради);
// one on a consonant, of a verb in -сти or -ћи, -ох, -е, -е, -осмо, -осте, -оше with к, г, х
// turned to ч, ж, ш before -е (рекох, рече; стигох, стиже).
function aorist(stem) {
    if (isVowel(last(stem))) return ["х", "", "", "смо", "сте", "ше"].map(e => stem + e);
    const pal = stem.slice(0, -1) + (PALATAL_AOR[last(stem)] ?? last(stem)) + "е";
    return [stem + "ох", pal, pal, stem + "осмо", stem + "осте", stem + "оше"];
}

function aoristStems(inf, sg1, pl3, data) {
    const listed = data.aor[inf]?.[0];
    if (listed) return listed.split("/");
    if (/[аеиоу]ти$/.test(inf)) return [inf.slice(0, -2)];
    if (/(сти|ћи)$/.test(inf) && pl3) return [consonantStem(pl3, sg1)];
    return null;
}

// The imperative from the 3rd pl. (Klajn 9.5.1): -ју or -је (always after a vowel) give -ј
// (чекају -> чекај, броје -> број), all others the stem with -и (пишу -> пиши, мисле -> мисли), and
// a 3rd pl. in -у turns к, г, х to ц, з, с (пеку -> пеци; Klajn 9.5.1.1), but пишке -> пишки. The
// list gives the ones the length of a vowel decides (гаје -> гаји) and the double ones (седи,
// седни).
function imperative(inf, pl3, data) {
    const listed = data.imperative[inf]?.[0];
    const two = listed ? listed.split("/")
        : /ј[уе]$/.test(pl3) ? [pl3.slice(0, -1)]
        : [pl3.slice(0, -2) + (pl3.endsWith("у") ? SIBILANT_IMP[pl3.at(-2)] ?? pl3.at(-2) : pl3.at(-2)) + "и"];
    return [two, two.map(f => f + "мо"), two.map(f => f + "те")];
}

function aspectOf(gram) {
    const g = (gram ?? "").replace(/\s/g, "");
    if (/^(двувид\.|impf\.\/pf\.)$/.test(g)) return "both";
    if (/^(сов\.|pf\.)$/.test(g)) return "pf";
    if (/^(несов\.|impf\.)$/.test(g)) return "impf";
    return null;
}

// The ready table of an irregular verb, or of one made from it with a prefix (продати from дати,
// појести from јести): the prefix goes before each form.
function readyTable(inf, data) {
    const base = data.irregular[inf] ? inf : data.prefixed[inf];
    const t = base && data.irregular[base];
    if (!t) return null;
    const pre = inf.slice(0, inf.length - base.length);
    // A row of dashes is none: no imperative of моћи.
    const rows = k => (t[k] && /[^-,\s]/.test(t[k]) ? SPLIT(t[k]).map(c => c.map(f => pre + f)) : null);
    return {
        mark: t.mark !== false, pres: rows("pres"), presPf: rows("presPf"), lp: rows("lp"), fut: rows("fut"), imp: rows("imp"),
        adv: rows("adv")?.[0] ?? null, aor: rows("aor"),
    };
}

const only3 = cells => cells.map((c, i) => (i === 2 || i === 5 ? c : []));

// The forms of a verb card, or null where the rules cannot be trusted: no present on the card
// (могу needs a table), a verb said with a dative pronoun (свиђа ми се), a word of two. Each form
// is a list of its variants, the persons in the order 1sg 2sg 3sg 1pl 2pl 3pl; a reflexive verb's
// forms come without се (reflexive says where it goes).
// pres: the present from the stems of the card; lp: the l-participle m. f. n. sg., m. f. n. pl.;
// fut: the future, fused (радићу, пашћу with с -> ш, Klajn 9.6.6.1) or of two words after -ћи
// (доћи ћу); imp: 2sg 1pl 2pl, none in noImperative nor of -авати, -ајем (Klajn 9.11.1.6, n. 46);
// impNeg: "не ради, немој радити" for an imperfective, "немој урадити" for a perfective
// (Klajn 9.5.1.3); adv: the present adverb, of an imperfective only (Klajn 9.8.3); aor: the
// aorist, of a perfective only (Klajn 9.6.2). A verb only of the 3rd person has those persons and
// no imperative nor adverb; its 3rd pl. only where the card gives it.
export function verbForms(w, data) {
    if (w.pos !== "verb") return null;
    const cyr = strip(w.cyr);
    const reflexive = / се$/.test(cyr);
    const inf = cyr.replace(/ се$/, "");
    const aspect = aspectOf(w.gram);
    if (!/^\p{L}+$/u.test(inf) || !aspect) return null;
    const ready = readyTable(inf, data);
    const h = verbHints(w.forms);
    if (!ready && !h) return null;
    const third = !ready && !h.sg1;
    const sg1 = ready ? null : h.sg1 ?? h.sg3 + "м";
    // A verb only of the 3rd person in -ем without its 3rd pl. on the card has it from the 3rd sg.
    // (преде -> преду, Klajn 9.6.1); a stem of the past or the aorist may need it.
    const pl3 = ready ? null : h.pl3 ?? (sg1.endsWith("ем") ? sg1.slice(0, -2) + "у" : null);
    let pres, lp, fut, imp, aor, adv;
    if (ready) {
        ({ pres, lp, fut, imp, aor, adv } = ready);
    } else {
        const st = sg1.slice(0, -1);
        pres = [[sg1], [st + "ш"], [st], [st + "мо"], [st + "те"], pl3 ? [pl3] : []];
        const stems = lpStems(inf, sg1, pl3, data);
        if (!stems) return null;
        lp = Array.from({ length: PERSONS }, (_, i) => stems.map(([m, rest]) => participle(i === 0 ? m : rest)[i]));
        const fb = inf.endsWith("ћи") ? null : inf.slice(0, -2).replace(/с$/, "ш");
        fut = data.aux.future.split(", ").map(a => [fb ? fb + a : inf + " " + a]);
        const noImp = third || data.noImperative.includes(inf) || (/авати$/.test(inf) && /ајем$/.test(sg1));
        imp = noImp ? null : imperative(inf, pl3, data);
        adv = pl3 && [pl3 + "ћи"];
        const as = aoristStems(inf, sg1, pl3, data);
        aor = as && Array.from({ length: PERSONS }, (_, i) => as.map(s => aorist(s)[i]));
        if (third) {
            [pres, fut] = [only3(pres), only3(fut)];
            if (aor) aor = only3(aor);
            if (!h.pl3) for (const t of [pres, fut, aor]) if (t) t[5] = [];
        }
    }
    if (aspect === "pf" || third) adv = null;
    if (aspect === "impf") aor = null;
    const se = reflexive ? " се" : "";
    // немати, the negation of имати itself (its present heads the neg row of имати), is not negated.
    const negative = !ready && Object.values(data.neg).some(n => n.split(",")[0] === h.sg1);
    // имати is negated by немати: немај, not не имај, made from the 3rd pl. of its negated present.
    const not = !ready && data.neg[inf] ? imperative(inf, SPLIT(data.neg[inf])[5][0], data)[0][0] : `не ${imp?.[0][0]}`;
    const impNeg = imp && !negative ? (aspect === "pf" ? [`немој${se} ${inf}`] : [`${not}${se}`, `немој${se} ${inf}`]) : null;
    return {
        aspect, reflexive, third, irregular: !!ready?.mark,
        pres, lp, fut, imp, impNeg, adv, aor,
        presPf: ready?.presPf ?? null, neg: data.neg[inf] ? SPLIT(data.neg[inf]) : null,
    };
}

// The perfect or the conditional of a verb (kind "perfect" or "conditional" of aux in forms.json):
// in each person the l-participle of each gender with the auxiliary, two genders in the 1st person
// and three in the others (Klajn 9.5.2, 9.6.4): радио сам, радила сам; радио би, радила би, радило би.
// A reflexive verb has се after the auxiliary, and in the 3rd sg. of the perfect instead of it:
// смејао сам се, but смејао се (Klajn 9.6.4). Variants of the participle follow one another
// within a gender. A verb only of the 3rd person has those persons.
export function verbCompound(v, kind, data) {
    const se = v.reflexive ? " се" : "";
    return data.aux[kind].split(", ").map((a, i) => {
        const at = i < 3 ? 0 : 3;
        const genders = i === 0 || i === 3 ? [0, 1] : [0, 1, 2];
        if (v.third && (i % 3 !== 2 || !v.pres[i].length)) return [];
        return genders.flatMap(g => v.lp[at + g].map(p => (kind === "perfect" && v.reflexive && i === 2 ? `${p} се` : `${p} ${a}${se}`)));
    });
}

// --- Tables of an adjective and a verb, the rows the screens show ---

const TABLE_CASES = ["nom", "gen", "dat", "acc", "ins", "loc"];
const GENDERS = ["m", "n", "f"];
const sameCell = (a, b) => a.forms.join("/") === b.forms.join("/") && (a.living ?? []).join("/") === (b.living ?? []).join("/");
const sameRow = (a, b) => a.length === b.length && a.every((c, i) => c.genders.join() === b[i].genders.join() && sameCell(c, b[i]));

// The rows of one number: a row a case, but cases whose forms are all the same share one (the
// dat. and loc. of the singular, the dat., ins. and loc. of the plural), placed at the first of
// them. The cells go m, n, f, and genders side by side with the same forms share one (новог/новога
// of m and n). The vocative is the nominative and has no row. The masculine accusative has, beside
// the form for a thing (нови град), living: the one for a living being (новог брата).
function adjRows(num, accLiving) {
    const rows = [];
    for (const c of TABLE_CASES) {
        const cells = [];
        for (const g of GENDERS) {
            const cell = { genders: [g], forms: num[g][c], living: accLiving && c === "acc" && g === "m" ? accLiving : null };
            const prev = cells.at(-1);
            if (prev && sameCell(prev, cell)) prev.genders.push(g);
            else cells.push(cell);
        }
        const row = rows.find(r => sameRow(r.cells, cells));
        if (row) row.cases.push(c);
        else rows.push({ cases: [c], cells });
    }
    return rows;
}

// The table of an adjective's forms (data/Forms.kt, ReciCore Forms.swift): the rows of the
// singular and of the plural, the nominative with a noun of each gender, m, n, f, as agree.sg and
// agree.pl ([нови, град], [ново, село], [нова, кућа]), and living, the noun after the accusative
// of a living being (новог брата); data is the "adjectives" of forms.json.
export function adjTable(a, data) {
    const agree = (num, i) => GENDERS.map(g => [num[g].nom[0], data.table[g][i]]);
    return { sg: adjRows(a.sg, a.accLiving), pl: adjRows(a.pl, null), agree: { sg: agree(a.sg, 0), pl: agree(a.pl, 1) }, living: data.table.living };
}

// The forms of one person, its variants joined by " / ": радио / радила сам where the auxiliary is
// the same after each.
function joined(forms) {
    const tails = forms.map(f => f.slice(f.indexOf(" ") + 1));
    if (forms.length > 1 && forms.every(f => f.includes(" ")) && tails.every(t => t === tails[0])) {
        return forms.map(f => f.slice(0, f.indexOf(" "))).join(" / ") + " " + tails[0];
    }
    return forms.join(" / ");
}

// The persons of the rows of the imperative: 2sg, 1pl, 2pl.
const IMPERATIVE_PERSONS = [1, 3, 4];

// The table of a verb's forms (data/Forms.kt, ReciCore Forms.swift), its sections in the order
// shown: the present (with a perfective one after да, ако: да урадим, ако урадим), the perfective
// present and the negated one of бити and the like, the perfect, the future (ја ћу радити =
// радићу), the conditional, the imperative (with its negation: не ради, немој радити), the adverb
// and the aorist. A section has the reference topic that explains it, or null, and its rows, each
// a person or null where the verb has none (a verb only of the 3rd person); a grid section pairs a
// person of the singular with the same of the plural. A section the verb lacks is left out. inf is
// the infinitive without се; data is the "verbs" of forms.json.
// A clitic stands second in its clause, after a pronoun where there is one: ја се
// смејем, ја сам радио, but смејаћу се. So the present, the aorist and the compound tenses have the
// pronoun of each person (label), with се and the auxiliary right after it; the future and the
// imperative, whose forms carry a clitic or are said without a pronoun, have none and се after the
// form. The imperative has only three persons, which its rows alone would not tell apart: each
// is labelled with its pronoun in brackets, (ти) ради, as a pronoun it is said without.
export function verbTable(v, data, inf) {
    const se = v.reflexive ? " се" : "";
    const persons = data.persons.split(", ");
    const said = cells => cells.map((c, i) => (c.length ? { label: persons[i], text: (v.reflexive ? "се " : "") + joined(c) } : null));
    const bare = cells => cells.map(c => (c.length ? { label: "", text: joined(c.map(f => f + se)) } : null));
    // ја сам радио / радила, он се смејао: the auxiliary (and се) the compound form ends in, then
    // the l-participles.
    const compound = kind => verbCompound(v, kind, data).map((c, i) => {
        if (!c.length) return null;
        const head = c[0].slice(c[0].indexOf(" ") + 1);
        return { label: persons[i], text: `${head} ${c.map(f => f.slice(0, f.indexOf(" "))).join(" / ")}` };
    });
    const first = v.pres.find(c => c.length)?.[0];
    const sections = [];
    const add = (id, topic, grid, r, note = null) => sections.push({ id, topic, grid, rows: r, note });
    const present = inf === "бити" ? "biti" : "present";
    const after = v.aspect === "pf" && first ? data.after.split(", ").map(a => `${a}${se} ${first}`).join(", ") : null;
    add("present", present, true, said(v.pres), after);
    if (v.presPf) add("presPf", present, true, said(v.presPf));
    if (v.neg) add("neg", "negation", true, said(v.neg));
    add("perfect", "perfect", false, compound("perfect"));
    const fut = v.third || !v.fut[0].length ? null : `${persons[0]} ${data.aux.future.split(", ")[0]}${se} ${inf} = ${joined(v.fut[0].map(f => f + se))}`;
    add("future", "future", true, bare(v.fut), fut);
    add("conditional", "conditional", false, compound("conditional"));
    const told = (rows, at) => rows.map((r, i) => (r ? { ...r, label: at[i] === undefined ? "" : `(${persons[at[i]]})` } : null));
    if (v.imp) add("imperative", "imperative", false, told(bare(v.imp), IMPERATIVE_PERSONS), v.impNeg?.join(", ") ?? null);
    if (v.adv) add("adverb", null, false, bare([v.adv]));
    if (v.aor) add("aorist", null, true, said(v.aor));
    return sections;
}

// --- Stored tables: pronouns, numerals and the words of a Russian deck ---

// A row of a stored table: a cell for each case of the language, "-" for none, variants joined by
// "/".
const storedRow = s => s.split(" ").map(c => (c === "-" ? [] : c.split("/")));
const NUMBERS = { sg: "ед. ч.", pl: "мн. ч." };
const GENDER_HEADS = ["м. р.", "ср. р.", "ж. р."];
const line = (forms, note = "") => ({ text: forms.join(" / "), note });
const sameLines = (a, b) => a.length === b.length && a.every((l, i) => l.text === b[i].text && l.note === b[i].note);

// The rows of the cases: a row for each case some column has a form in.
function caseRows(columns, cases) {
    const cells = columns.map(c => storedRow(c.row));
    return cases.flatMap((c, i) => {
        const row = cells.map((col, k) => {
            const forms = col[i] ?? [];
            // An accusative that tells a thing from a living being shows both.
            const living = c === "acc" ? columns[k].living : null;
            return { lines: !forms.length ? [] : living ? [line(forms, living.notes[0]), line(living.forms, living.notes[1])] : [line(forms)], span: 1 };
        });
        return row.some(x => x.lines.length) ? [{ label: c, cells: row }] : [];
    });
}

// Neighbouring cells with the same forms become one, as the genders an adjective's form is the
// same in.
function merged(rows) {
    return rows.map(r => ({
        ...r,
        cells: r.cells.reduce((out, c) => {
            const prev = out.at(-1);
            if (prev && sameLines(prev.lines, c.lines)) prev.span += 1;
            else out.push({ ...c });
            return out;
        }, []),
    }));
}

// The sections of a Russian word beside its cases: the rows of its entry, each a section of one
// column, a row for each cell labelled with a UI string (labels "ui"), a word of the language
// ("words") or nothing.
const SHORT_ROWS = ["м. р.", "ж. р.", "ср. р.", "мн. ч."];
const OTHER_ROWS = [
    ["short", "Краткая форма", "ui", () => SHORT_ROWS],
    ["comp", "Сравнительная степень", "ui", () => [""]],
    ["pres", "Настоящее время", "words", lang => lang.persons],
    ["past", "Прошедшее время", "words", lang => lang.past],
    ["fut", "Будущее время", "words", lang => lang.persons],
    ["imp", "Повелительное наклонение", "words", lang => lang.imperative],
    ["ger", "Деепричастие", "ui", () => [""]],
];

// The table of a word stored whole: e, its entry; lang, the cases of the language in the order of
// its rows, the nouns shown after the accusative of a thing and of a living being ("(град)",
// "(брата)") by number and the examples of the remarks; inf, the infinitive with its stress. A word
// declined by number has the rows "sg" and "pl", either may be missing; one declined by gender too
// has "m", "n", "f" for the singular and "mPl", "nPl", "fPl" for the plural, or "pl" where its
// genders are alike there, and the accusative of a living being in "living" and "plLiving". A
// Russian word has the rows of OTHER_ROWS too; the future of an imperfective is made here.
// Its sections: id, title (a UI string, or null for the only one), the heads of the columns (UI
// strings, none for a single one), labels (what the labels of the rows are: "cases", "ui" or
// "words"), the rows (label; cells: each its lines, text and the note after it, and the columns it
// spans); note: the id of a remark under the table and its example.
export function storedTable(e, lang, inf) {
    const sections = [];
    const add = (id, title, head, rows, labels = "cases") => sections.push({ id, title, head, labels, rows });
    const living = (row, number) => row && { forms: row.split("/"), notes: lang.nouns[number].map(n => `(${n})`) };
    const genders = (a, b, c, of) => merged(caseRows([{ row: a, living: of }, { row: b }, { row: c }], lang.cases));
    const both = !!e.m && !!(e.mPl || e.pl);
    if (e.m) add("sg", both ? "Единственное число" : null, GENDER_HEADS, genders(e.m, e.n, e.f, living(e.living, "sg")));
    if (e.mPl) add("pl", both ? "Множественное число" : null, GENDER_HEADS, genders(e.mPl, e.nPl, e.fPl));
    else if (e.m && e.pl) add("pl", "Множественное число", [], caseRows([{ row: e.pl, living: living(e.plLiving, "pl") }], lang.cases));
    else if (!e.m && (e.sg || e.pl)) {
        const cols = ["sg", "pl"].filter(n => e[n]);
        add("cases", null, cols.length > 1 ? cols.map(n => NUMBERS[n]) : [],
            caseRows(cols.map(n => ({ row: e[n], living: living(n === "pl" ? e.plLiving : e.living, n) })), lang.cases));
    }
    // A verb with no second person has only the persons of its present in the future too; one whose
    // present lacks the first alone (дерзи́ть) says it there.
    const said = e.pres?.split(" ");
    const future = said && lang.future.map((b, i) => (said[i] === "-" && said[1] === "-" ? "-" : `${b} ${inf}`));
    for (const [id, title, labels, names] of OTHER_ROWS) {
        const cells = e[id]?.split(" ") ?? (id === "fut" ? future : null);
        if (cells) add(id, title, [], cells.flatMap((c, i) => (c === "-" ? [] : [{ label: names(lang)[i], cells: [{ lines: [line(c.split("/"))], span: 1 }] }])), labels);
    }
    return { sections, note: e.note ? { id: e.note, example: lang.notes[e.note] } : null };
}

// The stored table of a Serbian pronoun or numeral card ("stored" of forms.json, all of which is
// data), or null for a word without one. Its accusative shows a thing and a living being with the
// nouns of the adjective table.
export function pronounTable(w, data) {
    const set = w.pos === "pron" ? data.stored.pronouns : w.pos === "num" ? data.stored.numerals : null;
    const e = set?.[strip(w.cyr)];
    if (!e) return null;
    const t = data.adjectives.table;
    return storedTable(e, { cases: CASES, nouns: { sg: [t.m[0], t.living] }, notes: data.stored.notes });
}

// The stored table of a card of a deck that teaches Russian (assets/forms-ru.json, all of which is
// data), or null for a word without one.
export function russianTable(w, data) {
    const e = data.words[w.key];
    return e ? storedTable(e, data.lang, w.acc || w.cyr) : null;
}
