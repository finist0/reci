import Foundation

public struct ImportedFamily: Identifiable, Equatable {
    public let id, name, learned, translation: String
}

public struct DeckImpact: Equatable {
    public let cards, stars, studied: Int
}

public enum ImportDirection { case same, reversed, uncertain }

public struct ImportComparison {
    public var added = 0, changed = 0, unchanged = 0, retained = 0
    public var partial = false
    public var direction = ImportDirection.same

    public func displayed(separate: Bool) -> ImportComparison {
        guard separate else { return self }
        var result = self
        result.added = added + changed + unchanged
        result.changed = 0; result.unchanged = 0; result.retained = 0
        return result
    }
}

extension ImportLibrary {
    static func identity(_ card: AnkiCard) throws -> String {
        if let guid = card.guid { return "g:" + guid }
        if let id = card.noteId { return "n:" + id }
        return "t:" + String(decoding:try JSONEncoder().encode(fields(card)),as:UTF8.self)
    }
    private static func fields(_ c: AnkiCard) -> [String] {
        [c.word,c.meaning,c.example ?? "",c.exampleTranslation ?? "",c.note ?? ""]
    }
    func families() throws -> [ImportedFamily] {
        try rows("SELECT id,name,learned,translation FROM families ORDER BY rowid").map {
            ImportedFamily(id:$0[0],name:$0[1],learned:$0[2],translation:$0[3])
        }
    }
    func mappings(_ family: String) throws -> [String:[String?]] {
        guard try !rows("SELECT 1 FROM sqlite_master WHERE name='importMappings'").isEmpty,
              let json = try rows("SELECT value FROM importMappings WHERE family=?",[family]).first?.first else { return [:] }
        return try JSONDecoder().decode([String:[String?]].self,from:Data(json.utf8))
    }
    func impact(_ id: String) throws -> DeckImpact {
        let values = try rows("SELECT coalesce(value,'') FROM cards LEFT JOIN progress ON card=id WHERE family=?",[id])
        var stars = 0, studied = 0
        for row in values where !row[0].isEmpty {
            let p = try JSONDecoder().decode(Progress.self,from:Data(row[0].utf8))
            if p.fav { stars += 1 }
            if p.seen > 0 || p.phase != 0 || p.state != Mark.new { studied += 1 }
        }
        return DeckImpact(cards:values.count,stars:stars,studied:studied)
    }
    func verifyImpact(_ id: String, _ shown: DeckImpact?) throws {
        guard let shown, try impact(id) == shown else { throw AnkiError("staleRevision") }
    }
    func comparison(_ family: String, _ preview: AnkiPreview, _ mapping: [String:[String?]]) throws -> ImportComparison {
        let count = try rows("SELECT count(*) FROM cards WHERE family=?",[family])[0][0]
        guard let size = Int(count) else { throw AnkiError("libraryQuery") }
        let history = try mappings(family)
        // Phase B families did not record note types. A partial update cannot
        // vouch for the direction of a type it never saw.
        let legacy = try history.isEmpty || rows("SELECT legacy FROM importMappings WHERE family=?",[family]).first?.first == "1"
        var result = ImportComparison(), ambiguous = Set<String>(), evidence = Set<String>()
        for type in Set(preview.cards.map(\.notetypeId)) {
            let a = history[type]?.prefix(2).map { $0 }, b = mapping[type]?.prefix(2).map { $0 }
            if let a, a.count == 2, a[0] != a[1], b == Array(a.reversed()) { result.direction = .reversed }
            let weakLabels = b?.contains { label in
                guard let label else { return true }
                return label.isEmpty || Int(label) != nil
            } ?? true
            if a != b || a?.first == a?.last || weakLabels { ambiguous.insert(type) }
        }
        var seen = [String:Bool](), matched = Set<String>()
        var incoming = [String:Set<String>]()
        for card in preview.cards {
            try Task.checkCancellation()
            incoming[try Self.identity(card),default:[]].formUnion(card.sections.map(\.id))
        }
        for c in preview.cards {
            try Task.checkCancellation()
            let key = try Self.identity(c), fields = Self.fields(c)
            // A small update may touch only one card in a large installed family.
            guard let row = try rows("SELECT id,word,meaning,example,gloss,note FROM cards WHERE family=? AND source=?",[family,key]).first else {
                seen[key] = false
                continue
            }
            matched.insert(key)
            let before = Array(row.dropFirst())
            let edges = Set(try rows("SELECT s.source,s.name FROM memberships m JOIN sections s ON s.id=m.section WHERE m.card=?",[row[0]]))
            if before[0] != before[1] && before[0] == c.meaning && before[1] == c.word { result.direction = .reversed }
            if !Set(edges.map { $0[0] }).isSubset(of:incoming[key] ?? []) { result.partial = true }
            if ambiguous.contains(c.notetypeId) {
                if before[0] != before[1] && before.prefix(2) == fields.prefix(2) { evidence.insert(c.notetypeId) }
                if before.prefix(2) != fields.prefix(2), result.direction == .same { result.direction = .uncertain }
            }
            seen[key] = (seen[key] ?? true) && before == fields && c.sections.allSatisfy { edges.contains([$0.id,$0.name]) }
        }
        if size > 0 && result.direction == .same && ambiguous.subtracting(evidence).contains(where:{ legacy || history[$0] != nil }) {
            result.direction = .uncertain
        }
        result.added = seen.count - matched.count
        result.unchanged = seen.values.filter { $0 }.count
        result.changed = seen.count - result.added - result.unchanged
        result.retained = size - matched.count
        result.partial = result.partial || result.retained > 0
        if result.direction != .same { result.added = seen.count; result.changed = 0; result.retained = 0; result.unchanged = 0 }
        return result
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
    public init(file: URL, separator: UInt8? = nil, header: Bool = false, html: Bool? = nil) throws {
        let input = try Data(contentsOf:file,options:.mappedIfSafe)
        let parsed = try AnkiReader.read(input,name:file.lastPathComponent,scratch:file.deletingLastPathComponent(),separator:separator,header:header,html:html)
        source = parsed
        fields = parsed.types.mapValues(\.fields)
        types = parsed.types.mapValues(\.name)
        defaults = parsed.types.mapValues { type in AnkiText.suggest(type.fields,sample:parsed.notes.first { !$0.oversized && $0.notetypeId == type.id }?.fields ?? []) }
        var labels = [String:String](), examples = [String:[String]]()
        for n in parsed.notes {
            try Task.checkCancellation()
            for s in n.sections { labels[s.id] = s.name }
            if !n.oversized && examples[n.notetypeId] == nil { examples[n.notetypeId] = try n.fields.map { String(try AnkiText.clean($0,html:parsed.html).prefix(100)) } }
        }
        counts = Dictionary(grouping:parsed.notes,by:\.notetypeId).mapValues(\.count)
        var tree = [String:Set<String>]()
        var pathBytes = 0
        for (id,name) in labels {
            guard name.utf8.count <= 65536 else { throw AnkiError("limit") }
            var path = ""
            for part in name.components(separatedBy:"::") {
                try Task.checkCancellation()
                path += (path.isEmpty ? "" : "::") + part
                if tree[path] == nil {
                    pathBytes += path.utf8.count
                    guard pathBytes <= AnkiLimits().cleanBytes else { throw AnkiError("limit") }
                }
                tree[path,default:[]].insert(id)
            }
        }
        branches = tree
        samples = examples
        sections = labels
    }

    public func mappings(history: [String:[String?]]) -> [String:AnkiMapping] {
        var result = defaults
        for (type, names) in history {
            guard names.count == 5, let available = fields[type] else { continue }
            let indices = names.map { name -> Int? in
                let matches = available.indices.filter { available[$0] == name }
                return matches.count == 1 ? matches[0] : nil
            }
            if let w = indices[0], let m = indices[1], w != m {
                result[type] = AnkiMapping(word:w,meaning:m,example:indices[2],exampleTranslation:indices[3],note:indices[4])
            }
        }
        return result
    }
}

public struct DeckReview {
    fileprivate var preview: AnkiPreview, names: [String:[String?]]
    public let learned, translation: (tag:String?, confidence:String)
    public let comparison: ImportComparison
    public let samples: [String:[String]]
    public let counts: [String:Int]
    public var count: Int { preview.cards.count }
    public var skipped: [Int] { [preview.cloze,preview.emptyAfterMedia,preview.emptyRequired,preview.mediaReferences] }
    public var oversized: Int { preview.oversized }
}

public struct DeckPublication {
    public let family: String, pair: LanguagePair, sections: [String]
}

public struct DeckCatalogue {
    public var revision: Int, families: [ImportedFamily]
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

    public let dir: URL
    public init(dir: URL) { self.dir = dir }
    private var exists: Bool { FileManager.default.fileExists(atPath:dir.appendingPathComponent("import-library.db").path) }
    public func catalogue() throws -> DeckCatalogue {
        guard exists else { return DeckCatalogue(revision:0,families:[]) }
        let db = try ImportLibrary(dir:dir,create:false)
        var result = DeckCatalogue(revision:0,families:[])
        try db.transaction(readOnly:true) { result = try DeckCatalogue(revision:db.revision(),families:db.families()) }
        return result
    }
    public func history(_ id: String) throws -> [String:[String?]] { try ImportLibrary(dir:dir,create:false).mappings(id) }
    public func impact(_ id: String, revision: Int) throws -> DeckImpact {
        let db = try ImportLibrary(dir:dir,create:false)
        let result = try db.impact(id)
        guard try db.revision() == revision else { throw AnkiError("staleRevision") }
        return result
    }
    public func review(_ document: ImportDocument, mappings: [String:AnkiMapping], sections: Set<String>,
                       profiles: URL, family: String?) throws -> DeckReview {
        var source = document.source
        source.notes = try source.notes.compactMap { original in
            try Task.checkCancellation()
            var n = original
            n.sections.removeAll { !sections.contains($0.id) }
            return mappings[n.notetypeId] == nil || n.sections.isEmpty ? nil : n
        }
        let preview = try AnkiText.map(source,mappings:mappings.mapValues { Optional($0) })
        let detector = try AnkiLanguages(JSONDecoder().decode([String:String].self,from:Data(contentsOf:profiles)))
        var names = [String:[String?]](), w = [String](), m = [String]()
        for (type,notes) in Dictionary(grouping:source.notes,by:\.notetypeId) {
            guard let map = mappings[type], let fields = document.fields[type] else { continue }
            let indices: [Int?] = [map.word,map.meaning,map.example,map.exampleTranslation,map.note]
            names[type] = indices.map { index in
                guard let index, fields.indices.contains(index) else { return nil }
                let label = fields[index]
                return fields.filter { $0 == label }.count == 1 ? label : nil
            }
            w.append(try detector.fieldHint(source,type,notes,map.word))
            m.append(try detector.fieldHint(source,type,notes,map.meaning))
        }
        let guesses = try detector.pair(preview.cards,learnedHint:w.joined(separator:" "),translationHint:m.joined(separator:" "))
        var diff = ImportComparison()
        if let family {
            let db = try ImportLibrary(dir:dir,create:false)
            try db.transaction(readOnly:true) { diff = try db.comparison(family,preview,names) }
        } else { diff.added = try Set(preview.cards.map(ImportLibrary.identity)).count }
        let samples = Dictionary(grouping:preview.cards,by:\.notetypeId).mapValues { rows in
            rows.prefix(3).map { card in
                let fields: [String?] = [card.word,card.meaning,card.example,card.exampleTranslation,card.note]
                return fields.compactMap { $0 }.filter { !$0.isEmpty }.map { String($0.prefix(120)) }.joined(separator:" — ")
            }
        }
        return DeckReview(preview:preview,names:names,learned:(guesses.learned.tag,guesses.learned.confidence),
                          translation:(guesses.translation.tag,guesses.translation.confidence),comparison:diff,samples:samples,counts:Dictionary(grouping:preview.cards,by:\.notetypeId).mapValues(\.count))
    }
    public func published(_ job: String) throws -> Bool {
        guard exists else { return false }
        let db = try ImportLibrary(dir:dir,create:false)
        guard try !db.rows("SELECT 1 FROM sqlite_master WHERE name='publications'").isEmpty else { return false }
        return try !db.rows("SELECT 1 FROM publications WHERE job=?",[job]).isEmpty
    }
    public func save(_ review: DeckReview, name: String, learned: String, translation: String, family: String,
                     revision: Int, job: String, impact: DeckImpact?) throws -> DeckPublication {
        guard !name.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty else { throw AnkiError("invalidMapping") }
        let db = try ImportLibrary(dir:dir)
        return try db.publish(name:name,learned:learned,translation:translation,preview:review.preview,family:family,
                      expected:revision,receipt:job,mapping:review.names,impact:impact)
    }
    public func rename(_ id: String, name: String, revision: Int) throws {
        guard !name.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty else { throw AnkiError("invalidMapping") }
        try ImportLibrary(dir:dir,create:false).rename(id,name:name,expected:revision)
    }
    public func correct(_ id: String, learned: String, translation: String, revision: Int, impact: DeckImpact) throws {
        try ImportLibrary(dir:dir,create:false).correct(id,learned:learned,translation:translation,expected:revision,impact:impact)
    }
    public func delete(_ id: String, revision: Int, impact: DeckImpact) throws {
        try ImportLibrary(dir:dir,create:false).delete(id,expected:revision,impact:impact)
    }
}
