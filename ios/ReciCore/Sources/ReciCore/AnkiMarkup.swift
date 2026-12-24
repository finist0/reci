import Foundation

// The simple formatting an imported card keeps (anki-markup.js, AnkiMarkup.kt). The meaning and
// the note of a card store it as control characters no deck editor types: bold and italic open
// and close, a link is its target, its text and an end, and a line of the note may start as an
// item of a list: bullet, or the number of the item in binary, numbered for 1 and bullet for 0.
// Only the card itself shows them; everything else reads plain().
//
// The texts are walked by Unicode scalars, as the other two walk their UTF-16 units: a Character
// may join several ("\r\n" is one), and would not match the plain text it is compared with.
public enum AnkiMarkup {
    static let bold: Unicode.Scalar = "\u{2}", unbold: Unicode.Scalar = "\u{3}"
    static let italic: Unicode.Scalar = "\u{4}", unitalic: Unicode.Scalar = "\u{5}"
    static let link: Unicode.Scalar = "\u{6}", linkText: Unicode.Scalar = "\u{1F}", linkEnd: Unicode.Scalar = "\u{7}"
    static let bullet: Unicode.Scalar = "\u{10}", numbered: Unicode.Scalar = "\u{11}"
    private static let masked: Unicode.Scalar = "\u{12}"

    static func isMarker(_ c: Unicode.Scalar) -> Bool { (2...7).contains(c.value) || c == bullet || c == numbered || c == linkText }
    public static func hasMarkers(_ s: String) -> Bool { s.unicodeScalars.contains(where: isMarker) }

    public struct Run: Equatable {
        public let text: String
        public let bold: Bool
        public let italic: Bool
        public let link: String?
    }

    // The text a card shows, without its marks and link targets.
    public static func plain(_ s: String) -> String {
        guard hasMarkers(s) else { return s }
        var out = String.UnicodeScalarView(), target = false
        for c in s.unicodeScalars {
            if c == link { target = true }
            else if c == linkText { target = false }
            else if !target && !isMarker(c) { out.append(c) }
        }
        return String(out)
    }

    // s with only the shown characters of want left, want being what is left of its plain text
    // once characters are taken out of it. The marks stay where they were among the characters kept.
    static func keepShown(_ s: String, _ want: String) -> String {
        let want = Array(want.unicodeScalars)
        var out = String.UnicodeScalarView(), j = 0, target = false
        for c in s.unicodeScalars {
            if c == link { target = true }
            else if c == linkText { target = false }
            if target || isMarker(c) { out.append(c) }
            else if j < want.count && want[j] == c { out.append(c); j += 1 }
        }
        return String(out)
    }

    // The runs of one line: each with its text, its style and the target of its link.
    public static func runs(_ s: String) -> [Run] {
        var runs = [Run](), inBold = false, inItalic = false, href: String? = nil
        var target: String.UnicodeScalarView? = nil, text = String.UnicodeScalarView()
        func flush() {
            if !text.isEmpty { runs.append(Run(text: String(text), bold: inBold, italic: inItalic, link: href)) }
            text = String.UnicodeScalarView()
        }
        for c in s.unicodeScalars {
            if target != nil && c != linkText { target?.append(c); continue }
            switch c {
            case bold, unbold: flush(); inBold = c == bold
            case italic, unitalic: flush(); inItalic = c == italic
            case link: flush(); target = String.UnicodeScalarView()
            case linkText: href = target.map { String($0) }; target = nil
            case linkEnd: flush(); href = nil
            case bullet, numbered: break
            default: text.append(c)
            }
        }
        flush()
        return runs
    }

    private static func lines(_ s: String) -> [Substring.UnicodeScalarView] {
        Substring(s).unicodeScalars.split(separator: "\n", omittingEmptySubsequences: false)
    }
    private static func itemMark(_ line: Substring.UnicodeScalarView) -> Substring.UnicodeScalarView { line.prefix { $0 == bullet || $0 == numbered } }
    static func number(_ n: Int) -> String {
        var out = String.UnicodeScalarView()
        for digit in String(n, radix: 2) { out.append(digit == "1" ? numbered : bullet) }
        return String(out)
    }

    // The items of the lists of a note with their bullets and numbers as text.
    public static func listed(_ s: String) -> String {
        lines(s).map { line -> String in
            let item = itemMark(line)
            guard let first = item.first else { return String(line) }
            // A stored text may start with more marks than a number has digits.
            let n = item.reduce(0) { $0 &* 2 &+ ($1 == numbered ? 1 : 0) }
            return (first == bullet ? "• " : "\(n). ") + String(line[item.endIndex...].drop { $0 == " " || $0 == "\t" })
        }.joined(separator: "\n")
    }

    // s, whose styles close in each line, with the marks of its blank lines gone, but for that of
    // an item whose text starts in a line below, as <li><p> does.
    static func withoutBlankMarks(_ s: String) -> String {
        var item = ""
        return lines(s).map { line -> String in
            let own = itemMark(line), shown = plain(String(line))
            if !own.isEmpty { item = String(own) }
            if shown.unicodeScalars.allSatisfy(\.properties.isWhitespace) { return shown }
            defer { item = "" }
            return item + String(line[own.endIndex...])
        }.joined(separator: "\n")
    }

    // s with one character for each whole link, and the links.
    private static func maskedLinks(_ s: String.UnicodeScalarView) -> (String.UnicodeScalarView, [String.UnicodeScalarView]) {
        var out = String.UnicodeScalarView(), links = [String.UnicodeScalarView](), at = s.startIndex
        while let from = s[at...].firstIndex(of: link), let mid = s[from...].firstIndex(of: linkText), let end = s[mid...].firstIndex(of: linkEnd) {
            out.append(contentsOf: s[at..<from])
            out.append(masked)
            links.append(String.UnicodeScalarView(s[from...end]))
            at = s.index(after: end)
        }
        out.append(contentsOf: s[at...])
        return (out, links)
    }

    // Splits a meaning into its senses where cutsOf cuts its plain text, in order, so a mark around a
    // sense number does not hide it: a link is never cut, and a style open at the end of a sense
    // goes on in the next one. Each sense closes its styles.
    static func splitRich(_ s: String, _ cutsOf: (String) -> [NSRange]) -> [String] {
        // Earlier versions stored a deck's own U+0012, which is no link here.
        var s = s
        s.unicodeScalars.removeAll { $0 == Self.masked }
        let (text, links) = maskedLinks(s.unicodeScalars)
        let cuts = cutsOf(String(String.UnicodeScalarView(text.filter { !(2...5).contains($0.value) })))
        var parts = [String](), piece = String.UnicodeScalarView()
        var bolded = false, italicised = false, inBold = false, inItalic = false, at = 0, next = 0, nextLink = 0
        // Writes the marks between the style of the text written last and this one.
        func style(_ b: Bool, _ i: Bool) {
            if inItalic && !i { piece.append(unitalic) }
            if inBold && !b { piece.append(unbold) }
            if b && !inBold { piece.append(bold) }
            if i && !inItalic { piece.append(italic) }
            inBold = b
            inItalic = i
        }
        func close() {
            style(false, false)
            parts.append(String(piece))
            piece = String.UnicodeScalarView()
        }
        for c in text {
            if c == bold || c == unbold { bolded = c == bold; continue }
            if c == italic || c == unitalic { italicised = c == italic; continue }
            // The matches count UTF-16 units.
            let cut: NSRange? = next < cuts.count ? cuts[next] : nil
            if let cut, at == cut.location { close() }
            let kept = cut.map { at < $0.location } ?? true
            at += c.value > 0xFFFF ? 2 : 1
            if let cut, at == cut.location + cut.length { next += 1 }
            if !kept { continue }
            style(bolded, italicised)
            guard c == Self.masked else { piece.append(c); continue }
            let whole = links[nextLink]
            nextLink += 1
            piece.append(contentsOf: whole)
            for m in whole {
                if m == bold || m == unbold { bolded = m == bold; inBold = bolded }
                else if m == italic || m == unitalic { italicised = m == italic; inItalic = italicised }
            }
        }
        close()
        return parts
    }

    // The key a word is found by among the headwords of an imported deck: the headword up to a
    // comma, a semicolon, a bracket or a slash, folded. An inflected form or a word without the
    // article of its headword is no match.
    public static func headKey(_ word: String, _ lang: String) -> String {
        let u = word.unicodeScalars
        let end = u.firstIndex { ",;(/".unicodeScalars.contains($0) } ?? u.endIndex
        return SearchCore.fold(String(String.UnicodeScalarView(u[..<end])), lang)
    }

    // The words of an example: letters with their marks and the hyphens inside a word, as
    // Lemmas.pieces takes them, each with where it is in the text.
    public static func words(_ s: String) -> [(range: Range<String.Index>, word: String)] {
        let u = s.unicodeScalars
        var out = [(range: Range<String.Index>, word: String)](), start: String.Index? = nil, i = u.startIndex
        while i < u.endIndex {
            let next = u.index(after: i)
            let inside = Lemmas.isLetter(u[i]) || (u[i] == "-" && start != nil && next < u.endIndex && Lemmas.isLetter(u[next]))
            if inside && start == nil { start = i }
            if !inside, let from = start { out.append((from..<i, String(String.UnicodeScalarView(u[from..<i])))); start = nil }
            i = next
        }
        if let from = start { out.append((from..<u.endIndex, String(String.UnicodeScalarView(u[from...])))) }
        return out
    }
}

// The cards of each imported deck by AnkiMarkup.headKey, for its links and the words of its
// examples. A word opens the first card it is the headword of, never the card it is on.
public final class ImportedIndex: @unchecked Sendable {
    public let lang: String
    private var decks = [String: [String: [String]]]()

    public init(_ words: [Word], lang: String) {
        self.lang = lang
        for w in words {
            guard let family = w.importedFamily else { continue }
            let key = AnkiMarkup.headKey(w.cyr, lang)
            guard !key.isEmpty else { continue }
            if decks[family, default: [:]][key, default: []].count < 2 { decks[family, default: [:]][key, default: []].append(w.key) }
        }
    }

    public func open(_ family: String?, _ word: String, except own: String) -> String? {
        guard let family else { return nil }
        return decks[family]?[AnkiMarkup.headKey(word, lang)]?.first { $0 != own }
    }
}
