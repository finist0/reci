import XCTest
@testable import ReciCore

// The search in the menus of languages over tests/languages.json, the cases of the other two apps.
final class LanguageSearchTests: XCTestCase {
    func testALanguageIsFoundByItsNameItsOwnNameAndItsCode() {
        let shared = Fixtures.json("tests/languages.json") as! [String: Any]
        let names = shared["names"] as! [String: [[String]]]
        for c in shared["cases"] as! [[String: Any]] {
            let ui = c["ui"] as! String, query = c["query"] as! String
            let list = names[ui]!.map { (tag: $0[0], name: $0[1]) }
            let search = LanguageSearch(list, ownNames: LanguageSearch.ownNames(list.map(\.tag)), serbian: ui.hasPrefix("sr"))
            XCTAssertEqual(search.find(query), c["found"] as? [String], "\(ui): \(query)")
        }
    }

    func testABlankTextLeavesTheMenuAsItWas() {
        let search = LanguageSearch([(tag: "sr", name: "сербский"), (tag: "de", name: "немецкий")], ownNames: [:], serbian: false)
        XCTAssertEqual(search.find(" \u{A0}"), ["sr", "de"])
    }

    func testAHalfTypedSyllableFindsTheName() {
        let search = LanguageSearch([(tag: "ko", name: "корейский")], ownNames: ["ko": "한국어"], serbian: false)
        XCTAssertEqual(search.find("하"), ["ko"])
    }
}
