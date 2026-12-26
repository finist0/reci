import Foundation

// The five exercises over a word list, made from a seed so that the three ports give the same
// questions. The port of web/v226/school-exercises.js; tests/school-exercises.json holds the
// questions all must make.
//
// A private deck may hold tens of thousands of cards, so the rows are read once, into Deck, and a
// question is made only when it is asked.
public enum SchoolExercises {
    public enum Kind: String, CaseIterable, Hashable, Sendable { case meaning, word, spelling, snake, blank }

    // xorshift32: the same numbers on every platform. A zero seed would stay zero.
    struct Numbers {
        private var x: UInt32
        init(seed: UInt32) { x = seed == 0 ? 1 : seed }

        // A number below n.
        mutating func next(_ n: Int) -> Int {
            x ^= x << 13
            x ^= x >> 17
            x ^= x << 5
            return Int(x % UInt32(n))
        }
        mutating func shuffle<T>(_ list: inout [T]) {
            for i in stride(from: list.count - 1, to: 0, by: -1) { list.swapAt(i, next(i + 1)) }
        }
        // Three of the six candidates nearest, or all of fewer.
        mutating func pick(_ candidates: [String]) -> [String] {
            var near = Array(candidates.prefix(6)), out = [String]()
            while out.count < 3 && !near.isEmpty { out.append(near.remove(at: next(near.count))) }
            return out
        }
    }

    private static func primary(_ lang: String) -> String { String(lang.prefix { $0 != "-" }) }
    private static func length(_ text: String) -> Int { text.unicodeScalars.count }
    private static func plain(_ text: String) -> String { Translit.copied(text).precomposedStringWithCanonicalMapping }
    private static func string(_ s: [Unicode.Scalar]) -> String {
        var view = String.UnicodeScalarView()
        view.append(contentsOf: s)
        return String(view)
    }

    private static func levenshtein(_ x: [Unicode.Scalar], _ y: [Unicode.Scalar]) -> Int {
        var prev = Array(0...y.count)
        for i in x.indices {
            var cur = [i + 1]
            for j in y.indices { cur.append(min(prev[j + 1] + 1, cur[j] + 1, prev[j] + (x[i] == y[j] ? 0 : 1))) }
            prev = cur
        }
        return prev[y.count]
    }

    // Slips a learner makes, as what is written and what is written instead, tried at every place.
    private static let slips: [String: [(from: String, to: String)]] = [
        "sr": [
            ("č", "ć"), ("ć", "č"), ("ч", "ћ"), ("ћ", "ч"), ("dž", "đ"), ("đ", "dž"), ("џ", "ђ"), ("ђ", "џ"),
            ("lj", "l"), ("љ", "л"), ("nj", "n"), ("њ", "н"), ("š", "s"), ("ш", "с"), ("ž", "z"), ("ж", "з"),
            ("h", ""), ("х", "")],
        "ru": [
            ("е", "и"), ("и", "е"), ("о", "а"), ("а", "о"), ("ь", ""), ("ъ", "ь"), ("щ", "ш"), ("ш", "щ"), ("нн", "н"),
            ("сс", "с"), ("тс", "ц")],
    ]

    // The misspellings of a word: the slips of its language, then two letters swapped, one dropped
    // or one doubled, never at the first letter.
    static func misspellings(_ text: String, _ lang: String) -> [String] {
        let c = Array(text.unicodeScalars)
        var out = [String]()
        for (from, to) in slips[primary(lang)] ?? [] {
            let slip = Array(from.unicodeScalars), n = slip.count
            for at in c.indices.dropFirst() where at + n <= c.count && c[at..<at + n].elementsEqual(slip) {
                var wrong = c
                wrong.replaceSubrange(at..<at + n, with: Array(to.unicodeScalars))
                out.append(string(wrong))
            }
        }
        for i in c.indices.dropFirst().dropLast() where c[i] != c[i + 1] {
            var swapped = c
            swapped.swapAt(i, i + 1)
            out.append(string(swapped))
        }
        for i in c.indices.dropFirst() {
            var dropped = c
            dropped.remove(at: i)
            out.append(string(dropped))
        }
        for i in c.indices.dropFirst() {
            var doubled = c
            doubled.insert(c[i], at: i)
            out.append(string(doubled))
        }
        return out
    }

    private static let latin = ["a", "b", "c", "č", "ć", "d", "dž", "đ", "e", "f", "g", "h", "i", "j", "k", "l", "lj", "m", "n",
                                "nj", "o", "p", "r", "s", "š", "t", "u", "v", "z", "ž"]
    private static let serbian = "абвгдђежзијклљмнњопрстћуфхцчџш".map { String($0) }
    private static let russian = "абвгдежзийклмнопрстуфхцчшщъыьэюя".map { String($0) }
    private static let lookalikes: [String: [String: String]] = [
        "sr": [
            "č": "ć", "ć": "č", "ч": "ћ", "ћ": "ч", "đ": "dž", "dž": "đ", "ђ": "џ", "џ": "ђ", "lj": "l", "l": "lj",
            "nj": "n", "n": "nj", "љ": "л", "л": "љ", "њ": "н", "н": "њ", "š": "s", "s": "š", "ш": "с", "с": "ш",
            "ž": "z", "z": "ž", "ж": "з", "з": "ж", "e": "a", "a": "e", "е": "а", "а": "е"],
        "ru": [
            "е": "и", "и": "е", "о": "а", "а": "о", "ш": "щ", "щ": "ш", "ь": "ъ", "ъ": "ь", "з": "с", "с": "з"],
    ]

    // The letters of a word or a phrase as the cells of a grid hold them, or nil for one with other
    // signs: Serbian dž, lj and nj in Latin letters take one cell, as џ, љ and њ do, and so do a
    // space and a hyphen. The sign at the end of a phrase is left out.
    static func letters(_ text: String, _ lang: String) -> [String]? {
        let trimmed = text.precomposedStringWithCanonicalMapping.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        let gaps: Set<Unicode.Scalar> = [" ", "-"], space: Unicode.Scalar = " "
        var s = [Unicode.Scalar]()
        for u in trimmed.unicodeScalars.map({ $0.properties.isWhitespace ? space : $0 }) where u != space || s.last != space { s.append(u) }
        while let last = s.last, ".!?…".unicodeScalars.contains(last) { s.removeLast() }
        guard let first = s.first, isLetter(first), isLetter(s[s.count - 1]),
              s.indices.allSatisfy({ isLetter(s[$0]) || gaps.contains(s[$0]) && isLetter(s[$0 - 1]) }) else { return nil }
        var out = [String](), i = 0
        while i < s.count {
            let two = string(Array(s[i..<min(i + 2, s.count)]))
            if primary(lang) == "sr" && ["dž", "lj", "nj"].contains(two) {
                out.append(two)
                i += 2
            } else {
                out.append(String(s[i]))
                i += 1
            }
        }
        return out
    }

    private static func isLetter(_ u: Unicode.Scalar) -> Bool {
        switch u.properties.generalCategory {
        case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter: return true
        default: return false
        }
    }
    private static func isNumber(_ u: Unicode.Scalar) -> Bool {
        switch u.properties.generalCategory {
        case .decimalNumber, .letterNumber, .otherNumber: return true
        default: return false
        }
    }

    // What a sense says, for telling two senses apart: its parts between commas without the remarks
    // in brackets, so that "что" and "что (союз)" are one sense, and "около, примерно" shares one
    // with "около". lang is the language of the sense: a Serbian one may be in either script.
    static func senseParts(_ text: String, _ lang: String) -> [String] {
        let parts = text.replacingOccurrences(of: "\\([^()]*\\)", with: " ", options: .regularExpression)
            .components(separatedBy: CharacterSet(charactersIn: ",;/")).map { SearchCore.fold($0, lang) }.filter { !$0.isEmpty }
        return parts.isEmpty ? [SearchCore.fold(text, lang)].filter { !$0.isEmpty } : parts
    }

    // The marked word of an example that has exactly one, else nil. A word that starts a sentence
    // is shown as the other options are, in small letters.
    static func gap(_ example: String) -> String? {
        let parts = Word.markedParts(example)
        guard let at = parts.firstIndex(where: { $0.marked }), !parts[(at + 1)...].contains(where: { $0.marked }) else { return nil }
        let word = plain(parts[at].text)
        guard let first = word.unicodeScalars.first else { return nil }
        let before = Array(parts[..<at].map { $0.text }.joined().unicodeScalars)
        // The signs between the word and the letter or the number before it, or the start.
        let signs = before.reversed().prefix { !isLetter($0) && !isNumber($0) }
        let opens = signs.count == before.count || signs.contains { ".!?…".unicodeScalars.contains($0) }
        return opens ? String(first).lowercased() + String(word.unicodeScalars.dropFirst()) : word
    }

    // Entries of a list by their length, each at its place in the list.
    struct ByLength<Entry: Sendable>: Sendable {
        private var buckets = [Int: [(at: Int, entry: Entry)]]()
        private var longest = 0

        mutating func add(_ entry: Entry, at: Int, length: Int) {
            buckets[length, default: []].append((at, entry))
            longest = max(longest, length)
        }

        // Up to limit entries that fit, no further than reach from the length: the same length
        // first, then one shorter, one longer and so on; those of one length from the place at
        // round to it again, so that a large list does not offer its first words every time.
        func nearby(_ length: Int, reach: Int = .max, at: Int, limit: Int, where fits: (Entry) -> Bool) -> [Entry] {
            var out = [Entry]()
            for d in 0...min(reach, max(length, longest)) {
                if out.count == limit { break }
                for size in d == 0 ? [length] : [length - d, length + d] {
                    guard let bucket = buckets[size] else { continue }
                    let start = bucket.firstIndex { $0.at > at } ?? 0
                    for i in bucket.indices {
                        if out.count == limit { break }
                        let entry = bucket[(start + i) % bucket.count].entry
                        if fits(entry) { out.append(entry) }
                    }
                }
            }
            return out
        }
    }

    // The headwords of a dictionary with their senses, for real words a misspelling must not be and
    // for answers a short list lacks. Made once for all the lists of a pair, lang the language
    // learned and translation that of the senses.
    public struct Pool: Sendable {
        struct Entry: Sendable {
            let key, word: String
            var parts: Set<String> = []
        }
        let translation: String
        let keys: Set<String>
        let sizes: ByLength<Entry>

        public init(_ words: [(word: String, meanings: [String])], lang: String, translation: String) {
            var entries = [Entry](), places = [String: Int]()
            for (word, meanings) in words {
                let key = SearchCore.fold(word, lang)
                if key.isEmpty { continue }
                let at = places[key] ?? entries.count
                if at == entries.count {
                    places[key] = at
                    entries.append(Entry(key: key, word: word))
                }
                entries[at].parts.formUnion(meanings.flatMap { senseParts($0, translation) })
            }
            var sizes = ByLength<Entry>()
            for (at, e) in entries.enumerated() { sizes.add(e, at: at, length: length(e.word)) }
            self.translation = translation
            keys = Set(places.keys)
            self.sizes = sizes
        }
    }

    // The rows of a private deck as the exercises read them. Rows of one headword make one word,
    // with the senses of all of them.
    public struct Deck: Sendable {
        struct Item: Sendable {
            let row: SchoolList.ColumnRow
            // The marked word of its example.
            let form: String?
            // Its word, an index of words.
            let of: Int
        }
        struct Headword: Sendable {
            let key, word: String
            var parts: Set<String> = []
            var forms = [String]()
        }
        struct Sense: Sendable {
            let text: String
            let parts: [String]
        }
        let lang: String
        let pool: Pool
        let items: [Item]
        let words: [Headword]
        let places: [String: Int]
        // The words that have a sense. One without cannot be told from the right one.
        let told: [Int]
        let bySense: [String: [Int]]
        let sizes: ByLength<Int>
        let senses: ByLength<Sense>
        // The rows each exercise can ask, as indices of items.
        private(set) var asked = [Kind: [Int]]()

        public init(_ rows: [SchoolList.ColumnRow], lang: String, pool: Pool) {
            var words = [Headword](), places = [String: Int](), items = [Item](), senses = ByLength<Sense>(), known = Set<String>()
            for row in rows {
                let key = SearchCore.fold(row.word, lang), form = gap(row.example)
                let of = places[key] ?? words.count
                if of == words.count {
                    places[key] = of
                    words.append(Headword(key: key, word: row.word))
                }
                if let form { words[of].forms.append(form) }
                for m in row.meanings {
                    let parts = senseParts(m, pool.translation)
                    words[of].parts.formUnion(parts)
                    if !parts.isEmpty && known.insert(parts.joined(separator: ",")).inserted {
                        senses.add(Sense(text: m, parts: parts), at: of, length: length(m))
                    }
                }
                items.append(Item(row: row, form: form, of: of))
            }
            var bySense = [String: [Int]](), sizes = ByLength<Int>()
            let told = words.indices.filter { !words[$0].parts.isEmpty }
            for w in told {
                for p in words[w].parts { bySense[p, default: []].append(w) }
                sizes.add(w, at: w, length: length(words[w].key))
            }
            self.lang = lang
            self.pool = pool
            self.items = items
            self.words = words
            self.places = places
            self.told = told
            self.bySense = bySense
            self.sizes = sizes
            self.senses = senses
            var strangers = Set<Int>()
            for kind in Kind.allCases { asked[kind] = items.indices.filter { fits(kind, items[$0], &strangers) } }
        }

        // How many questions an exercise has.
        public func count(_ kind: Kind) -> Int { asked[kind]?.count ?? 0 }

        private func sharing(_ word: Int) -> [[Int]] { words[word].parts.compactMap { bySense[$0] } }

        // The words that would be right answers too: those sharing a sense with this one, itself
        // included.
        private func related(_ word: Int) -> Set<Int> { Set(sharing(word).joined()).union([word]) }

        // Whether all the words share a sense of this one, which leaves none to tell from it.
        private func alike(_ word: Int) -> Bool { sharing(word).contains { $0.count == told.count } }

        // Whether the deck has so many words that are not. The words found so for other rows, the
        // strangers, are tried first: the ones that suit one row mostly suit the next, whatever
        // senses most of the deck shares.
        private func unrelated(_ word: Int, _ count: Int, _ strangers: inout Set<Int>) -> Bool {
            let parts = words[word].parts
            var found = 0
            for w in strangers where words[w].parts.isDisjoint(with: parts) {
                found += 1
                if found >= count { return true }
            }
            if alike(word) { return false }
            for w in told where !strangers.contains(w) && words[w].parts.isDisjoint(with: parts) {
                strangers.insert(w)
                found += 1
                if found >= count { return true }
            }
            return false
        }

        private func fits(_ kind: Kind, _ item: Item, _ strangers: inout Set<Int>) -> Bool {
            let senses = !item.row.meanings.isEmpty
            switch kind {
            case .meaning, .word: return senses && !words[item.of].parts.isEmpty && unrelated(item.of, 1, &strangers)
            case .spelling: return senses && mistakes(item.row.word).count >= 3
            case .snake:
                guard senses, let units = letters(item.row.word, lang) else { return false }
                return units.filter { !LetterTiles.isGap($0) }.count >= 3 && units.count <= longestWord(5)
            case .blank:
                guard item.form != nil, senses || !item.row.exampleTr.isEmpty else { return false }
                // Of four other words one may be spelt as the answer.
                return unrelated(item.of, 4, &strangers) || fillers(item).count >= 3
            }
        }

        // The first six misspellings that are mistakes: one that is a real word of the list or the
        // dictionary, or the same word in the other script, is none.
        private func mistakes(_ text: String) -> [String] {
            var seen = Set<String>(), out = [String]()
            guard (3...20).contains(length(text)), !text.unicodeScalars.contains(where: \.properties.isWhitespace) else { return out }
            for v in misspellings(text, lang) {
                if out.count == 6 { break }
                let key = SearchCore.fold(v, lang)
                if key.isEmpty || places[key] != nil || pool.keys.contains(key) || !seen.insert(key).inserted { continue }
                out.append(v)
            }
            return out
        }

        // The wrong words for a gap: the marked forms of the other words' examples, then the other
        // words, then dictionary headwords of about its length. A word sharing a sense with the
        // right one could fill the gap too, so it is left out.
        private func fillers(_ item: Item) -> [String] {
            guard let form = item.form else { return [] }
            let of = words[item.of], all = alike(item.of), right = all ? [] : related(item.of)
            var seen: Set = [of.key, SearchCore.fold(form, lang)], out = [String]()
            let start = told.firstIndex { $0 > item.of } ?? 0
            for marked in all ? [] : [true, false] {
                for i in told.indices {
                    if out.count == 6 { break }
                    let w = told[(start + i) % told.count]
                    if right.contains(w) { continue }
                    for text in marked ? words[w].forms : [plain(words[w].word)] where out.count < 6 {
                        let key = SearchCore.fold(text, lang)
                        if !key.isEmpty && seen.insert(key).inserted { out.append(text) }
                    }
                }
            }
            guard out.count < 3 else { return out }
            return out + pool.sizes.nearby(length(form), reach: 1, at: item.of, limit: 3 - out.count) { e in
                !seen.contains(e.key) && e.parts.union(places[e.key].map { words[$0].parts } ?? []).isDisjoint(with: of.parts)
            }.map(\.word)
        }

        // How many words near in length are compared by sound.
        private static let compared = 200

        func question(_ kind: Kind, _ item: Item, _ numbers: inout Numbers, high: Int) -> Question {
            let row = item.row, of = words[item.of], translation = row.meanings.joined(separator: "; ")
            var q = Question(kind: kind, key: row.key, prompt: translation)
            switch kind {
            // The word and four translations: the right one is any sense of the word, the later
            // ones too; the wrong ones are senses of the other words, near it in length.
            case .meaning:
                let answer = row.meanings[numbers.next(row.meanings.count)]
                let wrong = senses.nearby(length(answer), at: item.of, limit: 6) { of.parts.isDisjoint(with: $0.parts) }
                q.prompt = row.word
                q.choose(answer, wrong.map(\.text), &numbers)
            // The translation and four words of the list, those that sound nearest first.
            case .word:
                let right = related(item.of), key = Array(of.key.unicodeScalars)
                let wrong = sizes.nearby(key.count, at: item.of, limit: Self.compared) { !right.contains($0) }.enumerated()
                    .map { (score: levenshtein(Array(words[$1].key.unicodeScalars), key), i: $0, word: words[$1].word) }
                    .sorted { ($0.score, $0.i) < ($1.score, $1.i) }
                q.choose(row.word, wrong.map { $0.word }, &numbers)
            // The translation and four spellings of the word.
            case .spelling:
                q.choose(row.word, mistakes(row.word), &numbers)
            // The translation and a field of letters.
            case .snake:
                q.snake = Snake(letters(row.word, lang) ?? [], word: row.word, lang: lang, high: high, &numbers)
            // An example with its marked word left out, its translation, and four words to put in.
            // Without the translation several words of one topic would fit; an example that has none
            // shows the senses.
            case .blank:
                q.prompt = plain(Word.markedParts(row.example).map { $0.marked ? "…" : $0.text }.joined())
                q.sentence = plain(Word.plainExample(row.example))
                q.translation = row.exampleTr.isEmpty ? translation : row.exampleTr
                q.choose(item.form ?? "", fillers(item), &numbers)
            }
            return q
        }
    }

    // One question: a choice of options, or a snake.
    public struct Question: Equatable, Sendable {
        public let kind: Kind
        public let key: String
        public fileprivate(set) var prompt: String
        public fileprivate(set) var options = [String]()
        // The index of the right option.
        public fileprivate(set) var answer = 0
        // The whole example of a missing word and its translation.
        public fileprivate(set) var sentence = "", translation = ""
        public fileprivate(set) var snake: Snake?

        fileprivate init(kind: Kind, key: String, prompt: String) {
            self.kind = kind
            self.key = key
            self.prompt = prompt
        }
        fileprivate mutating func choose(_ right: String, _ candidates: [String], _ numbers: inout Numbers) {
            options = [right] + numbers.pick(candidates)
            numbers.shuffle(&options)
            answer = options.firstIndex(of: right) ?? 0
        }
    }

    // A way of n cells through a grid, across or down, each cell once. next(m) gives a number
    // below m.
    static func trail(_ n: Int, _ columns: Int, _ rows: Int, _ next: (Int) -> Int) -> [Int] {
        var tries = 0
        func walk(_ way: [Int]) -> [Int]? {
            if way.count == n { return way }
            tries += 1
            if tries > 2000 { return nil }
            let at = way[way.count - 1], row = at / columns, column = at % columns
            let near: [(row: Int, column: Int)] = [(row - 1, column), (row, column + 1), (row + 1, column), (row, column - 1)]
            var around = [Int]()
            for (r, c) in near where (0..<rows).contains(r) && (0..<columns).contains(c) {
                let cell = r * columns + c
                if !way.contains(cell) { around.append(cell) }
            }
            for i in stride(from: around.count - 1, to: 0, by: -1) { around.swapAt(i, next(i + 1)) }
            for cell in around {
                if let done = walk(way + [cell]) { return done }
            }
            return nil
        }
        // Row by row there and back from the corner always fits.
        return walk([next(columns * rows)]) ?? (0..<n).map { i in
            let row = i / columns, column = i % columns
            return row * columns + (row % 2 == 1 ? columns - 1 - column : column)
        }
    }

    static func neighbours(_ a: Int, _ b: Int, _ columns: Int) -> Bool {
        abs(a / columns - b / columns) + abs(a % columns - b % columns) == 1
    }

    // The fields a word is drawn in, with the most cells of a word: the others are there to be
    // mistaken for them, fewer in a large field. Without height for five rows the fields lie.
    private static let standing: [(columns: Int, rows: Int, most: Int)] = [(3, 3, 5), (3, 5, 9), (4, 5, 14), (5, 5, 18)]
    private static let lying: [(columns: Int, rows: Int, most: Int)] = [(3, 3, 5), (5, 3, 9), (5, 4, 14)]
    private static func fields(_ high: Int) -> [(columns: Int, rows: Int, most: Int)] { (high < 5 ? lying : standing).filter { $0.rows <= high } }

    // The longest word a screen with room for so many rows takes letter by letter.
    static func longestWord(_ high: Int) -> Int { fields(high).last!.most }

    // The smallest field for a word of n cells, nil for one too long.
    static func fieldFor(_ n: Int, _ high: Int) -> (columns: Int, rows: Int)? {
        fields(high).first { n <= $0.most }.map { ($0.columns, $0.rows) }
    }

    // A field of letters: the word runs from the marked cell through neighbouring cells across or
    // down, each cell once. The other cells take letters easy to mistake for the word's own, never a
    // space.
    public struct Snake: Equatable, Sendable {
        public let columns, rows: Int
        public let cells: [String]
        public let start: Int
        public let letters: [String]
        let path: [Int]

        init(columns: Int, rows: Int, cells: [String], start: Int, path: [Int], letters: [String]) {
            self.columns = columns
            self.rows = rows
            self.cells = cells
            self.start = start
            self.path = path
            self.letters = letters
        }

        // A word too long for the height of the screen takes the field of a higher one, which
        // scrolls.
        fileprivate init(_ units: [String], word: String, lang: String, high: Int, _ numbers: inout Numbers) {
            let n = units.count, (columns, rows) = (fieldFor(n, high) ?? fieldFor(n, 5))!
            let path = trail(n, columns, rows) { numbers.next($0) }
            let base = primary(lang), alphabet: [String]
            switch base {
            case "sr": alphabet = word.unicodeScalars.contains { (0x400...0x4FF).contains($0.value) } ? serbian : latin
            case "ru": alphabet = russian
            default: alphabet = units.reduce(into: []) { if !LetterTiles.isGap($1) && !$0.contains($1) { $0.append($1) } }
            }
            var cells = [String?](repeating: nil, count: columns * rows)
            for (cell, unit) in zip(path, units) { cells[cell] = unit }
            // A number is drawn for the letter only where the language has such pairs, as in the
            // JavaScript code: the order of the numbers is what keeps the ports alike.
            for i in cells.indices where cells[i] == nil {
                var twin: String?
                if numbers.next(2) == 0, let pairs = lookalikes[base] { twin = pairs[units[numbers.next(n)]] }
                cells[i] = twin ?? alphabet[numbers.next(alphabet.count)]
            }
            self.init(columns: columns, rows: rows, cells: cells.compactMap { $0 }, start: path[0], path: path, letters: units)
        }
    }

    // One pass over an exercise in an order of the seed. An answer counts once: a second tap on an
    // option does nothing.
    public struct Run: Sendable {
        public let total: Int
        // The number of the question from 0, and the question; nil after the last one.
        public private(set) var number = -1
        public private(set) var question: Question?
        public private(set) var right = 0
        // The keys of the rows answered wrong.
        public private(set) var mistakes = Set<String>()
        // Whether the answer was right; nil before it.
        public private(set) var verdict: Bool?
        public private(set) var picked: Int?
        private let deck: Deck
        private let kind: Kind
        private let rows: [Int]
        private let high: Int
        private var numbers: Numbers

        // only, if given, holds the keys of the rows to ask; high is how many rows of a snake there
        // is room for.
        public init(_ deck: Deck, _ kind: Kind, seed: UInt32, only: Set<String>? = nil, high: Int = 5) {
            self.deck = deck
            self.kind = kind
            self.high = high
            numbers = Numbers(seed: seed)
            var rows = (deck.asked[kind] ?? []).filter { only?.contains(deck.items[$0].row.key) ?? true }
            numbers.shuffle(&rows)
            self.rows = rows
            total = rows.count
            next()
        }

        public mutating func next() {
            number += 1
            question = number < total ? deck.question(kind, deck.items[rows[number]], &numbers, high: high) : nil
            (verdict, picked) = (nil, nil)
        }

        public mutating func pick(_ option: Int) {
            guard verdict == nil, let question else { return }
            picked = option
            settle(option == question.answer)
        }

        // The word of the snake is drawn, ok without a wrong letter on the way.
        public mutating func drawn(ok: Bool) {
            if verdict == nil && question?.snake != nil { settle(ok) }
        }

        private mutating func settle(_ ok: Bool) {
            verdict = ok
            if ok { right += 1 } else if let question { mistakes.insert(question.key) }
        }
    }
}
