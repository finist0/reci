import Foundation

// The Ijekavian spellings of our Serbian words, by which the search finds the Ekavian cards:
// vrijeme and вријеме the card време. A list made from a dictionary (assets/ijekavian.txt,
// data/scripts/build_ijekavian.py), as a rule would take prijatelj and nije for such words. The
// same as Ijekavian.kt and web ijekavian.js; tests/ijekavian.json holds the cases all three run.
// About half a megabyte in memory.
public final class Ijekavian: Sendable {
    // A headword with its spellings, as written or without marks; all: they and their forms, between commas.
    private struct Side: Sendable {
        let head: String
        let all: String
        let twins: [(String, Int)]

        init(_ head: String, _ spellings: [String], _ forms: [String]) {
            self.head = " " + head + " "
            all = "," + (spellings + forms).joined(separator: ",") + ","
            twins = spellings.map { ($0, Ijekavian.least($0, head)) }
        }
    }

    private struct Entry: Sendable {
        let head: String, strict: Side, plain: Side
    }

    private let entries: [Entry]

    public init(_ text: String) {
        entries = text.split(separator: "\n").map { line in
            let parts = line.split(separator: "\t", omittingEmptySubsequences: false).map(String.init)
            let twins = parts[1].isEmpty ? [] : parts[1].components(separatedBy: ",")
            let forms = parts[2].isEmpty ? [] : parts[2].components(separatedBy: ",")
            let own = Ijekavian.bare(parts[0])
            return Entry(head: parts[0], strict: Side(own, twins, forms),
                         plain: Side(SearchCore.markless(own), twins.map { SearchCore.markless($0) }, forms.map { SearchCore.markless($0) }))
        }
    }

    // The Ekavian headwords a folded Serbian query spells in Ijekavian, each with its tier as
    // SearchCore.titleTier gives it, a form of the word as its start; nil if none. plain: the
    // query is in plain Latin letters. Its dj stays, unlike in a loose key: djela is Ijekavian,
    // dela is not.
    public func find(_ query: String, _ plain: Bool) -> [String: Int]? {
        let q = Ijekavian.bare(query)
        let word = " " + q + " ", form = "," + q + ","
        var out: [String: Int] = [:]
        for e in entries {
            let s = plain ? e.plain : e.strict
            if !Ijekavian.has(s.all, q) { continue }
            var best = Ijekavian.has(s.all, form) ? 1 : 3
            for (twin, min) in s.twins {
                if twin == q {
                    best = 0
                } else if q.count >= min && twin.hasPrefix(q) {
                    best = Swift.min(best, 1)
                } else if Ijekavian.has(" " + twin + " ", word) && !Ijekavian.has(s.head, word) {
                    best = Swift.min(best, 2)
                }
            }
            if best < 3 { out[e.head] = best }
        }
        return out.isEmpty ? nil : out
    }

    private static func has(_ s: String, _ part: String) -> Bool { s.range(of: part, options: .literal) != nil }

    private static func bare(_ s: String) -> String { s.hasSuffix(" se") ? String(s.dropLast(3)) : s }

    // The letters of a spelling a query has at least to find it by its start: up to the yat and a
    // letter more, so that nije does not find нем (nijem).
    private static func least(_ twin: String, _ head: String) -> Int {
        let n = zip(twin, head).prefix { $0 == $1 }.count
        let m = zip(twin.dropFirst(n).reversed(), head.dropFirst(n).reversed()).prefix { $0 == $1 }.count
        return twin.count - m + 2
    }
}
