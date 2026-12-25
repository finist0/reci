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

// How far back the screen looks, in the order it offers: days, or months for the longest.
export const PERIODS = [7, 30, 12];
const WEEKS = 5;

// The day of a number of a day, for the formats of the time zone UTC.
export const dateOf = day => new Date(day * DAY);

// The days the records tell. words: the records of all cards of the deck, articles too, as
// { p, article }. A record keeps the day it was learned first and the last time it was shown, no
// more: a day whose every card came again later has left no trace.
function told(words) {
    return new Set(words.flatMap(({ p, article }) => [p.last, article ? 0 : firstLearned(p)]).filter(at => at > 0).map(dayOf));
}

// Whether a record tells of study before an answer on day d: more than one first look on that day. A
// word put in turn to be learned has phase 1 before it is shown.
const begun = (p, d) => p.state > 0 || p.phase > 1 || p.seen > 1 || p.last > 0 && dayOf(p.last) !== d;

// The journal after an answer, { days, from }. The first one takes the days the records tell: up to
// the day from some may be missing, 0 when no record tells of study before. others: the records of
// the other languages and of all own decks, null when those cannot be read. A day to come is one of
// a wrong clock.
export function journalAfter(journal, words, now, others = []) {
    const d = dayOf(now), days = new Set([...(journal?.days ?? told(words))].filter(x => x < d));
    const whole = () => !days.size && !!others && ![...words.map(w => w.p), ...others].some(p => begun(p, d));
    const from = journal ? Math.min(journal.from, d) : whole() ? 0 : d;
    return { days: [...days, d].sort((a, b) => a - b), from };
}

// The words learned by day and the days with cards, those of the journal alone or, with none, those
// the records tell. atLeast: the row may be longer; note: days of the weeks may be missing.
export function studyDays(words, now, journal = null) {
    const today = dayOf(now), month = day => dateOf(day).getUTCFullYear() * 12 + dateOf(day).getUTCMonth();
    const learned = PERIODS.map(n => Array(n).fill(0)), from = journal ? journal.from : today;
    const days = new Set([...(journal?.days ?? told(words))].filter(d => d <= today));
    for (const { p, article } of words) {
        const first = article ? 0 : firstLearned(p);
        if (!first || p.state !== KNOWN || dayOf(first) > today) continue;
        const ago = today - dayOf(first);
        [ago, ago, month(today) - month(dayOf(first))].forEach((back, i) => {
            if (back < PERIODS[i]) learned[i][PERIODS[i] - 1 - back]++;
        });
    }
    // The row goes on until a whole day is missed: today may still come.
    let row = 0;
    const end = days.has(today) ? today : today - 1;
    while (days.has(end - row)) row++;
    const monday = today - (today + 3) % 7 - (WEEKS - 1) * 7;
    return { today, learned, row, atLeast: row > 0 && end - row + 1 <= from, last: days.size ? Math.max(...days) : null, note: monday <= from,
        weeks: Array.from({ length: WEEKS * 7 }, (_, i) => ({ day: monday + i, on: days.has(monday + i) })) };
}
