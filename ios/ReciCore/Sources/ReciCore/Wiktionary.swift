import Foundation

// Translations of a word from Wiktionary, asked only when the user presses the button for it: the
// English edition for a word translated into English, the Russian one into Russian. The port of
// web/v216/wiktionary.js; tests/school-lists-wiktionary.json checks both.
public enum Wiktionary {
    enum Kind { case rest, wikitext }

    public struct Source: Equatable {
        public let host: String
        let kind: Kind
    }

    public struct Found: Equatable {
        let senses: [String]
        let example, exampleTr: String
    }

    public enum Failure: Error {
        case network
        // The site asks to wait.
        case busy
    }

    private static func primary(_ tag: String) -> String { String(tag.lowercased().prefix { $0 != "-" }) }

    // Serbian has its entries under Serbo-Croatian too, and a Latin spelling in the Russian
    // edition is often only under Croatian or Bosnian.
    private static func languages(_ learned: String, _ kind: Kind) -> [String] {
        guard primary(learned) == "sr" else { return [primary(learned)] }
        return kind == .rest ? ["sh", "sr"] : ["sr", "sh", "hr", "bs"]
    }

    // The edition that translates into the language of the pair, or nil when none is parsed.
    public static func source(_ learned: String, _ translation: String) -> Source? {
        if primary(learned) == primary(translation) { return nil }
        switch primary(translation) {
        case "en": return Source(host: "en.wiktionary.org", kind: .rest)
        case "ru": return Source(host: "ru.wiktionary.org", kind: .wikitext)
        default: return nil
        }
    }

    // The titles asked for a word in turn: a Serbian word in Cyrillic also in Latin letters, which
    // the editions use more.
    static func titles(_ word: String, _ learned: String) -> [String] {
        let latin = primary(learned) == "sr" ? Translit.toLatin(word) : word
        return latin == word ? [word] : [word, latin]
    }

    private static let unreserved = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.!~*'()")
    private static func encoded(_ title: String) -> String { title.addingPercentEncoding(withAllowedCharacters: unreserved)! }

    static func requestURL(_ src: Source, _ title: String) -> URL {
        let path = src.kind == .rest ? "/api/rest_v1/page/definition/"
            : "/w/api.php?action=parse&format=json&formatversion=2&redirects=1&prop=wikitext%7Crevid&page="
        return URL(string: "https://" + src.host + path + encoded(title))!
    }

    static func articleURL(_ src: Source, _ title: String) -> String {
        "https://" + src.host + "/wiki/" + encoded(title.replacingOccurrences(of: " ", with: "_"))
    }

    private static func replaced(_ text: String, _ pattern: String, _ template: String) -> String {
        text.replacingOccurrences(of: pattern, with: template, options: .regularExpression)
    }

    private static let entity = try! NSRegularExpression(pattern: "&(?:#([0-9]+)|#x([0-9a-fA-F]+)|([a-z]+));")
    private static let entities = ["amp": "&", "lt": "<", "gt": ">", "quot": "\"", "apos": "'", "nbsp": " "]

    // An entity that names no character stays as it is written.
    private static func decode(_ text: String) -> String {
        let source = text as NSString, out = NSMutableString(string: text)
        for m in entity.matches(in: text, range: NSRange(location: 0, length: source.length)).reversed() {
            func group(_ i: Int) -> String? { m.range(at: i).location == NSNotFound ? nil : source.substring(with: m.range(at: i)) }
            let code = group(1).flatMap { UInt32($0) } ?? group(2).flatMap { UInt32($0, radix: 16) }
            let character = code.flatMap { Unicode.Scalar($0) }.map { String($0) }
            if let character = character ?? group(3).flatMap({ entities[$0] }) { out.replaceCharacters(in: m.range, with: character) }
        }
        return out as String
    }

    // The word of an example stands between these until the brackets of the text itself are
    // dropped, as a card would show them as a mark.
    private static let open: Unicode.Scalar = "\u{1}", close: Unicode.Scalar = "\u{2}"

    private static func marked(_ text: String, _ mark: Bool) -> String {
        var bare = text
        bare.unicodeScalars.removeAll { $0 == "[" || $0 == "]" }
        var out = String.UnicodeScalarView()
        for u in SchoolList.squeeze(bare).unicodeScalars {
            if u != open && u != close { out.append(u) } else if mark { out.append(u == open ? "[" : "]") }
        }
        return String(out)
    }

    // A sense is one item of a row, whose senses are parted by semicolons.
    private static func sense(_ text: String) -> String { SchoolList.squeeze(text.replacingOccurrences(of: ";", with: ",")) }

    // HTML of the REST answer as text; bold, the word in an example, as the [ ] mark of a card.
    private static func plain(_ html: String, _ mark: Bool) -> String {
        let text = mark ? replaced(replaced(html, "<b>", String(open)), "</b>", String(close)) : html
        return marked(decode(replaced(text, "<[^>]*>", "")), mark)
    }

    // The senses of the first usable entries and the first example among them, or nil. A
    // definition that only names another form ("first-person singular of ...") translates nothing.
    private static func result(_ found: [(sense: String, example: String, exampleTr: String)]) -> Found? {
        var senses = [String](), example = "", exampleTr = ""
        for f in found where !f.sense.isEmpty && !senses.contains(f.sense) {
            senses.append(f.sense)
            if example.isEmpty && !f.example.isEmpty { (example, exampleTr) = (f.example, f.exampleTr) }
            if senses.count == 3 { break }
        }
        return senses.isEmpty ? nil : Found(senses: senses, example: example, exampleTr: exampleTr)
    }

    static func parseRest(_ json: [String: Any], _ learned: String) -> Found? {
        guard let entries = languages(learned, .rest).compactMap({ json[$0] as? [[String: Any]] }).first else { return nil }
        var found = [(sense: String, example: String, exampleTr: String)]()
        for entry in entries {
            for d in entry["definitions"] as? [[String: Any]] ?? [] {
                let definition = d["definition"] as? String ?? ""
                if definition.contains("form-of-definition") { continue }
                let e = (d["parsedExamples"] as? [[String: Any]] ?? []).first { $0["example"] as? String ?? "" != "" }
                found.append((sense: sense(plain(definition, false)), example: plain(e?["example"] as? String ?? "", true),
                              exampleTr: plain(e?["translation"] as? String ?? "", false)))
            }
        }
        return result(found)
    }

    // Whether the scalar at i and the one after it are both c.
    private static func twice(_ c: Unicode.Scalar, _ s: [Unicode.Scalar], _ i: Int) -> Bool {
        i + 1 < s.count && s[i] == c && s[i + 1] == c
    }
    private static func string(_ scalars: ArraySlice<Unicode.Scalar>) -> String {
        var view = String.UnicodeScalarView()
        view.append(contentsOf: scalars)
        return String(view)
    }

    // Wikitext without templates and links; the template of the word in an example as the [ ]
    // mark of a card. Links go first, as the marked word is often one.
    private static func clean(_ wikitext: String, _ mark: Bool) -> String {
        let text = replaced(replaced(wikitext, #"\[\[(?:[^\]|]*\|)?([^\]]*)\]\]"#, "$1"),
                            #"\{\{выдел\|([^\{\}|]*)\}\}"#, String(open) + "$1" + String(close))
        let s = Array(text.unicodeScalars)
        var out = String.UnicodeScalarView(), depth = 0, i = 0
        while i < s.count {
            if twice("{", s, i) { depth += 1; i += 1 }
            else if depth > 0 && twice("}", s, i) { depth -= 1; i += 1 }
            else if depth == 0 { out.append(s[i]) }
            i += 1
        }
        let bare = replaced(String(out), #"<ref[^>]*/>|<ref[^>]*>[\s\S]*?</ref>|<[^>]*>"#, "")
        return marked(decode(replaced(bare, "'{2,}", "")), mark)
    }

    // The parameters of a template, from the text after its opening braces.
    private static func params(_ text: Substring) -> (positional: [String], named: [String: String]) {
        let s = Array(text.unicodeScalars)
        var parts = [String](), depth = 0, start = 0, i = 0
        while i < s.count {
            if twice("{", s, i) || twice("[", s, i) { depth += 1; i += 1 }
            else if twice("}", s, i) || twice("]", s, i) {
                if depth == 0 && s[i] == "}" { break }
                depth -= 1; i += 1
            } else if depth == 0 && s[i] == "|" {
                parts.append(string(s[start..<i]))
                start = i + 1
            }
            i += 1
        }
        parts.append(string(s[start..<i]))
        var positional = [String](), named = [String: String]()
        for p in parts.dropFirst() {
            if let eq = p.range(of: "=", options: .literal), !p[..<eq.lowerBound].contains("{") {
                named[SchoolList.squeeze(String(p[..<eq.lowerBound]))] = String(p[eq.upperBound...])
            } else { positional.append(p) }
        }
        return (positional, named)
    }

    private static let heading = try! NSRegularExpression(pattern: #"^=\s*\{\{-([a-z]+)-(?:\|[^\}]*)?\}\}\s*=\s*$"#)

    static func parseWikitext(_ json: [String: Any], _ learned: String) -> Found? {
        guard let text = (json["parse"] as? [String: Any])?["wikitext"] as? String else { return nil }
        var sections = [String: [String]](), current: String?
        for line in text.components(separatedBy: CharacterSet(charactersIn: "\n")) {
            if let h = heading.firstMatch(in: line, range: NSRange(line.startIndex..., in: line)) {
                let code = (line as NSString).substring(with: h.range(at: 1))
                current = sections[code] == nil ? code : nil
                if current != nil { sections[code] = [] }
            } else if let current { sections[current]?.append(line) }
        }
        guard let lines = languages(learned, .wikitext).compactMap({ sections[$0] }).first else { return nil }
        var found = [(sense: String, example: String, exampleTr: String)](), meaning = false
        for line in lines {
            let s = Array(line.unicodeScalars)
            if s.first == "=" {
                meaning = line.range(of: #"^=+\s*Значение\s*=+\s*$"#, options: .regularExpression) != nil
                continue
            }
            guard meaning, s.first == "#", s.count < 2 || !["#", ":", "*"].contains(s[1]) else { continue }
            let item = string(s.dropFirst())
            let example = item.range(of: "{{пример", options: .literal).map { params(item[$0.lowerBound...].dropFirst(2)) }
            found.append((sense: sense(clean(item, false)), example: clean(example?.positional.first ?? "", true),
                          exampleTr: clean(example?.named["перевод"] ?? "", false)))
        }
        return result(found)
    }

    // The translations of a word with the address of their article, or nil when the edition has
    // none usable. get asks an address and gives the status and the body of the answer.
    public static func lookUp(_ word: String, _ learned: String, _ src: Source,
                              get: (URL) async throws -> (status: Int, body: Data)) async throws -> (found: Found, url: String)? {
        for title in titles(word, learned) {
            let answer: (status: Int, body: Data)
            do { answer = try await get(requestURL(src, title)) }
            catch {
                try Task.checkCancellation()
                throw Failure.network
            }
            // 400 is a title no page can have: one with a bracket, or too long.
            if answer.status == 404 || answer.status == 400 { continue }
            if answer.status == 429 { throw Failure.busy }
            guard (200..<300).contains(answer.status),
                  let json = (try? JSONSerialization.jsonObject(with: answer.body)) as? [String: Any] else { throw Failure.network }
            // The Russian edition tells its errors in an answer of status 200.
            if let error = json["error"] as? [String: Any] {
                switch error["code"] as? String {
                case "missingtitle", "invalidtitle": continue
                case "ratelimited": throw Failure.busy
                default: throw Failure.network
                }
            }
            if let found = src.kind == .rest ? parseRest(json, learned) : parseWikitext(json, learned) {
                let article = (json["parse"] as? [String: Any])?["title"] as? String
                return (found, articleURL(src, article ?? title))
            }
        }
        return nil
    }
}
