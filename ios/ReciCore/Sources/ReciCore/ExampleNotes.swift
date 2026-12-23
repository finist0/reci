import Foundation

// Notes on the examples of a card: why a sentence is built the way it is
// (data/scripts/build_example_notes.py). The app does not carry them: the site serves them next
// to the dictionary patches, in small files by card key (shards) with an index of every note.
// The index, fetched once a day and kept, tells which examples have a note before anything else
// is fetched; a shard is fetched when a note in it is asked for, and kept while the index names
// its hash. A note belongs to its sentence, whatever its place on the card: an example a patch
// rewords has none until it is written again. tests/example-notes.json keeps this in step with
// the build and the other apps.
public enum ExampleNotes {
    // Stress and length marks do not make another sentence.
    private static let dropped: Set<Unicode.Scalar> = ["\u{300}", "\u{301}", "\u{302}", "\u{304}", "\u{30F}", "\u{311}", "[", "]", "{", "}"]

    public struct Index: Equatable, Sendable {
        public let shards: [String: String]
        public let ids: Set<String>
    }

    // The notes of a shard by card key: the sentence and the note on it.
    public struct Shard: Sendable {
        public let notes: [String: [(sentence: String, note: String)]]
    }

    public static func normalize(_ sentence: String) -> String {
        var bare = String.UnicodeScalarView()
        bare.append(contentsOf: sentence.decomposedStringWithCanonicalMapping.unicodeScalars.filter { !dropped.contains($0) })
        return String(bare).precomposedStringWithCanonicalMapping
    }

    // 32-bit FNV-1a of the UTF-8 bytes, as the build computes it.
    public static func fnv(_ text: String) -> String {
        var h: UInt32 = 0x811C_9DC5
        for b in text.utf8 { h = (h ^ UInt32(b)) &* 0x0100_0193 }
        let hex = String(h, radix: 16)
        return String(repeating: "0", count: 8 - hex.count) + hex
    }

    public static func id(key: String, sentence: String) -> String { fnv(key + "\n" + normalize(sentence)) }

    public static func shard(_ key: String) -> String { String(fnv(key).prefix(2)) }

    public static func parseIndex(_ data: Data) -> Index? {
        guard let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any], o["format"] as? Int == 1,
              let shards = o["shards"] as? [String: String], let ids = o["ids"] as? [String] else { return nil }
        return Index(shards: shards, ids: Set(ids))
    }

    // The sentence of a note is in the field of the language learned, as on the cards.
    public static func parseShard(_ data: Data, target: String) -> Shard? {
        guard let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any], o["format"] as? Int == 1,
              let notes = o["notes"] as? [String: [[String: Any]]] else { return nil }
        var out: [String: [(sentence: String, note: String)]] = [:]
        for (key, list) in notes {
            var pairs: [(sentence: String, note: String)] = []
            for n in list {
                guard let sentence = n[target] as? String, let note = n["note"] as? String else { return nil }
                pairs.append((sentence, note))
            }
            out[key] = pairs
        }
        return Shard(notes: out)
    }

    public static func find(_ shard: Shard, key: String, sentence: String) -> String? {
        let bare = normalize(sentence)
        return shard.notes[key]?.first { normalize($0.sentence) == bare }?.note
    }
}

struct ExampleNotesState: Codable {
    var checked: Double = 0
    var triedAt: Double = 0
}

// The notes of every deck the app has asked about: the index kept for each, read once, and the
// shards on disk. Requests are awaited, never waited for.
@MainActor
public final class ExampleNotesStore {
    static let retry: TimeInterval = 60 * 60
    nonisolated static let maxSize = 4 * 1024 * 1024

    let dir: URL
    private var indexes: [String: ExampleNotes.Index] = [:]
    // The checks running, by deck.
    private var checking: [String: Task<Bool, Never>] = [:]
    // The body of a 200 answer, or nil on anything else.
    public var get: @MainActor (String) async -> Data?
    public var now: () -> Date = Date.init
    public var calendar = Calendar.current

    public init(dir: URL, get: @escaping @MainActor (String) async -> Data?) {
        self.dir = dir
        self.get = get
    }

    private func url(_ deck: Deck, _ name: String) -> String { DictUpdate.site + "notes/" + deck.id + "/" + name }

    private func file(_ deck: Deck, _ name: String) -> URL { dir.appendingPathComponent(deck.id).appendingPathComponent(name) }

    private func state(_ deck: Deck) -> ExampleNotesState {
        (try? Data(contentsOf: file(deck, "state.json"))).flatMap { try? JSONDecoder().decode(ExampleNotesState.self, from: $0) } ?? ExampleNotesState()
    }

    @discardableResult
    private func keep(_ file: URL, _ data: Data) -> Bool {
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        return (try? data.write(to: file, options: .atomic)) != nil
    }

    private func save(_ deck: Deck, _ s: ExampleNotesState) {
        if let data = try? JSONEncoder().encode(s) { keep(file(deck, "state.json"), data) }
    }

    // Whether the example has a note, by the index kept for the deck: false until check() has
    // read it.
    public func has(_ deck: Deck, key: String, sentence: String) -> Bool {
        indexes[deck.id]?.ids.contains(ExampleNotes.id(key: key, sentence: sentence)) == true
    }

    // Reads the index kept for the deck and, once a local day, fetches the site's; a failed fetch
    // is tried again an hour later at the earliest. True when has() may answer otherwise than
    // before; a call made while a check runs gets the answer of that check.
    @discardableResult
    public func check(_ deck: Deck) async -> Bool {
        if let running = checking[deck.id] { return await running.value }
        let t = now()
        let s = state(deck)
        let due = !(s.checked > 0 && calendar.isDate(t, inSameDayAs: Date(timeIntervalSince1970: s.checked)))
            && t.timeIntervalSince1970 - s.triedAt >= Self.retry
        if !due && indexes[deck.id] != nil { return false }
        // A task of its own: the card that asked may be gone before the answer comes.
        let task = Task { await read(deck, due: due, at: t.timeIntervalSince1970, s) }
        checking[deck.id] = task
        defer { checking[deck.id] = nil }
        return await task.value
    }

    private func read(_ deck: Deck, due: Bool, at t: Double, _ state: ExampleNotesState) async -> Bool {
        var s = state
        let before = indexes[deck.id]
        if before == nil {
            let f = file(deck, "index.json")
            indexes[deck.id] = await Task.detached { (try? Data(contentsOf: f)).flatMap(ExampleNotes.parseIndex) }.value
        }
        if due {
            s.triedAt = t
            save(deck, s)
            if await fetchIndex(deck) {
                s.checked = t
                save(deck, s)
            }
        }
        return indexes[deck.id] != before
    }

    // Whether the site's index came whole; kept, and read when it differs from the one kept.
    private func fetchIndex(_ deck: Deck) async -> Bool {
        guard let data = await get(url(deck, "index.json")), data.count <= Self.maxSize else { return false }
        let f = file(deck, "index.json")
        if indexes[deck.id] != nil, (try? Data(contentsOf: f)) == data { return true }
        guard let index = ExampleNotes.parseIndex(data), keep(f, data) else { return false }
        indexes[deck.id] = index
        return true
    }

    // The note on an example, from the shard kept if the index names its hash, else from the
    // site; nil when it did not come, and when the example has none, or none any more by an index
    // read anew here: has() tells which. The site may have published other notes since the index
    // was read, and its shard is then not the one the index names: the index is read once more,
    // whenever it was read last.
    public func note(_ deck: Deck, key: String, sentence: String) async -> String? {
        let name = ExampleNotes.shard(key) + ".json"
        guard let sha = named(deck, key, sentence) else { return nil }
        let f = file(deck, name)
        let kept = await Task.detached { (try? Data(contentsOf: f)).flatMap { SHA256.hex($0) == sha ? $0 : nil } }.value
        if let kept { return Self.text(kept, deck, key, sentence) }
        var came = await get(url(deck, name))
        if came.map(SHA256.hex) != sha {
            guard await fetchIndex(deck), let newer = named(deck, key, sentence), newer != sha else { return nil }
            if came.map(SHA256.hex) != newer { came = await get(url(deck, name)) }
            if came.map(SHA256.hex) != newer { return nil }
        }
        guard let data = came, data.count <= Self.maxSize else { return nil }
        keep(f, data)
        return Self.text(data, deck, key, sentence)
    }

    // The hash the index names for the shard with the note on an example, or nil when it has none.
    private func named(_ deck: Deck, _ key: String, _ sentence: String) -> String? {
        has(deck, key: key, sentence: sentence) ? indexes[deck.id]?.shards[ExampleNotes.shard(key)] : nil
    }

    private static func text(_ shard: Data, _ deck: Deck, _ key: String, _ sentence: String) -> String? {
        ExampleNotes.parseShard(shard, target: deck.target).flatMap { ExampleNotes.find($0, key: key, sentence: sentence) }
    }
}
