import XCTest
@testable import ReciCore

// The word of a card drawn through a field of letters: the cases all three ports run, then words
// of the decks:
// swift test --filter LetterSnakeTests
final class LetterSnakeTests: XCTestCase {
    private typealias S = LetterSnake
    private let fx = Fixtures.json("tests/letter-snake.json") as! [String: Any]
    private let pools = (Fixtures.json("tests/letter-tiles.json") as! [String: Any])["decks"] as! [String: [[String]]]

    private func objects(_ value: Any?) -> [[String: Any]] { value as! [[String: Any]] }

    private func begin(_ o: [String: Any]) -> S.State? {
        S.start(
            o["answer"] as! String, lang: o["lang"] as! String, seed: Int32(o["seed"] as! Int), meanings: o["meanings"] as? [String] ?? [],
            native: o["native"] as? String ?? "", latin: o["latin"] as? Bool ?? false, others: o["others"] as? [String] ?? [],
            pool: (o["deck"] as? String).map { pools[$0]!.map { $0[0] } } ?? o["pool"] as? [String] ?? [],
            rows: o["rows"] as? Int ?? 5, longest: o["longest"] as? Int ?? 3, phrase: o["phrase"] as? Bool ?? false
        )
    }

    private func drag(_ s: S.State, _ points: [(Double, Double)]) throws -> S.Line {
        let first = try XCTUnwrap(S.press(s, points[0].0, points[0].1))
        return points.dropFirst().reduce(first) { S.follow(s, $0, $1.0, $1.1) }
    }

    private func through(_ s: S.State, _ cells: [Int]) throws -> S.Line {
        try drag(s, cells.map { (Double($0 % s.columns) + 0.5, Double($0 / s.columns) + 0.5) })
    }

    private func lift(_ s: S.State, _ line: S.Line) -> (S.State, S.Lift) { S.lift(s, S.lifted(line)) }
    private func tap(_ s: S.State, _ cell: Int) -> (S.State, S.Lift) { lift(s, S.pressCell(s, cell)) }

    // A field given by hand.
    private func field(_ word: String, _ cells: String, start: Int = 0) -> S.State {
        S.fromField(SchoolExercises.Snake(columns: 3, rows: 3, cells: cells.map { String($0) }, start: start, path: [], letters: word.map { String($0) }), lang: "sr")
    }

    func testASeedAndTheStrokesGiveTheFieldAndTheLineOfTheOtherPorts() throws {
        for c in objects(fx["cases"]) {
            let start = c["start"] as! [String: Any], what = "\(start["answer"]!) \(start["seed"]!)"
            if c["none"] != nil {
                XCTAssertNil(begin(start), what)
                continue
            }
            var s = try XCTUnwrap(begin(start), what)
            XCTAssertEqual([s.columns, s.rows], [c["cols"] as! Int, c["rows"] as! Int], what)
            XCTAssertEqual(s.cells, c["cells"] as! [String], what)
            XCTAssertEqual(s.laid, c["laid"] as! [Int], what)
            for t in c["strokes"] as! [[Any]] {
                let points = (t[0] as! [[Any]]).map { (($0[0] as! NSNumber).doubleValue, ($0[1] as! NSNumber).doubleValue) }
                let line = try drag(s, points), (next, how) = lift(s, line)
                XCTAssertEqual(line.trail, t[1] as! [Int], what)
                XCTAssertEqual(how.rawValue, t[2] as! String, what)
                XCTAssertEqual(next.trail, t[3] as! [Int], what)
                XCTAssertEqual(S.built(next), t[4] as! String, what)
                s = next
            }
            XCTAssertTrue(s.done, what)
            let v = S.verdict(s), verdict = c["verdict"] as! [Any]
            XCTAssertEqual(v.kind.rawValue, verdict[0] as! String, what)
            XCTAssertEqual(s.slips == 1, verdict[1] is String, what)
            XCTAssertEqual(v.diff.map { [$0.kind.rawValue, $0.text] }, verdict[2] as! [[String]], what)
        }
    }

    func testTheWordsOfTheDecksLieInTheirFields() throws {
        for d in objects(Fixtures.json("app/app/src/main/assets/decks.json")) {
            let lang = d["target"] as! String
            let all = objects(Fixtures.json("app/app/src/main/assets/\(d["words"]!)"))
            let typed = all.filter { TypedAnswer.typeable($0["cyr"] as! String, pos: $0["pos"] as! String, lang: lang) }
            let words = typed + all.filter { $0["pos"] as! String == "phrase" }
            // A debug build is slow, so fewer words than the other ports take.
            for i in stride(from: 0, to: words.count, by: 31) {
                let answer = words[i]["cyr"] as! String, rows = [5, 4, 3][i % 3], phrase = words[i]["pos"] as! String == "phrase"
                guard let s = S.start(
                    answer, lang: lang, seed: LetterTiles.seedOf(words[i]["key"] as! String), meanings: words[i]["meanings"] as! [String],
                    native: d["native"] as! String, latin: lang == "sr" && i % 2 == 1, rows: rows, phrase: phrase
                ) else {
                    let cells = answer.filter { $0.isLetter || $0 == " " || $0 == "-" }.count
                    let long = phrase ? cells > [18, 14, 9][i % 3] : rows == 3
                    XCTAssertTrue(answer.filter(\.isLetter).count < 4 || long, answer)
                    continue
                }
                let n = s.laid.count, lying = rows < 5
                let field = n <= 5 ? [3, 3] : n <= 9 ? (lying ? [5, 3] : [3, 5]) : lying ? [5, 4] : n <= 14 ? [4, 5] : [5, 5]
                XCTAssertEqual([s.columns, s.rows], field, answer)
                XCTAssertEqual(s.cells.count, s.columns * s.rows, answer)
                XCTAssertTrue(s.cells.indices.allSatisfy { s.laid.contains($0) || !LetterTiles.isGap(s.cells[$0]) }, "\(answer): a space among the wrong cells")
                XCTAssertGreaterThanOrEqual(s.cells.count - s.laid.count, 4, answer)
                XCTAssertTrue(zip(s.laid, s.laid.dropFirst()).allSatisfy { SchoolExercises.neighbours($0, $1, s.columns) }, answer)
                XCTAssertEqual(s.first, s.laid[0], answer)
                let line = try through(s, s.laid)
                XCTAssertEqual(line.trail, s.laid, answer)
                let (done, _) = lift(s, line)
                XCTAssertTrue(done.done && S.verdict(done).kind == .right, answer)
                XCTAssertEqual(TypedAnswer.check(S.built(done), answer, lang: lang).kind, .right, answer)
            }
        }
    }

    func testWordsWithNothingToLayOutGetNoField() {
        // With its first letter given, a word of three leaves nothing to look for.
        XCTAssertNil(S.start("сат", lang: "sr", seed: 1))
        XCTAssertNil(S.start("ねこ", lang: "ja", seed: 1, pool: ["ねこ", "みず"]))
        XCTAssertNil(S.start("достопримечательность", lang: "ru", seed: 1, rows: 3, longest: 1))
    }

    private func phrase(_ text: String, rows: Int = 5, seed: Int32 = 5) -> S.State? { S.start(text, lang: "sr", seed: seed, rows: rows, phrase: true) }

    func testAPhraseLiesLetterByLetterWithItsSpacesInCellsOfTheirOwn() throws {
        let s = try XCTUnwrap(phrase("бог те видео"))
        XCTAssertEqual([s.columns, s.rows], [4, 5])
        XCTAssertEqual(s.laid.map { s.cells[$0] }, "бог те видео".map { String($0) })
        let lying = try XCTUnwrap(phrase("бог те видео", rows: 4))
        XCTAssertEqual([lying.columns, lying.rows, lying.laid.count], [5, 4, 12])
        XCTAssertNil(phrase("бог те видео", rows: 3))
        // Eighteen cells and nineteen.
        XCTAssertEqual(phrase("хвала на поклонима")?.columns, 5)
        XCTAssertNil(phrase("хвала на поклонима ј"))
        XCTAssertNil(phrase("бог (" + String(repeating: "а", count: 100) + ")"))
        XCTAssertEqual(phrase("из-за тебе")?.laid.count, 10)
        // The dash and the comma are written, the space after the comma is drawn.
        for text in ["да, хвала", "не — хвала", "Како си?"] {
            let x = try XCTUnwrap(phrase(text), text)
            let (done, _) = lift(x, try through(x, x.laid))
            XCTAssertEqual(S.built(done), text)
            XCTAssertEqual(S.verdict(done).kind, .right, text)
        }
    }

    func testALineThatForgetsTheSpaceFindsNothingToGoOnWith() throws {
        for seed in Int32(1)...300 {
            let s = try XCTUnwrap(phrase("бог те видео", seed: seed))
            for k in [2, 5] {
                for c in s.cells.indices where SchoolExercises.neighbours(c, s.laid[k], s.columns) {
                    XCTAssertNotEqual(s.cells[c], s.cells[s.laid[k + 2]], "\(seed): \(s.cells)")
                }
            }
        }
    }

    func testAPairOfLatinLettersTakesOneCell() throws {
        let s = try XCTUnwrap(S.start("љубав", lang: "sr", seed: 3, latin: true))
        XCTAssertEqual(s.laid.map { s.cells[$0] }, ["lj", "u", "b", "a", "v"])
    }

    func testTheRightBeginningStaysAndTheFirstWrongLetterGoesWithAllAfterIt() throws {
        let base = field("кућа", "хкеоучећа", start: 1)
        let (one, wrong) = lift(base, try through(base, [1, 4, 3]))
        XCTAssertEqual(wrong, .wrong)
        XCTAssertEqual(one.trail, [1, 4])
        XCTAssertEqual(S.built(one), "ку")
        XCTAssertEqual(one.tried, [3])
        XCTAssertEqual(S.verdict(one).kind, .near)
        // The same letter at the same place is one mistake still.
        let (same, again) = tap(one, 3)
        XCTAssertEqual(again, .again)
        XCTAssertEqual(same.slips, 1)
        XCTAssertEqual(same.trail, [1, 4])
        let (two, second) = tap(same, 5)
        XCTAssertEqual(second, .wrong)
        XCTAssertEqual(S.verdict(two).kind, .wrong)
        // A line begun elsewhere takes nothing from the beginning found, and is no mistake.
        let (after, elsewhere) = tap(two, 8)
        XCTAssertEqual(elsewhere, .elsewhere)
        XCTAssertEqual(after.slips, 2)
        XCTAssertEqual(after.trail, [1, 4])
    }

    func testBackOverACellTakesTheLastOffAndSoDoesATapOnIt() throws {
        let base = field("кућа", "куоаћчеха")
        XCTAssertEqual(try through(base, [0, 1, 2, 1]).trail, [0, 1])
        XCTAssertEqual(try through(base, [0, 1, 0]).trail, [0])
        let s = lift(base, try through(base, [0, 1])).0
        XCTAssertEqual(tap(s, 1).0.trail, [0])
        XCTAssertEqual(tap(tap(s, 1).0, 0).0.trail, [])
        // On an earlier cell it cuts the line there.
        XCTAssertEqual(tap(s, 0).0.trail, [0])
        XCTAssertEqual(tap(s, 0).0.slips, 0)
        // Down on the last cell and on: no cell is lost.
        XCTAssertEqual(lift(s, try through(s, [1, 2])).1, .wrong)
    }

    func testAFingerTakesTheCellsItGoesThroughNotThoseItOnlyTouches() throws {
        let s = field("кућа", "куоачћеха")
        // One long move is all the cells on its way, also along the edge of the next row.
        XCTAssertEqual(try drag(s, [(0.5, 0.5), (2.5, 0.5)]).trail, [0, 1, 2])
        XCTAssertEqual(try drag(s, [(0.5, 0.8), (2.5, 0.8)]).trail, [0, 1, 2])
        XCTAssertEqual(try drag(s, [(0.5, 0.5), (0.95, 0.5), (0.95, 1.1), (0.5, 1.5)]).trail, [0, 3])
        // A corner cut on one side of it takes the cell of that side; straight through the corner none.
        XCTAssertEqual(try drag(s, [(0.5, 0.5), (1.2, 0.8), (1.5, 1.5)]).trail, [0, 1, 4])
        XCTAssertEqual(try drag(s, [(0.5, 0.5), (0.8, 1.2), (1.5, 1.5)]).trail, [0, 3, 4])
        XCTAssertEqual(try drag(s, [(0.5, 0.5), (1.5, 1.5)]).trail, [0])
        // Out of the field and back into a neighbour.
        XCTAssertEqual(try drag(s, [(0.5, 0.5), (0.5, -2), (1.5, -2), (1.5, 0.5)]).trail, [0, 1])
        XCTAssertNil(S.press(s, -0.1, 1))
        // A cell is taken once.
        XCTAssertEqual(try through(s, [0, 1, 4, 3, 0]).trail, [0, 1, 4, 3])
    }

    func testARightBeginningThatLeadsNowhereIsNoTrap() throws {
        // м, а and the wrong м: no а beside it is left, so no letter there can be a mistake.
        let base = field("мама", "имаатмсми", start: 1)
        let (s, how) = lift(base, try through(base, [1, 2, 5, 8]))
        XCTAssertEqual(how, .again)
        XCTAssertEqual(s.trail, [1, 2, 5])
        XCTAssertEqual(s.slips, 0)
        let back = tap(s, 5).0
        XCTAssertEqual(back.trail, [1, 2])
        XCTAssertEqual(S.built(back), "ма")
    }

    func testAnyWayThroughTheRightLettersIsTheWord() throws {
        let s = field("око", "окоокохха", start: 3)
        XCTAssertFalse(lift(s, try through(s, [3, 4, 1])).0.done)
        XCTAssertTrue(lift(s, try through(s, [3, 4, 5])).0.done)
        // The word is there before the finger is lifted.
        XCTAssertTrue(S.complete(s, [3, 4, 5]))
        XCTAssertFalse(S.complete(s, [3, 4]))
    }

    func testAMarkedStartIsTheOnlyOne() throws {
        let s = field("око", "окоокхххх")
        for line in [S.pressCell(s, 2), try through(s, [2, 1, 0])] {
            let (after, how) = lift(s, line)
            XCTAssertEqual(how, .elsewhere)
            XCTAssertEqual(after.trail, [])
            XCTAssertEqual(after.slips, 0)
        }
        XCTAssertEqual(tap(s, 0).1, .right)
    }

    func testTheWordOfAnotherCardWithThisTranslationIsNoMistake() throws {
        let base = field("кућа", "кућосаеха"), card = base.word.card
        let other = LetterTiles.Line(LetterTiles.Letters(units: ["к", "о", "с"]))
        let also = LetterTiles.Card(
            lang: card.lang, latin: card.latin, word: card.word, alphabet: card.alphabet, known: card.known, pool: card.pool, rules: card.rules,
            marks: card.marks, also: [other], sisters: card.sisters, line: card.line)
        let s = S.State(word: LetterTiles.State(card: also, seed: 0, tiles: []), columns: 3, rows: 3, cells: base.cells, laid: base.laid, first: base.first)
        let (after, how) = lift(s, try through(s, [0, 3, 4]))
        XCTAssertEqual(how, .again)
        XCTAssertEqual(after.trail, [])
        XCTAssertEqual(after.slips, 0)
    }
}
