import Foundation

enum AnkiText {
    private static let fieldWhitespace = CharacterSet.whitespacesAndNewlines.subtracting(CharacterSet(charactersIn: "\u{200B}"))
    private static let sound = try! NSRegularExpression(pattern: #"(?i)\[sound:[^\]\n]*\]"#)
    private static let entity = try! NSRegularExpression(pattern: #"(?i)&(#x[\da-f]+|#\d+|[a-z][a-z0-9]*);"#)
    private static let deletion = try! NSRegularExpression(pattern: #"(?i)\{\{c\d+::"#)
    private static let reading = try! NSRegularExpression(pattern: #" ?([\u3400-\u9fff\u3005]+)\[[\u3041-\u30ff]+\]"#)

    static func clean(_ value: String, html: Bool) throws -> String {
        guard value.utf8.count <= 65536 else { throw AnkiError("limit") }
        var plain = sound.stringByReplacingMatches(in: value, range: NSRange(value.startIndex..., in: value), withTemplate: "")
        if html {
            plain = AnkiHtml.visible(plain)

            let original = plain as NSString
            let result = NSMutableString(string: plain)
            for match in entity.matches(in: plain, range: NSRange(location: 0, length: original.length)).reversed() {
                let name = original.substring(with: match.range(at: 1))
                var replacement = AnkiEntities.named[name]
                if name.hasPrefix("#") {
                    let hex = name.lowercased().hasPrefix("#x")
                    let n = UInt32(name.dropFirst(hex ? 2 : 1), radix: hex ? 16 : 10) ?? 0
                    replacement = n == 0 ? "\u{FFFD}" : UnicodeScalar(n).map(String.init) ?? "\u{FFFD}"
                }
                if let replacement { result.replaceCharacters(in: match.range, with: replacement) }
            }
            plain = result as String
        }
        return plain.trimmingCharacters(in: fieldWhitespace)
    }

    static func suggest(_ fields: [String], sample: [String] = []) -> AnkiMapping {
        let names = fields.map { $0.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
        func find(_ aliases: [String]) -> Int? { names.firstIndex(where: aliases.contains) }
        let first = find(["word", "expression", "term", "front", "palabra", "单词", "слово"])
        let second = find(["meaning", "translation", "definition", "back", "significado", "释义", "释意", "中文", "解释", "перевод"])
        let word = first ?? (second == 0 ? 1 : 0)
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
            return (from != 0 && to != 0 && from != to ? 4 : 0) + (value.split(whereSeparator: { $0.isWhitespace }).count > 2 ? 1 : 0)
        }
        let meaning = second ?? names.indices.filter { $0 != word }.reduce(nil as Int?) { best, i in
            guard let best else { return i }
            return rank(i) > rank(best) ? i : best
        } ?? 1
        func extra(_ aliases: [String]) -> Int? {
            guard let i = find(aliases), i != word, i != meaning else { return nil }
            return i
        }
        return AnkiMapping(word: word, meaning: meaning, example: extra(["example", "sentence", "ejemplo", "пример"]),
                           exampleTranslation: extra(["example translation", "sentence translation", "ejemplozh", "examplezh", "例句翻译"]),
                           note: extra(["note", "notes", "comment", "extra"]))
    }

    static func map(_ source: AnkiSource, mappings: [String: AnkiMapping?] = [:], limits: AnkiLimits = AnkiLimits()) throws -> AnkiPreview {
        var preview = AnkiPreview(), total = 0
        let mediaPattern = source.html ? #"(?i)\[sound:[^\]\n]*\]|<(?:img|video|audio)\b"# : #"(?i)\[sound:[^\]\n]*\]"#
        let mediaRegex = try NSRegularExpression(pattern: mediaPattern)
        let defaults = source.types.mapValues { type in suggest(type.fields,sample:source.notes.first { !$0.oversized && $0.notetypeId == type.id }?.fields ?? []) }
        for n in source.notes {
            try Task.checkCancellation()
            guard let m = mappings[n.notetypeId] ?? defaults[n.notetypeId] else { continue }
            if n.oversized { preview.oversized += 1; continue }
            guard m.word != m.meaning, min(m.word, m.meaning) >= 0 else { throw AnkiError("invalidMapping") }
            func field(_ i: Int?) throws -> String? {
                guard let i else { return nil }
                let text = try clean(n.fields.indices.contains(i) ? n.fields[i] : "", html: source.html)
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
                continue
            }
            let word = try field(m.word) ?? "", meaning = try field(m.meaning) ?? ""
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
                continue
            }
            let card = try AnkiCard(noteId: n.noteId, notetypeId: n.notetypeId, guid: n.guid, sections: n.sections, word: word, meaning: meaning,
                                    example: field(m.example), exampleTranslation: field(m.exampleTranslation), note: field(m.note))
            total += [word, meaning, card.example, card.exampleTranslation, card.note].compactMap { $0 }.reduce(0) { $0 + $1.utf8.count }
            guard preview.cards.count < min(50000, limits.cards), total <= min(64 * 1024 * 1024, limits.cleanBytes) else { throw AnkiError("limit") }
            preview.cards.append(card)
        }
        return preview
    }

    static func read(_ bytes: Data, separator: UInt8? = nil, header: Bool = false, html: Bool? = nil, limits: AnkiLimits = AnkiLimits()) throws -> AnkiSource {
        guard bytes.count <= 64 * 1024 * 1024 else { throw AnkiError("limit") }
        guard String(data: bytes, encoding: .utf8) != nil else { throw AnkiError("invalidEncoding") }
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
        var types = [String: AnkiType](), notes = [AnkiNote]()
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
        func finishRow() throws {
            try Task.checkCancellation()
            try finishField()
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
                notes.append(AnkiNote(guid: metadata("guid"), notetypeId: type, fields: oversized ? [] : fields, sections: [AnkiSection(id: section, name: section)], oversized: oversized))
                guard notes.count <= min(100000, limits.notes), types.count <= 512 else { throw AnkiError("limit") }
            }
            oversized = false
            row.removeAll(keepingCapacity: true)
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
                try finishRow()
            } else if closed { throw AnkiError("invalidQuoting") }
            else if c == 34 && field.isEmpty { quoted = true }
            else { append(c) }
        }
        guard !quoted else { throw AnkiError("invalidQuoting") }
        if !row.isEmpty || !field.isEmpty || closed { try finishRow() }
        guard notes.isEmpty || notes.contains(where:{ !$0.oversized }) else { throw AnkiError("limit") }
        return AnkiSource(notes: notes, types: types, html: html ?? (directives["html"]?.lowercased() == "true"))
    }
}
