import Foundation

public struct ImportedFamily: Identifiable, Equatable {
    public let id, name, learned, translation: String
}

public struct DeckImpact: Equatable {
    public let cards, stars, studied: Int
}

extension ImportLibrary {
    static func identity(_ card: AnkiCard) throws -> String {
        if let guid = card.guid { return "g:" + guid }
        if let id = card.noteId { return "n:" + id }
        return "t:" + String(decoding:try JSONEncoder().encode(fields(card)),as:UTF8.self)
    }
    static func fields(_ c: AnkiCard) -> [String] {
        [c.word,c.meaning,c.example ?? "",c.exampleTranslation ?? "",c.note ?? ""]
    }
    func families() throws -> [ImportedFamily] {
        try rows("SELECT id,name,learned,translation FROM families ORDER BY rowid").map {
            ImportedFamily(id:$0[0],name:$0[1],learned:$0[2],translation:$0[3])
        }
    }
    func impact(_ id: String) throws -> DeckImpact {
        let values = try rows("SELECT coalesce(value,'') FROM cards LEFT JOIN progress ON card=id WHERE family=?",[id])
        var stars = 0, studied = 0
        for row in values where !row[0].isEmpty {
            let p = try JSONDecoder().decode(Progress.self,from:Data(row[0].utf8))
            if p.fav { stars += 1 }
            if Self.begun(p) { studied += 1 }
        }
        return DeckImpact(cards:values.count,stars:stars,studied:studied)
    }
    func verifyImpact(_ id: String, _ shown: DeckImpact) throws {
        guard try impact(id) == shown else { throw AnkiError("staleRevision") }
    }

    static func digest(_ text: String) -> String {
        var hash = SHA256()
        hash.update(Data(text.utf8))
        return hash.finish()
    }
}

public struct ImportDocument {
    fileprivate let source: AnkiSource
    public let fields: [String:[String]], types: [String:String], sections: [String:String]
    public let branches: [String:Set<String>]
    public let counts: [String:Int]
    public func commonName(in selected: Set<String>) -> String? {
        let paths = selected.compactMap { sections[$0] }.map { $0.components(separatedBy:"::") }
        guard let first = paths.first else { return nil }
        let parts = first.indices.prefix { i in paths.allSatisfy { $0.count > i && $0[i] == first[i] } }
        return parts.isEmpty ? nil : first.prefix(parts.count).joined(separator:"::")
    }
    public let samples: [String:[String]], defaults: [String:AnkiMapping]
    public init(file: URL, separator: UInt8? = nil, header: Bool = false, html: Bool? = nil, facts: AnkiFacts = AnkiFacts()) throws {
        let input = try Data(contentsOf:file,options:.mappedIfSafe)
        let parsed = try AnkiReader.read(input,name:file.lastPathComponent,scratch:file.deletingLastPathComponent(),separator:separator,header:header,html:html,facts:facts)
        source = parsed
        fields = parsed.types.mapValues(\.fields)
        types = parsed.types.mapValues(\.name)
        defaults = parsed.types.mapValues { type in AnkiText.suggestType(parsed,type) }
        let labels = parsed.summary.sections
        let examples = try parsed.summary.rows.compactMapValues { rows in
            try rows.first.map { row in try row.map { String(try AnkiText.clean($0,html:parsed.html).prefix(100)) } }
        }
        counts = parsed.summary.notes
        var tree = [String:Set<String>]()
        for (id,name) in labels {
            guard name.utf8.count <= 65536 else { throw AnkiError("limit") }
            var path = ""
            // An unusually long or deep name stands alone: all its beginnings together could fill the memory.
            let parts = name.utf16.count > 1024 ? [name] : name.components(separatedBy:"::")
            for part in parts.count > 32 ? [name] : parts {
                try Task.checkCancellation()
                path += (path.isEmpty ? "" : "::") + part
                tree[path,default:[]].insert(id)
            }
        }
        branches = tree
        samples = examples
        sections = labels
    }
}

public struct DeckReview {
    fileprivate var preview: AnkiPreview, names: [String:[String?]]
    public let learned, translation: (tag:String?, confidence:String)
    public let samples: [String:[String]]
    public let counts: [String:Int]
    public var count: Int { preview.count }
    public var skipped: [Int] { [preview.cloze,preview.emptyAfterMedia,preview.emptyRequired,preview.mediaReferences] }
    public var oversized: Int { preview.oversized }
}

public struct DeckPublication {
    public let family: String, pair: LanguagePair, sections: [String]
}

public struct DeckCatalogue {
    public var revision: Int, families: [ImportedFamily]
    // How many cards each of them has.
    public var sizes = [String:Int]()
}

public struct DeckImporter {
    // Existing backups retain the older storage grammar; new choices require unique variants and extensions.
    public static func inputLanguageTag(_ text: String) throws -> String {
        let tag = try ImportLibrary.canonicalTag(text)
        var seen = Set<Substring>()
        var inExtension = false
        for part in tag.split(separator:"-").dropFirst(tag.hasPrefix("x-") ? 0 : 1) {
            if part == "x" { break }
            if part.count == 1 { inExtension = true }
            if part.count == 1 || (!inExtension && (part.count >= 5 || part.count == 4 && part.first?.isNumber == true)) {
                guard seen.insert(part).inserted else { throw AnkiError("invalidLanguage") }
            }
        }
        return tag
    }

    // One and the same for the spellings of a language, as its older code.
    public static func languageIdentity(_ tag: String) -> String { ImportLibrary.languageIdentity(tag) }

    public let dir: URL
    public init(dir: URL) { self.dir = dir }
    private var exists: Bool { FileManager.default.fileExists(atPath:dir.appendingPathComponent("import-library.db").path) }
    public func catalogue() throws -> DeckCatalogue {
        guard exists else { return DeckCatalogue(revision:0,families:[]) }
        let db = try ImportLibrary(dir:dir,create:false)
        var result = DeckCatalogue(revision:0,families:[])
        try db.transaction(readOnly:true) { result = try DeckCatalogue(revision:db.revision(),families:db.families(),sizes:db.sizes()) }
        return result
    }
    // The file or link each deck of the library came from.
    public func origins() throws -> [String:String] {
        guard FileManager.default.fileExists(atPath:dir.appendingPathComponent(ImportNotes.file).path) else { return [:] }
        return try ImportNotes(dir:dir).origins()
    }
    public func impact(_ id: String, revision: Int) throws -> DeckImpact {
        let db = try ImportLibrary(dir:dir,create:false)
        let result = try db.impact(id)
        guard try db.revision() == revision else { throw AnkiError("staleRevision") }
        return result
    }
    // course is the pair learned now, which a guess among close languages leans to.
    public func review(_ document: ImportDocument, mappings: [String:AnkiMapping], sections: Set<String>,
                       profiles: URL, course: [String] = [], progress: (Int,Int) -> Void = { _,_ in }) throws -> DeckReview {
        let source = document.source
        let detector = try AnkiLanguages(JSONDecoder().decode([String:String].self,from:Data(contentsOf:profiles)))
        var names = [String:[String?]](), sample = AnkiLanguages.Sample(), hints = AnkiLanguages.Hints(source,mappings)
        let preview = try AnkiText.map(source,mappings:mappings.mapValues { Optional($0) },select:{ original in
            var n = original
            n.sections.removeAll { !sections.contains($0.id) }
            return mappings[n.notetypeId] == nil || n.sections.isEmpty ? nil : n
        },each:{ n, card in
            hints.add(n)
            if names[n.notetypeId] == nil, let map = mappings[n.notetypeId], let fields = document.fields[n.notetypeId] {
                let indices: [Int?] = [map.word,map.meaning,map.example,map.exampleTranslation,map.note]
                names[n.notetypeId] = indices.map { index in
                    guard let index, fields.indices.contains(index) else { return nil }
                    let label = fields[index]
                    return fields.filter { $0 == label }.count == 1 ? label : nil
                }
            }
            if let card { sample.add(card) }
        },progress:progress)
        let guesses = try detector.pair(sample,learnedHint:hints.learned,translationHint:hints.translation,course:course)
        let samples = preview.first.mapValues { rows in
            rows.map { card in
                let fields: [String?] = [card.word,Word.senseLine(card.meaning),card.example.map(Word.plainExample),card.exampleTranslation,card.note.map(AnkiMarkup.plain)]
                return fields.compactMap { $0 }.filter { !$0.isEmpty }.map { String($0.prefix(120)) }.joined(separator:" — ")
            }
        }
        return DeckReview(preview:preview,names:names,learned:(guesses.learned.tag,guesses.learned.confidence),
                          translation:(guesses.translation.tag,guesses.translation.confidence),
                          samples:samples,counts:preview.counts)
    }
    public func published(_ job: String) throws -> Bool {
        guard exists else { return false }
        let db = try ImportLibrary(dir:dir,create:false)
        guard try !db.rows("SELECT 1 FROM sqlite_master WHERE name='publications'").isEmpty else { return false }
        return try !db.rows("SELECT 1 FROM publications WHERE job=?",[job]).isEmpty
    }
    // Makes a deck of its own of the review.
    public func save(_ review: DeckReview, name: String, learned: String, translation: String,
                     family: String = UUID().uuidString, job: String, origin: String? = nil) throws -> DeckPublication {
        guard !name.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty else { throw AnkiError("invalidMapping") }
        let db = try ImportLibrary(dir:dir)
        return try db.publish(name:name,learned:learned,translation:translation,preview:review.preview,family:family,
                              expected:db.revision(),receipt:job,mapping:review.names,origin:origin)
    }
    public func rename(_ id: String, name: String, revision: Int) throws {
        guard !name.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty else { throw AnkiError("invalidMapping") }
        try ImportLibrary(dir:dir,create:false).rename(id,name:name,expected:revision)
    }
    public func correct(_ id: String, learned: String, translation: String, revision: Int) throws {
        try ImportLibrary(dir:dir,create:false).correct(id,learned:learned,translation:translation,expected:revision)
    }
    public func delete(_ id: String, revision: Int, impact: DeckImpact) throws {
        try ImportLibrary(dir:dir,create:false).delete(id,expected:revision,impact:impact)
    }
    // What a report of an imported card starts with; nil for a card the library no longer has.
    public func report(_ card: String) throws -> ImportedReport? {
        guard exists else { return nil }
        return try ImportLibrary(dir:dir,create:false).report(card)
    }
}
