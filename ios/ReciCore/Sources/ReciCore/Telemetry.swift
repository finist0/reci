import Foundation
#if canImport(Darwin)
import Darwin
#elseif canImport(Glibc)
import Glibc
#endif

// What the app does, summed since the last ping. `lock` holds the answers given on the lock
// screen, `answers` those given in the app.
public struct Counts: Codable, Equatable {
    public var cards = 0
    public var answers: [String: Int] = [:]
    public var opened: [String: Int] = [:]
    public var lock: [String: Int] = [:]
    // The decks of the catalogue whose file is gone, "id:reason".
    public var deaddecks: [String: Int] = [:]

    public init() {}

    init(cards: Int, answers: [String: Int], opened: [String: Int], lock: [String: Int] = [:], deaddecks: [String: Int] = [:]) {
        (self.cards, self.answers, self.opened, self.lock, self.deaddecks) = (cards, answers, opened, lock, deaddecks)
    }

    // A file written by an older version has no lock answers and no decks.
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        cards = try c.decodeIfPresent(Int.self, forKey: .cards) ?? 0
        answers = try c.decodeIfPresent([String: Int].self, forKey: .answers) ?? [:]
        opened = try c.decodeIfPresent([String: Int].self, forKey: .opened) ?? [:]
        lock = try c.decodeIfPresent([String: Int].self, forKey: .lock) ?? [:]
        deaddecks = try c.decodeIfPresent([String: Int].self, forKey: .deaddecks) ?? [:]
    }

    // What was counted while a ping was on its way stays for the next one.
    func minus(_ sent: Counts) -> Counts {
        let less = { (now: [String: Int], sent: [String: Int]) in
            now.reduce(into: [String: Int]()) { out, kv in
                let n = kv.value - (sent[kv.key] ?? 0)
                if n > 0 { out[kv.key] = n }
            }
        }
        return Counts(cards: max(0, cards - sent.cards), answers: less(answers, sent.answers), opened: less(opened, sent.opened),
                      lock: less(lock, sent.lock), deaddecks: less(deaddecks, sent.deaddecks))
    }
}

// The kinds of the app's widgets iOS reports on lock screens and on home screens.
public struct Widgets: Codable, Equatable {
    public static let kinds = ["card", "know", "dontknow"]
    public var lock: [String]
    public var home: [String]

    public init(lock: Set<String>, home: Set<String>) {
        self.lock = Self.kinds.filter(lock.contains)
        self.home = Self.kinds.filter(home.contains)
    }
}

// The daily ping, field for field what the server accepts (tests/telemetry.json).
public struct Ping: Codable, Equatable {
    public var id: String
    public var day: String
    public var platform: String
    public var app: String
    public var os: String
    public var locale: String
    public var cats: [String]
    public var mode: Int
    public var theme: Int
    public var latin: Bool
    public var lock: String
    public var learned: Int
    public var cards: Int?
    public var answers: [String: Int]?
    public var opened: [String: Int]?
    public var deck: String?
    public var ui: String?
    public var lockans: [String: Int]?
    public var widgets: Widgets?
    public var wallpaper: String?
    public var deaddecks: [String: Int]?
}

public struct CardInfo: Codable, Equatable {
    public var key: String
    public var word: String
    public var problem: String
    // A card of an imported deck has none of these three.
    public var latin: Bool?
    public var stress: Int?
    // Optional: messages queued on disk by an older version have none.
    public var deck: String?
    public var imported: ImportedInfo?

    public init(key: String, word: String, problem: String, latin: Bool, stress: Int, deck: String) {
        (self.key, self.word, self.problem, self.latin, self.stress, self.deck) = (key, word, problem, latin, stress, deck)
    }

    // The card of a report of an imported card: its note's source identity as the key, so that a
    // public deck's note can be found without the raw note, and only the parts left in.
    public init(key: String, word: String, problem: String, deck: String, source: String, type: String, raw: String?) {
        func part(_ s: String?) -> String? { s.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.flatMap { $0.isEmpty ? nil : $0 } }
        (self.key, self.word, self.problem) = (key.prefix(units: 120), word.prefix(units: 120), problem)
        imported = ImportedInfo(deck: part(deck), source: part(source), type: part(type), raw: part(raw))
    }
}

// What a report of an imported card tells of the deck: its name, the file or link it came from,
// the note type with the field of each role, the note as the deck holds it.
public struct ImportedInfo: Codable, Equatable {
    public var deck: String?, source: String?, type: String?, raw: String?
}

extension String {
    // At most n UTF-16 units, as the server counts, and no half of a surrogate pair at the cut.
    public func prefix(units n: Int) -> String {
        var units = Array(utf16.prefix(n))
        if let last = units.last, UTF16.isLeadSurrogate(last) { units.removeLast() }
        return String(decoding: units, as: UTF16.self)
    }
}

// A message to the developer: an error in a card ("card"), a crash report ("crash") or anything
// else ("app"). `env` says where the app runs; its values are text, which the queue on disk keeps
// as it was.
public struct Message: Codable, Equatable {
    public var id: String
    public var kind: String
    public var platform: String
    public var app: String
    public var os: String
    public var text: String?
    public var email: String?
    public var card: CardInfo?
    public var env: [String: String]?
    public var image: Picture?
    // The name of a waiting message's picture, kept apart from the queue; it never leaves the device.
    public var picture: String?
}

// The picture of a waiting message.
struct WaitingPicture: Codable {
    var name: String
    var image: Picture
    // Failed tries with the network up; absent until the first.
    var tries: Int?
}

// A picture for a message to the developer, such as a screenshot (data/Picture.kt): a JPEG in
// base64. The server takes up to 1 MB and only mails it on.
public struct Picture: Codable, Equatable {
    public static let maxSide = 1600
    public static let maxBytes = 700_000

    public var type = "image/jpeg"
    public var data: String

    public init(jpeg: Data) { data = jpeg.base64EncodedString() }

    // The size to scale w x h to: the longer side at most `max`, the shape kept.
    public static func fit(_ w: Int, _ h: Int, max: Int = maxSide) -> (Int, Int) {
        if w <= max && h <= max { return (w, h) }
        let s = Double(max) / Double(Swift.max(w, h))
        return (Swift.max(1, Int((Double(w) * s).rounded())), Swift.max(1, Int((Double(h) * s).rounded())))
    }
}

public enum Env {
    // The app settings that change how a card looks, under the names the other apps send them.
    public static func of(_ p: Prefs) -> [String: String] {
        [
            "mode": "\(p.cardMode)", "theme": "\(p.statTheme)", "latin": "\(p.latinFirst)", "both": "\(p.showBothScripts)",
            "stress": "\(p.accentMode)", "size": "\(p.wordSize)", "marks": "\(p.useMarks)", "review": "\(p.reviewKnown)",
            "speak": "\(p.autoSpeak)", "active": "\(p.activeSize)", "order": "\(p.order)",
            "lock": p.lockMode == 1 ? "wallpaper" : "widget", "deck": p.deck.words.isEmpty ? "" : p.deckId,
            "ui": ["ru","sr","en"].contains(p.uiLang) ? p.uiLang : "",
        ]
    }
}

// The report of the last crash, kept until the user sends it or says no. Only the first one
// waits: a crash that repeats says nothing new.
public struct CrashReport {
    public static let maxLength = 11000
    public let file: URL

    public init(dir: URL) {
        try? FileManager.default.removeItem(at:dir.appendingPathComponent("crash.txt"))
        file = dir.appendingPathComponent("crash-v2.txt")
    }

    public var pending: String? {
        (try? String(contentsOf: file, encoding: .utf8)).flatMap { $0.isEmpty ? nil : $0 }
    }

    public func keep(_ text: String) {
        guard pending == nil else { return }
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? Data(text.prefix(Self.maxLength).utf8).write(to: file, options: .atomic)
    }

    public func clear() {
        try? FileManager.default.removeItem(at: file)
    }
}

public struct TelemetryState: Codable {
    public var id = UUID().uuidString.lowercased()
    public var feedbackId = UUID().uuidString.lowercased()
    public var enabled = true
    public var noticeShown = false
    public var noticeClosed = false
    public var sentDay = ""
    public var triedAt: Double = 0
    public var counts = Counts()
    public var last: Ping? = nil
    public var email = ""
    public var queue: [Message] = []
    // The files of the catalogue already told to be gone, the last hundred.
    public var toldDecks: [String] = []

    public init() {}

    enum CodingKeys: String, CodingKey {
        case id, feedbackId, enabled, noticeShown, noticeClosed, sentDay, triedAt, counts, last, email, queue, toldDecks
    }

    public init(from decoder: Decoder) throws {
        let d = TelemetryState()
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(String.self, forKey: .id) ?? d.id
        feedbackId = try c.decodeIfPresent(String.self, forKey: .feedbackId) ?? d.feedbackId
        enabled = try c.decodeIfPresent(Bool.self, forKey: .enabled) ?? d.enabled
        noticeShown = try c.decodeIfPresent(Bool.self, forKey: .noticeShown) ?? d.noticeShown
        noticeClosed = try c.decodeIfPresent(Bool.self, forKey: .noticeClosed) ?? d.noticeClosed
        sentDay = try c.decodeIfPresent(String.self, forKey: .sentDay) ?? d.sentDay
        triedAt = try c.decodeIfPresent(Double.self, forKey: .triedAt) ?? d.triedAt
        counts = try c.decodeIfPresent(Counts.self, forKey: .counts) ?? d.counts
        last = try c.decodeIfPresent(Ping.self, forKey: .last)
        email = try c.decodeIfPresent(String.self, forKey: .email) ?? d.email
        queue = try c.decodeIfPresent([Message].self, forKey: .queue) ?? d.queue
        toldDecks = try c.decodeIfPresent([String].self, forKey: .toldDecks) ?? d.toldDecks
    }
}

// Anonymous daily statistics and messages to the developer, sent to the project's server. Kept in
// a file of its own, out of the progress file and out of the backup, so that a progress file or a
// restored install never carries the same id.
// On the main actor, so that the checks before a request and the changes after its answer
// cannot interleave with another call. The app and its widgets share the file, each with its own
// Telemetry: every change rereads the file under a lock, so neither undoes what the other wrote.
@MainActor
public final class Telemetry {
    public static let server = "https://reci.finist.workers.dev"
    // What post answers when the request could not be sent, or got no answer in time.
    nonisolated public static let noNetwork = -1
    nonisolated public static let timedOut = -2
    static let pictureTries = 3
    // The policy is in Russian and in Serbian; the English interface links the Russian one.
    nonisolated public static func privacyPage(_ lang: String) -> String { lang == "sr" ? "privacy-sr.html" : "privacy.html" }
    nonisolated public static var privacy: String { "https://finist0.github.io/reci/web/" + privacyPage(I18n.lang) }
    public static let licenses = "https://finist0.github.io/reci/web/licenses.html"
    static let retry: TimeInterval = 60 * 60

    public private(set) var state: TelemetryState
    public let file: URL
    // Answers an HTTP POST with its status, or -1 when there was no answer.
    public var post: @MainActor (String, Data) async -> Int
    public var now: () -> Date = Date.init
    public var calendar = Calendar.current

    public init(file: URL, post: @escaping @MainActor (String, Data) async -> Int) {
        self.file = file
        self.post = post
        state = TelemetryState()
        update { _ in }
    }

    // The picture of a waiting message, apart from the queue: the counts beside the queue are
    // written on every answer, by the widgets too, and a picture is up to a megabyte. One waits at
    // most.
    private var pictureFile: URL { file.deletingLastPathComponent().appendingPathComponent("telemetry-picture.json") }

    private func waiting(_ name: String?) -> WaitingPicture? {
        guard let name, let data = try? Data(contentsOf: pictureFile),
              let w = try? JSONDecoder().decode(WaitingPicture.self, from: data), w.name == name else { return nil }
        return w
    }

    private func waitingPicture(_ name: String?) -> Picture? { waiting(name)?.image }

    private func dropPicture(_ name: String?) {
        if name == nil || waitingPicture(name) != nil { try? FileManager.default.removeItem(at: pictureFile) }
    }

    private static func load(_ file: URL) -> TelemetryState? {
        (try? Data(contentsOf: file)).flatMap { try? JSONDecoder().decode(TelemetryState.self, from: $0) }
    }

    // Applies a change to the state as the file has it now and writes it back. The lock is held
    // only for this, never across a request: iOS ends an app that sleeps holding a file lock in
    // the App Group.
    @discardableResult
    private func update<T>(_ change: (inout TelemetryState) -> T) -> T {
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        let fd = open(file.path + ".lock", O_CREAT | O_RDWR, 0o644)
        if fd >= 0 { flock(fd, LOCK_EX) }
        defer {
            if fd >= 0 {
                flock(fd, LOCK_UN)
                close(fd)
            }
        }
        if let now = Self.load(file) { state = now }
        let result = change(&state)
        if let data = try? JSONEncoder().encode(state) { try? data.write(to: file, options: .atomic) }
        return result
    }

    // Takes up what the widgets wrote meanwhile, such as a ping they sent.
    public func reload() {
        if let now = Self.load(file) { state = now }
    }

    public func count(_ name: String, _ sub: String? = nil) {
        update { s in
            guard s.enabled else { return }
            switch (name, sub) {
            case ("cards", _): s.counts.cards += 1
            case ("answers", let k?): s.counts.answers[k, default: 0] += 1
            case ("opened", let k?): s.counts.opened[k, default: 0] += 1
            case ("lock", let k?): s.counts.lock[k, default: 0] += 1
            default: return
            }
        }
    }

    // The most counters of one kind the server takes in a ping.
    private static let counters = 20

    // A deck of the catalogue whose file is gone for everyone (Catalogue.gone): its id and the
    // reason go with the next ping, once for each file from one install. Whether they will.
    public func deadDeck(_ deck: String, _ reason: String, file: String) -> Bool {
        update { s in
            let key = deck + ":" + reason, counted = s.counts.deaddecks
            guard s.enabled, !s.toldDecks.contains(file), counted[key] != nil || counted.count < Self.counters else { return false }
            s.toldDecks = (s.toldDecks + [file]).suffix(100)
            s.counts.deaddecks[key, default: 0] += 1
            return true
        }
    }

    public func setEnabled(_ on: Bool) {
        update { s in
            s.enabled = on
            // Sums collected while statistics were off are never sent.
            if !on { s.counts = Counts() }
        }
    }

    public func markNoticeShown() {
        update { $0.noticeShown = true }
    }

    public func closeNotice() {
        update { $0.noticeClosed = true }
    }

    public func localDay(_ d: Date) -> String {
        let c = calendar.dateComponents([.year, .month, .day], from: d)
        return String(format: "%04d-%02d-%02d", c.year!, c.month!, c.day!)
    }

    private static func matches(_ s: String, _ pattern: String) -> Bool {
        s.range(of: pattern, options: .regularExpression) != nil
    }

    // How long ago the Card Wallpaper action last drew a card, coarse enough to tell nothing else.
    public static func wallpaper(drawn: Date?, now: Date) -> String {
        guard let drawn else { return "never" }
        let ago = now.timeIntervalSince(drawn)
        return ago < 48 * 3600 ? "48h" : ago < 7 * 86400 ? "week" : "older"
    }

    public func ping(day: String, app: String, os: String, locale: String, prefs: Prefs, learned: Int, counts: Counts? = nil,
                     widgets: Widgets? = nil, wallpaper: String? = nil) -> Ping {
        let c = counts ?? state.counts
        return Ping(
            id: state.id, day: day, platform: "ios", app: app, os: os,
            locale: Self.matches(locale, #"^[\w-]{1,40}$"#) ? locale : "other",
            cats: Array(prefs.categories.filter { Labels.category($0) != $0 }.sorted().prefix(100)),
            mode: prefs.cardMode, theme: prefs.statTheme, latin: prefs.latinFirst,
            lock: prefs.lockMode == 1 ? "wallpaper" : "widget", learned: learned,
            cards: c.cards > 0 ? c.cards : nil, answers: c.answers.isEmpty ? nil : c.answers,
            opened: c.opened.isEmpty ? nil : c.opened, deck: prefs.deck.words.isEmpty ? "" : prefs.deckId, ui: ["ru","sr","en"].contains(prefs.uiLang) ? prefs.uiLang : "",
            lockans: c.lock.isEmpty ? nil : c.lock, widgets: widgets, wallpaper: wallpaper,
            deaddecks: c.deaddecks.isEmpty ? nil : c.deaddecks
        )
    }

    private var sending = false

    // Sends today's ping once: when statistics are on, the notice about them has been shown and
    // nothing went out today. A failed attempt is retried an hour later at the earliest. The time
    // of the attempt is written before the request, so that the app and a widget, each with its
    // own Telemetry, do not both send. `widgets` is asked only when the ping goes.
    @discardableResult
    public func sendPing(app: String, os: String, locale: String, prefs: Prefs, learned: Int,
                         widgets: () async -> Widgets? = { nil }, wallpaper: String? = nil) async -> Bool {
        let t = now()
        let day = localDay(t)
        if sending { return false }
        let due = update { s -> Bool in
            if !s.enabled || !s.noticeShown || s.sentDay == day { return false }
            if t.timeIntervalSince1970 - s.triedAt < Self.retry { return false }
            s.triedAt = t.timeIntervalSince1970
            return true
        }
        guard due else { return false }
        sending = true
        defer { sending = false }
        let placed = await widgets()
        let sent = state.counts
        let p = ping(day: day, app: app, os: os, locale: locale, prefs: prefs, learned: learned, counts: sent,
                     widgets: placed, wallpaper: wallpaper)
        guard let body = try? JSONEncoder().encode(p) else { return false }
        let status = await post(Self.server + "/ping", body)
        // A rejected ping would be rejected again: drop it with the sums, as if it was sent.
        guard (200..<300).contains(status) || status == 400 || status == 413 else { return false }
        update { s in
            s.sentDay = day
            s.counts = s.counts.minus(sent)
            // A forget that finished meanwhile gave the install a new id.
            if (200..<300).contains(status) && p.id == s.id { s.last = p }
        }
        return (200..<300).contains(status)
    }

    // The server's check, so that a mistyped address is caught before the message is queued.
    public static func isEmail(_ s: String) -> Bool {
        matches(s, #"^[^\s@<>"]{1,64}@[^\s@<>"]{1,128}\.[^\s@<>"]{2,32}$"#)
    }

    private var flushing: Task<Void, Never>?
    private var forgetting: Task<Bool, Never>?

    // Sends the waiting messages in order. One that the server rejects is dropped; one that hit a
    // limit or no network waits for the next try. A call during a running flush waits for it and
    // then sends what is still waiting. A forget on its way is let finish first: it drops the
    // messages that carry the old id.
    public func flush() async {
        // Either may start while the other is awaited, so both are checked again each time.
        while true {
            if let f = forgetting {
                _ = await f.value
            } else if let running = flushing {
                await running.value
            } else {
                break
            }
        }
        guard !state.queue.isEmpty else { return }
        let task = Task {
            await drain()
            flushing = nil
        }
        flushing = task
        await task.value
    }

    // A message with a picture that does not get through waits without holding up the ones behind
    // it: a slow uplink or a proxy may never pass a big body. After pictureTries such failures with
    // the network up (a timeout or an error from the server other than its limit) the text goes alone.
    private func drain() async {
        var i = 0
        while i < state.queue.count {
            let m = state.queue[i]
            let picture = waiting(m.picture)
            var out = m
            out.picture = nil
            out.image = picture?.image
            guard let body = try? JSONEncoder().encode(out) else { return }
            let status = await post(Self.server + "/feedback", body)
            let failed = status < 0 || status == 429 || status >= 500
            guard var picture else {
                if failed { return }
                update { s in if let k = s.queue.firstIndex(of: m) { s.queue.remove(at: k) } }
                // No picture of its own waits: the one on file, if any, belongs to a later message.
                continue
            }
            // The server's own limit on messages is no fault of the picture.
            let tries = (picture.tries ?? 0) + (status == Self.noNetwork || status == 429 ? 0 : 1)
            picture.tries = tries
            // A server from before pictures refuses the field: the text goes alone.
            let drop = failed ? tries >= Self.pictureTries : status == 400 || status == 413
            update { s in
                guard let k = s.queue.firstIndex(of: m) else { return }
                if drop { s.queue[k].picture = nil } else if !failed { s.queue.remove(at: k) }
            }
            if failed && !drop {
                i += 1
                // A newer message may have brought its own picture during the upload: that one stays.
                if waiting(m.picture) != nil, let data = try? JSONEncoder().encode(picture) {
                    try? data.write(to: pictureFile, options: .atomic)
                }
            } else {
                dropPicture(m.picture)
            }
        }
    }

    // Asks the server to delete what this install sent: the statistics by its id and the messages
    // by theirs. On success the install starts afresh with new ids, so what it sends later is not
    // tied to what was deleted, and the messages still waiting are dropped. A running flush is let
    // finish first, and a flush started meanwhile waits, so that no message goes out after the
    // deletion.
    @discardableResult
    public func forget() async -> Bool {
        if let f = forgetting { return await f.value }
        let task = Task {
            let ok = await forgetNow()
            forgetting = nil
            return ok
        }
        forgetting = task
        return await task.value
    }

    private func forgetNow() async -> Bool {
        while let running = flushing { await running.value }
        guard let body = try? JSONEncoder().encode(["id": state.id, "feedbackId": state.feedbackId]) else { return false }
        guard (200..<300).contains(await post(Self.server + "/forget", body)) else { return false }
        update { s in
            s.id = UUID().uuidString.lowercased()
            s.feedbackId = UUID().uuidString.lowercased()
            s.queue = []
            s.last = nil
            s.email = ""
            s.counts = Counts()
        }
        dropPicture(nil)
        return true
    }

    // The server refuses control characters; pasted text and decks may carry some. Line breaks and
    // tabs stay.
    nonisolated static func withoutControls(_ text: String) -> String {
        String(String.UnicodeScalarView(text.unicodeScalars.filter {
            !(0...8 ~= $0.value || $0.value == 0x0B || $0.value == 0x0C || 0x0E...0x1F ~= $0.value || $0.value == 0x7F)
        }))
    }

    // Queues a message and tries to send it; true when it went out at once. It carries its own
    // id, so that it cannot be tied to the statistics of the same install. A crash report carries
    // no email and leaves the remembered one alone.
    @discardableResult
    public func sendFeedback(kind: String, text: String, card: CardInfo?, email: String, app: String, os: String,
                             env: [String: String]? = nil, image: Picture? = nil) async -> Bool {
        let email = kind == "crash" ? "" : email
        let clean = Self.withoutControls(text)
        // The headword, the key and the parts of an imported card come from the deck.
        var card = card
        if var c = card, let imported = c.imported {
            c.key = Self.withoutControls(c.key)
            c.word = Self.withoutControls(c.word)
            c.imported = ImportedInfo(deck: imported.deck.map(Self.withoutControls), source: imported.source.map(Self.withoutControls),
                                      type: imported.type.map(Self.withoutControls), raw: imported.raw.map(Self.withoutControls))
            card = c
        }
        // A picture that cannot be stored is left out: the text still goes.
        var name: String?
        if let image {
            let n = UUID().uuidString
            if let data = try? JSONEncoder().encode(WaitingPicture(name: n, image: image)),
               (try? data.write(to: pictureFile, options: .atomic)) != nil { name = n }
        }
        let m = update { s -> Message in
            if kind != "crash" { s.email = email }
            let m = Message(
                id: s.feedbackId, kind: kind, platform: "ios", app: app, os: os,
                text: clean.isEmpty ? nil : clean, email: email.isEmpty ? nil : email, card: card, env: env, picture: name
            )
            s.queue.append(m)
            return m
        }
        await flush()
        return !state.queue.contains(m)
    }
}
