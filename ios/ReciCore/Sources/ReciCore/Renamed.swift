import Foundation

// A card merged into another one, such as a misspelt twin of a word, leaves the deck, and the
// card that takes it over names the old key in "was". The progress kept under the old key moves
// to that card, so a word learned under the old spelling stays learned. Renamed.kt and
// web/js/repo.js do the same; tests/renamed.json checks all three.
public enum Renamed {
    // What changes: the new progress of the cards that took keys over, and the old keys to drop.
    public struct Moves {
        public var put: [String: Progress] = [:]
        public var drop: Set<String> = []

        public func applied(to all: [String: Progress]) -> [String: Progress] {
            var out = all
            for k in drop { out[k] = nil }
            for (k, p) in put { out[k] = p }
            return out
        }
    }

    // cards: the key of each card in the deck and the keys it took over.
    public static func moves(_ cards: [(String, [String])], _ progress: [String: Progress]) -> Moves {
        let live = Set(cards.map { $0.0 })
        var m = Moves()
        for (key, was) in cards {
            for old in was {
                // A key that is still a card keeps its own progress; one is taken over only once.
                if live.contains(old) || m.drop.contains(old) { continue }
                guard let p = progress[old] else { continue }
                if let kept = m.put[key] ?? progress[key] {
                    m.put[key] = merge(kept, p)
                } else {
                    m.put[key] = p
                }
                m.drop.insert(old)
            }
        }
        return m
    }

    // Both keys were studied: the record further along wins whole (order: tests/renamed.json), but the
    // word was learned on the earlier of the days known.
    public static func merge(_ kept: Progress, _ old: Progress) -> Progress {
        let a = weight(old)
        let b = weight(kept)
        var w = a.lexicographicallyPrecedes(b) || a == b ? kept : old
        let learnedAt = [kept, old].map(Schedule.firstLearned).filter { $0 > 0 }.min()
        if let learnedAt, learnedAt != Schedule.firstLearned(w) { w.learnedAt = learnedAt }
        w.fav = kept.fav || old.fav
        w.favs = Dictionary(uniqueKeysWithValues: Set(kept.favs.keys).union(old.favs.keys).map { ($0, kept.starred(in: $0) || old.starred(in: $0)) })
        w.seen = Schedule.counter(kept.seen, old.seen)
        w.last = max(kept.last, old.last)
        return w
    }

    // A word learned again after a failed check keeps the interval it had.
    private static func weight(_ p: Progress) -> [Int] {
        let learned = p.phase == Repo.learned
        return [p.phase, learned ? Schedule.ivl(p) : p.ivl, learned ? p.due : 0, -p.lapses, p.streak, p.last]
    }
}
