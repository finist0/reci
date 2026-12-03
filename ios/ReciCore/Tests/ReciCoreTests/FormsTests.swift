import Foundation
import XCTest
@testable import ReciCore

// Noun forms by tests/forms.json and tests/forms-deck.json, which FormsTest.kt and
// web/tests/forms.test.mjs run too, and over every noun of both Serbian decks.
final class FormsTests: XCTestCase {
    private static let fixture = Fixtures.json("tests/forms.json") as! [String: Any]
    private static let data = try! Forms.Data.parse(Data(contentsOf: Fixtures.assets.appendingPathComponent("forms.json")))
    private static let ru = nouns("words.json")
    private static let en = nouns("words-sr-en.json")

    private static func nouns(_ file: String) -> [[String: Any]] {
        (Fixtures.json("app/app/src/main/assets/" + file) as! [[String: Any]]).filter { $0["pos"] as? String == "noun" }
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
}
