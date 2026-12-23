import Foundation

// The unsaved word lists of My decks, a file for each pair of languages, so that a list outlives
// its screen and the app and never opens under another pair. The system backup leaves them out.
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

    private func file(_ pair: LanguagePair) -> URL { dir.appendingPathComponent(pair.learned + "_" + pair.translation + ".json") }

    // With a full disk the last kept copy stays.
    public func write(_ draft: Draft, _ pair: LanguagePair) throws {
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        #if canImport(Darwin)
        var values = URLResourceValues(), folder = dir
        values.isExcludedFromBackup = true
        try folder.setResourceValues(values)
        #endif
        try JSONEncoder().encode(draft).write(to: file(pair), options: .atomic)
    }

    // The list left in this pair; nil when there is none or it cannot be read.
    public func read(_ pair: LanguagePair) -> Draft? {
        (try? Data(contentsOf: file(pair))).flatMap { try? JSONDecoder().decode(Draft.self, from: $0) }
    }

    public func delete(_ pair: LanguagePair) { try? FileManager.default.removeItem(at: file(pair)) }
}
