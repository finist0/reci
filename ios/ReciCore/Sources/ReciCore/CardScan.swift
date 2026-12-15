import Foundation

// Finds the cards of the given keys in the JSON of a deck as the build writes it, an array of
// objects that each start with {"key":"<key>", and gives the JSON of each without parsing the
// others: the bytes are looked through for the starts of the cards, and the object of a key
// wanted is taken to its closing brace. Stops once every key is found. CardScan.kt on Android.
public enum CardScan {
    private static let start: [UInt8] = Array(#"{"key":""#.utf8)

    // The JSON object of each key found, by key.
    public static func objects(_ data: Data, keys: Set<String>) -> [String: Data] {
        var left = Set(keys.map { Array($0.utf8) })
        var out: [String: Data] = [:]
        data.withUnsafeBytes { (raw: UnsafeRawBufferPointer) in
            let b = raw.bindMemory(to: UInt8.self)
            let n = b.count
            let s = start
            var i = 0
            while i < n && !left.isEmpty {
                if b[i] != 0x7B {
                    i += 1
                    continue
                }
                var m = 0
                while m < s.count && i + m < n && b[i + m] == s[m] { m += 1 }
                if m < s.count {
                    i += 1
                    continue
                }
                // The key: no card key has a quote or a backslash in it.
                var e = i + m
                while e < n && b[e] != 0x22 { e += 1 }
                let key = Array(b[(i + m)..<min(e, n)])
                if e >= n || !left.contains(key) {
                    i = e
                    continue
                }
                // To its closing brace, the braces in its strings left out.
                var depth = 0
                var inString = false
                var escaped = false
                var j = i
                while j < n {
                    let c = b[j]
                    if inString {
                        if escaped {
                            escaped = false
                        } else if c == 0x5C {
                            escaped = true
                        } else if c == 0x22 {
                            inString = false
                        }
                    } else if c == 0x22 {
                        inString = true
                    } else if c == 0x7B {
                        depth += 1
                    } else if c == 0x7D {
                        depth -= 1
                        if depth == 0 { break }
                    }
                    j += 1
                }
                if j >= n { break }
                out[String(decoding: key, as: UTF8.self)] = Data(b[i...j])
                left.remove(key)
                i = j + 1
            }
        }
        return out
    }
}

extension DeckFiles {
    // Some cards of a deck by key, read alone from its file (CardScan) with its patch on top, in
    // the order of keys; a key of no card is left out. For the screen of a card a tap opened and
    // the cards a tap offers, before the whole deck is in.
    public static func cards(_ deck: Deck, keys: [String], patch: DictPatch?, resource: (String) -> Data?) -> [Word] {
        var patched: [String: Word] = [:]
        for w in patch?.words ?? [] where patched[w.key] == nil { patched[w.key] = w }
        let gone = Set(patch?.removed ?? [])
        let rest = Set(keys.filter { patched[$0] == nil && !gone.contains($0) })
        let objects: [String: Data] = rest.isEmpty ? [:] : resource(deck.words).map { CardScan.objects($0, keys: rest) } ?? [:]
        var read: [String: Word] = [:]
        for (k, o) in objects {
            var one = Data("[".utf8)
            one.append(o)
            one.append(Data("]".utf8))
            if let w = (try? Word.decode(one, deck: deck))?.first { read[k] = w }
        }
        return keys.compactMap { k in gone.contains(k) ? nil : patched[k] ?? read[k] }
    }
}

extension DeckFiles {
    // The words of the language learned the rows of a card name, its synonyms, antonyms and words
    // under «Ещё по теме», which link to their cards (Repo.wordByCyr).
    public static func named(_ w: Word) -> [String] { w.syn + w.ant + w.related.map(\.word) }

    // The cards read alone (alone) with those the rows of the card key name, so that they link at
    // once as they do once the deck is in: headed gives the keys of the cards whose headword is
    // one of the words, in the order of the deck, from its word index; read, the cards of keys.
    // Those keys go last, in the order of the deck, the card itself among them in its place, so
    // that of two cards of one headword the first in the deck is the one a row opens, as with
    // the whole deck. nil when the rows name no card that is not there yet. OtherDecks.withNamed
    // on Android.
    public static func withNamed(_ alone: [Word], key: String, headed: ([String]) -> [String], read: ([String]) -> [Word]) -> [Word]? {
        guard let w = alone.first(where: { $0.key == key }) else { return nil }
        let names = named(w)
        if names.isEmpty { return nil }
        let keys = headed(names + [w.cyr])
        var had: [String: Word] = [:]
        for c in alone where had[c.key] == nil { had[c.key] = c }
        var more: [String: Word] = [:]
        for c in read(keys.filter { had[$0] == nil }) where more[c.key] == nil { more[c.key] = c }
        if more.isEmpty { return nil }
        let inKeys = Set(keys)
        return alone.filter { !inKeys.contains($0.key) } + keys.compactMap { had[$0] ?? more[$0] }
    }
}
