import Foundation

enum AnkiText {
    private static let fieldWhitespace = CharacterSet.whitespacesAndNewlines.subtracting(CharacterSet(charactersIn: "\u{200B}"))
    private static let sound = try! NSRegularExpression(pattern: #"(?i)\[sound:[^\]\n]*\]"#)
    private static let entity = try! NSRegularExpression(pattern: #"(?i)&(#x[\da-f]+|#\d+|[a-z][a-z0-9]*);"#)
    private static let deletion = try! NSRegularExpression(pattern: #"(?i)\{\{c\d+::"#)
    private static let reading = try! NSRegularExpression(pattern: #" ?([\u3400-\u9fff\u3005]+)\[[\u3041-\u30ff]+\]"#)

    private static let blankLines = try! NSRegularExpression(pattern:#"(?:\r?\n[ \t]*){2,}"#)

    // With marks, the bold and underlined words stay between markOpen and markClose.
    static func clean(_ value: String, html: Bool, marks: Bool = false) throws -> String {
        guard value.utf8.count <= 65536 else { throw AnkiError("limit") }
        var plain = sound.stringByReplacingMatches(in: value, range: NSRange(value.startIndex..., in: value), withTemplate: "")
        if marks { plain = unmark(plain) }
        if html {
            plain = AnkiHtml.visible(plain, marks: marks)

            let original = plain as NSString
            let result = NSMutableString(string: plain)
            for match in entity.matches(in: plain, range: NSRange(location: 0, length: original.length)).reversed() {
                let name = original.substring(with: match.range(at: 1))
                var replacement = AnkiEntities.named[name]
                if name.hasPrefix("#") {
                    let hex = name.lowercased().hasPrefix("#x")
                    let n = UInt32(name.dropFirst(hex ? 2 : 1), radix: hex ? 16 : 10) ?? 0
                    // U+0001 to U+0003 are the reader's own marks.
                    replacement = (1...3).contains(n) ? "" : n == 0 ? "\u{FFFD}" : UnicodeScalar(n).map(String.init) ?? "\u{FFFD}"
                }
                if let replacement { result.replaceCharacters(in: match.range, with: replacement) }
            }
            plain = result as String
        }
        // U+0001 marks the structure of a dictionary entry (Word.importedSenses): only the reader writes it.
        plain.unicodeScalars.removeAll { $0 == "\u{1}" }
        if html { plain = replace(blankLines, plain, with: "\n") }
        return plain.trimmingCharacters(in: fieldWhitespace)
    }

    private static let lineBreak = try! NSRegularExpression(pattern: #"\s*\n\s*"#)
    private static let elements = Dictionary(uniqueKeysWithValues: ["pre", "b", "ol", "li", "dd"].map { tag in
        (tag, try! NSRegularExpression(pattern: "(?i)<\(tag)\\b[^>]*>([\\s\\S]*?)</\(tag)>"))
    })
    private static let underline = try! NSRegularExpression(pattern: #"(?i)<u\b"#)
    private static let rule = try! NSRegularExpression(pattern: #"(?i)<hr\b"#)
    private static let definitionExamples = try! NSRegularExpression(pattern: #"(?i)<dl\b[\s\S]*?</dl>"#)
    private static let usage = try! NSRegularExpression(pattern: #"^(.*?\S)\s*\(([^()]+)\)\s*([.!?\u2026\u0002\u0003]*)$"#)
    private static let quotes = try! NSRegularExpression(pattern: #"^(\u0002?)["\u201c\u201e]\s*|\s*["\u201d](\u0003?)$"#)
    private static let star = try! NSRegularExpression(pattern: #"\*([^*\s](?:[^*]*[^*\s])?)\*"#)

    private static func replace(_ regex: NSRegularExpression, _ s: String, with template: String) -> String {
        regex.stringByReplacingMatches(in: s, range: NSRange(s.startIndex..., in: s), withTemplate: template)
    }
    private static func flat(_ html: String, marks: Bool = false) throws -> String { try replace(lineBreak, clean(html, html: true, marks: marks), with: " ") }
    private static func unmark(_ text: String) -> String {
        var s = text
        s.unicodeScalars.removeAll { $0 == AnkiHtml.markOpen || $0 == AnkiHtml.markClose }
        return s
    }
    private static func starred(_ s: String) -> String { replace(star, s, with: String(AnkiHtml.markOpen) + "$1" + String(AnkiHtml.markClose)) }
    // Each example of a dictionary entry stands alone: a mark it leaves open closes at its end.
    private static func balanced(_ s: String) -> String {
        var depth = 0, out = String.UnicodeScalarView()
        for c in s.unicodeScalars {
            if c == AnkiHtml.markClose && depth == 0 { continue }
            if c == AnkiHtml.markOpen { depth += 1 } else if c == AnkiHtml.markClose { depth -= 1 }
            out.append(c)
        }
        for _ in 0..<depth { out.append(AnkiHtml.markClose) }
        return String(out)
    }
    private static func escape(_ c: Unicode.Scalar, into out: inout String.UnicodeScalarView) {
        if c == "\\" || c == "[" || c == "]" { out.append("\\") }
        out.append(c)
    }
    private static func isWord(_ c: Unicode.Scalar) -> Bool {
        switch c.properties.generalCategory {
        case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter,
             .nonspacingMark, .spacingMark, .enclosingMark, .decimalNumber, .letterNumber, .otherNumber: return true
        default: return false
        }
    }
    // The scalar that starts at the UTF-16 offset j, as the web reader indexes the text.
    private static func wordAt(_ units: [UInt16], _ j: Int) -> Bool {
        guard j >= 0 && j < units.count else { return false }
        var value = UInt32(units[j])
        if UTF16.isLeadSurrogate(units[j]), j + 1 < units.count, UTF16.isTrailSurrogate(units[j + 1]) {
            value = 0x10000 + ((value - 0xD800) << 10) + (UInt32(units[j + 1]) - 0xDC00)
        }
        return Unicode.Scalar(value).map(isWord) ?? false
    }

    // An example marks the headword as built-in cards do, "[x]": where the deck made it bold,
    // underlined or *starred*, and in a line without such marks where the headword stands as it
    // is, a whole word in any case. The deck's own brackets and backslashes are escaped.
    // The note as the deck holds it, for a report of a card read wrong: each field after its name,
    // without the control characters the feedback server refuses. A longer note keeps its start and
    // its end, where a dictionary export has its glosses and its examples. Counted in UTF-16 units,
    // as the server counts.
    static let rawLimit = 16384
    static func rawNote(_ names: [String], _ fields: [String]) -> String {
        let text = Telemetry.withoutControls(fields.enumerated().map { i, f in (names.indices.contains(i) ? names[i] : String(i + 1)) + ": " + f }
            .joined(separator: "\n"))
        let units = Array(text.utf16)
        guard units.count > rawLimit else { return text }
        var head = units[..<12288], tail = units[(units.count - (rawLimit - 12288 - 3))...]
        if let last = head.last, UTF16.isLeadSurrogate(last) { head = head.dropLast() }
        if let first = tail.first, UTF16.isTrailSurrogate(first) { tail = tail.dropFirst() }
        return String(decoding: head, as: UTF16.self) + "\n\u{2026}\n" + String(decoding: tail, as: UTF16.self)
    }

    static func markExamples(_ text: String, _ head: String) -> String {
        var escaped = String.UnicodeScalarView()
        for c in head.unicodeScalars { escape(c, into: &escaped) }
        let word = String(escaped).lowercased(), length = word.utf16.count
        // A mark across a line break goes on in the next line: an example a line.
        var depth = 0, lines = [String]()
        for line in text.unicodeScalars.split(separator: "\n", omittingEmptySubsequences: false) {
            var out = String.UnicodeScalarView(), inner = String.UnicodeScalarView(), marked = false
            func flush() {
                if let first = inner.firstIndex(where: { !$0.properties.isWhitespace }),
                   let last = inner.lastIndex(where: { !$0.properties.isWhitespace }) {
                    out.append(contentsOf: inner[..<first])
                    out.append("[")
                    out.append(contentsOf: inner[first...last])
                    out.append("]")
                    out.append(contentsOf: inner[inner.index(after: last)...])
                    marked = true
                } else { out.append(contentsOf: inner) }
                inner = String.UnicodeScalarView()
            }
            for c in starred(String(String.UnicodeScalarView(line))).unicodeScalars {
                if c == AnkiHtml.markOpen { depth += 1 }
                else if c == AnkiHtml.markClose { if depth > 0 { depth -= 1; if depth == 0 { flush() } } }
                else if depth > 0 { escape(c, into: &inner) }
                else { escape(c, into: &out) }
            }
            if depth > 0 { flush() }
            // A deck that sets the whole example in bold marks no word in it.
            let whole = Word.markedParts(String(out))
            if whole.count == 1 && whole[0].marked {
                out = String.UnicodeScalarView()
                for c in whole[0].text.unicodeScalars { escape(c, into: &out) }
                marked = false
            }
            lines.append(marked || length == 0 ? String(out) : markWord(String(out), word, length))
        }
        return lines.joined(separator: "\n")
    }

    // The first whole-word occurrence of word in any case, compared in UTF-16 as on the web.
    private static func markWord(_ line: String, _ word: String, _ length: Int) -> String {
        let units = Array(line.utf16)
        var i = 0
        while i + length <= units.count {
            let before = i > 0 && wordAt(units, i - (i > 1 && UTF16.isTrailSurrogate(units[i - 1]) ? 2 : 1))
            if !before && !wordAt(units, i + length) && !UTF16.isTrailSurrogate(units[i]) && !UTF16.isLeadSurrogate(units[i + length - 1]) {
                let found = String(decoding: units[i..<i + length], as: UTF16.self)
                if found.lowercased().utf16.elementsEqual(word.utf16) {
                    return String(decoding: units[..<i], as: UTF16.self) + "[" + found + "]" + String(decoding: units[(i + length)...], as: UTF16.self)
                }
            }
            i += 1
        }
        return line
    }
    private static func inside(_ html: String, _ tag: String) -> [String] {
        let ns = html as NSString
        return elements[tag]!.matches(in: html, range: NSRange(location: 0, length: ns.length)).map { ns.substring(with: $0.range(at: 1)) }
    }

    // The gloss block of a dictionary export: a main gloss, then part-of-speech
    // lines, each followed by bold glosses and a line of Cyrillic synonyms, then
    // the headword underlined and its glosses again.
    private static func glosses(_ block: String) throws -> [String] {
        var main = [String](), groups = [[String]](), group: Int?, gloss = false
        for line in block.components(separatedBy: "\n") {
            let plain = try flat(line)
            let bold = try inside(line, "b").map { try flat($0) }.filter { !$0.isEmpty }
            if plain.isEmpty || underline.firstMatch(in: line, range: NSRange(line.startIndex..., in: line)) != nil && bold.isEmpty {
                if !plain.isEmpty { group = nil }
                gloss = false
                continue
            }
            if !bold.isEmpty {
                if let open = group { groups[open].append(plain) }
                else { for b in bold where !main.contains(where: { $0.lowercased() == b.lowercased() }) { main.append(b) } }
                gloss = true
                continue
            }
            if !plain.unicodeScalars.contains(where: { (0x400...0x52f).contains($0.value) }) {
                groups.append([Word.senseMark + plain])
                group = groups.count - 1
            } else if gloss, let open = group { groups[open][groups[open].count - 1] += Word.senseMark + plain }
            gloss = false
        }
        return (main.isEmpty ? [] : [main.joined(separator: ", ")]) + groups.filter { $0.count > 1 }.flatMap { $0 }
    }

    struct DictionaryEntry {
        let senses: [String]
        let examples: [(sentence: String, translation: String)]
    }

    // A dictionary export (a gloss block in <pre>, a Wiktionary page, a list of
    // "sentence (translation)" lines, parted by rules) cleaned line by line numbers
    // every heading, headword and example as a sense. Keep the glosses as senses,
    // the usage examples as sentence and translation and drop the rest.
    // Wiktionary definitions count only without a gloss block; its second copy, in
    // the other script, is left out. Nil for a field without rules or these parts.
    static func dictionaryEntry(_ field: String) throws -> DictionaryEntry? {
        guard rule.firstMatch(in: field, range: NSRange(field.startIndex..., in: field)) != nil else { return nil }
        let source = AnkiHtml.visible(field, tags: true)
        guard rule.firstMatch(in: source, range: NSRange(source.startIndex..., in: source)) != nil else { return nil }
        var wiki = ""
        if let start = source.range(of: "mw-parser-output") {
            let rest = String(source[start.lowerBound...])
            if let end = rule.firstMatch(in: rest, range: NSRange(rest.startIndex..., in: rest)), let cut = Range(end.range, in: rest) {
                wiki = String(rest[..<cut.lowerBound])
            } else { wiki = rest }
        }
        // A gloss block ends with its underlined headword; a code block between
        // rules is no gloss block and reads as before.
        let block = inside(source, "pre").first.flatMap { pre in underline.firstMatch(in: pre, range: NSRange(pre.startIndex..., in: pre)) == nil ? nil : pre }
        var senses = try block.map { try glosses($0) } ?? []
        if senses.isEmpty {
            senses = try inside(wiki, "ol").flatMap { inside($0, "li") }.map { try flat(replace(definitionExamples, $0, with: "")) }.filter { !$0.isEmpty }
        }
        guard !senses.isEmpty else { return nil }
        var examples = [(sentence: String, translation: String)]()
        for dd in inside(wiki, "dd") {
            let parts = try flat(dd, marks: true).components(separatedBy: "\u{2015}").map { $0.trimmingCharacters(in: fieldWhitespace) }
            if parts.count > 1, !parts[0].isEmpty, !parts[1].isEmpty { examples.append((balanced(parts[0]), unmark(parts[1]))) }
        }
        if let last = rule.matches(in: source, range: NSRange(source.startIndex..., in: source)).last, let cut = Range(last.range, in: source) {
            let tail = String(source[cut.lowerBound...])
            if !tail.contains("mw-parser-output") {
                for li in inside(tail, "li") {
                    let text = try starred(flat(li, marks: true)).replacingOccurrences(of: "*", with: ""), ns = text as NSString
                    guard let m = usage.firstMatch(in: text, range: NSRange(location: 0, length: ns.length)) else { continue }
                    examples.append((balanced(replace(quotes, ns.substring(with: m.range(at: 1)), with: "$1$2")),
                                     unmark(ns.substring(with: m.range(at: 2))).trimmingCharacters(in: fieldWhitespace) + unmark(ns.substring(with: m.range(at: 3)))))
                }
            }
        }
        return DictionaryEntry(senses: senses, examples: examples)
    }

    private static let languageNames: [String: String] = Dictionary(AnkiLanguages.aliases.flatMap { tag, names in names.split(separator: " ").map { (String($0), tag) } }, uniquingKeysWith: { first, _ in first })
    private static let roleWords = ["word": "word", "wort": "word", "term": "word", "vocab": "word", "vocabulary": "word",
        "meaning": "meaning", "translation": "meaning", "definition": "meaning",
        "ex": "example", "example": "example", "examples": "example", "sentence": "example", "sentences": "example", "satz": "example", "beispiel": "example"]
    private struct FieldLanguage { var lang: String, role: String }

    // The language and role a field name states: "de1", "German", "WordDE",
    // "Example_EN", "English Translation". Nil when a word of the name is neither.
    private static func fieldLanguage(_ name: String) -> FieldLanguage? {
        var tokens = [String](), token = "", lower = false
        for c in name.trimmingCharacters(in: .whitespacesAndNewlines) {
            if "\t\n\r _-".contains(c) { tokens.append(token); token = ""; lower = false; continue }
            if c.isUppercase && lower { tokens.append(token); token = "" }
            token.append(c)
            lower = c.isLowercase
        }
        tokens.append(token)
        var lang = "", role = ""
        for raw in tokens {
            var t = raw.lowercased()
            while let last = t.last, ("0"..."9").contains(last) { t.removeLast() }
            if t.isEmpty { continue }
            let l = languageNames[t] ?? (AnkiLanguages.aliases[t] != nil ? t : "")
            if !l.isEmpty && lang.isEmpty { lang = l }
            else if let r = roleWords[t], role.isEmpty || role == r { role = r }
            else { return nil }
        }
        return lang.isEmpty && role.isEmpty ? nil : FieldLanguage(lang: lang, role: role)
    }

    // Roles from the languages field names state. The learned language is the one
    // of a word field, else the other one of a meaning field, else the other one of
    // the only tagged example beside an untagged one, else the first of several
    // tagged examples, else the first of several tagged plain fields. A tagged
    // meaning field beside a plain one of its language translates the example.
    private static func languageRoles(_ fields: [String], usable: [Int]) -> (word: Int, meaning: Int, example: Int, exampleTranslation: Int) {
        let info = fields.map(fieldLanguage)
        let tagged = info.indices.filter { !(info[$0]?.lang ?? "").isEmpty }
        func lang(_ i: Int) -> String { info[i]?.lang ?? "" }
        func role(_ i: Int) -> String { info[i]?.role ?? "" }
        func langs(_ list: [Int]) -> [String] {
            var seen = [String]()
            for i in list where !seen.contains(lang(i)) { seen.append(lang(i)) }
            return seen
        }
        let examples = tagged.filter { role($0) == "example" }, plain = tagged.filter { role($0) != "example" }
        let untagged = info.indices.first { info[$0] != nil && lang($0).isEmpty && role($0) == "example" } ?? -1
        var learned = tagged.first { role($0) == "word" }.map(lang) ?? ""
        var native = tagged.first { role($0) == "meaning" }.map(lang) ?? ""
        if learned.isEmpty && native.isEmpty {
            if langs(examples).count == 1 && untagged >= 0 { native = langs(examples)[0] }
            else if langs(examples).count > 1 { learned = langs(examples)[0] }
            else if langs(plain).count > 1 { learned = langs(plain)[0] }
        }
        if learned == native { native = "" }
        if learned.isEmpty && !native.isEmpty { learned = langs(tagged).first { $0 != native } ?? "" }
        if native.isEmpty && !learned.isEmpty { native = langs(tagged).first { $0 != learned } ?? "" }
        func find(_ language: String, _ roles: [String], _ ok: (Int) -> Bool = { _ in true }) -> Int {
            if language.isEmpty { return -1 }
            for r in roles { if let i = tagged.first(where: { lang($0) == language && role($0) == r && ok($0) }) { return i } }
            return -1
        }
        let word = find(learned, ["word", ""]) { usable.contains($0) }
        let meaning = find(native, ["", "meaning"]) { usable.contains($0) }
        var example = find(learned, ["example"]), translation = find(native, ["example"])
        if example < 0 && translation >= 0 { example = untagged }
        if translation < 0 { translation = find(native, ["meaning"]) { $0 != meaning } }
        return (word, meaning, example, example < 0 ? -1 : translation)
    }

    static func suggest(_ fields: [String], sample: [String] = [], rows: [[String]] = []) -> AnkiMapping {
        let names = fields.map { $0.trimmingCharacters(in: .whitespacesAndNewlines).lowercased().replacingOccurrences(of:"^example1_",with:"example_",options:.regularExpression) }
        func find(_ aliases: [String]) -> Int? { aliases.lazy.filter { !$0.isEmpty }.compactMap { names.firstIndex(of:$0) }.first }
        let first = find(["word", "expression", "term", "question", "front", "palabra", "单词", "слово"])
        let namedMeaning = find(["meaning", "translation", "definition", "answer", "rule", "back", "significado", "释义", "释意", "中文", "解释", "перевод"])
        func code(_ i: Int) -> String {
            guard names.indices.contains(i), names[i].range(of:"^[a-z]{2}[0-9]*$",options:.regularExpression) != nil else { return "" }
            return names[i].trimmingCharacters(in:.decimalDigits)
        }
        let usable = names.indices.filter { i in
            names[i].range(of:"^(id$|guid|note.?id|card.?id|chapter|kapitel|tag$|tags$|source|unit|lesson|audio|pos|ipa|example|ejemplo|phon|pinyin)",options:.regularExpression) == nil &&
            text(i).trimmingCharacters(in:.whitespaces).range(of:"^[A-Za-z]+[-_]?[0-9]{3,}$",options:.regularExpression) == nil &&
            !(i != first && i != namedMeaning && rows.count >= 8 && Set(rows.map { $0.indices.contains(i) ? $0[i] : "" }).count <= rows.count / 4)
        }
        let stated = languageRoles(fields, usable: usable)
        var second = namedMeaning.flatMap { usable.contains($0) ? $0 : nil }
        var named = first.flatMap { usable.contains($0) ? $0 : nil }
        if named == nil && stated.word >= 0 && stated.word != second { named = stated.word }
        if second == nil && stated.meaning >= 0 && stated.meaning != named { second = stated.meaning }
        let word = named ?? usable.first { $0 != second && !code($0).isEmpty } ?? usable.first { $0 != second } ?? -1
        func text(_ index: Int) -> String { sample.indices.contains(index) ? String(sample[index].prefix(256)) : "" }
        func script(_ s: String) -> Int {
            let scalars = s.unicodeScalars
            if scalars.contains(where: { (0x3400...0x9fff).contains($0.value) }) { return 2 }
            if scalars.contains(where: { (0x400...0x52f).contains($0.value) }) { return 3 }
            return s.range(of:"[a-zA-Z]",options:.regularExpression) == nil ? 0 : 1
        }
        let from = script(text(word))
        func rank(_ i: Int) -> Int {
            if names[i].range(of:"phon|pinyin|音标|音標|拼音|posabbr|^pos|audio|example|ejemplo|ipa|pronunciation",options:.regularExpression) != nil { return -1 }
            let value = text(i), to = script(value)
            return (code(i).isEmpty ? 0 : 8) + (from != 0 && to != 0 && from != to ? 4 : 0) + (value.split(whereSeparator: { $0.isWhitespace }).count > 2 ? 1 : 0)
        }
        let meaning = second ?? usable.filter { $0 != word }.reduce(nil as Int?) { best, i in
            guard let best else { return i }
            return rank(i) > rank(best) ? i : best
        } ?? -1
        func extra(_ aliases: [String]) -> Int? {
            guard let i = find(aliases), i != word, i != meaning else { return nil }
            return i
        }
        let examples = names.filter { $0.range(of:"^example_[a-z]{2}$",options:.regularExpression) != nil }
        let statedExample = stated.example >= 0 && stated.example != word && stated.example != meaning
        let statedTranslation = stated.exampleTranslation >= 0 && stated.exampleTranslation != word && stated.exampleTranslation != meaning ? stated.exampleTranslation : nil
        return AnkiMapping(word: word, meaning: meaning,
                           example: statedExample ? stated.example : extra(["example_"+code(word),"example", "sentence", "ejemplo", "пример",examples.first { $0 != "example_"+code(meaning) } ?? ""]),
                           exampleTranslation: statedExample ? statedTranslation : extra(["example_"+code(meaning),"example translation", "sentence translation", "ejemplozh", "examplezh", "例句翻译",examples.first { $0 != (code(word).isEmpty ? examples.first : "example_"+code(word)) } ?? ""]),
                           note: extra(["note", "notes", "comment", "extra"]))
    }

    static func suggestType(_ source: AnkiSource, _ type: AnkiType) -> AnkiMapping {
        let rows = source.summary.rows[type.id] ?? []
        return suggest(type.fields,sample:rows.first ?? [],rows:rows)
    }

    // Converts the notes one at a time. select may drop a note or narrow its
    // sections; each sees every selected note with its card, or nil when it is
    // skipped. The preview keeps the first three cards of each note type.
    static func map(_ source: AnkiSource, mappings: [String: AnkiMapping?] = [:], limits: AnkiLimits = AnkiLimits(),
                    select: @escaping (AnkiNote) -> AnkiNote? = { $0 }, each: (AnkiNote, AnkiCard?) throws -> Void = { _, _ in },
                    progress: (Int,Int) -> Void = { _,_ in }) throws -> AnkiPreview {
        var preview = AnkiPreview(), total = 0, count = 0, done = 0
        let mediaPattern = source.html ? #"(?i)\[sound:[^\]\n]*\]|<(?:img|video|audio)\b"# : #"(?i)\[sound:[^\]\n]*\]"#
        let mediaRegex = try NSRegularExpression(pattern: mediaPattern)
        let defaults = source.types.filter { !mappings.keys.contains($0.key) }.mapValues { type in suggestType(source,type) }
        func convert(_ n: AnkiNote) throws -> AnkiCard? {
            guard let m = mappings[n.notetypeId] ?? defaults[n.notetypeId] else { return nil }
            if n.oversized { preview.oversized += 1; return nil }
            guard m.word != m.meaning, min(m.word, m.meaning) >= 0 else { throw AnkiError("invalidMapping") }
            func field(_ i: Int?, marks: Bool = false) throws -> String? {
                guard let i else { return nil }
                let text = try clean(n.fields.indices.contains(i) ? n.fields[i] : "", html: source.html, marks: marks)
                if let names = source.types[n.notetypeId]?.fields, names.indices.contains(i),
                   source.readingFields[n.notetypeId]?.contains(names[i]) == true {
                    return reading.stringByReplacingMatches(in: text, range: NSRange(text.startIndex..., in: text), withTemplate: "$1")
                }
                return text
            }
            if n.cloze || [m.word, m.meaning].contains(where: { i in
                guard n.fields.indices.contains(i) else { return false }
                let raw = n.fields[i]
                return deletion.firstMatch(in: raw, range: NSRange(raw.startIndex..., in: raw)) != nil
            }) {
                preview.cloze += 1
                return nil
            }
            let entry = try source.html ? dictionaryEntry(n.fields.indices.contains(m.meaning) ? n.fields[m.meaning] : "") : nil
            // German textbooks mark an umlaut plural as "der Bahnhof, ¨-e"; decks typed
            // without the ¨ key put a straight quote there.
            let word = try (field(m.word) ?? "").replacingOccurrences(of: #"(,[ \t]*)"-"#, with: "$1\u{a8}-", options: .regularExpression)
            let meaning = try entry?.senses.joined(separator: "\n") ?? field(m.meaning) ?? ""
            let examples: [(sentence: String, translation: String)]? = entry.flatMap { m.example == nil && m.exampleTranslation == nil && !$0.examples.isEmpty ? $0.examples : nil }
            func media(_ i: Int) -> Int {
                guard n.fields.indices.contains(i) else { return 0 }
                let raw = n.fields[i]
                return mediaRegex.numberOfMatches(in: raw, range: NSRange(raw.startIndex..., in: raw))
            }
            let selected = Set([m.word, m.meaning, m.example, m.exampleTranslation, m.note].compactMap { $0 })
            preview.mediaReferences += selected.reduce(0) { $0 + media($1) }
            if word.isEmpty || meaning.isEmpty {
                if (word.isEmpty && media(m.word) > 0) || (meaning.isEmpty && media(m.meaning) > 0) { preview.emptyAfterMedia += 1 }
                else { preview.emptyRequired += 1 }
                return nil
            }
            let example = try examples.map { list in list.map { $0.sentence }.joined(separator: "\n") } ?? field(m.example, marks: true)
            let card = try AnkiCard(noteId: n.noteId, notetypeId: n.notetypeId, guid: n.guid, sections: n.sections, word: word, meaning: meaning,
                                    example: example.map { markExamples($0, word) },
                                    exampleTranslation: examples.map { list in list.map { $0.translation }.joined(separator: "\n") } ?? field(m.exampleTranslation),
                                    note: field(m.note))
            total += [word, meaning, card.example, card.exampleTranslation, card.note].compactMap { $0 }.reduce(0) { $0 + $1.utf8.count }
            guard count < min(50000, limits.cards), total <= min(64 * 1024 * 1024, limits.cleanBytes) else { throw AnkiError("limit") }
            count += 1
            return card
        }
        let size = source.summary.size
        try source.scan { original in
            done += 1
            if done % 256 == 0 || done == size { progress(done, size) }
            try Task.checkCancellation()
            guard let n = select(original) else { return }
            try drained {
                let card = try convert(n)
                if let card {
                    preview.counts[card.notetypeId, default: 0] += 1
                    if preview.first[card.notetypeId, default: []].count < 3 { preview.first[card.notetypeId, default: []].append(card) }
                }
                try each(n, card)
            }
        }
        preview.count = count
        preview.replay = { visit in
            _ = try AnkiText.map(source, mappings: mappings, limits: limits, select: select, each: { n, card in
                guard let card else { return }
                guard let type = source.types[n.notetypeId], let m = mappings[n.notetypeId] ?? defaults[n.notetypeId] else { return try visit(card, nil) }
                let fields = [m.word, m.meaning, m.example, m.exampleTranslation, m.note].map { i in i.flatMap { type.fields.indices.contains($0) ? type.fields[$0] : nil } }
                try visit(card, AnkiNoteInfo(type: type.name, fields: fields, raw: rawNote(type.fields, n.fields)))
            })
        }
        return preview
    }

    // The first pass checks the text and summarises it; every later pass parses
    // it again and hands over one note at a time.
    static func read(_ bytes: Data, separator: UInt8? = nil, header: Bool = false, html: Bool? = nil, limits: AnkiLimits = AnkiLimits()) throws -> AnkiSource {
        guard bytes.count <= 64 * 1024 * 1024 else { throw AnkiError("limit") }
        guard String(data: bytes, encoding: .utf8) != nil else { throw AnkiError("invalidEncoding") }
        var summary = AnkiSummary()
        let (types, isHtml) = try parse(bytes, separator: separator, header: header, html: html, limits: limits) { summary.add($0) }
        return AnkiSource(types: types, html: isHtml, summary: summary) { each in
            _ = try AnkiText.parse(bytes, separator: separator, header: header, html: html, limits: limits, each)
        }
    }

    private static func parse(_ bytes: Data, separator: UInt8?, header: Bool, html: Bool?, limits: AnkiLimits,
                              _ each: (AnkiNote) throws -> Void) throws -> ([String: AnkiType], Bool) {
        var pos = bytes.startIndex + (bytes.starts(with: [239, 187, 191]) ? 3 : 0)
        var directives = [String: String]()
        while pos < bytes.endIndex && bytes[pos] == 35 {
            let end = bytes[pos...].firstIndex(of: 10) ?? bytes.endIndex
            let last = end > pos + 1 && bytes[end - 1] == 13 ? end - 1 : end
            let line = String(decoding: bytes[pos + 1..<last], as: UTF8.self)
            if let colon = line.firstIndex(of: ":") {
                let key = String(line[..<colon]).trimmingCharacters(in: fieldWhitespace).lowercased()
                let value = String(line[line.index(after: colon)...])
                directives[key] = key == "separator" && (value == " " || value == "\t") ? value : value.trimmingCharacters(in: fieldWhitespace)
            }
            pos = min(end + 1, bytes.endIndex)
        }
        let separators: [String: UInt8] = ["tab": 9, "comma": 44, "semicolon": 59, "pipe": 124, "space": 32, "colon": 58]
        let first = bytes[pos..<(bytes[pos...].firstIndex(of: 10) ?? bytes.endIndex)]
        let automatic: UInt8?
        if let value = directives["separator"] {
            automatic = separators[value.lowercased()] ?? (value.utf8.count == 1 ? value.utf8.first : nil)
        } else {
            automatic = [9, 44, 59].first(where: first.contains)
        }
        if separator == nil && automatic == nil && directives["separator"] == nil { throw AnkiError("needsTwoColumns") }
        guard let delimiter = separator ?? automatic, separators.values.contains(delimiter) else { throw AnkiError("invalidSeparator") }
        var meta = [String: Int]()
        for key in ["guid", "notetype", "deck", "tags"] {
            if let s = directives[key + " column"], let i = Int(s.trimmingCharacters(in: .whitespaces)), i > 0 { meta[key] = i - 1 }
        }
        func columns(_ row: [String]) -> [String] { row.enumerated().compactMap { meta.values.contains($0.offset) ? nil : $0.element } }
        var names = directives["columns"]?.components(separatedBy: String(UnicodeScalar(delimiter)))
        var types = [String: AnkiType](), notes = 0, kept = 0
        var sections = Set<String>()
        var row = [String](), field = [UInt8]()
        var quoted = false, closed = false, isHeader = header
        var oversized = false
        func append(_ byte: UInt8) {
            if field.count <= 65536 { field.append(byte) }
        }
        func finishField() throws {
            guard row.count < 128 else { throw AnkiError("limit") }
            if field.count > 65536 {
                oversized = true
                row.append("")
            } else { row.append(String(decoding:field,as:UTF8.self)) }
            field.removeAll(keepingCapacity: true)
            closed = false
        }
        func finishRow() throws -> AnkiNote? {
            try Task.checkCancellation()
            try finishField()
            defer {
                oversized = false
                row.removeAll(keepingCapacity: true)
            }
            if isHeader { guard !oversized else { throw AnkiError("limit") }; names = row; isHeader = false }
            else if oversized || row.count > 1 || row[0] != "" {
                func metadata(_ key: String) -> String? {
                    guard let i = meta[key], row.indices.contains(i), !row[i].isEmpty else { return nil }
                    return row[i]
                }
                let type = metadata("notetype") ?? directives["notetype"] ?? "Text", fields = columns(row)
                if types[type] == nil { types[type] = AnkiType(id: type, name: type, fields: names.map(columns) ?? fields.indices.map { String($0 + 1) }) }
                let section = metadata("deck") ?? directives["deck"] ?? "Imported deck"
                sections.insert(section)
                guard sections.count <= 512 else { throw AnkiError("limit") }
                notes += 1
                if !oversized { kept += 1 }
                guard notes <= min(100000, limits.notes), types.count <= 512 else { throw AnkiError("limit") }
                return AnkiNote(guid: metadata("guid"), notetypeId: type, fields: oversized ? [] : fields, sections: [AnkiSection(id: section, name: section)], oversized: oversized)
            }
            return nil
        }
        while pos < bytes.endIndex {
            let c = bytes[pos]
            pos += 1
            if quoted {
                if c != 34 { append(c) }
                else if pos < bytes.endIndex && bytes[pos] == 34 { append(c); pos += 1 }
                else { closed = true; quoted = false }
            } else if c == delimiter { try finishField() }
            else if c == 10 || c == 13 {
                if c == 13 && pos < bytes.endIndex && bytes[pos] == 10 { pos += 1 }
                if let n = try finishRow() { try each(n) }
            } else if closed { throw AnkiError("invalidQuoting") }
            else if c == 34 && field.isEmpty { quoted = true }
            else { append(c) }
        }
        guard !quoted else { throw AnkiError("invalidQuoting") }
        if !row.isEmpty || !field.isEmpty || closed { if let n = try finishRow() { try each(n) } }
        guard notes == 0 || kept > 0 else { throw AnkiError("limit") }
        return (types, html ?? (directives["html"]?.lowercased() == "true"))
    }
}
