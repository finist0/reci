import Foundation

// A tour under way on the iPhone, as a value: the runtime part of data/Tours.kt (start, open,
// next, skip, end, close, show again), what the app and the card have for the needs of the
// tips, the tour of each screen, and which targets of a step are in view. The app keeps one
// Machine and draws the tour from it (Tour.swift); everything here runs on Linux too.
extension Tours {
    // A tour on screen: its step, the screen of the step (`part`) when the targets do not fit
    // one, the turn (`group`) when they are too far apart to be in view together and the targets
    // the turns before showed (`seen`), the depth of the screen in the stack (0: the card), and
    // the tours its tips seen cover. Skipped, it shows the tip on how to see it again.
    public struct Run: Equatable {
        public var id: String
        public var step = 0
        public var part = 0
        public var group = 0
        public var depth = 0
        public var skipped = false
        public var seen: [String] = []
        public var covers: [String] = []

        public init(_ id: String, step: Int = 0, part: Int = 0, group: Int = 0, depth: Int = 0, skipped: Bool = false,
                    seen: [String] = [], covers: [String] = []) {
            self.id = id
            self.step = step
            self.part = part
            self.group = group
            self.depth = depth
            self.skipped = skipped
            self.seen = seen
            self.covers = covers
        }
    }

    // The state of the tours and the one on screen. Without a state no tour comes.
    public struct Machine: Equatable {
        public var state: State?
        public private(set) var running: Run?
        // The depth of the article of the reference opened, whose tour waits for a wide table.
        public private(set) var armed: Int?
        // The tours left without being done, as none of their targets came on screen: not
        // started again in this run of the app, or a card tour still due would close and start
        // at once, forever. The help and "Show the tours again" bring them.
        public private(set) var missed: Set<String> = []

        public init(state: State?) { self.state = state }

        // A tour starts, done or not: one that is due, or one the help asks for.
        public mutating func start(_ id: String, depth: Int = 0) {
            armed = nil
            missed.remove(id)
            running = Run(id, depth: depth)
        }

        // The user opened a screen at that depth of the stack: its tour starts if it is due. The
        // tour of an article of the reference only waits for a wide table.
        public mutating func open(_ id: String?, depth: Int) {
            armed = nil
            guard let id, running == nil, !missed.contains(id), opened(state, off: false, id, own: true) != nil else { return }
            if id == topic { armed = depth } else { start(id, depth: depth) }
        }

        // The screens changed under the tours: a tour of a screen no longer at the top goes, not
        // done, and an article left waits for its table no more.
        public mutating func depthChanged(_ depth: Int) {
            if let r = running, r.depth != depth { running = nil }
            if let a = armed, a != depth { armed = nil }
        }

        public mutating func disarm() { armed = nil }

        // A table of the article on screen is wider than the screen.
        public mutating func wideTable() {
            guard let at = armed, running == nil else { return }
            start(topic, depth: at)
        }

        // "Next": the next screen of the turn, the next turn of the step, or the next step.
        // `parts`: the screens of this turn; `more`: targets of the step are left for another
        // turn; `shown`: the targets this turn showed.
        public mutating func next(parts: Int, steps: Int, more: Bool = false, shown: [String] = []) {
            guard var r = running else { return }
            if r.part + 1 < parts {
                r.part += 1
            } else if more {
                r.group += 1
                r.part = 0
                r.seen += shown
            } else if r.step + 1 < steps {
                r.step += 1
                r.part = 0
                r.group = 0
                r.seen = []
            } else {
                return end()
            }
            running = r
        }

        // A tip on screen marks the tours it covers, to be done with this one.
        public mutating func cover(_ ids: [String]) {
            guard var r = running, !Set(ids).isSubset(of: Set(r.covers)) else { return }
            r.covers += ids.filter { !r.covers.contains($0) }
            running = r
        }

        // Done: the tour does not come again.
        public mutating func end() {
            guard let r = running else { return }
            state = finished(state, r.id, also: Set(r.covers))
            running = nil
        }

        // Skipped: done as well, and the tip on how to see it again comes up.
        public mutating func skip() {
            guard var r = running, !r.skipped else { return }
            state = finished(state, r.id, also: Set(r.covers))
            r.skipped = true
            running = r
        }

        // The tip after a skip is closed; or a tour is left without being done: nothing of it
        // is on this screen. It comes again.
        public mutating func close() { running = nil }

        // The tour is left without being done, as none of its targets came: it does not come
        // again by itself in this run of the app.
        public mutating func miss() {
            guard let r = running else { return }
            missed.insert(r.id)
            running = nil
        }

        // Settings → How to use → Show the tours again.
        public mutating func showAgain() {
            state = again()
            armed = nil
            missed = []
            running = nil
        }
    }

    // What the deck and the settings have, for the needs of the tips (see `needs`).
    public struct Settings {
        public var reference = false
        public var phrases = false
        public var marks = false
        public var review = false
        public var reader = false
        public var target = "sr"
        public var accentMode = 0
        public var accentKey = false
        // The search offers letters: the deck has letters a keyboard lacks, and the query is not
        // in the native language only.
        public var letters = false
        public var listDone = false
        // A word of the user's language opens a card: a deck teaches that language.
        public var otherDeck = false
        public init() {}
    }

    // What the card a tour speaks of has: links to the reference, comparisons, a table of forms,
    // examples, stress marks.
    public struct CardHas {
        public var topic = false
        public var compare = false
        public var forms = false
        public var examples = false
        public var accents = false
        public init() {}
    }

    public static func has(_ s: Settings, card: CardHas?) -> Set<String> {
        var out: Set<String> = []
        if s.reference { out.insert("reference") }
        if s.phrases { out.insert("phrases") }
        if s.marks { out.insert("marks") }
        if s.review { out.insert("review") }
        if s.reader { out.insert("reader") }
        if s.target == "sr" { out.insert("sr") }
        if s.accentMode == 0 { out.insert("fullAccents") }
        if s.accentKey { out.insert("accentKey") }
        if s.letters { out.insert("letters") }
        if s.listDone { out.insert("listDone") }
        if s.otherDeck { out.insert("otherDeck") }
        guard let c = card else { return out }
        if c.topic { out.insert("topic") }
        if c.compare { out.insert("compare") }
        if c.forms { out.insert("forms") }
        if c.examples { out.insert("word") }
        if s.target == "sr" && s.accentMode == 0 && s.accentKey && c.accents { out.insert("accents") }
        return out
    }

    // What a list of words under a tour has: a word (a list of articles has no ticks), and in the
    // favourites starred cards and words. `cards`: whether each card of the list is an article.
    public static func listHas(_ category: String, articles: [Bool]) -> Set<String> {
        var out: Set<String> = []
        let word = articles.contains(false)
        if word { out.insert("listWord") }
        if category == "M:fav" && !articles.isEmpty { out.insert("favs") }
        if category == "M:fav" && word { out.insert("favWord") }
        return out
    }

    // The tour of a screen, by its route: "categories", "list:<category>", "search", "grammar",
    // "topic", "forms", "settings"; the settings that show the steps of the lock screen have none.
    public static func of(route: String) -> String? {
        if route.hasPrefix("list:") { return route == "list:M:fav" ? favourites : list }
        switch route {
        case "categories": return categories
        case "search": return search
        case "grammar": return reference
        case "topic": return topic
        case "forms": return forms
        case "settings": return settings
        default: return nil
        }
    }

    // Where a target is: its whole frame, and the part of it its scroll view shows (nil: none).
    public struct Seen: Equatable {
        public var whole: TourLayout.Box
        public var shown: TourLayout.Box?
        public init(whole: TourLayout.Box, shown: TourLayout.Box?) {
            self.whole = whole
            self.shown = shown
        }
    }

    // Which targets of a turn are in view, after the first of them was scrolled into view: the
    // first one with any part on screen, the ones after it only whole. `gone`: targets that never
    // came (a row out of its list); none at all in view makes every one gone, as another turn
    // would show nothing again.
    public static func settle(_ left: [String], _ seen: [String: Seen]) -> (inView: [String], gone: [String]) {
        var gone = left.filter { seen[$0] == nil }
        let there = left.filter { seen[$0] != nil }
        let inView = there.enumerated().filter { i, id in
            guard let s = seen[id], let v = s.shown, v.w >= 1, v.h >= 1 else { return false }
            return i == 0 || (v.w >= s.whole.w - 1 && v.h >= s.whole.h - 1)
        }.map(\.element)
        if inView.isEmpty { gone = left }
        return (inView, gone)
    }

    // A text of tours.json in its parts, the **bold** ones marked.
    public static func bold(_ s: String) -> [(text: String, bold: Bool)] {
        s.components(separatedBy: "**").enumerated().compactMap { i, part in part.isEmpty ? nil : (part, i % 2 == 1) }
    }

    // The pieces of a text a line may not break inside: its words, a hyphen staying with the
    // part before it, words joined by a no-break space together. A tip narrower than the widest
    // of them would break a word in two.
    public static func unbreakable(_ s: String) -> [String] {
        var out: [String] = []
        for token in s.split(whereSeparator: { $0 == " " || $0 == "\n" || $0 == "\t" }) {
            var cur = ""
            for ch in token {
                cur.append(ch)
                if ch == "-" || ch == "‑" || ch == "—" || ch == "–" {
                    out.append(cur)
                    cur = ""
                }
            }
            if !cur.isEmpty { out.append(cur) }
        }
        return out
    }
}
