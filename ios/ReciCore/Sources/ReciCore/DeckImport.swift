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
    static func fields(_ c: AnkiCard) -> [String] {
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
            if Self.begun(p) { studied += 1 }
        }
        return DeckImpact(cards:values.count,stars:stars,studied:studied)
    }
    func verifyImpact(_ id: String, _ shown: DeckImpact?) throws {
        guard let shown, try impact(id) == shown else { throw AnkiError("staleRevision") }
    }
    func comparison(_ family: String, _ preview: AnkiPreview, _ mapping: [String:[String?]], sameLanguages: Bool = false) throws -> ImportComparison {
        var check = try Comparison(self,family)
        try preview.forEachCard { card in
            try Task.checkCancellation()
            try check.add(card,mapping[card.notetypeId])
        }
        return check.finish(sameLanguages:sameLanguages)
    }

    static func digest(_ text: String) -> String {
        var hash = SHA256()
        hash.update(Data(text.utf8))
        return hash.finish()
    }

    // Compares converted cards one at a time with the family they update. It
    // keeps digests of the identities, not the cards.
    struct Comparison {
        let db: ImportLibrary
        private let family: String, size: Int, history: [String:[String?]], legacy: Bool
        private var result = ImportComparison(), ambiguous = [String:Bool]()
        // Per note type: the cards that keep a side in its place, those with both sides changed and,
        // for a word field of another name or a number, how many more cards keep their word than change it.
        private var kept = [String:Int](), lost = [String:Int](), words = [String:Int]()
        private var otherWord = Set<String>()
        // The types whose word and meaning fields kept their names, and those with a stored card.
        private var keptNames = Set<String>(), met = Set<String>()
        // Per identity: whether the card is unchanged so far, false for a new one.
        private var seen = [String:Bool](), matched = Set<String>()
        // Per matched identity: the stored sections no incoming card has named yet.
        private var uncovered = [String:Set<String>]()

        init(_ db: ImportLibrary, _ family: String) throws {
            self.db = db
            self.family = family
            let count = try db.rows("SELECT count(*) FROM cards WHERE family=?",[family])[0][0]
            guard let size = Int(count) else { throw AnkiError("libraryQuery") }
            self.size = size
            history = try db.mappings(family)
            // Phase B families did not record note types. A partial update cannot
            // vouch for the direction of a type it never saw.
            legacy = try history.isEmpty || db.rows("SELECT legacy FROM importMappings WHERE family=?",[family]).first?.first == "1"
        }

        // mapping holds the field names of the card's note type.
        mutating func add(_ c: AnkiCard, _ mapping: [String?]?) throws {
            let weak: Bool
            if let known = ambiguous[c.notetypeId] { weak = known }
            else {
                let a = history[c.notetypeId]?.prefix(2).map { $0 }, b = mapping?.prefix(2).map { $0 }
                if let a, a.count == 2, a[0] != a[1], b == Array(a.reversed()) { result.direction = .reversed }
                if let a, let b, !legacy, a.count == 2, a == b, a[0] != a[1], a.allSatisfy({ $0?.isEmpty == false }) { keptNames.insert(c.notetypeId) }
                let numbered = b?.map { label in
                    guard let label else { return true }
                    return label.isEmpty || Int(label) != nil
                } ?? [true]
                if a == nil || a?.first != b?.first || numbered.first == true { otherWord.insert(c.notetypeId) }
                let weakLabels = numbered.contains(true)
                weak = a != b || a?.first == a?.last || weakLabels
                ambiguous[c.notetypeId] = weak
            }
            let source = try ImportLibrary.identity(c), key = ImportLibrary.digest(source), fields = ImportLibrary.fields(c)
            // A small update may touch only one card in a large installed family.
            guard let row = try db.rows("SELECT id,word,meaning,example,gloss,note FROM cards WHERE family=? AND source=?",[family,source]).first else {
                seen[key] = false
                return
            }
            met.insert(c.notetypeId)
            let before = Array(row.dropFirst())
            let edges = Set(try db.rows("SELECT s.source,s.name FROM memberships m JOIN sections s ON s.id=m.section WHERE m.card=?",[row[0]]))
            if matched.insert(key).inserted { uncovered[key] = Set(edges.map { $0[0] }) }
            uncovered[key]?.subtract(c.sections.map(\.id))
            // An earlier version stored some texts otherwise: without their formatting, a table
            // without its dots or a plural with the quote of its deck. One equal side is enough to see
            // that the sides were not exchanged.
            // An author may write a card anew: the cards that keep a side outvote those.
            let old = [AnkiText.umlautPlural(AnkiMarkup.plain(before[0])),AnkiMarkup.plain(before[1])], new = [c.word,AnkiMarkup.plain(c.meaning)]
            if old[0] != old[1] && old == [AnkiText.umlautPlural(new[1]),new[0]] { result.direction = .reversed }
            else if weak {
                if old[0] != new[0] && old[1] != new[1] { lost[c.notetypeId,default:0] += 1 }
                else if old[0] != old[1] { kept[c.notetypeId,default:0] += 1 }
                // Under another name, or a mere number, the word may be that of another language:
                // the cards tell.
                if old[0] != old[1] && otherWord.contains(c.notetypeId) { words[c.notetypeId,default:0] += old[0] == new[0] ? 1 : -1 }
            }
            seen[key] = (seen[key] ?? true) && before == fields && c.sections.allSatisfy { edges.contains([$0.id,$0.name]) }
        }

        // sameLanguages: both columns of the file read as the languages of the family. New cards alone
        // show nothing of the direction, their languages do. They are read off the whole file, so
        // they speak for its only note type, and under the names it had.
        func finish(sameLanguages: Bool = false) -> ImportComparison {
            var result = self.result
            let vouched = sameLanguages && ambiguous.count == 1 ? keptNames.subtracting(met) : []
            let unproved = ambiguous.contains { type, doubted in doubted && kept[type] == nil && !vouched.contains(type) && (legacy || history[type] != nil) }
            let outvoted = lost.contains { type, count in count > kept[type,default:0] } || words.values.contains { $0 < 0 }
            if size > 0 && result.direction == .same && (unproved || outvoted) { result.direction = .uncertain }
            result.added = seen.count - matched.count
            result.unchanged = seen.values.filter { $0 }.count
            result.changed = seen.count - result.added - result.unchanged
            result.retained = size - matched.count
            result.partial = uncovered.values.contains { !$0.isEmpty } || result.retained > 0
            if result.direction != .same { result.added = seen.count; result.changed = 0; result.retained = 0; result.unchanged = 0 }
            return result
        }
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
    // The family and the library revision the comparison was made for; nil
    // when the library changed during the review.
    fileprivate let family: String?, revision: Int?
    // Both columns read as the languages of that family.
    fileprivate let sameLanguages: Bool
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
    public func history(_ id: String) throws -> [String:[String?]] { try ImportLibrary(dir:dir,create:false).mappings(id) }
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
                       profiles: URL, family: String?, course: [String] = [], progress: (Int,Int) -> Void = { _,_ in }) throws -> DeckReview {
        let source = document.source
        let detector = try AnkiLanguages(JSONDecoder().decode([String:String].self,from:Data(contentsOf:profiles)))
        var names = [String:[String?]](), sample = AnkiLanguages.Sample(), hints = AnkiLanguages.Hints(source,mappings)
        var check = try family.map { try ImportLibrary.Comparison(ImportLibrary(dir:dir,create:false),$0) }
        var identities = Set<String>()
        let start = try check?.db.revision()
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
            guard let card else { return }
            sample.add(card)
            if check == nil { try identities.insert(ImportLibrary.digest(ImportLibrary.identity(card))) }
            else { try check?.add(card,names[card.notetypeId]) }
        },progress:progress)
        let guesses = try detector.pair(sample,learnedHint:hints.learned,translationHint:hints.translation,course:course)
        var diff = ImportComparison(), revision: Int?, sameLanguages = false
        if let check {
            // Between close languages the columns are read as those of the family here, not of the course.
            if let own = try check.db.families().first(where:{ $0.id == family }) {
                let read = try detector.pair(sample,learnedHint:hints.learned,translationHint:hints.translation,course:[own.learned,own.translation])
                sameLanguages = Self.sameLanguages((read.learned.tag,read.translation.tag),own)
            }
            diff = check.finish(sameLanguages:sameLanguages)
            let end = try check.db.revision()
            revision = start == end ? end : nil
        } else { diff.added = identities.count }
        let samples = preview.first.mapValues { rows in
            rows.map { card in
                let fields: [String?] = [card.word,Word.senseLine(card.meaning),card.example.map(Word.plainExample),card.exampleTranslation,card.note.map(AnkiMarkup.plain)]
                return fields.compactMap { $0 }.filter { !$0.isEmpty }.map { String($0.prefix(120)) }.joined(separator:" — ")
            }
        }
        return DeckReview(preview:preview,names:names,learned:(guesses.learned.tag,guesses.learned.confidence),
                          translation:(guesses.translation.tag,guesses.translation.confidence),comparison:diff,family:family,revision:revision,sameLanguages:sameLanguages,
                          samples:samples,counts:preview.counts)
    }
    // What the languages of the two columns read as. A column not recognised vouches for nothing, nor do
    // two columns of one language: exchanged, they read the same.
    private static func sameLanguages(_ read: (learned: String?, translation: String?), _ family: ImportedFamily) -> Bool {
        func primary(_ tag: String) -> Substring { ImportLibrary.languageIdentity(tag).prefix { $0 != "-" } }
        return primary(family.learned) != primary(family.translation) &&
            [(read.learned,family.learned),(read.translation,family.translation)].allSatisfy { tag, own in tag.map(primary) == primary(own) }
    }
    public func published(_ job: String) throws -> Bool {
        guard exists else { return false }
        let db = try ImportLibrary(dir:dir,create:false)
        guard try !db.rows("SELECT 1 FROM sqlite_master WHERE name='publications'").isEmpty else { return false }
        return try !db.rows("SELECT 1 FROM publications WHERE job=?",[job]).isEmpty
    }
    public func save(_ review: DeckReview, name: String, learned: String, translation: String, family: String,
                     revision: Int, job: String, impact: DeckImpact?, origin: String? = nil) throws -> DeckPublication {
        guard !name.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty else { throw AnkiError("invalidMapping") }
        let db = try ImportLibrary(dir:dir)
        // The review's comparison still holds if the library has not changed since.
        let compared = review.family == family && review.revision == revision ? review.comparison : nil
        return try db.publish(name:name,learned:learned,translation:translation,preview:review.preview,family:family,
                      expected:revision,receipt:job,mapping:review.names,impact:impact,compared:compared,
                      sameLanguages:review.family == family && review.sameLanguages,origin:origin)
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
    // What a report of an imported card starts with; nil for a card the library no longer has.
    public func report(_ card: String) throws -> ImportedReport? {
        guard exists else { return nil }
        return try ImportLibrary(dir:dir,create:false).report(card)
    }
}
