import Foundation

enum AnkiHtml {
    static let hidden: Set<String> = ["rt", "rp", "script", "style", "head", "title", "template", "iframe", "noscript", "object"]
    static let breaks: Set<String> = ["p", "br", "div", "li", "tr"]
    static let emphasis: Set<String> = ["b", "strong", "u"]
    static let markOpen: Unicode.Scalar = "\u{2}", markClose: Unicode.Scalar = "\u{3}"

    // Walk the UTF-8 bytes so quoted attributes, comments and suppressed
    // subtrees never enter the visible text or any HTML rendering engine.
    // With tags, the markup of the shown elements stays and only comments and
    // hidden elements go, so that a parser of the markup sees what a card shows.
    // With marks, bold and underlined text is put between markOpen and markClose.
    // Without tags, the cells of a table row stay apart: a conjugation table would
    // otherwise read "ichbinwar".
    static func visible(_ value: String, tags: Bool = false, marks: Bool = false) -> String {
        let s = Array(value.utf8)
        var out = [UInt8](), suppressed = [String](), i = 0, cell = false, written = false
        func letter(_ i: Int) -> Bool {
            i < s.count && ((65...90).contains(s[i]) || (97...122).contains(s[i]))
        }
        while i < s.count {
            if s[i] == 60 && s[i...].starts(with: [60, 33, 45, 45]) {
                i += 4
                while i < s.count && !s[i...].starts(with: [45, 45, 62]) { i += 1 }
                i = min(i + 3, s.count)
                continue
            }
            let close = i + 1 < s.count && s[i + 1] == 47
            let start = i + (close ? 2 : 1)
            guard s[i] == 60 && (letter(start) || (start < s.count && s[start] == 33)) else {
                if suppressed.isEmpty && !(cell && [9, 10, 12, 13, 32].contains(s[i])) {
                    if cell { out.append(contentsOf: Array(" \u{b7} ".utf8)) }
                    cell = false
                    out.append(s[i])
                    if ![9, 10, 12, 13, 32].contains(s[i]) { written = true }
                }
                i += 1
                continue
            }
            let at = i
            i = start
            while i < s.count && (letter(i) || (48...57).contains(s[i]) || s[i] == 58 || s[i] == 45) { i += 1 }
            let name = String(decoding: s[start..<i], as: UTF8.self).lowercased()
            var quote: UInt8?
            while i < s.count {
                let c = s[i]
                i += 1
                if quote != nil { if quote == c { quote = nil } }
                else if c == 34 || c == 39 { quote = c }
                else if c == 62 { break }
            }
            if hidden.contains(name) {
                if close && suppressed.last == name { suppressed.removeLast() }
                if !close { suppressed.append(name) }
            } else if suppressed.isEmpty {
                if tags { out.append(contentsOf: s[at..<i]) }
                else if breaks.contains(name) { out.append(10); cell = false; written = false }
                else if !close && (name == "td" || name == "th") && written {
                    // The indentation between the cells of a pretty-printed row goes.
                    while let last = out.last, [9, 10, 12, 13, 32].contains(last) { out.removeLast() }
                    cell = true
                } else if marks && emphasis.contains(name) {
                    // A cell that starts in bold keeps its separator out of the mark.
                    if !close && cell { out.append(contentsOf: Array(" \u{b7} ".utf8)); cell = false }
                    out.append(UInt8((close ? markClose : markOpen).value))
                }
            }
        }
        return String(decoding: out, as: UTF8.self)
    }
}
