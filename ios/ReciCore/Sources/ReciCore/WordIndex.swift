import Foundation

// The word index of a deck, made with the dictionary rather than on the device: for each card a
// tap may open, the forms by which it is found besides its headword. The same as
// web/js/word-index.js, which tells the rule and the file (one for the decks that teach the same
// language), and data/WordIndex.kt; tests/word-index.json keeps them and the build in step.
public enum WordIndex {
    public static let version = 2
    private static let header = "reci-index"

    public struct Card: Equatable {
        public let key: String
        public let head: String
        public let forms: [String]
    }

    // The cards in the order they are offered in (rank, then key).
    public struct Index: Equatable {
        public let deck: String
        public let target: String
        public let cards: [Card]
    }

    // The data of forms.json that forms are made from, for a deck that teaches Serbian.
    public struct FormData {
        public let nouns: Forms.Data?
        public let adjectives: Forms.AdjData?
        public let verbs: Forms.VerbData?

        public init(nouns: Forms.Data?, adjectives: Forms.AdjData?, verbs: Forms.VerbData?) {
            self.nouns = nouns
            self.adjectives = adjectives
            self.verbs = verbs
        }

        public static func parse(_ json: Foundation.Data) throws -> FormData {
            FormData(nouns: try Forms.Data.parse(json), adjectives: try Forms.AdjData.parse(json), verbs: try Forms.VerbData.parse(json))
        }
    }

    public typealias Table = (Word) -> [String]?

    // UTF-16 order, as the other platforms sort.
    private static func utf16Before(_ a: String, _ b: String) -> Bool { a.utf16.lexicographicallyPrecedes(b.utf16) }

    private static func words(_ list: [String]?, _ out: inout [String]) {
        for s in list ?? [] where Lemmas.oneWord(s) { out.append(s) }
    }

    private static func words(_ rows: [[String]]?, _ out: inout [String]) {
        for r in rows ?? [] { words(r, &out) }
    }

    private static func words(_ rows: [String: Forms.Row], _ out: inout [String]) {
        for r in rows.values { for f in r.values { words(f, &out) } }
    }

    // The forms made for a card, as written: those of a Serbian adjective and verb from forms.json,
    // and table(w), if given, those of a card from a table of forms (word-index.js generated).
    public static func generated(_ w: Word, target: String, forms: FormData?, table: Table?) -> [String] {
        var out: [String] = []
        if target == "sr", let forms {
            if let data = forms.adjectives, let a = Forms.adjective(pos: w.pos, cyr: w.cyr, forms: w.forms, data: data) {
                words([a.short, a.long].compactMap { $0 }, &out)
                words(a.sg, &out)
                words(a.accLiving, &out)
                words(a.pl, &out)
                for part in [a.comp, a.sup, a.adverb, a.adverbComp] { words(part, &out) }
            }
            if let data = forms.verbs, let v = Forms.verb(pos: w.pos, cyr: w.cyr, gram: w.gram, forms: w.forms, data: data) {
                for part in [v.pres, v.lp, v.fut, v.imp, v.aor] { words(part, &out) }
                words(v.adv, &out)
            }
        }
        if let table, let f = table(w) { out += f }
        return out
    }

    // The forms of a card folded, without its headword, in order. heads: the headwords of the cards
    // of the deck that a tap may open, folded.
    public static func cardForms(_ w: Word, target: String, forms: FormData?, table: Table?, heads: Set<String>) -> [String] {
        let h = SearchCore.fold(w.cyr, target)
        var out = Lemmas.formsOf(w, target: target, data: forms?.nouns)
        for f in generated(w, target: target, forms: forms, table: table) {
            let k = SearchCore.fold(f, target)
            if !k.isEmpty && k != h && !heads.contains(k) { out.insert(k) }
        }
        return out.sorted(by: utf16Before)
    }

    public static func build(_ deck: Deck, _ cards: [Word], forms: FormData?, table: Table?) -> Index {
        let target = deck.target
        let open = cards.filter(Lemmas.opens).sorted { a, b in a.rank != b.rank ? a.rank < b.rank : utf16Before(a.key, b.key) }
        let heads = Set(open.map { SearchCore.fold($0.cyr, target) })
        return Index(deck: deck.id, target: target, cards: open.map {
            Card(key: $0.key, head: SearchCore.fold($0.cyr, target), forms: cardForms($0, target: target, forms: forms, table: table, heads: heads))
        })
    }

    // The table of ru-forms.tsv as table(w) takes it: the forms of a headword and part of speech.
    public static func readTable(_ text: String, target: String) -> Table {
        var by: [String: [String]] = [:]
        for line in text.split(separator: "\n", omittingEmptySubsequences: true) where !line.hasPrefix("#") {
            let parts = line.split(separator: "\t", omittingEmptySubsequences: false)
            guard parts.count == 3 else { continue }
            by[SearchCore.fold(String(parts[0]), target) + "\t" + parts[1]] = parts[2].split(separator: " ").map(String.init)
        }
        return { w in by[SearchCore.fold(w.cyr, target) + "\t" + w.pos] }
    }

    // The length of the start two folded words share, in UTF-16 units.
    private static func shared(_ a: String, _ b: String) -> Int {
        var n = 0
        for (x, y) in zip(a.utf16, b.utf16) {
            guard x == y else { break }
            n += 1
        }
        return n
    }

    // Strings compared by their letters as written, as the web and Android compare them.
    private static func same(_ a: String, _ b: String) -> Bool { a.utf8.elementsEqual(b.utf8) }

    private static func lineOf(_ c: Card, _ target: String) -> String {
        let head = same(c.head, SearchCore.fold(c.key, target)) ? "" : c.head
        let forms = c.forms.map { f -> String in
            let n = shared(c.head, f)
            return "\(n)" + String(decoding: Array(f.utf16.dropFirst(n)), as: UTF16.self)
        }
        return "\(c.key)\t\(head)\t\(forms.joined(separator: ","))"
    }

    private static func cardOf(_ line: Substring, _ target: String) -> Card {
        let parts = line.split(separator: "\t", omittingEmptySubsequences: false)
        let key = String(parts[0])
        let head = parts.count > 1 && !parts[1].isEmpty ? String(parts[1]) : SearchCore.fold(key, target)
        let list = parts.count > 2 ? parts[2] : ""
        let h16 = Array(head.utf16)
        let forms = list.isEmpty ? [] : list.split(separator: ",", omittingEmptySubsequences: false).map { e -> String in
            let digits = e.prefix { $0.isASCII && $0.isNumber }
            let n = Int(digits) ?? 0
            return String(decoding: h16.prefix(n), as: UTF16.self) + e.dropFirst(digits.count)
        }
        return Card(key: key, head: head, forms: forms)
    }

    // How the index of a deck differs from the first one's, as the lines of its part of the file.
    private static func delta(_ base: Index, _ ix: Index) -> [String] {
        var inBase: [String: Card] = [:]
        for c in base.cards { inBase[c.key] = c }
        let inIx = Set(ix.cards.map(\.key))
        precondition(base.cards.filter { inIx.contains($0.key) }.map(\.key) == ix.cards.filter { inBase[$0.key] != nil }.map(\.key),
                     "the cards of \(ix.deck) are in another order than those of \(base.deck)")
        var out: [String] = []
        for c in base.cards where !inIx.contains(c.key) { out.append("-" + c.key) }
        for (i, c) in ix.cards.enumerated() {
            if let b = inBase[c.key] {
                if !same(lineOf(b, ix.target), lineOf(c, ix.target)) { out.append("=" + lineOf(c, ix.target)) }
            } else {
                out.append("+" + (i > 0 ? ix.cards[i - 1].key : "") + "\t" + lineOf(c, ix.target))
            }
        }
        return out
    }

    // The file of the indexes of decks that teach the same language, the first one whole.
    public static func writeAll(_ ixs: [Index]) -> String {
        let base = ixs[0]
        var out = "\(header) \(version) \(base.target) \(base.deck)\n"
        for c in base.cards {
            precondition(!c.key.hasPrefix("@"), "a key starts with @: \(c.key)")
            out += lineOf(c, base.target) + "\n"
        }
        for ix in ixs.dropFirst() {
            precondition(ix.target == base.target, "\(ix.deck) teaches another language than \(base.deck)")
            out += "@\(ix.deck)\n"
            for l in delta(base, ix) { out += l + "\n" }
        }
        return out
    }

    // The file of the index of one deck.
    public static func write(_ ix: Index) -> String { writeAll([ix]) }

    // The index of deck from the file, nil for a file of another version or language, or without
    // that deck.
    public static func read(_ text: String, deck: Deck) -> Index? {
        let lines = text.split(separator: "\n", omittingEmptySubsequences: false)
        guard let first = lines.first else { return nil }
        let head = first.split(separator: " ", omittingEmptySubsequences: false)
        guard head.count == 4, head[0] == header, head[1] == "\(version)", head[2] == deck.target else { return nil }
        var cards: [Card] = []
        var i = 1
        while i < lines.count, !lines[i].hasPrefix("@") {
            if !lines[i].isEmpty { cards.append(cardOf(lines[i], deck.target)) }
            i += 1
        }
        if head[3] != deck.id {
            while i < lines.count, lines[i] != "@" + deck.id { i += 1 }
            guard i < lines.count else { return nil }
            i += 1
            while i < lines.count, !lines[i].hasPrefix("@") {
                let l = lines[i]
                i += 1
                guard let op = l.first else { continue }
                let rest = l.dropFirst()
                if op == "-" {
                    if let at = cards.firstIndex(where: { same($0.key, String(rest)) }) { cards.remove(at: at) }
                } else if op == "=" {
                    let c = cardOf(rest, deck.target)
                    if let at = cards.firstIndex(where: { same($0.key, c.key) }) { cards[at] = c }
                } else {
                    let tab = rest.firstIndex(of: "\t") ?? rest.endIndex
                    let after = String(rest[..<tab])
                    let at = after.isEmpty ? 0 : (cards.firstIndex(where: { same($0.key, after) }) ?? -1) + 1
                    cards.insert(cardOf(rest[rest.index(after: tab)...], deck.target), at: at)
                }
            }
        }
        return Index(deck: deck.id, target: deck.target, cards: cards)
    }

    // The cards by form folded, headwords too: their places in ix.cards, in order.
    public static func lookup(_ ix: Index) -> [String: [Int]] {
        var by: [String: [Int]] = [:]
        func put(_ k: String, _ i: Int) {
            if by[k]?.last != i { by[k, default: []].append(i) }
        }
        for (i, c) in ix.cards.enumerated() {
            put(c.head, i)
            for f in c.forms { put(f, i) }
        }
        return by
    }

    // The cards each of the words opens, as Lemmas.resolve gives them: by the word folded
    // (Lemmas.lookupKey), in the order they are offered in, the cards it is the headword of if any,
    // else those it is a form of; a word of the card self opens none.
    public static func resolve(_ ix: Index, _ by: [String: [Int]], _ words: some Collection<String>, self own: String = "") -> [String: [String]] {
        var out: [String: [String]] = [:]
        for s in words {
            let k = SearchCore.fold(s, ix.target)
            if k.isEmpty || out[k] != nil { continue }
            guard let found = by[k] else { continue }
            let all = Array(Set(found)).sorted()
            if all.contains(where: { ix.cards[$0].key == own }) { continue }
            let heads = all.filter { same(ix.cards[$0].head, k) }
            out[k] = (heads.isEmpty ? all : heads).map { ix.cards[$0].key }
        }
        return out
    }

    // The cards of a deck by form, read from its file in one pass and with no string per form:
    // the text in UTF-16 units and, per form, its card, how many units it takes from the start of
    // the headword and where the rest of it is in the text, found by a hash. It finds what
    // lookup and resolve find for an Index read from the same file, in a fraction of the time;
    // WordIndex.Finder on Android.
    public final class Finder: @unchecked Sendable {
        let target: String
        let text: [UInt16]
        // The keys and the folded headwords of the cards, in the order of the deck.
        public let keys: [String]
        let heads: [[UInt16]]
        let card: [Int32]
        let fromHead: [Int32]
        let start: [Int32]
        let end: [Int32]
        // Places of the forms + 1 by their hash, open addressing; 0 is free.
        let table: [Int32]

        init(target: String, text: [UInt16], keys: [String], heads: [[UInt16]], card: [Int32], fromHead: [Int32],
             start: [Int32], end: [Int32], table: [Int32]) {
            self.target = target
            self.text = text
            self.keys = keys
            self.heads = heads
            self.card = card
            self.fromHead = fromHead
            self.start = start
            self.end = end
            self.table = table
        }

        public var count: Int { keys.count }

        private func matches(_ e: Int, _ k: [UInt16]) -> Bool {
            let n = Int(fromHead[e])
            let s = Int(start[e])
            let t = Int(end[e])
            let h = heads[Int(card[e])]
            if n + t - s != k.count || n > h.count { return false }
            for j in 0..<n where h[j] != k[j] { return false }
            for j in s..<t where text[j] != k[n + j - s] { return false }
            return true
        }

        // The places of the cards a folded word is the headword or a form of, in order.
        public func cards(_ k: String) -> [Int] {
            let k16 = Array(k.utf16)
            let mask = table.count - 1
            var slot = WordIndex.slot(WordIndex.hash(k16, 0, k16.count, 0), mask)
            var found: [Int] = []
            while true {
                let e = Int(table[slot]) - 1
                if e < 0 { break }
                if matches(e, k16) { found.append(Int(card[e])) }
                slot = (slot + 1) & mask
            }
            return Array(Set(found)).sorted()
        }

        // The keys of the cards whose headword is one of the words, folded, in the order of the
        // index, which is that of the deck: every card Repo.wordByCyr may give for them, whose
        // headword is the word as written, is among them.
        public func headed(_ words: some Collection<String>) -> [String] {
            var at = Set<Int>()
            for s in words {
                let k = SearchCore.fold(s, target)
                if k.isEmpty { continue }
                let k16 = Array(k.utf16)
                for c in cards(k) where heads[c] == k16 { at.insert(c) }
            }
            return at.sorted().map { keys[$0] }
        }

        // The forms of the cards whose headword is the folded k, homonyms together, folded. The
        // forms of a card follow its headword in the table.
        public func forms(_ k: String) -> [String] {
            let k16 = Array(k.utf16)
            var out: [String] = [], seen = Set<String>()
            for c in cards(k) where heads[c] == k16 {
                var (lo, hi) = (0, card.count)
                while lo < hi {
                    let mid = (lo + hi) / 2
                    if card[mid] < Int32(c) { lo = mid + 1 } else { hi = mid }
                }
                var e = lo + 1
                while e < card.count && card[e] == Int32(c) {
                    let f = String(decoding: Array(heads[c].prefix(Int(fromHead[e]))) + text[Int(start[e])..<Int(end[e])], as: UTF16.self)
                    if seen.insert(f).inserted { out.append(f) }
                    e += 1
                }
            }
            return out
        }

        // The cards each of the words opens, as resolve gives them for an Index.
        public func resolve(_ words: some Collection<String>, self own: String = "") -> [String: [String]] {
            var out: [String: [String]] = [:]
            for s in words {
                let k = SearchCore.fold(s, target)
                if k.isEmpty || out[k] != nil { continue }
                let all = cards(k)
                if all.isEmpty || all.contains(where: { keys[$0] == own }) { continue }
                let k16 = Array(k.utf16)
                let heads = all.filter { self.heads[$0] == k16 }
                out[k] = (heads.isEmpty ? all : heads).map { keys[$0] }
            }
            return out
        }
    }

    static func hash<C: RandomAccessCollection>(_ s: C, _ from: Int, _ to: Int, _ h0: Int32) -> Int32 where C.Element == UInt16, C.Index == Int {
        var h = h0
        var j = from
        while j < to {
            h = 31 &* h &+ Int32(s[j])
            j += 1
        }
        return h
    }

    static func slot(_ h: Int32, _ mask: Int) -> Int {
        let x = h &* -0x61c8_8647
        let m = x ^ Int32(bitPattern: UInt32(bitPattern: x) >> 16)
        return Int(UInt32(bitPattern: m)) & mask
    }

    // The Finder of deck from the file, nil for a file of another version or language, or without
    // that deck.
    public static func finder(_ text: String, deck: Deck) -> Finder? {
        let t: [UInt16] = Array(text.utf16)
        let n = t.count
        let nl: UInt16 = 10, tab: UInt16 = 9, at: UInt16 = 64, comma: UInt16 = 44
        func find(_ c: UInt16, _ from: Int) -> Int {
            var i = from
            while i < n && t[i] != c { i += 1 }
            return i
        }
        func startsWith(_ s: [UInt16], _ i: Int) -> Bool { i + s.count <= n && t[i..<(i + s.count)].elementsEqual(s) }
        let firstEnd = find(nl, 0)
        let head = String(decoding: t[0..<firstEnd], as: UTF16.self).split(separator: " ", omittingEmptySubsequences: false)
        guard head.count == 4, head[0] == header, head[1] == "\(version)", head[2] == deck.target else { return nil }
        // The lines of the cards: where each starts in the text.
        var lines: [Int] = []
        lines.reserveCapacity(16384)
        var p = firstEnd + 1
        while p < n && t[p] != at {
            let e = find(nl, p)
            if e > p { lines.append(p) }
            p = e + 1
        }
        if head[3] != deck.id {
            let mark: [UInt16] = Array(("@" + deck.id + "\n").utf16)
            var m = -1
            while p < n {
                if startsWith(mark, p) {
                    m = p
                    break
                }
                p = find(nl, p) + 1
            }
            guard m >= 0 else { return nil }
            p = m + mark.count
            // The few changes of a deck: its cards found by key, the lines compared in place.
            func place(_ key: ArraySlice<UInt16>) -> Int? {
                let tabbed: [UInt16] = Array(key) + [tab]
                return lines.firstIndex { startsWith(tabbed, $0) }
            }
            while p < n && t[p] != at {
                let e = find(nl, p)
                if e > p {
                    if t[p] == 45 {
                        if let i = place(t[(p + 1)..<e]) { lines.remove(at: i) }
                    } else if t[p] == 61 {
                        if let i = place(t[(p + 1)..<find(tab, p + 1)]) { lines[i] = p + 1 }
                    } else {
                        let tb = find(tab, p)
                        let i: Int = tb == p + 1 ? 0 : (place(t[(p + 1)..<tb]) ?? -1) + 1
                        lines.insert(tb + 1, at: i)
                    }
                }
                p = e + 1
            }
        }
        let cards = lines.count
        var keys: [String] = []
        var heads: [[UInt16]] = []
        var card: [Int32] = [], fromHead: [Int32] = [], start: [Int32] = [], end: [Int32] = [], hs: [Int32] = []
        keys.reserveCapacity(cards)
        heads.reserveCapacity(cards)
        card.reserveCapacity(cards * 16)
        fromHead.reserveCapacity(cards * 16)
        start.reserveCapacity(cards * 16)
        end.reserveCapacity(cards * 16)
        hs.reserveCapacity(cards * 16)
        func add(_ c: Int, _ take: Int, _ s: Int, _ e: Int, _ h: Int32) {
            card.append(Int32(c))
            fromHead.append(Int32(take))
            start.append(Int32(s))
            end.append(Int32(e))
            hs.append(h)
        }
        for c in 0..<cards {
            let l = lines[c]
            let lineEnd = find(nl, l)
            let t1 = find(tab, l)
            let t2 = min(find(tab, t1 + 1), lineEnd)
            let key = String(decoding: t[l..<t1], as: UTF16.self)
            let h: [UInt16] = t2 > t1 + 1 ? Array(t[(t1 + 1)..<t2]) : Array(SearchCore.fold(key, deck.target).utf16)
            keys.append(key)
            heads.append(h)
            add(c, h.count, 0, 0, hash(h, 0, h.count, 0))
            var q0 = t2 + 1
            while q0 < lineEnd {
                var q = q0
                var take = 0
                while q < lineEnd && t[q] >= 48 && t[q] <= 57 {
                    take = take * 10 + Int(t[q] - 48)
                    q += 1
                }
                var e = q
                while e < lineEnd && t[e] != comma { e += 1 }
                add(c, take, q, e, hash(t, q, e, hash(h, 0, min(take, h.count), 0)))
                q0 = e + 1
            }
        }
        var size = 1
        while size < card.count * 2 { size <<= 1 }
        var table = [Int32](repeating: 0, count: size)
        let mask = size - 1
        for e in 0..<card.count {
            var sl = slot(hs[e], mask)
            while table[sl] != 0 { sl = (sl + 1) & mask }
            table[sl] = Int32(e + 1)
        }
        return Finder(target: deck.target, text: t, keys: keys, heads: heads, card: card, fromHead: fromHead, start: start, end: end, table: table)
    }
}
