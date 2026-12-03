import Foundation

// The grammar reference of a deck: how its text shows and which of its topics a card links to,
// the same as data/Grammar.kt and web/js/grammar.js. tests/grammar-text.json and
// tests/grammar-links.json check all three.
public enum Grammar {
    // A piece of a text of the reference: p is in the deck's own language, t in the language
    // learned ({...}), e an ending of it ({stem|ending}); bold between **.
    public struct Segment: Equatable, Sendable {
        public enum Kind: String, Sendable { case p, t, e }

        public var kind: Kind
        public var text: String
        public var bold: Bool

        public init(_ kind: Kind, _ text: String, bold: Bool = false) {
            (self.kind, self.text, self.bold) = (kind, text, bold)
        }
    }

    // The topic on the stress marks shows them whatever the setting: they are what it explains.
    public static func keeps(_ topic: String) -> Bool { topic == "stress" }

    // The language learned: its marks as the setting wants them, then its script. Marks go
    // first, so that a Latin letter with an acute of its own (ć) keeps it.
    static func inTarget(_ s: String, target: String, latin: Bool, accentMode: Int, keep: Bool) -> String {
        let shown = keep ? s : Translit.showAccents(s, accentMode)
        return latin && target == "sr" ? Translit.toLatin(shown) : shown
    }

    // The deck's own language changes script only where it is Serbian. Not serbianInNative: the
    // English reference shows Cyrillic letters outside braces on purpose (the alphabet).
    static func inNative(_ s: String, native: String, latin: Bool) -> String {
        latin && native == "sr" ? Translit.toLatin(s) : s
    }

    // A text of a block, a title or a cell split into what each part is; an unclosed ** or {
    // runs to the end of the text, and an empty part is left out.
    public static func segments(_ s: String, target: String, native: String, latin: Bool, accentMode: Int, keep: Bool) -> [Segment] {
        var out: [Segment] = []
        var bold = false
        func add(_ kind: Segment.Kind, _ text: String) {
            if !text.isEmpty { out.append(Segment(kind, text, bold: bold)) }
        }
        var i = s.startIndex
        while i < s.endIndex {
            if s[i...].hasPrefix("**") {
                bold.toggle()
                i = s.index(i, offsetBy: 2)
            } else if s[i] == "{" {
                let start = s.index(after: i)
                let end = s[start...].firstIndex(of: "}") ?? s.endIndex
                let inner = s[start..<end]
                let bar = inner.firstIndex(of: "|")
                let stem = String(inner[..<(bar ?? inner.endIndex)])
                let ending = bar.map { String(inner[inner.index(after: $0)...]) } ?? ""
                add(.t, inTarget(stem, target: target, latin: latin, accentMode: accentMode, keep: keep))
                add(.e, inTarget(ending, target: target, latin: latin, accentMode: accentMode, keep: keep))
                i = end < s.endIndex ? s.index(after: end) : end
            } else {
                var j = i
                while j < s.endIndex && s[j] != "{" && !s[j...].hasPrefix("**") { j = s.index(after: j) }
                add(.p, inNative(String(s[i..<j]), native: native, latin: latin))
                i = j
            }
        }
        return out
    }

    // The two lines of an example: the language learned with its [headword] kept for the
    // highlight, and the deck's own language under it. A language the block has no field for
    // gives an empty line.
    public static func exLines(_ b: GrammarBlock, target: String, native: String, latin: Bool, accentMode: Int, keep: Bool)
        -> (first: String, second: String) {
        (inTarget(b.line(target) ?? "", target: target, latin: latin, accentMode: accentMode, keep: keep),
         inNative(b.line(native) ?? "", native: native, latin: latin))
    }

    // What an example reads out with the voice of the language learned: its own script, no
    // brackets, no marks.
    public static func say(_ b: GrammarBlock, target: String) -> String {
        Translit.strip((b.line(target) ?? "").replacingOccurrences(of: "[", with: "").replacingOccurrences(of: "]", with: ""))
    }

    // A title or a group as one plain string: they may quote the language learned in braces.
    public static func title(_ s: String, target: String, native: String, latin: Bool, accentMode: Int, keep: Bool = false) -> String {
        segments(s, target: target, native: native, latin: latin, accentMode: accentMode, keep: keep).map(\.text).joined()
    }
}

// The reference as the settings show it in the deck in use.
public extension Prefs {
    func refSegments(_ s: String, keep: Bool = false) -> [Grammar.Segment] {
        Grammar.segments(s, target: deck.target, native: deck.native, latin: latinFirst, accentMode: accentMode, keep: keep)
    }

    func refTitle(_ s: String) -> String {
        Grammar.title(s, target: deck.target, native: deck.native, latin: latinFirst, accentMode: accentMode)
    }

    func refEx(_ b: GrammarBlock, keep: Bool = false) -> (first: String, second: String) {
        Grammar.exLines(b, target: deck.target, native: deck.native, latin: latinFirst, accentMode: accentMode, keep: keep)
    }

    func refSay(_ b: GrammarBlock) -> String { Grammar.say(b, target: deck.target) }
}
