import Foundation

// The word typed on a card against the word of the card, without the screen. The same as
// typed-answer.js and TypedAnswer.kt; tests/typed-answer.json holds the cases all three run.
//
// The keys are those of the search. Serbian and Russian are folded: stress marks, case, ё, and
// the two scripts of Serbian as one; Turkish and Azerbaijani too, for the capital of ı. The other
// languages stay as written but for case and punctuation.
public enum TypedAnswer {
    // The word, the word in plain Latin letters (kuca), a near miss, another word, nothing typed;
    // of the variants of an answer the earlier kind wins.
    public enum Kind: String, CaseIterable { case right, loose, near, wrong, empty }

    // What a near miss is about: «се», the article, the marks of the letters, a slip of the finger,
    // one of several words of the answer, the word of another card with the same translation.
    public enum Hint: String { case se, article, marks, typo, part, synonym }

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
        "en": ["a", "an", "the"],
        "de": ["der", "die", "das", "ein", "eine"],
        "fr": ["le", "la", "les", "l", "un", "une"],
        "es": ["el", "la", "los", "las", "un", "una"],
        "it": ["il", "lo", "la", "i", "gli", "le", "l", "un", "una", "uno"],
        "pt": ["o", "a", "os", "as", "um", "uma"],
        "nl": ["de", "het", "een"],
        "sv": ["en", "ett", "den", "det"],
        "da": ["en", "et", "den", "det"],
        "no": ["en", "ei", "et", "den", "det"],
        "nb": ["en", "ei", "et", "den", "det"],
        "nn": ["ein", "ei", "eit", "den", "det"],
        "el": ["ο", "η", "το", "οι", "τα", "ένας", "μία", "μια", "ένα"],
    ]

    private static let reflexive: [String: Set<String>] = [
        "sr": ["se"], "hr": ["se"], "bs": ["se"], "sh": ["se"], "cnr": ["se"], "sl": ["se", "si"], "cs": ["se", "si"],
        "sk": ["sa", "si"], "pl": ["się"], "bg": ["се"], "mk": ["се"], "de": ["sich"], "nl": ["zich"], "fr": ["se", "s"],
    ]

    // The abbreviations of a dictionary for the object of a verb: jdn./etw. beobachten.
    private static let objects: [String: Set<String>] = [
        "de": ["jdn", "jdm", "jds", "jmd", "jmdn", "jmdm", "jmds", "etw"],
        "en": ["sb", "sth", "smb", "smth"],
        "fr": ["qn", "qc", "qqn", "qqch"],
    ]

    private static let folded: Set<String> = ["sr", "ru", "tr", "az"]

    // The neighbours of Serbian that write đ, which a keyboard without it types as dj.
    private static let dj: Set<String> = ["hr", "bs", "sh", "cnr"]

    // Written without spaces: one other character is another word there, not a slip.
    private static let unspaced: Set<String> = ["ja", "zh", "yue", "th", "lo", "km", "my", "bo"]

    // An imported deck may name a script or a region: sr-Latn.
    static func primary(_ lang: String) -> String { String(lang.lowercased().prefix { $0 != "-" }) }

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

    private static func replace(_ pattern: String, in s: String, with new: String) -> String {
        s.replacingOccurrences(of: pattern, with: new, options: .regularExpression)
    }

    // U+0001 is in no text of a card.
    private static func split(_ s: String, by pattern: String) -> [String] {
        replace(pattern, in: s, with: "\u{1}").components(separatedBy: "\u{1}")
    }

    // The signs a dictionary puts between the parts of one word: auf|fallen, um·schreiben.
    private static let joints = #"(\S)[|·‧\u00ad](?=\S)"#

    // An English verb may be written with "to" or without it.
    private static func key(_ text: String, _ p: String) -> String {
        let s = replace(joints, in: text, with: "$1")
        if folded.contains(p) { return SearchCore.fold(s, p) }
        let k = words(SearchCore.literalKey(s))
        return p == "en" && k.hasPrefix("to ") ? String(k.dropFirst(3)) : k
    }

    private static func withoutBrackets(_ s: String) -> String { replace(#"\([^()]*\)"#, in: s, with: "") }

    // A transcription or a reading: dog [dɒɡ].
    private static func withoutSquare(_ s: String) -> String { replace(#"\[[^\[\]]*\]"#, in: s, with: "") }

    // Outside the brackets: what parts whole answers, what parts the forms or synonyms of one, and
    // a slash that joins single words (le/la collègue).
    private static let breaks = #"(?:[;؛；]|\s[/／]|[/／]\s)(?![^()]*\))"#
    private static let commas = #"[,،、，](?![^()]*\))"#
    private static let slashes = #"[/／](?![^()]*\))"#

    // An article, a reflexive word or an object on its own is no answer, but belongs to what
    // follows.
    private static func minor(_ s: String, _ p: String) -> Bool {
        let k = key(s, p)
        return [articles, reflexive, objects].contains { $0[p]?.contains(k) == true }
    }

    // "le/la petit/petite ami" is "le petit ami" and "la petite ami": the first words of the
    // slashes together, then the second ones.
    private static func sides(_ s: String) -> [String] {
        let ws = split(s, by: #"\s+"#).map { split($0, by: "[/／]") }
        let n = ws.map(\.count).max()!
        return n == 1 ? [] : (0..<n).map { i in ws.map { $0[min(i, $0.count - 1)] }.joined(separator: " ") }
    }

    private static func withoutObjects(_ s: String, _ p: String) -> String {
        split(s, by: #"\s+"#).filter { objects[p]?.contains(key($0, p)) != true }.joined(separator: " ")
    }

    // The ways to write one answer: with the words or letters in brackets and without them, each
    // side of a slash, without the abbreviation of an object.
    private static func ways(_ s: String, _ p: String) -> [String] {
        [s, replace("[()]", in: s, with: ""), withoutBrackets(s)].flatMap { [$0] + sides($0) }.flatMap { [$0, withoutObjects($0, p)] }
    }

    // What passes for the answer: all of it, a part of "a / b" or "a; b", the part before a comma
    // ("go, went, gone", "der Hund, -e"). And what is only one of its words: the parts after a
    // comma and the sides of a slash that joins them ("der Hund/die Hunde").
    private static func variants(_ answer: String, _ p: String) -> (full: [String], part: [String]) {
        let whole = withoutSquare(answer)
        let trim = { (s: String) -> String in s.trimmingCharacters(in: .whitespacesAndNewlines) }
        var parts = [String]()
        for s in split(whole, by: breaks) {
            if let last = parts.last, minor(last, p) { parts[parts.count - 1] = trim(last) + "/" + trim(s) } else { parts.append(s) }
        }
        // "Haus, das" does not ask for "das", "der, die, das" does. After "-" comes an ending.
        var rest = [String]()
        for s in parts {
            let pieces = split(s, by: commas)
            let list = minor(pieces[0], p)
            rest += pieces.dropFirst().filter { piece in
                let ending = trim(piece).first.map { "-–~".contains($0) } == true
                return !ending && (list || !minor(piece, p))
            }
            rest += split(s, by: slashes).filter { !minor($0, p) }
        }
        let heads = parts.map { split($0, by: commas)[0] }
        return (([whole] + parts + heads).flatMap { ways($0, p) }, rest.flatMap { ways($0, p) })
    }

    // Whether a card of this word asks to type it: not a phrase, nor an article of the reference,
    // nor a text of a deck far longer than a word, whose variants take long to make.
    private static let longest = 1024
    public static func typeable(_ answer: String, pos: String, lang: String) -> Bool {
        if pos == "phrase" || pos == "compare" || pos == "note" || answer.utf16.count > longest { return false }
        let k = key(withoutBrackets(withoutSquare(answer)), primary(lang))
        return !k.isEmpty && k.split(separator: " ").count <= maxWords
    }

    // The one way to write the answer that letter tiles build (LetterTiles), with what stands before
    // the word itself and is given: an article, the "to" of an English verb. A phrase is whole with
    // its commas.
    static func whole(_ answer: String, lang: String, phrase: Bool = false) -> (given: String, text: String) {
        let p = primary(lang), plain = withoutSquare(answer)
        let part = split(plain, by: breaks)[0]
        let some = (phrase ? [part] : [split(part, by: commas)[0], part]).map(withoutBrackets).first { !key($0, p).isEmpty && !minor($0, p) }
        let all = replace(joints, in: some ?? replace("[()]", in: plain, with: " "), with: "$1").trimmingCharacters(in: .whitespacesAndNewlines)
        // The first side of a slash: "le" of le/la, but all of "der Hund" of der Hund/die Hunde.
        var words = [String]()
        for word in split(all, by: #"\s+"#) {
            let sides = split(word, by: "[/／]")
            words.append(sides[0])
            if sides.count > 1 && minor(sides[1], p) && !minor(sides[0], p) { break }
        }
        let text = withoutObjects(words.joined(separator: " "), p)
        guard let r = text.range(of: #"^\p{L}+(?:['’]|\s+)(?=\S)"#, options: .regularExpression) else { return ("", text) }
        let lead = String(text[r]), rest = String(text[r.upperBound...])
        let article = articles[p]?.contains(key(lead, p)) == true || p == "en" && key(lead, "") == "to"
        return article && !rest.components(separatedBy: " ").allSatisfy({ minor($0, p) }) ? (lead, rest) : ("", text)
    }

    // Every way to write the answer that passes for it.
    static func accepted(_ answer: String, lang: String) -> [String] { variants(answer, primary(lang)).full }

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

    private static func without(_ k: String, _ some: Set<String>) -> String {
        k.split(separator: " ").filter { !some.contains(String($0)) }.joined(separator: " ")
    }

    private static func withoutArticle(_ k: String, _ articles: Set<String>) -> String {
        guard let at = k.firstIndex(of: " "), articles.contains(String(k[..<at])) else { return k }
        return String(k[k.index(after: at)...])
    }

    // The vowel points of Hebrew and Arabic: most texts leave them out.
    private static func point(_ u: Unicode.Scalar) -> Bool {
        switch u.value {
        case 0x591...0x5BD, 0x5BF, 0x5C1, 0x5C2, 0x5C4, 0x5C5, 0x5C7, 0x64B...0x652, 0x670: return true
        default: return false
        }
    }

    private static func withoutPoints(_ s: String) -> String {
        var out = String.UnicodeScalarView()
        for u in s.unicodeScalars where !point(u) { out.append(u) }
        return String(out)
    }

    private static func unmarked(_ k: String) -> String {
        var out = String.UnicodeScalarView()
        for u in k.decomposedStringWithCanonicalMapping.unicodeScalars where !(0x300...0x36F).contains(u.value) { out.append(u) }
        return SearchCore.loosen(withoutPoints(String(out)).precomposedStringWithCanonicalMapping)
    }

    // The typed key t against the key k of one variant: the kind and what a near miss is about.
    private static func compare(_ t: String, _ k: String, _ p: String, plain: Bool) -> (Kind, Hint?) {
        if t == k { return (.right, nil) }
        // Not by loose(): it takes the "dj" of подједнако for đ too, and "podednako" would pass.
        if p == "sr" && plain {
            let spelled = k.replacingOccurrences(of: "đ", with: "dj", options: .literal)
            if t == SearchCore.loosen(k) || t == SearchCore.loosen(spelled) { return (.loose, nil) }
        }
        // đ typed as dj is a mark left out. Only where the answer has đ: the dj of odjednom is
        // two letters.
        if dj.contains(p), t.contains("dj"), k.contains("đ") {
            let one = { (s: String) -> String in s.replacingOccurrences(of: "dj", with: "đ", options: .literal) }
            let (kind, hint) = compare(one(t), one(k), p, plain: plain)
            if kind != .wrong { return (.near, hint ?? .marks) }
        }
        let lax = { (s: String) -> String in p == "sr" && plain ? SearchCore.loose(s) : s }
        let a = lax(t), b = lax(k)
        if a != b, let own = reflexive[p], without(a, own) == without(b, own) { return (.near, .se) }
        if let own = articles[p], withoutArticle(a, own) == withoutArticle(b, own) { return (.near, .article) }
        if unspaced.contains(p) { return (.wrong, nil) }
        let bare = { (s: String) -> String in unmarked(p == "sr" ? SearchCore.loose(s) : s) }
        if bare(a) == bare(b) { return (.near, .marks) }
        let x = letters(a), y = letters(b)
        return distance(x, y) <= slips(y.filter { $0 != " " }.count) ? (.near, .typo) : (.wrong, nil)
    }

    // One word of several, typed as it is, says more than a near miss of the whole.
    private static func rank(_ kind: Kind, _ hint: Hint?) -> Int {
        let place = { (k: Kind) -> Int in 2 * Kind.allCases.firstIndex(of: k)! }
        return hint == .part ? place(.near) - 1 : place(kind)
    }

    private static func passes(_ kind: Kind) -> Bool { kind == .right || kind == .loose }

    // The verdict on what was typed for a word: its kind, what a near miss is about, and the
    // letters of both (diff). The best of the variants counts, the first of equals. synonyms gives
    // the words of other cards that the question of this one asks for as well; it reads the whole
    // deck, so it is called only for an answer that does not pass.
    public static func check(_ typed: String, _ answer: String, lang: String, synonyms: () -> [String] = { [] }) -> Verdict {
        let p = primary(lang)
        if key(typed, p).isEmpty { return Verdict(kind: .empty, hint: nil, diff: []) }
        let plain = SearchCore.isPlain(typed)
        let pointed = typed.unicodeScalars.contains(where: point)
        var found: (kind: Kind, hint: Hint?, typed: String, answer: String)?
        func weigh(_ v: String, partial: Bool) {
            // Points count only where both have them.
            let points = pointed && v.unicodeScalars.contains(where: point)
            let x = points ? typed : withoutPoints(typed), y = points ? v : withoutPoints(v)
            let k = key(y, p)
            if k.isEmpty { return }
            var (kind, hint) = compare(key(x, p), k, p, plain: plain)
            if partial && passes(kind) { (kind, hint) = (.near, .part) }
            if let best = found, rank(kind, hint) >= rank(best.kind, best.hint) { return }
            found = (kind, hint, x, y)
        }
        let (full, part) = variants(answer, p)
        for v in full { weigh(v, partial: false) }
        for v in part { weigh(v, partial: true) }
        let best = found!
        let guess = best.kind == .wrong || best.hint == .typo || best.hint == .marks
        if guess && synonyms().contains(where: { passes(check(typed, $0, lang: lang).kind) }) { return Verdict(kind: .near, hint: .synonym, diff: []) }
        return Verdict(kind: best.kind, hint: best.hint, diff: diff(best.typed, best.answer, p))
    }

    // The words of the other cards of the deck that the translation of w asks for as well: the
    // same part of speech and a translation in common.
    public static func synonyms(_ w: Word, _ words: [Word]) -> [String] {
        let senses = { (c: Word) -> [String] in c.meanings.flatMap { SearchCore.items($0.lowercased()) } }
        let own = Set(senses(w))
        return words.filter { c in c.key != w.key && c.pos == w.pos && senses(c).contains(where: own.contains) }.map(\.cyr)
    }

    // The answer a verdict gives: true is «Знаю», false «Не знаю»; a near miss gives none, since
    // only the user can tell a slip from a word not known.
    public static func knows(_ kind: Kind) -> Bool? { kind == .near ? nil : passes(kind) }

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
