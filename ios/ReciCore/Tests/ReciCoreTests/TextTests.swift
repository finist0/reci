import XCTest
@testable import ReciCore

final class TextTests: XCTestCase {
    func testLatin() {
        XCTAssertEqual(Translit.toLatin("ћерка, ђак, џем"), "ćerka, đak, džem")
        XCTAssertEqual(Translit.toLatin("Љубав"), "Ljubav")
        XCTAssertEqual(Translit.toLatin("ЉУБАВ"), "LJUBAV")
        XCTAssertEqual(Translit.toLatin("ку̏ћа"), "kȕća")
    }

    // tests/latin-texts.json, as LatinTextsTest.kt and web/tests/latin-texts.test.mjs.
    func testARussianWordOfASerbianTextStaysAsWritten() {
        Fixtures.loadTables()
        I18n.latin = true
        defer { I18n.latin = false }
        let fixture = Fixtures.json("tests/latin-texts.json") as! [String: Any]
        for c in fixture["texts"] as! [[String: String]] { XCTAssertEqual(Translit.textToLatin(c["in"]!), c["out"]!) }
        for c in fixture["keys"] as! [[String: String]] { XCTAssertEqual(I18n.tIn("sr", c["ru"]!), c["latin"]!) }
        // Every text of the app: a letter only Russian has is never left inside a word in Latin.
        for ru in I18n.table.keys where I18n.has(ru, "sr") {
            let shown = I18n.tIn("sr", ru)
            for word in shown.split(whereSeparator: { !$0.isLetter }) where word.contains(where: { "ёйщъыьэюя".contains($0) }) {
                XCTAssertFalse(word.contains { $0.isASCII }, shown)
            }
        }
    }

    func testStressPlaceOnly() {
        XCTAssertEqual(Translit.placeOnly("ку̏ћа"), "ку́ћа")
    }

    func testExampleFollowsAccentSetting() {
        let ex = "Имамо малу [ку̏ћу] на [сѐлу]."
        XCTAssertEqual(Translit.showAccents(ex, 0), ex)
        XCTAssertEqual(Translit.showAccents(ex, 1), "Имамо малу [ку́ћу] на [се́лу].")
        XCTAssertEqual(Translit.showAccents(ex, 2), "Имамо малу [кућу] на [селу].")
        XCTAssertEqual(Translit.toLatin(Translit.showAccents(ex, 1)), "Imamo malu [kúću] na [sélu].")
    }

    func testCopiedTextLosesTheMarksOfBothScripts() {
        let cases = (Fixtures.json("tests/copied.json") as! [String: Any])["cases"] as! [[String]]
        for c in cases { XCTAssertEqual(Translit.copied(c[0]), c[1], c[0]) }
    }

    func testFormsOfACardTakeTheirMarksAndFollowTheAccentSetting() {
        let cases = (Fixtures.json("tests/forms-acc.json") as! [String: Any])["cases"] as! [[String]]
        XCTAssertFalse(cases.isEmpty)
        for c in cases {
            let acc = c[1].split(separator: " ").map(String.init)
            XCTAssertEqual(Translit.showAccents(Translit.withForms(c[0], acc), Int(c[2])!), c[3], c[0])
        }
    }

    func testStripLeavesOtherMarksAlone() {
        XCTAssertEqual(Translit.strip("йё ку̏ћа̄"), "йё кућа")
        XCTAssertEqual(Translit.strip("кућа"), "кућа")
        XCTAssertEqual(Translit.strip("ćevapi, kȕća, с́"), "ćevapi, kȕća, с́")
    }

    func testHeadwordFollowsSettings() {
        let w = Fixtures.words.first { !$0.acc.isEmpty && $0.pos != "note" }!
        var p = Prefs()
        p.accentMode = 0
        XCTAssertEqual(p.headword(w), w.acc)
        p.accentMode = 2
        XCTAssertEqual(p.headword(w), w.cyr)
        p.latinFirst = true
        XCTAssertEqual(p.headword(w), Translit.toLatin(w.cyr))
        XCTAssertEqual(p.secondary(w.cyr), w.cyr)
        p.showBothScripts = false
        XCTAssertNil(p.secondary(w.cyr))
    }

    func testPlural() {
        XCTAssertEqual(plural(1, "карточку", "карточки", "карточек"), "карточку")
        XCTAssertEqual(plural(3, "карточку", "карточки", "карточек"), "карточки")
        XCTAssertEqual(plural(12, "карточку", "карточки", "карточек"), "карточек")
        XCTAssertEqual(plural(21, "карточку", "карточки", "карточек"), "карточку")
    }
}
