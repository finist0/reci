import Foundation

// The numbers of «Мой прогресс» and of the progress card of the settings, the counterpart of
// data/StudyStats.kt and web/v222/study-stats.js. A pure function of the records, the time and
// the time zone of the device; tests/study-stats.py is the model all three are checked against.
public struct StudyStats: Equatable {
    // A word and how many checks it failed.
    public struct Hard: Equatable {
        public let key: String
        public let lapses: Int
    }

    // days: from today on, without what waits already (now); month: all up to the thirtieth day.
    public struct Reviews: Equatable {
        public var now = 0
        public var days = [Int](repeating: 0, count: 7)
        public var month = 0
    }

    // chosen: in a section learned now, whose words alone come for checks.
    struct Item {
        let key: String
        let progress: Progress
        let chosen: Bool
    }

    public private(set) var known = 0
    public private(set) var strong = 0
    // Begun and not learned yet, a word forgotten included.
    public private(set) var working = 0
    public private(set) var fresh = 0
    // Of those being learned, the ones answered «Не знаю» last.
    public private(set) var unknown = 0
    // The known words by the day they were learned; undated: nothing tells the day.
    public private(set) var recent = 0
    public private(set) var earlier = 0
    public private(set) var undated = 0
    // The most failed first.
    public private(set) var hard: [Hard] = []
    // Today, Monday 0.
    public private(set) var weekday = 0
    // nil when the checks are turned off.
    public private(set) var reviews: Reviews?

    // A word known well: its checks are three weeks apart or more.
    private static let strongIvl = 21
    // The first check of a word comes five days after it was learned at the soonest (Schedule), so
    // an old record still tells the day of every word learned within this many days, today included.
    private static let recentDays = 5
    // A hard word failed this many checks.
    private static let hardLapses = 3

    // words: every word and phrase, no articles, in the order of the deck.
    init(_ words: [Item], now: Int, zone: TimeZone, reviewKnown: Bool) {
        // The days of the phone's own calendar may be numbered otherwise.
        var local = Calendar(identifier: .gregorian)
        local.timeZone = zone
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(secondsFromGMT: 0)!
        func day(_ ms: Int) -> Int {
            let c = local.dateComponents([.era, .year, .month, .day], from: Date(timeIntervalSince1970: Double(ms) / 1000))
            return Int((utc.date(from: c)!.timeIntervalSince1970 / 86400).rounded(.down))
        }
        let today = day(now)
        var forecast = Reviews()
        var failed: [(Int, Hard)] = []
        for (i, w) in words.enumerated() {
            let p = w.progress
            if p.state == Mark.known {
                known += 1
                if Schedule.ivl(p) >= Self.strongIvl { strong += 1 }
                let learned = Schedule.firstLearned(p)
                let ago = today - day(learned)
                // A day to come: the clock was set back since.
                if learned == 0 || ago < 0 { undated += 1 } else if ago < Self.recentDays { recent += 1 } else { earlier += 1 }
            } else {
                if p.phase != 0 || p.state != Mark.new { working += 1 } else { fresh += 1 }
                if p.state != Mark.new { unknown += 1 }
            }
            if p.lapses >= Self.hardLapses { failed.append((i, Hard(key: w.key, lapses: p.lapses))) }
            guard w.chosen, p.phase == Repo.learned, p.due > 0 else { continue }
            let ahead = day(p.due) - today
            if p.due <= now { forecast.now += 1 } else if ahead < 7 { forecast.days[ahead] += 1 }
            if p.due <= now || ahead < 30 { forecast.month += 1 }
        }
        hard = failed.sorted { ($1.1.lapses, $0.0) < ($0.1.lapses, $1.0) }.map(\.1)
        weekday = ((today + 3) % 7 + 7) % 7
        reviews = reviewKnown ? forecast : nil
    }
}
