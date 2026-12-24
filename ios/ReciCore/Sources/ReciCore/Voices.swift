import Foundation

// A system voice as the choice of a voice for an imported deck sees it: its name, its language
// tag and whether it speaks on the device.
public struct SystemVoice: Equatable {
    public let name: String
    public let tag: String
    public let local: Bool

    public init(name: String, tag: String, local: Bool) {
        self.name = name
        self.tag = tag
        self.local = local
    }
}

// The voice for the words of an imported deck (tests/speech-voices.json): only one that speaks on
// the device, so that the text of the deck never goes to a speech server; the counterpart of
// data/Voices.kt and web/v218/voices.js.
public enum Voices {
    private struct Tag {
        var lang: String
        var script: String?
        var region: String?
    }

    private static let cantonese: Set<String> = ["HK", "MO"]
    // Croatian and Bosnian voices read Serbian in Latin letters.
    private static let fallbacks = ["sr": ["hr", "bs"]]
    // The region of a deck that names none, for the languages whose voices come in several accents.
    private static let regions = ["bn": "BD", "de": "DE", "en": "US", "es": "ES", "fr": "FR", "nl": "NL", "pt": "BR"]

    private static func parse(_ tag: String, wanted: Bool) -> Tag {
        let parts = tag.replacingOccurrences(of: "_", with: "-").split(separator: "-", omittingEmptySubsequences: false).map(String.init)
        let first = parts[0].lowercased()
        let rest = parts.dropFirst()
        var t = Tag(lang: first == "no" ? "nb" : ImportLibrary.languageIdentity(first),
                    script: rest.first { $0.count == 4 && $0.allSatisfy(\.isLetter) }.map { $0.prefix(1).uppercased() + $0.dropFirst().lowercased() },
                    region: rest.first { $0.count == 2 && $0.allSatisfy(\.isLetter) || $0.count == 3 && $0.allSatisfy { $0.isASCII && $0.isNumber } }?.uppercased())
        // The Chinese of Hong Kong and Macau, and their voices, are Cantonese.
        if t.lang == "zh", let region = t.region, cantonese.contains(region) { t.lang = "yue" }
        // Chinese voices name a region, which tells their script; a deck of Chinese alone is simplified.
        if t.lang == "zh" {
            if t.script == nil { t.script = t.region.map { $0 == "TW" ? "Hant" : "Hans" } ?? (wanted ? "Hans" : nil) }
            if wanted && t.region == nil { t.region = t.script == "Hant" ? "TW" : "CN" }
        }
        if wanted && t.region == nil { t.region = regions[t.lang] }
        return t
    }

    // The voice picked and whether it reads Latin only, else nil.
    public static func pick(_ tag: String, _ voices: [SystemVoice]) -> (voice: SystemVoice, latin: Bool)? {
        let want = parse(tag, wanted: true)
        guard want.lang.range(of: #"\A(?:[a-z]{2,3}|[a-z]{5,8})\z"#, options: .regularExpression) != nil, want.lang != "und" else { return nil }
        let local = voices.filter(\.local).map { ($0, parse($0.tag, wanted: false)) }
        for (i, lang) in ([want.lang] + (fallbacks[want.lang] ?? [])).enumerated() {
            var best: SystemVoice?, score = -1
            for (voice, t) in local where t.lang == lang {
                let s = (want.script != nil && t.script == want.script ? 2 : 0) + (want.region != nil && t.region == want.region ? 1 : 0)
                if s > score { best = voice; score = s }
            }
            if let best { return (best, i > 0) }
        }
        return nil
    }

    // What is said of the headword of an imported card: up to the sense mark, without the
    // other control characters and the target of a link they mark, a leftover tag as a space.
    public static func spokenHeadword(_ text: String) -> String {
        let head = text.components(separatedBy: Word.senseMark)[0]
        return head.replacingOccurrences(of: #"\u0006[^\u001f]*\u001f|[\u0000-\u0008\u000e-\u001f\u007f]"#, with: "", options: .regularExpression)
            .replacingOccurrences(of: "<[^>]*>", with: " ", options: .regularExpression)
            .replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
