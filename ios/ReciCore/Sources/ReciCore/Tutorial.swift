import Foundation

// The in-app help: the tour of hidden tricks, the hints at a first meeting and the invitation to
// the tour. The counterpart of data/Tutorial.kt and web/js/tutorial.js; tests/tutorial.json
// checks all three. The texts are in tutorial.json, shared with Android and the web.
//
// - A new user gets the hints at once and the invitation once twenty words have been shown or
//   on the next day; "Later" brings it back once, three days on.
// - A user with progress, after an update or after loading a file on a new device, knows the app:
//   only the hints of new things (those with "since") and one invitation, at once.
// - Whether the user knows the app is decided once, by the words shown: a new user who has
//   learned many words since keeps the hints.
// - At most one hint a day, ten cards at least between two, none with the news of an update,
//   a crash report or another window, and none twice once closed or shown twice.
// - The state stays on this device: it is not in the progress file, so loading one does not
//   bring the hints back. Without a state nothing is shown.
public enum Tutorial {
    public struct Limits: Equatable {
        public var hintGap = 10
        public var seenWords = 20
        public var inviteLater = 3
        public var inviteIgnored = 3
        public init() {}
    }

    // A line of the tour, a hint or an item of the help; see visible().
    public struct Item: Equatable {
        public var id: String?
        public var text: String
        public var reader: String?
        public var only: [String]?
        public var target: String?
        public var needs: [String] = []
        public var since: String?

        public init(text: String) { self.text = text }

        init(_ o: [String: Any], text: String? = nil) {
            id = o["id"] as? String
            self.text = text ?? o["text"] as? String ?? ""
            reader = o["reader"] as? String
            only = o["only"] as? [String]
            target = o["target"] as? String
            needs = (o["needs"] as? [String]) ?? (o["needs"] as? String).map { [$0] } ?? []
            since = o["since"] as? String
        }
    }

    // A question of the help and the lines of its answer. `filter`: where the question applies.
    public struct Card: Equatable {
        public var title: String
        public var filter: Item
        public var lines: [Item]
    }

    public struct Step: Equatable {
        public var id: String
        public var title: String
        public var lines: [Item]
        public var needs: [String]
    }

    // `show`: the tour the link «Показать на экране ›» of the section starts, as an item whose
    // text is the id of the tour, so that its platforms and needs filter it as a line.
    public struct Section: Equatable {
        public var title: String
        public var cards: [Card]
        public var show: Item?
    }

    // A section as the help shows it here: the tour its link starts, if any, and the cards with
    // the lines that apply.
    public struct Shown: Equatable {
        public var title: String
        public var show: String?
        public var cards: [ShownCard]
    }

    public struct ShownCard: Equatable {
        public var title: String
        public var lines: [String]
    }

    public struct Content: Equatable {
        public var limits = Limits()
        public var hints: [Item] = []
        public var tour: [Step] = []
        public var help: [Section] = []
        // The word of the tour's step on links, by the language learned.
        public var demo: [String: String] = [:]
        public var invite: Item?
        public init() {}
    }

    public static func parse(_ data: Data) -> Content {
        var c = Content()
        guard let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return c }
        if let l = o["limits"] as? [String: Any] {
            c.limits.hintGap = l["hintGap"] as? Int ?? c.limits.hintGap
            c.limits.seenWords = l["seenWords"] as? Int ?? c.limits.seenWords
            c.limits.inviteLater = l["inviteLater"] as? Int ?? c.limits.inviteLater
            c.limits.inviteIgnored = l["inviteIgnored"] as? Int ?? c.limits.inviteIgnored
        }
        c.hints = (o["hints"] as? [[String: Any]] ?? []).map { Item($0) }
        c.tour = (o["tour"] as? [[String: Any]] ?? []).map { s in
            Step(id: s["id"] as? String ?? "", title: s["title"] as? String ?? "",
                 lines: (s["lines"] as? [[String: Any]] ?? []).map { Item($0) },
                 needs: (s["needs"] as? [String]) ?? (s["needs"] as? String).map { [$0] } ?? [])
        }
        c.help = (o["help"] as? [[String: Any]] ?? []).map { s in
            Section(
                title: s["title"] as? String ?? "",
                cards: (s["cards"] as? [[String: Any]] ?? []).map { card in
                    let title = card["title"] as? String ?? ""
                    return Card(title: title, filter: Item(card, text: title), lines: (card["lines"] as? [[String: Any]] ?? []).map { Item($0) })
                },
                show: (s["show"] as? [String: Any]).map { Item($0, text: $0["tour"] as? String ?? "") })
        }
        c.demo = o["demo"] as? [String: String] ?? [:]
        c.invite = (o["invite"] as? [String: Any]).map { Item($0) }
        return c
    }

    public struct State: Codable, Equatable {
        public var start: Int
        // Whether the user knew the app when the state began; nil until the progress is looked at.
        public var exp: Bool?
        public var left: Int
        public var at: Int
        public var done: [String]
        public var shown: [String: Int]
        public var hday: Int
        public var hcard: Int
        // The day the invitation was last on screen, and how many times it was left unanswered.
        public var iday = -1
        public var ishown = 0

        init(start: Int, exp: Bool?, left: Int, at: Int, done: [String], shown: [String: Int], hday: Int, hcard: Int) {
            self.start = start
            self.exp = exp
            self.left = left
            self.at = at
            self.done = done
            self.shown = shown
            self.hday = hday
            self.hcard = hcard
        }

        enum CodingKeys: String, CodingKey { case start, exp, left, at, done, shown, hday, hcard, iday, ishown }

        // A state stored before the invitation was counted has neither count.
        public init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            start = try c.decode(Int.self, forKey: .start)
            exp = try c.decodeIfPresent(Bool.self, forKey: .exp)
            left = try c.decode(Int.self, forKey: .left)
            at = try c.decode(Int.self, forKey: .at)
            done = try c.decode([String].self, forKey: .done)
            shown = try c.decode([String: Int].self, forKey: .shown)
            hday = try c.decode(Int.self, forKey: .hday)
            hcard = try c.decode(Int.self, forKey: .hcard)
            iday = try c.decodeIfPresent(Int.self, forKey: .iday) ?? -1
            ishown = try c.decodeIfPresent(Int.self, forKey: .ishown) ?? 0
        }
    }

    // The local day number: the day changes at midnight where the user is.
    public static func today(_ now: Date = Date(), _ zone: TimeZone = .current) -> Int {
        let t = now.timeIntervalSince1970 + Double(zone.secondsFromGMT(for: now))
        return Int((t / 86400).rounded(.down))
    }

    public static func begin(day: Int) -> State {
        State(start: day, exp: nil, left: 2, at: day, done: [], shown: [:], hday: -1, hcard: -1)
    }

    // The user knows the app: the hints of old things are spent and one invitation is left.
    private static func knows(_ s: State, _ c: Content) -> State {
        var s = s
        for h in c.hints where h.since == nil { if let id = h.id, !s.done.contains(id) { s.done.append(id) } }
        s.exp = true
        s.left = min(s.left, 1)
        return s
    }

    // The first look at the progress after the state was begun decides whether the user knows the app.
    public static func settle(_ s: State?, seen: Int, _ c: Content) -> State? {
        guard var s, s.exp == nil else { return s }
        if seen >= c.limits.seenWords { return knows(s, c) }
        s.exp = false
        return s
    }

    // A progress file was loaded: one with progress makes a user who knows the app.
    public static func imported(_ s: State?, seen: Int, _ c: Content) -> State? {
        guard let s, s.exp != true, seen >= c.limits.seenWords else { return s }
        return knows(s, c)
    }

    public static func invite(_ s: State?, day: Int, seen: Int, news: Bool = false, busy: Bool = false, _ c: Content) -> Bool {
        guard let s, s.left > 0, day >= s.at, s.iday != day, !news, !busy else { return false }
        return s.exp == true || seen >= c.limits.seenWords || day > s.start
    }

    public static func later(_ s: State?, day: Int, _ c: Content) -> State? {
        guard var s else { return nil }
        s.left -= 1
        s.at = day + c.limits.inviteLater
        s.ishown = 0
        return s
    }

    // The invitation came on screen. It comes once a day, and left unanswered a few times it counts
    // as "Later": a strip nobody answers must not keep the hints away for good.
    public static func invited(_ s: State?, day: Int, _ c: Content) -> State? {
        guard var s else { return nil }
        s.iday = day
        if s.ishown + 1 >= c.limits.inviteIgnored { return later(s, day: day, c) }
        s.ishown += 1
        return s
    }

    public static func toured(_ s: State?) -> State? {
        guard var s else { return nil }
        s.left = 0
        return s
    }

    // Whether the hint `id` comes up now, and the state after it. The caller asks once per meeting.
    public static func hint(_ s: State?, _ id: String, day: Int, card: Int, news: Bool = false, busy: Bool = false,
                            _ c: Content) -> (Bool, State?) {
        guard var s, !s.done.contains(id), !news, !busy, s.hday != day else { return (false, s) }
        if s.hcard >= 0 && card >= s.hcard && card - s.hcard < c.limits.hintGap { return (false, s) }
        let n = (s.shown[id] ?? 0) + 1
        s.shown[id] = n
        if n >= 2 { s.done.append(id) }
        s.hday = day
        s.hcard = card
        return (true, s)
    }

    public static func closed(_ s: State?, _ id: String) -> State? {
        guard var s else { return nil }
        if !s.done.contains(id) { s.done.append(id) }
        return s
    }

    public static func resetHints(_ s: State?) -> State? {
        guard var s else { return nil }
        s.done = []
        s.shown = [:]
        s.hday = -1
        s.hcard = -1
        return s
    }

    // The steps of the tour for this deck and these settings: without the answer buttons, none
    // about them.
    public static func steps(_ c: Content, _ ctx: Context) -> [Step] {
        c.tour.filter { $0.needs.allSatisfy(ctx.has.contains) }
    }

    // Where a line is read: the platform, the language learned, what the deck and the settings
    // have (`has`: "reference", "forms", "marks", "review", "lock"...) and whether a screen
    // reader runs.
    public struct Context {
        public var platform: String
        public var target: String
        public var has: Set<String>
        public var reader: Bool

        public init(platform: String = "ios", target: String, has: Set<String> = [], reader: Bool = false) {
            self.platform = platform
            self.target = target
            self.has = has
            self.reader = reader
        }
    }

    // The text of a line, or nil where it does not apply: another platform (`only`), another
    // language learned (`target`), a deck or setting without what it speaks of (`needs`). With a
    // screen reader a line about a hold says where the action is instead (`reader`).
    public static func visible(_ item: Item, _ ctx: Context) -> String? {
        if let only = item.only, !only.contains(ctx.platform) { return nil }
        if let t = item.target, t != ctx.target { return nil }
        if !item.needs.allSatisfy(ctx.has.contains) { return nil }
        return ctx.reader ? item.reader ?? item.text : item.text
    }

    // What the help shows here: a card whose question or every line of whose answer does not
    // apply goes, and so does a section with no card left.
    public static func page(_ help: [Section], _ ctx: Context) -> [Shown] {
        help.compactMap { s in
            let cards = s.cards.compactMap { c -> ShownCard? in
                let lines = visible(c.filter, ctx) == nil ? [] : c.lines.compactMap { visible($0, ctx) }
                return lines.isEmpty ? nil : ShownCard(title: c.title, lines: lines)
            }
            return cards.isEmpty ? nil : Shown(title: s.title, show: s.show.flatMap { visible($0, ctx) }, cards: cards)
        }
    }
}
