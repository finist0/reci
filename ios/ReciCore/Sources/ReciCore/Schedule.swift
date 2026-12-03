import Foundation

// When a learned word comes back for a check, ported from data/Schedule.kt and
// web/js/schedule.js; keep the three in step. Pure functions of the progress and the time, so
// tests can run them directly.
public enum Schedule {
    public static let day = 24 * 60 * 60 * 1000

    // After five right answers in a row the first check comes in a week; each passed check
    // roughly triples the gap, as in spaced-repetition schedules.
    private static let intervals = [7, 21, 60, 180, 365]

    private static func dueAfter(_ step: Int, _ now: Int) -> Int { now + intervals[min(step, intervals.count - 1)] * day }

    // The word has just been learned.
    public static func learned(_ p: Progress, now: Int) -> Progress {
        var p = p
        p.step = 0
        p.due = dueAfter(0, now)
        return p
    }

    // «Знаю» on a check.
    public static func passed(_ p: Progress, now: Int) -> Progress {
        var p = p
        p.step += 1
        p.due = dueAfter(p.step, now)
        return p
    }

    // «Не знаю» on a check: the word is learned again and has no check until then.
    public static func failed(_ p: Progress) -> Progress {
        var p = p
        p.step = 0
        p.due = 0
        return p
    }
}
