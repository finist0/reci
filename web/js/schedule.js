// When a learned word comes back for a check, ported from data/Schedule.kt like
// ios/ReciCore/Sources/ReciCore/Schedule.swift; keep the three in step. Each word keeps its own
// interval (ivl, days) and ease (the factor of the interval, in percent). Pure functions of the
// progress and the time, so tests can run them directly.
//
// Records saved before there were ivl, ease and lapses lack them, and nothing rewrites them:
// an answer to the word fills them in, and its due date is never moved before that.

const DAY = 24 * 60 * 60 * 1000;

const FIRST_IVL = 7;
// A long press marks a word the user knows already.
const LONG_IVL = 21;
const MAX_IVL = 365;
// A word forgotten comes back in a week at the soonest.
const MIN_RELEARN = 7;
const EASE_START = 300, EASE_MIN = 150, EASE_MAX = 350, EASE_MISS = 20, EASE_PASS = 10;
// Misses while a word is learned the first time lower its ease three times at most.
const EASE_LEARN_MIN = EASE_START - 3 * EASE_MISS;

// The ladder of the versions before, by which their records got their due date.
const oldLadder = [7, 21, 60, 180, 365];

const ease = p => p.ease || EASE_START;

// The interval a learned word was given; repo.js weighs merged records by it too.
export const ivl = p => p.ivl || oldLadder[Math.min(p.step, oldLadder.length - 1)];

// «Не знаю» while recalling. A word relearned after a check has paid for it with the lapse.
export const missed = p => (!p.ivl && ease(p) > EASE_LEARN_MIN ? { ...p, ease: ease(p) - EASE_MISS } : p);

// The word has just been learned: by the third «Знаю», or by a long press.
export function learned(p, now, long) {
    const i = p.ivl || Math.floor((long ? LONG_IVL : FIRST_IVL) * ease(p) / EASE_START);
    return { ...p, ivl: i, step: 0, due: now + i * DAY };
}

// «Знаю» on a learned word. Before the check is due (the word opened from a list) it proves
// nothing. A late check adds at most the interval itself: the word may have been put off by the
// settings or by the other language learned, not remembered for so long.
export function passed(p, now, bounded = false) {
    if (now < p.due) return p;
    const late = p.due === 0 ? 0 : Math.floor((now - p.due) / DAY);
    const i = ivl(p), e = ease(p);
    const next = Math.min(MAX_IVL, Math.max(i + 1, Math.floor((i + Math.min(Math.floor(late / 2), i)) * e / 100)));
    return { ...p, ivl: next, ease: Math.min(EASE_MAX, e + EASE_PASS), step: bounded ? Math.min(2147483647, p.step + 1) : p.step + 1, due: now + next * DAY };
}

// «Не знаю» on a learned word: its interval goes a step back, two when it fails the first check
// after it was relearned. The word is learned again and has no check until then.
export function failed(p, bounded = false) {
    const e = Math.max(EASE_MIN, ease(p) - EASE_MISS);
    let i = Math.floor(ivl(p) * 100 / e);
    if (p.lapses > 0 && p.step === 0) i = Math.floor(i * 100 / e);
    return { ...p, ivl: Math.max(MIN_RELEARN, i), ease: e, lapses: bounded ? Math.min(2147483647, (p.lapses ?? 0) + 1) : (p.lapses ?? 0) + 1, step: 0, due: 0 };
}
