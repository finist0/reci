import Foundation
import XCTest
@testable import ReciCore

// A card read alone from the file of its deck (CardScan, DeckFiles.cards) is the card of the deck
// read whole, with the patch of the deck on top.
final class CardScanTests: XCTestCase {
    // The decks as the app carries them: without, an id of a deck past the first two is the first.
    override class func setUp() {
        super.setUp()
        Fixtures.loadTables()
    }

    private func decks() throws -> [(Deck, Data)] {
        let list = try JSONSerialization.jsonObject(with: Data(contentsOf: Fixtures.assets.appendingPathComponent("decks.json"))) as! [[String: Any]]
        return try list.map { o in
            (Decks.deck(o["id"] as! String), try Data(contentsOf: Fixtures.assets.appendingPathComponent(o["words"] as! String)))
        }
    }

    // First, last, a middle one and every 97th card of each deck, alone and together; a key of no
    // card is left out, and the order is that of the keys asked.
    func testACardReadAloneIsTheCardOfTheDeck() throws {
        for (d, data) in try decks() {
            let all = try Word.decode(data, deck: d)
            let files = [d.words: data]
            let some = [all[0], all[all.count - 1], all[all.count / 2]] + stride(from: 0, to: all.count, by: 97).map { all[$0] }
            for w in some.prefix(3) {
                XCTAssertEqual(DeckFiles.cards(d, keys: [w.key], patch: nil, resource: { files[$0] }), [w], "\(d.id): \(w.key)")
            }
            var want: [Word] = []
            for w in some.reversed() where !want.contains(where: { $0.key == w.key }) { want.append(w) }
            let keys: [String] = want.map(\.key) + ["нема такве карте"]
            XCTAssertEqual(DeckFiles.cards(d, keys: keys, patch: nil, resource: { files[$0] }), want, d.id)
            XCTAssertEqual(DeckFiles.cards(d, keys: ["нема такве карте"], patch: nil, resource: { files[$0] }), [], d.id)
        }
    }

    // The patch of the deck goes on top: a card it changes comes from it, one it adds too, one it
    // removes is left out, the others are read from the file.
    func testTheCardsReadAloneCarryThePatchOfTheirDeck() throws {
        let (d, data) = try decks().first { $0.0.id == "ru-sr" }!
        let all = try Word.decode(data, deck: d)
        var changed = all[5]
        changed.meanings = ["исправлено"]
        var added = all[6]
        added.key = "новая карта"
        let patch = DictPatch(base: "b", words: [changed, added], removed: [all[7].key])
        let keys = [all[5].key, all[6].key, all[7].key, added.key, all[8].key]
        let got = DeckFiles.cards(d, keys: keys, patch: patch, resource: { $0 == d.words ? data : nil })
        let whole = patch.apply(to: all)
        XCTAssertEqual(got, keys.compactMap { k in whole.first { $0.key == k } })
        XCTAssertEqual(got.map(\.key), [all[5].key, all[6].key, added.key, all[8].key])
        XCTAssertEqual(got[0].meanings, ["исправлено"])
    }

    // The braces and quotes in the strings of a card are no part of its frame.
    func testBracesAndQuotesInTheStringsOfACard() {
        let d = Deck(id: "sr-ru", target: "sr", native: "ru", words: "w.json", grammar: "")
        let json = #"[{"key":"a","cyr":"a","forms":"{ген}. \"}\" {\"key\":\"b\"","meanings":["x"],"level":1,"topic":"basic","rank":1},"#
            + #"{"key":"b","cyr":"b","meanings":["y"],"level":1,"topic":"basic","rank":2}]"#
        let data = Data(json.utf8)
        let all = try! Word.decode(data, deck: d)
        XCTAssertEqual(DeckFiles.cards(d, keys: ["b", "a"], patch: nil, resource: { _ in data }), [all[1], all[0]])
    }

    // The cards a card read alone takes along for its rows, found in the word index of its deck by
    // their headwords: for every card of every deck, each synonym, antonym and word under «Ещё по
    // теме» links to the card it links to once the whole deck is in (Repo.wordByCyr), or to none
    // as then. OtherDecksTest.theRowsOfACardReadAloneLinkAsWithTheWholeDeck on Android.
    func testTheRowsOfACardReadAloneLinkAsWithTheWholeDeck() throws {
        func byCyr(_ words: [Word]) -> [String: Word] {
            var m: [String: Word] = [:]
            for w in words where (w.level > 0 || w.pos == "phrase") && m[w.cyr] == nil { m[w.cyr] = w }
            return m
        }
        for (d, data) in try decks() {
            let all = try Word.decode(data, deck: d)
            var byKey: [String: Word] = [:]
            for w in all where byKey[w.key] == nil { byKey[w.key] = w }
            let whole = byCyr(all)
            let text = try String(contentsOf: Fixtures.assets.appendingPathComponent("index-\(d.target).txt"), encoding: .utf8)
            let finder = try XCTUnwrap(WordIndex.finder(text, deck: d), d.id)
            XCTAssertEqual(finder.count, all.filter { $0.level > 0 || $0.pos == "phrase" }.count, "\(d.id): the index is of another deck")
            var linked = 0
            for w in all {
                let got = DeckFiles.withNamed([w], key: w.key, headed: { finder.headed($0) }) { $0.compactMap { byKey[$0] } } ?? [w]
                XCTAssertTrue(got.contains(w), "\(d.id): \(w.key) is not among its cards")
                let alone = byCyr(got)
                for name in DeckFiles.named(w) {
                    let want = whole[name].flatMap { $0.key == w.key ? nil : $0 }
                    XCTAssertEqual(alone[name].flatMap { $0.key == w.key ? nil : $0 }, want, "\(d.id): «\(name)» on \(w.key)")
                    if want != nil { linked += 1 }
                }
            }
            XCTAssertGreaterThan(linked, 0, "\(d.id): no row links")
        }
    }
}
