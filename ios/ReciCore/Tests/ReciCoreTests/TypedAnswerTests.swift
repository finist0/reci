import XCTest
@testable import ReciCore

// The check of a typed word over the fixture all three ports run.
final class TypedAnswerTests: XCTestCase {
    private let fx = Fixtures.json("tests/typed-answer.json") as! [String: Any]

    private func rows(_ value: Any?) -> [[Any]] { value as! [[Any]] }

    func testATypedWordIsCheckedAgainstTheWordOfTheCard() {
        for r in rows(fx["check"]) {
            let (lang, answer, typed) = (r[0] as! String, r[1] as! String, r[2] as! String)
            let what = "\(lang) \(answer) <- \(typed)"
            let v = TypedAnswer.check(typed, answer, lang: lang)
            XCTAssertEqual(v.kind.rawValue, r[3] as! String, what)
            XCTAssertEqual(v.hint?.rawValue, r[4] as? String, what)
            if r.count > 5 {
                XCTAssertEqual(v.diff.map { [$0.kind.rawValue, $0.text] }, r[5] as! [[String]], what)
            }
        }
    }

    func testTheWordOfAnotherCardWithTheSameTranslationIsNotAMistake() throws {
        let s = fx["synonyms"] as! [String: Any]
        let cards = try JSONDecoder().decode([Word].self, from: JSONSerialization.data(withJSONObject: s["cards"]!))
        func others(_ key: String) -> [String] { TypedAnswer.synonyms(cards.first { $0.key == key }!, cards) }
        for r in rows(s["of"]) { XCTAssertEqual(others(r[0] as! String), r[1] as! [String], "\(r[0])") }
        for r in rows(s["check"]) {
            let (key, typed) = (r[0] as! String, r[1] as! String)
            let v = TypedAnswer.check(typed, key, lang: "sr") { others(key) }
            XCTAssertEqual(v.kind.rawValue, r[2] as! String, "\(key) <- \(typed)")
            XCTAssertEqual(v.hint?.rawValue, r[3] as? String, "\(key) <- \(typed)")
            if v.hint == .synonym { XCTAssertEqual(v.diff, [], typed) }
        }
    }

    func testANearMissLeavesTheAnswerToTheUser() {
        for r in rows(fx["knows"]) {
            XCTAssertEqual(TypedAnswer.knows(TypedAnswer.Kind(rawValue: r[0] as! String)!), r[1] as? Bool, "\(r[0])")
        }
    }

    func testOnlyWordsOfThreeWordsAtMostAreTyped() {
        for r in rows(fx["typeable"]) {
            XCTAssertEqual(TypedAnswer.typeable(r[1] as! String, pos: r[2] as! String, lang: r[0] as! String), r[3] as! Bool, "\(r[1])")
        }
    }

    func testTheTilesBuildOneWayToWriteTheAnswerAfterItsArticle() {
        for r in rows(fx["whole"]) {
            let w = TypedAnswer.whole(r[1] as! String, lang: r[0] as! String)
            XCTAssertEqual([w.given, w.text], [r[2] as! String, r[3] as! String], "\(r[1])")
        }
    }
}
