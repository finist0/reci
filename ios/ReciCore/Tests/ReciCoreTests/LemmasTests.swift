import Foundation
import XCTest
@testable import ReciCore

// The cards a tap on a word of a card opens, by tests/lemmas.json, which LemmasTest.kt and
// web/tests/lemmas.test.mjs run too: the forms a card lists, the words of a text and which of
// them are of the language learned, and the cards a word opens in the real decks.
final class LemmasTests: XCTestCase {
    private static let fixture = Fixtures.json("tests/lemmas.json") as! [String: Any]
    private static let forms = try! Forms.Data.parse(Data(contentsOf: Fixtures.assets.appendingPathComponent("forms.json")))

    private static let files = ["sr-ru": "words.json", "sr-en": "words-sr-en.json", "ru-sr": "words-ru-sr.json", "ru-en": "words-ru-en.json"]

    // Each deck prepared once: a deck has thousands of cards.
    private static var prepared: [String: Lemmas.Prepared] = [:]

    override class func setUp() {
        super.setUp()
        Fixtures.loadTables()
    }

    private func deck(_ id: String) -> Lemmas.Prepared {
        if let p = Self.prepared[id] { return p }
        let d = Decks.deck(id)
        let words = try! Word.decode(Data(contentsOf: Fixtures.assets.appendingPathComponent(Self.files[id]!)), deck: d)
        let p = Lemmas.prepare(words, target: d.target, data: d.target == "sr" ? Self.forms : nil)
        Self.prepared[id] = p
        return p
    }

    func testTheFormsACardLists() {
        for case let row as [Any] in Self.fixture["listed"] as! [Any] {
            let (forms, pos, expect) = (row[0] as! String, row[1] as! String, row[2] as! [String])
            XCTAssertEqual(Lemmas.listed(forms, pos: pos), expect, forms)
        }
    }

    func testTheWordsOfATextAndTheLanguageOfEach() {
        for case let c as [String: Any] in Self.fixture["pieces"] as! [Any] {
            let d = Decks.deck(c["deck"] as? String)
            let text = c["text"] as! String
            let pieces = Lemmas.pieces(text, own: c["own"] as! Bool, target: d.target, native: d.native)
            XCTAssertEqual(pieces.filter(\.learned).map(\.text), c["learned"] as! [String], text)
            XCTAssertEqual(pieces.filter { $0.word && $0.head }.map(\.text), c["head"] as! [String], text)
            XCTAssertEqual(pieces.filter(\.foreign).map(\.text), c["foreign"] as! [String], text)
            // Nothing of the text is lost but the marks of [ ] and { }.
            XCTAssertEqual(pieces.map(\.text).joined(), text.filter { !"[]{}".contains($0) }, text)
        }
    }

    func testAWordOfTheUsersLanguageOpensACardOfTheOtherDeck() {
        for case let c as [String: Any] in Self.fixture["otherDeck"] as! [Any] {
            let all = (c["decks"] as! [String]).map { Decks.deck($0) }
            let id = c["deck"] as! String
            XCTAssertEqual(Lemmas.otherDeck(Decks.deck(id), all)?.id, c["other"] as? String, "\(id) among \(all.map(\.id))")
        }
    }

    func testTheCardsAWordOpensInTheRealDecks() {
        for case let c as [String: Any] in Self.fixture["lookup"] as! [Any] {
            let name = c["name"] as! String
            let id = c["deck"] as! String
            let p = deck(id)
            let words = c["words"] as! [String: [String]]
            let got = Lemmas.resolve(p, Array(words.keys), self: c["self"] as! String)
            for (word, expect) in words {
                XCTAssertEqual(got[Lemmas.lookupKey(word, target: Decks.deck(id).target)] ?? [], expect, "\(name): \(word)")
            }
        }
    }

    // Two words that fold alike are one key: «Кућа» and «kuća» open what «кућа» opens.
    func testAWordIsLookedUpFoldedInEitherScript() {
        let p = deck("sr-ru")
        XCTAssertEqual(Lemmas.lookupKey("Кућа", target: "sr"), Lemmas.lookupKey("kuća", target: "sr"))
        XCTAssertEqual(Lemmas.resolve(p, ["kućama"]).values.first, ["кућа"])
    }

    func testAWordIsLettersWithTheHyphensInsideIt() {
        XCTAssertTrue(Lemmas.oneWord("е-пошта"))
        XCTAssertTrue(Lemmas.oneWord("ку̏ћа"))
        XCTAssertFalse(Lemmas.oneWord("-пошта"))
        XCTAssertFalse(Lemmas.oneWord("две речи"))
        XCTAssertFalse(Lemmas.oneWord(""))
        XCTAssertEqual(Lemmas.bracketed("Имају [вѐлику] кућу и [ново] [x"), ["вѐлику", "ново"])
    }
}
