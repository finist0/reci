// The numbers of «Мой прогресс» and of the progress card of the settings, the counterpart of
// data/StudyStats.kt and StudyStats.swift. A pure function of the records, the time and the time
// zone of the device; tests/study-stats.py is the model all three are checked against.

import { KNOWN, DONT_KNOW, UNSURE } from "./store.js";
import { ivl, firstLearned } from "./schedule.js";

const DAY = 24 * 60 * 60 * 1000;
const LEARNED = 3;
// A word known well: its checks are three weeks apart or more.
const STRONG = 21;
// The first check of a word comes five days after it was learned at the soonest (schedule.js), so
// an old record still tells the day of every word learned within this many days, today included.
const RECENT = 5;
// A hard word failed this many checks.
const HARD = 3;

// The number of a day by the clock of the device.
function dayOf(ms) {
    const d = new Date(ms);
    return Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / DAY;
}

// words: { word, p, chosen } of every word and phrase, no articles, in the order of the deck;
// chosen: in a section learned now, whose words alone come for checks. reviews is null when the
// checks are turned off; its days start today, without what waits already (now), and month has it
// all up to the thirtieth day. A word whose day is unknown is in undated. weekday: today, Monday 0.
export function studyStats(words, now, reviewKnown) {
    const today = dayOf(now);
    const out = { known: 0, strong: 0, working: 0, fresh: 0, unknown: 0, recent: 0, earlier: 0, undated: 0 };
    const reviews = { now: 0, days: Array(7).fill(0), month: 0 };
    const hard = [];
    for (const { word, p, chosen } of words) {
        if (p.state === KNOWN) {
            out.known++;
            if (ivl(p) >= STRONG) out.strong++;
            const learned = firstLearned(p), ago = today - dayOf(learned);
            // A day to come: the clock was set back since.
            out[!learned || ago < 0 ? "undated" : ago < RECENT ? "recent" : "earlier"]++;
        } else {
            out[p.phase || p.state ? "working" : "fresh"]++;
            if (p.state === DONT_KNOW || p.state === UNSURE) out.unknown++;
        }
        if (p.lapses >= HARD) hard.push([word, p.lapses]);
        if (!chosen || p.phase !== LEARNED || !(p.due > 0)) continue;
        const ahead = dayOf(p.due) - today;
        if (p.due <= now) reviews.now++;
        else if (ahead < 7) reviews.days[ahead]++;
        if (p.due <= now || ahead < 30) reviews.month++;
    }
    hard.sort((a, b) => b[1] - a[1]);
    return { ...out, hard: hard.map(([word, lapses]) => ({ word, lapses })), weekday: (today + 3) % 7, reviews: reviewKnown ? reviews : null };
}
