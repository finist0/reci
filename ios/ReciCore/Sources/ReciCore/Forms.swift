import Foundation

// The forms of a Serbian noun, made from its card when they are shown: the gender, the word and
// the stems its "forms" gives (gen. посла, pl. послови). Words the rules get wrong come ready
// from assets/forms.json. The counterpart of web/js/forms.js and data/Forms.kt; tests/forms.json
// keeps the three in step.
public enum Forms {
    public static let cases = ["nom", "gen", "dat", "acc", "voc", "ins", "loc"]

    // The seven cases in `cases` order, each with its variants.
    public typealias Row = [String: [String]]

    // collective: men named by a masculine in -а, counted with двојица, тројица, четворица.
    public struct Count: Equatable {
        public let one: String
        public let few: String
        public let many: String
        public let collective: Bool
    }

    public struct Paradigm: Equatable {
        public let gender: String
        public let animate: Bool
        public let irregular: Bool
        // The cell that shows what is irregular, as nom.pl (браћа of брат).
        public let special: String?
        // The plural is a collective noun (телад of теле).
        public let pluralCollective: Bool
        public let sg: Row?
        public let pl: Row?
        // нов agreeing with the noun in each cell.
        public let sgAdj: Row?
        public let plAdj: Row?
        public let count: Count?
    }

    public struct Ready {
        let gender: String
        let mark: Bool
        let special: String?
        let sg: String?
        let pl: String?
        let agree: [String: String]
    }

    // The choices the norm leaves open, from "rules" of forms.json.
    public struct Rules {
        let aPluralAgree: String
        let vocIca: String
    }

    // The question of a case and the word that typically governs it, and both for a living being
    // where they differ: у новој кући but о новом брату, новом оловком but са новим братом.
    public struct Case {
        let q: String
        let with: String
        let qLiving: String?
        let living: String?
    }

    // The words of a number in a row of the table: the word that governs the case, нов and the noun.
    public struct Phrase: Equatable {
        public let before: String
        public let adj: String
        public let noun: String
    }

    // A row of the table of forms: a case, its question and the phrase in each number.
    public struct TableRow: Equatable {
        public let caseName: String
        public let question: String
        public let sg: Phrase?
        public let pl: Phrase?
    }

    public struct Data {
        let agree: [String: String]
        let cases: [String: Case]
        let rules: Rules
        let irregular: [String: Ready]
        let cells: [String: [String: String]]
        let fleeting: Set<String>
        let noOv: Set<String>
        let ov: Set<String>
        let sgOnly: Set<String>
        let vocIco: Set<String>
        let sibAnimate: Set<String>
        let notPersons: Set<String>
        let vocAlways: Set<String>
        let hardC: Set<String>

        // The "nouns" of assets/forms.json.
        public static func parse(_ json: Foundation.Data) throws -> Data {
            let root = try JSONSerialization.jsonObject(with: json) as! [String: Any]
            let o = root["nouns"] as! [String: Any]
            let set = { (name: String) in Set(o[name] as! [String]) }
            let irregular = (o["irregular"] as! [String: [String: Any]]).mapValues { r in
                Ready(gender: r["gender"] as! String, mark: r["mark"] as? Bool ?? true, special: r["special"] as? String, sg: r["sg"] as? String,
                      pl: r["pl"] as? String, agree: r["agree"] as? [String: String] ?? [:])
            }
            let r = o["rules"] as! [String: String]
            let rules = Rules(aPluralAgree: r["aPluralAgree"]!, vocIca: r["vocIca"]!)
            let cases = (o["cases"] as! [String: [String: String]]).mapValues {
                Case(q: $0["q"]!, with: $0["with"]!, qLiving: $0["qLiving"], living: $0["living"])
            }
            return Data(agree: o["agree"] as! [String: String], cases: cases, rules: rules, irregular: irregular,
                        cells: o["cells"] as! [String: [String: String]], fleeting: set("fleeting"), noOv: set("noOv"), ov: set("ov"),
                        sgOnly: set("sgOnly"), vocIco: set("vocIco"), sibAnimate: set("sibAnimate"), notPersons: set("notPersons"),
                        vocAlways: set("vocAlways"), hardC: set("hardC"))
        }
    }

    // The stems of a card's "forms": words by tag (gen, pl, genPl, sg, dat, acc, ins, voc) and
    // what the bare labels say.
    public struct Hints {
        public var words: [String: [String]] = [:]
        public var indecl = false
        public var bare = false
        public var sgOnly = false
        public var gender: String?
        subscript(_ key: String) -> [String]? { words[key] }
    }

    private static let vowels = "аеиоуАЕИОУ"
    private static let soft = "јљњћђчџшжц"
    private static let velar: [Character: Character] = ["к": "ц", "г": "з", "х": "с"]
    private static let palatal: [Character: Character] = ["к": "ч", "г": "ж", "х": "ш", "ц": "ч"]
    private static let voiceless: [Character: Character] = ["б": "п", "з": "с"]
    // The instrumental of ствар, ноћ, смрт, мисао: стварју, ноћу, смрћу, мишљу.
    private static let jotations = [("ст", "шћ"), ("сл", "шљ"), ("сн", "шњ"), ("т", "ћ"), ("д", "ђ"), ("л", "љ"), ("н", "њ")]
    private static let tags = [
        "ген": "gen", "gen": "gen", "мн": "pl", "pl": "pl", "ед": "sg", "sg": "sg", "дат": "dat", "dat": "dat",
        "вин": "acc", "acc": "acc", "твор": "ins", "instr": "ins", "зв": "voc", "вок": "voc",
        "зват": "voc", "voc": "voc", "нескл": "indecl", "неизм": "indecl", "не склоняется": "indecl", "не мења се": "indecl",
        "indecl": "indecl", "зб": "coll", "собир": "coll", "coll": "coll", "collective": "coll",
        "м": "m", "m": "m", "ж": "f", "f": "f", "ср": "n", "n": "n", "р": "gender",
    ]
    private static let extended = ["време", "име", "раме", "семе", "племе", "виме", "бреме", "теме"]
    private static let tagRe = try! Regex("^(?:\\{([^}]+)\\}|([a-z]+|не мења се))\\.?\\s*(?:/\\s*)?")
    private static let pieceRe = try! Regex(",(?=\\s*(?:\\{|[a-z]+\\.))")
    private static let bracketRe = try! Regex("\\(([^)]*)\\)")
    private static let braceRe = try! Regex("\\{[^}]*\\}")
    private static let wordRe = try! Regex("^\\p{L}+$")
    private static let fleetingAcRe = try! Regex("[^аеиоу]ац$")
    private static let fleetingIzamRe = try! Regex("[аи]зам$")
    private static let erRe = try! Regex("[еи]р$")
    private static let loanRe = try! Regex("[^аеи]о$")
    private static let clusterRe = try! Regex("(нт|кт|пт|ерт)$")
    private static let unsibilarizedRe = try! Regex("([чћцт]к|зг|сх)$")
    private static let insertedRe = try! Regex("(гњ|шњ|см|чм|[^р]в)$")
    private static let collectiveERe = try! Regex("[^аеиоу]е$")
    private static let ethnonymRe = try! Regex("^\\p{Lu}.*(ез|уз)$")
    private static let pluralGramRe = try! Regex("(мн|pl)\\.?$")
    private static let genderGramRe = try! Regex("мн|pl|[.\\s]")
    private static let fleetingVelarRe = try! Regex("([^аеиоу])а([кгх])$")

    private static func has(_ s: String, _ re: Regex<AnyRegexOutput>) -> Bool { s.firstMatch(of: re) != nil }
    private static func drop(_ s: String, _ n: Int) -> String { String(s.dropLast(n)) }
    private static func isVowel(_ ch: Character?) -> Bool { ch.map { vowels.contains($0) } ?? false }

    // Vowels and the р that makes a syllable of its own (прст, врба).
    private static func vocalic(_ s: [Character], _ i: Int) -> Bool {
        isVowel(s[i]) || (s[i] == "р" && !isVowel(i > 0 ? s[i - 1] : "а") && !isVowel(i + 1 < s.count ? s[i + 1] : "а"))
    }

    private static func syllables(_ s: String) -> Int {
        let a = Array(s)
        return a.indices.filter { vocalic(a, $0) }.count
    }

    // к, г, х before -и: јунак -> јунаци; т and д go before the ц: тренутак -> тренуци.
    private static func sibilarized(_ stem: String) -> String {
        guard let end = stem.last, let to = velar[end] else { return stem }
        let s = drop(stem, 1)
        return (end == "к" && (s.last == "т" || s.last == "д") ? drop(s, 1) : s) + String(to)
    }

    // Two consonants close the stem and a vowel stands before them: девојк, but not дн or брд.
    private static func cluster(_ stem: String) -> Bool {
        let a = Array(stem)
        let n = a.count
        return n > 2 && !isVowel(a[n - 1]) && !isVowel(a[n - 2]) && !vocalic(a, n - 2) && (0..<(n - 2)).contains { vocalic(a, $0) }
    }

    private static func inserted(_ stem: String) -> String { drop(stem, 1) + "а" + String(stem.last!) + "а" }

    // Clusters that take no а between them in the gen. pl.: звезда, пошта, гошћа, грожђе.
    private static func spirant(_ stem: String) -> Bool { ["ст", "зд", "шт", "жд", "шћ", "жђ", "шц"].contains { stem.hasSuffix($0) } }

    // The stems a card's "forms" gives, by the tags before each: "{ген}. посла; {мн}. послови" or, in
    // the English deck, "gen. посла; pl. послови". A gen. after a pl. in the same part is the gen. pl.
    // A bracket with a word is a part of its own, (gen. чварака); one with labels only, (f.) or
    // ({собир}.), tells about the word before it and is dropped.
    public static func hints(_ forms: String) -> Hints {
        var out = Hints()
        let parts = Translit.strip(forms).replacing(bracketRe) { m -> String in
            let inner = String(m.output[1].substring ?? "")
            let cyrillic = inner.replacing(braceRe, with: "").unicodeScalars.contains { (0x400...0x52F).contains($0.value) }
            return cyrillic ? ";\(inner);" : ""
        }
        for part in parts.split(separator: ";", omittingEmptySubsequences: false) {
            var plural = false
            for piece in String(part).split(separator: pieceRe, omittingEmptySubsequences: false) {
                var found: [String] = []
                var rest = piece.trimmingCharacters(in: .whitespaces)
                while let m = rest.prefixMatch(of: tagRe),
                      let tag = tags[String(m.output[1].substring ?? m.output[2].substring ?? "")] {
                    found.append(tag)
                    rest = String(rest[m.range.upperBound...])
                }
                if found.isEmpty { continue }
                if found.contains("indecl") { out.indecl = true }
                if found.contains("pl") { plural = true }
                let words = rest.split(whereSeparator: { $0 == "," || $0 == "/" })
                    .map { $0.trimmingCharacters(in: .whitespaces) }
                    .filter { $0.wholeMatch(of: wordRe) != nil && $0 != "only" }
                let key = found.contains("gen") && plural ? "genPl" : found.contains("pl") ? "pl" : found[0]
                if words.isEmpty {
                    // {мн}. alone: a plural word, {ж}. {р}. {мн}. with its gender; {зб}. or {ед}. {ч}.
                    // (sg. only): no plural.
                    if key == "pl" { out.bare = true }
                    if key == "coll" || key == "sg" { out.sgOnly = true }
                    if out.gender == nil, let g = found.first(where: { ["m", "f", "n"].contains($0) }) { out.gender = g }
                    continue
                }
                if ["coll", "m", "f", "n", "gender", "indecl"].contains(key) { continue }
                for t in found.contains("acc") && key != "acc" ? [key, "acc"] : [key] where out.words[t] == nil { out.words[t] = words }
            }
        }
        return out
    }

    // A row of the ready tables: the seven cases in `cases` order, variants joined by "/".
    private static func row(_ s: String) -> Row {
        Dictionary(uniqueKeysWithValues: s.split(separator: " ").enumerated().map { (cases[$0.offset], $0.element.split(separator: "/").map(String.init)) })
    }

    private static func rowOf(_ forms: [String]...) -> Row { Dictionary(uniqueKeysWithValues: zip(cases, forms).map { ($0, $1) }) }

    private static func gender(_ gram: String) -> String? {
        let g = gram.replacing(genderGramRe, with: "")
        if g.hasPrefix("м") || g.hasPrefix("m") { return "m" }
        if g.hasPrefix("ж") || g.hasPrefix("f") { return "f" }
        if g.hasPrefix("ср") || g.hasPrefix("n") { return "n" }
        return nil
    }

    // A masculine without a gen. on its card: посао -> посл, пепео -> пепел, радио -> радиј, and the
    // fleeting а of -ац and -изам (странац -> странц, врабац -> врапц, читалац -> читаоц).
    private static func masculineStem(_ nom: String, _ data: Data) -> String? {
        if nom.hasSuffix("ао") { return drop(nom, 2) + "л" }
        if nom.hasSuffix("ео") { return drop(nom, 1) + "л" }
        if nom.hasSuffix("ио") { return drop(nom, 1) + "ј" }
        if isVowel(nom.last) { return nil }
        let fleeting = data.fleeting.contains(nom) || (has(nom, fleetingAcRe) && syllables(nom) > 1) || has(nom, fleetingIzamRe)
        if !fleeting { return nom }
        let a = Array(nom)
        let before = a[a.count - 3], end = a[a.count - 1]
        let moved: Character = before == "л" ? "о" : "кцчћтпсшфх".contains(end) ? voiceless[before] ?? before : before
        return drop(nom, 3) + String(moved) + String(end)
    }

    // бог -> боже, писац -> пишче; посао -> после, but ауто stays; Енглезу; лекару and лекаре. Where
    // the change would lose a т or ч of the stem, the vocative is the nominative: патак, хрчак.
    private static func masculineVocative(_ stem: String, _ nom: String) -> [String] {
        let ch = stem.last!
        if isVowel(nom.last) { return [ch == "л" && stem != drop(nom, 1) ? stem + "е" : nom] }
        if let to = palatal[ch] {
            let s = drop(stem, 1)
            if let b = s.last, "тч".contains(b) { return [nom] }
            return [(s.hasSuffix("с") ? drop(s, 1) + "ш" : s) + String(to) + "е"]
        }
        if soft.contains(ch) || nom.wholeMatch(of: ethnonymRe) != nil { return [stem + "у"] }
        if stem.hasSuffix("ар") && syllables(stem) > 1 { return [stem + "у", stem + "е"] }
        if has(stem, erRe) && syllables(stem) > 1 { return [stem + "у"] }
        return [stem + "е"]
    }

    // -ом after a hard consonant, -ем after a soft one but -ом again after е (месецом, јежом) and on
    // a ц that keeps no fleeting а (блицом, плацом, but мудрацем); радио -> радиом.
    private static func masculineInstrumental(_ stem: String, _ nom: String, _ data: Data) -> String {
        if nom.hasSuffix("ио") { return nom + "м" }
        if !soft.contains(stem.last!) { return stem + "ом" }
        let a = Array(stem)
        let dissimilated = a.count > 1 && a[a.count - 2] == "е" && !stem.hasSuffix("тељ")
        let c = a.last == "ц" && (!stem.hasSuffix("ац") || data.hardC.contains(nom))
        if stem == nom && (dissimilated || c) { return stem + "ом" }
        return stem + "ем"
    }

    private struct Numbers {
        var sg: Row?
        var pl: Row?
        var agree: [String: String] = [:]
        var collective = false
    }

    private static func masculine(_ nom: String, _ h: Hints, _ animate: Bool, _ data: Data) -> Numbers? {
        let gen = h["gen"]?.first
        if let gen, !gen.hasSuffix("а") { return nil }
        guard let stem = gen.map({ drop($0, 1) }) ?? masculineStem(nom, data) else { return nil }
        let sg = rowOf(
            [nom], [stem + "а"], [stem + "у"], [animate ? stem + "а" : nom],
            h["voc"] ?? masculineVocative(stem, nom), h["ins"] ?? [masculineInstrumental(stem, nom, data)], [stem + "у"]
        )
        let pl = h["pl"]?.first
        if let pl, pl.hasSuffix("а"), isVowel(nom.last) {
            // евро, евра: the plural of a loanword in -о, declined and agreeing as a neuter one.
            let p = drop(pl, 1)
            let plural = rowOf([pl], h["genPl"] ?? [pl], [p + "има"], [pl], [pl], [p + "има"], [p + "има"])
            return Numbers(sg: sg, pl: plural, agree: ["pl": "n.pl"])
        }
        let base: String
        if let pl {
            if !pl.hasSuffix("и") {
                guard let o = otherPlural(pl) else { return Numbers(sg: sg, pl: nil) }
                return Numbers(sg: sg, pl: o.pl, agree: ["pl": o.agree], collective: o.collective)
            }
            let p = drop(pl, 1)
            base = p == sibilarized(stem) ? stem : p
        } else if has(nom, loanRe) {
            // авокадо, танго: some loanwords in -о make the plural in -а, others in -и.
            return Numbers(sg: sg, pl: nil)
        } else if nom.hasSuffix("анин") {
            base = drop(stem, 2)
        } else if syllables(nom) == 1 || nom.hasSuffix("ао") ? !data.noOv.contains(nom) : data.ov.contains(nom) {
            base = soft.contains(stem.last!) ? (stem.hasSuffix("ц") && !data.hardC.contains(nom) ? drop(stem, 1) + "ч" : stem) + "ев" : stem + "ов"
        } else {
            base = stem
        }
        // момак, момка: the gen. pl. brings the а back, момака; агент -> агената.
        let fleeting = base == stem && stem != nom && !isVowel(nom.last)
        let genPl = fleeting ? nom + "а" : base == stem && has(base, clusterRe) ? inserted(base) : base + "а"
        let many = sibilarized(base)
        return Numbers(sg: sg, pl: rowOf(
            [many + "и"], h["genPl"] ?? [genPl], [many + "има"], [base + "е"], [many + "и"], [many + "има"], [many + "има"]
        ))
    }

    // Gen. pl. of a feminine in -а: кућа; after two consonants an а goes between them before к
    // (тачака, but наркоманки of a woman), in гњ, шњ, зм, см, чм, сн and before в (молитава, but
    // конзерви), elsewhere -и (вожњи, лампи); after -дб- both примедаба and примедби. The words
    // against it (сестара, оставки) are in "cells" of forms.json.
    private static func feminineGenPl(_ stem: String, _ person: Bool = false) -> [String] {
        if stem.hasSuffix("дб") || stem.hasSuffix("џб") { return [inserted(stem), stem + "и"] }
        if !cluster(stem) || spirant(stem) { return [stem + "а"] }
        let a = (stem.hasSuffix("к") && !person) || has(stem, insertedRe)
        return [a ? inserted(stem) : stem + "и"]
    }

    // Dat. and loc. sg.: девојци, књизи; but мачки, тезги, психи, тетки, and a living being in -ка
    // (новинарки, баки) unless it is in sibAnimate (мајци); приповеци and приповетки.
    private static func aDative(_ nom: String, _ stem: String, _ animate: Bool, _ data: Data) -> [String] {
        let living = animate && stem.hasSuffix("к") && !data.sibAnimate.contains(nom)
        if stem.hasSuffix("тк") && syllables(nom) > 2 && !living { return [sibilarized(stem) + "и", stem + "и"] }
        let keep = has(stem, unsibilarizedRe) || living
        return [(keep ? stem : sibilarized(stem)) + "и"]
    }

    private static func aDeclension(_ nom: String, _ h: Hints, _ masc: Bool, _ animate: Bool, _ data: Data) -> Numbers {
        let stem = drop(nom, 1)
        let dat = h["dat"] ?? aDative(nom, stem, animate, data)
        // -ице for a woman (учитељице), -ицо for one said of men and women alike (кукавицо).
        let ica = nom.hasSuffix("ица") && syllables(nom) > 2 && !data.vocIco.contains(nom)
        let voc = stem + (!masc && ica ? data.rules.vocIca : "о")
        return Numbers(
            sg: rowOf([nom], [stem + "е"], dat, h["acc"] ?? [stem + "у"], h["voc"] ?? [voc], h["ins"] ?? [stem + "ом"], dat),
            pl: rowOf([stem + "е"], h["genPl"] ?? feminineGenPl(stem, animate), [stem + "ама"], [stem + "е"], [stem + "е"], [stem + "ама"], [stem + "ама"])
        )
    }

    private static func jotated(_ stem: String) -> String {
        if let j = jotations.first(where: { stem.hasSuffix($0.0) }) { return drop(stem, j.0.count) + j.1 + "у" }
        if "пбвмф".contains(stem.last!) { return stem + "љу" }
        if "ћђљњ".contains(stem.last!) { return stem + "у" }
        return stem + "ју"
    }

    // ствар, мисао (мисли), со (соли): the i-declension.
    private static func iDeclension(_ nom: String, _ h: Hints) -> Numbers {
        let stem = h["gen"]?.first.map { drop($0, 1) } ?? (nom.hasSuffix("ао") ? drop(nom, 2) + "л" : nom)
        return Numbers(
            sg: rowOf([nom], [stem + "и"], [stem + "и"], [nom], [stem + "и"], h["ins"] ?? [jotated(stem)], [stem + "и"]),
            pl: rowOf([stem + "и"], h["genPl"] ?? [stem + "и"], [stem + "има"], [stem + "и"], [stem + "и"], [stem + "има"], [stem + "има"])
        )
    }

    // The plural a card gives that is another word, declined as itself: телад as a feminine on a
    // consonant, камење and дрвеће as a neuter in the singular, мачићи as a masculine plural. The first
    // two are collective nouns; collective says so.
    private static func otherPlural(_ pl: String) -> (pl: Row, agree: String, collective: Bool)? {
        let s = drop(pl, 1)
        if pl.hasSuffix("ад") { return (iDeclension(pl, Hints()).sg!, "f", true) }
        if has(pl, collectiveERe) { return (rowOf([pl], [s + "а"], [s + "у"], [pl], [pl], [s + "ем"], [s + "у"]), "n", true) }
        if pl.hasSuffix("ићи") { return (rowOf([pl], [s + "а"], [s + "има"], [s + "е"], [pl], [s + "има"], [s + "има"]), "m.pl", false) }
        return nil
    }

    // писмо -> писама, друштво -> друштава, but место -> места, поље -> поља.
    private static func neuterGenPl(_ stem: String) -> [String] {
        [cluster(stem) && !spirant(stem) && !"јљњ".contains(stem.last!) ? inserted(stem) : stem + "а"]
    }

    // село, поље, време (времена); теле (телета) and маче with the plural of another word, телад,
    // мачићи.
    private static func neuter(_ nom: String, _ h: Hints) -> Numbers? {
        let gen = h["gen"]?.first
        if let gen, !gen.hasSuffix("а") { return nil }
        if !nom.hasSuffix("о") && !nom.hasSuffix("е") { return nil }
        let pl = h["pl"]?.first
        let other = pl.flatMap { $0.hasSuffix("а") ? nil : otherPlural($0) }
        let stem = gen.map { drop($0, 1) }
            ?? (extended.contains { nom.hasSuffix($0) } ? drop(nom, 1) + "ен" : other != nil ? drop(nom, 1) + "ет" : drop(nom, 1))
        let isExtended = stem.count > nom.count - 1
        let sg = rowOf([nom], [stem + "а"], [stem + "у"], [nom], [nom], [stem + (!isExtended && nom.hasSuffix("е") ? "ем" : "ом")], [stem + "у"])
        if let other { return Numbers(sg: sg, pl: other.pl, agree: ["pl": other.agree], collective: other.collective) }
        if pl.map({ !$0.hasSuffix("а") }) ?? (stem.hasSuffix("ет") && isExtended) { return Numbers(sg: sg, pl: nil) }
        let many = pl.map { drop($0, 1) } ?? stem
        return Numbers(sg: sg, pl: rowOf([many + "а"], h["genPl"] ?? neuterGenPl(many), [many + "има"], [many + "а"], [many + "а"], [many + "има"], [many + "има"]))
    }

    // Pluralia tantum: новине, врата, сватови, груди. The gender comes from the card or, failing
    // that, from the ending; a plural in -и with the same gen. is a feminine one (чини).
    private static func pluralOnly(_ nom: String, _ h: Hints, _ g: String?) -> (gender: String, pl: Row)? {
        let genPl = h["genPl"] ?? h["gen"]
        let stem = drop(nom, 1)
        let byEnding: [Character: String] = ["и": "m", "е": "f", "а": "n"]
        guard let gender = g ?? h.gender ?? (nom.hasSuffix("и") && genPl?.first == nom ? "f" : byEnding[nom.last!]) else { return nil }
        let pl = { (gen: [String], obl: String, acc: String) -> (gender: String, pl: Row) in
            (gender: gender, pl: rowOf([nom], gen, [obl], [acc], [nom], [obl], [obl]))
        }
        if gender == "f" && nom.hasSuffix("е") { return pl(genPl ?? feminineGenPl(stem), stem + "ама", nom) }
        if gender == "f" && nom.hasSuffix("и") { return pl(genPl ?? [nom], stem + "има", nom) }
        if gender == "n" && nom.hasSuffix("а") { return pl(genPl ?? neuterGenPl(stem), stem + "има", nom) }
        if gender != "m" || !nom.hasSuffix("и") || (genPl == nil && "цзс".contains(stem.last!)) { return nil }
        guard let genPl else { return pl([stem + "а"], stem + "има", stem + "е") }
        // The gen. shows the stem the nominative sibilarized: чварци, чварака -> чварке; подаци,
        // података -> податке.
        let back = drop(genPl[0], 1).replacing(fleetingVelarRe) { m in
            String(m.output[1].substring ?? "") + String(m.output[2].substring ?? "")
        }
        return pl(genPl, stem + "има", (back.last.flatMap { velar[$0] } == stem.last ? back : stem) + "е")
    }

    private struct Made {
        var gender: String
        var sg: Row?
        var pl: Row?
        var agree: [String: String] = [:]
        var irregular = false
        var collective = false
        var special: String?
        var pluralCollective = false
    }

    // нов agreeing with the noun in each cell: новог брата but нови град.
    private static func adjective(_ data: Data, _ key: String, _ anim: Bool) -> Row {
        var r = row(data.agree[key]!)
        if anim { r["acc"] = r["gen"] }
        return r
    }

    private static func generated(_ gram: String, _ forms: String, _ nom: String, _ animate: Bool, _ data: Data) -> Made? {
        var h = hints(forms)
        // божић, gen. Божића: the forms follow the case of the word.
        if String(nom.first!) == nom.first!.lowercased() {
            h.words = h.words.mapValues { $0.map { $0.prefix(1).lowercased() + $0.dropFirst() } }
        }
        if h.indecl { return nil }
        let g = gender(gram)
        let plural = has(gram.trimmingCharacters(in: .whitespaces), pluralGramRe) || g == nil || (!h.sgOnly && (h["sg"] != nil
            || (g == "f" && nom.hasSuffix("е")) || (g == "m" && nom.hasSuffix("и") && (h.bare || (h["genPl"] != nil && h["pl"] == nil)))))
        if plural {
            // близанци, sg. близанац: the plural of the singular, when it gives this word.
            let byEnding: [Character: String] = ["и": "m", "е": "f", "а": "n"]
            if let sg = h["sg"]?.first, let one = generated(byEnding[nom.last!] ?? "", "", sg, animate, data), one.pl?["nom"]?.first == nom {
                return Made(gender: one.gender, sg: nil, pl: one.pl, agree: one.agree, collective: one.collective)
            }
            guard let q = pluralOnly(nom, h, g) else { return nil }
            return Made(gender: q.gender, sg: nil, pl: q.pl)
        }
        if g == "m" && (nom.hasSuffix("а") || h["gen"]?.first?.hasSuffix("е") == true) {
            // тата, судија: declined as a feminine, agreeing as a masculine in the singular; туриста
            // has the plural of a masculine, туристи.
            let r = aDeclension(nom, h, true, animate, data)
            let p = h["pl"]?.first.flatMap { $0.hasSuffix("и") ? drop($0, 1) : nil }
            let pl = p.map { p in rowOf([p + "и"], [p + "а"], [p + "има"], [p + "е"], [p + "и"], [p + "има"], [p + "има"]) } ?? r.pl
            return Made(gender: "m", sg: r.sg, pl: pl, agree: ["sg": "m", "pl": p == nil ? data.rules.aPluralAgree : "m.pl"],
                        collective: animate && !data.notPersons.contains(nom))
        }
        let made: Numbers?
        switch g {
        case "m": made = masculine(nom, h, animate, data)
        case "f": made = nom.hasSuffix("а") ? aDeclension(nom, h, false, animate, data) : iDeclension(nom, h)
        default: made = neuter(nom, h)
        }
        guard let r = made else { return nil }
        let pl = h.sgOnly || data.sgOnly.contains(nom) ? nil : r.pl
        return Made(gender: g!, sg: r.sg, pl: pl, agree: r.agree, pluralCollective: pl != nil && r.collective)
    }

    // The paradigm of a noun card, or nil where the rules cannot be trusted: an indeclinable, a
    // noun declined as an adjective (дежурни), a word of two, an ending the rules do not know. An
    // irregular word names its special cell (nom.pl of брат: браћа).
    // The card says whether the noun names a living being: only such a noun is called, so only it
    // gets a vocative, and the few others people are called by (душо, народе) in vocAlways.
    public static func noun(pos: String, cyr: String, gram: String, forms: String, anim: Bool, data: Data) -> Paradigm? {
        if pos != "noun" { return nil }
        let nom = Translit.strip(cyr)
        if nom.wholeMatch(of: wordRe) == nil { return nil }
        let p: Made
        if let ready = data.irregular[nom] {
            p = Made(gender: ready.gender, sg: ready.sg.map(row), pl: ready.pl.map(row), agree: ready.agree, irregular: ready.mark,
                     special: ready.special)
        } else {
            guard let made = generated(gram, forms, nom, anim, data) else { return nil }
            p = made
        }
        var sg = p.sg, pl = p.pl
        for (cell, f) in data.cells[nom] ?? [:] {
            let parts = cell.split(separator: ".").map(String.init)
            let forms = f.split(separator: "/").map(String.init)
            if parts[1] == "sg" { sg?[parts[0]] = forms } else { pl?[parts[0]] = forms }
        }
        // 1 кућа, 2-4 куће, 5 кућа: after 2-4 the form of the gen. sg. (града, куће, the nom. pl. of a
        // feminine too); men named by a masculine in -а take двојица, тројица, четворица and the gen. pl.
        // (двојица судија). A collective plural is counted with двоје, петоро: no forms here.
        var count: Count?
        if let sg, let pl, !p.pluralCollective {
            let few = p.collective ? pl["gen"]! : sg["gen"]!
            count = Count(one: sg["nom"]![0], few: few[0], many: pl["gen"]![0], collective: p.collective)
        }
        let called = { (r: Row?) -> Row? in
            guard var r, !anim, !data.vocAlways.contains(nom) else { return r }
            r["voc"] = []
            return r
        }
        return Paradigm(
            gender: p.gender, animate: anim, irregular: p.irregular, special: p.special, pluralCollective: p.pluralCollective,
            sg: called(sg), pl: called(pl),
            sgAdj: called(sg.map { _ in adjective(data, p.agree["sg"] ?? p.gender, p.gender == "m" && anim) }),
            plAdj: called(pl.map { _ in adjective(data, p.agree["pl"] ?? p.gender + ".pl", false) }),
            count: count
        )
    }

    // The rows of the table a card shows: each case with its question and, in each number, the word
    // that typically governs the case, нов and the noun (без нове куће, у новој кући, о новом брату,
    // новом оловком but са новим братом); a living being has its own question and word where the
    // case gives them. No vocative row where the noun has none. A number the noun lacks is nil.
    public static func table(_ p: Paradigm, _ data: Data) -> [TableRow] {
        cases.compactMap { c in
            let meta = data.cases[c]!
            let before = p.animate ? meta.living ?? meta.with : meta.with
            func phrase(_ forms: Row?, _ adj: Row?) -> Phrase? {
                guard let f = forms?[c], !f.isEmpty, let a = adj?[c]?.first else { return nil }
                return Phrase(before: before, adj: a, noun: f.joined(separator: " / "))
            }
            let sg = phrase(p.sg, p.sgAdj), pl = phrase(p.pl, p.plAdj)
            return sg == nil && pl == nil ? nil : TableRow(caseName: c, question: p.animate ? meta.qLiving ?? meta.q : meta.q, sg: sg, pl: pl)
        }
    }

    // The "adjectives" of assets/forms.json: the comparatives the rule of stem + -ији does not give
    // (variants joined by "/") with their sources, adjectives not compared, the adjectives in -и
    // with an adverb and those with a short form without one, possessives, the indefinite
    // nominative of an adjective in -и and the words the rules cannot decline.
    public struct AdjData {
        let comp: [String: [String]]
        let noComp: Set<String>
        let adverb: Set<String>
        let noAdverb: Set<String>
        let possessive: Set<String>
        let short: [String: String]
        let noTable: Set<String>
        // The nouns of the table: m, n, f -> singular and plural, and living, a living being.
        var table: [String: [String]] = [:]
        var living = ""

        public static func parse(_ json: Foundation.Data) throws -> AdjData {
            let root = try JSONSerialization.jsonObject(with: json) as! [String: Any]
            let o = root["adjectives"] as! [String: Any]
            let set = { (name: String) in Set(o[name] as! [String]) }
            let comp = (o["comp"] as! [String: [String]]).mapValues { $0[0].split(separator: "/").map(String.init) }
            let t = o["table"] as! [String: Any]
            return AdjData(comp: comp, noComp: set("noComp"), adverb: set("adverb"), noAdverb: set("noAdverb"), possessive: set("possessive"),
                           short: o["short"] as! [String: String], noTable: set("noTable"),
                           table: ["m", "n", "f"].reduce(into: [:]) { $0[$1] = t[$1] as? [String] }, living: t["living"] as! String)
        }
    }

    // What an adjective's "forms" gives first: the feminine and the neuter, "нова, ново"; labelled
    // forms may follow ("{сравн}. бољи", "{одр}. нови"), and an indeclinable has a label alone
    // ("{неизм}."), so it has none.
    public struct AdjHints: Equatable {
        public let fem: String
        public let neut: String
    }

    // The forms of an adjective: the indefinite and the definite nom. sg. m. (short, long), the
    // definite cases of each gender in each number (sg["m"]["acc"] for a lifeless noun, accLiving for
    // a living being), the comparison and the adverb.
    public struct Adjective: Equatable {
        public let short: String?
        public let long: String?
        public let possessive: Bool
        public let sg: [String: Row]
        public let accLiving: [String]
        public let pl: [String: Row]
        public let comp: [String]?
        public let sup: [String]?
        public let adverb: [String]?
        public let adverbComp: [String]?
    }

    private static let adjPairRe = try! Regex("^(\\p{L}+), (\\p{L}+)$")
    private static let skiRe = try! Regex("(ски|чки|шки)$")

    public static func adjHints(_ forms: String) -> AdjHints? {
        let first = Translit.strip(forms).replacingOccurrences(of: "{", with: "").replacingOccurrences(of: "}", with: "")
            .split(separator: ";", omittingEmptySubsequences: false)[0].trimmingCharacters(in: .whitespaces)
        guard let pair = first.wholeMatch(of: adjPairRe), let fem = pair.output[1].substring, let neut = pair.output[2].substring
        else { return nil }
        return AdjHints(fem: String(fem), neut: String(neut))
    }

    // The endings of the definite declension after the stem (Klajn 6.3, table 9), in `cases` order,
    // variants joined by "/": новог/новога, новом/новоме; after a soft consonant врућег/врућега,
    // врућем/врућему. The plural dat., ins. and loc. -има is said only without a noun: not shown.
    private static let adjHard = ["m": "и ог/ога ом/оме и и им ом/оме", "n": "о ог/ога ом/оме о о им ом/оме"]
    private static let adjSoft = ["m": "и ег/ега ем/ему и и им ем/ему", "n": "е ег/ега ем/ему е е им ем/ему"]
    private static let adjF = "а е ој у а ом ој"
    private static let adjPl = ["m": "и их им е и им им", "n": "а их им а а им им", "f": "е их им е е им им"]

    private static func declined(_ stem: String, _ endings: String) -> Row {
        Dictionary(uniqueKeysWithValues: endings.split(separator: " ").enumerated().map { i, e in
            (cases[i], e.split(separator: "/").map { stem + $0 })
        })
    }

    // The forms of an adjective card, or nil where the rules cannot be trusted: a card without its
    // feminine and neuter (an indeclinable, a word only of the feminine as трудна), a word in noTable.
    // The cases are those of the definite aspect, which alone is declined today; the indefinite one
    // is left only in the nom. sg. m. (and the acc. of a lifeless noun): short, "град је нов"
    // (Klajn 6.3.2). An adjective in -и has only the definite aspect (енглески, мали), a possessive
    // one only the indefinite nominative (мамин, but маминог).
    // Comparison: the comp list or the stem + -ији, the superlative with нај-; none for a possessive,
    // an adjective in noComp or one only definite unless comp names it. The adverb (Klajn 10.3) does
    // not follow the comparison: it is the neuter of an adjective with a short form (брзо, јавно)
    // unless noAdverb names it (златан); of one only definite, it is there only where the adverb list
    // names it, the masculine of one in -ски, -чки, -шки (енглески), else the neuter (лево, мало).
    // The adverb is compared where both it and the adjective are, with the comparative's neuter
    // (брже, мање; Klajn 10.6).
    public static func adjective(pos: String, cyr: String, forms: String, data: AdjData) -> Adjective? {
        if pos != "adj" { return nil }
        let lemma = Translit.strip(cyr)
        let h = adjHints(forms)
        guard lemma.wholeMatch(of: wordRe) != nil, let h, h.fem.hasSuffix("а"), !data.noTable.contains(lemma) else { return nil }
        let fem = h.fem, neut = h.neut
        let stem = drop(fem, 1)
        let soft = neut.hasSuffix("е")
        if neut != stem + (soft ? "е" : "о") { return nil }
        let definiteOnly = lemma.hasSuffix("и")
        if definiteOnly && lemma != stem + "и" { return nil }
        let possessive = data.possessive.contains(lemma)
        let e = soft ? adjSoft : adjHard
        var m = declined(stem, e["m"]!)
        if possessive { m["nom"] = [lemma]; m["acc"] = [lemma]; m["voc"] = [lemma] }
        let sg = ["m": m, "n": declined(stem, e["n"]!), "f": declined(stem, adjF)]
        let pl = adjPl.mapValues { declined(stem, $0) }
        let comp = data.comp[lemma] ?? (possessive || definiteOnly || data.noComp.contains(lemma) ? nil : [stem + "ији"])
        let adverb: [String]? = possessive ? nil
            : definiteOnly ? (data.adverb.contains(lemma) ? [has(lemma, skiRe) ? lemma : neut] : nil)
            : data.noAdverb.contains(lemma) ? nil : [neut]
        return Adjective(
            short: definiteOnly ? data.short[lemma] : lemma,
            long: possessive ? nil : stem + "и",
            possessive: possessive, sg: sg, accLiving: m["gen"]!, pl: pl,
            comp: comp, sup: comp?.map { "нај" + $0 },
            adverb: adverb,
            adverbComp: adverb == nil ? nil : comp?.map { drop($0, 1) + "е" }
        )
    }
}

extension Forms {
    // The "verbs" of assets/forms.json: the auxiliaries, the ready tables (each row the cells joined
    // by ", ", variants by "/", "-" for none), the verbs made of a ready one with a prefix, the
    // negated presents, and the lists of the imperatives, of the stems of the l-participle and of
    // the aorist the rules do not give, with their sources, and of the verbs with no imperative.
    public struct VerbData {
        let aux: [String: [String]]
        let irregular: [String: [String: Any]]
        let prefixed: [String: String]
        let neg: [String: String]
        let imperative: [String: [String]]
        let noImperative: Set<String>
        let lp: [String: [String]]
        let aor: [String: [String]]
        // The pronoun of each person, and the words a perfective present is said after.
        var persons: [String] = []
        var after: [String] = []

        public static func parse(_ json: Foundation.Data) throws -> VerbData {
            let root = try JSONSerialization.jsonObject(with: json) as! [String: Any]
            let o = root["verbs"] as! [String: Any]
            let set = { (name: String) in Set(o[name] as! [String]) }
            let listed = { (name: String) in (o[name] as! [String: [String]]).mapValues { $0[0].split(separator: "/").map(String.init) } }
            let aux = (o["aux"] as! [String: String]).mapValues { $0.components(separatedBy: ", ") }
            return VerbData(aux: aux, irregular: o["irregular"] as! [String: [String: Any]], prefixed: o["prefixed"] as! [String: String],
                            neg: o["neg"] as! [String: String], imperative: listed("imperative"), noImperative: set("noImperative"),
                            lp: listed("lp"), aor: listed("aor"),
                            persons: (o["persons"] as! String).components(separatedBy: ", "),
                            after: (o["after"] as! String).components(separatedBy: ", "))
        }
    }

    // What a verb's "forms" gives first: the 1st sg. and the 3rd pl. of the present ("радим, раде"),
    // or for a verb only of the 3rd person its 3rd sg. (sg3) and the 3rd pl. where given; lp: the
    // l-participle a label gives ("{прош}. рекао", "past рекао").
    public struct VerbHints: Equatable {
        public let sg1: String?
        public let pl3: String?
        public let sg3: String?
        public let lp: String?
    }

    // The forms of a verb, each a list of variants: the persons 1sg 2sg 3sg 1pl 2pl 3pl; lp the
    // l-participle m. f. n. sg., m. f. n. pl.; imp 2sg 1pl 2pl. A verb only of the 3rd person
    // (third) has empty lists in the other persons.
    public struct Verb: Equatable {
        public let aspect: String
        public let reflexive: Bool
        public let third: Bool
        public let irregular: Bool
        public let pres: [[String]]
        public let lp: [[String]]
        public let fut: [[String]]
        public let imp: [[String]]?
        public let impNeg: [String]?
        public let adv: [String]?
        public let aor: [[String]]?
        public let presPf: [[String]]?
        public let neg: [[String]]?
    }

    private static let thirdBeforeRe = try! Regex("^(3 л\\.|3rd pers\\.|безл\\.:|impers\\.:)\\s*")
    private static let anyBracketRe = try! Regex("\\s*\\([^)]*\\)")
    private static let seEndRe = try! Regex("\\s+се$")
    private static let pastRe = try! Regex("^(?:прош\\.|past)\\s+(\\p{L}+)(?:\\s+се)?$")
    private static let vowelTiRe = try! Regex("[аеиоу]ти$")
    private static let consonantTiRe = try! Regex("(сти|ћи)$")
    private static let jAfterVowelRe = try! Regex("ј[уе]$")
    private static let syllabicRRe = try! Regex("[^аеиоу]р$")
    private static let palatalAor: [Character: Character] = ["к": "ч", "г": "ж", "х": "ш"]

    private static func trimmed(_ s: some StringProtocol) -> String { s.trimmingCharacters(in: .whitespaces) }

    public static func verbHints(_ forms: String) -> VerbHints? {
        let parts = Translit.strip(forms).replacingOccurrences(of: "{", with: "").replacingOccurrences(of: "}", with: "")
            .split(separator: ";", omittingEmptySubsequences: false).map { trimmed($0) }
        let first = trimmed(parts[0].replacing(thirdBeforeRe, with: "").replacing(anyBracketRe, with: ""))
        let words = first.split(separator: ",", omittingEmptySubsequences: false).map { trimmed($0).replacing(seEndRe, with: "") }
        let lp = parts.dropFirst().lazy.compactMap { p in p.wholeMatch(of: pastRe).flatMap { $0.output[1].substring.map(String.init) } }.first
        let one = { (s: String?) -> String? in s.flatMap { $0.wholeMatch(of: wordRe) != nil ? $0 : nil } }
        if words.count == 2 && words[0].hasSuffix("м") {
            return one(words[0]) != nil && one(words[1]) != nil ? VerbHints(sg1: words[0], pl3: words[1], sg3: nil, lp: lp) : nil
        }
        // деси се; боли, боле; захладни, захладнело је: the 3rd sg. ends in a vowel (могу, хоћу and
        // свиђа ми are none), and a second form is the 3rd pl. only as one word of the present, not the
        // past.
        let pl3 = one(words.count > 1 ? words[1] : nil).flatMap { $0.hasSuffix("о") ? nil : $0 }
        return one(words[0]).flatMap { "аеи".contains($0.last!) ? VerbHints(sg1: nil, pl3: pl3, sg3: $0, lp: lp) : nil }
    }

    private static func cells(_ s: String) -> [[String]] {
        s.components(separatedBy: ",").map { c in trimmed(c) == "-" ? [] : trimmed(c).components(separatedBy: "/") }
    }

    // The stem of the past and the aorist of a verb in -сти or -ћи: the 3rd pl. without -у, and
    // without the н of -нем (падну -> пад, стигну -> стиг; Klajn 9.6.2.1, 9.8.1).
    private static func consonantStem(_ pl3: String, _ sg1: String) -> String {
        let b = drop(pl3, 1)
        return b.hasSuffix("н") && sg1.hasSuffix("нем") ? drop(b, 1) : b
    }

    // The l-participle from its stem: -о after a vowel or the р that makes a syllable (умр-о), -ао
    // after a consonant, and бо of бости (*бо-о); the other genders and numbers with -ла, -ло, -ли,
    // -ле, -ла (Klajn 9.8.1, 9.11.2.1).
    private static func participle(_ stem: String) -> [String] {
        let m = isVowel(stem.last) ? (stem.last == "о" ? stem : stem + "о") : has(stem, syllabicRRe) ? stem + "о" : stem + "ао"
        return [m, stem + "ла", stem + "ло", stem + "ли", stem + "ле", stem + "ла"]
    }

    // The stems of the l-participle (Klajn 9.8.1), the masculine's and the others': the infinitive
    // without -ти where a vowel ends it (писа-о, виде-о, but умре -> умр-о where the present has
    // -рем); otherwise the 3rd pl. without -у and without the т or д before it (плет-у -> пле-о,
    // пад-ну -> па-о), but -раст-ао, -рас-ла.
    private static func lpStems(_ inf: String, _ sg1: String, _ pl3: String?, _ data: VerbData) -> [(String, String)]? {
        if let l = data.lp[inf] { return l.map { ($0, $0) } }
        if has(inf, vowelTiRe) {
            let b = drop(inf, 2)
            let s = sg1.hasSuffix("рем") && b.hasSuffix("ре") ? drop(b, 1) : b
            return [(s, s)]
        }
        guard has(inf, consonantTiRe), let pl3 else { return nil }
        if drop(pl3, 1).hasSuffix("раст") { return [(drop(pl3, 1), drop(pl3, 2))] }
        let b = consonantStem(pl3, sg1)
        let s = b.hasSuffix("д") || b.hasSuffix("т") ? drop(b, 1) : b
        return [(s, s)]
    }

    // The aorist (Klajn 9.6.2): a stem on a vowel takes -х, -, -, -смо, -сте, -ше (урадих, уради);
    // one on a consonant, of a verb in -сти or -ћи, -ох, -е, -е, -осмо, -осте, -оше with к, г, х
    // turned to ч, ж, ш before -е (рекох, рече; стигох, стиже).
    private static func aorist(_ stem: String) -> [String] {
        if isVowel(stem.last) { return ["х", "", "", "смо", "сте", "ше"].map { stem + $0 } }
        let pal = drop(stem, 1) + String(palatalAor[stem.last!] ?? stem.last!) + "е"
        return [stem + "ох", pal, pal, stem + "осмо", stem + "осте", stem + "оше"]
    }

    private static func aoristStems(_ inf: String, _ sg1: String, _ pl3: String?, _ data: VerbData) -> [String]? {
        if let l = data.aor[inf] { return l }
        if has(inf, vowelTiRe) { return [drop(inf, 2)] }
        if has(inf, consonantTiRe), let pl3 { return [consonantStem(pl3, sg1)] }
        return nil
    }

    // The imperative from the 3rd pl. (Klajn 9.5.1): -ју or -је (always after a vowel) give -ј (чекају ->
    // чекај, броје -> број), all others the stem with -и (пишу -> пиши, мисле -> мисли), and a 3rd pl.
    // in -у turns к, г, х to ц, з, с (пеку -> пеци; Klajn 9.5.1.1), but пишке -> пишки. The list gives the ones the length of a vowel decides (гаје -> гаји) and the
    // double ones (седи, седни).
    private static func imperative(_ inf: String, _ pl3: String, _ data: VerbData) -> [[String]] {
        let before = Array(pl3)[pl3.count - 2]
        let two = data.imperative[inf]
            ?? (has(pl3, jAfterVowelRe) ? [drop(pl3, 1)] : [drop(pl3, 2) + String(pl3.hasSuffix("у") ? velar[before] ?? before : before) + "и"])
        return [two, two.map { $0 + "мо" }, two.map { $0 + "те" }]
    }

    private static func aspectOf(_ gram: String) -> String? {
        switch gram.filter({ !$0.isWhitespace }) {
        case "двувид.", "impf./pf.": return "both"
        case "сов.", "pf.": return "pf"
        case "несов.", "impf.": return "impf"
        default: return nil
        }
    }

    private struct ReadyVerb {
        let mark: Bool
        let pres: [[String]]?, presPf: [[String]]?, lp: [[String]]?, fut: [[String]]?, imp: [[String]]?, adv: [String]?, aor: [[String]]?
    }

    // The ready table of an irregular verb, or of one made from it with a prefix (продати from дати,
    // појести from јести): the prefix goes before each form.
    private static func readyTable(_ inf: String, _ data: VerbData) -> ReadyVerb? {
        guard let base = data.irregular[inf] != nil ? inf : data.prefixed[inf], let t = data.irregular[base] else { return nil }
        let pre = String(inf.dropLast(base.count))
        // A row of dashes is none: no imperative of моћи.
        let rows = { (k: String) -> [[String]]? in
            guard let s = t[k] as? String, s.contains(where: { $0 != "-" && $0 != "," && !$0.isWhitespace }) else { return nil }
            return cells(s).map { $0.map { pre + $0 } }
        }
        return ReadyVerb(mark: (t["mark"] as? Bool) != false, pres: rows("pres"), presPf: rows("presPf"), lp: rows("lp"), fut: rows("fut"),
                         imp: rows("imp"), adv: rows("adv")?[0], aor: rows("aor"))
    }

    private static func only3(_ cells: [[String]]) -> [[String]] { cells.enumerated().map { $0 == 2 || $0 == 5 ? $1 : [] } }
    private static func no3pl(_ cells: [[String]]) -> [[String]] { cells.enumerated().map { $0 == 5 ? [] : $1 } }

    // The forms of a verb card, or nil where the rules cannot be trusted: no present on the card
    // (могу needs a table), a verb said with a dative pronoun (свиђа ми се), a word of two. A reflexive verb's forms come without се (reflexive says where it goes). pres: the
    // present from the stems of the card; fut: the future, fused (радићу, пашћу with с -> ш, Klajn
    // 9.6.6.1) or of two words after -ћи (доћи ћу); imp: none in noImperative nor of -авати, -ајем
    // (Klajn 9.11.1.6, n. 46); impNeg: "не ради, немој радити" for an imperfective, "немој урадити"
    // for a perfective (Klajn 9.5.1.3); adv: the present adverb, of an imperfective only (Klajn
    // 9.8.3); aor: the aorist, of a perfective only (Klajn 9.6.2). A verb only of the 3rd person
    // has those persons and no imperative nor adverb; its 3rd pl. only where the card gives it.
    public static func verb(pos: String, cyr: String, gram: String, forms: String, data: VerbData) -> Verb? {
        if pos != "verb" { return nil }
        let word = Translit.strip(cyr)
        let reflexive = word.hasSuffix(" се")
        let inf = reflexive ? drop(word, 3) : word
        guard inf.wholeMatch(of: wordRe) != nil, let aspect = aspectOf(gram) else { return nil }
        let ready = readyTable(inf, data)
        var pres: [[String]], lp: [[String]], fut: [[String]], imp: [[String]]?, aor: [[String]]?, adv: [String]?
        var third = false
        var sg1: String? = nil
        if let ready {
            pres = ready.pres!; lp = ready.lp!; fut = ready.fut!; imp = ready.imp; aor = ready.aor; adv = ready.adv
        } else {
            guard let h = verbHints(forms) else { return nil }
            third = h.sg1 == nil
            let s1 = h.sg1 ?? (h.sg3! + "м")
            sg1 = h.sg1
            // A verb only of the 3rd person in -ем without its 3rd pl. on the card has it from the 3rd
            // sg. (преде -> преду, Klajn 9.6.1); a stem of the past or the aorist may need it.
            let pl3 = h.pl3 ?? (s1.hasSuffix("ем") ? drop(s1, 2) + "у" : nil)
            let st = drop(s1, 1)
            pres = [[s1], [st + "ш"], [st], [st + "мо"], [st + "те"], pl3.map { [$0] } ?? []]
            guard let stems = lpStems(inf, s1, pl3, data) else { return nil }
            lp = (0..<6).map { i in stems.map { participle(i == 0 ? $0.0 : $0.1)[i] } }
            let fb: String? = inf.hasSuffix("ћи") ? nil : { let b = drop(inf, 2); return b.hasSuffix("с") ? drop(b, 1) + "ш" : b }()
            fut = data.aux["future"]!.map { a in [fb.map { $0 + a } ?? "\(inf) \(a)"] }
            let noImp = third || data.noImperative.contains(inf) || (inf.hasSuffix("авати") && s1.hasSuffix("ајем"))
            imp = noImp ? nil : pl3.map { imperative(inf, $0, data) }
            adv = pl3.map { [$0 + "ћи"] }
            aor = aoristStems(inf, s1, pl3, data).map { st2 in (0..<6).map { i in st2.map { aorist($0)[i] } } }
            if third {
                pres = only3(pres); fut = only3(fut); aor = aor.map(only3)
                if h.pl3 == nil { pres = no3pl(pres); fut = no3pl(fut); aor = aor.map(no3pl) }
            }
        }
        if aspect == "pf" || third { adv = nil }
        if aspect == "impf" { aor = nil }
        let se = reflexive ? " се" : ""
        // немати, the negation of имати itself (its present heads the neg row of имати), is not negated.
        let negative = sg1 != nil && data.neg.values.contains { $0.components(separatedBy: ",")[0] == sg1 }
        // имати is negated by немати: немај, not не имај, made from the 3rd pl. of its negated present.
        let not = ready == nil ? data.neg[inf].map { imperative(inf, cells($0)[5][0], data)[0][0] } : nil
        let impNeg = negative ? nil : imp.map { aspect == "pf" ? ["немој\(se) \(inf)"] : ["\(not ?? "не \($0[0][0])")\(se)", "немој\(se) \(inf)"] }
        return Verb(aspect: aspect, reflexive: reflexive, third: third, irregular: ready?.mark == true, pres: pres, lp: lp, fut: fut,
                    imp: imp, impNeg: impNeg, adv: adv, aor: aor, presPf: ready?.presPf, neg: data.neg[inf].map(cells))
    }

    // The perfect or the conditional of a verb (kind "perfect" or "conditional" of aux in forms.json):
    // in each person the l-participle of each gender with the auxiliary, two genders in the 1st person
    // and three in the others (Klajn 9.5.2, 9.6.4): радио сам, радила сам; радио би, радила би, радило би.
    // A reflexive verb has се after the auxiliary, and in the 3rd sg. of the perfect instead of it:
    // смејао сам се, but смејао се (Klajn 9.6.4). Variants of the participle follow one another
    // within a gender. A verb only of the 3rd person has those persons.
    public static func compound(_ v: Verb, kind: String, data: VerbData) -> [[String]] {
        let se = v.reflexive ? " се" : ""
        return data.aux[kind]!.enumerated().map { i, a in
            let at = i < 3 ? 0 : 3
            let genders = i == 0 || i == 3 ? [0, 1] : [0, 1, 2]
            if v.third && (i % 3 != 2 || v.pres[i].isEmpty) { return [] }
            return genders.flatMap { g in v.lp[at + g].map { p in kind == "perfect" && v.reflexive && i == 2 ? "\(p) се" : "\(p) \(a)\(se)" } }
        }
    }
}

// Tables of an adjective and a verb, the rows the screens show.
extension Forms {
    static let tableCases = ["nom", "gen", "dat", "acc", "ins", "loc"]
    static let genders = ["m", "n", "f"]

    // A cell of the table of an adjective: the genders side by side with the same forms; living is
    // the masculine accusative for a living being (новог брата), beside forms for a thing.
    public struct AdjCell: Equatable {
        public var genders: [String]
        public let forms: [String]
        public let living: [String]?
    }

    // A row of the table of an adjective: the cases whose forms are all the same, and their cells.
    public struct AdjRow: Equatable {
        public var cases: [String]
        public let cells: [AdjCell]
    }

    // agreeSg, agreePl: the nominative with a noun of each gender, m, n, f (нови, град); living: the
    // noun after the accusative of a living being (новог брата).
    public struct AdjTable: Equatable {
        public let sg: [AdjRow]
        public let pl: [AdjRow]
        public let agreeSg: [[String]]
        public let agreePl: [[String]]
        public let living: String
    }

    // The rows of one number: a row a case, but cases whose forms are all the same share one (the
    // dat. and loc. of the singular, the dat., ins. and loc. of the plural), placed at the first of
    // them. The cells go m, n, f, and genders side by side with the same forms share one (новог/новога
    // of m and n). The vocative is the nominative and has no row. The masculine accusative has, beside
    // the form for a thing (нови град), living: the one for a living being (новог брата).
    static func adjRows(_ num: [String: Row], _ accLiving: [String]?) -> [AdjRow] {
        var rows: [AdjRow] = []
        for c in tableCases {
            var cells: [AdjCell] = []
            for g in genders {
                let cell = AdjCell(genders: [g], forms: num[g]![c]!, living: c == "acc" && g == "m" ? accLiving : nil)
                if let prev = cells.last, prev.forms == cell.forms, prev.living == cell.living {
                    cells[cells.count - 1].genders.append(g)
                } else {
                    cells.append(cell)
                }
            }
            if let i = rows.firstIndex(where: { $0.cells == cells }) {
                rows[i].cases.append(c)
            } else {
                rows.append(AdjRow(cases: [c], cells: cells))
            }
        }
        return rows
    }

    // The table of an adjective's forms (adjTable in web/js/forms.js, data/Forms.kt): the rows of
    // the singular and of the plural, and the nominative with a noun of each gender.
    public static func adjTable(_ a: Adjective, data: AdjData) -> AdjTable {
        func agree(_ num: [String: Row], _ i: Int) -> [[String]] { genders.map { [num[$0]!["nom"]![0], data.table[$0]![i]] } }
        return AdjTable(sg: adjRows(a.sg, a.accLiving), pl: adjRows(a.pl, nil), agreeSg: agree(a.sg, 0), agreePl: agree(a.pl, 1), living: data.living)
    }

    // A person of a section of the table of a verb: its pronoun and its forms.
    public struct VerbRow: Equatable {
        public let label: String
        public let text: String
    }

    // A section of the table of a verb: its id, the reference topic that explains it or nil, whether
    // it pairs a person of the singular with the same of the plural (grid), its rows (nil where the
    // verb lacks the person) and a line under them.
    public struct VerbSection: Equatable {
        public let id: String
        public let topic: String?
        public let grid: Bool
        public let rows: [VerbRow?]
        public let note: String?
    }

    // The forms of one person, its variants joined by " / ": радио / радила сам where the auxiliary is
    // the same after each.
    static func joined(_ forms: [String]) -> String {
        func split(_ f: String) -> (String, String) {
            guard let r = f.range(of: " ") else { return (f, f) }
            return (String(f[..<r.lowerBound]), String(f[r.upperBound...]))
        }
        let tails = forms.map { split($0).1 }
        if forms.count > 1, forms.allSatisfy({ $0.contains(" ") }), tails.allSatisfy({ $0 == tails[0] }) {
            return forms.map { split($0).0 }.joined(separator: " / ") + " " + tails[0]
        }
        return forms.joined(separator: " / ")
    }

    // The table of a verb's forms (verbTable in web/js/forms.js, data/Forms.kt), its sections in the
    // order shown: the present (with a perfective one after да, ако: да урадим, ако урадим), the
    // perfective present and the negated one of бити and the like, the perfect, the future (ја ћу
    // радити = радићу), the conditional, the imperative (with its negation: не ради, немој радити),
    // the adverb and the aorist. A section the verb lacks is left out. inf is the infinitive without
    // се. A clitic stands second in its clause, after a pronoun where there is one: ја се смејем, ја
    // сам радио, but смејаћу се. So the present, the aorist and the compound tenses have the pronoun
    // of each person (label), with се and the auxiliary right after it; the future and the
    // imperative, whose forms carry a clitic or are said without a pronoun, have none and се after
    // the form. The imperative has only three persons, which its rows alone would not tell apart:
    // each is labelled with its pronoun in brackets, (ти) ради, as a pronoun it is said without.
    public static func verbTable(_ v: Verb, data: VerbData, inf: String) -> [VerbSection] {
        let se = v.reflexive ? " се" : ""
        let p = data.persons
        let seFirst = v.reflexive ? "се " : ""
        func said(_ cells: [[String]]) -> [VerbRow?] {
            cells.enumerated().map { i, c in c.isEmpty ? nil : VerbRow(label: p[i], text: seFirst + joined(c)) }
        }
        func bare(_ cells: [[String]]) -> [VerbRow?] {
            cells.map { c in c.isEmpty ? nil : VerbRow(label: "", text: joined(c.map { $0 + se })) }
        }
        // ја сам радио / радила, он се смејао: the auxiliary (and се) the compound form ends in, then
        // the l-participles.
        func compoundRows(_ kind: String) -> [VerbRow?] {
            compound(v, kind: kind, data: data).enumerated().map { i, c in
                guard let head = c.first?.split(separator: " ", maxSplits: 1).last else { return nil }
                let lp: [String] = c.map { String($0.split(separator: " ", maxSplits: 1)[0]) }
                return VerbRow(label: p[i], text: String(head) + " " + lp.joined(separator: " / "))
            }
        }
        let first = v.pres.first { !$0.isEmpty }?[0]
        var out: [VerbSection] = []
        let present = inf == "бити" ? "biti" : "present"
        let after = v.aspect == "pf" && first != nil ? data.after.map { "\($0)\(se) \(first!)" }.joined(separator: ", ") : nil
        out.append(VerbSection(id: "present", topic: present, grid: true, rows: said(v.pres), note: after))
        if let pf = v.presPf { out.append(VerbSection(id: "presPf", topic: present, grid: true, rows: said(pf), note: nil)) }
        if let neg = v.neg { out.append(VerbSection(id: "neg", topic: "negation", grid: true, rows: said(neg), note: nil)) }
        out.append(VerbSection(id: "perfect", topic: "perfect", grid: false, rows: compoundRows("perfect"), note: nil))
        let fut = v.third || v.fut[0].isEmpty ? nil
            : "\(p[0]) \(data.aux["future"]![0])\(se) \(inf) = \(joined(v.fut[0].map { $0 + se }))"
        out.append(VerbSection(id: "future", topic: "future", grid: true, rows: bare(v.fut), note: fut))
        out.append(VerbSection(id: "conditional", topic: "conditional", grid: false, rows: compoundRows("conditional"), note: nil))
        if let imp = v.imp {
            // The persons of its rows: 2sg, 1pl, 2pl, each labelled with its pronoun in brackets.
            let told = bare(imp).enumerated().map { i, r in r.map { VerbRow(label: i < 3 ? "(\(p[[1, 3, 4][i]]))" : "", text: $0.text) } }
            out.append(VerbSection(id: "imperative", topic: "imperative", grid: false, rows: told,
                                   note: v.impNeg?.joined(separator: ", ")))
        }
        if let adv = v.adv { out.append(VerbSection(id: "adverb", topic: nil, grid: false, rows: bare([adv]), note: nil)) }
        if let aor = v.aor { out.append(VerbSection(id: "aorist", topic: nil, grid: true, rows: said(aor), note: nil)) }
        return out
    }
}

// MARK: Stored tables: pronouns, numerals and the words of a Russian deck

extension Forms {
    // A table of a word stored whole (storedTable in web/v220/forms.js): its sections and the
    // remark under them. A section: id, title (a UI string, or nil for the only one), the heads of
    // its columns (UI strings, none for a single one), its rows and what their labels are ("cases",
    // "ui" for UI strings, "words" for words of the language); a row: its label, which may be empty,
    // and its cells; a cell: its lines, each the forms and the note after them, and the columns it
    // spans.
    public struct StoredLine: Equatable {
        public let text: String
        public var note = ""
    }

    public struct StoredCell: Equatable {
        public let lines: [StoredLine]
        public var span = 1
    }

    public struct StoredRow: Equatable {
        public let label: String
        public let cells: [StoredCell]
    }

    public struct StoredSection: Equatable {
        public let id: String
        public let title: String?
        public let head: [String]
        public let rows: [StoredRow]
        public var labels = "cases"
    }

    public struct StoredNote: Equatable {
        public let id: String
        public let example: String
    }

    public struct StoredTable: Equatable {
        public let sections: [StoredSection]
        public let note: StoredNote?
    }

    // The cases of a language in the order of its rows, the nouns after the accusative of a thing
    // and of a living being ("град", "брата") by number, the examples of the remarks and, for
    // Russian, the labels of the rows of a verb (persons, past, imperative) and its auxiliary
    // (future).
    struct StoredLang: Sendable {
        let cases: [String]
        let nouns: [String: [String]]
        let notes: [String: String]
        var verb: [String: [String]] = [:]
    }

    // assets/forms-ru.json: the tables of the words of the decks that teach Russian, by the key of
    // the card.
    public struct RussianData: Sendable {
        let words: [String: [String: String]]
        let lang: StoredLang

        public static func parse(_ json: Foundation.Data) throws -> RussianData {
            let root = try JSONSerialization.jsonObject(with: json) as? [String: Any]
            let verbs = ["persons", "past", "imperative", "future"]
            guard let words = root?["words"] as? [String: [String: String]], let l = root?["lang"] as? [String: Any],
                  let cases = l["cases"] as? [String], let nouns = l["nouns"] as? [String: [String]],
                  let notes = l["notes"] as? [String: String],
                  let verb = l.filter({ verbs.contains($0.key) }) as? [String: [String]], verb.count == verbs.count
            else { throw CocoaError(.fileReadCorruptFile) }
            return RussianData(words: words, lang: StoredLang(cases: cases, nouns: nouns, notes: notes, verb: verb))
        }
    }

    // The "stored" of assets/forms.json, an entry a word: its rows by name (sg, pl, m, n, f, mPl,
    // nPl, fPl, living, note), and the lang of Serbian.
    public struct StoredData {
        let pronouns: [String: [String: String]]
        let numerals: [String: [String: String]]
        let lang: StoredLang

        public static func parse(_ json: Foundation.Data) throws -> StoredData {
            let root = try JSONSerialization.jsonObject(with: json) as! [String: Any]
            let o = root["stored"] as! [String: Any]
            let t = (root["adjectives"] as! [String: Any])["table"] as! [String: Any]
            let lang = StoredLang(cases: Forms.cases, nouns: ["sg": [(t["m"] as! [String])[0], t["living"] as! String]],
                                  notes: o["notes"] as! [String: String])
            return StoredData(pronouns: o["pronouns"] as! [String: [String: String]],
                              numerals: o["numerals"] as! [String: [String: String]], lang: lang)
        }
    }

    private static let genderHeads = ["м. р.", "ср. р.", "ж. р."]
    private static let numberHeads = ["sg": "ед. ч.", "pl": "мн. ч."]

    // A row of a stored table: a cell for each case of the language, "-" for none, variants joined
    // by "/".
    private static func storedRow(_ s: String) -> [[String]] {
        s.split(separator: " ").map { $0 == "-" ? [] : $0.split(separator: "/").map(String.init) }
    }

    // The forms of a living being in the accusative, with the notes after those of a thing and
    // after them.
    private struct Living {
        let forms: String
        let notes: [String]
    }

    // A column of the rows of the cases, and the forms of a living being where it tells them apart.
    private struct Column {
        let row: String
        var living: Living?
    }

    // The rows of the cases: a row for each case some column has a form in.
    private static func caseRows(_ columns: [Column], _ cases: [String]) -> [StoredRow] {
        let cells = columns.map { storedRow($0.row) }
        return cases.enumerated().compactMap { i, c -> StoredRow? in
            let row = cells.enumerated().map { k, col -> StoredCell in
                let forms = i < col.count ? col[i] : []
                // An accusative that tells a thing from a living being shows both.
                let living = c == "acc" ? columns[k].living : nil
                if forms.isEmpty { return StoredCell(lines: []) }
                if let living {
                    return StoredCell(lines: [StoredLine(text: forms.joined(separator: " / "), note: living.notes[0]),
                                              StoredLine(text: living.forms, note: living.notes[1])])
                }
                return StoredCell(lines: [StoredLine(text: forms.joined(separator: " / "))])
            }
            return row.contains { !$0.lines.isEmpty } ? StoredRow(label: c, cells: row) : nil
        }
    }

    // Neighbouring cells with the same forms become one, as the genders an adjective's form is the
    // same in.
    private static func merged(_ rows: [StoredRow]) -> [StoredRow] {
        rows.map { r in
            var out: [StoredCell] = []
            for c in r.cells {
                if let prev = out.last, prev.lines == c.lines { out[out.count - 1].span += 1 } else { out.append(c) }
            }
            return StoredRow(label: r.label, cells: out)
        }
    }

    // The sections of a Russian word beside its cases: the rows of its entry, each a section of one
    // column, a row for each cell; labels as in StoredSection, names those of its rows.
    private struct OtherRow {
        let id: String
        let title: String
        let labels: String
        let names: (StoredLang) -> [String]
    }

    private static let otherRows: [OtherRow] = [
        OtherRow(id: "short", title: "Краткая форма", labels: "ui") { _ in ["м. р.", "ж. р.", "ср. р.", "мн. ч."] },
        OtherRow(id: "comp", title: "Сравнительная степень", labels: "ui") { _ in [""] },
        OtherRow(id: "pres", title: "Настоящее время", labels: "words") { $0.verb["persons"]! },
        OtherRow(id: "past", title: "Прошедшее время", labels: "words") { $0.verb["past"]! },
        OtherRow(id: "fut", title: "Будущее время", labels: "words") { $0.verb["persons"]! },
        OtherRow(id: "imp", title: "Повелительное наклонение", labels: "words") { $0.verb["imperative"]! },
        OtherRow(id: "ger", title: "Деепричастие", labels: "ui") { _ in [""] },
    ]

    // The table of a word stored whole: e, its entry; inf, the infinitive with its stress. A word
    // declined by number has the rows "sg" and "pl", either may be missing; one declined by gender
    // too has "m", "n", "f" for the singular and "mPl", "nPl", "fPl" for the plural, or "pl" where
    // its genders are alike there, and the accusative of a living being in "living" and "plLiving".
    // A Russian word has the rows of otherRows too; the future of an imperfective is made here.
    static func storedTable(_ e: [String: String], lang: StoredLang, inf: String) -> StoredTable {
        var sections: [StoredSection] = []
        func living(_ row: String, _ number: String) -> Living? {
            e[row].map { Living(forms: $0.replacingOccurrences(of: "/", with: " / "), notes: lang.nouns[number]!.map { "(\($0))" }) }
        }
        func genders(_ names: [String], _ of: Living?) -> [StoredRow] {
            let columns = names.enumerated().map { i, n in Column(row: e[n]!, living: i == 0 ? of : nil) }
            return merged(caseRows(columns, lang.cases))
        }
        let both = e["m"] != nil && (e["mPl"] != nil || e["pl"] != nil)
        if e["m"] != nil {
            sections.append(StoredSection(id: "sg", title: both ? "Единственное число" : nil, head: genderHeads,
                                          rows: genders(["m", "n", "f"], living("living", "sg"))))
        }
        if e["mPl"] != nil {
            sections.append(StoredSection(id: "pl", title: both ? "Множественное число" : nil, head: genderHeads,
                                          rows: genders(["mPl", "nPl", "fPl"], nil)))
        } else if both {
            sections.append(StoredSection(id: "pl", title: "Множественное число", head: [],
                                          rows: caseRows([Column(row: e["pl"]!, living: living("plLiving", "pl"))], lang.cases)))
        } else {
            let nums = ["sg", "pl"].filter { e[$0] != nil }
            if e["m"] == nil && !nums.isEmpty {
                let columns = nums.map { Column(row: e[$0]!, living: living($0 == "pl" ? "plLiving" : "living", $0)) }
                sections.append(StoredSection(id: "cases", title: nil, head: nums.count > 1 ? nums.map { numberHeads[$0]! } : [],
                                              rows: caseRows(columns, lang.cases)))
            }
        }
        // A verb with no second person has only the persons of its present in the future too; one
        // whose present lacks the first alone (дерзи́ть) says it there.
        let said = e["pres"]?.split(separator: " ").map(String.init)
        let future = said.map { p in
            lang.verb["future"]!.enumerated().map { i, b in p[i] == "-" && p[1] == "-" ? "-" : b + " " + inf }
        }
        for o in otherRows {
            var cells = e[o.id]?.split(separator: " ").map(String.init) ?? []
            if cells.isEmpty && o.id == "fut", let future { cells = future }
            if cells.isEmpty { continue }
            let names = o.names(lang)
            let rows = cells.enumerated().compactMap { i, c -> StoredRow? in
                if c == "-" { return nil }
                return StoredRow(label: names[i], cells: [StoredCell(lines: [StoredLine(text: c.replacingOccurrences(of: "/", with: " / "))])])
            }
            sections.append(StoredSection(id: o.id, title: o.title, head: [], rows: rows, labels: o.labels))
        }
        return StoredTable(sections: sections, note: e["note"].map { StoredNote(id: $0, example: lang.notes[$0]!) })
    }

    // The stored table of a Serbian pronoun or numeral card, or nil for a word without one.
    public static func pronounTable(pos: String, cyr: String, data: StoredData) -> StoredTable? {
        let set = pos == "pron" ? data.pronouns : pos == "num" ? data.numerals : [:]
        return set[Translit.strip(cyr)].map { storedTable($0, lang: data.lang, inf: cyr) }
    }

    // The stored table of a card of a deck that teaches Russian, or nil for a word without one;
    // inf, the word with its stress.
    public static func russianTable(key: String, inf: String, data: RussianData) -> StoredTable? {
        data.words[key].map { storedTable($0, lang: data.lang, inf: inf) }
    }
}
