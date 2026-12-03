import Foundation
import XCTest
@testable import ReciCore

// tests/renamed.json against Renamed (repo.js and RenamedTest.kt run it too), then the real decks.
final class RenamedTests: XCTestCase {
    private struct Case: Decodable {
        let name: String
        let deck: String?
        let cards: [[Card]]
        let progress: [String: ReciCore.Progress]
        let expect: [String: ReciCore.Progress]
        let forget: [String]
    }

    // A card is [key, [keys it took over]]: a string, then a list.
    private enum Card: Decodable {
        case key(String), was([String])
        init(from decoder: Decoder) throws {
            let c = try decoder.singleValueContainer()
            if let s = try? c.decode(String.self) { self = .key(s) } else { self = .was(try c.decode([String].self)) }
        }
    }

    private struct Fixture: Decodable { let cases: [Case] }

    // Saved before there were schedules: no ivl, ease or lapses, and the move must not add them.
    private var learned: ReciCore.Progress {
        var p = ReciCore.Progress()
        p.state = Mark.known; p.fav = true; p.seen = 12; p.last = 1767225600000; p.due = 1768435200000; p.step = 1; p.phase = Repo.learned
        return p
    }

    private var scheduled: ReciCore.Progress {
        var p = learned
        p.ivl = 25; p.ease = 290; p.lapses = 1
        return p
    }

    private var intro: ReciCore.Progress {
        var p = ReciCore.Progress()
        p.state = Mark.dontKnow; p.seen = 1; p.last = 1767312000000; p.phase = Repo.intro
        return p
    }

    private var merged: ReciCore.Progress {
        var p = learned
        p.seen = 13; p.last = 1767312000000
        return p
    }

    func testTheSharedCases() throws {
        let data = try Data(contentsOf: Fixtures.root.appendingPathComponent("tests/renamed.json"))
        let f = try JSONDecoder().decode(Fixture.self, from: data)
        XCTAssertFalse(f.cases.isEmpty)
        for c in f.cases {
            let cards: [(String, [String])] = c.cards.map { card in
                var key = "", was: [String] = []
                for part in card {
                    switch part {
                    case .key(let k): key = k
                    case .was(let w): was = w
                    }
                }
                return (key, was)
            }
            // A case taken from a deck fails when the merge is rolled back in the data.
            if let deck = c.deck {
                let words = deck == "sr-ru" ? Fixtures.words : deck == "ru-sr" ? Fixtures.ruWords : []
                XCTAssertFalse(words.isEmpty, deck)
                let byKey = Dictionary(words.map { ($0.key, $0) }, uniquingKeysWith: { a, _ in a })
                for (key, was) in cards {
                    XCTAssertEqual(byKey[key]?.was, was, key)
                    for old in was { XCTAssertNil(byKey[old], old) }
                }
            }
            let m = Renamed.moves(cards, c.progress)
            XCTAssertEqual(m.applied(to: c.progress), c.expect, c.name)
            XCTAssertEqual(m.drop.union(m.put.keys).sorted(), c.forget, c.name)
            XCTAssertEqual(Renamed.moves(cards, c.expect).applied(to: c.expect), c.expect, "\(c.name): a second run")
        }
    }

    func testTheDeckNamesTheMisspeltKeyInTheCardThatTookItOver() {
        let r = Repo(store: Fixtures.tempStore(), words: Fixtures.words)
        XCTAssertNil(r.word("ињекција"))
        XCTAssertEqual(r.word("инјекција")?.was, ["ињекција"])
    }

    func testProgressUnderAMergedKeyReachesItsCardWhenTheCardsAreTakenUp() {
        let store = Fixtures.tempStore()
        store.put("ињекција", learned)
        store.put("инјекција", intro)
        store.prefs.currentKey = "инјекција"
        store.prefs.pendingAnswer = PendingAnswer(key: "инјекција", state: Mark.dontKnow, learned: false, before: ReciCore.Progress())
        store.savePrefs()
        let r = Repo(store: store, words: Fixtures.words)
        XCTAssertEqual(r.store.progress["инјекција"], merged)
        XCTAssertNil(r.store.progress["ињекција"])
        // The widgets and the next start read the file.
        let again = Store(dir: store.dir)
        XCTAssertEqual(again.progress["инјекција"], merged)
        XCTAssertNil(again.progress["ињекција"])
        // A changed answer pending on the kept card would bring back its record before the move.
        let w = r.word("инјекција")!
        XCTAssertNil(r.prefs.pendingAnswer)
        XCTAssertNil(r.answerOf(w))
        r.answer(w, Mark.known)
        XCTAssertEqual(r.progress(w).phase, Repo.learned)
    }

    func testADictionaryPatchThatMergesCardsLeavesNoAnswerBehind() {
        let store = Fixtures.tempStore()
        store.put("ињекција", learned)
        let shipped = Fixtures.words.map { w -> Word in
            var w = w
            if w.key == "инјекција" { w.was = [] }
            return w
        }
        let old = Repo(store: store, words: shipped + [Fixtures.words.first { $0.key == "инјекција" }!].map { w -> Word in
            var w = w
            w.key = "ињекција"; w.was = []
            return w
        })
        let w = old.word("инјекција")!
        old.answer(w, Mark.dontKnow)
        XCTAssertNotNil(old.answerOf(w))
        let fresh = Repo(store: store, words: Fixtures.words)
        fresh.takePlace(of: old)
        XCTAssertNil(fresh.store.progress["ињекција"])
        XCTAssertNil(fresh.answerOf(w))
        XCTAssertEqual(fresh.progress(w).phase, Repo.learned)
        fresh.answer(w, Mark.known)
        XCTAssertEqual(fresh.progress(w).phase, Repo.learned)
    }

    func testProgressUnderAMergedKeyReachesItsCardFromAProgressFile() throws {
        let r = Repo(store: Fixtures.tempStore(), words: Fixtures.words)
        let old = try JSONSerialization.jsonObject(with: JSONEncoder().encode(scheduled))
        let own = try JSONSerialization.jsonObject(with: JSONEncoder().encode(intro))
        let file: [String: Any] = ["app": "reci", "format": 1, "progress": ["ињекција": old, "инјекција": own, "кућа": own]]
        XCTAssertEqual(try Backup.import(JSONSerialization.data(withJSONObject: file), into: r), 3)
        var got = scheduled
        got.seen = 13; got.last = 1767312000000
        XCTAssertEqual(r.store.progress["инјекција"], got)
        XCTAssertEqual(r.store.progress["кућа"], intro)
        XCTAssertNil(r.store.progress["ињекција"])
        XCTAssertNil(Store(dir: r.store.dir).progress["ињекција"])
    }

    // The Russian decks keep their progress apart from the Serbian ones, in a store of their own.
    func testTheRussianDecksMoveTheProgressOfAMergedKeyInTheirOwnStore() throws {
        Fixtures.loadTables()
        var yen = learned
        yen.ivl = 21; yen.ease = 310
        // A phone in Serbian starts with the Russian deck for Serbs.
        let store = Fixtures.tempStore(language: "sr")
        XCTAssertEqual(store.deck.id, "ru-sr")
        store.put("йена", yen)
        store.put("иена", intro)
        let r = Repo(store: store, words: Fixtures.ruWords)
        XCTAssertNil(r.word("йена"))
        XCTAssertEqual(r.word("иена")?.was, ["йена"])
        var got = yen
        got.seen = 13; got.last = 1767312000000
        XCTAssertEqual(r.store.progress["иена"], got)
        XCTAssertNil(r.store.progress["йена"])
        let again = Store(dir: store.dir)
        XCTAssertEqual(again.progress["иена"], got)
        XCTAssertNil(again.progress["йена"])
        XCTAssertFalse(FileManager.default.fileExists(atPath: store.dir.appendingPathComponent("progress.json").path), "the Serbian progress")
        let en = try Word.decode(Data(contentsOf: Fixtures.assets.appendingPathComponent("words-ru-en.json")), deck: Decks.deck("ru-en"))
        XCTAssertNil(en.first { $0.key == "йена" })
        XCTAssertEqual(en.first { $0.key == "иена" }?.was, ["йена"])
        again.switchDeck("ru-en")
        let english = Repo(store: again, words: en)
        XCTAssertEqual(english.store.progress["иена"], got)
    }
}
