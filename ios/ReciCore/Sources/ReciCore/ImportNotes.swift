import Foundation
import CAnki

// What a report of an imported card offers to send: the source identity of its note, its deck,
// the file or link the deck came from and the note; nil where none is kept (ImportNotes).
public struct ImportedReport: Equatable, Sendable {
    public let key: String, deck: String, origin: String?
    // The note type, the field given to each role of a card (word, meaning, example, its
    // translation, note; nil where none) and the note as the deck holds it.
    public let type: String?, fields: [String?], raw: String?
}

extension ImportedReport {
    // The note type of the card and the field each role of the card was taken from.
    public var typeLine: String {
        let roles = ["Слово", "Перевод", "Пример", "Перевод примера", "Примечание"]
        let named = fields.enumerated().compactMap { i, label in label.flatMap { $0.isEmpty ? nil : t(roles[i]) + ": " + $0 } }
        return [type ?? "", named.joined(separator: ", ")].filter { !$0.isEmpty }.joined(separator: " · ")
    }

    // Says plainly what goes with the message: each part checked or not emptied, and what every
    // message carries. The key of a card of a deck without ids is the start of its text.
    public static func sent(picture: Bool, snapshot: Bool, key: String, deck: String, source: String, type: String, raw: Bool) -> String {
        func given(_ s: String) -> Bool { !s.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
        let parts: [String?] = [picture ? (snapshot ? t("снимок карточки") : t("картинка")) : nil, given(deck) ? t("название колоды") : nil,
                     given(source) ? t("откуда колода") : nil, given(type) ? t("тип записи и поля") : nil,
                     raw ? t("исходная запись") : nil,
                     key.hasPrefix("t:") ? t("слово карточки и начало её текста") : t("слово карточки и её ключ в колоде"),
                     t("версия приложения, устройство и настройки")]
        return t("Вместе с сообщением уйдёт: %s.", parts.compactMap { $0 }.joined(separator: ", "))
    }
}

// What a report of an imported card sends along: the file or link each family came from and the
// note of each card (AnkiNoteInfo), the note deflated. A file of its own that the system backup
// leaves out, as the library's own archives do: a restored library has none.
final class ImportNotes {
    static let file = "import-notes.db"
    private let db: OpaquePointer
    init(dir: URL) throws {
        let url = dir.appendingPathComponent(Self.file)
        var handle: OpaquePointer?
        guard sqlite3_open_v2(url.path, &handle, SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE, nil) == SQLITE_OK, let handle else {
            sqlite3_close(handle)
            throw AnkiError("libraryOpen")
        }
        db = handle
        sqlite3_busy_timeout(db, 5000)
        try run("CREATE TABLE IF NOT EXISTS notes(family TEXT NOT NULL, source TEXT NOT NULL, type TEXT NOT NULL, fields TEXT NOT NULL, " +
                "size INTEGER NOT NULL, raw BLOB NOT NULL, PRIMARY KEY(family,source))")
        try run("CREATE TABLE IF NOT EXISTS origins(family TEXT PRIMARY KEY, origin TEXT NOT NULL)")
        #if canImport(Darwin)
        var values = URLResourceValues(), file = url
        values.isExcludedFromBackup = true
        try file.setResourceValues(values)
        #endif
    }
    deinit { sqlite3_close(db) }

    private enum Value { case text(String), int(Int), blob(Data) }
    private func run(_ sql: String, _ args: [Value] = [], each: (OpaquePointer) throws -> Void = { _ in }) throws {
        var s: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &s, nil) == SQLITE_OK, let s else { throw AnkiError("libraryQuery") }
        defer { sqlite3_finalize(s) }
        let transient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)
        for (i, arg) in args.enumerated() {
            let n = Int32(i + 1)
            let ok: Int32
            switch arg {
            case .text(let text): ok = sqlite3_bind_text(s, n, text, Int32(text.utf8.count), transient)
            case .int(let value): ok = sqlite3_bind_int64(s, n, Int64(value))
            case .blob(let data): ok = data.withUnsafeBytes { sqlite3_bind_blob(s, n, $0.baseAddress, Int32($0.count), transient) }
            }
            guard ok == SQLITE_OK else { throw AnkiError("libraryBind") }
        }
        while true {
            switch sqlite3_step(s) {
            case SQLITE_DONE: return
            case SQLITE_ROW: try each(s)
            case SQLITE_FULL: throw AnkiError("quota")
            default: throw AnkiError("libraryQuery")
            }
        }
    }
    private static func text(_ s: OpaquePointer, _ i: Int32) -> String {
        String(decoding: UnsafeBufferPointer(start: sqlite3_column_text(s, i), count: Int(sqlite3_column_bytes(s, i))), as: UTF8.self)
    }

    // Kept only when the block returns: the notes of a library change that failed go with it.
    func write<T>(_ block: (ImportNotes) throws -> T) throws -> T {
        try run("BEGIN IMMEDIATE")
        do {
            let result = try block(self)
            try run("COMMIT")
            return result
        } catch {
            _ = try? run("ROLLBACK")
            throw error
        }
    }

    func origin(_ family: String, _ origin: String) throws {
        try run("INSERT OR REPLACE INTO origins VALUES(?,?)", [.text(family), .text(origin)])
    }
    func note(_ family: String, _ source: String, _ note: AnkiNoteInfo) throws {
        let fields = String(decoding: try JSONEncoder().encode(note.fields), as: UTF8.self), bytes = Data(note.raw.utf8)
        try run("INSERT OR REPLACE INTO notes VALUES(?,?,?,?,?,?)",
                [.text(family), .text(source), .text(note.type), .text(fields), .int(bytes.count), .blob(try Self.deflate(bytes))])
    }
    func move(_ family: String, _ source: String, to: String) throws {
        try run("UPDATE notes SET source=? WHERE family=? AND source=?", [.text(to), .text(family), .text(source)])
    }
    func remove(_ family: String, _ source: String) throws {
        try run("DELETE FROM notes WHERE family=? AND source=?", [.text(family), .text(source)])
    }
    func forget(_ family: String) throws {
        try run("DELETE FROM notes WHERE family=?", [.text(family)])
        try run("DELETE FROM origins WHERE family=?", [.text(family)])
    }
    func clear() throws {
        try run("DELETE FROM notes")
        try run("DELETE FROM origins")
    }

    func origin(_ family: String) throws -> String? {
        var found: String?
        try run("SELECT origin FROM origins WHERE family=?", [.text(family)]) { found = Self.text($0, 0) }
        return found
    }
    // The file or link each family came from.
    func origins() throws -> [String: String] {
        var found = [String: String]()
        try run("SELECT family,origin FROM origins") { found[Self.text($0, 0)] = Self.text($0, 1) }
        return found
    }
    func note(_ family: String, _ source: String) throws -> AnkiNoteInfo? {
        var found: AnkiNoteInfo?
        try run("SELECT type,fields,size,raw FROM notes WHERE family=? AND source=?", [.text(family), .text(source)]) { s in
            let raw = sqlite3_column_blob(s, 3).map { Data(bytes: $0, count: Int(sqlite3_column_bytes(s, 3))) } ?? Data()
            found = AnkiNoteInfo(type: Self.text(s, 0), fields: try JSONDecoder().decode([String?].self, from: Data(Self.text(s, 1).utf8)),
                                 raw: try Self.inflate(raw, size: Int(sqlite3_column_int64(s, 2))))
        }
        return found
    }

    private static func deflate(_ data: Data) throws -> Data {
        var out: UnsafeMutablePointer<UInt8>?, size = 0
        let ok = data.withUnsafeBytes { anki_deflate($0.bindMemory(to: UInt8.self).baseAddress, $0.count, &out, &size) }
        guard ok == 1, let out else { throw AnkiError("libraryBind") }
        defer { free(out) }
        return Data(bytes: out, count: size)
    }
    private static func inflate(_ data: Data, size: Int) throws -> String {
        var out = Data(count: size)
        let ok = out.withUnsafeMutableBytes { dst in
            data.withUnsafeBytes { src in
                anki_inflate(src.bindMemory(to: UInt8.self).baseAddress, src.count, dst.bindMemory(to: UInt8.self).baseAddress, dst.count)
            }
        }
        guard ok == 1 else { throw AnkiError("libraryQuery") }
        return String(decoding: out, as: UTF8.self)
    }
}
