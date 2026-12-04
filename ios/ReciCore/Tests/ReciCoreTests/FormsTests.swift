import Foundation
import XCTest
@testable import ReciCore

// Noun, adjective and verb forms by tests/forms.json, tests/forms-adj.json, tests/forms-verbs.json
// and tests/forms-deck.json, which FormsTest.kt and web/tests/forms.test.mjs run too, and over
// every noun, adjective and verb of both Serbian decks.
final class FormsTests: XCTestCase {
    private static let fixture = Fixtures.json("tests/forms.json") as! [String: Any]
    private static let data = try! Forms.Data.parse(Data(contentsOf: Fixtures.assets.appendingPathComponent("forms.json")))
    private static let ru = nouns("words.json")
    private static let en = nouns("words-sr-en.json")

    private static let adjFixture = Fixtures.json("tests/forms-adj.json") as! [String: Any]
    private static let adjData = try! Forms.AdjData.parse(Data(contentsOf: Fixtures.assets.appendingPathComponent("forms.json")))
    private static let adjRu = words("words.json", "adj")
    private static let adjEn = words("words-sr-en.json", "adj")

    private static let verbFixture = Fixtures.json("tests/forms-verbs.json") as! [String: Any]
    private static let verbData = try! Forms.VerbData.parse(Data(contentsOf: Fixtures.assets.appendingPathComponent("forms.json")))
    private static let verbRu = words("words.json", "verb")
    private static let verbEn = words("words-sr-en.json", "verb")

    private static func nouns(_ file: String) -> [[String: Any]] { words(file, "noun") }

    private static func words(_ file: String, _ pos: String) -> [[String: Any]] {
        (Fixtures.json("app/app/src/main/assets/" + file) as! [[String: Any]]).filter { $0["pos"] as? String == pos }
    }

    private func forms(_ o: [String: Any]) -> Forms.Paradigm? {
        Forms.noun(pos: o["pos"] as? String ?? "noun", cyr: o["cyr"] as! String, gram: o["gram"] as? String ?? "",
                   forms: o["forms"] as? String ?? "", anim: o["anim"] as? Bool ?? false, data: Self.data)
    }

    // The words of a number in a row of the table as one phrase: без нове куће.
    private func phrase(_ x: Forms.Phrase?) -> String {
        x.map { [$0.before, $0.adj, $0.noun].filter { !$0.isEmpty }.joined(separator: " ") } ?? "-"
    }

    // A row as in the fixture; "-" stands for a case the noun has no form in.
    private func line(_ r: Forms.Row?) -> String? {
        r.map { r in Forms.cases.map { r[$0]!.isEmpty ? "-" : r[$0]!.joined(separator: "/") }.joined(separator: " ") }
    }

    // JSON values as text, so that a Bool and its NSNumber compare alike on Linux too.
    private func flat(_ v: Any?) -> String {
        if let s = v as? String { return s }
        if let a = v as? [String] { return a.joined(separator: "|") }
        if let b = v as? Bool { return String(b) }
        return "null"
    }

    private func flat(_ d: [String: Any]?) -> [String: String]? { d?.mapValues { flat($0) } }

    // The line of tests/forms-deck.json, as web/tests/forms-deck.mjs makes it.
    private func deckLine(_ p: Forms.Paradigm?) -> String? {
        guard let p else { return nil }
        let count = p.count.map { "\($0.one) \($0.few) \($0.many)" + ($0.collective ? " (двојица)" : "") }
        return [
            p.gender, p.animate ? "a" : "-", p.irregular ? "I" + (p.special.map { " " + $0 } ?? "") : "-",
            p.pluralCollective ? "C" : "-", line(p.sg) ?? "-", line(p.pl) ?? "-",
            p.sgAdj?["nom"]?.first ?? "-", p.plAdj?["nom"]?.first ?? "-", count ?? "-",
        ].joined(separator: " | ")
    }

    private func shown(_ p: Forms.Paradigm?) -> [String: String]? {
        guard let p else { return nil }
        let count = p.count.map { "\($0.one) \($0.few) \($0.many)" + ($0.collective ? " (двојица)" : "") }
        return flat([
            "gender": p.gender, "animate": p.animate, "irregular": p.irregular, "special": p.special as Any,
            "pluralCollective": p.pluralCollective, "sg": line(p.sg) as Any, "pl": line(p.pl) as Any,
            "sgAdj": line(p.sgAdj) as Any, "plAdj": line(p.plAdj) as Any, "count": count as Any,
        ])
    }

    func testTheFormsFieldGivesItsStemsInBothDecksLabels() {
        for c in Self.fixture["hints"] as! [[Any]] {
            let forms = c[0] as! String
            let h = Forms.hints(forms)
            var got: [String: Any] = h.words
            if h.indecl { got["indecl"] = true }
            if h.bare { got["bare"] = true }
            if h.sgOnly { got["sgOnly"] = true }
            if let g = h.gender { got["gender"] = g }
            XCTAssertEqual(flat(got), flat(c[1] as? [String: Any]), forms)
        }
    }

    func testEachCardOfTheFixtureGetsItsParadigm() {
        for c in Self.fixture["nouns"] as! [[String: Any]] {
            let card = c["card"] as! [String: Any]
            XCTAssertEqual(shown(forms(card)), flat(c["expect"] as? [String: Any]), "\(card["cyr"]!) \(card["forms"]!)")
        }
    }

    func testANounWithATableLinksItsTopicsFromThereAndOneWithoutFromItsCard() throws {
        let url = Fixtures.root.appendingPathComponent("app/app/src/main/assets/grammar.json")
        let topics = try JSONDecoder().decode([GrammarTopic].self, from: Data(contentsOf: url))
        let repo = Repo(store: Fixtures.tempStore(), words: Fixtures.words, topics: topics)
        repo.forms = Self.data
        let word = { (key: String) in try XCTUnwrap(Fixtures.words.first { $0.key == key }) }
        XCTAssertNotNil(repo.formsOf(try word("кућа")))
        XCTAssertEqual(repo.linksFor(try word("кућа")), [])
        XCTAssertEqual(repo.formsLinksFor(try word("кућа")), ["noun-f-a", "cases", "prepositions"])
        XCTAssertNil(repo.formsOf(try word("сафари")))
        XCTAssertEqual(repo.linksFor(try word("сафари")), ["noun-m", "prepositions"])
        // A deck without a reference, whichever decks have one.
        let bare = Repo(store: Fixtures.tempStore(), words: Fixtures.words)
        bare.forms = Self.data
        XCTAssertEqual(bare.formsLinksFor(try word("кућа")), [], "no reference, no links")
    }

    func testAnAdjectiveAndBitiWithATableLinkTheirTopicsFromThereAndNotFromTheCard() throws {
        let url = Fixtures.root.appendingPathComponent("app/app/src/main/assets/grammar.json")
        let topics = try JSONDecoder().decode([GrammarTopic].self, from: Data(contentsOf: url))
        let repo = Repo(store: Fixtures.tempStore(), words: Fixtures.words, topics: topics)
        let word = { (key: String) in try XCTUnwrap(Fixtures.words.first { $0.key == key }) }
        XCTAssertEqual(repo.linksFor(try word("нов")), ["adjectives", "comparison"], "no word lists, no table")
        XCTAssertEqual(repo.linksFor(try word("бити")), ["biti", "perfect"])
        repo.adjForms = Self.adjData
        repo.verbForms = Self.verbData
        XCTAssertTrue(repo.hasTable(try word("нов")))
        XCTAssertEqual(repo.linksFor(try word("нов")), [])
        XCTAssertEqual(repo.linksFor(try word("бити")), [])
        let biti = try word("бити")
        XCTAssertEqual(repo.verbTable(try XCTUnwrap(repo.verbFormsOf(biti)), biti).first?.topic, "biti")
        XCTAssertEqual(repo.inlineLinkFor(try word("радити")), "aspect")
    }

    func testTheTableOfACardShowsEachCaseWithItsQuestionAndTheWordsBeforeIt() {
        for c in Self.fixture["tables"] as! [[Any]] {
            let card = c[0] as! [String: Any]
            let got = Forms.table(forms(card)!, Self.data).map { r in
                [r.caseName, r.question.isEmpty ? "-" : r.question, phrase(r.sg), phrase(r.pl)].joined(separator: " | ")
            }
            XCTAssertEqual(got, c[1] as! [String], card["cyr"] as! String)
        }
    }

    func testEveryNounOfTheDeckGetsTheFormsTestsFormsDeckKeepsForIt() {
        let want = (Fixtures.json("tests/forms-deck.json") as! [String: Any])["nouns"] as! [String: Any]
        XCTAssertEqual(Set(want.keys), Set(Self.ru.map { $0["key"] as! String }))
        let wrong = Self.ru.filter { deckLine(forms($0)) != want[$0["key"] as! String] as? String }.map { $0["key"] as! String }
        XCTAssertEqual(wrong, [])
    }

    func testEveryNounOfTheDecksGetsItsFormsInEachNumberItHasOrNone() {
        for w in Self.ru + Self.en {
            guard let p = forms(w) else { continue }
            XCTAssert(p.sg != nil || p.pl != nil, w["cyr"] as! String)
            for r in [p.sg, p.pl, p.sgAdj, p.plAdj].compactMap({ $0 }) {
                for c in Forms.cases {
                    let none = c == "voc" && !(w["anim"] as? Bool ?? false) && !Self.data.vocAlways.contains(w["cyr"] as! String)
                    XCTAssert(none ? r[c]!.isEmpty : !r[c]!.isEmpty && r[c]!.allSatisfy { !$0.isEmpty }, "\(w["cyr"]!) \(c)")
                }
            }
        }
    }

    func testTheEnglishDeckGetsTheSameFormsAsTheRussianOne() {
        let byKey = Dictionary(uniqueKeysWithValues: Self.ru.map { ($0["key"] as! String, $0) })
        for w in Self.en { XCTAssertEqual(forms(byKey[w["key"] as! String]!), forms(w), w["key"] as! String) }
    }

    private func adjective(_ o: [String: Any]) -> Forms.Adjective? {
        Forms.adjective(pos: o["pos"] as? String ?? "adj", cyr: o["cyr"] as! String, forms: o["forms"] as? String ?? "", data: Self.adjData)
    }

    private func list(_ a: [String]?) -> String { a?.joined(separator: "/") ?? "-" }

    // The line of an adjective in tests/forms-deck.json, as web/tests/forms-deck.mjs makes it.
    private func adjLine(_ a: Forms.Adjective?) -> String? {
        guard let a else { return nil }
        return [
            a.short ?? "-", a.long ?? "-", a.possessive ? "P" : "-", line(a.sg["m"])!, line(a.sg["n"])!, line(a.sg["f"])!, list(a.accLiving),
            line(a.pl["m"])!, line(a.pl["n"])!, line(a.pl["f"])!, list(a.comp), list(a.sup), list(a.adverb), list(a.adverbComp),
        ].joined(separator: " | ")
    }

    func testTheFormsFieldOfAnAdjectiveGivesItsFormsInBothDecksLabels() {
        for c in Self.adjFixture["hints"] as! [[Any]] {
            let forms = c[0] as! String
            let got = Forms.adjHints(forms).map { ["fem": $0.fem, "neut": $0.neut] }
            XCTAssertEqual(got, c[1] as? [String: String], forms)
        }
    }

    func testEachAdjectiveCardOfTheFixtureGetsItsForms() {
        for c in Self.adjFixture["adjectives"] as! [[Any]] {
            let card = c[0] as! [String: Any]
            XCTAssertEqual(adjLine(adjective(card)), c[1] as? String, "\(card["cyr"]!) \(card["forms"]!)")
        }
    }

    func testEveryAdjectiveOfTheDeckGetsTheFormsTestsFormsDeckKeepsForIt() {
        let want = (Fixtures.json("tests/forms-deck.json") as! [String: Any])["adjectives"] as! [String: Any]
        XCTAssertEqual(Set(want.keys), Set(Self.adjRu.map { $0["key"] as! String }))
        let wrong = Self.adjRu.filter { adjLine(adjective($0)) != want[$0["key"] as! String] as? String }.map { $0["key"] as! String }
        XCTAssertEqual(wrong, [])
    }

    func testEveryAdjectiveOfTheDecksGetsAFormInEachCellOrNoTable() {
        for w in Self.adjRu + Self.adjEn {
            guard let a = adjective(w) else { continue }
            for r in Array(a.sg.values) + Array(a.pl.values) {
                for c in Forms.cases { XCTAssert(!r[c]!.isEmpty && r[c]!.allSatisfy { !$0.isEmpty }, "\(w["cyr"]!) \(c)") }
            }
            XCTAssert(a.short != nil || a.long != nil, w["cyr"] as! String)
        }
    }

    func testTheEnglishDeckGetsTheSameAdjectiveFormsAsTheRussianOne() {
        let byKey = Dictionary(uniqueKeysWithValues: Self.adjRu.map { ($0["key"] as! String, $0) })
        for w in Self.adjEn { XCTAssertEqual(adjective(byKey[w["key"] as! String]!), adjective(w), w["key"] as! String) }
    }

    private func verb(_ o: [String: Any]) -> Forms.Verb? {
        Forms.verb(pos: o["pos"] as? String ?? "verb", cyr: o["cyr"] as! String, gram: o["gram"] as? String ?? "",
                   forms: o["forms"] as? String ?? "", data: Self.verbData)
    }

    // A row of a verb as web/tests/forms-deck.mjs writes it: cells joined by ", ", variants by "/".
    private func cells(_ r: [[String]]?) -> String {
        r.map { $0.map { $0.isEmpty ? "-" : $0.joined(separator: "/") }.joined(separator: ", ") } ?? "-"
    }

    // The line of a verb in tests/forms-deck.json, as web/tests/forms-deck.mjs makes it.
    private func verbLine(_ v: Forms.Verb?) -> String? {
        guard let v else { return nil }
        return [
            v.aspect, v.reflexive ? "R" : "-", v.third ? "3" : "-", v.irregular ? "I" : "-", cells(v.pres), cells(v.lp), cells(v.fut),
            cells(v.imp), v.impNeg?.joined(separator: ", ") ?? "-", list(v.adv), cells(v.aor), cells(v.presPf), cells(v.neg),
        ].joined(separator: " | ")
    }

    func testTheFormsFieldOfAVerbGivesItsStemsInBothDecksLabels() {
        for c in Self.verbFixture["hints"] as! [[Any]] {
            let forms = c[0] as! String
            let got = Forms.verbHints(forms).map { ["sg1": flat($0.sg1), "pl3": flat($0.pl3), "sg3": flat($0.sg3), "lp": flat($0.lp)] }
            XCTAssertEqual(got, flat(c[1] as? [String: Any]), forms)
        }
    }

    func testEachVerbCardOfTheFixtureGetsItsForms() {
        for c in Self.verbFixture["verbs"] as! [[Any]] {
            let card = c[0] as! [String: Any]
            XCTAssertEqual(verbLine(verb(card)), c[1] as? String, "\(card["cyr"]!) \(card["forms"]!)")
        }
    }

    func testThePerfectAndTheConditionalOfAVerbPutTheAuxiliaryAndSeInTheirPlaces() {
        for c in Self.verbFixture["compound"] as! [[Any]] {
            let card = c[0] as! [String: Any], kind = c[1] as! String
            XCTAssertEqual(Forms.compound(verb(card)!, kind: kind, data: Self.verbData), c[2] as! [[String]], "\(card["cyr"]!) \(kind)")
        }
    }

    func testEveryVerbOfTheDeckGetsTheFormsTestsFormsDeckKeepsForIt() {
        let want = (Fixtures.json("tests/forms-deck.json") as! [String: Any])["verbs"] as! [String: Any]
        XCTAssertEqual(Set(want.keys), Set(Self.verbRu.map { $0["key"] as! String }))
        let wrong = Self.verbRu.filter { verbLine(verb($0)) != want[$0["key"] as! String] as? String }.map { $0["key"] as! String }
        XCTAssertEqual(wrong, [])
    }

    func testEveryVerbOfTheDecksGetsAFormInEachCellItHasOrNoTable() {
        for w in Self.verbRu + Self.verbEn {
            guard let v = verb(w) else { continue }
            let cyr = w["cyr"] as! String
            let persons = v.third ? [2, 5] : Array(0..<6)
            for r in [v.pres, v.fut, v.aor].compactMap({ $0 }) {
                for (i, c) in r.enumerated() { XCTAssert(persons.contains(i) ? c.allSatisfy { !$0.isEmpty } : c.isEmpty, "\(cyr) \(i)") }
                XCTAssert(!r[2].isEmpty, cyr)
            }
            XCTAssert(v.lp.allSatisfy { !$0.isEmpty && $0.allSatisfy { !$0.isEmpty } }, cyr)
            if let imp = v.imp { XCTAssert(imp.allSatisfy { !$0.isEmpty && $0.allSatisfy { !$0.isEmpty } }, cyr) }
            XCTAssertEqual(v.aor != nil, v.aspect != "impf", cyr)
            XCTAssert(v.adv == nil || v.aspect != "pf", cyr)
            for kind in ["perfect", "conditional"] {
                for (i, c) in Forms.compound(v, kind: kind, data: Self.verbData).enumerated() {
                    XCTAssert(persons.contains(i) && !v.pres[i].isEmpty ? !c.isEmpty : c.isEmpty, "\(cyr) \(kind) \(i)")
                }
            }
        }
    }

    func testTheEnglishDeckGetsTheSameVerbFormsAsTheRussianOne() {
        let byKey = Dictionary(uniqueKeysWithValues: Self.verbRu.map { ($0["key"] as! String, $0) })
        for w in Self.verbEn { XCTAssertEqual(verb(byKey[w["key"] as! String]!), verb(w), w["key"] as! String) }
    }

    // The tables of an adjective and a verb as the fixtures keep them (web/tests/forms.test.mjs).
    private func cellLine(_ c: Forms.AdjCell) -> String {
        let living = c.living.map { " ~ " + $0.joined(separator: "/") } ?? ""
        return c.genders.joined() + " " + c.forms.joined(separator: "/") + living
    }

    private func adjTableLines(_ t: Forms.AdjTable) -> [String] {
        var out: [String] = []
        for (n, rows) in [("sg", t.sg), ("pl", t.pl)] {
            for r in rows {
                let cells: [String] = r.cells.map(cellLine)
                out.append(n + " " + r.cases.joined(separator: " ") + " | " + cells.joined(separator: " | "))
            }
        }
        let sg: String = t.agreeSg.map { $0.joined(separator: " ") }.joined(separator: ", ")
        let pl: String = t.agreePl.map { $0.joined(separator: " ") }.joined(separator: ", ")
        out.append("agree | " + sg + " | " + pl)
        return out
    }

    private func personLine(_ r: Forms.VerbRow?) -> String {
        guard let r else { return "-" }
        return r.label.isEmpty ? r.text : r.label + ": " + r.text
    }

    private func verbTableLines(_ sections: [Forms.VerbSection]) -> [String] {
        sections.map { x in
            let head: String = x.id + " " + (x.topic ?? "-") + " " + (x.grid ? "grid" : "list")
            let persons: String = x.rows.map(personLine).joined(separator: " | ")
            let note: String = x.note.map { " | " + $0 } ?? ""
            return head + " | " + persons + note
        }
    }

    private func lemmaOf(_ o: [String: Any]) -> String {
        var s = Translit.strip(o["cyr"] as! String)
        if s.hasSuffix(" се") { s.removeLast(3) }
        return s
    }

    private static let topicsSr = ((Fixtures.json("tests/grammar-links.json") as! [String: Any])["topics"] as! [String: Any])["sr"] as! [String]

    func testEachAdjectiveCardOfTheFixtureGetsItsTable() throws {
        for c in Self.adjFixture["tables"] as! [[Any]] {
            let card = c[0] as! [String: Any]
            let a = try XCTUnwrap(adjective(card))
            XCTAssertEqual(adjTableLines(Forms.adjTable(a, data: Self.adjData)), c[1] as! [String], card["cyr"] as! String)
        }
    }

    func testEachVerbCardOfTheFixtureGetsItsTable() throws {
        for c in Self.verbFixture["tables"] as! [[Any]] {
            let card = c[0] as! [String: Any]
            let v = try XCTUnwrap(verb(card))
            XCTAssertEqual(verbTableLines(Forms.verbTable(v, data: Self.verbData, inf: lemmaOf(card))), c[1] as! [String], card["cyr"] as! String)
        }
    }

    func testEveryAdjectiveOfTheDecksWithFormsGetsATableThatShowsEachCaseOfEachGenderOnce() {
        for w in Self.adjRu + Self.adjEn {
            guard let a = adjective(w) else { continue }
            let cyr = w["cyr"] as! String
            let t = Forms.adjTable(a, data: Self.adjData)
            for (n, rows) in [("sg", t.sg), ("pl", t.pl)] {
                XCTAssertEqual(rows.flatMap(\.cases).sorted(), ["acc", "dat", "gen", "ins", "loc", "nom"], "\(cyr) \(n)")
                for r in rows { XCTAssertEqual(r.cells.flatMap(\.genders), ["m", "n", "f"], "\(cyr) \(n) \(r.cases)") }
            }
            XCTAssert((t.agreeSg + t.agreePl).allSatisfy { $0.allSatisfy { !$0.isEmpty } }, cyr)
        }
    }

    func testEveryVerbOfTheDecksWithFormsGetsATableWithThePresentThePastTheFutureAndTheConditional() {
        for w in Self.verbRu + Self.verbEn {
            guard let v = verb(w) else { continue }
            let cyr = w["cyr"] as! String
            let sections = Forms.verbTable(v, data: Self.verbData, inf: lemmaOf(w))
            let ids = sections.map(\.id)
            for id in ["present", "perfect", "future", "conditional"] { XCTAssert(ids.contains(id), "\(cyr) \(id)") }
            XCTAssertEqual(ids.contains("imperative"), v.imp != nil, cyr)
            XCTAssertEqual(ids.contains("aorist"), v.aor != nil, cyr)
            for s in sections {
                XCTAssert(s.rows.contains { !($0?.text.isEmpty ?? true) }, "\(cyr) \(s.id)")
                XCTAssert(s.topic.map { Self.topicsSr.contains($0) } ?? true, "\(cyr) \(s.topic ?? "")")
                if v.reflexive {
                    XCTAssert(s.rows.allSatisfy { r in r.map { $0.text.hasPrefix("се ") || $0.text.hasSuffix(" се") || $0.text.contains(" се ") } ?? true }, "\(cyr) \(s.id)")
                }
            }
        }
    }
}
