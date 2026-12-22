public struct AnkiError: Error, Equatable {
    public let code: String
    init(_ code: String) { self.code = code }
}

struct AnkiSection: Hashable {
    var id: String, name: String
}

struct AnkiType {
    var id: String, name: String, fields: [String]
}

struct AnkiNote {
    var guid: String?
    var notetypeId: String
    var fields: [String]
    var sections: [AnkiSection]
    var cloze = false
    var noteId: String?
    var oversized = false
}

struct AnkiSource {
    var notes: [AnkiNote]
    var types: [String: AnkiType]
    var html: Bool
    var hints: [String: [String: String]] = [:]
    var readingFields: [String: Set<String>] = [:]
}

struct AnkiLimits {
    var input = 64 * 1024 * 1024
    var collection = 128 * 1024 * 1024
    var notes = 100000, cards = 50000, cleanBytes = 64 * 1024 * 1024
}

public struct AnkiMapping {
    public var word = 0, meaning = 1
    public var example: Int?, exampleTranslation: Int?, note: Int?
}

struct AnkiCard {
    var noteId: String?
    var notetypeId: String
    var guid: String?
    var sections: [AnkiSection]
    var word: String
    var meaning: String
    var example: String?
    var exampleTranslation: String?
    var note: String?
}

struct AnkiPreview {
    var cards = [AnkiCard]()
    var cloze = 0, emptyAfterMedia = 0, emptyRequired = 0, mediaReferences = 0, oversized = 0
}
