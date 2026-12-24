import Foundation

// Text helpers, the same as in the Android app and the web version.
public enum Translit {
    private static let latin: [Character: String] = [
        "а": "a", "б": "b", "в": "v", "г": "g", "д": "d", "ђ": "đ", "е": "e", "ж": "ž", "з": "z",
        "и": "i", "ј": "j", "к": "k", "л": "l", "љ": "lj", "м": "m", "н": "n", "њ": "nj", "о": "o",
        "п": "p", "р": "r", "с": "s", "т": "t", "ћ": "ć", "у": "u", "ф": "f", "х": "h", "ц": "c",
        "ч": "č", "џ": "dž", "ш": "š",
    ]

    private static func isUpper(_ s: String?) -> Bool { s.map { $0 != $0.lowercased() } ?? false }
    private static func isLetter(_ s: String?) -> Bool { s.map { $0.lowercased() != $0.uppercased() } ?? false }

    // Stress marks are combining characters and pass through: ку̏ћа -> kȕća.
    public static func toLatin(_ text: String) -> String {
        let s = text.decomposedStringWithCanonicalMapping.unicodeScalars.map { String($0) }
        var out = ""
        for (i, ch) in s.enumerated() {
            guard let c = ch.lowercased().first, ch.count == 1, let lat = latin[c] else {
                out += ch
                continue
            }
            if !isUpper(ch) {
                out += lat
                continue
            }
            // Љ, Њ, Џ become "LJ" inside an all-caps word and "Lj" otherwise.
            let next = i + 1 < s.count ? s[i + 1] : nil
            let prev = i > 0 ? s[i - 1] : nil
            let allCaps = isUpper(next) || ((next == nil || !isLetter(next)) && isUpper(prev))
            out += allCaps ? lat.uppercased() : lat.prefix(1).uppercased() + lat.dropFirst()
        }
        return out.precomposedStringWithCanonicalMapping
    }

    private static let russian = Set("ёйщъыьэюяЁЙЩЪЫЬЭЮЯ")

    // A Serbian text of the interface. It has no marks around foreign words as cards do: a word
    // with a letter Serbian lacks is Russian, as the name of the app, and stays as written.
    public static func textToLatin(_ text: String) -> String {
        var out = "", word = ""
        func endWord() {
            out += word.contains { russian.contains($0) } ? word : toLatin(word)
            word = ""
        }
        for c in text {
            if c.isLetter {
                word.append(c)
            } else {
                endWord()
                out.append(c)
            }
        }
        endWord()
        return out
    }

    private static let stress: Set<String> = ["\u{30F}", "\u{311}", "\u{300}", "\u{301}"]

    // The marks of full accentuation on a sample vowel, with their names for t().
    public static let legend: [(mark: String, name: String)] = [
        ("а̏", "краткое нисходящее"),
        ("а̀", "краткое восходящее"),
        ("а̑", "долгое нисходящее"),
        ("а́", "долгое восходящее"),
        ("а̄", "долгий безударный гласный"),
    ]

    // Keeps where the stress falls and drops its type and the length marks.
    public static func placeOnly(_ acc: String) -> String {
        var out = ""
        for sc in acc.decomposedStringWithCanonicalMapping.unicodeScalars {
            let ch = String(sc)
            if stress.contains(ch) { out += "\u{301}" } else if ch != "\u{304}" { out += ch }
        }
        return out.precomposedStringWithCanonicalMapping
    }

    private static let vowels = "аеиоурАЕИОУРяюыэёЯЮЫЭЁ"

    // Drops the marks of Cyrillic vowels and Serbian р only: the acute of ć or of Montenegrin с́ is part of the letter.
    public static func strip(_ text: String) -> String { strip(text, vowels) }

    // Text copied from a card, in either script: pasted elsewhere the marks only get in the way.
    public static func copied(_ text: String) -> String { strip(text, vowels + "aeiourAEIOUR") }

    private static func strip(_ text: String, _ vowels: String) -> String {
        let s = text.decomposedStringWithCanonicalMapping.unicodeScalars
        var out = String.UnicodeScalarView()
        var vowel = false
        for sc in s {
            let mark = stress.contains(String(sc)) || sc == "\u{304}"
            if !mark || !vowel { out.append(sc) }
            if sc.properties.generalCategory != .nonspacingMark { vowel = vowels.unicodeScalars.contains(sc) }
        }
        return out.count == s.count ? text : String(out).precomposedStringWithCanonicalMapping
    }

    // Text with stress marks as the accent setting wants it: 0 as is, 1 the place only, 2 none.
    public static func showAccents(_ text: String, _ mode: Int) -> String {
        mode == 0 ? text : mode == 1 ? placeOnly(text) : strip(text)
    }

    // The line of forms of a card ("{ген}. човека; {мн}. људи") with the stress marks its formsAcc
    // gives: each word of the line that is an entry of formsAcc without its marks takes them. The
    // {...} parts are another language and stay as they are.
    public static func withForms(_ forms: String, _ formsAcc: [String]) -> String {
        if formsAcc.isEmpty { return forms }
        var by: [String: String] = [:]
        for a in formsAcc { by[strip(a)] = a }
        var out = ""
        var word = ""
        var brace = false
        func flush() {
            out += by[word] ?? word
            word = ""
        }
        for ch in forms {
            if brace {
                out.append(ch)
                if ch == "}" { brace = false }
            } else if ch == "{" {
                flush()
                brace = true
                out.append(ch)
            } else if ch.isLetter || ch.unicodeScalars.contains(where: { $0.properties.generalCategory == .nonspacingMark }) {
                word.append(ch)
            } else {
                flush()
                out.append(ch)
            }
        }
        flush()
        return out
    }

    // {...} in a card's text holds words of the deck's other language: Russian quoted in a
    // Serbian note, a Russian gloss in the forms of a Serbian word. Each part keeps the script of
    // its own language.
    public static func mixed(_ text: String, _ own: (String) -> String, _ other: (String) -> String) -> String {
        guard text.contains("{") else { return own(text) }
        var out = ""
        var rest = Substring(text)
        while let open = rest.firstIndex(of: "{"), let close = rest[open...].firstIndex(of: "}") {
            out += own(String(rest[..<open])) + other(String(rest[rest.index(after: open)..<close]))
            rest = rest[rest.index(after: close)...]
        }
        return out + own(String(rest))
    }

    // The text as typed in a search: without the braces.
    public static func plain(_ text: String) -> String { text.filter { $0 != "{" && $0 != "}" } }
}

// How text is shown under the current settings.
public extension Prefs {
    private func inTarget(_ s: String) -> String { latinFirst && deck.target == "sr" ? Translit.toLatin(s) : s }
    private func inNative(_ s: String) -> String { latinFirst && deck.serbianInNative ? Translit.toLatin(s) : s }

    // Text in the language learned: Serbian in the script the user reads first.
    func primary(_ cyr: String) -> String { Translit.mixed(cyr, inTarget, inNative) }

    // Text in the user's own language: a translation, a note, a grammar label.
    func native(_ text: String) -> String { Translit.mixed(text, inNative, inTarget) }

    func headword(_ w: Word) -> String {
        if w.imported { return w.cyr }
        // A note's title is in the user's language.
        if w.pos == "note" { return native(w.cyr) }
        return primary(w.acc.isEmpty ? w.cyr : Translit.showAccents(w.acc, accentMode))
    }

    // Text that may carry stress marks: an example, a note.
    func marked(_ text: String) -> String { Translit.showAccents(text, accentMode) }

    // A word a card refers to, stressed as given or as on its own card when there is one.
    func linked(_ word: String, acc: String = "", _ target: Word?) -> String {
        if !acc.isEmpty { return primary(marked(acc)) }
        guard let a = target?.acc, !a.isEmpty else { return primary(word) }
        return primary(marked(a))
    }

    func secondary(_ cyr: String) -> String? {
        guard showBothScripts, deck.target == "sr" else { return nil }
        return latinFirst ? cyr : Translit.toLatin(cyr)
    }
}

// An edit of a message that would pass the server's limit keeps as much of the inserted text as
// fits, as a browser does with maxlength. The limit counts UTF-16 units, as the server does; the
// text is cut at whole characters, so no emoji is cut in half.
public enum MessageLimit {
    public static func fit(old: String, new: String, limit: Int) -> String {
        if new.utf16.count <= limit { return new }
        let o = Array(old), n = Array(new)
        var head = 0
        while head < o.count && head < n.count && o[head] == n[head] { head += 1 }
        var tail = 0
        while tail < o.count - head && tail < n.count - head && o[o.count - 1 - tail] == n[n.count - 1 - tail] { tail += 1 }
        let kept = String(n[..<head]), end = String(n[(n.count - tail)...])
        var room = limit - kept.utf16.count - end.utf16.count
        var inserted = ""
        for ch in n[head..<(n.count - tail)] {
            room -= ch.utf16.count
            if room < 0 { break }
            inserted.append(ch)
        }
        return kept + inserted + end
    }
}
