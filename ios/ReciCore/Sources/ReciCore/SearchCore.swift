import Foundation

// The search over the cards and the reference of one or more decks, without the screen: text
// folding, the fields of a card, match tiers, order and sections. The same as SearchCore.kt and
// web/js/search.js; tests/search-text.json and tests/search.json hold the cases all three run.
// Strings are compared by their UTF-16 units, as Kotlin and JavaScript compare them, not by
// Swift's characters.
public enum SearchCore {
    // A field of a card or of a section of the reference, folded: the language it is in, its
    // strict key and its loose one.
    public struct Field {
        public let lang: String
        public let strict: String
        public let loose: String
    }

    // A card or a section of the reference: its type, its place among the articles (a note
    // before a section of the reference), its frequency rank, its headwords in its own language
    // and the items of its translations folded.
    struct Doc {
        let key: String
        let type: String
        let order: Int
        let rank: Int
        let titles: [Field]
        let trans: [Field]
        var literal = false
        var imported = false
        let raw: () -> [(String, String)]
    }

    // The search index of a deck; the text is folded on the first search that asks for it. The
    // places in docs of the imported cards by other keys of their headwords: forms and looseForms,
    // by the forms of a Serbian headword, strict and loose; stems, by the stems of the words of a
    // headword, loose. stemmer makes a stemmer of the language of the deck, nil for none.
    public final class Index {
        public let deck: Deck
        let docs: [Doc]
        let forms: [String: [Int]]
        let looseForms: [String: [Int]]
        let stems: [String: [Int]]
        let stemmer: (() -> (String) -> String)?
        private var folded: [[Field]]?
        private let lock = NSLock()

        init(deck: Deck, docs: [Doc], forms: [String: [Int]] = [:], looseForms: [String: [Int]] = [:],
             stems: [String: [Int]] = [:], stemmer: (() -> (String) -> String)? = nil) {
            self.deck = deck
            self.docs = docs
            self.forms = forms
            self.looseForms = looseForms
            self.stems = stems
            self.stemmer = stemmer
        }

        var texts: [[Field]] {
            lock.lock()
            defer { lock.unlock() }
            if let folded { return folded }
            let all = docs.map { SearchCore.fields($0.raw(),literal:$0.literal,imported:$0.imported) }
            folded = all
            return all
        }
    }

    public struct Section: Equatable, Identifiable {
        public let lang: String
        public let type: String
        public let hits: [String]
        public var total: Int { hits.count }
        public var id: String { "\(lang):\(type)" }
    }

    // What a search asks: learn, the language learned, whose sections come first; dir, the
    // language of the query ("" for any); off, the types left out; inText, «Перевод»: whether
    // the translations and the text of the cards are searched too, not only their headwords;
    // skipText, the text left out even so, for a first pass at once while the text is folded.
    public struct Settings {
        public var learn: String
        public var dir: String
        public var off: Set<String>
        public var inText: Bool
        public var skipText: Bool
        // By which an Ijekavian spelling finds the Ekavian headword.
        public var ijekavian: Ijekavian?

        public init(learn: String = "", dir: String = "", off: Set<String> = [], inText: Bool = false, skipText: Bool = false, ijekavian: Ijekavian? = nil) {
            (self.learn, self.dir, self.off, self.inText, self.skipText, self.ijekavian) = (learn, dir, off, inText, skipText, ijekavian)
        }
    }

    public static let types = ["words", "compare", "articles"]

    // Text needs two letters at least: a single one would find most cards.
    public static let textMin = 2

    // The 30 Serbian Cyrillic letters in lower case, as Translit.toLatin writes them, by code
    // from U+0400.
    private static let latin: [String.UnicodeScalarView?] = {
        var a = [String.UnicodeScalarView?](repeating: nil, count: 0x60)
        let pairs: [(Unicode.Scalar, String)] = [
            ("а", "a"), ("б", "b"), ("в", "v"), ("г", "g"), ("д", "d"), ("ђ", "đ"), ("е", "e"), ("ж", "ž"), ("з", "z"),
            ("и", "i"), ("ј", "j"), ("к", "k"), ("л", "l"), ("љ", "lj"), ("м", "m"), ("н", "n"), ("њ", "nj"), ("о", "o"),
            ("п", "p"), ("р", "r"), ("с", "s"), ("т", "t"), ("ћ", "ć"), ("у", "u"), ("ф", "f"), ("х", "h"), ("ц", "c"),
            ("ч", "č"), ("џ", "dž"), ("ш", "š"),
        ]
        for (c, l) in pairs { a[Int(c.value) - 0x400] = l.unicodeScalars }
        return a
    }()

    // Characters NFC and NFD leave alone, as in search.js: ASCII and Latin-1 up to the accented
    // letters, đ, the Serbian and Russian Cyrillic letters but й, ё and those with marks, and the
    // punctuation of U+2010-U+205E. Text of them only needs neither, the common case: a deck has
    // tens of thousands of fields.
    private static let decomposable: Set<UInt32> = [0x400, 0x401, 0x403, 0x407, 0x40C, 0x40D, 0x40E, 0x419, 0x439, 0x450, 0x451, 0x453, 0x457, 0x45C, 0x45D, 0x45E]

    private static func stable(_ v: UInt32) -> Bool {
        if v < 0xC0 || v == 0x110 || v == 0x111 { return true }
        if (0x400...0x45F).contains(v) { return !decomposable.contains(v) }
        return (0x2010...0x2027).contains(v) || (0x2030...0x205E).contains(v)
    }

    // Й and ё are NFC as they are, and NFD gives them no mark Translit.copied takes off.
    private static func noMarks(_ v: UInt32) -> Bool { stable(v) || v == 0x401 || v == 0x419 || v == 0x439 || v == 0x451 }

    // Letters, decimal digits and combining marks stay in a key.
    static func kept(_ u: Unicode.Scalar) -> Bool {
        let v = u.value
        if v < 0x80 { return (0x61...0x7A).contains(v) || (0x30...0x39).contains(v) || (0x41...0x5A).contains(v) }
        if (0x400...0x4FF).contains(v) { return v != 0x482 }
        if (0x300...0x36F).contains(v) { return true }
        switch u.properties.generalCategory {
        case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter,
             .decimalNumber, .nonspacingMark, .spacingMark, .enclosingMark:
            return true
        default:
            return false
        }
    }

    private static func appendLatin(_ u: Unicode.Scalar, to out: inout String.UnicodeScalarView) {
        let v = u.value
        if (0x400...0x45F).contains(v), let l = latin[Int(v) - 0x400] { out.append(contentsOf: l) } else { out.append(u) }
    }

    // Serbian by its primary subtag: an imported deck may name its script or region (sr-Latn).
    public static func serbian(_ lang: String) -> Bool { lang == "sr" || lang.hasPrefix("sr-") }

    // Our decks mark stress on Latin vowels too: Serbian in Latin letters, quoted in their Russian
    // and English text. In another language an acute or a grave on a Latin vowel is a letter of
    // its own (é), and only the stress marks of Cyrillic vowels go.
    private static func latinStress(_ lang: String) -> Bool { lang.isEmpty || lang == "ru" || lang == "en" || serbian(lang) }

    // Turkish and Azerbaijani have a dotless ı: I is its capital, İ that of i.
    private static func turkic(_ lang: String) -> Bool {
        let primary = lang.split(separator: "-", omittingEmptySubsequences: false).first.map(String.init) ?? lang
        return primary == "tr" || primary == "az"
    }

    // The key a text is looked up by, in the language it is in:
    // 1. stress and length marks off, as Translit.copied takes them (only those of Cyrillic vowels
    //    in a language other than ours, as Translit.strip does);
    // 2. NFC, lower case (Turkish I as ı), ё as е;
    // 3. brackets [ ] { } off, any run of characters other than letters, decimal digits and
    //    combining marks a single space, no space at the ends;
    // 4. Serbian in Latin letters: NFD, the 30 Serbian Cyrillic letters as Translit.toLatin
    //    writes them in lower case, NFC; so кућа and kuća are one key.
    // Done in one pass over the text, with checks that only spare work.
    public static func fold(_ text: String, _ lang: String) -> String {
        var s = text
        if !s.unicodeScalars.allSatisfy({ noMarks($0.value) }) {
            s = (latinStress(lang) ? Translit.copied(s) : Translit.strip(s)).precomposedStringWithCanonicalMapping
        }
        if turkic(lang) { s = s.replacingOccurrences(of: "I", with: "ı", options: .literal).replacingOccurrences(of: "İ", with: "i", options: .literal) }
        s = s.lowercased()
        // A Serbian letter with a mark goes into Latin letters apart from it (NFD), so the text of
        // such letters is put into Latin after the pass.
        let later = serbian(lang) && !s.unicodeScalars.allSatisfy { stable($0.value) || $0 == "ё" }
        let sr = serbian(lang) && !later
        var out = String.UnicodeScalarView()
        var gap = false
        for u0 in s.unicodeScalars {
            if u0 == "[" || u0 == "]" || u0 == "{" || u0 == "}" { continue }
            guard kept(u0) else {
                gap = true
                continue
            }
            if gap && !out.isEmpty { out.append(" ") }
            gap = false
            let u: Unicode.Scalar = u0 == "ё" ? "е" : u0
            if sr { appendLatin(u, to: &out) } else { out.append(u) }
        }
        guard later else { return String(out) }
        var lat = String.UnicodeScalarView()
        for u in String(out).decomposedStringWithCanonicalMapping.unicodeScalars { appendLatin(u, to: &lat) }
        return String(lat).precomposedStringWithCanonicalMapping
    }

    // A folded Serbian key without the letters a keyboard without Serbian lacks: kuća as kuca,
    // đak and djak as dak, džep as dzep. Other languages have none: their loose key is the
    // strict one.
    public static func loose(_ key: String) -> String {
        // Most keys have none: the same string, not a copy of it.
        if !key.unicodeScalars.contains(where: { $0 == "č" || $0 == "ć" || $0 == "š" || $0 == "ž" || $0 == "đ" }) && !key.contains("dj") { return key }
        var out = String.UnicodeScalarView()
        for u in key.unicodeScalars { out.append(Unicode.Scalar(looseOf(u.value)) ?? u) }
        return String(out).replacingOccurrences(of: "dj", with: "d", options: .literal)
    }

    // The same with its dj left.
    static func markless(_ key: String) -> String {
        var out = String.UnicodeScalarView()
        for u in key.unicodeScalars { out.append(Unicode.Scalar(looseOf(u.value)) ?? u) }
        return String(out)
    }

    // A letter of a folded Serbian key as a keyboard without Serbian types it.
    private static func looseOf(_ v: UInt32) -> UInt32 {
        switch v {
        case 0x10D, 0x107: return 0x63 // č ć
        case 0x161: return 0x73 // š
        case 0x17E: return 0x7A // ž
        case 0x111: return 0x64 // đ
        default: return v
        }
    }

    // A folded key of an imported card in a language other than Serbian without what a keyboard
    // of another language lacks: the marks of Latin letters (é ü ñ å as e u n a) and the Latin
    // letters NFD leaves whole (ß ø ł æ œ ı đ ð þ). Other scripts keep their marks: a vowel sign
    // of Hindi or the dakuten of Japanese is part of the letter.
    public static func loosen(_ key: String) -> String {
        if key.unicodeScalars.allSatisfy({ $0.value < 0xC0 }) { return key }
        var out = String.UnicodeScalarView()
        var latin = false
        for u in key.decomposedStringWithCanonicalMapping.unicodeScalars {
            let v = u.value
            if (0x300...0x36F).contains(v) {
                if !latin { out.append(u) }
                continue
            }
            latin = (0x61...0x7A).contains(v) || (0xC0...0x24F).contains(v) || (0x1E00...0x1EFF).contains(v)
            switch u {
            case "ß": out.append(contentsOf: "ss".unicodeScalars)
            case "ø": out.append("o")
            case "ł": out.append("l")
            case "æ": out.append(contentsOf: "ae".unicodeScalars)
            case "œ": out.append(contentsOf: "oe".unicodeScalars)
            case "ı": out.append("i")
            case "đ", "ð": out.append("d")
            case "þ": out.append(contentsOf: "th".unicodeScalars)
            default: out.append(u)
            }
        }
        return String(out).precomposedStringWithCanonicalMapping
    }

    // A query in plain Latin letters says nothing of the marks it lacks: it is looked up loosely,
    // and frequency alone tells кућа from куца. One with marks or in Cyrillic is looked up as
    // written.
    public static func isPlain(_ query: String) -> Bool {
        Translit.copied(query).precomposedStringWithCanonicalMapping.lowercased().unicodeScalars.allSatisfy { $0.value < 128 }
    }

    private static func isRussian(_ lang: String) -> Bool { lang == "ru" || lang.hasPrefix("ru-") }

    // A letter of a Russian field as a Serbian keyboard types it, the way Pravopis transcribes
    // Russian: ь and ъ dropped, э as е, ы as и, щ as шч. nil for a letter that stays.
    private static func softOf(_ u: Unicode.Scalar) -> String? {
        switch u {
        case "ь", "ъ": return ""
        case "э": return "е"
        case "ы": return "и"
        case "щ": return "шч"
        default: return nil
        }
    }

    // A folded Russian key in those letters: its loose key.
    public static func ruSoft(_ key: String) -> String {
        guard key.unicodeScalars.contains(where: { softOf($0) != nil }) else { return key }
        var out = String.UnicodeScalarView()
        for u in key.unicodeScalars {
            if let l = softOf(u) { out.append(contentsOf: l.unicodeScalars) } else { out.append(u) }
        }
        return String(out)
    }

    // A letter of a soft key as plain Latin letters type it: ш ж ч as с з ц.
    private static func roughOf(_ u: Unicode.Scalar) -> Unicode.Scalar {
        switch u {
        case "ш": return "с"
        case "ж": return "з"
        case "ч": return "ц"
        default: return u
        }
    }

    private static func ruRough(_ key: String) -> String {
        guard key.unicodeScalars.contains(where: { roughOf($0) != $0 }) else { return key }
        var out = String.UnicodeScalarView()
        for u in key.unicodeScalars { out.append(roughOf(u)) }
        return String(out)
    }

    private static let ruLetters: [Unicode.Scalar: String] = [
        "a": "а", "b": "б", "c": "ц", "č": "ч", "ć": "ч", "d": "д", "đ": "дж", "e": "е", "f": "ф", "g": "г", "h": "х", "i": "и",
        "k": "к", "l": "л", "m": "м", "n": "н", "o": "о", "p": "п", "r": "р", "s": "с", "š": "ш", "t": "т", "u": "у", "v": "в",
        "y": "и", "z": "з", "ž": "ж",
    ]

    // The vowel a j before it makes: ja я, je and jo е (ё folds to е), ju ю; ji is ьи, soft и.
    private static let jVowels: [Unicode.Scalar: String] = ["a": "я", "e": "е", "o": "е", "u": "ю"]

    // Letters a Russian word is typed with on a Serbian keyboard and not on a Russian one.
    private static let serbianLetters = Set("abcdefghijklmnopqrstuvwxyzčćđšžјљњћђџ".unicodeScalars)

    // Letters only a Russian keyboard types: a query with one is looked up as written.
    private static let russianOnly = Set("ьъэыщ".unicodeScalars)

    // A folded Russian key with the Serbian letters of either alphabet in it as Russian ones,
    // soft. The Cyrillic ones go into Latin letters first, so that ја is ja.
    private static func asRussian(_ key: String) -> String {
        var view = String.UnicodeScalarView()
        for u in key.unicodeScalars { appendLatin(u, to: &view) }
        let s = Array(view)
        var out = ""
        var i = 0
        while i < s.count {
            let c = s[i], next = i + 1 < s.count ? s[i + 1] : nil
            if c == "d" && next == "ž" {
                out += "дж"
                i += 1
            } else if (c == "l" || c == "n") && next == "j" && (i + 2 >= s.count || jVowels[s[i + 2]] == nil) {
                out += ruLetters[c]!
                i += 1
            } else if c == "j" {
                if let next, let v = jVowels[next] {
                    out += v
                    i += 1
                } else if next != "i" {
                    out += "й"
                }
            } else {
                out += ruLetters[c] ?? String(Character(c))
            }
            i += 1
        }
        return ruSoft(out)
    }

    // The Russian key of a query typed on a Serbian keyboard; in plain Latin letters, rough.
    public static func ruQuery(_ query: String) -> String {
        let key = asRussian(fold(query, "ru"))
        return isPlain(query) ? ruRough(key) : key
    }

    // The key of a field a query is matched against: strict, loose (the soft one of a Russian
    // field) or rough.
    private enum Mode { case strict, loose, rough }

    // soft: what only this key finds comes after what is as typed.
    private struct Query {
        let q: String, sq: String, mode: Mode, soft: Int

        init(_ q: String, _ mode: Mode, soft: Int = 0) { (self.q, self.sq, self.mode, self.soft) = (q, " " + q, mode, soft) }
    }

    // The keys a query is looked up by in one language, each with the key of a field it is
    // matched against. learn: the language learned. A query in plain Latin letters is loose. In
    // a Russian pair a Russian field is also looked up by the letters of a Serbian keyboard: a
    // query with them as Russian, soft or, in plain Latin letters, rough; one without them as
    // typed and then soft. One with a letter only a Russian keyboard types finds only itself.
    private static func queryKeys(_ query: String, _ lang: String, _ plain: Bool, _ learn: String) -> [Query] {
        let key = fold(query, lang)
        if key.isEmpty { return [] }
        if !isRussian(lang) || !isRussian(learn) {
            // Plain Turkish I folds to ı: loosened as a loose key is.
            return [plain ? Query(serbian(lang) ? loose(key) : loosen(key), .loose) : Query(key, .strict)]
        }
        if key.unicodeScalars.contains(where: serbianLetters.contains) {
            return [Query(key, .strict), Query(ruQuery(query), plain ? .rough : .loose)]
        }
        if key.unicodeScalars.contains(where: russianOnly.contains) { return [Query(key, .strict)] }
        return [Query(key, .strict), Query(key, .loose, soft: 1)]
    }

    private static func key(_ f: Field, _ mode: Mode) -> String {
        switch mode {
        case .strict: return f.strict
        case .loose: return f.loose
        case .rough: return ruRough(f.loose)
        }
    }

    // The keys of a query in one language.
    private struct Queries {
        let keys: [Query]
        private let rough: String?
        private let soft: Bool
        let twins: [String: Int]?

        init(_ keys: [Query], twins: [String: Int]? = nil) {
            (self.keys, self.twins) = (keys, twins)
            if let last = keys.last, last.mode == .rough { rough = last.q } else { rough = nil }
            soft = (keys.last?.soft ?? 0) > 0 && keys[0].q.unicodeScalars.allSatisfy { (0x400...0x4ff).contains($0.value) || $0 == " " }
        }

        // Whether a field may match, so that few Russian fields are matched by both keys of a
        // query. In plain Latin letters: only if a word of the soft key starts as typed or as the
        // rough key, and only such fields are made rough. In Cyrillic, without a letter the soft
        // key changes: only if a word of it starts as typed.
        func mayFind(_ f: Field) -> Bool {
            guard let rough else { return !soft || starts(f.loose, keys[0].q) || has(f.loose, keys[0].sq) }
            let typed = keys[0].q.unicodeScalars
            var rest = f.loose.unicodeScalars[...]
            while true {
                if rest.starts(with: typed) || rest.starts(with: rough.unicodeScalars, by: { roughOf($0) == $1 }) { return true }
                guard let gap = f.loose.utf8[rest.startIndex...].firstIndex(of: 0x20) else { return false }
                rest = rest[f.loose.utf8.index(after: gap)...]
            }
        }
    }

    private static func starts(_ s: String, _ prefix: String) -> Bool { s.utf16.starts(with: prefix.utf16) }

    private static func has(_ s: String, _ part: String) -> Bool { s.range(of: part, options: .literal) != nil }

    // How well a field matches: 0 all of it, 1 its start, 2 the start of a word in it; text only
    // by the start of a word, 3. -1 when it does not.
    public static func titleTier(_ field: String, _ q: String, _ sq: String? = nil) -> Int {
        if field.utf16.elementsEqual(q.utf16) { return 0 }
        if starts(field, q) { return 1 }
        return has(field, sq ?? " " + q) ? 2 : -1
    }

    public static func textTier(_ field: String, _ q: String, _ sq: String? = nil) -> Int {
        starts(field, q) || has(field, sq ?? " " + q) ? 3 : -1
    }

    // Text in a deck's own language n with words of its other language t in {…}: the two parts,
    // each in its language.
    private static func split(_ text: String, _ n: String, _ t: String, _ out: inout [(String, String)]) {
        if text.isEmpty { return }
        guard text.contains("{") else {
            out.append((n, text))
            return
        }
        var own = "", other = ""
        var i = text.startIndex
        while i < text.endIndex {
            guard let open = text[i...].firstIndex(of: "{"),
                  let close = text[text.index(after: open)...].firstIndex(of: "}") else {
                own += text[i...]
                break
            }
            own += text[i..<open] + " "
            other += text[text.index(after: open)..<close] + " "
            i = text.index(after: close)
        }
        out.append((n, own))
        if !other.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { out.append((t, other)) }
    }

    private static func trim(_ s: String) -> String { s.trimmingCharacters(in: .whitespacesAndNewlines) }

    // The items of a translation as headwords: parted by commas and semicolons outside brackets,
    // without their notes in brackets.
    public static func items(_ meaning: String) -> [String] {
        var parts: [String] = []
        var depth = 0
        var cur = ""
        for ch in meaning {
            if ch == "(" { depth += 1 }
            if ch == ")" { depth = max(0, depth - 1) }
            if (ch == "," || ch == ";") && depth == 0 {
                parts.append(cur)
                cur = ""
            } else {
                cur.append(ch)
            }
        }
        parts.append(cur)
        return parts.map(bare).filter { !$0.isEmpty }
    }

    // A headword without a note in brackets at its start or its end: "(о человеке) добрый" is
    // "добрый", "что (союз)" is "что".
    public static func bare(_ item: String) -> String {
        var s = trim(item)
        if s.hasPrefix("("), let close = s.firstIndex(of: ")") { s = trim(String(s[s.index(after: close)...])) }
        if s.hasSuffix(")"), let open = s.lastIndex(of: "(") {
            let inside = s[s.index(after: open)..<s.index(before: s.endIndex)]
            if !inside.contains(")") { s = trim(String(s[..<open])) }
        }
        return s
    }

    private static func typeOf(_ w: Word) -> String {
        switch w.pos {
        case "compare": return "compare"
        case "note": return "articles"
        default: return "words"
        }
    }

    private static func examples(_ w: Word, _ d: Deck, _ out: inout [(String, String)]) {
        for e in w.examples {
            if !e.text.isEmpty { out.append((d.target, e.text)) }
            split(e.tr, d.native, d.target, &out)
        }
    }

    // The translations of a card: a comparison and a note have none, their meanings are titles.
    private static func meaningsOf(_ w: Word) -> [String] { w.pos == "compare" || w.pos == "note" ? [] : w.meanings }

    // The headwords of a card in its own language: what is found without «Перевод».
    private static func cardTitles(_ w: Word, _ d: Deck) -> [(String, String)] {
        var out: [(String, String)] = []
        switch w.pos {
        case "compare":
            for part in w.cyr.components(separatedBy: " · ") { out.append((d.target, part)) }
        case "note":
            split(w.cyr, d.native, d.target, &out)
        default:
            out.append((d.target, w.cyr))
        }
        return out
    }

    // The items of a card's translations: with «Перевод» they match as headwords do, just after
    // them, but by two letters at least, as the text: one letter finds headwords only. A phrase
    // is translated by a phrase, whose commas are its own ("я слышал, что"): it is one item.
    private static func cardTranslations(_ w: Word, _ d: Deck) -> [(String, String)] {
        var out: [(String, String)] = []
        for m in meaningsOf(w) {
            for item in w.pos == "phrase" ? [bare(m)] : items(m) where !item.isEmpty { split(item, d.native, d.target, &out) }
        }
        return out
    }

    // The text of a card: its translations, both lines of its examples and its note.
    private static func cardTexts(_ w: Word, _ d: Deck) -> [(String, String)] {
        var out: [(String, String)] = []
        for m in meaningsOf(w) { split(m, d.native, d.target, &out) }
        examples(w, d, &out)
        split(w.note, d.native, d.target, &out)
        return out
    }

    // A section of the reference: its blocks are written in the deck's native language, with
    // the learned one in {…}; an example has both.
    private static func topicTexts(_ tp: GrammarTopic, _ d: Deck) -> [(String, String)] {
        var out: [(String, String)] = []
        for b in tp.blocks {
            if b.type == "ex" {
                if let sr = b.sr, !sr.isEmpty { out.append(("sr", sr)) }
                if let ru = b.ru, !ru.isEmpty { out.append(("ru", ru)) }
                continue
            }
            split(b.text ?? "", d.native, d.target, &out)
            for it in b.items ?? [] { split(it, d.native, d.target, &out) }
            for h in b.head ?? [] { split(h, d.native, d.target, &out) }
            for r in b.rows ?? [] { for c in r { split(c, d.native, d.target, &out) } }
        }
        return out
    }

    static func literalKey(_ text: String) -> String {
        text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased().precomposedStringWithCanonicalMapping
    }

    // The keys of fields: a literal one as written in lower case; else folded, the loose key of
    // Serbian without the letters with marks, of an imported card in another language loosened,
    // while our cards in English need none; that of Russian soft.
    static func fields(_ raw: [(String, String)], literal: Bool = false, imported: Bool = false) -> [Field] {
        raw.compactMap { lang, text in
            let strict = literal ? literalKey(text) : fold(text, lang)
            let lo = literal ? strict : serbian(lang) ? loose(strict) : imported ? loosen(strict) : strict
            return strict.isEmpty ? nil : Field(lang: lang, strict: strict, loose: !literal && isRussian(lang) ? ruSoft(lo) : lo)
        }
    }

    // The search index of a deck: its cards and the sections of its reference with their
    // headwords and the items of their translations folded. The cards of an imported deck that
    // teaches Serbian are folded as ours are and found by the forms of their headword too when our
    // deck has it: forms(head) gives them folded, for the headword folded. Those of a language
    // stemmer makes stemmers of are folded with a loose key for a keyboard without the marks of the
    // language, and found by the stems of the words of their headword. Those of other languages
    // are matched as written.
    public static func index(_ deck: Deck, _ words: [Word], _ topics: [GrammarTopic] = [], forms: (String) -> [String] = { _ in [] },
                             stemmer: (() -> (String) -> String)? = nil) -> Index {
        var docs: [Doc] = []
        docs.reserveCapacity(words.count + topics.count)
        var strictForms: [String: [Int]] = [:], looseForms: [String: [Int]] = [:]
        var stems: [String: [Int]] = [:]
        let sr = serbian(deck.target)
        let stemming = sr || !words.contains(where: { $0.importedTranslation != nil }) ? nil : stemmer
        let stem = stemming?()
        let literal = !sr && stem == nil
        for w in words {
            if let translation = w.importedTranslation {
                let translations = w.meanings.map { (translation,$0) }
                let head = fold(w.cyr, deck.target)
                if sr {
                    for f in forms(head) {
                        strictForms[f, default: []].append(docs.count)
                        looseForms[loose(f), default: []].append(docs.count)
                    }
                }
                if let stem {
                    for p in head.split(separator: " ") { stems[loosen(stem(String(p))), default: []].append(docs.count) }
                }
                docs.append(Doc(key:w.key,type:"words",order:0,rank:w.rank,titles:fields([(deck.target,w.cyr)],literal:literal,imported:true),
                                trans:fields(translations,literal:literal,imported:true),literal:literal,imported:true,raw:{
                    translations + w.examples.flatMap { [(deck.target,Word.plainExample($0.text)),(translation,$0.tr)] } + [(translation,w.note)]
                }))
                continue
            }
            docs.append(Doc(key: w.key, type: typeOf(w), order: 0, rank: w.rank, titles: fields(cardTitles(w, deck)),
                            trans: fields(cardTranslations(w, deck)), raw: { cardTexts(w, deck) }))
        }
        for (i, tp) in topics.enumerated() {
            var titles: [(String, String)] = []
            split(tp.title, deck.native, deck.target, &titles)
            docs.append(Doc(key: "topic:" + tp.id, type: "articles", order: 1, rank: i, titles: fields(titles),
                            trans: [], raw: { topicTexts(tp, deck) }))
        }
        return Index(deck: deck, docs: docs, forms: strictForms, looseForms: looseForms, stems: stems, stemmer: stemming)
    }

    // The direction of the search a user left: the language of the query, "" for either. A
    // setting stored by an older version, searchByMeaning, means the deck's native language when
    // true. A language the deck does not have, after a change of deck, is either.
    public static func effectiveDir(_ stored: String?, _ legacy: Bool?, _ target: String, _ native: String) -> String {
        if let stored { return stored == target || stored == native ? stored : "" }
        return legacy == true ? native : ""
    }

    // The types left out of the search, as stored: names parted by commas. Unknown names are
    // passed over, and with every type left out none is: a search with nothing to look in is no
    // search.
    public static func offTypes(_ stored: String?) -> [String] {
        let names = Set((stored ?? "").components(separatedBy: ",").map { $0.trimmingCharacters(in: .whitespaces) })
        let off = types.filter { names.contains($0) }
        return off.count == types.count ? [] : off
    }

    private struct Hit {
        let lang: String, type: String
        let score: Int, di: Int, order: Int, rank: Int
        let key: String, id: String
    }

    private static func before(_ a: Hit, _ b: Hit) -> Bool {
        if a.score != b.score { return a.score < b.score }
        if a.di != b.di { return a.di < b.di }
        if a.order != b.order { return a.order < b.order }
        if a.rank != b.rank { return a.rank < b.rank }
        return a.key.utf16.lexicographicallyPrecedes(b.key.utf16)
    }

    // The hits of a query in the indexes, the first one the deck learned, in sections by the
    // language of the field matched and by type, each hit as "deck:key", all of them.
    // cancelled is asked now and then on the way: a search off the main thread stops there, with
    // no hits, once it says so.
    public static func run(_ indexes: [Index], _ settings: Settings, _ query: String, cancelled: () -> Bool = { false }) -> [Section] {
        var present: [String] = []
        for ix in indexes { for l in [ix.deck.target, ix.deck.native] where !present.contains(l) { present.append(l) } }
        var langs: [String] = []
        for l in [settings.learn] + present where present.contains(l) && !langs.contains(l) { langs.append(l) }
        if !settings.dir.isEmpty { langs = langs.filter { $0 == settings.dir } }
        let plain = isPlain(query)
        // The text needs two letters typed: љ is one letter, though lj in a Serbian key.
        let typed = fold(query, "").unicodeScalars.count
        var qs: [String: Queries] = [:]
        for l in langs {
            let keys = queryKeys(query, l, plain, settings.learn)
            if !keys.isEmpty { qs[l] = Queries(keys, twins: serbian(l) ? settings.ijekavian?.find(fold(query, l), plain) : nil) }
        }
        let literal = literalKey(query)
        let privateQueries = Dictionary(uniqueKeysWithValues: langs.filter { _ in !literal.isEmpty }.map { ($0,Queries([Query(literal,.strict)])) })
        var hits: [Hit] = []
        for (di, ix) in indexes.enumerated() {
            let all = settings.inText && !settings.skipText ? ix.texts : nil
            // An imported card a whole form of its headword or the stem of a word finds, by two
            // letters at least as a translation: one letter is a form of many words.
            let own = ix.deck.target
            var formed = Set<Int>(), stemmed = Set<Int>()
            if typed >= textMin, let whole = qs[own]?.keys.first?.q {
                formed = Set((plain ? ix.looseForms : ix.forms)[whole] ?? [])
                // A stemmer takes the query with its marks: isPlain() reads é as a stress mark.
                if let stemmer = ix.stemmer, case let word = fold(query, own), !word.contains(" ") {
                    let k = loosen(stemmer()(word))
                    stemmed = Set(ix.stems[k] ?? [])
                }
            }
            for (i, doc) in ix.docs.enumerated() where !settings.off.contains(doc.type) && (!doc.imported || own == settings.learn) {
                if i % 256 == 255 && cancelled() { return [] }
                // The score of a hit: a headword by its tier, an item of a translation just after a
                // headword of the same tier, the text after both; at each place what only the soft
                // key matches comes after what is as typed.
                let queries = doc.literal ? privateQueries : qs
                var best: [String: Int] = [:]
                func take(_ lang: String, _ tier: Int, _ then: Int, _ soft: Int = 0) {
                    let score = (tier * 2 + then) * 2 + soft
                    if tier >= 0 && score < (best[lang] ?? Int.max) { best[lang] = score }
                }
                func look(_ fields: [Field], _ then: Int, head: Bool) {
                    for f in fields {
                        guard let query = queries[f.lang] else { continue }
                        // An Ijekavian spelling of the headword comes after what is as typed.
                        if head, let tier = query.twins?[f.strict] { take(f.lang, tier, then, 1) }
                        guard query.mayFind(f) else { continue }
                        for q in query.keys {
                            let k = key(f, q.mode)
                            take(f.lang, head ? titleTier(k, q.q, q.sq) : textTier(k, q.q, q.sq), then, q.soft)
                        }
                    }
                }
                look(doc.titles, 0, head: true)
                if formed.contains(i) { take(own, 0, 1) }
                // A stem may be another word's: such a hit comes after a headword with a word the query starts.
                if stemmed.contains(i) { take(own, 2, 1) }
                if settings.inText && typed >= textMin { look(doc.trans, 1, head: true) }
                if let all, typed >= textMin { look(all[i], 0, head: false) }
                for (lang, score) in best {
                    hits.append(Hit(lang: lang, type: doc.type, score: score, di: di, order: doc.order, rank: doc.rank,
                                    key: doc.key, id: ix.deck.id + ":" + doc.key))
                }
            }
        }
        hits.sort(by: before)
        var sections: [Section] = []
        for lang in langs {
            for type in types {
                let list = hits.filter { $0.lang == lang && $0.type == type }.map(\.id)
                if !list.isEmpty { sections.append(Section(lang: lang, type: type, hits: list)) }
            }
        }
        return sections
    }

    // The deck searched along with d (all: the decks listed): its mirror, the two languages the
    // other way round (sr-ru and ru-sr), else the first deck of the same translations and another
    // language learned (sr-en and ru-en). nil when there is none.
    public static func pairedDeck(_ d: Deck, _ all: [Deck]) -> Deck? {
        mirror(d, all) ?? all.first { $0.native == d.native && $0.target != d.target }
    }

    private static func mirror(_ d: Deck, _ all: [Deck]) -> Deck? { all.first { $0.target == d.native && $0.native == d.target } }

    // The decks a search looks in, the pair of languages searched first and always: its cards
    // are found from either side. The query in the language learned (dir pair.target) is looked
    // up in the pair alone; in the other one in its mirror too, the dictionary of that
    // direction; in either ("") in the deck searched along with it too.
    public static func searchedDecks(_ pair: Deck, _ dir: String, _ all: [Deck]) -> [Deck] {
        if dir == pair.target { return [pair] }
        let other = dir == pair.native ? mirror(pair, all) : pairedDeck(pair, all)
        return [pair] + (other.map { [$0] } ?? [])
    }

    // The pair of languages searched: the deck stored (Prefs.searchPair), the deck learned when
    // none is or the one stored is no longer listed.
    public static func searchPair(_ stored: String?, _ learned: Deck, _ all: [Deck]) -> Deck { all.first { $0.id == stored } ?? learned }

    private static func isMark(_ u: Unicode.Scalar) -> Bool {
        switch u.properties.generalCategory {
        case .nonspacingMark, .spacingMark, .enclosingMark: return true
        default: return false
        }
    }

    // The folded text of one language as UTF-16 units and, for each, the span of the text it
    // comes from in UTF-16 units: what fold() makes, one character with its marks at a time. A
    // character away from the part of the text in that language (away(at) true) parts words, as
    // a space does.
    private static func foldedSpans(_ text: String, _ lang: String, _ mode: Mode, away: (Int) -> Bool = { _ in false }) -> (out: [UInt16], from: [Int], to: [Int]) {
        var out: [UInt16] = [], from: [Int] = [], to: [Int] = []
        var gap = false
        let scalars = Array(text.unicodeScalars)
        var i = 0, at = 0
        while i < scalars.count {
            var j = i + 1
            while j < scalars.count && isMark(scalars[j]) { j += 1 }
            var c = String.UnicodeScalarView()
            c.append(contentsOf: scalars[i..<j])
            let s = at, e = at + scalars[i..<j].reduce(0) { $0 + $1.utf16.count }
            (i, at) = (j, e)
            let cluster = String(c)
            if cluster == "[" || cluster == "]" || cluster == "{" || cluster == "}" { continue }
            // A plain query looks a language other than Serbian up loosened, as fields() keeps it.
            let f = away(s) ? "" : mode != .strict && !serbian(lang) ? loosen(fold(cluster, lang)) : fold(cluster, lang)
            if f.isEmpty {
                gap = true
                continue
            }
            if gap && !out.isEmpty {
                out.append(0x20)
                from.append(s)
                to.append(s)
            }
            gap = false
            for u in f.utf16 {
                out.append(u)
                from.append(s)
                to.append(e)
            }
        }
        guard mode != .strict && (serbian(lang) || isRussian(lang)) else { return (out, from, to) }
        if isRussian(lang) {
            // The soft key, and the rough one: a letter gone takes no unit, щ takes two.
            var ro: [UInt16] = [], rf: [Int] = [], rt: [Int] = []
            for k in out.indices {
                guard let u = Unicode.Scalar(out[k]) else {
                    ro.append(out[k])
                    rf.append(from[k])
                    rt.append(to[k])
                    continue
                }
                for l in (softOf(u) ?? String(Character(u))).unicodeScalars {
                    ro.append(UInt16((mode == .rough ? roughOf(l) : l).value))
                    rf.append(from[k])
                    rt.append(to[k])
                }
            }
            return (ro, rf, rt)
        }
        // The loose key: the letters a keyboard without Serbian lacks, and dj as d.
        func looseOf(_ u: UInt16) -> UInt16 { UInt16(SearchCore.looseOf(UInt32(u))) }
        var lo: [UInt16] = [], lf: [Int] = [], lt: [Int] = []
        var k = 0
        while k < out.count {
            let ch = looseOf(out[k])
            if ch == 0x64 && k + 1 < out.count && looseOf(out[k + 1]) == 0x6A {
                lo.append(0x64)
                lf.append(from[k])
                lt.append(to[k + 1])
                k += 2
                continue
            }
            lo.append(ch)
            lf.append(from[k])
            lt.append(to[k])
            k += 1
        }
        return (lo, lf, lt)
    }

    // A text without the braces of its parts in the other language, and for each of its UTF-16
    // units whether it is in one. A brace without its pair is a character of the text, as split()
    // takes it.
    private static func unbraced(_ text: String) -> (shown: String, quoted: [Bool]) {
        let u = Array(text.utf16)
        var shown: [UInt16] = [], quoted: [Bool] = []
        var inside = false
        let last = u.lastIndex(of: 0x7D) ?? -1
        for (i, c) in u.enumerated() {
            if c == 0x7B && !inside && last > i {
                inside = true
                continue
            }
            if c == 0x7D && inside {
                inside = false
                continue
            }
            shown.append(c)
            quoted.append(inside)
        }
        return (String(decoding: shown, as: UTF16.self), quoted)
    }

    // Where a query is in a text shown on a card, as the search finds it: folded the same way, at
    // the start of a word, in the languages the search looked in. langs: the language of the text
    // and, for a text that quotes words of the other language of its deck in {…} as a card's
    // texts do, the language of those; a part of no language given is not marked. The braces are
    // not shown: the spans leave them out. dir: the language of the query, "" for either; a part
    // in another language is not marked, as the search did not look there. A shown text may be in
    // Latin letters or without stress marks: the folding makes no matter of it. The text needs two
    // letters typed, as in the search, but a headword (head) any. learn: the language learned,
    // which makes a query on a Serbian keyboard Russian as the search does. The spans
    // [start, end) in UTF-16 units of the text without its braces, in order and apart:
    // String.Index(utf16Offset:in:) gives their places in it.
    public static func marks(_ text: String, _ query: String, _ langs: [String], head: Bool = false, dir: String = "", learn: String = "") -> [Range<Int>] {
        let typed = fold(query, "").unicodeScalars.count
        if typed == 0 || text.isEmpty || (!head && typed < textMin) { return [] }
        let plain = isPlain(query)
        let (shown, quoted) = unbraced(text)
        var spans: [(Int, Int)] = []
        for (k, lang) in langs.prefix(2).enumerated() {
            if lang.isEmpty || (!dir.isEmpty && lang != dir) { continue }
            for key in queryKeys(query, lang, plain, learn) {
                let q = Array(key.q.utf16)
                let f = foldedSpans(shown, lang, key.mode) { quoted[$0] != (k == 1) }
                guard q.count <= f.out.count else { continue }
                for p in 0...(f.out.count - q.count) where (p == 0 || f.out[p - 1] == 0x20) && f.out[p..<(p + q.count)].elementsEqual(q) {
                    spans.append((f.from[p], f.to[p + q.count - 1]))
                }
            }
        }
        spans.sort { $0.0 != $1.0 ? $0.0 < $1.0 : $0.1 < $1.1 }
        var merged: [(Int, Int)] = []
        for s in spans {
            if let last = merged.last, s.0 <= last.1 {
                merged[merged.count - 1].1 = max(last.1, s.1)
            } else {
                merged.append(s)
            }
        }
        return merged.map { $0.0..<$0.1 }
    }

    // The alphabet of the search letters: "cyr" for the Cyrillic row only, "lat" for the Latin
    // one, "" for both. The alphabet of the last letter typed tells: a keyboard may change its
    // alphabet and keep the language it tells (several switch layouts in one input mode). With no
    // letter typed a keyboard whose language is known (layout: a language tag such as "sr-Latn"
    // or "ru_RU", "" or nil when unknown) tells, as it types one alphabet: the letters it lacks
    // are of the same one. Else the one shown before (last) stays, both at first.
    public static func keyAlphabet(_ layout: String?, _ query: String, last: String = "") -> String {
        for u in query.unicodeScalars.reversed() where u.properties.isAlphabetic && !isMark(u) {
            let v = u.value
            if (0x400...0x52F).contains(v) || (0x1C80...0x1C8F).contains(v) || (0x2DE0...0x2DFF).contains(v) || (0xA640...0xA69F).contains(v) {
                return "cyr"
            }
            if latinScalar(v) { return "lat" }
        }
        let byLayout = layoutAlphabet(layout ?? "")
        if !byLayout.isEmpty { return byLayout }
        return last == "cyr" || last == "lat" ? last : ""
    }

    // The blocks of Latin letters.
    private static func latinScalar(_ v: UInt32) -> Bool {
        (0x41...0x5A).contains(v) || (0x61...0x7A).contains(v) || v == 0xAA || v == 0xBA || (0xC0...0x24F).contains(v) && v != 0xD7 && v != 0xF7
            || (0x1E00...0x1EFF).contains(v) || (0x2C60...0x2C7F).contains(v) || (0xA720...0xA7FF).contains(v) || (0xFF21...0xFF3A).contains(v)
            || (0xFF41...0xFF5A).contains(v)
    }

    // Languages a keyboard types in Cyrillic, unless its tag says Latin: Serbian among them.
    private static let cyrillicKeyboards: Set<String> = ["ru", "sr", "uk", "be", "bg", "mk", "kk", "ky", "mn", "tg", "tt", "ba", "cv", "sah", "ce"]

    // Languages a keyboard types in Latin letters.
    private static let latinKeyboards: Set<String> = [
        "en", "hr", "bs", "sl", "sh", "cnr", "de", "fr", "es", "it", "pt", "pl", "cs", "sk", "hu", "ro", "nl", "sv", "no", "nb",
        "nn", "da", "fi", "et", "lv", "lt", "tr", "az", "uz", "sq", "id", "ms", "vi", "ca", "eu", "gl", "ga", "cy", "is", "mt",
        "af", "sw", "tl", "fil",
    ]

    private static func layoutAlphabet(_ layout: String) -> String {
        let parts = layout.lowercased().split(whereSeparator: { $0 == "-" || $0 == "_" || $0 == "#" }).map(String.init)
        guard let first = parts.first else { return "" }
        if parts.contains("latn") { return "lat" }
        if parts.contains("cyrl") { return "cyr" }
        if cyrillicKeyboards.contains(first) { return "cyr" }
        if latinKeyboards.contains(first) { return "lat" }
        return ""
    }
}
