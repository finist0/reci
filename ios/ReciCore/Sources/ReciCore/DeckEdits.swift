import Foundation

// A word of one's own deck or list as the library has it, the translation with its marks.
public struct DeckWord: Identifiable, Equatable, Sendable {
    public let id, word, meaning: String

    // The translation as a field for editing shows it: without the formatting, and without the
    // marks of a dictionary entry.
    public var shownMeaning: String {
        DeckEdits.unmarked(meaning).components(separatedBy: CharacterSet(charactersIn: "\n"))
            .map { $0.trimmingCharacters(in: SchoolList.blank) }.joined(separator: "\n")
    }
}

extension DeckWord {
    // The translation on one line, for a list of words.
    public var line: String { Word.senseLine(meaning) }
}

// A word being corrected: the texts of its fields, and those they had first.
public struct WordEdit: Codable, Equatable, Sendable {
    public let id: String
    private var oldWord, oldMeaning: String
    public var word, meaning: String

    public init(_ w: DeckWord) {
        id = w.id
        oldWord = SchoolList.squeeze(w.word)
        oldMeaning = w.shownMeaning
        word = oldWord
        meaning = oldMeaning
    }

    // By their bytes: Swift takes a letter and its accent for equal to the letter with it.
    private var typedWord: String? { word.utf8.elementsEqual(oldWord.utf8) ? nil : word }
    private var typedMeaning: String? { meaning.utf8.elementsEqual(oldMeaning.utf8) ? nil : meaning }
    public var changed: Bool { typedWord != nil || typedMeaning != nil }
    // Only what was typed: the other text keeps its formatting.
    public var edits: DeckEdits { DeckEdits(changed: [.init(id: id, word: typedWord, meaning: typedMeaning)]) }

    // What was typed after `saved` was sent to be stored, as an edit of the stored texts; nil if nothing.
    public func typedSince(_ saved: WordEdit) -> WordEdit? {
        guard id == saved.id else { return self }
        var next = self
        next.oldWord = saved.word
        next.oldMeaning = saved.meaning
        return next.changed ? next : nil
    }
}

// An edit of the words of a deck, which ImportLibrary.revise stores in one transaction. The rules
// are those of web/v225/deck-edits.js; tests/deck-edits.json has the cases for all three apps.
public struct DeckEdits: Equatable, Sendable {
    // The texts as typed, nil for one that stays.
    public struct Changed: Equatable, Sendable {
        public let id: String
        public let word, meaning: String?

        public init(id: String, word: String? = nil, meaning: String? = nil) {
            self.id = id
            self.word = word
            self.meaning = meaning
        }
    }

    public let changed: [Changed]
    // Words that all have a translation; one the deck has is not added again.
    public let added: [SchoolList.Row]
    // The ids of cards.
    public let removed: Set<String>

    public init(changed: [Changed] = [], added: [SchoolList.Row] = [], removed: Set<String> = []) {
        self.changed = changed
        self.added = added
        self.removed = removed
    }

    fileprivate static func unmarked(_ text: String) -> String {
        AnkiMarkup.plain(text).components(separatedBy: CharacterSet(charactersIn: Word.senseMark)).joined(separator: " ")
    }

    // Marks typed or pasted are no formatting.
    static func typedWord(_ text: String) -> String { SchoolList.squeeze(unmarked(text)) }

    // Senses parted by semicolons or lines, as in a word list.
    static func typedMeaning(_ text: String) -> String {
        text.components(separatedBy: CharacterSet(charactersIn: "\r\n")).map { line in
            line.components(separatedBy: CharacterSet(charactersIn: ";")).map(typedWord).filter { !$0.isEmpty }.joined(separator: "; ")
        }.filter { !$0.isEmpty }.joined(separator: "\n")
    }
}

extension DeckImporter {
    // The words of a deck in its order.
    public func words(_ id: String) throws -> [DeckWord] { try ImportLibrary(dir: dir, create: false).words(id) }

    // The sections of a deck in its order; added words go into the last one.
    public func sectionNames(_ id: String) throws -> [String] { try ImportLibrary(dir: dir, create: false).sectionNames(id) }

    // Whether removing the card loses progress or a star.
    public func begun(_ card: String) throws -> Bool { try ImportLibrary(dir: dir, create: false).begun(card) }

    // Gives how many words were added.
    public func revise(_ id: String, _ edits: DeckEdits, revision: Int) throws -> Int {
        try ImportLibrary(dir: dir, create: false).revise(id, edits, expected: revision)
    }
}
