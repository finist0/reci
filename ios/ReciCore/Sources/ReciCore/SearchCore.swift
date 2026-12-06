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
        let raw: () -> [(String, String)]
    }

    // The search index of a deck; the text is folded on the first search that asks for it.
    public final class Index {
        public let deck: Deck
        let docs: [Doc]
        private var folded: [[Field]]?
        private let lock = NSLock()

        init(deck: Deck, docs: [Doc]) {
            self.deck = deck
            self.docs = docs
        }

        var texts: [[Field]] {
            lock.lock()
            defer { lock.unlock() }
            if let folded { return folded }
            let all = docs.map { SearchCore.fields($0.raw()) }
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

        public init(learn: String = "", dir: String = "", off: Set<String> = [], inText: Bool = false, skipText: Bool = false) {
            (self.learn, self.dir, self.off, self.inText, self.skipText) = (learn, dir, off, inText, skipText)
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
    private static func kept(_ u: Unicode.Scalar) -> Bool {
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

    // The key a text is looked up by, in the language it is in:
    // 1. stress and length marks off, as Translit.copied takes them;
    // 2. NFC, lower case, ё as е;
    // 3. brackets [ ] { } off, any run of characters other than letters, decimal digits and
    //    combining marks a single space, no space at the ends;
    // 4. Serbian in Latin letters: NFD, the 30 Serbian Cyrillic letters as Translit.toLatin
    //    writes them in lower case, NFC; so кућа and kuća are one key.
    // Done in one pass over the text, with checks that only spare work.
    public static func fold(_ text: String, _ lang: String) -> String {
        var s = text
        if !s.unicodeScalars.allSatisfy({ noMarks($0.value) }) { s = Translit.copied(s).precomposedStringWithCanonicalMapping }
        s = s.lowercased()
        // A Serbian letter with a mark goes into Latin letters apart from it (NFD), so the text of
        // such letters is put into Latin after the pass.
        let later = lang == "sr" && !s.unicodeScalars.allSatisfy { stable($0.value) || $0 == "ё" }
        let sr = lang == "sr" && !later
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
        for u in key.unicodeScalars {
            switch u {
            case "č", "ć": out.append("c")
            case "š": out.append("s")
            case "ž": out.append("z")
            case "đ": out.append("d")
            default: out.append(u)
            }
        }
        return String(out).replacingOccurrences(of: "dj", with: "d", options: .literal)
    }

    // A query in plain Latin letters says nothing of the marks it lacks: it is looked up loosely,
    // and frequency alone tells кућа from куца. One with marks or in Cyrillic is looked up as
    // written.
    public static func isPlain(_ query: String) -> Bool {
        Translit.copied(query).precomposedStringWithCanonicalMapping.lowercased().unicodeScalars.allSatisfy { $0.value < 128 }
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

    static func fields(_ raw: [(String, String)]) -> [Field] {
        raw.compactMap { lang, text in
            let strict = fold(text, lang)
            return strict.isEmpty ? nil : Field(lang: lang, strict: strict, loose: lang == "sr" ? loose(strict) : strict)
        }
    }

    // The search index of a deck: its cards and the sections of its reference with their
    // headwords and the items of their translations folded.
    public static func index(_ deck: Deck, _ words: [Word], _ topics: [GrammarTopic] = []) -> Index {
        var docs: [Doc] = []
        docs.reserveCapacity(words.count + topics.count)
        for w in words {
            docs.append(Doc(key: w.key, type: typeOf(w), order: 0, rank: w.rank, titles: fields(cardTitles(w, deck)),
                            trans: fields(cardTranslations(w, deck)), raw: { cardTexts(w, deck) }))
        }
        for (i, tp) in topics.enumerated() {
            var titles: [(String, String)] = []
            split(tp.title, deck.native, deck.target, &titles)
            docs.append(Doc(key: "topic:" + tp.id, type: "articles", order: 1, rank: i, titles: fields(titles),
                            trans: [], raw: { topicTexts(tp, deck) }))
        }
        return Index(deck: deck, docs: docs)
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
        var qs: [String: (String, String)] = [:]
        for l in langs {
            let key = fold(query, l)
            if !key.isEmpty {
                let q = plain && l == "sr" ? loose(key) : key
                qs[l] = (q, " " + q)
            }
        }
        var hits: [Hit] = []
        for (di, ix) in indexes.enumerated() {
            let all = settings.inText && !settings.skipText ? ix.texts : nil
            for (i, doc) in ix.docs.enumerated() where !settings.off.contains(doc.type) {
                if i % 256 == 255 && cancelled() { return [] }
                // The score of a hit: a headword by its tier, an item of a translation just after a
                // headword of the same tier, the text after both.
                var best: [String: Int] = [:]
                func take(_ lang: String, _ tier: Int, _ then: Int) {
                    let score = tier * 2 + then
                    if tier >= 0 && score < (best[lang] ?? Int.max) { best[lang] = score }
                }
                for f in doc.titles {
                    guard let q = qs[f.lang] else { continue }
                    take(f.lang, titleTier(plain ? f.loose : f.strict, q.0, q.1), 0)
                }
                if settings.inText && typed >= textMin {
                    for f in doc.trans {
                        guard let q = qs[f.lang] else { continue }
                        take(f.lang, titleTier(plain ? f.loose : f.strict, q.0, q.1), 1)
                    }
                }
                if let all {
                    for f in all[i] {
                        guard let q = qs[f.lang], typed >= textMin else { continue }
                        take(f.lang, textTier(plain ? f.loose : f.strict, q.0, q.1), 0)
                    }
                }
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
}
