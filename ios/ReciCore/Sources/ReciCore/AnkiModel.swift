import Foundation

public struct AnkiError: Error, Equatable {
    public let code: String
    public init(_ code: String) { self.code = code }
}

// Foundation reports a full disk by its own code or by the POSIX one, which may be inside another error.
public func diskFull(_ error: Error) -> Bool {
    #if canImport(Darwin)
    let e = error as NSError
    if e.domain == NSCocoaErrorDomain && e.code == CocoaError.Code.fileWriteOutOfSpace.rawValue { return true }
    if e.domain == NSPOSIXErrorDomain && e.code == Int(ENOSPC) { return true }
    return (e.userInfo[NSUnderlyingErrorKey] as? Error).map(diskFull) ?? false
    #else
    return false
    #endif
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

// What a reader learned of a file on the way, for a report of its failure (ImportMail). A text
// tells the number of its columns only: with a wrong header setting their names are the first card.
public final class AnkiFacts {
    var format: String?, schema: Int64?, notes: Int?, columns: Int?, types: [[String]]?
    public init() {}
}

// What the screens show before any note is converted: the sections, and per
// note type the number of notes and the first rows for field suggestions.
struct AnkiSummary {
    var sections = [String: String]()
    var notes = [String: Int]()
    var rows = [String: [[String]]]()
    var size = 0

    mutating func add(_ n: AnkiNote) {
        size += 1
        for s in n.sections { sections[s.id] = s.name }
        notes[n.notetypeId, default: 0] += 1
        if !n.oversized && rows[n.notetypeId, default: []].count < 32 { rows[n.notetypeId, default: []].append(n.fields) }
    }
}

// A deck's notes are not kept: every pass reads them again, one at a time,
// from the package's database or from the text.
struct AnkiSource {
    var types: [String: AnkiType]
    var html: Bool
    var hints: [String: [String: String]]
    var readingFields: [String: Set<String>]
    let summary: AnkiSummary
    let scan: ((AnkiNote) throws -> Void) throws -> Void

    init(types: [String: AnkiType], html: Bool, hints: [String: [String: String]] = [:], readingFields: [String: Set<String>] = [:],
         summary: AnkiSummary, scan: @escaping ((AnkiNote) throws -> Void) throws -> Void) {
        self.types = types
        self.html = html
        self.hints = hints
        self.readingFields = readingFields
        self.summary = summary
        self.scan = scan
    }
}

// Frees the Foundation objects one note leaves behind before the next note.
func drained<T>(_ body: () throws -> T) rethrows -> T {
    #if canImport(ObjectiveC)
    return try autoreleasepool(invoking: body)
    #else
    return try body()
    #endif
}

// The note kept with each card for a report repeats the names of its type and its fields. Real decks
// stay far below this; a hostile name would fill the disk.
let longestNames = 256 * 1024 * 1024
func checkNames(_ source: AnkiSource) throws {
    var total = 0
    for (id, count) in source.summary.notes {
        guard let type = source.types[id] else { continue }
        total += type.fields.reduce(type.name.utf8.count, { $0 + $1.utf8.count }) * count
    }
    if total > longestNames { throw AnkiError("limit") }
}

struct AnkiLimits {
    var input = 64 * 1024 * 1024
    var collection = 128 * 1024 * 1024
    var notes = 100000, cards = 50000, cleanBytes = 64 * 1024 * 1024
    // The seconds of this thread a hostile text may take without 256 notes done. Not the time of the
    // clock: the system may stop the app in the middle of a sound deck.
    var stall = 120.0
    var clock: () -> Double = {
        var t = timespec()
        clock_gettime(CLOCK_THREAD_CPUTIME_ID, &t)
        return Double(t.tv_sec) + Double(t.tv_nsec) / 1e9
    }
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

// What a report of a card read wrong sends along: the name of its note type, the fields given to
// the roles of a card (word, meaning, example, its translation, note; nil where none) and the note
// as the deck holds it (AnkiText.rawNote).
struct AnkiNoteInfo: Equatable {
    var type: String, fields: [String?], raw: String
}

// Counts and the first cards of a conversion. A later pass converts the notes
// again instead of keeping every card.
struct AnkiPreview {
    var count = 0
    var counts = [String: Int](), first = [String: [AnkiCard]]()
    var cloze = 0, emptyAfterMedia = 0, emptyRequired = 0, mediaReferences = 0, oversized = 0
    var replay: ((AnkiCard, AnkiNoteInfo?) throws -> Void) throws -> Void = { _ in }

    func forEachCard(_ each: (AnkiCard) throws -> Void) throws { try replay { card, _ in try each(card) } }
    // With the note of each card, made in this pass only: a deck may hold thousands of long notes.
    func forEachCardWithNote(_ each: (AnkiCard, AnkiNoteInfo?) throws -> Void) throws { try replay(each) }
}
