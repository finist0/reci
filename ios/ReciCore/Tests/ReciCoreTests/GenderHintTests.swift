import Foundation
import XCTest
@testable import ReciCore

// The mark of a noun whose translation has another gender, from tests/gender-hint.json, the cases
// the web and Android tests check too.
final class GenderHintTests: XCTestCase {
    override func setUp() {
        Fixtures.loadTables()
    }

    override func tearDown() {
        I18n.lang = "ru"
        I18n.latin = false
    }

    func testTheMarkNamesTheGenderOfTheTranslationInTheReadersLanguageAndScript() throws {
        let fixture = Fixtures.json("tests/gender-hint.json") as! [String: Any]
        for c in fixture["cases"] as! [[String: Any]] {
            let word = c["word"] as! [String: String]
            var w = try XCTUnwrap(Fixtures.ruWords.first { $0.pos == "noun" })
            (w.gram, w.ruGram, w.ruNoun) = (word["gram"]!, word["ruGram"]!, word["ruNoun"]!)
            var prefs = Prefs()
            prefs.deckId = c["deck"] as! String
            prefs.latinFirst = c["latin"] as! Bool
            I18n.lang = c["ui"] as! String
            I18n.latin = prefs.latinFirst
            XCTAssertEqual(Labels.genderHint(w, prefs) ?? "", c["hint"] as! String, "\(c)")
        }
    }
}
