import Foundation

// The form of a message about the catalogue, as it is filled in and as it was opened.
public struct MessageEdit: Codable, Equatable, Sendable {
    public struct Fields: Codable, Equatable, Sendable {
        public var link: String, learned: String, translation: String, problem: String?, email: String
        // The last two: what a language is called that the list lacks.
        public var comment = "", otherLearned = "", otherTranslation = ""

        fileprivate var filled: [String?] {
            [link, email, comment, otherLearned, otherTranslation].map { Optional($0.trimmingCharacters(in: .whitespacesAndNewlines)) }
                + [learned, translation, problem]
        }
    }

    // The deck of the catalogue with the problem, nil for an offer.
    public let deck: String?
    private let opened: Fields
    public var fields: Fields

    public init(deck: String? = nil, problem: String? = nil, link: String = "", learned: String = "", translation: String = "", email: String = "") {
        self.deck = deck
        opened = Fields(link: link, learned: learned, translation: translation, problem: problem, email: email)
        fields = opened
    }

    // Whether something was typed or chosen.
    public var changed: Bool { fields.filled != opened.filled }
}

// The unsaved word lists of My decks, a file for each pair of languages and for each deck words are
// added to, so that a list outlives its screen and the app and never opens under another pair or
// deck. The system backup leaves them out.
public struct ListDrafts: Sendable {
    public struct Draft: Codable, Equatable, Sendable {
        public var name, text: String
        public var rows: [SchoolList.Row]

        public init(name: String, text: String, rows: [SchoolList.Row]) {
            self.name = name
            self.text = text
            self.rows = rows
        }
    }

    // What was typed into an open deck and not saved: its new name or a word being corrected, with the
    // search and the number of words shown, by which the word is in sight again. And a message not
    // sent, which may stand over a deck or over none.
    public struct Typed: Codable, Equatable, Sendable {
        public var deck: String?, query: String, shown: Int
        public var name: String?, edit: WordEdit?, message: MessageEdit?

        public init(deck: String?, query: String, shown: Int, name: String?, edit: WordEdit?, message: MessageEdit?) {
            self.deck = deck
            self.query = query
            self.shown = shown
            self.name = name
            self.edit = edit
            self.message = message
        }
    }

    public let dir: URL
    public init(base: URL) { dir = base.appendingPathComponent("list-drafts", isDirectory: true) }

    // The languages of a deck may change while its draft waits. A restored deck may have any id.
    private func file(_ pair: LanguagePair, _ deck: String?) -> URL {
        let name = deck.map { "deck_" + ImportLibrary.digest($0) } ?? pair.learned + "_" + pair.translation
        return dir.appendingPathComponent(name + ".json")
    }

    // With a full disk the last kept copy stays.
    public func write(_ draft: Draft, _ pair: LanguagePair, deck: String? = nil) throws { try write(draft, to: file(pair, deck)) }

    private func write<T: Encodable>(_ value: T, to file: URL) throws {
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        #if canImport(Darwin)
        var values = URLResourceValues(), folder = dir
        values.isExcludedFromBackup = true
        try folder.setResourceValues(values)
        #endif
        try JSONEncoder().encode(value).write(to: file, options: .atomic)
    }

    // The list left in this pair, or for this deck; nil when there is none or it cannot be read.
    public func read(_ pair: LanguagePair, deck: String? = nil) -> Draft? {
        (try? Data(contentsOf: file(pair, deck))).flatMap { try? JSONDecoder().decode(Draft.self, from: $0) }
    }

    public func delete(_ pair: LanguagePair, deck: String? = nil) { try? FileManager.default.removeItem(at: file(pair, deck)) }

    // One for the whole screen, as one deck is open at a time. No pair of languages has such a name.
    private var typedFile: URL { dir.appendingPathComponent("typed.json") }

    public func write(_ typed: Typed) throws { try write(typed, to: typedFile) }
    public func typed() -> Typed? { (try? Data(contentsOf: typedFile)).flatMap { try? JSONDecoder().decode(Typed.self, from: $0) } }
    public func deleteTyped() { try? FileManager.default.removeItem(at: typedFile) }
}
