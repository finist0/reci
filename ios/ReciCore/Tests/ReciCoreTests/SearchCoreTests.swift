import Foundation
import XCTest
@testable import ReciCore

// The search core over the shared fixtures and the decks the app carries.
final class SearchCoreTests: XCTestCase {
    private let text = Fixtures.json("tests/search-text.json") as! [String: Any]
    private let fx = Fixtures.json("tests/search-decks.json") as! [String: Any]

    private func rows(_ name: String) -> [[Any]] { text[name] as! [[Any]] }

    private var decks: [Deck] {
        (fx["decks"] as! [[String: String]]).map { Deck(id: $0["id"]!, target: $0["target"]!, native: $0["native"]!, words: "", grammar: "") }
    }

    private func data(_ value: Any) -> Data { try! JSONSerialization.data(withJSONObject: value) }

    private func index(_ d: Deck) -> SearchCore.Index {
        let words = try! Word.decode(data((fx["words"] as! [String: Any])[d.id]!), deck: d)
        let g = (fx["grammar"] as! [String: Any])[d.id]
        let topics = g.map { try! JSONDecoder().decode([GrammarTopic].self, from: data($0)) } ?? []
        return SearchCore.index(d, words, topics)
    }

    func testTextFoldsToTheStrictAndTheLooseKey() {
        for r in rows("fold") {
            let (lang, input, strict, loose) = (r[0] as! String, r[1] as! String, r[2] as! String, r[3] as! String)
            XCTAssertEqual(SearchCore.fold(input, lang), strict, "\(lang) \(input)")
            XCTAssertEqual(SearchCore.loose(strict), loose, "\(lang) \(input)")
        }
    }

    func testAQueryInPlainLatinLettersIsLookedUpLoosely() {
        for r in rows("plain") { XCTAssertEqual(SearchCore.isPlain(r[0] as! String), r[1] as! Bool, r[0] as! String) }
    }

    func testTheDirectionAUserLeftAnOlderChoiceOfTranslationsToo() {
        for r in rows("dir") {
            XCTAssertEqual(SearchCore.effectiveDir(r[0] as? String, r[1] as? Bool, r[2] as! String, r[3] as! String), r[4] as! String, "\(r)")
        }
    }

    func testTheTypesLeftOutUnknownNamesPassedOverAndAllOfThemNone() {
        for r in rows("off") { XCTAssertEqual(SearchCore.offTypes(r[0] as? String), r[1] as! [String], "\(r)") }
    }

    func testATranslationPartsIntoHeadwords() {
        for r in rows("items") { XCTAssertEqual(SearchCore.items(r[0] as! String), r[1] as! [String], r[0] as! String) }
    }

    func testAFieldMatchesWholeByItsStartOrByTheStartOfAWord() {
        for r in rows("tiers") {
            let (field, q) = (r[0] as! String, r[1] as! String)
            XCTAssertEqual(SearchCore.titleTier(field, q), r[2] as! Int, "\(field) / \(q)")
            XCTAssertEqual(SearchCore.textTier(field, q), r[3] as! Int, "\(field) / \(q)")
        }
    }

    func testPlainLatinFindsBothWordsOfAPairByFrequencyAWordTypedAsWrittenOnlyItself() {
        let d = decks[0]
        let pairs = text["pairs"] as! [[String]]
        XCTAssertGreaterThan(pairs.count, 30)
        for p in pairs {
            let (key, a, b) = (p[0], p[1], p[2])
            XCTAssertNotEqual(SearchCore.fold(a, "sr"), SearchCore.fold(b, "sr"), "\(a) \(b)")
            XCTAssertEqual(SearchCore.loose(SearchCore.fold(a, "sr")), key)
            XCTAssertEqual(SearchCore.loose(SearchCore.fold(b, "sr")), key)
            let cards: [[String: Any]] = [["key": a, "cyr": a, "pos": "noun", "rank": 1], ["key": b, "cyr": b, "pos": "noun", "rank": 2]]
            let ix = SearchCore.index(d, try! Word.decode(data(cards), deck: d))
            func hits(_ q: String) -> [String] {
                SearchCore.run([ix], SearchCore.Settings(learn: "sr"), q).filter { $0.lang == "sr" }.flatMap(\.hits)
            }
            XCTAssertEqual(hits(key), ["sr-ru:\(a)", "sr-ru:\(b)"], key)
            XCTAssertEqual(hits(a), ["sr-ru:\(a)"], a)
            XCTAssertEqual(hits(b), ["sr-ru:\(b)"], b)
            // In Latin letters with marks, as strict as in Cyrillic.
            for w in [a, b] {
                let latin = SearchCore.fold(w, "sr")
                if !SearchCore.isPlain(latin) { XCTAssertEqual(hits(latin), ["sr-ru:\(w)"], w) }
            }
        }
    }

    func testTheSearchCasesOverTheSmallDecks() {
        let indexes = Dictionary(uniqueKeysWithValues: decks.map { ($0.id, index($0)) })
        let cases = (Fixtures.json("tests/search.json") as! [String: Any])["cases"] as! [[String: Any]]
        XCTAssertGreaterThan(cases.count, 30)
        for c in cases {
            let s = c["settings"] as! [String: Any]
            let settings = SearchCore.Settings(learn: s["learn"] as! String, dir: s["dir"] as! String,
                                               off: Set(s["off"] as! [String]), inText: s["inText"] as! Bool,
                                               skipText: s["skipText"] as? Bool ?? false)
            let got = SearchCore.run((c["decks"] as! [String]).map { indexes[$0]! }, settings, c["query"] as! String)
                .map { "\($0.lang) \($0.type) \($0.total) \($0.hits)" }
            let expect = (c["expect"] as! [[Any]]).map { "\($0[0] as! String) \($0[1] as! String) \($0[2] as! Int) \($0[3] as! [String])" }
            XCTAssertEqual(got, expect, c["name"] as! String)
        }
    }

    // The decks the app carries: the data change, so no exact order, only what must hold.
    private func real(_ id: String) -> SearchCore.Index {
        let all = try! JSONDecoder().decode([Deck].self, from: Data(contentsOf: Fixtures.assets.appendingPathComponent("decks.json")))
        let d = all.first { $0.id == id }!
        let words = try! Word.decode(Data(contentsOf: Fixtures.assets.appendingPathComponent(d.words)), deck: d)
        let topics = d.grammar.isEmpty ? [] : try! JSONDecoder().decode([GrammarTopic].self, from: Data(contentsOf: Fixtures.assets.appendingPathComponent(d.grammar)))
        return SearchCore.index(d, words, topics)
    }

    func testTheDecksTheAppCarries() {
        var t = Date()
        let srRu = real("sr-ru"), ruSr = real("ru-sr"), srEn = real("sr-en")
        print("index of three decks: \(Int(Date().timeIntervalSince(t) * 1000)) ms")
        let sr = SearchCore.Settings(learn: "sr")
        func first(_ ixs: [SearchCore.Index], _ q: String) -> [String] {
            SearchCore.run(ixs, sr, q).first { $0.lang == "sr" && $0.type == "words" }?.hits ?? []
        }
        for q in ["kuca", "kuća", "кућа", "KUĆA"] { XCTAssertEqual(first([srRu], q).first, "sr-ru:кућа", q) }
        let sto = first([srRu], "sto")
        let shto = sto.firstIndex(of: "sr-ru:што"), sto100 = sto.firstIndex(of: "sr-ru:сто")
        XCTAssertNotNil(shto)
        XCTAssertNotNil(sto100)
        if let shto, let sto100 { XCTAssertLessThan(shto, sto100, "што before сто") }
        XCTAssertFalse(first([srRu], "сто").contains("sr-ru:што"), "Cyrillic сто is strict")
        let dom = SearchCore.run([srRu, ruSr], sr, "дом")
        var langs: [String] = []
        for s in dom where !langs.contains(s.lang) { langs.append(s.lang) }
        XCTAssertEqual(langs, ["sr", "ru"], "дом in both languages")
        XCTAssertTrue(dom.first { $0.lang == "ru" && $0.type == "words" }?.hits.contains("ru-sr:дом") ?? false)
        XCTAssertTrue(SearchCore.run([srEn], SearchCore.Settings(learn: "sr", dir: "en", inText: true), "to be").first?.hits.contains("sr-en:бити") ?? false,
                      "an English query finds by the translations")
        XCTAssertFalse(SearchCore.run([srEn], SearchCore.Settings(learn: "sr", dir: "en"), "to be").contains { $0.type == "words" }, "and only with «Перевод»")
        XCTAssertFalse(dom.first { $0.lang == "ru" && $0.type == "words" }?.hits.contains("sr-ru:кућа") ?? true,
                       "without «Перевод» a card is found by its own headword only")
        t = Date()
        let all = SearchCore.run([srRu, ruSr], SearchCore.Settings(learn: "sr", inText: true), "дом")
        print("first search in the text of two decks, folding it: \(Int(Date().timeIntervalSince(t) * 1000)) ms")
        XCTAssertGreaterThan(all.reduce(0) { $0 + $1.total }, dom.reduce(0) { $0 + $1.total }, "the text finds more")
    }

    func testASearchOffTheMainThreadStopsOnceCancelled() {
        let ix = real("sr-ru")
        let settings = SearchCore.Settings(learn: "sr", inText: true)
        var asked = 0
        XCTAssertFalse(SearchCore.run([ix], settings, "дом", cancelled: { asked += 1; return false }).isEmpty)
        XCTAssertEqual(asked, ix.docs.count / 256, "asked each 256 cards")
        XCTAssertEqual(SearchCore.run([ix], settings, "дом", cancelled: { true }).count, 0)
    }
}
