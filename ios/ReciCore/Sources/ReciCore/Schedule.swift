import Foundation

// When a learned word comes back for a check, ported from data/Schedule.kt and
// web/js/schedule.js; keep the three in step. Each word keeps its own interval (ivl, days) and
// ease (the factor of the interval, in percent). Pure functions of the progress and the time,
// so tests can run them directly.
//
// Records saved before there were ivl, ease and lapses have them at 0, and nothing rewrites
// them: an answer to the word fills them in, and its due date is never moved before that.
public enum Schedule {
    static func counter(_ value: Int, _ delta: Int) -> Int {
        let cap = Int(Int32.max)
        return max(0, min(cap, max(0,min(cap,value)) + max(-cap,min(cap,delta))))
    }

    private static let day = 24 * 60 * 60 * 1000

    private static let firstIvl = 7
    // A long press marks a word the user knows already.
    private static let longIvl = 21
    private static let maxIvl = 365
    // A word forgotten comes back in a week at the soonest.
    private static let minRelearn = 7
    private static let easeStart = 300
    private static let easeMin = 150
    private static let easeMax = 350
    private static let easeMiss = 20
    private static let easePass = 10
    // Misses while a word is learned the first time lower its ease three times at most.
    private static let easeLearnMin = easeStart - 3 * easeMiss

    // The ladder of the versions before, by which their records got their due date.
    private static let oldLadder = [7, 21, 60, 180, 365]

    private static func ease(_ p: Progress) -> Int { p.ease == 0 ? easeStart : p.ease }

    // The interval a learned word was given; Renamed weighs records by it too.
    static func ivl(_ p: Progress) -> Int { p.ivl == 0 ? oldLadder[min(p.step, oldLadder.count - 1)] : p.ivl }

    // When the word was learned first; 0 when nothing tells it. A record without learnedAt still
    // does before its first check, which is due an interval after that day.
    static func firstLearned(_ p: Progress) -> Int {
        if p.learnedAt != 0 { return p.learnedAt }
        return p.ivl != 0 && p.step == 0 && p.lapses == 0 ? max(0, p.due - p.ivl * day) : 0
    }

    // «Не знаю» while recalling. A word relearned after a check has paid for it with the lapse.
    public static func missed(_ p: Progress) -> Progress {
        var p = p
        if p.ivl == 0 && ease(p) > easeLearnMin { p.ease = ease(p) - easeMiss }
        return p
    }

    // The word has just been learned: by the third «Знаю», or by a long press. Learned again after
    // a failed check, it keeps the date of the first time, known or not.
    public static func learned(_ p: Progress, now: Int, long: Bool) -> Progress {
        var p = p
        if p.ivl == 0 {
            p.ivl = (long ? longIvl : firstIvl) * ease(p) / easeStart
            p.learnedAt = now
        }
        p.step = 0
        p.due = now + p.ivl * day
        return p
    }

    // «Знаю» on a learned word. Before the check is due (the word opened from a list) it proves
    // nothing. A late check adds at most the interval itself: the word may have been put off by
    // the settings or by the other language learned, not remembered for so long.
    public static func passed(_ p: Progress, now: Int) -> Progress {
        if now < p.due { return p }
        let late = p.due == 0 ? 0 : (now - p.due) / day
        let i = ivl(p), e = ease(p)
        var p = p
        p.learnedAt = firstLearned(p)
        p.ivl = min(maxIvl, max(i + 1, (i + min(late / 2, i)) * e / 100))
        p.ease = min(easeMax, e + easePass)
        p.step = Schedule.counter(p.step, 1)
        p.due = now + p.ivl * day
        return p
    }

    // «Не знаю» on a learned word: its interval goes a step back, two when it fails the first
    // check after it was relearned. The word is learned again and has no check until then.
    public static func failed(_ p: Progress) -> Progress {
        let e = max(easeMin, ease(p) - easeMiss)
        var i = ivl(p) * 100 / e
        if p.lapses > 0 && p.step == 0 { i = i * 100 / e }
        var p = p
        p.learnedAt = firstLearned(p)
        p.ivl = max(minRelearn, i)
        p.ease = e
        p.lapses = Schedule.counter(p.lapses, 1)
        p.step = 0
        p.due = 0
        return p
    }
}
