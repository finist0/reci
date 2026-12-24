import Foundation

enum AnkiHtml {
    static let hidden: Set<String> = ["rt", "rp", "script", "style", "head", "title", "template", "iframe", "noscript", "object"]
    static let breaks: Set<String> = ["p", "br", "div", "li", "tr"]
    static let emphasis: Set<String> = ["b", "strong", "u"]
    // The no-break space an editor writes into an empty cell, before references are decoded.
    private static let noBreak = ["\u{a0}", "&nbsp;", "&#160;", "&#xa0;", "&#xA0;"].map { Array($0.utf8) }
    static let markOpen: Unicode.Scalar = "\u{2}", markClose: Unicode.Scalar = "\u{3}"
    // The mark of visible() that puts bold and underlined text between markOpen and markClose.
    static let emphasized: (String, Bool, String) -> String = { name, close, _ in
        AnkiHtml.emphasis.contains(name) ? String(close ? AnkiHtml.markClose : AnkiHtml.markOpen) : ""
    }

    // Walk the UTF-8 bytes so quoted attributes, comments and suppressed
    // subtrees never enter the visible text or any HTML rendering engine.
    // With tags, the markup of the shown elements stays and only comments and
    // hidden elements go, so that a parser of the markup sees what a card shows.
    // Without tags, the cells of a table row stay apart: a conjugation table would
    // otherwise read "ichbinwar".
    // mark(name, close, markup) adds what it returns after each shown element; in a
    // new cell it waits for the text of the cell, so that the dot stays out of it.
    static func visible(_ value: String, tags: Bool = false, mark: ((String, Bool, String) -> String)? = nil) -> String {
        let s = Array(value.utf8)
        var out = [UInt8](), suppressed = [String](), i = 0, cell = false, written = false
        // The places of the whitespace since the last text, and the marks of a cell without text yet.
        var spaces = [Int](), held = [UInt8]()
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
                if suppressed.isEmpty {
                    let space: Int = [9, 10, 12, 13, 32].contains(s[i]) ? 1
                        : s[i] == 38 || s[i] == 0xC2 ? noBreak.first { s[i...].starts(with: $0) }?.count ?? 0 : 0
                    if space == 0 {
                        if cell { out.append(contentsOf: Array(" \u{b7} ".utf8) + held) }
                        cell = false
                        written = true
                        spaces = []
                        held = []
                        out.append(s[i])
                    } else {
                        if !cell {
                            spaces.append(contentsOf: out.count..<out.count + space)
                            out.append(contentsOf: s[i..<i + space])
                        }
                        i += space
                        continue
                    }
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
                else if breaks.contains(name) {
                    out.append(contentsOf: held + [10])
                    cell = false
                    written = false
                    spaces = []
                    held = []
                } else if !close && (name == "td" || name == "th") {
                    // The indentation of a pretty-printed row and the blank cells go.
                    if var to = spaces.first {
                        var next = 0
                        for k in to..<out.count {
                            if next < spaces.count && k == spaces[next] { next += 1 } else { out[to] = out[k]; to += 1 }
                        }
                        out.removeSubrange(to...)
                    }
                    spaces = []
                    cell = written
                }
                if let mark {
                    let text = mark(name, close, String(decoding: s[at..<i], as: UTF8.self)).utf8
                    if cell && (!close || !held.isEmpty) { held.append(contentsOf: text) } else { out.append(contentsOf: text) }
                }
            }
        }
        return String(decoding: out + held, as: UTF8.self)
    }
}
