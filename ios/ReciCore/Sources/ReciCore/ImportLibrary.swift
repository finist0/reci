import Foundation
import CAnki

final class ImportLibrary {
    private let dir: URL
    private let db: OpaquePointer
    init(dir: URL, create: Bool = true) throws {
        self.dir = dir
        var handle: OpaquePointer?
        let flags = SQLITE_OPEN_READWRITE | (create ? SQLITE_OPEN_CREATE : 0)
        guard sqlite3_open_v2(dir.appendingPathComponent("import-library.db").path, &handle, flags, nil) == SQLITE_OK, let handle else {
            sqlite3_close(handle)
            throw AnkiError("libraryOpen")
        }
        db = handle
        sqlite3_busy_timeout(db, 5000)
        try rows("PRAGMA foreign_keys=ON")
        // A widget reading a current schema should not take the app's write lock.
        if try rows("PRAGMA user_version").first?.first == "1" { return }
        try transaction {
            let version = try rows("PRAGMA user_version").first?.first
            if version == "1" { return }
            guard version == "0" else { throw AnkiError("unsupportedLibrary") }
            for sql in [
                "CREATE TABLE library(revision INTEGER NOT NULL)",
                "INSERT INTO library VALUES(0)",
                "CREATE TABLE families(id TEXT PRIMARY KEY, name TEXT NOT NULL, learned TEXT NOT NULL, translation TEXT NOT NULL)",
                "CREATE INDEX family_pair ON families(learned,translation)",
                "CREATE TABLE sections(id TEXT PRIMARY KEY, family TEXT NOT NULL REFERENCES families ON DELETE " +
                "CASCADE, source TEXT NOT NULL, name TEXT NOT NULL, UNIQUE(family,source))",
                "CREATE TABLE cards(id TEXT PRIMARY KEY, family TEXT NOT NULL REFERENCES families ON DELETE " +
                "CASCADE, source TEXT NOT NULL, word TEXT NOT NULL, meaning TEXT NOT NULL, example TEXT NOT " +
                "NULL, gloss TEXT NOT NULL, note TEXT NOT NULL, UNIQUE(family,source))",
                "CREATE TABLE memberships(card TEXT NOT NULL REFERENCES cards ON DELETE CASCADE, section TEXT " +
                "NOT NULL REFERENCES sections ON DELETE CASCADE, PRIMARY KEY(card,section))",
                "CREATE INDEX section_cards ON memberships(section,card)",
                "CREATE TABLE progress(card TEXT PRIMARY KEY REFERENCES cards ON DELETE CASCADE, value TEXT NOT NULL)",
                "CREATE TABLE selections(learned TEXT NOT NULL, translation TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(learned,translation))",
                "PRAGMA user_version=1"
            ] { try rows(sql) }
        }
    }
    deinit { sqlite3_close(db) }

    @discardableResult func rows(_ sql: String, _ args: [String] = []) throws -> [[String]] {
        var result = [[String]]()
        try visit(sql,args) { result.append($0) }
        return result
    }
    func visit(_ sql: String, _ args: [String] = [], body: ([String]) throws -> Void) throws {
        lock.lock()
        defer { lock.unlock() }
        var s: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &s, nil) == SQLITE_OK else { throw AnkiError("libraryQuery") }
        defer { sqlite3_finalize(s) }
        for (i, arg) in args.enumerated() {
            guard sqlite3_bind_text(s, Int32(i + 1), arg, Int32(arg.utf8.count), unsafeBitCast(-1, to: sqlite3_destructor_type.self)) == SQLITE_OK else {
                throw AnkiError("libraryBind")
            }
        }
        while true {
            switch sqlite3_step(s) {
            case SQLITE_DONE: return
            case SQLITE_ROW:
                try body((0..<sqlite3_column_count(s)).map { i in
                    String(decoding: UnsafeBufferPointer(start: sqlite3_column_text(s, i), count: Int(sqlite3_column_bytes(s, i))), as: UTF8.self)
                })
            case SQLITE_FULL: throw AnkiError("quota")
            default: throw AnkiError("libraryQuery")
            }
        }
    }

    private let lock = NSRecursiveLock()
    private var depth = 0
    func transaction(readOnly: Bool = false, _ block: () throws -> Void) throws {
        lock.lock()
        defer { lock.unlock() }
        let nested = depth > 0, savepoint = "nested" + String(depth)
        try rows(nested ? "SAVEPOINT "+savepoint : readOnly ? "BEGIN" : "BEGIN IMMEDIATE")
        depth += 1
        defer { depth -= 1 }
        do {
            try block()
            try rows(nested ? "RELEASE "+savepoint : "COMMIT")
        } catch {
            if nested {
                _ = try? rows("ROLLBACK TO "+savepoint)
                _ = try? rows("RELEASE "+savepoint)
            } else { _ = try? rows("ROLLBACK") }
            throw error
        }
    }
    func revision() throws -> Int { Int(try rows("SELECT revision FROM library")[0][0]) ?? 0 }
    private func change(_ expected: Int?, receipt: String? = nil, _ block: () throws -> Void) throws {
        try transaction {
            if let expected, try revision() != expected { throw AnkiError("staleRevision") }
            let before = sqlite3_total_changes(db)
            try block()
            if expected != nil && sqlite3_total_changes(db) != before { try rows("UPDATE library SET revision=revision+1") }
            if let receipt {
                try rows("CREATE TABLE IF NOT EXISTS publications(job TEXT PRIMARY KEY)")
                if let entries = try? FileManager.default.contentsOfDirectory(atPath:dir.appendingPathComponent("intake").path) {
                    let live = Set(entries)
                    for row in try rows("SELECT job FROM publications") where !live.contains(row[0]) {
                        try rows("DELETE FROM publications WHERE job=?",[row[0]])
                    }
                }
                try rows("INSERT INTO publications VALUES(?)",[receipt])
            }
        }
    }
    // A named HTML reference can decode to two Unicode scalars.
    static let maxCleanFieldBytes = 2 * 65536
    static func languageIdentity(_ tag: String) -> String {
        let primary = String(tag.prefix { $0 != "-" })
        let aliases = ["iw":"he","ji":"yi","in":"id","mo":"ro"]
        return (aliases[primary] ?? primary) + String(tag.dropFirst(primary.count))
    }
    static func canonicalTag(_ tag: String) throws -> String {
        guard tag.utf8.count <= 255,
              tag.range(of: #"\A(?:(?:[A-Za-z]{2,3}|[A-Za-z]{5,8})(?:-[A-Za-z]{4})?(?:-(?:[A-Za-z]{2}|[0-9]{3}))?(?:-(?:[A-Za-z0-9]{5,8}|[0-9][A-Za-z0-9]{3}))*(?:-[0-9A-WY-Za-wy-z](?:-[A-Za-z0-9]{2,8})+)*(?:-[Xx](?:-[A-Za-z0-9]{1,8})+)?|[Xx](?:-[A-Za-z0-9]{1,8})+)\z"#, options: .regularExpression) != nil else { throw AnkiError("invalidLanguage") }
        var inExtension = false
        return tag.lowercased().split(separator: "-").enumerated().map { i, part in
            if part.count == 1 { inExtension = true }
            if i == 0 || inExtension { return String(part) }
            if part.count == 4 && part.allSatisfy({ $0.isLetter }) { return part.prefix(1).uppercased() + String(part.dropFirst()) }
            return part.count == 2 ? part.uppercased() : String(part)
        }.joined(separator: "-")
    }
    @discardableResult func commit(name: String, learned: String, translation: String, preview: AnkiPreview,
                                   family: String = UUID().uuidString, expected: Int) throws -> String {
        _ = try publish(name:name,learned:learned,translation:translation,preview:preview,family:family,expected:expected)
        return family
    }

    private func residentPair(_ requested: LanguagePair) throws -> LanguagePair {
        func spelling(_ role: String, _ value: String) throws -> String {
            let id = Self.languageIdentity(value)
            let tags = try rows("SELECT DISTINCT " + role + " FROM families")
            return tags.first { Self.languageIdentity($0[0]) == id }?.first ?? id
        }
        return try LanguagePair(learned:spelling("learned",requested.learned),translation:spelling("translation",requested.translation))
    }
    func publish(name: String, learned: String, translation: String, preview: AnkiPreview,
                 family: String, expected: Int, receipt: String? = nil,
                 mapping: [String:[String?]]? = nil, impact: DeckImpact? = nil, compared: ImportComparison? = nil, sameLanguages: Bool = false, origin: String? = nil) throws -> DeckPublication {
        var ids: [String] = []
        var pair = try LanguagePair(learned: DeckImporter.inputLanguageTag(learned), translation: DeckImporter.inputLanguageTag(translation))
        guard (1...50000).contains(preview.count) else { throw AnkiError("limit") }
        // The notes stay only if the library change does.
        try ImportNotes(dir:dir).write { notes in try change(expected,receipt:receipt) {
            pair = try residentPair(pair)
            if let mapping {
                let existing = try rows("SELECT learned,translation FROM families WHERE id=?",[family]).first
                if let old = existing {
                    let diff = try compared ?? comparison(family,preview,mapping,sameLanguages:sameLanguages)
                    guard diff.direction == .same else { throw AnkiError("invalidMapping") }
                    if old != [pair.learned,pair.translation] {
                        guard !diff.partial else { throw AnkiError("invalidMapping") }
                        try verifyImpact(family,impact)
                        try move(family,pair)
                    }
                    try rows("UPDATE families SET name=? WHERE id=? AND name!=?",[name,family,name])
                }
                try rows("CREATE TABLE IF NOT EXISTS importMappings(family TEXT PRIMARY KEY REFERENCES families ON DELETE CASCADE, value TEXT NOT NULL, legacy INTEGER NOT NULL)")
                var history = try mappings(family)
                for type in preview.counts.keys { history[type] = mapping[type] }
                let encoder = JSONEncoder()
                encoder.outputFormatting = .sortedKeys
                let json = String(decoding:try encoder.encode(history),as:UTF8.self)
                // The family row must exist before inserting its mapping.
                try rows("INSERT OR IGNORE INTO families VALUES(?,?,?,?)",[family,name,pair.learned,pair.translation])
                try rows("INSERT OR IGNORE INTO importMappings VALUES(?,?,?)",[family,json,existing == nil ? "0" : "1"])
                try rows("UPDATE importMappings SET value=? WHERE family=? AND value!=?",[json,family,json])
            }
            try rows("INSERT OR IGNORE INTO families VALUES(?,?,?,?)", [family,name,pair.learned,pair.translation])
            guard try rows("SELECT learned,translation FROM families WHERE id=?", [family]).first == [pair.learned,pair.translation] else {
                throw AnkiError("pairMismatch")
            }
            if let origin, !origin.isEmpty { try notes.origin(family, origin) }
            // Repeated notes are recognised by digests, so this map stays small.
            var seen = [String:String](), sections = [String:String]()
            try preview.forEachCardWithNote { c, note in
                try Task.checkCancellation()
                let fields = Self.fields(c)
                try Self.checkFields(fields)
                let source = try Self.identity(c), key = Self.digest(source)
                let signature = try Self.digest(String(decoding:JSONEncoder().encode(fields),as:UTF8.self))
                let id = try rows("SELECT id FROM cards WHERE family=? AND source=?", [family,source]).first?.first ?? "I:" + UUID().uuidString
                if let previous = seen[key] {
                    guard previous == signature else { throw AnkiError("conflictingNotes") }
                } else {
                    seen[key] = signature
                    try rows("INSERT OR IGNORE INTO cards VALUES(?,?,?,?,?,?,?,?)", [id,family,source] + fields)
                    try rows("UPDATE cards SET word=?,meaning=?,example=?,gloss=?,note=? WHERE id=? AND (word,meaning,example,gloss,note) != (?,?,?,?,?)", fields + [id] + fields)
                    if let note { try notes.note(family, source, note) }
                }
                for s in c.sections {
                    let section: String
                    if let existing = sections[s.id] { section = existing }
                    else {
                        section = try rows("SELECT id FROM sections WHERE family=? AND source=?", [family,s.id]).first?.first ?? "S:" + UUID().uuidString
                        try rows("INSERT OR IGNORE INTO sections VALUES(?,?,?,?)", [section,family,s.id,s.name])
                        try rows("UPDATE sections SET name=? WHERE id=? AND name!=?", [s.name,section,s.name])
                        sections[s.id] = section
                    }
                    try rows("INSERT OR IGNORE INTO memberships VALUES(?,?)", [id,section])
                }
            }
            try checkTextSize()
            try checkCatalogueSize()
            let included = Set(sections.values)
            ids = try rows("SELECT id FROM sections WHERE family=? ORDER BY rowid",[family]).map { $0[0] }.filter(included.contains)
        } }
        return DeckPublication(family:family,pair:pair,sections:ids)
    }
    private static func checkFields(_ fields: [String]) throws {
        guard fields.allSatisfy({ $0.utf8.count <= maxCleanFieldBytes }) else { throw AnkiError("limit") }
    }
    private func checkTextSize() throws {
        let totals = try rows("SELECT count(*),sum(length(CAST(word||meaning||example||gloss||note AS BLOB))) FROM cards")[0]
        guard let count = Int(totals[0]), count <= 250000, let bytes = Int(totals[1]), bytes <= 256 * 1024 * 1024 else { throw AnkiError("limit") }
    }
    func rename(_ family: String, name: String, expected: Int) throws {
        try change(expected) {
            guard let old = try rows("SELECT name FROM families WHERE id=?", [family]).first?.first else { throw AnkiError("missingFamily") }
            try rows("UPDATE families SET name=? WHERE id=?", [name,family])
            // The only section of a deck, when it has the name of the deck as that of a list has, follows
            // a new name. One of several would take the name of another for good.
            try rows("UPDATE sections SET name=? WHERE family=? AND name=? AND (SELECT count(*) FROM sections WHERE family=?)=1", [name,family,old,family])
            try checkCatalogueSize()
        }
    }
    // How many cards each deck has.
    func sizes() throws -> [String: Int] {
        try rows("SELECT family,count(*) FROM cards GROUP BY family").reduce(into: [:]) { $0[$1[0]] = Int($1[1]) }
    }
    func sectionNames(_ family: String) throws -> [String] {
        try rows("SELECT name FROM sections WHERE family=? ORDER BY rowid", [family]).map { $0[0] }
    }
    // Whether a card has progress or a star to lose.
    func begun(_ card: String) throws -> Bool {
        guard let text = try rows("SELECT value FROM progress WHERE card=?", [card]).first?.first else { return false }
        let p = try JSONDecoder().decode(Progress.self, from: Data(text.utf8))
        return p.fav || Self.begun(p)
    }
    static func begun(_ p: Progress) -> Bool { p.seen > 0 || p.phase != 0 || p.state != Mark.new }
    // The words of a deck in its order.
    func words(_ family: String) throws -> [DeckWord] {
        try rows("SELECT id,word,meaning FROM cards WHERE family=? ORDER BY rowid", [family]).map { DeckWord(id: $0[0], word: $0[1], meaning: $0[2]) }
    }
    // Corrects, adds and removes words of a deck, all or none, and gives how many were added. A
    // corrected card keeps its id, and by it the progress, the star and the sections; a removed one
    // takes all of its own along. Refused with "staleRevision", "emptyWord", "lastWord" or "limit".
    func revise(_ family: String, _ edits: DeckEdits, expected: Int,
                newId: () -> String = { UUID().uuidString.lowercased() }) throws -> Int {
        var added = 0
        // The notes change only if the library does.
        try ImportNotes(dir:dir).write { notes in try change(expected) {
            guard let learned = try rows("SELECT learned FROM families WHERE id=?", [family]).first?.first else { throw AnkiError("staleRevision") }
            let changed = Dictionary(edits.changed.map { ($0.id,$0) }, uniquingKeysWith: { $1 })
            var touched = [(at: Int, card: [String])]()
            for id in edits.removed.union(changed.keys) {
                guard let row = try rows("SELECT rowid,id,source,word,meaning FROM cards WHERE id=? AND family=?", [id,family]).first,
                      let at = Int(row[0]) else { throw AnkiError("staleRevision") }
                touched.append((at: at, card: Array(row.dropFirst())))
            }
            touched.sort { $0.at < $1.at }
            var written = false
            for (_, card) in touched {
                let id = card[0], source = card[1], word = card[2], meaning = card[3]
                if edits.removed.contains(id) {
                    try rows("DELETE FROM cards WHERE id=?", [id])
                    try notes.remove(family,source)
                    written = true
                    continue
                }
                let edit = changed[id]
                let newWord = edit?.word.map(DeckEdits.typedWord) ?? word
                let newMeaning = edit?.meaning.map(DeckEdits.typedMeaning) ?? meaning
                guard !newWord.isEmpty, !newMeaning.isEmpty else { throw AnkiError("emptyWord") }
                // By their bytes: Swift takes a letter and its accent for equal to the letter with it.
                if newWord.utf8.elementsEqual(word.utf8) && newMeaning.utf8.elementsEqual(meaning.utf8) { continue }
                try Self.checkFields([newWord,newMeaning])
                // A card known by its whole text would be another one in a backup, which rebuilds that text.
                let own = source.hasPrefix("t:") ? "g:" + newId() : source
                try rows("UPDATE cards SET source=?,word=?,meaning=? WHERE id=?", [own,newWord,newMeaning,id])
                if own != source { try notes.move(family,source,to:own) }
                written = true
            }
            if !edits.added.isEmpty {
                // The end of the deck is the end of its last section.
                let section = try rows("SELECT id FROM sections WHERE family=? ORDER BY rowid DESC LIMIT 1", [family])[0][0]
                let known = try words(family).map { SchoolList.Row(word: $0.word, meanings: [], origin: .own) }
                for row in SchoolList.merge(known,edits.added,learned).dropFirst(known.count) {
                    let fields = [row.word,row.meanings.joined(separator:"; "),row.example,row.exampleTr,row.note]
                    try Self.checkFields(fields)
                    let id = "I:" + newId()
                    try rows("INSERT INTO cards VALUES(?,?,?,?,?,?,?,?)", [id,family,"g:" + newId()] + fields)
                    try rows("INSERT INTO memberships VALUES(?,?)", [id,section])
                    added += 1
                }
            }
            guard written || added > 0 else { return }
            let size = Int(try rows("SELECT count(*) FROM cards WHERE family=?", [family])[0][0]) ?? 0
            guard size > 0 else { throw AnkiError("lastWord") }
            guard size <= 50000 || added == 0 else { throw AnkiError("limit") }
            try rows("DELETE FROM sections WHERE family=? AND NOT EXISTS (SELECT 1 FROM memberships WHERE section=sections.id)", [family])
            try checkTextSize()
            try checkCatalogueSize()
        } }
        return added
    }
    func correct(_ family: String, learned: String, translation: String, expected: Int, impact: DeckImpact? = nil) throws {
        var pair = try LanguagePair(learned: DeckImporter.inputLanguageTag(learned), translation: DeckImporter.inputLanguageTag(translation))
        try change(expected) {
            guard try !rows("SELECT id FROM families WHERE id=?", [family]).isEmpty else { throw AnkiError("missingFamily") }
            if let impact { try verifyImpact(family,impact) }
            pair = try residentPair(pair)
            try move(family,pair)
            try checkCatalogueSize()
        }
    }

    private func checkCatalogueSize() throws {
        // Reserve space for future schedules and JSON escaping independently
        // of the cleaned-text budget. Old catalogues can still be exported.
        for role in ["learned","translation"] {
            let tags = try rows("SELECT DISTINCT " + role + " FROM families").map { $0[0] }
            guard Set(tags.map(Self.languageIdentity)).count == tags.count else { throw AnkiError("invalidLanguage") }
        }
        let hasMappings = try !rows("SELECT 1 FROM sqlite_master WHERE name='importMappings'").isEmpty
        let mapping = hasMappings ? "coalesce((SELECT value FROM importMappings WHERE family=f.id),'{}')" : "'{}'"
        let query = """
            SELECT (SELECT coalesce(sum(262144 + 6 * length(CAST(id||name||learned||translation||\(mapping) AS BLOB))),0) FROM families f)
                 + (SELECT coalesce(sum(1280 + 6 * length(CAST(source||name AS BLOB))),0) FROM sections)
                 + (SELECT coalesce(sum(448 + CASE WHEN substr(source,1,2)='t:' THEN 0 ELSE 6 * length(CAST(source AS BLOB)) END),0) FROM cards)
                 + (SELECT 8 * count(*) FROM memberships)
            """
        guard let bytes = Int(try rows(query)[0][0]), bytes <= 224 * 1024 * 1024 else { throw AnkiError("limit") }
        for (table,size) in [("families f","length(CAST(name||" + mapping + " AS BLOB))"),
                             ("sections","length(CAST(source||name AS BLOB))"),
                             ("cards","CASE WHEN substr(source,1,2)='t:' THEN 0 ELSE length(CAST(source AS BLOB)) END")] {
            if try !rows("SELECT 1 FROM " + table + " WHERE " + size + " > 262144 LIMIT 1").isEmpty { throw AnkiError("limit") }
        }
    }

    private func move(_ family: String, _ pair: LanguagePair) throws {
        let old = try rows("SELECT learned FROM families WHERE id=?", [family])[0][0]
        if old != pair.learned {
            let url = dir.appendingPathComponent("prefs.json")
            let settings = try FileManager.default.fileExists(atPath: url.path)
                ? JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any] : nil
            func count(_ tag: String) -> Int {
                let deck = Deck(id: "", target: tag, native: "", words: "", grammar: "")
                return settings?[deck.scoped("cardCount")] as? Int ?? 0
            }
            let clock = count(pair.learned)
            let delta = clock - count(old)
            for row in try rows("SELECT card,value FROM progress JOIN cards ON card=id WHERE family=?", [family]) {
                var p = try JSONDecoder().decode(Progress.self, from: Data(row[1].utf8))
                if p.showAt > 0 {
                    p.showAt = min(LibraryBackup.fullClockMax + LibraryBackup.clockOffset(clock),max(0,p.showAt + delta))
                    try rows("UPDATE progress SET value=? WHERE card=?", [String(decoding: try JSONEncoder().encode(p), as: UTF8.self),row[0]])
                }
            }
        }
        try rows("UPDATE families SET learned=?,translation=? WHERE id=?", [pair.learned,pair.translation,family])
    }

    // A Store may still hold a snapshot taken before another process corrected a family.
    func cursorScope(_ card: String, field: String) throws -> String? {
        guard let tag = try rows("SELECT learned FROM cards JOIN families ON families.id=cards.family WHERE cards.id=?", [card]).first?.first else { return nil }
        return Deck(id:"",target:tag,native:"",words:"",grammar:"").scoped(field)
    }
    func delete(_ family: String, expected: Int, impact: DeckImpact? = nil) throws {
        try change(expected) {
            if let impact { try verifyImpact(family,impact) }
            try rows("DELETE FROM families WHERE id=?", [family])
        }
        // The deck is gone already; notes left behind are never read, and a restore clears them.
        try? ImportNotes(dir:dir).forget(family)
    }
    func report(_ card: String) throws -> ImportedReport? {
        guard let row = try rows("SELECT c.source,f.name,f.id FROM cards c JOIN families f ON f.id=c.family WHERE c.id=?", [card]).first else { return nil }
        let notes = try ImportNotes(dir:dir), note = try notes.note(row[2], row[0])
        return ImportedReport(key: row[0], deck: row[1], origin: try notes.origin(row[2]), type: note?.type, fields: note?.fields ?? [], raw: note?.raw)
    }
    func clearProgress(_ learned: String) throws {
        try change(nil) {
            try rows("DELETE FROM progress WHERE card IN (SELECT c.id FROM cards c " +
                     "JOIN families f ON f.id=c.family WHERE f.learned=?)", [learned])
        }
    }
    func update(_ card: String, before: Progress, after: Progress) throws -> Progress? {
        var result: Progress?
        try change(nil) {
            guard let row = try rows("SELECT p.value FROM cards c LEFT JOIN progress p ON p.card=c.id WHERE c.id=?", [card]).first else { return }
            let saved = row[0].isEmpty ? Progress() : try JSONDecoder().decode(Progress.self, from: Data(row[0].utf8))
            var beforeWithStar = before
            beforeWithStar.fav = after.fav
            var merged = beforeWithStar == after ? saved : after
            merged.fav = before.fav == after.fav ? saved.fav : after.fav
            let text = String(decoding: try JSONEncoder().encode(merged), as: UTF8.self)
            try rows("INSERT OR REPLACE INTO progress VALUES(?,?)", [card,text])
            result = merged
        }
        return result
    }
    func initializeSelection(_ learned: String, _ translation: String, _ initial: [String]) throws -> [String] {
        let text = String(decoding: try JSONEncoder().encode(initial), as: UTF8.self)
        try change(nil) { try rows("INSERT OR IGNORE INTO selections VALUES(?,?,?)", [learned,translation,text]) }
        return try selection(learned,translation) ?? initial
    }
    func select(_ learned: String, _ translation: String, _ categories: [String]) throws {
        let text = String(decoding: try JSONEncoder().encode(categories), as: UTF8.self)
        try change(nil) { try rows("INSERT OR REPLACE INTO selections VALUES(?,?,?)", [learned,translation,text]) }
    }
    func selection(_ learned: String, _ translation: String) throws -> [String]? {
        guard let text = try rows("SELECT value FROM selections WHERE learned=? AND translation=?", [learned,translation]).first?.first else { return nil }
        return try JSONDecoder().decode([String].self, from: Data(text.utf8))
    }
    // The progress of the cards of a pair, which the lock screen widget changes too.
    func progress(_ learned: String, _ translation: String) throws -> [String: Progress] {
        var out = [String: Progress]()
        try visit("SELECT p.card,p.value FROM progress p JOIN cards c ON c.id=p.card JOIN families f ON f.id=c.family " +
                  "WHERE f.learned=? AND f.translation=?", [learned,translation]) { r in
            out[r[0]] = try JSONDecoder().decode(Progress.self, from: Data(r[1].utf8))
        }
        return out
    }
    // The days the progress of every card of a language learned tells, whatever its translation. One
    // row at a time and no card texts, for a widget. A row that cannot be read tells none.
    func studyDays(_ learned: String, _ day: (Int) -> Int) throws -> Set<Int> {
        var out = Set<Int>()
        let decoder = JSONDecoder()
        try visit("SELECT p.value FROM progress p JOIN cards c ON c.id=p.card JOIN families f ON f.id=c.family " +
                  "WHERE f.learned=?", [learned]) { r in
            guard let p = try? decoder.decode(Progress.self, from: Data(r[0].utf8)) else { return }
            out.formUnion(StudyDays.told([(progress: p, article: false)], day))
        }
        return out
    }
    // Whether the progress of a card, of any language, is such. A row that cannot be read is.
    func studied(_ begun: (Progress) -> Bool) throws -> Bool {
        var found = false
        let decoder = JSONDecoder()
        try visit("SELECT value FROM progress") { r in
            if !found { found = (try? decoder.decode(Progress.self, from: Data(r[0].utf8))).map(begun) ?? true }
        }
        return found
    }
    func pairs() throws -> [LanguagePair] {
        try rows("SELECT DISTINCT learned,translation FROM families ORDER BY learned,translation").map { LanguagePair(learned: $0[0], translation: $0[1]) }
    }
    func sections(_ learned: String, _ translation: String) throws -> [LibrarySection] {
        try rows("SELECT s.id,f.name,s.name,f.id FROM sections s JOIN families f ON f.id=s.family " +
                 "WHERE learned=? AND translation=? ORDER BY f.rowid,s.rowid", [learned,translation])
            .map { LibrarySection(id: $0[0],familyName: $0[1],name: $0[2],family:$0[3]) }
    }
    func cards(_ learned: String) throws -> [LibraryCard] {
        try cards(where: "learned=?", learned)
    }
    // The cards of these ids, for a widget that cannot hold the whole library.
    func cards(ids: [String]) throws -> [LibraryCard] {
        try cards(where: "c.id IN (SELECT value FROM json_each(?))", String(decoding: try JSONEncoder().encode(ids), as: UTF8.self))
    }
    private func cards(where filter: String, _ arg: String) throws -> [LibraryCard] {
        try rows("SELECT " +
                "c.id,translation,word,meaning,example,gloss,note,coalesce(value,''),coalesce(group_concat(m.section),'' " +
                "),c.family FROM cards c JOIN families f ON f.id=c.family LEFT JOIN progress p ON p.card=c.id LEFT JOIN " +
                "memberships m ON m.card=c.id WHERE " + filter + " GROUP BY c.id ORDER BY f.rowid,c.rowid", [arg]).map { r in
            let progress = r[7].isEmpty ? nil : try JSONDecoder().decode(Progress.self, from: Data(r[7].utf8))
            return LibraryCard(id:r[0],translation:r[1],word:r[2],meaning:r[3],example:r[4],gloss:r[5],note:r[6],
                               progress:progress,sections:r[8].split(separator:",").map(String.init),family:r[9])
        }
    }
}
