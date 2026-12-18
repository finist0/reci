import Foundation

// A patch from the dictionary built into a release to the current one (data/scripts/build_patches.py).
public struct DictPatch: Decodable {
    public var format: Int
    public var base: String
    public var words: [Word]
    public var removed: [String]
    public var grammar: [GrammarTopic]?

    public init(base: String, words: [Word] = [], removed: [String] = [], grammar: [GrammarTopic]? = nil) {
        (self.format, self.base, self.words, self.removed, self.grammar) = (1, base, words, removed, grammar)
    }

    // The id build_patches.py gives a dictionary: a hash of the cards of a deck, a newline and its
    // reference, nothing for a deck without one.
    public static func baseId(words: Data, grammar: Data) -> String {
        var s = SHA256()
        s.update(words)
        s.update(Data([0x0A]))
        s.update(grammar)
        return String(s.finish().prefix(32))
    }

    // The built-in cards with the patch on top, in the order the build sorts them.
    public func apply(to base: [Word]) -> [Word] {
        var byKey = Dictionary(base.map { ($0.key, $0) }, uniquingKeysWith: { first, _ in first })
        for k in removed { byKey[k] = nil }
        for w in words { byKey[w.key] = w }
        return byKey.values.sorted { $0.rank != $1.rank ? $0.rank < $1.rank : $0.key.unicodeScalars.lexicographicallyPrecedes($1.key.unicodeScalars) }
    }

    public static func read(_ file: URL, base: String, deck: Deck) -> DictPatch? {
        (try? Data(contentsOf: file)).flatMap { parse($0, base: base, deck: deck) }
    }

    // The cards of a patch are cards of its deck: the deck tells which field of an example is
    // its text and which its translation.
    public static func parse(_ data: Data, base: String, deck: Deck) -> DictPatch? {
        let dec = JSONDecoder()
        dec.userInfo[Deck.userInfoKey] = deck
        guard let p = try? dec.decode(DictPatch.self, from: data), p.format == 1, p.base == base,
              !p.words.contains(where: { $0.key.isEmpty }) else { return nil }
        return p
    }
}

// The files of a deck as the app carries them: its cards and its reference, by their names in
// decks.json. resource reads one of them (from the app's bundle, or the assets in tests).
public enum DeckFiles {
    private static func reference(_ deck: Deck, _ resource: (String) -> Data?) -> Data? {
        deck.grammar.isEmpty ? nil : resource(deck.grammar)
    }

    // The cards and the reference of a deck, with its patch on top. A deck has only its own
    // reference, and one a patch brings replaces it or switches one on.
    public static func load(_ deck: Deck, patch: DictPatch?, resource: (String) -> Data?) -> (words: [Word], topics: [GrammarTopic]) {
        let words = resource(deck.words).flatMap { try? Word.decode($0, deck: deck) } ?? []
        let topics = reference(deck, resource).flatMap { try? JSONDecoder().decode([GrammarTopic].self, from: $0) } ?? []
        guard let patch else { return (words, topics) }
        return (patch.apply(to: words), patch.grammar ?? topics)
    }

    // The id build_patches.py gives the dictionary of a deck. Hashing it takes a while, so it is
    // never called on the main actor.
    public static func baseId(_ deck: Deck, resource: (String) -> Data?) -> String {
        DictPatch.baseId(words: resource(deck.words) ?? Data(), grammar: reference(deck, resource) ?? Data())
    }
}

struct DictState: Codable {
    var base = ""
    var baseOf = ""
    var patchSha = ""
    var patchOf = ""
    var checkedDay = ""
    var triedAt: Double = 0
    // The hash of the word index kept with the patch; nil in a state kept before there were
    // indexes.
    var indexSha: String?
}

// Card fixes without a new release: once a day the app fetches the patch made for the dictionary
// of the deck in use, keeps it and applies it on top of that dictionary. Each deck has its own
// patch and its own day; the first deck keeps the file names it had before there were others
// (Deck.ownScoped). Requests are awaited, never waited for: until a patch is complete and
// checked, the cards come from what the app has.
//
// Patches bring the word index: the index of the patched cards (WordIndex), which the manifest
// names with the patch, is fetched and kept with it, so that a tap looks the patched cards up as
// quickly as the built-in ones. It is taken with its patch or not at all: a patch whose index did
// not come is looked up in its cards, as before there were indexes, and a new patch without one
// drops the old one.
@MainActor
public final class DictUpdate {
    public static let site = "https://finist0.github.io/reci/dict/"
    public nonisolated static let maxSize = 16 * 1024 * 1024
    static let retry: TimeInterval = 60 * 60

    // What a check found: a new patch, a patch taken back, or nothing new.
    public enum Result: Equatable {
        case none
        case patch
        case builtIn
    }

    // Where the patch kept for a deck is and the dictionary it is for, so that it can be read
    // off the main actor.
    public struct Kept: Sendable {
        public let file: URL
        public let base: String
        public let deck: Deck
        // The word index kept with the patch and its hash, nil when it came without one.
        public var index: URL? = nil
        public var indexId: String? = nil

        public func read() -> DictPatch? { DictPatch.read(file, base: base, deck: deck) }
        public func readIndex() -> String? { index.flatMap { try? String(contentsOf: $0, encoding: .utf8) } }
    }

    // The state of one deck. A check of one deck neither waits for nor blocks that of another.
    private final class Slot {
        var state: DictState
        var checking = false
        init(_ state: DictState) { self.state = state }
    }

    let dir: URL
    // Tells one install from another: a patch kept for one is never applied to the next.
    let install: String
    private var slots: [String: Slot] = [:]
    // A check of some deck is under way: it writes the state of that deck when it ends.
    public var checking: Bool { slots.values.contains { $0.checking } }
    // The body of a 200 answer, or nil on anything else.
    public var get: @MainActor (String) async -> Data?
    public var now: () -> Date = Date.init
    public var calendar = Calendar.current

    public init(dir: URL, install: String, get: @escaping @MainActor (String) async -> Data?) {
        self.dir = dir
        self.install = install
        self.get = get
    }

    private func stateFile(_ deck: Deck) -> URL { dir.appendingPathComponent(deck.ownScoped("state.json")) }
    private func patchFile(_ deck: Deck) -> URL { dir.appendingPathComponent(deck.ownScoped("patch.json")) }
    // By its hash: a new index never overwrites the one the kept patch goes with.
    private func indexFile(_ deck: Deck, _ sha: String) -> URL { dir.appendingPathComponent(deck.ownScoped("index-" + String(sha.prefix(16)) + ".txt")) }

    private func slot(_ deck: Deck) -> Slot {
        if let s = slots[deck.id] { return s }
        let state = (try? Data(contentsOf: stateFile(deck))).flatMap { try? JSONDecoder().decode(DictState.self, from: $0) }
        let s = Slot(state ?? DictState())
        slots[deck.id] = s
        return s
    }

    private func save(_ deck: Deck) {
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        if let data = try? JSONEncoder().encode(slot(deck).state) { try? data.write(to: stateFile(deck), options: .atomic) }
    }

    public func kept(_ deck: Deck) -> Kept? {
        let state = slot(deck).state
        guard state.patchOf == install, !state.patchSha.isEmpty else { return nil }
        let sha = state.indexSha.flatMap { $0.isEmpty ? nil : $0 }
        return Kept(file: patchFile(deck), base: state.base, deck: deck, index: sha.map { indexFile(deck, $0) }, indexId: sha)
    }

    // Which dictionary the cards of the deck come from, for reports.
    public func describe(_ deck: Deck) -> String { kept(deck) == nil ? "built-in" : "patch " + slot(deck).state.patchSha.prefix(8) }

    // The patch kept for the deck in this install, or nil. Reads only the small patch file.
    public func stored(_ deck: Deck) -> DictPatch? { kept(deck)?.read() }

    private func day(_ d: Date) -> String {
        let c = calendar.dateComponents([.year, .month, .day], from: d)
        return "\(c.year!)-\(c.month!)-\(c.day!)"
    }

    // Looks for a new patch of the deck once a local day; a failed look is tried again an hour
    // later at the earliest. `baseId` hashes the deck's built-in dictionary, off the main actor,
    // once per install.
    public func check(_ deck: Deck, baseId: @escaping @Sendable () async -> String) async -> Result {
        let s = slot(deck)
        let t = now()
        if s.checking || s.state.checkedDay == day(t) || t.timeIntervalSince1970 - s.state.triedAt < Self.retry { return .none }
        s.checking = true
        defer { s.checking = false }
        s.state.triedAt = t.timeIntervalSince1970
        save(deck)
        if s.state.baseOf != install {
            s.state.base = await baseId()
            s.state.baseOf = install
            save(deck)
        }
        guard let result = await fetch(deck, s) else { return .none }
        s.state.checkedDay = day(t)
        save(deck)
        return result
    }

    // Fetches the word index a manifest entry names with a patch: its hash if it came whole and is
    // an index of the deck, kept in its file, else nil.
    private func fetchIndex(_ entry: [String: Any]?, _ deck: Deck) async -> String? {
        guard let entry, let sha = entry["sha256"] as? String, sha.count == 64, let name = entry["file"] as? String,
              name.range(of: #"\Aindex-[A-Za-z0-9._-]+\.txt\z"#, options: .regularExpression) != nil else { return nil }
        let file = indexFile(deck, sha)
        if await Task.detached(operation: { (try? Data(contentsOf: file)).map(SHA256.hex) }).value == sha { return sha }
        guard let data = await get(Self.site + name), data.count <= Self.maxSize,
              await Task.detached(operation: {
                  SHA256.hex(data) == sha && String(data: data, encoding: .utf8).flatMap { WordIndex.read($0, deck: deck) } != nil
              }).value else { return nil }
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return (try? data.write(to: file, options: .atomic)) != nil ? sha : nil
    }

    // Deletes the index files of the deck but the one kept.
    private func dropIndexes(_ deck: Deck, keep: String?) {
        let prefix = deck.ownScoped("index-")
        let kept = keep.map { indexFile(deck, $0).lastPathComponent }
        for name in (try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? [] where name.hasPrefix(prefix) && name != kept {
            try? FileManager.default.removeItem(at: dir.appendingPathComponent(name))
        }
    }

    private func fetch(_ deck: Deck, _ s: Slot) async -> Result? {
        let base = s.state.base
        let file = patchFile(deck)
        guard let m = await get(Self.site + "manifest.json"),
              let manifest = try? JSONSerialization.jsonObject(with: m) as? [String: Any] else { return nil }
        guard let entry = (manifest["patches"] as? [String: Any])?[base] as? [String: Any] else {
            // The manifest no longer has a patch for this dictionary: back to the built-in one.
            guard s.state.patchOf == install, !s.state.patchSha.isEmpty else { return Result.none }
            try? FileManager.default.removeItem(at: file)
            s.state.patchSha = ""
            s.state.patchOf = ""
            s.state.indexSha = nil
            dropIndexes(deck, keep: nil)
            return .builtIn
        }
        let sha = entry["sha256"] as? String ?? ""
        let indexEntry = entry["index"] as? [String: Any]
        if sha == s.state.patchSha, s.state.patchOf == install,
           await Task.detached(operation: { (try? Data(contentsOf: file)).map(SHA256.hex) }).value == sha {
            // The same patch: its index, if the manifest names one the deck has not got yet.
            if let want = indexEntry?["sha256"] as? String, want != s.state.indexSha, let got = await fetchIndex(indexEntry, deck) {
                s.state.indexSha = got
                save(deck)
                dropIndexes(deck, keep: got)
            }
            return Result.none
        }
        guard let name = entry["file"] as? String, name.range(of: #"\A[A-Za-z0-9._-]+\.json\z"#, options: .regularExpression) != nil,
              let data = await get(Self.site + name), data.count <= Self.maxSize,
              await Task.detached(operation: { SHA256.hex(data) == sha && DictPatch.parse(data, base: base, deck: deck) != nil }).value
        else { return nil }
        // Fetched before the patch is kept, and named in one write with it.
        let index = await fetchIndex(indexEntry, deck)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        guard (try? data.write(to: file, options: .atomic)) != nil else { return nil }
        s.state.patchSha = sha
        s.state.patchOf = install
        s.state.indexSha = index
        save(deck)
        dropIndexes(deck, keep: index)
        return .patch
    }
}
