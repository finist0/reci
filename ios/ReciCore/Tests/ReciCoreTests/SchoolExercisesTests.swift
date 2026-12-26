import Foundation
import XCTest
@testable import ReciCore

// The exercises over tests/school-exercises.json, the cases web school-exercises.test.mjs runs.
final class SchoolExercisesTests: XCTestCase {
    private typealias E = SchoolExercises

    private struct Case {
        let lang, translation: String
        let rows: [SchoolList.ColumnRow]
        let pool: [(word: String, meanings: [String])]
        let seeds: [[String: Any]]

        init(_ set: [String: Any]) {
            lang = set["lang"] as! String
            translation = set["translation"] as! String
            rows = (set["rows"] as! [[String: Any]]).map {
                SchoolList.ColumnRow(key: $0["key"] as! String, word: $0["word"] as! String, meanings: $0["meanings"] as! [String],
                                     example: $0["example"] as! String, exampleTr: $0["exampleTr"] as! String)
            }
            pool = (set["pool"] as! [[Any]]).map { (word: $0[0] as! String, meanings: $0[1] as! [String]) }
            seeds = set["seeds"] as! [[String: Any]]
        }
        var deck: SchoolExercises.Deck {
            SchoolExercises.Deck(rows, lang: lang, pool: SchoolExercises.Pool(pool, lang: lang, translation: translation))
        }
    }

    private let fx = Fixtures.json("tests/school-exercises.json") as! [String: Any]
    private lazy var sets = (fx["sets"] as! [[String: Any]]).map(Case.init)

    private func questions(_ deck: E.Deck, _ kind: E.Kind, _ seed: UInt32, only: Set<String>? = nil) -> [E.Question] {
        var run = E.Run(deck, kind, seed: seed, only: only), out = [E.Question]()
        while let q = run.question {
            out.append(q)
            run.next()
        }
        XCTAssertEqual(out.count, run.total)
        return out
    }

    // A question as the fixture writes it.
    private func flat(_ q: E.Question) -> NSDictionary {
        var out: [String: Any] = ["type": q.kind.rawValue, "key": q.key, "prompt": q.prompt]
        if let s = q.snake {
            out.merge(["cols": s.columns, "rows": s.rows, "cells": s.cells, "start": s.start, "path": s.path, "letters": s.letters]) { $1 }
        } else {
            out.merge(["options": q.options, "answer": q.answer]) { $1 }
        }
        if q.kind == .blank { out.merge(["sentence": q.sentence, "translation": q.translation]) { $1 } }
        return out as NSDictionary
    }

    func testTheNumbersOfASeedAreTheSameOnEveryPlatform() {
        let f = fx["random"] as! [String: Any], n = f["n"] as! Int
        for (seed, name) in [(UInt32(0), "seed0"), (7, "seed7")] {
            var numbers = E.Numbers(seed: seed)
            let expected = f[name] as! [Int]
            XCTAssertEqual(expected.map { _ in numbers.next(n) }, expected, name)
        }
    }

    func testAWordPartsIntoTheCellsOfAGrid() {
        for c in fx["letters"] as! [[Any]] {
            XCTAssertEqual(E.letters(c[0] as! String, c[1] as! String), c[2] as? [String], c[0] as! String)
        }
    }

    func testTheFieldGrowsWithTheWordAndLiesWhereTheScreenIsLow() {
        for c in fx["fields"] as! [[String: Any]] {
            let high = c["high"] as! Int
            XCTAssertEqual(E.longestWord(high), c["longest"] as! Int)
            for f in c["fields"] as! [[Int]] {
                XCTAssertEqual(E.fieldFor(f[0], high).map { [$0.columns, $0.rows] } ?? [], Array(f.dropFirst()), "\(f[0]) cells, \(high) rows")
            }
        }
    }

    func testAPhraseIsDrawnWithItsSpacesInTheFieldTheScreenHasRoomFor() throws {
        for c in fx["snakes"] as! [[String: Any]] {
            let word = c["word"] as! String, lang = c["lang"] as! String
            let row = SchoolList.ColumnRow(key: "k", word: word, meanings: ["x"], example: "", exampleTr: "")
            let deck = E.Deck([row], lang: lang, pool: E.Pool([], lang: lang, translation: "ru"))
            let q = try XCTUnwrap(E.Run(deck, .snake, seed: UInt32(c["seed"] as! Int), high: c["high"] as! Int).question, word)
            XCTAssertEqual(flat(q), c["question"] as! NSDictionary, word)
            let snake = try XCTUnwrap(q.snake)
            XCTAssertEqual(snake.cells.filter(LetterTiles.isGap).count, snake.letters.filter(LetterTiles.isGap).count, "\(word): no wrong space")
        }
    }

    func testMisspellingsFollowTheSlipsOfTheLanguageThenSwapsDropsAndDoubles() {
        for c in fx["misspellings"] as! [[Any]] {
            XCTAssertEqual(E.misspellings(c[0] as! String, c[1] as! String), c[2] as! [String], c[0] as! String)
        }
    }

    func testASenseIsComparedByItsPartsWithoutRemarks() {
        for c in fx["parts"] as! [[Any]] {
            XCTAssertEqual(E.senseParts(c[0] as! String, c[1] as! String), c[2] as! [String], c[0] as! String)
        }
    }

    func testASeedMakesTheSameQuestionsAsTheFixture() {
        for set in sets {
            let deck = set.deck
            for s in set.seeds {
                let seed = UInt32(s["seed"] as! Int), exercises = s["exercises"] as! [String: [String: Any]]
                for kind in E.Kind.allCases {
                    let expected = exercises[kind.rawValue]!, items = expected["items"] as! [[String: Any]]
                    let made = questions(deck, kind, seed), name = "\(set.lang) \(seed) \(kind)"
                    XCTAssertEqual(made.map(\.key), items.map { $0["key"] as! String }, name)
                    for (q, item) in zip(made, items) { XCTAssertEqual(flat(q), item as NSDictionary, name) }
                    XCTAssertEqual(set.rows.count - deck.count(kind), expected["skipped"] as! Int, name)
                }
            }
        }
    }

    // What must hold whatever the seed.
    func testEveryQuestionHasOneRightOptionAndEverySnakeCanBeWalked() {
        for set in sets {
            let deck = set.deck
            for seed in UInt32(1)...50 {
                for kind in E.Kind.allCases {
                    for q in questions(deck, kind, seed) {
                        let name = "\(set.lang) \(seed) \(kind) \(q.key)", row = set.rows.first { $0.key == q.key }!
                        if let s = q.snake {
                            XCTAssertEqual(s.path.map { s.cells[$0] }, s.letters, name)
                            XCTAssertEqual(s.path.first, s.start, name)
                            XCTAssertTrue(zip(s.path, s.path.dropFirst()).allSatisfy { E.neighbours($0, $1, s.columns) }, name)
                            XCTAssertEqual(Set(s.path).count, s.path.count, "a cell is taken once: \(name)")
                            XCTAssertEqual(s.cells.count, s.columns * s.rows, name)
                            continue
                        }
                        XCTAssertTrue((2...4).contains(q.options.count), name)
                        XCTAssertEqual(Set(q.options.map { SearchCore.fold($0, set.lang) }).count, q.options.count, name)
                        // The senses of the word, over all its cards.
                        let same = set.rows.filter { SearchCore.fold($0.word, set.lang) == SearchCore.fold(row.word, set.lang) }
                        let own = Set(same.flatMap(\.meanings).flatMap { E.senseParts($0, set.translation) })
                        for (i, option) in q.options.enumerated() where i != q.answer {
                            let senses: [String]
                            switch kind {
                            case .meaning: senses = [option]
                            case .word: senses = set.rows.filter { $0.word == option }.flatMap(\.meanings)
                            default: senses = []
                            }
                            XCTAssertTrue(own.isDisjoint(with: senses.flatMap { E.senseParts($0, set.translation) }), "\(name): \(option) would be right too")
                        }
                    }
                }
            }
        }
    }

    func testALaterSenseOfAWordIsAskedToo() throws {
        let deck = sets[0].deck, senses = try XCTUnwrap(sets[0].rows.first { $0.key == "молим" }).meanings
        let asked = (UInt32(1)...100).flatMap { questions(deck, .meaning, $0, only: ["молим"]) }.map { $0.options[$0.answer] }
        XCTAssertEqual(Set(asked), Set(senses))
    }

    // A deck of made-up words, each with an example of its own; meanings gives the senses of a word.
    private func large(_ n: Int, _ meanings: (Int) -> [String]) -> E.Deck {
        let syllables = ["ba", "ce", "di", "fo", "gu", "ka", "le", "mi", "no", "pu"]
        let rows = (0..<n).map { i -> SchoolList.ColumnRow in
            let word = String(100_000 + i).dropFirst().map { syllables[$0.wholeNumberValue!] }.joined()
            return SchoolList.ColumnRow(key: "k\(i)", word: word, meanings: meanings(i),
                                        example: "Ovo je [\(word)a] ovde.", exampleTr: "Это \(i)")
        }
        return E.Deck(rows, lang: "sr", pool: E.Pool([], lang: "sr", translation: "ru"))
    }

    // Comparing every card with every other one would take minutes here.
    func testALargeDeckIsReadOnceAndAQuestionIsMadeWhenItIsAsked() {
        let deck = large(8000) { ["смысл \($0)", "значение \($0)"] }
        for kind in E.Kind.allCases {
            XCTAssertEqual(deck.count(kind), 8000, "\(kind)")
            var run = E.Run(deck, kind, seed: 3)
            for _ in 0..<10 { run.next() }
            XCTAssertEqual(run.number, 10)
        }
        // The part of speech was taken for the translation.
        let alike = large(8000) { _ in ["сущ."] }
        XCTAssertEqual(E.Kind.allCases.map { alike.count($0) }, [0, 0, 8000, 8000, 0])
        // The grammar stands with the translation, the nouns first.
        let grammar = large(8000) { ["смысл \($0), " + ($0 < 7200 ? "сущ., м. р." : "глагол, несов.")] }
        XCTAssertEqual(E.Kind.allCases.map { grammar.count($0) }, [Int](repeating: 8000, count: 5))
    }

    func testAnAnswerCountsOnceAndTheMistakesAreAskedAgainAlone() throws {
        let deck = sets[0].deck
        var run = E.Run(deck, .meaning, seed: 5)
        let first = try XCTUnwrap(run.question), wrong = (first.answer + 1) % first.options.count
        run.pick(wrong)
        run.pick(first.answer)
        XCTAssertEqual(run.verdict, false)
        XCTAssertEqual(run.picked, wrong)
        run.next()
        XCTAssertNil(run.verdict)
        while let q = run.question {
            run.pick(q.answer)
            XCTAssertEqual(run.verdict, true)
            run.next()
        }
        XCTAssertEqual(run.right, run.total - 1)
        XCTAssertEqual(run.mistakes, [first.key])
        XCTAssertEqual(questions(deck, .meaning, 6, only: run.mistakes).map(\.key), [first.key])
    }

    func testASnakeWithAMistakeOnTheWayCountsAsOne() {
        for ok in [true, false] {
            var run = E.Run(sets[0].deck, .snake, seed: 5)
            run.drawn(ok: ok)
            XCTAssertEqual(run.verdict, ok)
            XCTAssertEqual(run.right, ok ? 1 : 0)
            run.drawn(ok: !ok)
            XCTAssertEqual(run.verdict, ok, "an answer counts once")
        }
    }
}
