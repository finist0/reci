import Foundation

// The word of a card put together from tiles with its letters, without the screen: how the word is
// cut, which wrong tiles stand among the right ones, and what a tap does. The same as
// letter-tiles.js and LetterTiles.kt; tests/letter-tiles.json holds the cases all three run.
//
// Everything follows from the seed: the same seed and the same taps give the same tiles. So no
// random numbers and no clock here, and the order of the lists and of the draws counts. Lengths and
// beginnings go by UTF-16 units as in the other two ports: a Character may take in two letters.
public enum LetterTiles {
    public struct Tile: Equatable {
        public let id: Int
        public let text: String
    }

    // What a tap was; again is a wrong tile tapped twice at the same place.
    public enum Tap: String { case right, wrong, again }

    // The letters of a text as they are compared and as they are shown, and what stands before each
    // of them and after the last: a space, a hyphen.
    struct Letters {
        var units = [String]()
        var shown = [String]()
        var before = [String]()
        var after = ""
    }

    typealias Slip = (text: String, score: Int)
    typealias Rule = (key: String, slips: [Slip])

    // The word in the other language: ends[i] of its letters stand for the first i of the answer.
    struct Sister {
        let units: [String]
        let ends: [Int]
    }

    // A word without its spaces, where each of its letters starts and where the last one ends.
    struct Line {
        let flat: [UInt16]
        let starts: [Int]

        init(_ word: Letters) {
            flat = Array(same(word.units.joined()).utf16)
            starts = word.units.reduce(into: [0]) { $0.append($0.last! + $1.utf16.count) }
        }

        // Whether the word goes on with a piece from "at", and the piece ends with a letter of it:
        // "l" is no part of "lj".
        func goesOn(_ at: Int, _ piece: [UInt16]) -> Bool { flat[at...].starts(with: piece) && starts.contains(at + piece.count) }
    }

    // What stays the same while a word is built. also: the other right answers; single: cut letter
    // by letter.
    struct Card {
        let lang: String
        let latin: Bool
        let word: Letters
        let alphabet: [String]
        let known: Set<String>
        let pool: [String]
        let rules: [Rule]
        let marks: [String: [String]]
        let also: [Line]
        let sisters: [Sister]
        let line: Line
        var ends = [Int]()
        var single = false
    }

    // A word being built; a tap gives a new one. A place of tiles is nil once its tile is gone.
    public struct State {
        var card: Card
        var seed: Int32
        var at = 0
        var id = 1
        public internal(set) var tiles: [Tile?]
        public internal(set) var tried = Set<Int>()
        // The wrong tiles taken, each with how many letters stood then.
        var misses = [(at: Int, text: String)]()

        public var slips: Int { misses.count }
        public var begun: Bool { at > 0 || slips > 0 }
        public var done: Bool { at == card.word.units.count }
    }

    // Written in Latin letters, these take lj, nj and dž for one letter each.
    private static let digraphs: Set<String> = ["sr", "hr", "bs", "sh", "cnr"]
    private static let pairs: Set<String> = ["lj", "nj", "dž"]

    private static let serbianLetters = "абвгдђежзијклљмнњопрстћуфхцчџш".map { String($0) }
    private static let russianLetters = "абвгдеёжзийклмнопрстуфхцчшщъыьэюя".map { String($0) }
    private static let latinLetters = serbianLetters.map { Translit.toLatin($0) }

    // What a learner writes in place of a letter, the likelier the higher: "ч" for "ћ". A key or a
    // value of more than one letter changes the length of a piece, so it serves pieces only.
    private static func rules(_ table: String) -> [Rule] {
        table.components(separatedBy: ",").map { row in
            let parts = row.trimmingCharacters(in: .whitespacesAndNewlines).components(separatedBy: ": ")
            return (parts[0], parts[1].components(separatedBy: " ").map { (String($0.dropLast()), Int(String($0.suffix(1)))!) })
        }
    }

    private static let serbian = rules("""
        а: о5 е3, б: п5 в2, в: ф4 б3, г: х5 к4, д: т5 ђ3, ђ: џ9 ћ5 д3 ж2, е: и5 а3 је6 ије5, ж: з6 ш5 џ3,
        з: ж6 с5, и: е5 ј2 у2, ј: и3 љ2, је: е6 ије4, к: г4 х3, л: љ8 р2, љ: л8 њ3 ј3, м: н3, н: њ8 м2,
        њ: н8 љ3 ј2, о: у5 а5, п: б5, р: л2, с: ш6 з5 ц3, т: д5 ћ3, ћ: ч9 ђ5 ц3, у: о5 и2, ф: в4,
        х: г4 к4, ц: ч5 с4 ћ3, ч: ћ9 ц4 џ3, џ: ђ9 ч4 ж4, ш: с6 ж5 ч3
        """)
    private static let latin: [Rule] = serbian.map { rule in
        (Translit.toLatin(rule.key), rule.slips.map { (Translit.toLatin($0.text), $0.score) })
    }
    private static let russian = rules("""
        а: о8 я4, б: п6 бь2, в: ф6 вь2, г: к6 х3, д: т6 дь3, е: и8 э5 я4, ё: о7 ю2, ж: ш6 з3, з: с6 зь2,
        и: е8 ы7, й: и6, к: г6 х3, л: ль5 р2, м: н2, н: нн4 нь4 м1, нн: н6, о: а8 у2, п: б6, р: л2 рь2,
        с: з6 ц2 сь3, сч: щ6, т: д6 ть4, ть: т5, тс: ц6, ль: л5, нь: н5, у: ю6 о3, ф: в6, х: к3 г3,
        ц: тс6 с3 ч3, ч: щ5 ц3 ш3, ш: щ8 ж5 с2, щ: ш8 сч5 ч4, ъ: ь8, ы: и8, ь: ъ8, э: е7, ю: у6 я2, я: е5 а5 и3
        """)

    // The other languages in Latin letters, as far as their decks have the letter.
    private static let other = rules("""
        a: e4 o3 u2, b: p5 d3, c: k5 s3, d: t5 b3, e: i5 a4, f: v5 ph4, g: k4 j3, i: e5 y5, j: g3 y3 i3, k: c5 g4,
        l: r3 ll3, m: n5, n: m5 nn3, o: u5 a3, p: b5, q: k4 c3, r: l3 s1, s: z5 ss3 c3, ß: ss7 s5, t: d5 tt3,
        u: o5 i2, v: f5 w5 b3, w: v6, x: s3 z3, y: i6 j3, z: s6 c3, ie: ei7, ei: ie7, ch: sch4 k3 sh4, ss: ß6 s4
        """)

    // Pieces nobody needs to read on a button, right or wrong.
    static let rudePieces = ["бля", "еба", "ебе", "еби", "ебу", "хуй", "хуе", "хуи", "хуя", "пизд", "јеб", "jeb", "fuck", "cunt", "shit"]
    static func rude(_ text: String) -> Bool { rudePieces.contains { text.range(of: $0, options: .literal) != nil } }

    // --- Chance ---

    private static func shifted(_ x: Int32, _ by: UInt32) -> Int32 { Int32(bitPattern: UInt32(bitPattern: x) >> by) }

    private static func mixed(_ seed: Int32) -> UInt32 {
        var x = (seed ^ shifted(seed, 15)) &* (seed | 1)
        x ^= x &+ (x ^ shifted(x, 7)) &* (x | 61)
        return UInt32(bitPattern: x ^ shifted(x, 14))
    }

    // A number below n; the state moves on.
    static func below(_ s: inout State, _ n: Int) -> Int {
        s.seed = s.seed &+ 0x6d2b79f5
        return Int(mixed(s.seed)) % n
    }

    static func oneOf<T>(_ s: inout State, _ list: [T]) -> T { list[below(&s, list.count)] }

    // The seed of one showing of a card.
    public static func seedOf(_ text: String) -> Int32 {
        text.utf16.reduce(Int32(bitPattern: 0x811c9dc5)) { ($0 ^ Int32($1)) &* 0x01000193 }
    }

    // --- The word ---

    private static func mark(_ u: Unicode.Scalar) -> Bool {
        switch u.properties.generalCategory {
        case .nonspacingMark, .enclosingMark, .spacingMark: return true
        default: return false
        }
    }

    private static func letter(_ u: Unicode.Scalar) -> Bool {
        switch u.properties.generalCategory {
        case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter: return true
        default: return false
        }
    }

    private static func lower(_ text: String, _ p: String) -> String {
        guard p == "tr" || p == "az" else { return text.lowercased() }
        return text.replacingOccurrences(of: "I", with: "ı", options: .literal).replacingOccurrences(of: "İ", with: "i", options: .literal).lowercased()
    }

    private static func string<S: Sequence>(_ scalars: S) -> String where S.Element == Unicode.Scalar {
        var out = String.UnicodeScalarView()
        out.append(contentsOf: scalars)
        return String(out)
    }

    // What parts the words of a phrase, where it has a cell of its own in the field of a snake.
    static func isGap(_ unit: String) -> Bool { unit == " " || unit == "-" }

    private static func gapOf(_ sign: Unicode.Scalar) -> String? {
        sign.properties.isWhitespace ? " " : sign.properties.generalCategory == .dashPunctuation ? "-" : nil
    }

    // A letter with its marks is one. With gaps, the first space or hyphen between two letters is a
    // unit too. Serbian in Cyrillic is cut before it goes over to Latin letters: only there "нј" of
    // конјугација differs from "њ".
    private static func letters(_ text: String, _ p: String, _ latin: Bool, gaps: Bool = false) -> Letters {
        let clean = Array((p == "sr" || p == "ru" ? Translit.copied(text) : text).precomposedStringWithCanonicalMapping.unicodeScalars)
        let paired = digraphs.contains(p)
        var out = Letters()
        var i = 0
        while i < clean.count {
            let from = i
            i += paired && i + 1 < clean.count && pairs.contains(string(clean[i...i + 1]).lowercased()) ? 2 : 1
            while i < clean.count && mark(clean[i]) { i += 1 }
            let sign = string(clean[from..<i])
            guard letter(clean[from]) else {
                out.after += sign
                continue
            }
            let signs = gaps && !out.units.isEmpty ? Array(out.after.unicodeScalars) : []
            if let at = signs.firstIndex(where: { gapOf($0) != nil }), let unit = gapOf(signs[at]) {
                out.units.append(unit)
                out.shown.append(unit == " " ? unit : String(signs[at]))
                out.before.append(string(signs[..<at]))
                out.after = string(signs[(at + 1)...])
            }
            let shown = latin ? Translit.toLatin(sign) : sign
            out.shown.append(shown)
            out.units.append(lower(shown, p))
            out.before.append(out.after)
            out.after = ""
        }
        return out
    }

    // е passes for ё, so neither is ever a mistake for the other.
    static func same(_ text: String) -> String {
        guard text.unicodeScalars.contains("ё") else { return text }
        return text.replacingOccurrences(of: "ё", with: "е", options: .literal)
    }

    private static func starts(_ text: String, _ with: String) -> Bool { text.utf16.starts(with: with.utf16) }

    // --- The sister language ---

    // The translation in the letters of the language learned: the piece as it is there is the
    // likeliest slip between Serbian and Russian, "оло" in млеко.
    private static let toSerbian = [("ться", "ти"), ("й", "ј"), ("ё", "јо"), ("ю", "ју"), ("я", "ја"), ("ы", "и"), ("э", "е"), ("щ", "шч"), ("ъ", ""), ("ь", "")]
    private static let toRussian = [("ја", "я"), ("је", "е"), ("ју", "ю"), ("јо", "ё"), ("ј", "й"), ("љ", "ль"), ("њ", "нь"), ("ђ", "дь"), ("ћ", "ть"), ("џ", "дж")]

    private static func sisters(_ meanings: [String], _ p: String, _ native: String, _ latin: Bool) -> [[String]] {
        let to = p == "sr" && native == "ru" ? toSerbian : p == "ru" && native == "sr" ? toRussian : []
        var out = [[String]]()
        for item in meanings.flatMap(SearchCore.items) {
            if out.count == 4 || item.unicodeScalars.contains(where: { $0.properties.isWhitespace }) { continue }
            let text = to.reduce(item.lowercased()) { $0.replacingOccurrences(of: $1.0, with: $1.1, options: .literal) }
            let units = letters(text, p, latin).units
            if !units.isEmpty { out.append(units) }
        }
        return out
    }

    private static let vowels = Set("аеёиоуыэюяaeiouy".unicodeScalars)
    private static func vowel(_ unit: String) -> Bool { vowels.contains(unit.unicodeScalars.first!) }

    private static func cost(_ a: String, _ b: String) -> Int { same(a) == same(b) ? 0 : vowel(a) == vowel(b) ? 1 : 2 }

    // How far the letters of a word lead in a word close to it. None for a word of its own.
    private static func aligned(_ units: [String], _ other: [String]) -> Sister? {
        let n = units.count, m = other.count
        var d = (0...n).map { i in (0...m).map { j in i + j } }
        for i in 1...n {
            for j in 1...m { d[i][j] = min(d[i - 1][j - 1] + cost(units[i - 1], other[j - 1]), d[i - 1][j] + 1, d[i][j - 1] + 1) }
        }
        if d[n][m] == 0 || 2 * d[n][m] > max(n, m) { return nil }
        var ends = [Int](repeating: 0, count: n + 1)
        var i = n, j = m
        ends[n] = m
        while i > 0 {
            let pair = j > 0 && d[i][j] == d[i - 1][j - 1] + cost(units[i - 1], other[j - 1])
            let skip = !pair && d[i][j] == d[i - 1][j] + 1
            if !skip { j -= 1 }
            if pair || skip {
                i -= 1
                ends[i] = j
            }
        }
        ends[0] = 0
        return Sister(units: other, ends: ends)
    }

    // --- The pieces ---

    private static let longestPiece = 4
    private static let shortWord = 4

    // Where the word is cut: a short word letter by letter, a longer one so at times, else in
    // pieces of one to four letters, half of the word at most. A piece never goes over a space or
    // a hyphen.
    private static func cut(_ s: inout State, _ longest: Int) {
        let units = s.card.word.units, half = (units.count + 1) / 2
        let single = units.count <= shortWord || below(&s, units.count > 8 ? 5 : 3) == 0
        s.card.ends = split(s.card.word) { single ? 1 : min(oneOf(&s, [1, 1, 2, 2, 2, 2, 3, 3, 3, 4]), longest, half) }
        s.card.single = single
    }

    // Where the pieces of the word end, each as many letters as next() says or fewer.
    static func split(_ word: Letters, _ next: () -> Int) -> [Int] {
        let units = word.units, before = word.before
        var ends = [Int]()
        var at = 0
        while at < units.count {
            var size = next()
            while size > 1 {
                if at + size <= units.count && before[(at + 1)..<(at + size)].allSatisfy({ $0.isEmpty }) && !units[at..<(at + size)].contains(where: isGap) {
                    let text = units[at..<(at + size)].joined()
                    if text.utf16.count <= longestPiece && !rude(text) { break }
                }
                size -= 1
            }
            at += size
            ends.append(at)
        }
        return ends
    }

    // The next pieces as they are cut.
    private static func upcoming(_ s: State, _ count: Int) -> [Range<Int>] {
        let ends = Array(s.card.ends.filter { $0 > s.at }.prefix(count))
        return ends.indices.map { (($0 > 0 ? ends[$0 - 1] : s.at)..<ends[$0]) }
    }

    private static func textOf(_ s: State, _ p: Range<Int>) -> String { s.card.word.units[p].joined() }

    // Whether the word goes on with this tile.
    public static func fits(_ s: State, _ text: String) -> Bool { fits(s.card, s.at, text) }

    static func fits(_ card: Card, _ at: Int, _ text: String) -> Bool { card.line.goesOn(card.line.starts[at], Array(same(text).utf16)) }

    // Whether another right answer goes on with it: the second spelling of the card, a synonym.
    // Such a tile would be a mistake only by the card, so it is not shown.
    static func elsewhere(_ card: Card, _ at: Int, _ text: String) -> Bool {
        let next = Array(card.line.flat[..<card.line.starts[at]]) + Array(same(text).utf16)
        return card.also.contains { $0.goesOn(0, next) }
    }

    private static func elsewhere(_ s: State, _ text: String) -> Bool { elsewhere(s.card, s.at, text) }

    private static func onScreen(_ s: State, _ text: String) -> Bool { s.tiles.contains { $0.map { same($0.text) == same(text) } ?? false } }

    private static func allowed(_ s: State, _ text: String) -> Bool {
        !fits(s, text) && !elsewhere(s, text) && !onScreen(s, text) && !rude(text)
    }

    // No Russian word has it so, and no slip does.
    private static func notRussian(_ text: String, first: Bool) -> Bool {
        let u = Array(text.unicodeScalars)
        let signs: Set<Unicode.Scalar> = ["ь", "ъ"], after: Set<Unicode.Scalar> = ["ь", "ъ", "ы", "а", "о", "у", "э"]
        if first && (signs.contains(u[0]) || u[0] == "ы") { return true }
        return u.indices.dropFirst().contains { i in
            signs.contains(u[i - 1]) && after.contains(u[i]) || i > 1 && u[i] == u[i - 1] && u[i] == u[i - 2]
        }
    }

    // The wrong tiles for a piece, each with how likely a slip it is.
    private static func lookalikes(_ s: State, _ p: Range<Int>) -> [Slip] {
        let card = s.card
        let piece = Array(card.word.units[p])
        let own = same(piece.joined())
        var found = [Slip]()
        func add(_ list: [String], _ score: Int) {
            let text = list.joined()
            if list.isEmpty || text.utf16.count > longestPiece || (card.single && list.count > 1) || !list.allSatisfy(card.known.contains) { return }
            if card.lang == "ru" && notRussian(text, first: p.lowerBound == 0) { return }
            if same(text) == own { return }
            if let i = found.firstIndex(where: { $0.text == text }) {
                found[i].score = max(found[i].score, score)
            } else {
                found.append((text, score))
            }
        }
        for k in piece.indices {
            let head = Array(piece[..<k])
            func swapIn(_ n: Int, _ text: String, _ score: Int) {
                add(head + letters(text, card.lang, false).units + Array(piece.dropFirst(k + n)), score)
            }
            let two = piece.dropFirst(k).prefix(2).joined()
            for rule in card.rules {
                let n = piece[k] == rule.key ? 1 : two == rule.key ? 2 : 0
                if n == 0 { continue }
                for slip in rule.slips { swapIn(n, slip.text, slip.score) }
            }
            for other in card.marks[piece[k]] ?? [] { swapIn(1, other, 8) }
            if k + 1 < piece.count { add(head + [piece[k + 1], piece[k]] + Array(piece.dropFirst(k + 2)), 3) }
        }
        for sister in card.sisters {
            // Where a letter is missing there, the next one comes in its place: "гр" for "го" of
            // город.
            let from = sister.ends[p.lowerBound]
            var end = sister.ends[p.upperBound]
            while end < sister.units.count && starts(own, same(sister.units[from..<end].joined())) { end += 1 }
            let there = Array(sister.units[from..<end])
            add(card.single ? Array(there.prefix(1)) : there, 9)
        }
        return found
    }

    private static func lookalike(_ s: inout State, _ p: Range<Int>) -> String? {
        let now = s
        return lookalike(&s, p) { allowed(now, $0) }
    }

    // A lookalike of the piece, the likelier the oftener.
    static func lookalike(_ s: inout State, _ p: Range<Int>, _ ok: (String) -> Bool) -> String? {
        let list = lookalikes(s, p).filter { ok($0.text) }
        if list.isEmpty { return nil }
        var at = below(&s, list.reduce(0) { $0 + $1.score * $1.score })
        for slip in list {
            at -= slip.score * slip.score
            if at < 0 { return slip.text }
        }
        return nil
    }

    private static func filler(_ s: inout State, _ size: Int) -> String? {
        let now = s
        return filler(&s, size) { allowed(now, $0) }
    }

    // A piece of another word of the deck, as long as the pieces of this one; in the end any
    // letter.
    static func filler(_ s: inout State, _ size: Int, _ ok: (String) -> Bool) -> String? {
        let card = s.card
        for _ in 0..<(card.pool.isEmpty ? 0 : 30) {
            let other = letters(oneOf(&s, card.pool), card.lang, card.latin)
            if other.units.count < size { continue }
            let from = below(&s, other.units.count - size + 1)
            let text = other.units[from..<(from + size)].joined()
            let whole = other.before[(from + 1)..<(from + size)].allSatisfy { $0.isEmpty }
            if text.utf16.count <= longestPiece && whole && ok(text) { return text }
        }
        let start = below(&s, card.alphabet.count)
        return (card.alphabet[start...] + card.alphabet[..<start]).first(where: ok)
    }

    private static func wrong(_ s: inout State, _ first: Int) -> String? {
        let pieces = upcoming(s, 3)
        for i in [first, 0, 1, 2] where i < pieces.count {
            if let text = lookalike(&s, pieces[i]) { return text }
        }
        return filler(&s, pieces[0].count)
    }

    // What takes an empty place. One of the next pieces is always on the screen. Most of the time
    // it was there before: were it always the tile that has just come, there would be nothing to
    // look for.
    private static func fresh(_ s: inout State) -> String? {
        let pieces = upcoming(s, 4).map { textOf(s, $0) }
        if !s.tiles.contains(where: { $0.map { fits(s, $0.text) } ?? false }) { return pieces[0] }
        let ahead = pieces.filter { onScreen(s, $0) }.count
        if let missing = pieces.first(where: { !onScreen(s, $0) && !elsewhere(s, $0) }), ahead < oneOf(&s, [1, 2, 2, 3]) { return missing }
        let first = oneOf(&s, [0, 0, 1, 1, 2])
        return wrong(&s, first)
    }

    private static func show(_ s: inout State, _ place: Int, _ text: String) {
        s.tiles[place] = Tile(id: s.id, text: text)
        s.id += 1
    }

    private static func put(_ s: inout State, _ place: Int) {
        s.tiles[place] = nil
        if let text = fresh(&s) { show(&s, place, text) }
    }

    // --- The game ---

    // Letters of the deck with the same base: é, è and ê for e.
    private static func markings(_ alphabet: [String]) -> [String: [String]] {
        let bases = alphabet.map { u in string(Array(u.decomposedStringWithCanonicalMapping.unicodeScalars).filter { !mark($0) }) }
        var out = [String: [String]]()
        for i in alphabet.indices { out[alphabet[i]] = alphabet.indices.filter { $0 != i && bases[$0] == bases[i] }.map { alphabet[$0] } }
        return out
    }

    // What is known of the word of a card before it is cut, or nil where there is nothing to
    // choose from: no letters, or a deck with fewer than [least] to take other characters from.
    //   answer, lang: the word of the card and its language; meanings, native: its translation
    //   latin: Serbian in Cyrillic is to be shown in Latin letters
    //   others: the words of other cards that the translation asks for as well
    //   pool: words of the deck, for the letters of a language without a table here
    //   phrase: the answer is a phrase, and its commas part no variants
    //   gaps: the spaces and hyphens of the answers are units, as in letters
    static func cardOf(
        _ answer: String, lang: String, meanings: [String], native: String, latin: Bool, others: [String], pool: [String], least: Int,
        phrase: Bool = false, gaps: Bool = false
    ) -> Card? {
        let p = TypedAnswer.primary(lang)
        let whole = TypedAnswer.whole(answer, lang: lang, phrase: phrase)
        var word = letters(whole.text, p, latin, gaps: gaps)
        guard let first = word.units.first?.unicodeScalars.first else { return nil }
        word.before[0] = whole.given + word.before[0]
        let latinWord = ("a"..."z").contains(first) || ("à"..."ɏ").contains(first)
        let fixed: [String]? = p == "sr" ? (latinWord ? latinLetters : serbianLetters) : p == "ru" && !latinWord ? russianLetters : nil
        let alphabet = fixed ?? Set(word.units.filter { !isGap($0) } + pool.flatMap { letters($0, p, latin).units }).sorted { $0.utf16.lexicographicallyPrecedes($1.utf16) }
        if alphabet.count < least { return nil }
        return Card(
            lang: p, latin: latin, word: word, alphabet: alphabet, known: Set(alphabet), pool: pool,
            rules: fixed == nil ? other : p == "ru" ? russian : latinWord ? Self.latin : serbian,
            marks: fixed == nil ? markings(alphabet) : [:],
            also: (TypedAnswer.accepted(answer, lang: lang) + others).map { Line(letters($0, p, latin, gaps: gaps)) },
            sisters: sisters(meanings, p, TypedAnswer.primary(native), latin).compactMap { aligned(word.units, $0) },
            line: Line(word)
        )
    }

    // The word of a card as tiles, or nil as above.
    //   count: how many tiles; longest: the most letters on one
    public static func start(
        _ answer: String, lang: String, seed: Int32, meanings: [String] = [], native: String = "", latin: Bool = false,
        others: [String] = [], pool: [String] = [], count: Int = 8, longest: Int = 4
    ) -> State? {
        guard let card = cardOf(answer, lang: lang, meanings: meanings, native: native, latin: latin, others: others, pool: pool, least: count + 6)
        else { return nil }
        var s = State(card: card, seed: seed, tiles: [Tile?](repeating: nil, count: count))
        cut(&s, longest)
        // The right one, one or two more of the next, and slips for them; then the places are mixed.
        let ahead = oneOf(&s, [2, 3])
        var texts = [String]()
        func add(_ text: String) {
            s.tiles[texts.count] = Tile(id: 0, text: text)
            texts.append(text)
        }
        for text in upcoming(s, ahead).map({ textOf(s, $0) }) where !onScreen(s, text) && (texts.isEmpty || !elsewhere(s, text)) { add(text) }
        for first in [0, 0, 1, 0, 1, 2] where texts.count < count {
            if let text = wrong(&s, first) { add(text) }
        }
        while texts.count < count {
            guard let text = filler(&s, upcoming(s, 1)[0].upperBound) else { return nil }
            add(text)
        }
        for i in stride(from: count - 1, to: 0, by: -1) { texts.swapAt(i, below(&s, i + 1)) }
        for (i, text) in texts.enumerated() { show(&s, i, text) }
        return s
    }

    private static func near(_ a: Int, _ b: Int, _ columns: Int) -> Bool {
        abs(a % columns - b % columns) <= 1 && abs(a / columns - b / columns) <= 1
    }

    // A tap on a tile: the state after it and what the tap was, nil for a tile that is gone.
    // columns: how the tiles stand on the screen.
    public static func tap(_ old: State, _ id: Int, columns: Int) -> (State, Tap?) {
        guard !old.done, let place = old.tiles.firstIndex(where: { $0?.id == id }), let text = old.tiles[place]?.text else { return (old, nil) }
        var s = old
        if !fits(s, text) {
            if s.tried.contains(id) { return (s, .again) }
            s.tried.insert(id)
            s.misses.append((s.at, text))
            return (s, .wrong)
        }
        s.tried = []
        s.at = s.card.line.starts.firstIndex(of: s.card.line.starts[s.at] + text.utf16.count)!
        // The tile taken is gone from the row; at the end of the word nothing comes for it.
        s.tiles[place] = nil
        if s.done { return (s, .right) }
        put(&s, place)
        // A tile left from before may have become right for another answer of the card.
        for i in s.tiles.indices {
            if let x = s.tiles[i], !fits(s, x.text), elsewhere(s, x.text) { put(&s, i) }
        }
        refresh(&s, place, columns)
        return (s, .right)
    }

    // Now and then one more tile changes, away from the finger; always when no tile looks like the
    // next piece, or it would stand out.
    private static func refresh(_ s: inout State, _ place: Int, _ columns: Int) {
        let pieces = upcoming(s, 4)
        let like = pieces.prefix(2).map { Set(lookalikes(s, $0).map(\.text)) }
        let bare = !s.tiles.contains { $0.map { like[0].contains($0.text) } ?? false }
        if below(&s, 5) != 0 && !bare { return }
        let texts = pieces.map { textOf(s, $0) }
        let idle = s.tiles.indices.filter { i in
            guard let text = s.tiles[i]?.text else { return false }
            return !near(i, place, columns) && !fits(s, text) && !texts.contains(text) && !like.contains { $0.contains(text) }
        }
        if idle.isEmpty { return }
        let i = oneOf(&s, idle), was = s.tiles[i]
        s.tiles[i] = nil
        if let text = wrong(&s, 0) { show(&s, i, text) } else { s.tiles[i] = was }
    }

    private static func shown(_ w: Letters, _ range: Range<Int>) -> String { range.map { w.before[$0] + w.shown[$0] }.joined() }

    // The word as far as it is built, with the space or the article that comes next.
    public static func built(_ s: State) -> String {
        let word = s.card.word
        return shown(word, 0..<s.at) + (s.done ? word.after : word.before[s.at])
    }

    // The verdict in the form of TypedAnswer: no slip is the word, one leaves the answer to the
    // user, more are «Не знаю». The runs show each wrong tile where it was taken.
    public static func verdict(_ s: State) -> TypedAnswer.Verdict {
        let word = s.card.word
        var diff = [TypedAnswer.Run]()
        func add(_ kind: TypedAnswer.Run.Kind, _ text: String) {
            if !text.isEmpty { diff.append(TypedAnswer.Run(kind: kind, text: text)) }
        }
        var at = 0
        for miss in s.misses {
            add(.equal, shown(word, at..<miss.at))
            add(.extra, miss.text)
            at = miss.at
        }
        add(.equal, shown(word, at..<word.units.count))
        add(.equal, word.after)
        return TypedAnswer.Verdict(kind: s.slips == 0 ? .right : s.slips == 1 ? .near : .wrong, hint: nil, diff: diff)
    }
}
