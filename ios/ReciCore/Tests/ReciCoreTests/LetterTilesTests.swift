import XCTest
@testable import ReciCore

// The tiles a word is built from: the cases all three ports run, then words of the decks:
// swift test --filter LetterTilesTests
final class LetterTilesTests: XCTestCase {
    private let fx = Fixtures.json("tests/letter-tiles.json") as! [String: Any]

    private func rows(_ value: Any?) -> [[Any]] { value as! [[Any]] }

    private func objects(_ value: Any?) -> [[String: Any]] { value as! [[String: Any]] }

    private func deck(_ lang: String) -> [[String]] { (fx["decks"] as! [String: [[String]]])[lang]! }

    private func row(_ s: LetterTiles.State) -> String { s.tiles.map { $0?.text ?? "" }.joined(separator: " ") }

    private func begin(_ o: [String: Any]) -> LetterTiles.State? {
        LetterTiles.start(
            o["answer"] as! String, lang: o["lang"] as! String, seed: Int32(o["seed"] as! Int), meanings: o["meanings"] as? [String] ?? [],
            native: o["native"] as? String ?? "", latin: o["latin"] as? Bool ?? false, others: o["others"] as? [String] ?? [],
            pool: (o["deck"] as? String).map { deck($0).map { $0[0] } } ?? o["pool"] as? [String] ?? [],
            count: o["count"] as? Int ?? 8, longest: o["longest"] as? Int ?? 4
        )
    }

    func testASeedAndTheTapsGiveTheTilesOfTheOtherPorts() throws {
        for r in rows(fx["seeds"]) { XCTAssertEqual(LetterTiles.seedOf(r[0] as! String), Int32(r[1] as! Int), "\(r[0])") }
        for c in objects(fx["cases"]) {
            let start = c["start"] as! [String: Any], what = "\(start["answer"]!) \(start["seed"]!)"
            var s = try XCTUnwrap(begin(start), what)
            XCTAssertEqual(row(s), c["tiles"] as! String, what)
            for t in rows(c["taps"]) {
                let tile = try XCTUnwrap(s.tiles[t[0] as! Int], what)
                let (next, how) = LetterTiles.tap(s, tile.id, columns: start["columns"] as! Int)
                XCTAssertEqual([how?.rawValue ?? "", LetterTiles.built(next), row(next)], t.dropFirst().map { $0 as! String }, what)
                s = next
            }
            XCTAssertTrue(s.done, what)
            let v = LetterTiles.verdict(s), verdict = c["verdict"] as! [Any]
            XCTAssertEqual(v.kind.rawValue, verdict[0] as! String, what)
            // A near miss of the tiles is always one wrong tile.
            XCTAssertEqual(s.slips == 1, verdict[1] is String, what)
            XCTAssertEqual(v.diff.map { [$0.kind.rawValue, $0.text] }, verdict[2] as! [[String]], what)
        }
    }

    // Builds a word to its end, taking now one, now another of the tiles that fit.
    private func build(_ what: String, _ first: LetterTiles.State?, _ count: Int) throws -> LetterTiles.State {
        var s = try XCTUnwrap(first, what)
        var step = 0
        while !s.done {
            let tiles = s.tiles.compactMap { $0 }
            XCTAssertEqual(Set(tiles.map { $0.text.replacingOccurrences(of: "ё", with: "е") }).count, count, "\(what): \(row(s))")
            let right = tiles.filter { LetterTiles.fits(s, $0.text) }
            if right.isEmpty {
                XCTFail("\(what): nothing fits in \(row(s))")
                return s
            }
            let (next, how) = LetterTiles.tap(s, right[step % right.count].id, columns: count == 8 ? 4 : 3)
            XCTAssertEqual(how, .right, what)
            XCTAssertGreaterThan(LetterTiles.built(next).utf16.count, LetterTiles.built(s).utf16.count, what)
            s = next
            step += 1
        }
        return s
    }

    func testARightTileIsAlwaysThereInWordsOfTheDecks() throws {
        for d in objects(Fixtures.json("app/app/src/main/assets/decks.json")) {
            let lang = d["target"] as! String
            let words = objects(Fixtures.json("app/app/src/main/assets/\(d["words"]!)"))
                .filter { TypedAnswer.typeable($0["cyr"] as! String, pos: $0["pos"] as! String, lang: lang) }
            XCTAssertGreaterThan(words.count, 1000, lang)
            // A debug build is slow, so fewer words than the other ports take.
            for i in stride(from: 0, to: words.count, by: 31) {
                let answer = words[i]["cyr"] as! String, count = [6, 8, 9][i % 3]
                let s = LetterTiles.start(
                    answer, lang: lang, seed: LetterTiles.seedOf(words[i]["key"] as! String), meanings: words[i]["meanings"] as! [String],
                    native: d["native"] as! String, latin: lang == "sr" && i % 2 == 1, count: count
                )
                let built = LetterTiles.built(try build(answer, s, count))
                XCTAssertEqual(TypedAnswer.check(built, answer, lang: lang).kind, .right, "\(answer) -> \(built)")
            }
        }
    }

    func testARightTileIsAlwaysThereInWordsOfOtherLanguages() throws {
        for lang in (fx["decks"] as! [String: Any]).keys.sorted() {
            let cards = deck(lang), pool = cards.map { $0[0] }
            for c in cards {
                for seed in Int32(0)..<5 {
                    _ = try build("\(c[0]) (\(seed))", LetterTiles.start(c[0], lang: lang, seed: seed, meanings: [c[1]], native: "en", pool: pool), 8)
                }
            }
        }
    }

    // Thai and Hindi join letters that are two here into one Character.
    func testLettersThatSwiftReadsAsOneAreTilesOfTheirOwn() throws {
        let pool = ["กขคง", "จฉชซ", "ญฎฏฐ", "ฑฒณด", "ตถทธ"]
        let s = try build("น้ำ", LetterTiles.start("น้ำ", lang: "th", seed: 1, pool: pool), 8)
        XCTAssertEqual(LetterTiles.built(s), "น้ำ")
        XCTAssertEqual(s.card.word.units.count, 2)
    }

    func testADeckOfAFewWordsGivesNoTiles() {
        XCTAssertNil(LetterTiles.start("ねこ", lang: "ja", seed: 1, pool: ["ねこ", "みず"]))
        XCTAssertNil(LetterTiles.start("123", lang: "sr", seed: 1))
        // Letters enough, but most of them start a synonym.
        XCTAssertNil(LetterTiles.start("lama", lang: "de", seed: 1, others: "bcdefghijk".map { "\($0)o" }, pool: ["abcdefg", "hijklmno"]))
    }

    func testAWrongTileTappedTwiceIsOneMistake() throws {
        let start = try XCTUnwrap(LetterTiles.start("кућа", lang: "sr", seed: 1))
        let bad = start.tiles.compactMap { $0 }.filter { !LetterTiles.fits(start, $0.text) }
        let (one, wrong) = LetterTiles.tap(start, bad[0].id, columns: 4)
        XCTAssertEqual(wrong, .wrong)
        XCTAssertEqual(LetterTiles.built(one), "")
        let (same, again) = LetterTiles.tap(one, bad[0].id, columns: 4)
        XCTAssertEqual(again, .again)
        XCTAssertEqual(LetterTiles.verdict(same).kind, .near)
        XCTAssertEqual(LetterTiles.verdict(LetterTiles.tap(same, bad[1].id, columns: 4).0).kind, .wrong)
        XCTAssertNil(LetterTiles.tap(same, 999, columns: 4).1)
    }
}
