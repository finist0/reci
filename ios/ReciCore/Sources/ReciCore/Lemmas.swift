import Foundation

// A tap on a word of the language learned opens the card of its base form: the word as a
// headword, or as a form of one (a noun's case, a form its card lists in "forms", the form of its
// headword in its own examples). The counterpart of data/Lemmas.kt and web/js/lemmas.js;
// tests/lemmas.json keeps the three in step.
//
// No index of all the forms of a deck is kept: it would take megabytes. A card's words are
// looked up when it is shown, among the cards near them (resolve); the few forms far from their
// headword (сам of бити, мене of ја) are kept once per deck (prepare).
public enum Lemmas {
    // A word of a text of a card, or what lies between two words. head: in [ ], the headword in an
    // example; other: in { }, the other language; learned: a word of the language learned, which a
    // tap may open a card by; foreign: a word of the user's language, which a tap may open a card
    // of the other deck by (otherDeck).
    public struct Piece: Equatable {
        public var text: String
        public var word: Bool
        public var head: Bool
        public var other: Bool
        public var learned: Bool
        public var foreign: Bool { word && !learned }
    }

    // The deck a word of the user's language on a card of d opens a card of (all: the decks
    // listed): one that teaches that language, the mirror of d first (ru-sr for sr-ru). nil when
    // there is none, as for English.
    public static func otherDeck(_ d: Deck, _ all: [Deck]) -> Deck? {
        guard !d.words.isEmpty else { return nil }
        return all.first { !$0.words.isEmpty && $0.target == d.native && $0.native == d.target }
            ?? all.first { !$0.words.isEmpty && $0.target == d.native }
    }

    private static let srOnly = Set("јљњћђџЈЉЊЋЂЏ".unicodeScalars)
    private static let ruOnly = Set("ёйщъыьэюяЁЙЩЪЫЬЭЮЯ".unicodeScalars)
    // What ends a clause of a note: a word of the language learned is told from one of the user's
    // by the letters of its clause.
    private static let clauseEnd = Set("«»“”„\"()[]:;.!?—–=+/".unicodeScalars)

    private static func cyrillicLang(_ lang: String) -> Bool { lang == "sr" || lang == "ru" }

    // A letter or a mark, as \p{L} and \p{M}.
    static func isLetter(_ u: Unicode.Scalar) -> Bool {
        switch u.properties.generalCategory {
        case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter,
             .nonspacingMark, .enclosingMark, .spacingMark: return true
        default: return false
        }
    }

    private static func cyrillic(_ s: String) -> Bool {
        s.unicodeScalars.contains { u in
            let v = u.value
            return (0x0400...0x052F).contains(v) || (0x1C80...0x1C8F).contains(v) || (0x2DE0...0x2DFF).contains(v)
                || (0xA640...0xA69F).contains(v) || (0x1E030...0x1E08F).contains(v)
        }
    }

    private static func has(_ s: String, _ set: Set<Unicode.Scalar>) -> Bool { s.unicodeScalars.contains { set.contains($0) } }

    private static func endsClause(_ s: String) -> Bool {
        if has(s, clauseEnd) || s.hasPrefix("-") || s.hasSuffix("-") { return true }
        let u = Array(s.unicodeScalars)
        guard u.count >= 3 else { return false }
        for i in 1..<(u.count - 1) where u[i] == "-" && u[i - 1].properties.isWhitespace && u[i + 1].properties.isWhitespace { return true }
        return false
    }

    // The words of a text of a card and what lies between them. own: the text is in the language
    // learned (an example) rather than in the user's (a note). [x] marks the headword in an
    // example, {x} words of the other language; the marks are not kept. A word is letters with
    // their marks and the hyphens inside it.
    public static func pieces(_ text: String, own: Bool, target: String, native: String) -> [Piece] {
        let cps = Array(text.unicodeScalars)
        var out: [Piece] = []
        var head = false, other = false, word = false
        var buf = String.UnicodeScalarView()
        func flush() {
            if !buf.isEmpty { out.append(Piece(text: String(buf), word: word, head: head, other: other, learned: word && (own ? !other : other))) }
            buf = String.UnicodeScalarView()
        }
        for (i, c) in cps.enumerated() {
            if c == "[" || c == "]" || c == "{" || c == "}" {
                flush()
                switch c {
                case "[": head = true
                case "]": head = false
                case "{": other = true
                default: other = false
                }
                continue
            }
            let letter = isLetter(c) || (c == "-" && word && !buf.isEmpty && i + 1 < cps.count && isLetter(cps[i + 1]))
            if letter != word { flush() }
            word = letter
            buf.append(c)
        }
        flush()
        return own ? out : learnedInNote(out, target: target, native: native)
    }

    // The words of the language learned outside braces in the user's text: by their script where
    // the two languages have different ones. Serbian and Russian share theirs: a word with a
    // letter only one of them has is of that language, and a word without one is of the language
    // learned only in a clause where such words are and none of the user's. A Serbian word in a
    // Russian clause, or a short quote without such a letter, opens nothing: a tap on a Russian
    // word must not open a Serbian card.
    private static func learnedInNote(_ out: [Piece], target: String, native: String) -> [Piece] {
        var result = out
        if cyrillicLang(target) != cyrillicLang(native) {
            for i in result.indices where result[i].word && !result[i].other {
                result[i].learned = cyrillic(result[i].text) == cyrillicLang(target)
            }
            return result
        }
        let own = native == "ru" ? ruOnly : srOnly
        let learned = target == "ru" ? ruOnly : srOnly
        var clause: [Int] = []
        func close() {
            let isLearned = clause.contains { has(result[$0].text, learned) } && !clause.contains { has(result[$0].text, own) }
            for i in clause {
                let t = result[i].text
                result[i].learned = has(t, learned) || (isLearned && !has(t, own))
            }
            clause = []
        }
        for (i, p) in out.enumerated() {
            if p.other { continue }
            if p.word { clause.append(i) } else if endsClause(p.text) { close() }
        }
        close()
        return result
    }

    // --- The forms a card lists ---

    // The labels before the forms in "forms" that give forms of the word itself: cases, the
    // comparative, the definite and short forms, the past, the future, the negation, variants.
    // Aspect partners, the feminine of a noun and other words derived from it are cards of their
    // own. Gender labels give forms of a pronoun or an adjective only.
    private static let formTags: Set<String> = [
        "ген", "gen", "мн", "pl", "ед", "sg", "дат", "dat", "вин", "acc", "ак", "твор", "тв", "инстр", "instr", "зв", "вок", "зват", "voc",
        "лок", "loc", "предл", "prep", "сравн", "comp", "комп", "превосх", "superl", "опр", "опред", "одр", "def", "прош", "буд", "fut",
        "отр", "neg", "вар", "var", "разг", "colloq", "кратко", "кр", "л", "ч", "р",
    ]
    private static let genderTags: Set<String> = ["ж", "f", "м", "m", "ср", "с", "n", "жен", "муж"]

    private static func re(_ p: String) -> NSRegularExpression { try! NSRegularExpression(pattern: p) }
    private static let tag = re(#"^(?:\d+\.?\s*)?(?:\{([^}]+)\}|([a-z]+)\.)\.?:?\s*(?:/\s*)?"#)
    private static let ownBracket = re(#"(^|\s)\([^)]*\)"#)
    private static let ending = re(#"([\p{L}\p{M}]+)\(([\p{L}\p{M}]+)\)"#)

    private static func replace(_ r: NSRegularExpression, _ s: String, _ with: String) -> String {
        r.stringByReplacingMatches(in: s, range: NSRange(s.startIndex..., in: s), withTemplate: with)
    }

    // Letters with their marks and the hyphens inside them, as ^[\p{L}\p{M}]+(?:-[\p{L}\p{M}]+)*$.
    static func oneWord(_ s: String) -> Bool {
        let u = Array(s.unicodeScalars)
        guard let first = u.first, let last = u.last, isLetter(first), isLetter(last) else { return false }
        for (i, c) in u.enumerated() where !isLetter(c) {
            guard c == "-", isLetter(u[i - 1]), isLetter(u[i + 1]) else { return false }
        }
        return true
    }

    // The forms of the word itself that a card's "forms" lists, as written there: "сам, си, је;
    // нисам" of бити, "{ген}./{вин}. мене, ме" of ја, "тог(а)" as тог and тога. Phrases, the words
    // after "+" (the case a preposition takes) and those in a bracket of their own say something
    // else.
    public static func listed(_ forms: String, pos: String = "") -> [String] {
        var out: [String] = []
        if forms.isEmpty { return out }
        let text = replace(ending, replace(ownBracket, forms, "$1;"), "$1/$1$2")
        for part in text.components(separatedBy: ";") {
            var ok = true
            for piece in part.components(separatedBy: ",") {
                var rest = piece.trimmingCharacters(in: .whitespacesAndNewlines)
                if rest.hasPrefix("+") {
                    ok = false
                    continue
                }
                var tags: [String] = []
                while let m = tag.firstMatch(in: rest, range: NSRange(rest.startIndex..., in: rest)), m.range.length > 0 {
                    let g = [1, 2].compactMap { Range(m.range(at: $0), in: rest) }.first
                    tags.append(g.map { String(rest[$0]).trimmingCharacters(in: .whitespacesAndNewlines) } ?? "")
                    rest = String(rest[Range(m.range, in: rest)!.upperBound...])
                }
                if rest.hasPrefix("кратко ") { rest = String(rest.dropFirst(7)) }
                if !tags.isEmpty { ok = tags.allSatisfy { formTags.contains($0) || (pos != "noun" && genderTags.contains($0)) } }
                if !ok { continue }
                for w in rest.components(separatedBy: "/") {
                    let w = w.trimmingCharacters(in: .whitespacesAndNewlines)
                    if oneWord(w) { out.append(w) }
                }
            }
        }
        return out
    }

    // --- Looking words up ---

    // The cards a tap may open: those a card mentions open (Repo.wordByCyr), not the articles.
    static func opens(_ w: Word) -> Bool { w.level > 0 || w.pos == "phrase" }

    // The words in [ ] of a text.
    static func bracketed(_ text: String) -> [String] {
        var out: [String] = []
        var rest = Substring(text)
        while let open = rest.firstIndex(of: "[") {
            let after = rest.index(after: open)
            guard let close = rest[after...].firstIndex(of: "]") else { break }
            out.append(String(rest[after..<close]))
            rest = rest[rest.index(after: close)...]
        }
        return out
    }

    // All the forms by which a card is found besides its headword, folded. A phrase has none: the
    // words in [ ] in its examples are its parts, not its forms.
    static func formsOf(_ w: Word, target: String, data: Forms.Data?) -> Set<String> {
        var out = Set<String>()
        if w.pos == "phrase" { return out }
        func add(_ s: String) { out.insert(SearchCore.fold(s, target)) }
        if target == "sr", let data, w.pos == "noun",
           let p = Forms.noun(pos: w.pos, cyr: w.cyr, gram: w.gram, forms: w.forms, anim: w.anim, data: data) {
            for r in [p.sg, p.pl].compactMap({ $0 }) { for c in Forms.cases { r[c]?.forEach(add) } }
        }
        for f in listed(w.forms, pos: w.pos) { add(f) }
        for e in w.examples {
            for m in bracketed(e.text) where oneWord(Translit.strip(m).trimmingCharacters(in: .whitespacesAndNewlines)) { add(m) }
        }
        // A verb with its се is found by the verb alone: смејати of смејати се.
        let bare = Translit.strip(w.cyr)
        for tail in [" се", " (се)"] where bare.hasSuffix(tail) {
            let verb = String(bare.dropLast(tail.count))
            if !verb.isEmpty && !verb.contains(where: \.isWhitespace) { add(verb) }
        }
        out.remove("")
        out.remove(SearchCore.fold(w.cyr, target))
        return out
    }

    private static func prefix3(_ s: String) -> String { String(String.UnicodeScalarView(s.unicodeScalars.prefix(3))) }

    // Whether a form is near its card's headword: they start alike, or a short noun starts with
    // the same letter (пас, пса; око, очи). A card whose headword is near none of the words looked
    // up need not be looked into.
    private static func shortNoun(_ h: String, _ w: Word) -> Bool { h.unicodeScalars.count <= 4 && w.pos == "noun" }

    private static func near(_ h: String, _ w: Word, _ f: String) -> Bool {
        prefix3(f) == prefix3(h) || (shortNoun(h, w) && f.unicodeScalars.first == h.unicodeScalars.first)
    }

    // Folded strings compared as their scalars, in the order of Kotlin and JavaScript strings.
    private static func before(_ a: String, _ b: String) -> Bool { a.unicodeScalars.lexicographicallyPrecedes(b.unicodeScalars) }

    struct Head {
        let h: String
        let w: Word
    }

    // What a deck needs kept for its lookups: its cards by folded headword, in order, and the forms
    // far from their headword, by folded form.
    public final class Prepared {
        public let target: String
        let data: Forms.Data?
        let heads: [Head]
        let short: [Unicode.Scalar: [Head]]
        let far: [String: Set<String>]
        let byKey: [String: Word]

        init(target: String, data: Forms.Data?, heads: [Head], short: [Unicode.Scalar: [Head]], far: [String: Set<String>], byKey: [String: Word]) {
            self.target = target
            self.data = data
            self.heads = heads
            self.short = short
            self.far = far
            self.byKey = byKey
        }
    }

    public static func prepare(_ words: [Word], target: String, data: Forms.Data?) -> Prepared {
        var heads: [Head] = []
        var short: [Unicode.Scalar: [Head]] = [:]
        var far: [String: Set<String>] = [:]
        var byKey: [String: Word] = [:]
        for w in words where opens(w) {
            byKey[w.key] = w
            let h = SearchCore.fold(w.cyr, target)
            let e = Head(h: h, w: w)
            heads.append(e)
            if shortNoun(h, w), let c = h.unicodeScalars.first { short[c, default: []].append(e) }
            for f in formsOf(w, target: target, data: data) where !near(h, w, f) { far[f, default: []].insert(w.key) }
        }
        heads.sort { before($0.h, $1.h) }
        return Prepared(target: target, data: data, heads: heads, short: short, far: far, byKey: byKey)
    }

    // The cards whose headword starts with p3, the first three letters of a word, or is p3 when
    // the word is shorter.
    private static func startingWith(_ heads: [Head], _ p3: String) -> [Head] {
        var lo = 0, hi = heads.count
        while lo < hi {
            let mid = (lo + hi) / 2
            if before(heads[mid].h, p3) { lo = mid + 1 } else { hi = mid }
        }
        var out: [Head] = []
        var i = lo
        while i < heads.count && heads[i].h.unicodeScalars.starts(with: p3.unicodeScalars) {
            if prefix3(heads[i].h) == p3 { out.append(heads[i]) }
            i += 1
        }
        return out
    }

    // The cards each of the words opens, by the word folded (lookupKey): those it is the headword
    // of, else those it is a form of. «сам» opens its own card, not бити, which it is a form of
    // too; a form of several cards offers them to choose from, the most frequent first. The card the
    // words are on opens none of them, as a word of its own, when the word is its headword or a form
    // of it. Words without a card are left out.
    public static func resolve(_ p: Prepared, _ words: some Collection<String>, self own: String = "") -> [String: [String]] {
        let keys = Set(words.map { SearchCore.fold($0, p.target) }.filter { !$0.isEmpty })
        var exact: [String: Set<String>] = [:]
        var derived: [String: Set<String>] = [:]
        var looked = Set<String>()
        func look(_ e: Head) {
            guard looked.insert(e.w.key).inserted else { return }
            if keys.contains(e.h) { exact[e.h, default: []].insert(e.w.key) }
            for f in formsOf(e.w, target: p.target, data: p.data) where keys.contains(f) && near(e.h, e.w, f) {
                derived[f, default: []].insert(e.w.key)
            }
        }
        for p3 in Set(keys.map(prefix3)) { for e in startingWith(p.heads, p3) { look(e) } }
        for c in Set(keys.compactMap { $0.unicodeScalars.first }) { for e in p.short[c] ?? [] { look(e) } }
        var out: [String: [String]] = [:]
        for k in keys {
            let found = (exact[k] ?? []).union(derived[k] ?? []).union(p.far[k] ?? [])
            if found.isEmpty || found.contains(own) { continue }
            let heads = exact[k] ?? []
            out[k] = (heads.isEmpty ? found : heads).sorted { a, b in
                let ra = p.byKey[a]?.rank ?? 0, rb = p.byKey[b]?.rank ?? 0
                return ra != rb ? ra < rb : before(a, b)
            }
        }
        return out
    }

    // The key a word is looked up by in what resolve gives.
    public static func lookupKey(_ word: String, target: String) -> String { SearchCore.fold(word, target) }
}
