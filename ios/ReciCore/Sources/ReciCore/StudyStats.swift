import Foundation

// The numbers of «Мой прогресс» and of the progress card of the settings, the counterpart of
// data/StudyStats.kt and web/v225/study-stats.js. A pure function of the records, the time and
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
        let day = StudyDays.numbering(zone)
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

// The days with an answer in a language learned, ascending. The first answer puts in the days before
// it that the records tell: up to `from` they are the least there was. 0: no record told of study
// before it, so all days are known.
struct StudyJournal: Equatable {
    var days: [Int]
    var from: Int

    // What the saved progress tells before an answer: the days of the language, and whether any
    // record at all tells of study before (StudyDays.begun).
    typealias Before = (days: Set<Int>, begun: Bool)

    // The journal after an answer on a day.
    static func answered(_ old: StudyJournal?, on day: Int, before: () -> Before) -> StudyJournal {
        guard let old else {
            let told = before(), days = told.days.filter { $0 < day }
            return StudyJournal(days: days.sorted() + [day], from: days.isEmpty && !told.begun ? 0 : day)
        }
        // Later days are of a clock that ran ahead.
        let days = Set(old.days.filter { $0 <= day }).union([day])
        return StudyJournal(days: days.sorted(), from: min(old.from, day))
    }
}

// The words learned by day and the days with cards, the pictures of «Мой прогресс». The days are
// those of the journal, or before the first answer those the records tell. A record keeps the day
// its word was learned first and the last time it was shown, no more: a day whose every card came
// again later has left no trace, so those days are the least there was.
public struct StudyDays: Equatable {
    // How far back the screen looks, in the order it offers: days, or months for the longest.
    public static let periods = [7, 30, 12]
    private static let weeksShown = 5

    public struct Day: Equatable {
        public let number: Int
        public let on: Bool
    }

    // Days are numbered from 1 January 1970 by the calendar of the phone.
    public let today: Int
    // By period: the words known now by the day they were learned, the last one today or this month.
    public let learned: [[Int]]
    // The days in a row up to today, or to yesterday while today has none.
    public let row: Int
    // The row reaches back to the days only the records told.
    public let rowAtLeast: Bool
    public let last: Int?
    // From a Monday to the Sunday of this week.
    public let weeks: [Day]
    // The weeks reach back to the days only the records told.
    public let weeksAtLeast: Bool

    // The day of a number, for the formats of the time zone UTC.
    public static func date(_ day: Int) -> Date { Date(timeIntervalSince1970: Double(day) * 86400) }

    static let utc: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(secondsFromGMT: 0)!
        return c
    }()

    // The number of the day of a time in ms. The days of the phone's own calendar may be numbered
    // otherwise.
    static func numbering(_ zone: TimeZone) -> (Int) -> Int {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let local = calendar
        return { ms in
            let c = local.dateComponents([.era, .year, .month, .day], from: Date(timeIntervalSince1970: Double(ms) / 1000))
            return Int((utc.date(from: c)!.timeIntervalSince1970 / 86400).rounded(.down))
        }
    }

    // The days the records tell. An article is never learned, only shown.
    static func told(_ records: [(progress: Progress, article: Bool)], _ day: (Int) -> Int) -> Set<Int> {
        var days = Set<Int>()
        for (p, article) in records {
            for at in [p.last, article ? 0 : Schedule.firstLearned(p)] where at > 0 { days.insert(day(at)) }
        }
        return days
    }

    // Whether a record tells of study before an answer on a day: more than one first look on that day.
    // A word put in turn to be learned has the phase intro before it is shown.
    static func begun(_ p: Progress, on today: Int, _ day: (Int) -> Int) -> Bool {
        p.state != Mark.new || p.phase > Repo.intro || p.seen > 1 || (p.last > 0 && day(p.last) != today)
    }

    // records: of every card, articles too. journal: nil before the first answer.
    init(_ records: [(progress: Progress, article: Bool)], now: Int, zone: TimeZone, journal: StudyJournal?) {
        let day = Self.numbering(zone)
        func month(_ n: Int) -> Int {
            let c = Self.utc.dateComponents([.year, .month], from: Self.date(n))
            return c.year! * 12 + c.month!
        }
        let today = day(now), thisMonth = month(today)
        // The last day of those that are the least there was.
        let from = journal?.from ?? Int.max
        let days = (journal.map { Set($0.days) } ?? Self.told(records, day)).filter { $0 <= today }
        var learned = Self.periods.map { [Int](repeating: 0, count: $0) }
        for (p, article) in records where !article && p.state == Mark.known {
            let first = Schedule.firstLearned(p)
            guard first > 0 else { continue }
            let n = day(first)
            if n > today { continue }
            let back = [today - n, today - n, thisMonth - month(n)]
            for i in back.indices where back[i] < Self.periods[i] {
                learned[i][Self.periods[i] - 1 - back[i]] += 1
            }
        }
        // The row goes on until a whole day is missed: today may still come.
        let end = days.contains(today) ? today : today - 1
        var row = 0
        while days.contains(end - row) { row += 1 }
        let monday = today - ((today + 3) % 7 + 7) % 7 - (Self.weeksShown - 1) * 7
        self.today = today
        self.learned = learned
        self.row = row
        rowAtLeast = row > 0 && end - row + 1 <= from
        last = days.max()
        weeks = (0..<Self.weeksShown * 7).map { Day(number: monday + $0, on: days.contains(monday + $0)) }
        weeksAtLeast = monday <= from
    }
}
