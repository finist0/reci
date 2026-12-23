import Foundation

// The word typed on a card against the word of the card, without the screen. The same as
// typed-answer.js and TypedAnswer.kt; tests/typed-answer.json holds the cases all three run.
//
// The keys are those of the search. Serbian and Russian are folded: stress marks, case, ё, and
// the two scripts of Serbian as one. The other languages stay as written but for case and
// punctuation: fold() takes marks off Latin vowels, and "esta" would pass for "está".
public enum TypedAnswer {
    // The word, the word in plain Latin letters (kuca), a near miss, another word, nothing typed;
    // of the variants of an answer the earlier kind wins.
    public enum Kind: String, CaseIterable { case right, loose, near, wrong, empty }

    // What a near miss is about: «се», the article, the marks of the letters, a slip of the finger.
    public enum Hint: String { case se, article, marks, typo }

    public struct Run: Equatable {
        // A letter of the answer typed without its mark is marked; extra is typed only, missing
        // is in the answer only.
        public enum Kind: String { case equal, marked, extra, missing }
        public let kind: Kind
        public let text: String
    }

    public struct Verdict: Equatable {
        public let kind: Kind
        public let hint: Hint?
        public let diff: [Run]
    }

    private static let maxWords = 3

    private static let articles: [String: Set<String>] = [
        "de": ["der", "die", "das", "ein", "eine"],
        "fr": ["le", "la", "les", "l", "un", "une"],
        "es": ["el", "la", "los", "las", "un", "una"],
        "it": ["il", "lo", "la", "i", "gli", "le", "l", "un", "una", "uno"],
        "pt": ["o", "a", "os", "as", "um", "uma"],
        "nl": ["de", "het", "een"],
    ]

    // Written without spaces: one other character is another word there, not a slip.
    private static let unspaced: Set<String> = ["ja", "zh", "yue", "th", "lo", "km", "my", "bo"]

    // An imported deck may name a script or a region: sr-Latn.
    private static func primary(_ lang: String) -> String { String(lang.lowercased().prefix { $0 != "-" }) }

    // Letters, digits and marks, with one space for whatever stands between them.
    private static func words(_ text: String) -> String {
        var out = String.UnicodeScalarView()
        var gap = false
        for u in text.unicodeScalars {
            guard SearchCore.kept(u) else {
                gap = true
                continue
            }
            if gap && !out.isEmpty { out.append(" ") }
            gap = false
            out.append(u)
        }
        return String(out)
    }

    // An English verb may be written with "to" or without it.
    private static func key(_ text: String, _ p: String) -> String {
        if p == "sr" || p == "ru" { return SearchCore.fold(text, p) }
        let k = words(SearchCore.literalKey(text))
        return p == "en" && k.hasPrefix("to ") ? String(k.dropFirst(3)) : k
    }

    private static func withoutBrackets(_ s: String) -> String {
        s.replacingOccurrences(of: #"\([^()]*\)"#, with: " ", options: .regularExpression)
    }

    // What passes for the answer: all of it, a part of "a / b" or "a; b", the part before a comma
    // ("go, went, gone", "der Hund, -e"), each with the words in brackets and without them.
    private static func variants(_ answer: String) -> [String] {
        let parts = answer.split(omittingEmptySubsequences: false) { $0 == ";" || $0 == "/" }.map(String.init)
        return ([answer] + parts + parts.map { String($0.prefix { $0 != "," }) }).flatMap { [$0, withoutBrackets($0)] }
    }

    // Whether a card of this word asks to type it: not a phrase, nor an article of the reference.
    public static func typeable(_ answer: String, pos: String, lang: String) -> Bool {
        if pos == "phrase" || pos == "compare" || pos == "note" { return false }
        let k = key(withoutBrackets(answer), primary(lang))
        return !k.isEmpty && k.split(separator: " ").count <= maxWords
    }

    // Unicode scalars, not characters: the three languages of the ports count characters differently.
    private static func letters(_ s: String) -> [String] { s.unicodeScalars.map { String($0) } }

    // d[i][j]: the least cost of the first i letters of x made the first j of y, step for a letter
    // put in or left out.
    private static func table(_ x: [String], _ y: [String], step: Int) -> [[Int]] {
        (0...x.count).map { i in (0...y.count).map { j in step * (i + j) } }
    }

    // How many letters to change, put in, leave out or swap with the next one.
    private static func distance(_ x: [String], _ y: [String]) -> Int {
        var d = table(x, y, step: 1)
        for i in x.indices.map({ $0 + 1 }) {
            for j in y.indices.map({ $0 + 1 }) {
                d[i][j] = min(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + (x[i - 1] == y[j - 1] ? 0 : 1))
                if i > 1 && j > 1 && x[i - 1] == y[j - 2] && x[i - 2] == y[j - 1] { d[i][j] = min(d[i][j], d[i - 2][j - 2] + 1) }
            }
        }
        return d[x.count][y.count]
    }

    private static func slips(_ letters: Int) -> Int { letters < 5 ? 0 : letters < 10 ? 1 : 2 }

    private static func withoutSe(_ k: String) -> String {
        k.split(separator: " ").filter { $0 != "se" }.joined(separator: " ")
    }

    private static func withoutArticle(_ k: String, _ articles: Set<String>) -> String {
        guard let at = k.firstIndex(of: " "), articles.contains(String(k[..<at])) else { return k }
        return String(k[k.index(after: at)...])
    }

    private static func unmarked(_ k: String) -> String {
        var out = String.UnicodeScalarView()
        for u in k.decomposedStringWithCanonicalMapping.unicodeScalars where !(0x300...0x36F).contains(u.value) { out.append(u) }
        return String(out).precomposedStringWithCanonicalMapping.replacingOccurrences(of: "ß", with: "ss", options: .literal)
    }

    // The typed key t against the key k of one variant: the kind and what a near miss is about.
    private static func compare(_ t: String, _ k: String, _ p: String, plain: Bool) -> (Kind, Hint?) {
        if t == k { return (.right, nil) }
        let lax = { (s: String) -> String in p == "sr" && plain ? SearchCore.loose(s) : s }
        let a = lax(t), b = lax(k)
        if a == b { return (.loose, nil) }
        if p == "sr" && withoutSe(a) == withoutSe(b) { return (.near, .se) }
        if let own = articles[p], withoutArticle(a, own) == withoutArticle(b, own) { return (.near, .article) }
        if unspaced.contains(p) { return (.wrong, nil) }
        let bare = { (s: String) -> String in unmarked(p == "sr" ? SearchCore.loose(s) : s) }
        if bare(a) == bare(b) { return (.near, .marks) }
        let x = letters(a), y = letters(b)
        return distance(x, y) <= slips(y.filter { $0 != " " }.count) ? (.near, .typo) : (.wrong, nil)
    }

    // The verdict on what was typed for a word: its kind, what a near miss is about, and the
    // letters of both (diff). The best of the variants counts, the first of equals.
    public static func check(_ typed: String, _ answer: String, lang: String) -> Verdict {
        let p = primary(lang), t = key(typed, p)
        if t.isEmpty { return Verdict(kind: .empty, hint: nil, diff: []) }
        let plain = SearchCore.isPlain(typed)
        let order = Kind.allCases
        var best: (kind: Kind, hint: Hint?, variant: String) = (.wrong, nil, answer)
        for v in variants(answer) {
            let k = key(v, p)
            if k.isEmpty { continue }
            let (kind, hint) = compare(t, k, p, plain: plain)
            if order.firstIndex(of: kind)! < order.firstIndex(of: best.kind)! { best = (kind, hint, v) }
        }
        return Verdict(kind: best.kind, hint: best.hint, diff: diff(typed, best.variant, p))
    }

    // The answer a verdict gives: true is «Знаю», false «Не знаю»; a near miss gives none, since
    // only the user can tell a slip from a word not known.
    public static func knows(_ kind: Kind) -> Bool? { kind == .near ? nil : kind == .right || kind == .loose }

    private static func cyrillic(_ s: String) -> Bool { s.unicodeScalars.contains { (0x400...0x4FF).contains($0.value) } }

    // What was typed against the answer, as runs of their keys. Serbian is in Latin letters,
    // unless both are in Cyrillic.
    private static func diff(_ typed: String, _ answer: String, _ p: String) -> [Run] {
        let cyr = p == "sr" && cyrillic(typed) && cyrillic(answer)
        let latin = p == "sr" && !cyr
        func split(_ s: String) -> [String] {
            let all = letters(cyr ? SearchCore.fold(s, "") : key(s, p))
            guard latin else { return all }
            // A keyboard without Serbian types đ as dj: one letter.
            var out = [String]()
            for c in all { if c == "j" && out.last == "d" { out[out.count - 1] = "dj" } else { out.append(c) } }
            return out
        }
        let x = split(typed), y = split(answer)
        func marked(_ a: String, _ b: String) -> Bool { latin && a != b && SearchCore.loose(a) == SearchCore.loose(b) }
        func cost(_ a: String, _ b: String) -> Int { a == b ? 0 : marked(a, b) ? 1 : 3 }
        var d = table(x, y, step: 2)
        for i in x.indices.map({ $0 + 1 }) {
            for j in y.indices.map({ $0 + 1 }) {
                d[i][j] = min(d[i - 1][j - 1] + cost(x[i - 1], y[j - 1]), d[i - 1][j] + 2, d[i][j - 1] + 2)
            }
        }
        // From the end back. Of equal ways a pair of letters goes first, then a letter left out:
        // the order makes the runs the same in the three ports.
        var out = [Run]()
        var extra = "", missing = ""
        func add(_ kind: Run.Kind, _ text: String) {
            if text.isEmpty { return }
            if let first = out.first, first.kind == kind { out[0] = Run(kind: kind, text: text + first.text) } else { out.insert(Run(kind: kind, text: text), at: 0) }
        }
        // Changes in a row read as all that was typed, then all that was meant.
        func flush() {
            add(.missing, missing)
            add(.extra, extra)
            extra = ""
            missing = ""
        }
        var i = x.count, j = y.count
        while i > 0 || j > 0 {
            if i > 0 && j > 0 && d[i][j] == d[i - 1][j - 1] + cost(x[i - 1], y[j - 1]) {
                i -= 1
                j -= 1
                if x[i] == y[j] || marked(x[i], y[j]) {
                    flush()
                    add(x[i] == y[j] ? .equal : .marked, y[j])
                } else {
                    extra = x[i] + extra
                    missing = y[j] + missing
                }
            } else if j > 0 && d[i][j] == d[i][j - 1] + 2 {
                j -= 1
                missing = y[j] + missing
            } else {
                i -= 1
                extra = x[i] + extra
            }
        }
        flush()
        return out
    }
}
