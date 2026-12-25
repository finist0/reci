import Foundation

// Word lists to learn for a lesson: the words of a pasted text or of the favourites, translated
// from the dictionary of the pair where it has them, saved as a private deck of the library.
// The port of web/v225/school-list.js; tests/school-lists.json checks both.
public enum SchoolList {
    // A word of a pasted text with the senses typed after a dash or a tab on its line.
    public struct Entry: Equatable {
        public let word: String
        public let meanings: [String]
    }

    // Where the translation of a row comes from: our dictionary, the user, Wiktionary, a private
    // card of the pair, or nowhere yet.
    public enum Origin: String, Codable, Sendable {
        case untranslated = "", deck, own, wiki
        case privateCard = "private"
    }

    public struct Row: Codable, Equatable, Sendable {
        public var word: String
        public var meanings: [String]
        public var example = "", exampleTr = "", note = ""
        public var origin: Origin
    }

    // The blanks spelled out: \s of the system's expressions is not that of JavaScript, as `blank`.
    private static let listMark = #"^(?:[0-9]+[.)]|[-–—•*])[\t-\r \u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000\uFEFF]+"#
    private static let pairMark = #"\t| [-–—] "#

    // What \s is in JavaScript. The sets of Foundation differ in U+0085, U+200B and U+FEFF.
    static let blank: CharacterSet = {
        var set = CharacterSet(charactersIn: "\t\n\u{B}\u{C}\r \u{A0}\u{1680}\u{2028}\u{2029}\u{202F}\u{205F}\u{3000}\u{FEFF}")
        set.insert(charactersIn: "\u{2000}"..."\u{200A}")
        return set
    }()

    // JavaScript parts the text by UTF-16 units, so the separators are scalars here, not characters.
    static func squeeze(_ text: String) -> String {
        text.components(separatedBy: blank).filter { !$0.isEmpty }.joined(separator: " ")
    }
    private static func parts(_ text: String, _ separators: String) -> [String] {
        text.components(separatedBy: CharacterSet(charactersIn: separators)).map(squeeze).filter { !$0.isEmpty }
    }

    // The entries of a pasted text: the translation typed after a dash or a tab on the word's
    // line, else none. Repeats by the search key keep the first.
    public static func splitWords(_ text: String, _ lang: String) -> [Entry] {
        var seen = Set<String>(), out = [Entry]()
        func add(_ word: String, _ meanings: [String]) {
            let key = SearchCore.fold(word, lang)
            guard !key.isEmpty, seen.insert(key).inserted else { return }
            out.append(Entry(word: word, meanings: meanings))
        }
        for raw in text.components(separatedBy: CharacterSet(charactersIn: "\r\n")) {
            let line = raw.trimmingCharacters(in: blank).replacingOccurrences(of: listMark, with: "", options: .regularExpression)
            if let pair = line.range(of: pairMark, options: .regularExpression) {
                add(squeeze(String(line[..<pair.lowerBound])), parts(String(line[pair.upperBound...]), ",;"))
            } else {
                for part in line.components(separatedBy: CharacterSet(charactersIn: ",;")) { add(squeeze(part), []) }
            }
        }
        return out
    }

    // The built-in cards of a pair by the search key of their headword, the first in dictionary
    // order for a headword several cards share. Comparisons, notes and private cards are not
    // words to look up.
    public static func dictionaryIndex(_ words: [Word], _ lang: String) -> [String: Word] {
        var index = [String: Word]()
        for w in words where !w.imported && !w.isArticle {
            let key = SearchCore.fold(w.cyr, lang)
            if !key.isEmpty && index[key] == nil { index[key] = w }
        }
        return index
    }

    private static func ownRow(_ w: Word, _ origin: Origin) -> Row {
        Row(word: w.cyr, meanings: Array(w.meanings.prefix(3)), example: w.examples.first?.text ?? "",
            exampleTr: w.examples.first?.tr ?? "", origin: origin)
    }

    public static func rowsOf(_ entries: [Entry], _ index: [String: Word], _ lang: String) -> [Row] {
        entries.map { e in
            guard let w = index[SearchCore.fold(e.word, lang)] else {
                return Row(word: e.word, meanings: e.meanings, origin: e.meanings.isEmpty ? .untranslated : .own)
            }
            guard e.meanings.isEmpty else {
                var row = ownRow(w, .own)
                row.meanings = e.meanings
                return row
            }
            return ownRow(w, .deck)
        }
    }

    // The starred cards of the deck as rows, and the number skipped: the comparisons and notes. A
    // star belongs to its pair, so every card starred here is of this one.
    public static func favouriteRows(_ favourites: [Word]) -> (rows: [Row], skipped: Int) {
        let rows = favourites.filter { !$0.isArticle }.map { w -> Row in
            guard w.imported else { return ownRow(w, .deck) }
            // The note may name the source of the text, which its licence asks for.
            var row = ownRow(w, .privateCard)
            row.note = w.note
            return row
        }
        return (rows, favourites.count - rows.count)
    }

    // Rows added to a draft: a word already in it stays as it is.
    public static func merge(_ draft: [Row], _ rows: [Row], _ lang: String) -> [Row] {
        var keys = Set(draft.map { SearchCore.fold($0.word, lang) })
        return draft + rows.filter { keys.insert(SearchCore.fold($0.word, lang)).inserted }
    }

    // A translation typed into a row of the draft, which shows its senses parted by semicolons.
    public static func retyped(_ row: Row, _ text: String) -> Row {
        var next = row
        next.meanings = parts(text, ";")
        next.origin = next.meanings.isEmpty ? .untranslated : .own
        return next
    }

    // A row with what Wiktionary gave for its word. Its text is under a licence that asks to name
    // the source, so the card keeps the address of the article.
    public static func found(_ row: Row, _ hit: Wiktionary.Found, url: String) -> Row {
        Row(word: row.word, meanings: hit.senses, example: hit.example, exampleTr: hit.exampleTr,
            note: "Wiktionary (CC BY-SA 4.0): " + url, origin: .wiki)
    }

    public static func needsTranslation(_ rows: [Row]) -> Int { rows.filter { $0.meanings.isEmpty }.count }

    // The draft as the preview the library publishes: one section named as the list, each row a
    // card of its own GUID, so that a corrected row keeps its star and progress.
    static func previewOf(_ rows: [Row], name: String, guid: () -> String = { UUID().uuidString.lowercased() }) -> AnkiPreview {
        let cards = rows.map { r in
            AnkiCard(noteId: nil, notetypeId: "list", guid: guid(), sections: [AnkiSection(id: "list", name: name)], word: r.word,
                     meaning: r.meanings.joined(separator: "; "), example: r.example, exampleTranslation: r.exampleTr, note: r.note)
        }
        var preview = AnkiPreview()
        preview.count = cards.count
        preview.replay = { each in for c in cards { try each(c, nil) } }
        return preview
    }

    // A row of a private deck studied in columns and in the exercises. The example is the text of
    // the card, its lines not parted into examples.
    public struct ColumnRow: Equatable, Sendable {
        public let key, word: String
        public let meanings: [String]
        public let example, exampleTr: String
    }

    // The cards of a private deck as rows, in the deck's order.
    public static func columnRows(_ cards: [Word]) -> [ColumnRow] {
        cards.map { w in
            ColumnRow(key: w.key, word: w.cyr, meanings: w.meanings, example: w.examples.map(\.text).joined(separator: "\n"),
                      exampleTr: w.examples.map(\.tr).joined(separator: "\n"))
        }
    }

    // The card a long press opens for a row: the dictionary's card of the headword, else the
    // row's own.
    public static func cardKey(_ row: ColumnRow, _ index: [String: Word], _ lang: String) -> String {
        index[SearchCore.fold(row.word, lang)]?.key ?? row.key
    }

    // The row order shuffled (Fisher-Yates); random gives a number in 0..<1.
    public static func shuffled(_ order: [Int], random: () -> Double = { Double.random(in: 0..<1) }) -> [Int] {
        var out = order
        for i in stride(from: out.count - 1, to: 0, by: -1) { out.swapAt(i, Int(random() * Double(i + 1))) }
        return out
    }
}

extension DeckImporter {
    // A list is a new family, which no other change can conflict with, so it is written against
    // the library as it is now rather than the catalogue the screen read.
    // Gives the id of its family.
    @discardableResult public func saveList(_ rows: [SchoolList.Row], name: String, pair: LanguagePair) throws -> String {
        let db = try ImportLibrary(dir: dir)
        return try db.commit(name: name, learned: pair.learned, translation: pair.translation,
                      preview: SchoolList.previewOf(rows, name: name), expected: db.revision())
    }
}
