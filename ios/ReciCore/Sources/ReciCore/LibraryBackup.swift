import Foundation
import CAnki

// A ZIP of ordinary JSON documents. Only manifest indices determine member
// names. Store paths are derived independently from validated language tags.
public enum LibraryBackup {
    public static let limit = 384 * 1024 * 1024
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
        fileprivate var route: [String:Any]? = nil
        public var count: Int { tables?.count ?? scopes.values.compactMap { ($0["progress"] as? [String:Any])?.count }.reduce(0,+) }
    }
    fileprivate struct Parts {
        let archive: AnkiArchive
        let index: [String:[(Int,Int)]]
        var count: Int { index["cards"]?.reduce(0) { $0 + $1.1 } ?? 0 }
        func visit(_ table: String, _ body: ([String]) throws -> Void) throws {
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
        s.utf8.count <= 255 && s.range(of:#"\A[A-Za-z]{1,8}(-[A-Za-z0-9]{1,8})*\z"#,options:.regularExpression) != nil
    }
    private static func scope(_ dir: URL, _ tag: String) throws -> Object {
        let d = deck(tag), saved = try read(dir,"prefs.json")
        return try Backup.project(d,prefs:saved,progress:read(dir,d.scoped("progress.json")))
    }
    private static func existing(_ dir: URL) throws -> ImportLibrary? {
        if !FileManager.default.fileExists(atPath:dir.appendingPathComponent("import-library.db").path) { return nil }
        return try ImportLibrary(dir:dir,create:false)
    }
    public static func projection(_ dir: URL, tag: String) throws -> Data {
        try check(Decks.all.contains { $0.target == tag })
        var output = Data()
        if let db = try existing(dir) {
            try db.transaction { try recover(dir,db); output = try data(scope(dir,tag)) }
        } else { output = try data(scope(dir,tag)) }
        return output
    }
    private static func has(_ db: ImportLibrary,_ table: String) throws -> Bool {
        try !db.rows("SELECT name FROM sqlite_master WHERE type='table' AND name=?",[table]).isEmpty
    }
    public static func export(_ dir: URL) throws -> Data {
        var writer = Writer()
        let db = try existing(dir)
        func collect() throws {
            let pairs = try db?.pairs() ?? []
            let tags = Set(Decks.all.map(\.target) + pairs.map(\.learned)).sorted()
            let prefs = try read(dir,"prefs.json")
            let translations = Dictionary(uniqueKeysWithValues:tags.compactMap { tag -> (String,String)? in
                guard let next = prefs["translationFor."+tag] as? String else { return nil }
                return (tag,next)
            })
            let shipped = Decks.all.first { $0.id == prefs["deck"] as? String } ?? Decks.all[0]
            let active = pairs.first { $0.learned == prefs["learnedTag"] as? String && $0.translation == prefs["translationTag"] as? String }
                ?? shipped.pair
            let route: Object = ["learned":active.learned,"translation":active.translation,"translations":translations]
            try writer.add("manifest.json",data(["app":"reci-library","format":2,"languages":tags,"route":route]))
            var chunks = [[Any]]()
            if let db {
                for (name,fields) in schema {
                    var batch = [[String]](), length = 0
                    func flush() throws {
                        guard !batch.isEmpty else { return }
                        try writer.add("part-"+String(chunks.count)+".json",data(batch))
                        chunks.append([name,batch.count]); batch = []; length = 0
                    }
                    let query: String
                    if name == "families", try has(db,"importMappings") {
                        query = "SELECT f.id,name,learned,translation,coalesce(m.value,'{}'),coalesce(m.legacy,1) FROM families f LEFT JOIN importMappings m ON m.family=f.id ORDER BY f.rowid"
                    } else {
                        let columns = name == "families" ? fields + ",'{}','1'" : fields
                        query = "SELECT \(columns) FROM \(name) ORDER BY rowid"
                    }
                    try db.visit(query) { original in
                        var row = original
                        if name == "selections" {
                            let sections = Set(try db.sections(row[0],row[1]).map(\.id))
                            let ids = try JSONDecoder().decode([String].self,from:Data(row[2].utf8))
                            let kept = ids.filter { !$0.hasPrefix("S:") || sections.contains($0) }
                            if !ids.isEmpty && kept.isEmpty { return }
                            row[2] = String(decoding:try JSONEncoder().encode(kept),as:UTF8.self)
                        }
                        let size = row.reduce(0) { $0 + $1.utf8.count }
                        if batch.count == 512 || length+size > 262144 { try flush() }
                        batch.append(row); length += size
                    }
                    try flush()
                }
            }
            try writer.add("library.json",data(["chunks":chunks]))
            for (n,tag) in tags.enumerated() { try writer.add("scope-\(n).json",data(scope(dir,tag))) }
        }
        if let db { try db.transaction { try recover(dir,db); try collect() } } else { try collect() }
        return writer.finish()
    }

    private struct Writer {
        var file = Data(), directory = Data(), count = 0
        private static func header(_ fields: [(Int,Int)]) -> Data {
            Data(fields.flatMap { value,width in (0..<width).map { UInt8(truncatingIfNeeded:value >> (8 * $0)) } })
        }
        mutating func add(_ name: String,_ bytes: Data) throws {
            try LibraryBackup.check(count < 10000 && file.count + bytes.count + directory.count + 128 < LibraryBackup.limit)
            try LibraryBackup.check(!name.hasPrefix("part-") || bytes.count <= 8*1024*1024)
            let key = Data(name.utf8), offset = file.count
            let crc = bytes.withUnsafeBytes { (p: UnsafeRawBufferPointer) in Int(anki_crc(p.bindMemory(to:UInt8.self).baseAddress,p.count)) }
            let body = [(20,2),(0,2),(0,2),(0,2),(0,2),(crc,4),(bytes.count,4),(bytes.count,4),(key.count,2),(0,2)]
            file.append(Self.header([(0x04034b50,4)] + body)); file.append(key); file.append(bytes)
            directory.append(Self.header([(0x02014b50,4),(20,2)] + body + [(0,2),(0,2),(0,2),(0,4),(offset,4)]))
            directory.append(key)
            count += 1
        }
        mutating func finish() -> Data {
            let offset = file.count
            file.append(directory)
            file.append(Self.header([(0x06054b50,4),(0,4),(count,2),(count,2),(directory.count,4),(offset,4),(0,2)]))
            return file
        }
    }
    private static func validate(_ scope: Object) throws {
        guard scope["app"] as? String == "reci", let rows = scope["progress"] as? Object else { throw Backup.Failure.notAProgressFile }
        try check(scope["format"] == nil || scope["format"] as? Int == 1)
        try check(rows.keys.allSatisfy { !$0.hasPrefix("I:") })
        _ = try JSONDecoder().decode([String:Progress].self,from:data(rows))
        if let p = scope["prefs"] as? Object {
            let preferences = try JSONDecoder().decode(Prefs.self,from:data(p.filter { portable.contains($0.key) }))
            try check((0...Int(Int32.max)).contains(preferences.cardCount) && preferences.categories.allSatisfy { !$0.hasPrefix("S:") })
        }
    }
    public static func compatible(_ bytes: Data, tag: String) throws -> Image {
        try check(Decks.all.contains { $0.target == tag } && bytes.count <= limit)
        let file = try object(bytes)
        try validate(file)
        var normalized = file
        let records = try JSONDecoder().decode([String:Progress].self,from:data(file["progress"] ?? Object()))
        normalized["progress"] = try object(JSONEncoder().encode(records))
        return Image(scopes:[tag:normalized],tables:nil)
    }
    public static func read(_ bytes: Data) throws -> Image {
        try check(bytes.count <= limit)
        let archive = try AnkiArchive(bytes.startIndex == 0 ? bytes : Data(bytes))
        try check(archive.entries.values.reduce(0) { $0 + $1.size } <= limit)
        func member(_ name: String) throws -> Data {
            let cap = name.hasPrefix("scope-") ? limit : name.hasPrefix("part-") ? 8*1024*1024 : 1024*1024
            return try archive.extract(name,limit:cap)
        }
        let m = try object(member("manifest.json"))
        guard m["app"] as? String == "reci-library", m["format"] as? Int == 2,
              let tags = m["languages"] as? [String], !tags.isEmpty, Set(tags).count == tags.count,
              tags.allSatisfy(tagOK) else { throw Backup.Failure.notAProgressFile }
        var scopes = [String:Object]()
        for (n,tag) in tags.enumerated() {
            let scope = try object(member("scope-\(n).json"))
            try validate(scope); scopes[tag] = scope
        }
        let index = try object(member("library.json"))
        guard let chunks = index["chunks"] as? [[Any]], archive.entries.count == tags.count+chunks.count+2
        else { throw Backup.Failure.notAProgressFile }
        var parts = [String:[(Int,Int)]]()
        for (n,part) in chunks.enumerated() {
            guard part.count == 2, let name = part[0] as? String, schema.contains(where:{ $0.0 == name }), let count = part[1] as? Int,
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
                    try check(sources.insert([name,r[1],r[2]]).inserted && r[0].hasPrefix("S:") && families.contains(r[1]) && sections.updateValue(r[1],forKey:r[0]) == nil)
                case "cards":
                    try check(sources.insert([name,r[1],r[2]]).inserted && r[0].hasPrefix("I:") && families.contains(r[1]) && cards.updateValue(r[1],forKey:r[0]) == nil && !r[3].isEmpty && !r[4].isEmpty)
                    for field in r.dropFirst(3) { let n = field.utf8.count; try check(n <= 65536); length += n }
                case "memberships":
                    try check(edges.insert(r).inserted && cards[r[0]] != nil && cards[r[0]] == sections[r[1]]); members.insert(r[0])
                case "progress":
                    try check(scheduled.insert(r[0]).inserted && cards[r[0]] != nil); _ = try JSONDecoder().decode(Progress.self,from:Data(r[1].utf8))
                default:
                    let route = Array(r.prefix(2))
                    try check(tagOK(r[0]) && tagOK(r[1]) && selections.insert(route).inserted)
                    let ids = try JSONDecoder().decode([String].self,from:Data(r[2].utf8))
                    try check(ids.allSatisfy { !$0.hasPrefix("S:") || sections[$0].flatMap { pairs[$0] } == route })
                }
            }
        }
        try check(members == Set(cards.keys) && length <= 256 * 1024 * 1024)
        let route = m["route"] as? Object
        if let route {
            guard let a = route["learned"] as? String, let b = route["translation"] as? String, tagOK(a), tagOK(b)
            else { throw Backup.Failure.notAProgressFile }
        }
        return Image(scopes:scopes,tables:tables,route:route)
    }

    static func recover(_ dir: URL,_ db: ImportLibrary) throws {
        guard try has(db,"backupUndo") else { return }
        try db.transaction {
            guard try has(db,"backupUndo") else { return }
            for row in try db.rows("SELECT name,value FROM backupUndo") {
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
            if let db = try existing(dir) { try recover(dir,db) }
            throw error
        }
    }
    // SQLite commits the private rows and removal of the file journal together.
    // After interruption an extant journal always describes the old generation.
    static func publish(_ image: Image, into dir: URL, boundary: (String) throws -> Void) throws {
        let db = try ImportLibrary(dir:dir)
        try recover(dir,db)
        var tags = Set(image.scopes.keys)
        if image.tables != nil { tags.formUnion(Decks.all.map(\.target)); tags.formUnion(try db.pairs().map(\.learned)) }
        let owner = UUID().uuidString
        let paths = ["prefs.json"] + tags.sorted().map { deck($0).scoped("progress.json") }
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
                try db.rows("CREATE TABLE IF NOT EXISTS importMappings(family TEXT PRIMARY KEY REFERENCES families ON DELETE CASCADE,value TEXT NOT NULL,legacy INTEGER NOT NULL)")
                for (name,cols) in schema {
                    let count = cols.split(separator:",").count
                    try tables.visit(name) { row in
                        var values = Array(row.prefix(count))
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
                if image.tables == nil && settings == nil { settings = try scope(dir,tag)["prefs"] as? Object }
                if image.tables == nil, let settings {
                    let delta = (settings["cardCount"] as? Int ?? 0) - (prefs[d.scoped("cardCount")] as? Int ?? 0)
                    for card in try db.cards(tag) {
                        if var p = card.progress, p.showAt > 0 {
                            p.showAt = max(0,min(Int(Int32.max),min(Int(Int32.max),p.showAt) + delta))
                            try db.rows("UPDATE progress SET value=? WHERE card=?",[String(decoding:try JSONEncoder().encode(p),as:UTF8.self),card.id])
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
                let progress = file?["progress"] as? Object ?? [:]
                try data(progress).write(to:dir.appendingPathComponent(d.scoped("progress.json")),options:.atomic)
                try boundary("progress:"+tag)
                for k in portable {
                    if Store.perLanguage.contains(k) { prefs[d.scoped(k)] = settings?[k] }
                    else if let settings { prefs[k] = settings[k] }
                }
                for k in ["currentKey","pendingAnswer","lastShown","courseSnapshot"] { prefs[d.scoped(k)] = nil }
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
