import Foundation

enum AnkiHtml {
    static let hidden: Set<String> = ["rt", "rp", "script", "style", "head", "title", "template", "iframe", "noscript", "object"]
    static let breaks: Set<String> = ["p", "br", "div", "li", "tr"]
    static let emphasis: Set<String> = ["b", "strong", "u"]
    static let markOpen: Unicode.Scalar = "\u{2}", markClose: Unicode.Scalar = "\u{3}"
    // The mark of visible() that puts bold and underlined text between markOpen and markClose.
    static let emphasized: (String, Bool, String) -> String = { name, close, _ in
        AnkiHtml.emphasis.contains(name) ? String(close ? AnkiHtml.markClose : AnkiHtml.markOpen) : ""
    }

    // Walk the UTF-8 bytes so quoted attributes, comments and suppressed
    // subtrees never enter the visible text or any HTML rendering engine.
    // With tags, the markup of the shown elements stays and only comments and
    // hidden elements go, so that a parser of the markup sees what a card shows.
    // mark(name, close, markup) adds what it returns after each shown element.
    static func visible(_ value: String, tags: Bool = false, mark: ((String, Bool, String) -> String)? = nil) -> String {
        let s = Array(value.utf8)
        var out = [UInt8](), suppressed = [String](), i = 0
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
                if suppressed.isEmpty { out.append(s[i]) }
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
                if tags { out.append(contentsOf: s[at..<i]) } else if breaks.contains(name) { out.append(10) }
                if let mark { out.append(contentsOf: mark(name, close, String(decoding: s[at..<i], as: UTF8.self)).utf8) }
            }
        }
        return String(decoding: out, as: UTF8.self)
    }
}
