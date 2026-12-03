// When a learned word comes back for a check, ported from data/Schedule.kt; keep the two in
// step. Pure functions of the progress and the time, so tests can run them directly.

export const DAY = 24 * 60 * 60 * 1000;

// After five right answers in a row the first check comes in a week; each passed check
// roughly triples the gap, as in spaced-repetition schedules.
const intervals = [7, 21, 60, 180, 365];

const dueAfter = (step, now) => now + intervals[Math.min(step, intervals.length - 1)] * DAY;

// The word has just been learned.
export const learned = (p, now) => ({ ...p, step: 0, due: dueAfter(0, now) });

// «Знаю» on a check.
export const passed = (p, now) => ({ ...p, step: p.step + 1, due: dueAfter(p.step + 1, now) });

// «Не знаю» on a check: the word is learned again and has no check until then.
export const failed = p => ({ ...p, step: 0, due: 0 });
