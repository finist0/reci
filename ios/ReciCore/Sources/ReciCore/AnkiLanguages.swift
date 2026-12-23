import Foundation

struct AnkiLanguages {
    struct Guess {
        var tag: String?
        var confidence: String = "unknown"
    }
    private struct Profile {
        var words: Set<String>, grams: [String: Int]
    }
    private var indexed = [String: Profile]()
    private var stems = [String: Set<String>]()
    private var weights = [String: Int]()
    private static let lang = try! NSRegularExpression(pattern: #"(?i)<[a-z][^<>]*?\s(?:xml:)?lang\s*=\s*["']?([a-z]{2,8})\b"#)
    private static let url = try! NSRegularExpression(pattern: #"(?i)https?://\S+"#)
    private static let word = try! NSRegularExpression(pattern: #"\p{L}[\p{L}\p{M}]*"#)
    // Close languages of one script that a short list mixes up: a few Serbian verbs read as
    // Ukrainian more often than as Serbian. Each has the letters of the others that it lacks: a
    // sample with them is not in that language. Serbian is written in both scripts.
    private static let confusable = [
        "cy": ["ru": "ъіїєґђјљњћџ", "uk": "ыэёъђјљњћџ", "bg": "ыэёіїєґђјљњћџ", "sr": "ыэёъьйщюяіїєґ"],
        "la": ["sr": "ąęłńśźżwy", "hr": "ąęłńśźżwy", "bs": "ąęłńśźżwy", "pl": "čđšžv"],
    ]
    // Russian writes a hard sign only before these vowels, Bulgarian mostly elsewhere.
    private static func foreign(_ word: String, _ tag: String, _ missing: String) -> [Unicode.Scalar] {
        let plain = tag == "ru" ? word.replacingOccurrences(of: "ъ(?=[еёюя])", with: "", options: .regularExpression) : word
        return plain.unicodeScalars.filter(missing.unicodeScalars.contains)
    }
    private static func named(_ tag: String, _ labels: [String]) -> Bool {
        labels.contains(tag) || aliases[tag]?.split(separator: " ").contains(where: { labels.contains(String($0)) }) == true
    }
    private static let cyrillicStress = try! NSRegularExpression(pattern: #"([\u0400-\u052f])[\u0300\u0301]+"#)
    private static func tokens(_ text: String) -> [String] {
        let folded = text.precomposedStringWithCanonicalMapping.lowercased()
            .replacingOccurrences(of: "ς", with: "σ")
            .replacingOccurrences(of: "ѐ", with: "е").replacingOccurrences(of: "ѝ", with: "и")
        let normalized = cyrillicStress.stringByReplacingMatches(in: folded, range: NSRange(folded.startIndex..., in: folded), withTemplate: "$1") as NSString
        return word.matches(in: normalized as String, range: NSRange(location: 0, length: normalized.length)).map { normalized.substring(with: $0.range) }
    }
    private static func grams(_ words: [String]) -> [String: Int] {
        var counts = [String: Int]()
        for token in words {
            let chars = Array(("^" + token + "$").unicodeScalars)
            for i in 2..<chars.count {
                let g = String(String.UnicodeScalarView(chars[i - 2...i]))
                counts[g, default: 0] += 1
            }
        }
        return counts
    }
    init(_ profiles: [String: String]) {
        for (tag, text) in profiles {
            let words = Self.tokens(text), counts = Self.grams(words)
            // Cyrillic stems would give Serbian a bonus unavailable to its neighbours.
            if ["bs","hr","sr"].contains(tag) {
                for word in words where word.utf16.count >= 4 && word.unicodeScalars.allSatisfy({ Self.script($0) == "la" }) {
                    stems[String(decoding: word.utf16.prefix(4), as: UTF16.self), default: []].insert(tag)
                }
            }
            for g in counts.keys { weights[g, default: 0] += 1 }
            indexed[tag] = Profile(words: Set(words), grams: counts)
        }
        weights = weights.mapValues { 100 / $0 }
    }

    private static func script(_ scalar: Unicode.Scalar) -> String? {
        switch scalar.value {
        case 0xac00...0xd7a3, 0x1100...0x11ff: return "ko"
        case 0x3041...0x30ff: return "ja"
        case 0x3400...0x9fff: return "zh"
        case 0x370...0x3ff, 0x1f00...0x1fff: return "el"
        case 0x5d0...0x5ea: return "he"
        case 0x600...0x6ff: return "ar"
        case 0x900...0x97f: return "hi"
        case 0xe01...0xe5b: return "th"
        case 0x10d0...0x10ff: return "ka"
        case 0x531...0x587: return "hy"
        case 0x400...0x4ff: return "cy"
        case 0x61...0x7a, 0xc0...0x24f: return "la"
        default: return nil
        }
    }
    private static let distinctive = [("ur", "ٹڈڑںے"), ("fa", "پچژگ"), ("sr", "ђћ"), ("uk", "їєґ"), ("ru", "ыэё")]
    // Language names by tag, in English, German, Serbian, Russian and the language
    // itself: they name a field, a deck or a text-to-speech hint.
    static let aliases = [
        "en": "english englisch engleski английский",
        "fr": "french français francuski французский",
        "de": "german deutsch nemački немецкий",
        "ru": "russian russisch русский ruski",
        "sr": "serbian српски srpski сербский",
        "bs": "bosnian bosanski боснийский",
        "hr": "croatian hrvatski хорватский",
        "bg": "bulgarian български болгарский",
        "uk": "ukrainian українська украинский",
        "es": "spanish español španski испанский",
        "it": "italian italiano итальянский",
        "pt": "portuguese português португальский",
        "pl": "polish polski польский",
        "tr": "turkish türkçe турецкий",
    ]
    private static let endings = ["und-sl": ["ški", "ška", "ško"],
        "und-nl": ["en", "lijk", "heid", "tje", "baar"],
        "und-sv": ["ning", "het", "ande", "igt"], "fr": ["er", "oir", "eux", "euse", "ement", "ique"],
        "it": ["are", "ere", "ire", "zione", "zioni", "ando", "endo"],
        "es": ["ar", "er", "ir", "ción", "iendo", "ado"],
        "pt": ["ar", "er", "ir", "ção", "ções", "ando", "ado"],
        "de": ["ung", "ungen", "chen", "lich", "keit", "heit", "ieren"],
        "en": ["ing", "ness", "less", "ful", "ly", "tion"],
        "pl": ["ać", "ić", "ość", "owy"],
        "tr": ["mak", "mek", "lar", "ler", "lık", "lik"]]
    private static let latin = [("de", "ßäöü"), ("es", "ñ¿¡"), ("pt", "ãõ"), ("fr", "œèêë"), ("it", "ìò"), ("pl", "łśźżęą"), ("tr", "ğşı"), ("bs hr sr", "đčć")]
    private static func scriptOf(_ text: String) -> String {
        var histogram = [String: Int](), total = 0
        for c in text.unicodeScalars {
            switch c.properties.generalCategory {
            case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter: break
            default: continue
            }
            total += 1
            if let tag = script(c) { histogram[tag, default: 0] += 1 }
        }
        let kana = histogram["ja", default: 0]
        if kana > 0 && (kana + histogram["zh", default: 0]) * 4 >= total * 3 { return "ja" }
        let cy = histogram["cy", default: 0], la = histogram["la", default: 0]
        if cy > 0 && la > 0 && (cy + la) * 4 >= total * 3 && cy * 4 < total * 3 && la * 4 < total * 3 && text.unicodeScalars.contains(where: "ђћ".unicodeScalars.contains) { return "sr" }
        return histogram.first { $0.value * 4 >= total * 3 }?.key ?? ""
    }

    // Evenly spaced cards of a pass whose length is known only at its end:
    // every stride-th card, and the stride doubles whenever the sample fills up.
    struct Sample {
        private(set) var words = [String](), meanings = [String]()
        private var seen = 0, stride = 1
        private var title: String?, shared = true
        var sharedTitle: String { shared ? title ?? "" : "" }

        mutating func add(_ card: AnkiCard) {
            let title = self.title ?? card.sections.first?.name.components(separatedBy: "::").first ?? ""
            self.title = title
            shared = shared && !title.isEmpty && card.sections.allSatisfy { $0.name == title || $0.name.hasPrefix(title + "::") }
            defer { seen += 1 }
            guard seen % stride == 0 else { return }
            words.append(card.word)
            // The notes of a dictionary entry are in the learned language.
            meanings.append(Word.importedSenses(card.meaning).map { AnkiMarkup.plain($0.text) }.joined(separator: "\n"))
            guard words.count >= 400 else { return }
            words = words.enumerated().filter { $0.offset % 2 == 0 }.map(\.element)
            meanings = meanings.enumerated().filter { $0.offset % 2 == 0 }.map(\.element)
            stride *= 2
        }
    }

    // The language hints of the learned and the translation field of each note
    // type: their names, their tts languages and the lang attributes in the
    // first notes.
    struct Hints {
        private let source: AnkiSource, mappings: [String: AnkiMapping]
        private var tags = [String: [Set<String>]](), seen = [String: Int]()
        init(_ source: AnkiSource, _ mappings: [String: AnkiMapping]) {
            self.source = source
            self.mappings = mappings
        }

        mutating func add(_ n: AnkiNote) {
            guard let m = mappings[n.notetypeId] else { return }
            let indices = [m.word, m.meaning]
            if tags[n.notetypeId] == nil {
                let names = source.types[n.notetypeId]?.fields ?? []
                tags[n.notetypeId] = indices.map { i -> Set<String> in
                    let field = names.indices.contains(i) ? names[i] : ""
                    return [field, source.hints[n.notetypeId]?[field] ?? ""]
                }
            }
            guard source.html, seen[n.notetypeId, default: 0] < 200 else { return }
            seen[n.notetypeId, default: 0] += 1
            for (side, i) in indices.enumerated() where n.fields.indices.contains(i) {
                let raw = n.fields[i] as NSString
                if let match = AnkiLanguages.lang.firstMatch(in: raw as String, range: NSRange(location: 0, length: raw.length)) {
                    tags[n.notetypeId]?[side].insert(raw.substring(with: match.range(at: 1)))
                }
            }
        }

        private func joined(_ side: Int) -> String {
            tags.keys.sorted().compactMap { tags[$0]?[side].sorted().joined(separator: " ") }.joined(separator: " ")
        }
        var learned: String { joined(0) }
        var translation: String { joined(1) }
    }

    // course is the pair learned now, [learned, translation]: within a confusable group a
    // "possible" guess gives way to its language of the same role, else to the other one, but
    // never to the language of the other column or one the letters rule out. A guess that a
    // field or the deck names stays: many right guesses are only "possible".
    func pair(_ sample: Sample, learnedHint: String = "", translationHint: String = "", course: [String] = []) throws -> (learned: Guess, translation: Guess) {
        let word = try guess(sample.words, hint: learnedHint, title: sample.sharedTitle)
        let meaning = try guess(sample.meanings, hint: translationHint)
        let learned = preferCourse(word, sample.words, hint: learnedHint + " " + sample.sharedTitle, course, other: meaning.tag)
        return (learned, preferCourse(meaning, sample.meanings, hint: translationHint, Array(course.reversed()), other: learned.tag))
    }

    private func preferCourse(_ guess: Guess, _ values: [String], hint: String, _ order: [String], other: String?) -> Guess {
        guard guess.confidence == "possible", let tag = guess.tag, !Self.named(tag, Self.tokens(hint)),
              let sample = Self.sampled(values), let lacks = Self.confusable[sample.script], let own = lacks[tag] else { return guess }
        // One word speaks for the guess when its language has the letter. A letter that it lacks as
        // well may come with a loan word, as in "hobby", so only the second such word counts.
        for pick in order where pick != other {
            guard let missing = lacks[pick] else { continue }
            let strange = sample.words.map { Self.foreign($0, pick, missing) }.filter { !$0.isEmpty }
            if strange.count < 2 && strange.allSatisfy({ $0.allSatisfy(own.unicodeScalars.contains) }) { return Guess(tag: pick, confidence: "possible") }
        }
        return guess
    }

    // Up to 200 evenly spaced distinct values with letters, their words and their script; nil
    // for fewer than three.
    private static func sampled(_ values: [String]) -> (unique: [String], words: [String], script: String)? {
        let n = min(200, values.count)
        var seen = Set<String>(), unique = [String]()
        for i in 0..<n {
            let sample = values[i * values.count / n].precomposedStringWithCanonicalMapping
            let value = url.stringByReplacingMatches(in: sample, range: NSRange(sample.startIndex..., in: sample), withTemplate: "")
            if word.firstMatch(in: value, range: NSRange(value.startIndex..., in: value)) != nil,
               seen.insert(value).inserted { unique.append(value) }
        }
        guard unique.count >= 3 else { return nil }
        let words = tokens(String(decoding: unique.joined(separator: " ").utf16.prefix(16000), as: UTF16.self))
        return (unique, words, scriptOf(words.joined()))
    }

    func guess(_ values: [String], hint: String = "", title: String = "") throws -> Guess {
        guard let sampled = Self.sampled(values) else { return Guess() }
        let (unique, words, script) = sampled
        let grams = Self.grams(words)
        guard !grams.isEmpty else { return Guess() }
        let joined = words.joined()
        func direct(_ tag: String) -> Guess { Guess(tag: tag, confidence: tag == "zh" || unique.count < 5 ? "possible" : "likely") }
        let labels = Self.tokens(hint)
        if (joined.unicodeScalars.contains("і") && joined.unicodeScalars.contains(where: "ыэ".unicodeScalars.contains)) || joined.unicodeScalars.contains(where: { "ѓќѕўәқңөұүһғĉĝĥĵŝŭ".unicodeScalars.contains($0) }) { return Guess() }
        if script == "zh" && labels.contains(where: { ["ja","japanese","日本語","японский"].contains($0) }) { return Guess(tag: "ja", confidence: "possible") }
        for (tag, chars) in Self.distinctive {
            let arabic = tag == "ur" || tag == "fa"
            guard script == (arabic ? "ar" : "cy") else { continue }
            let hits = words.filter { w in w.unicodeScalars.contains(where: chars.unicodeScalars.contains) }.count
            if hits >= (arabic ? 1 : 2) { return direct(tag) }
        }
        guard !script.isEmpty else { return Guess() }
        if script != "la" && script != "cy" { return direct(script) }
        let candidates = script == "cy" ? ["ru","bg","sr","uk","und-be","und-mk"] : ["en","de","fr","it","es","pt","tr","pl","bs","hr","sr","und-nl","und-sv","und-sl","und-cs","und-sk","und-eo"]
        var ranks = [(tag: String, score: Int, matches: Int, hinted: Bool)]()
        for tag in candidates {
            guard let p = indexed[tag] else { throw AnkiError("invalidMapping") }
            var weighted = 0, evidence = 0
            for (g, n) in grams {
                let w = n * (weights[g] ?? 100)
                evidence += w
                if p.grams[g] != nil { weighted += w }
            }
            let bonus = Self.latin.contains { tags, chars in tags.split(separator: " ").contains(Substring(tag)) && chars.unicodeScalars.contains(where: joined.unicodeScalars.contains) }
            let matches = words.filter(p.words.contains).count
            let morphology = words.filter { w in Self.endings[tag]?.contains(where: { w.hasSuffix($0) }) == true }.count
            let roots = words.filter { stems[String(decoding: $0.utf16.prefix(4), as: UTF16.self)] == Set([tag]) }.count
            let hinted = Self.named(tag, labels)
            var score = 180 * roots / words.count + 90 * morphology / words.count
            score += 100 * weighted / evidence + 180 * matches / words.count
            if bonus { score += 16 }
            ranks.append((tag, score, matches, hinted))
        }
        ranks.sort { $0.score > $1.score }
        let best = ranks[0], margin = best.score - ranks[1].score
        // Field metadata can corroborate the text leader. Shared vocabulary alone
        // needs both a clear lead and broad lexical coverage for high confidence.
        let regional = ["bs","hr","sr"].contains(best.tag)
        if regional, margin < 12, script == "la", unique.count >= 5, let sr = ranks.first(where: { $0.tag == "sr" }),
           sr.matches >= 2, best.score - sr.score < 12,
           ranks.filter({ best.score - $0.score < 18 }).allSatisfy({ ["bs","hr","sr"].contains($0.tag) }),
           Self.tokens(title.components(separatedBy:"::")[0]).contains(where: { word in
               Self.aliases["sr"]?.split(separator:" ").contains(Substring(word)) == true
           }) { return Guess(tag:"sr",confidence:"possible") }
        // A deck title that names one language outweighs a close language we do not
        // support: a list of German infinitives reads almost as well as Dutch.
        let titleWords = Self.tokens(title.components(separatedBy:"::")[0])
        let titled = ranks.filter { r in Self.aliases[r.tag]?.split(separator:" ").contains(where: { titleWords.contains(String($0)) }) == true }
        if titled.count == 1, titled[0].score >= 15, best.score - titled[0].score < 18,
           ranks.contains(where: { $0.tag.hasPrefix("und-") && best.score - $0.score < 18 }),
           ranks.filter({ best.score - $0.score < 18 }).allSatisfy({ $0.tag == titled[0].tag || $0.tag.hasPrefix("und-") }) {
            return Guess(tag: titled[0].tag, confidence: "possible")
        }
        let minimum = regional ? 12 : (best.hinted ? 2 : 4)
        if ranks.contains(where: { $0.tag.hasPrefix("und-") && best.score - $0.score < 18 }) || best.score < 15 || margin < minimum ||
            (unique.count < 5 && regional) { return Guess() }
        let likely = unique.count >= 5 && margin >= 60 && best.matches * 3 >= words.count * 2
        return Guess(tag: best.tag, confidence: likely ? "likely" : "possible")
    }
}
