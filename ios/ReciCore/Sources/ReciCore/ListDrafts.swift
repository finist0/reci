import Foundation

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

    public let dir: URL
    public init(base: URL) { dir = base.appendingPathComponent("list-drafts", isDirectory: true) }

    // The languages of a deck may change while its draft waits. A restored deck may have any id.
    private func file(_ pair: LanguagePair, _ deck: String?) -> URL {
        let name = deck.map { "deck_" + ImportLibrary.digest($0) } ?? pair.learned + "_" + pair.translation
        return dir.appendingPathComponent(name + ".json")
    }

    // With a full disk the last kept copy stays.
    public func write(_ draft: Draft, _ pair: LanguagePair, deck: String? = nil) throws {
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        #if canImport(Darwin)
        var values = URLResourceValues(), folder = dir
        values.isExcludedFromBackup = true
        try folder.setResourceValues(values)
        #endif
        try JSONEncoder().encode(draft).write(to: file(pair, deck), options: .atomic)
    }

    // The list left in this pair, or for this deck; nil when there is none or it cannot be read.
    public func read(_ pair: LanguagePair, deck: String? = nil) -> Draft? {
        (try? Data(contentsOf: file(pair, deck))).flatMap { try? JSONDecoder().decode(Draft.self, from: $0) }
    }

    public func delete(_ pair: LanguagePair, deck: String? = nil) { try? FileManager.default.removeItem(at: file(pair, deck)) }
}
