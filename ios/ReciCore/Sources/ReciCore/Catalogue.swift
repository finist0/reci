import Foundation

// A deck of the catalogue. No licence is one its author does not state; no `file`, a deck the app
// may not download.
public struct CatalogueDeck: Equatable, Identifiable {
    public let id: String, learn: String, from: String, title: String, author: String, licence: String?
    public let kind: String?, level: String?, about: [String: String], cards: Int?, size: Int?
    public let page: String, file: String?, sha256: String?, fields: [String: String]?

    // Where the deck comes from; the library keeps it with the deck imported.
    public var source: String { file ?? page }
    public var pair: LanguagePair { LanguagePair(learned: learn, translation: from) }
}

// The catalogue of Anki decks made by others: dict/catalogue.json on the site, so a deck comes or
// goes without a new version of the app. It is fetched when the user opens the catalogue and at no
// other time. The counterpart of web/v219/catalogue.js and data/Catalogue.kt; tests/catalogue.json
// keeps them in step.
//
// A deck with a "file" is downloaded by the app from its author's address. One without it is taken
// by hand from its page: AnkiWeb lets browsers and approved clients in and nobody else.
public enum Catalogue {
    public static let problems = [("load", "Не скачивается"), ("parse", "Не читается"), ("dead", "Ссылка не работает"), ("other", "Другое")]
    public static let kinds = ["vocabulary": "Слова", "phrases": "Фразы", "grammar": "Грамматика", "course": "Курс", "sentences": "Предложения"]
    // The longest link and comment a message takes: with the lines around them it stays under the
    // server's 4000 characters.
    public static let longest = 1000
    private static let roles: Set<String> = ["word", "meaning", "example", "exampleTranslation", "note"]
    private static let hosts: Set<String> = ["raw.githubusercontent.com", "github.com"]
    private static let sizeLimit = 64 * 1024 * 1024

    private static func link(_ text: String) -> URLComponents? {
        guard let c = URLComponents(string: text), c.url != nil, c.scheme?.lowercased() == "https", c.host?.isEmpty == false,
              c.user == nil, c.password == nil, c.port == nil else { return nil }
        return c
    }

    private static func allowed(_ file: String) -> Bool {
        guard let c = link(file) else { return false }
        return hosts.contains(c.host!.lowercased()) && c.query == nil && c.fragment == nil
    }

    private struct Bad: Error {}

    // Nil for an entry this version cannot use.
    private static func deck(_ o: [String: Any]) -> CatalogueDeck? {
        func text(_ from: [String: Any], _ key: String, _ max: Int, _ pattern: String? = nil) throws -> String {
            guard let s = from[key] as? String, !s.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, s.utf16.count <= max,
                  pattern.map({ s.range(of: "^(?:" + $0 + ")\\z", options: .regularExpression) != nil }) ?? true else { throw Bad() }
            return s
        }
        func number(_ key: String) throws -> Int {
            guard let n = o[key] as? Int, n > 0 else { throw Bad() }
            return n
        }
        // A field that is there must be right; one left out is nil.
        func optional<T>(_ key: String, _ read: () throws -> T) throws -> T? { o[key] == nil ? nil : try read() }
        do {
            guard let about = o["about"] as? [String: Any] else { throw Bad() }
            let fields = try optional("fields") { () -> [String: String] in
                guard let f = o["fields"] as? [String: Any], f["word"] != nil, f["meaning"] != nil, roles.isSuperset(of: f.keys) else { throw Bad() }
                return try f.keys.reduce(into: [:]) { $0[$1] = try text(f, $1, 256) }
            }
            let file = try optional("file") { () -> String in
                let s = try text(o, "file", .max)
                guard allowed(s) else { throw Bad() }
                return s
            }
            let size = try optional("size") { try number("size") }
            if file != nil { guard let size, size <= sizeLimit else { throw Bad() } }
            let page = try text(o, "page", .max)
            guard link(page) != nil else { throw Bad() }
            return CatalogueDeck(
                id: try text(o, "id", 28, "[a-z0-9-]+"), learn: try text(o, "learn", 3, "[a-z]{2,3}"), from: try text(o, "from", 3, "[a-z]{2,3}"),
                title: try text(o, "title", 256), author: try text(o, "author", 256),
                licence: o["licence"] is NSNull ? nil : try text(o, "licence", 256),
                kind: o["kind"] as? String, level: try optional("level") { try text(o, "level", 40) },
                about: try ["ru", "sr", "en"].reduce(into: [:]) { $0[$1] = try text(about, $1, 1000) },
                cards: try optional("cards") { try number("cards") }, size: size, page: page, file: file,
                sha256: file == nil ? nil : try text(o, "sha256", 64, "[0-9a-f]{64}"), fields: fields)
        } catch { return nil }
    }

    // The decks, or nil for a file this version cannot read. A bad entry goes alone.
    public static func parse(_ data: Data) -> [CatalogueDeck]? {
        guard let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              o["format"] as? Int == 1, let entries = o["decks"] as? [Any] else { return nil }
        var ids = Set<String>()
        return entries.compactMap { ($0 as? [String: Any]).flatMap(deck) }.filter { ids.insert($0.id).inserted }
    }

    // The deck of the catalogue an import is of: by the id kept with its job, or by the address it
    // came from when it has none. Two decks may share the address of a page.
    public static func known(_ decks: [CatalogueDeck], _ address: String?, id: String? = nil) -> CatalogueDeck? {
        decks.first { id != nil ? $0.id == id : $0.source == address }
    }

    // The link to begin with when an imported deck may be offered for the catalogue, "" for one
    // taken from a file. Nil for a deck of the catalogue and for a list made in the app, which has
    // no origin.
    public static func own(_ decks: [CatalogueDeck], _ origin: String?) -> String? {
        guard let origin, !origin.isEmpty, known(decks, origin) == nil else { return nil }
        return link(origin)?.string ?? ""
    }

    // The pairs that have decks with their number: the user's own first, then those of the language
    // they learn, then the rest by their codes.
    public static func pairs(_ decks: [LanguagePair], learn: String, from: String) -> [(pair: LanguagePair, count: Int)] {
        func order(_ p: LanguagePair) -> (Int, String) {
            (p.learned != learn ? 2 : p.translation != from ? 1 : 0, p.learned + "-" + p.translation)
        }
        return Dictionary(grouping: decks) { $0 }.map { (pair: $0.key, count: $0.value.count) }.sorted { order($0.pair) < order($1.pair) }
    }

    // The fields of a note type the catalogue names, or nil for a type without them.
    public static func mapping(_ deck: CatalogueDeck, _ fields: [String]) -> AnkiMapping? {
        func at(_ role: String) -> Int? { deck.fields?[role].flatMap { fields.firstIndex(of: $0) } }
        guard let word = at("word"), let meaning = at("meaning") else { return nil }
        return AnkiMapping(word: word, meaning: meaning, example: at("example"), exampleTranslation: at("exampleTranslation"), note: at("note"))
    }

    // Why a deck of the catalogue is gone for everyone, not for this device alone: "404", "410", or
    // "sum" for a file other than the one checked. Nil for any other failure: no answer, a refusal
    // or a fault of the site says nothing of the link.
    public static func gone(_ error: String, status: Int?) -> String? {
        if error == "changedDeck" { return "sum" }
        guard error == "network", let status, status == 404 || status == 410 else { return nil }
        return String(status)
    }

    // The answer chosen beforehand when a failed import of the deck is reported.
    public static func problemOf(_ step: String, reason: String?) -> String { reason != nil ? "dead" : step == "download" ? "load" : "parse" }

    // The messages to the developer. They are for him, so they stay in Russian in every interface.
    public static func flagText(_ deck: CatalogueDeck, _ problem: String, _ comment: String) -> String {
        message(["Каталог колод: проблема с колодой", "Колода: " + deck.id + ", " + deck.title,
                 "Что не так: " + (problems.first { $0.0 == problem }?.1 ?? problem), "Ссылка: " + deck.source], comment)
    }
    public static func offerText(_ link: String, learn: String, from: String, _ comment: String) -> String {
        message(["Каталог колод: предложена колода", "Ссылка: " + link, "Языки: " + learn + " → " + from], comment)
    }
    private static func message(_ lines: [String], _ comment: String) -> String {
        let more = comment.trimmingCharacters(in: .whitespacesAndNewlines)
        return lines.joined(separator: "\n") + (more.isEmpty ? "" : "\n\n" + more)
    }

    public static func sha256(_ file: URL) throws -> String {
        let input = try FileHandle(forReadingFrom: file)
        defer { try? input.close() }
        var s = SHA256()
        while let part = try input.read(upToCount: 65536), !part.isEmpty { s.update(part) }
        return s.finish()
    }

    // The copy of an earlier visit, without asking the site.
    public static func kept(_ copy: URL) -> [CatalogueDeck]? { (try? Data(contentsOf: copy)).flatMap(parse) }

    // `kept`: the site gave no list this version can read, and the copy stands in. Nil without a
    // list from the site and without a copy.
    @MainActor
    public static func load(_ copy: URL, get: @MainActor (String) async -> Data?) async -> (decks: [CatalogueDeck], kept: Bool)? {
        guard let body = await get(DictUpdate.site + "catalogue.json"), let decks = parse(body) else {
            return kept(copy).map { ($0, true) }
        }
        try? FileManager.default.createDirectory(at: copy.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? body.write(to: copy, options: .atomic)
        return (decks, false)
    }
}
