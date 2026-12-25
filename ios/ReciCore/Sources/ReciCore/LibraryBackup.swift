import Foundation
import CoreFoundation
import CAnki

// A ZIP of ordinary JSON documents. Only manifest indices determine member
// names. Store paths are derived independently from validated language tags.
public enum LibraryBackup {
    // This reservation exists before the first import. SQLite releases it if
    // either the app or widget dies. Nested Store writes reuse the reservation.
    private static let processLock = NSRecursiveLock()
    private static var held = Set<URL>()
    static func reserved<T>(_ dir: URL, _ body: () throws -> T) throws -> T {
        processLock.lock()
        defer { processLock.unlock() }
        if held.contains(dir) { return try body() }
        var handle: OpaquePointer?
        guard sqlite3_open(dir.appendingPathComponent("study-reservation.db").path,&handle) == SQLITE_OK else {
            sqlite3_close(handle)
            throw AnkiError("libraryOpen")
        }
        defer { sqlite3_close(handle) }
        sqlite3_busy_timeout(handle,5000)
        guard sqlite3_exec(handle,"BEGIN IMMEDIATE",nil,nil,nil) == SQLITE_OK else { throw AnkiError("libraryBusy") }
        held.insert(dir)
        defer { held.remove(dir) }
        return try body()
    }
    public static let limit = 1792 * 1024 * 1024
    private typealias Object = [String: Any]
    private static let schema = [
        ("families","id,name,learned,translation"), ("sections","id,family,source,name"),
        ("cards","id,family,source,word,meaning,example,gloss,note"),
        ("memberships","card,section"), ("progress","card,value"), ("selections","learned,translation,value")
    ]
    private static let portable = Backup.portable
    public struct Image {
        fileprivate let scopes: [String: [String: Any]]
        fileprivate let tables: Parts?
        fileprivate var pageScopes = [String:Int]()
        fileprivate var route: [String:Any]? = nil
        public var count: Int { tables?.count ?? scopes.values.compactMap { ($0["progress"] as? [String:Any])?.count }.reduce(0,+) }
    }
    fileprivate struct Parts {
        let archive: AnkiArchive
        let index: [String:[(Int,Int)]]
        var grouped: Bool { index["cardSections"] != nil }
        var count: Int { index["cards"]?.reduce(0) { $0 + $1.1 } ?? 0 }
        func visit(_ table: String, _ body: ([String]) throws -> Void) throws {
            if table == "memberships", grouped {
                try LibraryBackup.check(index["memberships"] == nil)
                var finished = Set<String>(), seen = Set<Int>()
                var previous: String?
                var ids = [String]()
                try visit("sections") { row in
                    guard let id = row.first else { throw Backup.Failure.notAProgressFile }
                    ids.append(id)
                }
                try visit("cardSections") { row in
                    try LibraryBackup.check(row.count == 2)
                    if previous != row[0] {
                        try LibraryBackup.check(finished.insert(row[0]).inserted)
                        previous = row[0]
                        seen.removeAll(keepingCapacity:true)
                    }
                    for token in row[1].split(separator:" ",omittingEmptySubsequences:false) {
                        guard let ordinal = Int(token), String(ordinal) == String(token), ids.indices.contains(ordinal), seen.insert(ordinal).inserted else { throw Backup.Failure.notAProgressFile }
                        try body([row[0],ids[ordinal]])
                    }
                }
            }
            for (n,count) in index[table] ?? [] {
                let bytes = try archive.extract("part-"+String(n)+".json",limit:8*1024*1024)
                let batch = try JSONDecoder().decode([[String]].self,from:bytes)
                try LibraryBackup.check(batch.count == count)
                for row in batch { try body(row) }
            }
        }
    }
    private static func check(_ ok: Bool) throws { if !ok { throw Backup.Failure.notAProgressFile } }
    private static func deck(_ tag: String) -> Deck { Deck(id:tag,target:tag,native:"",words:"",grammar:"") }
    private static func data(_ value: Any) throws -> Data { try JSONSerialization.data(withJSONObject:value,options:[.sortedKeys]) }
    private static func object(_ bytes: Data) throws -> Object {
        guard let o = try JSONSerialization.jsonObject(with:bytes) as? Object else { throw Backup.Failure.notAProgressFile }
        return o
    }
    private static func read(_ dir: URL, _ name: String) throws -> Object {
        let url = dir.appendingPathComponent(name)
        return FileManager.default.fileExists(atPath:url.path) ? try object(Data(contentsOf:url)) : [:]
    }
    private static func tagOK(_ s: String) -> Bool {
        (try? ImportLibrary.canonicalTag(s)) == s
    }
    // Shift both coordinates by whole review/article cycles in the copy.
    static let fullClockMax = 281474976710655
    static func clockOffset(_ clock: Int, maximum: Int = LibraryBackup.fullClockMax, positions: Int = 0) -> Int {
        clock <= maximum - 1000 ? 0 : (clock - max(100000,positions+1)) / 20 * 20
    }
    private static func retry(_ row: Object, offset: Int, maximum: Int = LibraryBackup.fullClockMax, ranks: [Int:Int]? = nil) -> Object {
        guard let at = row["showAt"] as? Int, at > 0, offset > 0 || at > maximum else { return row }
        var adjusted = row
        adjusted["showAt"] = min(maximum,max(ranks?[at] ?? 1,at-offset))
        return adjusted
    }
    private static func scope(_ dir: URL, _ tag: String, maximum: Int = Int(Int32.max), preferences: Object? = nil, ranks: [Int:Int]? = nil) throws -> Object {
        let d = deck(tag), saved = try preferences ?? read(dir,"prefs.json")
        var document = try Backup.project(d,prefs:saved,progress:read(dir,d.progressFilename))
        if var settings = document["prefs"] as? Object {
            let count = settings["cardCount"] as? Int ?? 0
            var ranks = ranks
            if ranks == nil, clockOffset(count,maximum:maximum) > 0,
               let rows = document["progress"] as? [String:Object] {
                let positions = Set(rows.values.compactMap { $0["showAt"] as? Int }.filter { $0 > 0 })
                ranks = Dictionary(uniqueKeysWithValues:positions.sorted().enumerated().map { ($0.element,$0.offset+1) })
            }
            let offset = clockOffset(count,maximum:maximum,positions:ranks?.count ?? 0)
            if offset > 0 || maximum < fullClockMax, let rows = document["progress"] as? [String:Object] {
                if offset > 0 { settings["cardCount"] = count-offset }
                document["prefs"] = settings
                document["progress"] = rows.mapValues { retry($0,offset:offset,maximum:maximum,ranks:ranks) }
            }
        }
        return document
    }
    private static func existing(_ dir: URL) throws -> ImportLibrary? {
        if !FileManager.default.fileExists(atPath:dir.appendingPathComponent("import-library.db").path) { return nil }
        return try ImportLibrary(dir:dir,create:false)
    }
    public static func projection(_ dir: URL, tag: String) throws -> Data {
        try reserved(dir) { try projectionReserved(dir,tag:tag) }
    }
    private static func projectionReserved(_ dir: URL, tag: String) throws -> Data {
        try check(Decks.all.contains { $0.target == tag })
        var output = Data()
        func projected() throws -> Data {
            var document = try scope(dir,tag)
            if var settings = document["prefs"] as? Object, let seed = settings["shuffleSeed"] as? Int, seed.magnitude > 9007199254740991 {
                settings["shuffleSeed"] = Int(Int32(truncatingIfNeeded:seed))
                document["prefs"] = settings
            }
            return try data(document)
        }
        if let db = try existing(dir) {
            try db.transaction { try recover(dir,db); output = try projected() }
        } else { output = try projected() }
        return output
    }
    private static func has(_ db: ImportLibrary,_ table: String) throws -> Bool {
        try !db.rows("SELECT name FROM sqlite_master WHERE type='table' AND name=?",[table]).isEmpty
    }
    public static func export(_ dir: URL) throws -> Data {
        let archive = try reserved(dir) { try exportReserved(dir) }
        _ = try read(archive)
        return archive
    }
    private static func exportReserved(_ dir: URL) throws -> Data {
        let writer = try Writer(dir)
        let db = try existing(dir)
        func collect() throws {
            let pairs = try db?.pairs() ?? []
            let tags = Set(Decks.all.map(\.target) + pairs.map(\.learned)).sorted()
            let prefs = try read(dir,"prefs.json")
            let translations = Dictionary(uniqueKeysWithValues:tags.compactMap { tag -> (String,String)? in
                guard let next = prefs["translationFor."+tag] as? String, (pairs + Decks.all.map(\.pair)).contains(LanguagePair(learned:tag,translation:next)) else { return nil }
                return (tag,next)
            })
            let shipped = Decks.all.first { $0.id == prefs["deck"] as? String } ?? Decks.all[0]
            let active = pairs.first { $0.learned == prefs["learnedTag"] as? String && $0.translation == prefs["translationTag"] as? String }
                ?? shipped.pair
            let route: Object = ["learned":active.learned,"translation":active.translation,"translations":translations]
            // A historical catalogue can have one language scope per card.
            let grouped = tags.count > 4096
            var manifest: Object = ["app":"reci-library","format":2,"languages":tags,"route":route]
            if grouped { manifest["groupedScopes"] = true }
            try writer.add("manifest.json",data(manifest))
            let shifted = tags.filter { clockOffset(prefs[deck($0).scoped("cardCount")] as? Int ?? 0) > 0 }
            var positions = Dictionary(uniqueKeysWithValues:shifted.map { ($0,Set<Int>()) })
            if !shifted.isEmpty {
                try db?.visit("SELECT learned,value FROM progress JOIN cards ON cards.id=card JOIN families ON families.id=cards.family") { row in
                    guard positions[row[0]] != nil else { return }
                    if let at = try object(Data(row[1].utf8))["showAt"] as? Int, at > 0 { positions[row[0]]?.insert(at) }
                }
                for tag in shifted {
                    for case let row as Object in try read(dir,deck(tag).progressFilename).values {
                        if let at = row["showAt"] as? Int, at > 0 { positions[tag]?.insert(at) }
                    }
                }
            }
            let ranks = positions.mapValues { values in
                Dictionary(uniqueKeysWithValues:values.sorted().enumerated().map { ($0.element,$0.offset+1) })
            }
            var chunks = [[Any]]()
            if let db {
                var sectionIndex = [String:Int]()
                for (name,fields) in schema {
                    var batch = [[String]](), length = 0
                    func flush() throws {
                        guard !batch.isEmpty else { return }
                        try writer.add("part-"+String(chunks.count)+".json",data(batch))
                        chunks.append([name == "memberships" ? "cardSections" : name,batch.count]); batch = []; length = 0
                    }
                    func append(_ row: [String]) throws {
                        let size = row.reduce(0) { $0 + $1.utf8.count }
                        if batch.count == 512 || length+size > 262144 { try flush() }
                        batch.append(row); length += size
                    }
                    if name == "memberships" {
                        var card = "", ordinals = [String]()
                        func group() throws {
                            if !ordinals.isEmpty { try append([card,ordinals.joined(separator:" ")]) }
                            ordinals.removeAll(keepingCapacity:true)
                        }
                        try db.visit("SELECT card,section FROM memberships ORDER BY card,rowid") { edge in
                            if edge[0] != card || ordinals.count == 4096 { try group() }
                            card = edge[0]
                            guard let ordinal = sectionIndex[edge[1]] else { throw Backup.Failure.notAProgressFile }
                            ordinals.append(String(ordinal))
                        }
                        try group(); try flush()
                        continue
                    }
                    let query: String
                    if name == "progress" {
                        query = "SELECT card,value,learned FROM progress JOIN cards ON cards.id=card JOIN families ON families.id=cards.family ORDER BY progress.rowid"
                    } else if name == "families", try has(db,"importMappings") {
                        query = "SELECT f.id,name,learned,translation,coalesce(m.value,'{}'),coalesce(m.legacy,1) FROM families f LEFT JOIN importMappings m ON m.family=f.id ORDER BY f.rowid"
                    } else {
                        let columns = name == "families" ? fields + ",'{}','1'" : fields
                        query = "SELECT \(columns) FROM \(name) ORDER BY rowid"
                    }
                    try db.visit(query) { original in
                        var row = original
                        if name == "progress" {
                            let tag = row.removeLast()
                            let offset = clockOffset(prefs[deck(tag).scoped("cardCount")] as? Int ?? 0,positions:ranks[tag]?.count ?? 0)
                            if offset > 0 {
                                let progress = try object(Data(row[1].utf8))
                                row[1] = String(decoding:try data(retry(progress,offset:offset,ranks:ranks[tag])),as:UTF8.self)
                            }
                        }
                        if name == "sections" { sectionIndex[row[0]] = sectionIndex.count }
                        if name == "cards", row[2].hasPrefix("t:") { row[2] = "t:" }
                        if name == "selections" {
                            guard (pairs + Decks.all.map(\.pair)).contains(LanguagePair(learned:row[0],translation:row[1])) else { return }
                            let sections = Set(try db.sections(row[0],row[1]).map(\.id))
                            let ids = try JSONDecoder().decode([String].self,from:Data(row[2].utf8))
                            let kept = ids.filter { !$0.hasPrefix("S:") || sections.contains($0) }
                            if !ids.isEmpty && kept.isEmpty { return }
                            row[2] = String(decoding:try JSONEncoder().encode(kept),as:UTF8.self)
                        }
                        try append(row)
                    }
                    try flush()
                }
            }
            try writer.add("library.json",data(["chunks":chunks]))
            var group = [Any]()
            for (n,tag) in tags.enumerated() {
                var document = try scope(dir,tag,maximum:fullClockMax,preferences:prefs,ranks:ranks[tag])
                if var settings = document["prefs"] as? Object, let seed = settings["shuffleSeed"] as? Int {
                    document["shuffleSeed64"] = String(seed)
                    settings["shuffleSeed"] = seed.magnitude > 9007199254740991 ? Int(Int32(truncatingIfNeeded:seed)) : seed
                    document["prefs"] = settings
                }
                if let words = document["progress"] as? Object, words.count > 512 {
                    var page = Object(), count = 0
                    for (key,p) in words {
                        page[key] = p
                        if page.count == 512 {
                            try writer.add("words-\(n)-\(count).json",data(page)); count += 1; page = [:]
                        }
                    }
                    if !page.isEmpty { try writer.add("words-\(n)-\(count).json",data(page)); count += 1 }
                    document["pages"] = count; document["progress"] = Object()
                }
                let bytes = try data(document)
                if grouped {
                    if bytes.count <= 65536 { group.append(String(decoding:bytes,as:UTF8.self)) }
                    else { group.append(NSNull()); try writer.add("scope-\(n).json",bytes) }
                    if group.count == 32 || n+1 == tags.count {
                        try writer.add("scopes-\(n/32).json",data(group))
                        group.removeAll(keepingCapacity:true)
                    }
                } else { try writer.add("scope-\(n).json",bytes) }
            }
        }
        if let db { try db.transaction { try recover(dir,db); try collect() } } else { try collect() }
        return try writer.finish()
    }

    private final class Writer {
        private let url: URL
        private let file: FileHandle
        private var length = 0, directory = Data(), count = 0
        init(_ dir: URL) throws {
            // All exporters hold the same reservation. A previous file can only
            // belong to a process that was terminated before cleanup.
            url = dir.appendingPathComponent("library-export.partial")
            try Data().write(to:url,options:.atomic)
            file = try FileHandle(forWritingTo:url)
        }
        deinit { try? file.close(); try? FileManager.default.removeItem(at:url) }
        private func append(_ bytes: Data) throws {
            try file.write(contentsOf:bytes)
            length += bytes.count
        }
        private static func header(_ fields: [(Int,Int)]) -> Data {
            Data(fields.flatMap { value,width in (0..<width).map { UInt8(truncatingIfNeeded:value >> (8 * $0)) } })
        }
        func add(_ name: String,_ bytes: Data) throws {
            try LibraryBackup.check(count < 65534 && length + bytes.count + directory.count + 128 < LibraryBackup.limit)
            try LibraryBackup.check(bytes.count <= (name == "manifest.json" ? 256 : 8)*1024*1024)
            let key = Data(name.utf8), offset = length
            let crc = bytes.withUnsafeBytes { (p: UnsafeRawBufferPointer) in Int(anki_crc(p.bindMemory(to:UInt8.self).baseAddress,p.count)) }
            let body = [(20,2),(0,2),(0,2),(0,2),(0,2),(crc,4),(bytes.count,4),(bytes.count,4),(key.count,2),(0,2)]
            try append(Self.header([(0x04034b50,4)] + body)); try append(key); try append(bytes)
            directory.append(Self.header([(0x02014b50,4),(20,2)] + body + [(0,2),(0,2),(0,2),(0,4),(offset,4)]))
            directory.append(key)
            count += 1
        }
        func finish() throws -> Data {
            let offset = length
            try append(directory)
            try append(Self.header([(0x06054b50,4),(0,4),(count,2),(count,2),(directory.count,4),(offset,4),(0,2)]))
            return try Data(contentsOf:url,options:.alwaysMapped)
        }
    }
    private static func validateProgress(_ value: Any, clockMax: Int = LibraryBackup.fullClockMax) throws {
        guard let row = value as? Object else { throw Backup.Failure.notAProgressFile }
        func isBoolean(_ v: Any) -> Bool { (v as? NSNumber).map { CFGetTypeID($0) == CFBooleanGetTypeID() } == true }
        for (key,v) in row {
            if key == "favs" {
                guard let favs = v as? Object else { throw Backup.Failure.notAProgressFile }
                try check(favs.values.allSatisfy(isBoolean))
                continue
            }
            guard let number = v as? NSNumber else { throw Backup.Failure.notAProgressFile }
            let boolean = isBoolean(number)
            if key == "fav" { try check(boolean); continue }
            let maximum: Int
            switch key {
            case "state","phase": maximum = 3
            case "ivl": maximum = 365
            case "ease": maximum = 350
            case "due","last","learnedAt": maximum = 9007199254740991
            case "showAt": maximum = clockMax
            case "step","streak","lapses","seen": maximum = 2147483647
            default: throw Backup.Failure.notAProgressFile
            }
            try check(!boolean && (v as? Int).map { (0...maximum).contains($0) } == true)
        }
    }
    // The days with an answer of the one language of the file: ascending, none before the first one
    // kept. Both keys or neither.
    private static func validateDays(_ scope: Object) throws {
        if scope["studyDays"] == nil && scope["studyDaysFrom"] == nil { return }
        guard let days = scope["studyDays"] as? [String:[Int]], let from = scope["studyDaysFrom"] as? [String:Int],
              days.count == 1, from.count == 1, let tag = days.keys.first, let list = days[tag], let start = from[tag],
              let first = list.first else { throw Backup.Failure.notAProgressFile }
        try check(start >= 0 && start <= first)
        try check(zip(list,list.dropFirst()).allSatisfy { $0 < $1 })
    }
    private static func validate(_ scope: Object, strict: Bool = false, clockMax: Int = Int(Int32.max)) throws {
        guard scope["app"] as? String == "reci", let rows = scope["progress"] as? Object else { throw Backup.Failure.notAProgressFile }
        try check(scope["format"] == nil || scope["format"] as? Int == 1)
        try check(rows.keys.allSatisfy { !$0.isEmpty && !$0.hasPrefix("I:") })
        if strict { for row in rows.values { try validateProgress(row,clockMax:clockMax) } }
        _ = try JSONDecoder().decode([String:Progress].self,from:data(rows))
        try validateDays(scope)
        try check(scope["prefs"] == nil || scope["prefs"] is NSNull || scope["prefs"] is Object)
        if let p = scope["prefs"] as? Object {
            let preferences = try JSONDecoder().decode(Prefs.self,from:data(p.filter { portable.contains($0.key) }))
            try check(["","sr","ru","en"].contains(preferences.uiLang))
            let bounds = ["cardMode":2,"activeSize":1000,"accentMode":2,"order":2,"wordSize":100,"theme":100,"glassDim":100,"glassBlur":100,"cardCount":clockMax]
            for (key,max) in bounds where p[key] != nil {
                try check((p[key] as? Int).map { (0...max).contains($0) } == true)
            }
            try check(preferences.categories.allSatisfy { !$0.hasPrefix("S:") })
        }
    }
    public static func compatible(_ bytes: Data, tag: String) throws -> Image {
        try check(Decks.all.contains { $0.target == tag } && bytes.count <= 64*1024*1024)
        let file = try object(bytes)
        try validate(file)
        var normalized = file
        let records = try JSONDecoder().decode([String:Progress].self,from:data(file["progress"] ?? Object()))
        normalized["progress"] = try object(JSONEncoder().encode(records))
        try validate(normalized,strict:true)
        return Image(scopes:[tag:normalized],tables:nil)
    }
    public static func read(_ bytes: Data) throws -> Image {
        try check(bytes.count <= limit)
        let archive = try AnkiArchive(bytes.startIndex == 0 ? bytes : Data(bytes),maxEntries:65534)
        try check(archive.entries.values.reduce(0) { $0 + $1.size } <= limit)
        func member(_ name: String) throws -> Data {
            let cap = (name == "manifest.json" ? 256 : 8)*1024*1024
            return try archive.extract(name,limit:cap)
        }
        let m = try object(member("manifest.json"))
        guard m["app"] as? String == "reci-library", m["format"] as? Int == 2,
              let tags = m["languages"] as? [String], !tags.isEmpty, Set(tags.map(ImportLibrary.languageIdentity)).count == tags.count,
              tags.allSatisfy({ tagOK($0) && deck($0).progressFilename.utf8.count <= 255 }) else { throw Backup.Failure.notAProgressFile }
        var scopes = [String:Object](), pages = 0, pageScopes = [String:Int]()
        if let raw = m["groupedScopes"] {
            guard let number = raw as? NSNumber, CFGetTypeID(number) == CFBooleanGetTypeID() else { throw Backup.Failure.notAProgressFile }
        }
        let grouped = m["groupedScopes"] as? Bool ?? false
        var group = [Any](), scopeEntries = 0
        for (n,tag) in tags.enumerated() {
            if grouped && n%32 == 0 {
                guard let items = try JSONSerialization.jsonObject(with:member("scopes-\(n/32).json")) as? [Any],
                      items.count == min(32,tags.count-n) else { throw Backup.Failure.notAProgressFile }
                group = items
                scopeEntries += 1
            }
            let scope: Object
            if grouped, let text = group[n%32] as? String { scope = try object(Data(text.utf8)) }
            else {
                try check(!grouped || group[n%32] is NSNull)
                scopeEntries += 1
                scope = try object(member("scope-\(n).json"))
            }
            if let raw = scope["pages"] {
                guard let count = raw as? Int, (1...10000).contains(count), let words = scope["progress"] as? Object, words.isEmpty
                else { throw Backup.Failure.notAProgressFile }
                var keys = Set<String>()
                for p in 0..<count {
                    let batch = try object(member("words-\(n)-\(p).json"))
                    try check((1...512).contains(batch.count))
                    for (key,value) in batch {
                        try check(!key.isEmpty && !key.hasPrefix("I:") && keys.insert(key).inserted)
                        try validateProgress(value)
                    }
                }
                pages += count
                pageScopes[tag] = n
            }
            try validate(scope,strict:true,clockMax:fullClockMax)
            var document = scope
            if let raw = scope["shuffleSeed64"] {
                guard let text = raw as? String, let seed = Int(text), String(seed) == text,
                      var settings = document["prefs"] as? Object, let numeric = settings["shuffleSeed"] as? Int
                else { throw Backup.Failure.notAProgressFile }
                let compatible = seed.magnitude <= 9007199254740991 ? seed : Int(Int32(truncatingIfNeeded:seed))
                try check(numeric == seed || numeric == compatible)
                settings["shuffleSeed"] = seed; document["prefs"] = settings
            }
            scopes[tag] = document
        }
        let index = try object(member("library.json"))
        guard let chunks = index["chunks"] as? [[Any]], archive.entries.count == scopeEntries+pages+chunks.count+2
        else { throw Backup.Failure.notAProgressFile }
        var parts = [String:[(Int,Int)]]()
        for (n,part) in chunks.enumerated() {
            guard part.count == 2, let number = part[1] as? NSNumber, CFGetTypeID(number) != CFBooleanGetTypeID(), let name = part[0] as? String, (name == "cardSections" || schema.contains(where:{ $0.0 == name })), let count = part[1] as? Int,
                  (1...512).contains(count) else { throw Backup.Failure.notAProgressFile }
            parts[name,default:[]].append((n,count))
        }
        let tables = Parts(archive:archive,index:parts)
        try check(tables.count <= 250000)
        var families = Set<String>(), sections = [String:String](), cards = [String:String](), members = Set<String>(), length = 0
        var pairs = [String:[String]](), sources = Set<[String]>(), edges = Set<[String]>()
        var scheduled = Set<String>(), selections = Set<[String]>()
        for (name,fields) in schema {
            try tables.visit(name) { r in
                try check(r.count == fields.split(separator:",").count + (name == "families" ? 2 : 0))
                switch name {
                case "families":
                    pairs[r[0]] = [r[2],r[3]]
                    try check(!r[0].isEmpty && !r[1].isEmpty && families.insert(r[0]).inserted && scopes[r[2]] != nil && tagOK(r[3]) && ["0","1"].contains(r[5]))
                    _ = try JSONDecoder().decode([String:[String?]].self,from:Data(r[4].utf8))
                case "sections":
                    try check(sources.insert([name,r[1],r[2]]).inserted && r[0].hasPrefix("S:") && !r[0].contains(",") && families.contains(r[1]) && sections.updateValue(r[1],forKey:r[0]) == nil)
                case "cards":
                    let identity = r[2].hasPrefix("t:") ? ["t:",SHA256.hex(try data(Array(r.dropFirst(3))))] : [r[2]]
                    try check(sources.insert([name,r[1]] + identity).inserted && r[0].hasPrefix("I:") &&
                              families.contains(r[1]) && cards.updateValue(r[1],forKey:r[0]) == nil && !r[3].isEmpty && !r[4].isEmpty)
                    for field in r.dropFirst(3) {
                        try check(field.utf8.count <= ImportLibrary.maxCleanFieldBytes)
                        length += field.utf8.count
                    }
                case "memberships":
                    try check((tables.grouped || edges.insert(r).inserted) && cards[r[0]] != nil && cards[r[0]] == sections[r[1]]); members.insert(r[0])
                case "progress":
                    try check(scheduled.insert(r[0]).inserted && cards[r[0]] != nil); try validateProgress(object(Data(r[1].utf8)))
                default:
                    let route = Array(r.prefix(2))
                    try check(tagOK(r[0]) && tagOK(r[1]) && selections.insert(route).inserted)
                    let ids = try JSONDecoder().decode([String].self,from:Data(r[2].utf8))
                    try check(ids.allSatisfy { !$0.hasPrefix("S:") || sections[$0].flatMap { pairs[$0] } == route })
                }
            }
        }
        try check(members == Set(cards.keys) && length <= 256 * 1024 * 1024)
        let translations = Set(pairs.values.map { $0[1] })
        try check(Set(translations.map(ImportLibrary.languageIdentity)).count == translations.count)
        let available = Set(Array(pairs.values) + Decks.all.map { [$0.target,$0.native] })
        try check(selections.isSubset(of:available))
        guard let route = m["route"] as? Object else { throw Backup.Failure.notAProgressFile }
        do {
            guard let a = route["learned"] as? String, let b = route["translation"] as? String, available.contains([a,b])
            else { throw Backup.Failure.notAProgressFile }
            if let raw = route["translations"] {
                guard let next = raw as? [String:String], next.allSatisfy({ available.contains([$0.key,$0.value]) })
                else { throw Backup.Failure.notAProgressFile }
            }
        }
        return Image(scopes:scopes,tables:tables,pageScopes:pageScopes,route:route)
    }

    private static func writeProgress(_ image: Image, _ tag: String, _ dir: URL) throws {
        let url = dir.appendingPathComponent(deck(tag).progressFilename)
        guard let index = image.pageScopes[tag], let parts = image.tables,
              let count = image.scopes[tag]?["pages"] as? Int else {
            try data(image.scopes[tag]?["progress"] as? Object ?? [:]).write(to:url,options:.atomic)
            return
        }
        // The reservation gives the staging file one owner, even during
        // recovery. The final atomic replacement keeps old Store readers safe.
        let temp = dir.appendingPathComponent("library-words.partial")
        defer { try? FileManager.default.removeItem(at:temp) }
        try Data([123]).write(to:temp)
        let file = try FileHandle(forWritingTo:temp)
        defer { try? file.close() }
        try file.seekToEnd()
        for p in 0..<count {
            let page = try object(parts.archive.extract("words-\(index)-\(p).json",limit:8*1024*1024))
            if p > 0 { try file.write(contentsOf:Data([44])) }
            try file.write(contentsOf:data(page).dropFirst().dropLast())
        }
        try file.write(contentsOf:Data([125]))
        try Data(contentsOf:temp,options:.alwaysMapped).write(to:url,options:.atomic)
    }

    static func recover(_ dir: URL,_ db: ImportLibrary) throws {
        guard try has(db,"backupUndo") else { return }
        try db.transaction {
            guard try has(db,"backupUndo") else { return }
            let partial = dir.appendingPathComponent("library-words.partial")
            if FileManager.default.fileExists(atPath:partial.path) { try FileManager.default.removeItem(at:partial) }
            try db.visit("SELECT name,value FROM backupUndo") { row in
                let path = dir.appendingPathComponent(row[0])
                if row[1] == "-" {
                    if FileManager.default.fileExists(atPath:path.path) { try FileManager.default.removeItem(at:path) }
                } else if let old = Data(base64Encoded:row[1]) { try old.write(to:path,options:.atomic) }
                else { throw Backup.Failure.notAProgressFile }
            }
            try db.rows("DROP TABLE backupUndo")
        }
    }

    public static func restore(_ image: Image, into dir: URL) throws {
        do { try publish(image,into:dir) { _ in } }
        catch {
            try reserved(dir) { if let db = try existing(dir) { try recover(dir,db) } }
            throw error
        }
    }
    // SQLite commits the private rows and removal of the file journal together.
    // After interruption an extant journal always describes the old generation.
    static func publish(_ image: Image, into dir: URL, boundary: (String) throws -> Void) throws {
        try reserved(dir) { try publishReserved(image,into:dir,boundary:boundary) }
    }
    static func publishReserved(_ image: Image, into dir: URL, boundary: (String) throws -> Void) throws {
        let db = try ImportLibrary(dir:dir)
        try recover(dir,db)
        var tags = Set(image.scopes.keys)
        if image.tables != nil { tags.formUnion(Decks.all.map(\.target)); tags.formUnion(try db.pairs().map(\.learned)) }
        let owner = UUID().uuidString
        let paths = ["prefs.json"] + tags.sorted().map { deck($0).progressFilename }
        try db.transaction {
            try db.rows("CREATE TABLE backupUndo(name TEXT PRIMARY KEY,value TEXT NOT NULL,owner TEXT NOT NULL)")
            for name in paths {
                let path = dir.appendingPathComponent(name)
                let before = FileManager.default.fileExists(atPath:path.path) ? try Data(contentsOf:path).base64EncodedString() : "-"
                try db.rows("INSERT INTO backupUndo VALUES(?,?,?)",[name,before,owner])
            }
        }
        try boundary("prepared")
        try db.transaction {
            try check(has(db,"backupUndo") && db.rows("SELECT owner FROM backupUndo LIMIT 1").first?.first == owner)
            if let tables = image.tables {
                try db.rows("DELETE FROM families"); try db.rows("DELETE FROM selections")
                // The notes of the families replaced: a restored deck has none, even if the restore is undone.
                try ImportNotes(dir:dir).clear()
                try db.rows("CREATE TABLE IF NOT EXISTS importMappings(family TEXT PRIMARY KEY REFERENCES families ON DELETE CASCADE,value TEXT NOT NULL,legacy INTEGER NOT NULL)")
                for (name,cols) in schema {
                    let count = cols.split(separator:",").count
                    try tables.visit(name) { row in
                        var values = Array(row.prefix(count))
                        if name == "progress" {
                            let p = try JSONDecoder().decode(Progress.self,from:Data(values[1].utf8))
                            values[1] = String(decoding:try JSONEncoder().encode(p),as:UTF8.self)
                        }
                        if name == "cards", values[2].hasPrefix("t:") {
                            values[2] = "t:" + String(decoding:try JSONEncoder().encode(Array(row.dropFirst(3))),as:UTF8.self)
                        }
                        try db.rows("INSERT INTO \(name)(\(cols)) VALUES(" + Array(repeating:"?",count:count).joined(separator:",") + ")",values)
                        if name == "families" { try db.rows("INSERT INTO importMappings VALUES(?,?,?)",[row[0],row[4],row[5]]) }
                    }
                }
            }
            try boundary("library")
            var prefs = try read(dir,"prefs.json")
            for tag in tags.sorted() {
                let d = deck(tag), file = image.scopes[tag]
                var settings = file?["prefs"] as? Object
                if image.tables == nil {
                    if settings == nil { settings = Backup.project(d,prefs:prefs,progress:[:])["prefs"] as? Object }
                    if settings?["cardCount"] == nil { settings?["cardCount"] = prefs[d.scoped("cardCount")] }
                }
                if image.tables == nil, let settings {
                    let previous = prefs[d.scoped("cardCount")] as? Int ?? 0
                    let delta = (settings["cardCount"] as? Int ?? previous) - previous
                    try db.visit("SELECT p.card,p.value FROM progress p JOIN cards c ON c.id=p.card JOIN families f ON f.id=c.family WHERE f.learned=?",[tag]) { row in
                        var p = try JSONDecoder().decode(Progress.self,from:Data(row[1].utf8))
                        if p.showAt > 0 {
                            p.showAt = min(fullClockMax + clockOffset(previous+delta),max(0,p.showAt + delta))
                            try db.rows("UPDATE progress SET value=? WHERE card=?",[String(decoding:try JSONEncoder().encode(p),as:UTF8.self),row[0]])
                        }
                    }
                    if let shipped = settings["categories"] as? [String] {
                        for builtin in Decks.all where builtin.target == tag {
                            if let prior = try db.selection(tag,builtin.native) {
                                let ids = shipped.filter { !$0.hasPrefix("S:") } + prior.filter { $0.hasPrefix("S:") }
                                try db.rows("UPDATE selections SET value=? WHERE learned=? AND translation=?",
                                    [String(decoding:try JSONEncoder().encode(ids),as:UTF8.self),tag,builtin.native])
                            }
                        }
                    }
                }
                try writeProgress(image,tag,dir)
                try boundary("progress:"+tag)
                for k in portable {
                    if Store.perLanguage.contains(k) { prefs[d.scoped(k)] = settings?[k] }
                    else if let settings { prefs[k] = settings[k] }
                }
                for k in ["currentKey","pendingAnswer","lastShown","courseSnapshot","favBefore"] { prefs[d.scoped(k)] = nil }
                // A file of an earlier version has no days: the records tell them.
                let journal = Store.studyJournal(of:file ?? [:],tag)
                Store.setStudyJournal(&prefs,tag,journal.days,journal.from)
            }
            if let route = image.route, let a = route["learned"] as? String, let b = route["translation"] as? String {
                let available = Set(try db.pairs() + Decks.all.map(\.pair))
                if available.contains(LanguagePair(learned:a,translation:b)) {
                    let shipped = Decks.all.first { $0.target == a && $0.native == b }
                    let fallback = shipped?.id ?? Decks.all.first { $0.id == prefs["deck"] as? String }?.id ?? Decks.first
                    prefs["deck"] = fallback; prefs["lastBuiltin"] = fallback
                    prefs["learnedTag"] = a; prefs["translationTag"] = b
                }
                let translations = route["translations"] as? [String:String] ?? [:]
                for tag in tags {
                    prefs["translationFor."+tag] = translations[tag].flatMap { available.contains(LanguagePair(learned:tag,translation:$0)) ? $0 : nil }
                }
            }
            prefs["backupGeneration"] = UUID().uuidString
            try data(prefs).write(to:dir.appendingPathComponent("prefs.json"),options:.atomic)
            try boundary("prefs")
            try db.rows("UPDATE library SET revision=revision+1")
            try db.rows("DROP TABLE backupUndo")
        }
        try boundary("committed")
    }
}
