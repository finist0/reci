import Foundation
import CAnki

enum AnkiReader {
    static let limit = 128 * 1024 * 1024

    static func read(_ input: Data, name: String, scratch: URL, separator: UInt8? = nil, header: Bool = false, html: Bool? = nil, limits: AnkiLimits = AnkiLimits(),
                     facts: AnkiFacts = AnkiFacts()) throws -> AnkiSource {
        guard input.count <= min(limits.input, 64 * 1024 * 1024) else { throw AnkiError("limit") }
        let name = name.lowercased()
        if name.hasSuffix(".colpkg") || name == "collection.apkg" { throw AnkiError("collectionBackup") }
        if [".csv", ".tsv", ".txt"].contains(where: { name.hasSuffix($0) }) { return try AnkiText.read(input, separator: separator, header: header, html: html, limits: limits, facts: facts) }
        guard name.hasSuffix(".apkg") else { throw AnkiError("unsupportedFormat") }
        facts.format = "apkg"
        // ZIP directory entries use offsets from the beginning of the archive.
        let bytes = input.startIndex == 0 ? input : input.subdata(in: input.startIndex..<input.endIndex)
        let archive = try AnkiArchive(bytes)
        let version: Int
        if archive.entries["meta"] != nil { version = try integer(archive.extract("meta", limit: 4096), field: 1) }
        else { version = archive.entries["collection.anki21"] == nil ? 1 : 2 }
        facts.format = "apkg \(version)"
        guard (1...3).contains(version) else { throw AnkiError("unsupportedVersion") }
        let nameInArchive = ["", "collection.anki2", "collection.anki21", "collection.anki21b"][version]
        let copy = Scratch(scratch.appendingPathComponent(UUID().uuidString + ".sqlite"))
        if version == 3 {
            // The Zstandard decoder needs the whole collection in memory.
            let data = try AnkiZstd.decode(archive.extract(nameInArchive, limit: min(limit, limits.collection)), limit: min(limit, limits.collection))
            guard data.starts(with: Data("SQLite format 3\u{0}".utf8)) else { throw AnkiError("invalidCollection") }
            do { try data.write(to: copy.url, options: .withoutOverwriting) }
            catch { throw AnkiError(diskFull(error) ? "quota" : "readFailed") }
        } else {
            // SQLite itself rejects a copy that is no database.
            try archive.extract(nameInArchive, limit: min(limit, limits.collection), to: copy.url)
        }
        do {
            let db = try open(copy.url)
            defer { sqlite3_close(db) }
            let source = try discover(db, copy: copy, modern: version == 3, limits: limits, facts: facts)
            try checkNames(source)
            return source
        }
        catch is CancellationError { throw CancellationError() }
        catch let error as AnkiError { throw error }
        catch { throw AnkiError("invalidCollection") }
    }

    // The copy of the collection every pass over the notes opens; it goes
    // with the last source that reads it.
    final class Scratch {
        let url: URL
        init(_ url: URL) { self.url = url }
        deinit { try? FileManager.default.removeItem(at: url) }
    }

    private static func open(_ url: URL) throws -> OpaquePointer? {
        var db: OpaquePointer?
        guard sqlite3_open_v2(url.absoluteString + "?immutable=1", &db, SQLITE_OPEN_READONLY | SQLITE_OPEN_URI, nil) == SQLITE_OK else {
            sqlite3_close(db)
            throw AnkiError("invalidCollection")
        }
        // Scanning Anki's WITHOUT ROWID tables requires resolving the name collation,
        // even though every lookup we perform is by numeric id.
        sqlite3_create_collation(db, "unicase", SQLITE_UTF8, nil, { _, l, a, r, b in
            let n = min(l, r)
            if n > 0, let a, let b {
                let cmp = memcmp(a, b, Int(n))
                if cmp != 0 { return cmp }
            }
            return l == r ? 0 : (l < r ? -1 : 1)
        })
        guard sqlite3_exec(db, "PRAGMA trusted_schema=OFF", nil, nil, nil) == SQLITE_OK else {
            sqlite3_close(db)
            throw AnkiError("invalidCollection")
        }
        return db
    }

    static func integer(_ data: Data, field: Int, visit: ((String) -> Void)? = nil) throws -> Int {
        var pos = data.startIndex
        func number() throws -> Int {
            var value = 0
            for shift in stride(from: 0, through: 63, by: 7) {
                guard pos < data.endIndex else { throw AnkiError("invalidCollection") }
                let byte = Int(data[pos])
                pos += 1
                if shift == 63 && byte > 1 { throw AnkiError("invalidCollection") }
                value |= (byte & 127) << shift
                if byte < 128 { return value }
            }
            throw AnkiError("invalidCollection")
        }
        while pos < data.endIndex {
            let key = try number()
            guard (0...0xffffffff).contains(key) else { throw AnkiError("invalidCollection") }
            switch key & 7 {
            case 0:
                let v = try number()
                if key >> 3 == field { return v }
            case 1: pos += 8
            case 5: pos += 4
            case 2:
                let n = try number()
                guard n >= 0, n <= data.endIndex - pos else { throw AnkiError("invalidCollection") }
                if let visit, (1...2).contains(key >> 3) { visit(String(decoding: data[pos..<pos + n], as: UTF8.self)) }
                pos += n
            default: throw AnkiError("invalidCollection")
            }
        }
        guard pos == data.endIndex else { throw AnkiError("invalidCollection") }
        return 0
    }

    private struct Model {
        var name: String
        var cloze: Bool
        var fields: [Int: String] = [:]
    }

    private static func rows(_ db: OpaquePointer?, _ sql: String, _ max: Int, _ visit: (OpaquePointer) throws -> Void) throws {
        var statement: OpaquePointer?
        defer { sqlite3_finalize(statement) }
        guard sqlite3_prepare_v2(db, sql, -1, &statement, nil) == SQLITE_OK, let statement else { throw AnkiError("invalidCollection") }
        var count = 0
        while true {
            try Task.checkCancellation()
            let result = sqlite3_step(statement)
            if result == SQLITE_DONE { return }
            guard result == SQLITE_ROW else { throw AnkiError("invalidCollection") }
            count += 1
            guard count <= max else { throw AnkiError("limit") }
            try visit(statement)
        }
    }

    private static func text(_ s: OpaquePointer, _ i: Int32) throws -> String {
        guard let p = sqlite3_column_text(s, i) else { throw AnkiError("invalidCollection") }
        return String(decoding: UnsafeBufferPointer(start: p, count: Int(sqlite3_column_bytes(s, i))), as: UTF8.self)
    }

    private static func discover(_ db: OpaquePointer?, copy: Scratch, modern: Bool, limits: AnkiLimits, facts: AnkiFacts) throws -> AnkiSource {
        func rows(_ sql: String, _ max: Int, _ visit: (OpaquePointer) throws -> Void) throws { try Self.rows(db, sql, max, visit) }
        var required = Set(["col", "cards", "notes"] + (modern ? ["fields", "notetypes", "decks", "templates"] : []))
        try rows("SELECT name,sql FROM sqlite_master WHERE type='table'", 512) { s in
            let ddl = try text(s, 1).uppercased()
            if ddl.hasPrefix("CREATE TABLE ") && ddl.range(of: #"\b(?:GENERATED|AS\s*\()"#, options: .regularExpression) == nil {
                required.remove(try text(s, 0))
            }
        }
        guard required.isEmpty else { throw AnkiError("invalidCollection") }
        var versionCount = 0
        try rows("SELECT CAST(ver AS INTEGER) FROM col LIMIT 2", 2) { s in
            versionCount += 1
            facts.schema = sqlite3_column_int64(s, 0)
            guard facts.schema == (modern ? 18 : 11) else { throw AnkiError("unsupportedVersion") }
        }
        guard versionCount == 1 else { throw AnkiError("unsupportedVersion") }
        var models = [Int64: Model](), decks = [Int64: String]()
        var hints = [String: [String: String]]()
        let tts = try NSRegularExpression(pattern: #"(?i)\{\{tts\s+([a-z]{2,8})[^:{}]*:([^{}]+)\}\}"#)
        var readingFields = [String: Set<String>]()
        let filter = try NSRegularExpression(pattern: #"(?i)\{\{(?:furigana|kana|kanji):([^:{}]+)\}\}"#)
        func template(_ model: String, _ format: String) {
            let text = format as NSString
            for m in filter.matches(in: format, range: NSRange(location: 0, length: text.length)) {
                readingFields[model, default: []].insert(text.substring(with: m.range(at: 1)).trimmingCharacters(in: .whitespaces))
            }
            for match in tts.matches(in: format, range: NSRange(location: 0, length: text.length)) {
                let name = text.substring(with: match.range(at: 2)).trimmingCharacters(in: .whitespaces)
                hints[model, default: [:]][name] = text.substring(with: match.range(at: 1)).lowercased()
            }
        }
        if modern {
            try rows("SELECT id,name FROM decks NOT INDEXED", 512) { s in
                decks[sqlite3_column_int64(s, 0)] = try text(s, 1).replacingOccurrences(of: "\u{1f}", with: "::")
            }
            try rows("SELECT id,name,config FROM notetypes NOT INDEXED", 512) { s in
                let bytes = sqlite3_column_blob(s, 2).map { Data(bytes: $0, count: Int(sqlite3_column_bytes(s, 2))) } ?? Data()
                models[sqlite3_column_int64(s, 0)] = try Model(name: text(s, 1), cloze: integer(bytes, field: 1) == 1)
            }
            try rows("SELECT ntid,ord,name FROM fields NOT INDEXED", 65536) { s in
                let i = Int(sqlite3_column_int(s, 1))
                guard (0..<128).contains(i), models[sqlite3_column_int64(s, 0)]?.fields[i] == nil else { throw AnkiError("invalidCollection") }
                models[sqlite3_column_int64(s, 0)]?.fields[i] = try text(s, 2)
            }
            try rows("SELECT ntid,config FROM templates NOT INDEXED", 65536) { s in
                guard models[sqlite3_column_int64(s, 0)] != nil, let p = sqlite3_column_blob(s, 1) else { return }
                let config = Data(bytes: p, count: Int(sqlite3_column_bytes(s, 1)))
                _ = try integer(config, field: 0) { template(String(sqlite3_column_int64(s, 0)), $0) }
            }
        } else {
            try rows("SELECT decks,models FROM col", 1) { s in
                func objects(_ i: Int32) throws -> [String: [String: Any]] {
                    guard let obj = try JSONSerialization.jsonObject(with: Data(text(s, i).utf8)) as? [String: [String: Any]] else { throw AnkiError("invalidCollection") }
                    guard obj.count <= 512 else { throw AnkiError("limit") }
                    return obj
                }
                for (id, d) in try objects(0) {
                    guard let key = Int64(id), let name = d["name"] as? String else { throw AnkiError("invalidCollection") }
                    decks[key] = name
                }
                for (id, d) in try objects(1) {
                    guard let key = Int64(id), let name = d["name"] as? String, let fields = d["flds"] as? [[String: Any]] else { throw AnkiError("invalidCollection") }
                    guard fields.count <= 128 else { throw AnkiError("limit") }
                    var model = Model(name: name, cloze: d["type"] as? Int == 1)
                    for f in fields {
                        guard let ord = f["ord"] as? Int, let label = f["name"] as? String, model.fields[ord] == nil else { throw AnkiError("invalidCollection") }
                        model.fields[ord] = label
                    }
                    for t in d["tmpls"] as? [[String: Any]] ?? [] {
                        template(id, t["qfmt"] as? String ?? "")
                        template(id, t["afmt"] as? String ?? "")
                    }
                    models[key] = model
                }
            }
        }
        var types = [String: AnkiType]()
        for (id, model) in models {
            guard model.fields.keys.sorted() == Array(0..<model.fields.count) else { throw AnkiError("invalidCollection") }
            types[String(id)] = AnkiType(id: String(id), name: model.name, fields: (0..<model.fields.count).compactMap { model.fields[$0] })
        }
        facts.types = types.sorted { $0.key < $1.key }.map { $0.value.fields }
        var memberships = [Int64: Set<AnkiSection>]()
        try rows("SELECT nid,did,odid FROM cards NOT INDEXED", 250000) { s in
            let original = sqlite3_column_int64(s, 2)
            let id = original != 0 && decks[original] != nil ? original : sqlite3_column_int64(s, 1)
            guard let section = decks[id] else { throw AnkiError("invalidCollection") }
            memberships[sqlite3_column_int64(s, 0), default: []].insert(AnkiSection(id: String(id), name: section))
        }
        let sections = memberships.mapValues { list in list.sorted { a, b in
            if a.name.utf16.elementsEqual(b.name.utf16) { return a.id < b.id }
            return a.name.utf16.lexicographicallyPrecedes(b.name.utf16)
        } }
        let cloze = models.mapValues(\.cloze)
        var summary = AnkiSummary()
        facts.notes = 0
        try notes(db, sections, cloze, limits) {
            summary.add($0)
            facts.notes = summary.size
        }
        return AnkiSource(types: types, html: true, hints: hints, readingFields: readingFields, summary: summary) { each in
            let db = try AnkiReader.open(copy.url)
            defer { sqlite3_close(db) }
            try AnkiReader.notes(db, sections, cloze, limits, each)
        }
    }

    private static func notes(_ db: OpaquePointer?, _ sections: [Int64: [AnkiSection]], _ cloze: [Int64: Bool], _ limits: AnkiLimits,
                              _ each: (AnkiNote) throws -> Void) throws {
        try rows(db, "SELECT id,guid,mid,flds FROM notes NOT INDEXED", min(100000, limits.notes)) { s in
            guard let list = sections[sqlite3_column_int64(s, 0)] else { return }
            guard let isCloze = cloze[sqlite3_column_int64(s, 2)] else { throw AnkiError("invalidCollection") }
            try drained {
                let fields = try text(s, 3).split(separator: "\u{1f}", maxSplits: 128, omittingEmptySubsequences: false).map(String.init)
                let oversized = fields.contains { $0.utf8.count > 65536 }
                guard fields.count <= 128 else { throw AnkiError("limit") }
                try each(AnkiNote(guid: text(s, 1), notetypeId: String(sqlite3_column_int64(s, 2)), fields: oversized ? [] : fields, sections: list,
                                  cloze: isCloze, noteId: String(sqlite3_column_int64(s, 0)), oversized: oversized))
            }
        }
    }
}

struct AnkiArchive {
    struct Entry {
        var start: Int, length: Int, size: Int, method: Int, crc: Int
    }
    let data: Data
    let entries: [String: Entry]

    init(_ bytes: Data, maxEntries: Int = 10000) throws {
        data = bytes
        func number(_ index: Int, _ width: Int) throws -> Int {
            guard index >= 0, index + width <= bytes.count else { throw AnkiError("invalidArchive") }
            return (0..<width).reduce(0) { $0 | (Int(bytes[index + $1]) << (8 * $1)) }
        }
        var end = bytes.count - 22
        while end >= max(0, bytes.count - 65557) {
            if try number(end, 4) == 0x06054b50, try end + 22 + number(end + 20, 2) == bytes.count { break }
            end -= 1
        }
        guard end >= 0, try number(end, 4) == 0x06054b50, try number(end + 4, 4) == 0 else { throw AnkiError("invalidArchive") }
        let count = try number(end + 10, 2)
        guard count <= maxEntries else { throw AnkiError("limit") }
        let directory = try number(end + 16, 4)
        var pos = directory, found = [String: Entry]()
        for _ in 0..<count {
            guard try number(pos, 4) == 0x02014b50, try number(pos + 8, 2) & 1 == 0 else { throw AnkiError("invalidArchive") }
            let len = try number(pos + 28, 2), local = try number(pos + 42, 4)
            guard pos + 46 + len <= end, try number(local, 4) == 0x04034b50,
                  let name = String(data: bytes[pos + 46..<pos + 46 + len], encoding: .utf8),
                  found[name] == nil, !name.contains("/"), !name.contains("\\"), name != "..", !name.contains("\0")
            else { throw AnkiError("invalidArchive") }
            let start = try local + 30 + number(local + 26, 2) + number(local + 28, 2)
            let entry = try Entry(start: start, length: number(pos + 20, 4), size: number(pos + 24, 4),
                                  method: number(pos + 10, 2), crc: number(pos + 16, 4))
            guard start + entry.length <= directory else { throw AnkiError("invalidArchive") }
            found[name] = entry
            pos += try 46 + len + number(pos + 30, 2) + number(pos + 32, 2)
        }
        guard pos == end else { throw AnkiError("invalidArchive") }
        entries = found
    }

    // Writes a member to a new file a block at a time.
    func extract(_ name: String, limit: Int, to url: URL) throws {
        guard let e = entries[name] else { throw AnkiError("missingCollection") }
        guard e.size <= limit && e.length <= limit + 65536 else { throw AnkiError("limit") }
        guard e.method == 0 || e.method == 8 else { throw AnkiError("invalidArchive") }
        let result = data.withUnsafeBytes { (p: UnsafeRawBufferPointer) -> Int32 in
            guard let base = p.bindMemory(to: UInt8.self).baseAddress else { return 0 }
            return anki_extract(base + e.start, e.length, e.method == 8 ? 1 : 0, e.size, UInt32(e.crc), url.path)
        }
        guard result == 1 else { throw AnkiError(result == -2 ? "quota" : result < 0 ? "readFailed" : "invalidArchive") }
    }

    func extract(_ name: String, limit: Int) throws -> Data {
        guard let e = entries[name] else { throw AnkiError("missingCollection") }
        guard e.size <= limit && e.length <= limit + 65536 else { throw AnkiError("limit") }
        let input = data.subdata(in: e.start..<e.start + e.length)
        var result: Data
        if e.method == 0 { result = input }
        else if e.method == 8 {
            result = Data(count: e.size)
            let ok = result.withUnsafeMutableBytes { (dst: UnsafeMutableRawBufferPointer) in
                input.withUnsafeBytes { (src: UnsafeRawBufferPointer) in
                    anki_inflate(src.bindMemory(to: UInt8.self).baseAddress, src.count, dst.bindMemory(to: UInt8.self).baseAddress, dst.count)
                }
            }
            guard ok == 1 else { throw AnkiError("invalidArchive") }
        } else { throw AnkiError("invalidArchive") }
        let crc = result.withUnsafeBytes { (p: UnsafeRawBufferPointer) in anki_crc(p.bindMemory(to: UInt8.self).baseAddress, p.count) }
        guard result.count == e.size, Int(crc) == e.crc else { throw AnkiError("invalidArchive") }
        return result
    }
}
