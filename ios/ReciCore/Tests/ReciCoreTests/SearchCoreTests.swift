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

    func testEachDeckIsSearchedAlongWithItsMirrorElseWithTheDeckOfTheSameTranslations() {
        let p = text["paired"] as! [String: Any]
        let listed = (p["decks"] as! [[String: String]]).map { Deck(id: $0["id"]!, target: $0["target"]!, native: $0["native"]!, words: "", grammar: "") }
        for r in p["cases"] as! [[Any]] {
            let id = r[0] as! String
            XCTAssertEqual(SearchCore.pairedDeck(listed.first { $0.id == id }!, listed)?.id, r[1] as? String, id)
        }
        // The decks the app carries.
        let all = try! JSONDecoder().decode([Deck].self, from: Data(contentsOf: Fixtures.assets.appendingPathComponent("decks.json")))
        for d in all {
            guard let paired = SearchCore.pairedDeck(d, all) else { return XCTFail(d.id) }
            XCTAssertNotEqual(paired.target, d.target, d.id)
            XCTAssertEqual(SearchCore.pairedDeck(paired, all)?.id, d.id, "\(d.id) and \(paired.id) go together")
        }
    }

    func testADirectionLooksInThePairAndTheOtherOneInItsMirrorToo() {
        let listed = ((text["paired"] as! [String: Any])["decks"] as! [[String: String]]).map { Deck(id: $0["id"]!, target: $0["target"]!, native: $0["native"]!, words: "", grammar: "") }
        for r in rows("searched") {
            let pair = listed.first { $0.id == r[0] as! String }!
            XCTAssertEqual(SearchCore.searchedDecks(pair, r[1] as! String, listed).map(\.id), r[2] as! [String], "\(r)")
        }
        for r in rows("pair") {
            let learned = listed.first { $0.id == r[1] as! String }!
            XCTAssertEqual(SearchCore.searchPair(r[0] as? String, learned, listed).id, r[2] as! String, "\(r)")
        }
    }

    // The text with ⟦ ⟧ around the spans of marks(), in UTF-16 units.
    private func marked(_ text: String, _ spans: [Range<Int>]) -> String {
        let u = Array(text.utf16)
        var out: [UInt16] = [], at = 0
        for r in spans {
            out += u[at..<r.lowerBound] + Array("⟦".utf16) + u[r] + Array("⟧".utf16)
            at = r.upperBound
        }
        out += u[at...]
        return String(decoding: out, as: UTF16.self)
    }

    func testWhatWasSearchedIsMarkedInATextAsTheSearchFoldsIt() {
        let cases = rows("marks")
        XCTAssertGreaterThan(cases.count, 30)
        for r in cases {
            let (input, query, langs, dir) = (r[0] as! String, r[1] as! String, r[2] as! [String], r[3] as! String)
            let (head, expect) = (r[4] as! Bool, r[5] as! String)
            let spans = SearchCore.marks(input, query, langs, head: head, dir: dir)
            // The braces of the parts in the other language are not shown.
            let shown = input.replacingOccurrences(of: "\\{([^}]*)\\}", with: "$1", options: .regularExpression)
            XCTAssertEqual(marked(shown, spans), expect, "\(r)")
            for i in spans.indices.dropFirst() { XCTAssertLessThan(spans[i - 1].upperBound, spans[i].lowerBound, "apart and in order") }
        }
    }

    func testEachWordASearchFindsInAFieldIsMarkedInItAndNoneItDoesNotFind() {
        // A field of the small decks found by a query of the cases, in a direction or both, is
        // marked by it, at the start of a word; one it is not found in is not. One letter finds a
        // headword only, and marks only it.
        for d in decks.prefix(2) {
            let words = try! Word.decode(data((fx["words"] as! [String: Any])[d.id]!), deck: d)
            for w in words {
                let both = [d.native, d.target]
                // The meanings of a comparison or a note are no text of it the search looks in.
                let meanings = w.pos == "compare" || w.pos == "note" ? [] : w.meanings
                var fields: [(String, [String], Bool)] = [(w.cyr, w.pos == "note" ? both : [d.target], true)]
                fields += meanings.map { ($0, both, false) }
                for e in w.examples { fields += [(e.text, [d.target], false), (e.tr, both, false)] }
                fields.append((w.note, both, false))
                for q in ["kuc", "кућ", "дом", "sam", "ко", "к", "k", "д", "doma", "cizm", "malc", "малч", "ti", "šč", "eto"] {
                    for dir in ["", d.target, d.native] {
                        let settings = SearchCore.Settings(learn: d.target, dir: dir, inText: true)
                        let found = !SearchCore.run([SearchCore.index(d, [w])], settings, q).isEmpty
                        let marked = fields.filter { !SearchCore.marks($0.0, q, $0.1, head: $0.2, dir: dir, learn: d.target).isEmpty }
                        XCTAssertEqual(!marked.isEmpty, found, "\(w.key) / \(q) / \(dir)")
                        if q.unicodeScalars.count == 1 { XCTAssertTrue(marked.allSatisfy(\.2), "\(w.key) / \(q): the headword only") }
                    }
                }
            }
        }
    }

    func testTheSearchLettersShowTheAlphabetOfTheLastLetterTypedElseOfTheKeyboard() {
        for r in rows("keys") {
            XCTAssertEqual(SearchCore.keyAlphabet(r[0] as? String, r[1] as! String, last: r[2] as? String ?? ""), r[3] as! String, "\(r)")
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

    // Runs the search cases of a fixture over the small decks: the decks of a case listed, or
    // those the screen looks in for its pair and direction.
    private func runCases(_ cases: [[String: Any]]) {
        let decks = self.decks
        let indexes = Dictionary(uniqueKeysWithValues: decks.map { ($0.id, index($0)) })
        for c in cases {
            let s = c["settings"] as! [String: Any]
            let settings = SearchCore.Settings(learn: s["learn"] as! String, dir: s["dir"] as! String,
                                               off: Set(s["off"] as! [String]), inText: s["inText"] as! Bool,
                                               skipText: s["skipText"] as? Bool ?? false)
            let ids = (c["pair"] as? String).map { pair in SearchCore.searchedDecks(decks.first { $0.id == pair }!, settings.dir, decks).map(\.id) }
                ?? c["decks"] as! [String]
            let got = SearchCore.run(ids.map { indexes[$0]! }, settings, c["query"] as! String)
                .map { "\($0.lang) \($0.type) \($0.total) \($0.hits)" }
            let expect = (c["expect"] as! [[Any]]).map { "\($0[0] as! String) \($0[1] as! String) \($0[2] as! Int) \($0[3] as! [String])" }
            XCTAssertEqual(got, expect, c["name"] as! String)
        }
    }

    func testTheSearchCasesOverTheSmallDecks() {
        let cases = (Fixtures.json("tests/search.json") as! [String: Any])["cases"] as! [[String: Any]]
        XCTAssertGreaterThan(cases.count, 30)
        runCases(cases)
    }

    private var ru: [String: Any] { Fixtures.json("tests/search-ru.json") as! [String: Any] }

    func testRussianOnASerbianKeyboardTheSoftKeyOfAFieldAndTheRussianKeyOfAQuery() {
        for r in ru["soft"] as! [[String]] { XCTAssertEqual(SearchCore.ruSoft(r[0]), r[1], r[0]) }
        for r in ru["query"] as! [[String]] { XCTAssertEqual(SearchCore.ruQuery(r[0]), r[1], r[0]) }
    }

    func testRussianOnASerbianKeyboardTheSearchCases() { runCases(ru["cases"] as! [[String: Any]]) }

    func testRussianOnASerbianKeyboardIsMarkedWhereTheSearchFindsIt() {
        for r in ru["marks"] as! [[Any]] {
            let input = r[0] as! String
            let spans = SearchCore.marks(input, r[1] as! String, r[2] as! [String], head: r[4] as! Bool, dir: r[3] as! String, learn: r[5] as! String)
            let shown = input.replacingOccurrences(of: "\\{([^}]*)\\}", with: "$1", options: .regularExpression)
            XCTAssertEqual(marked(shown, spans), r[6] as! String, "\(r)")
        }
    }

    func testAnIjekavianSpellingFindsTheEkavianCardAfterWhatIsAsTyped() {
        let ij = Fixtures.json("tests/ijekavian.json") as! [String: Any]
        let list = Ijekavian((ij["list"] as! [String]).joined(separator: "\n"))
        func index(_ id: String, _ name: String) -> SearchCore.Index {
            let d = decks.first { $0.id == id }!
            return SearchCore.index(d, try! Word.decode(data(ij[name]!), deck: d))
        }
        let of = ["sr-ru": index("sr-ru", "words"), "ru-sr": index("ru-sr", "mirror")]
        let cases = ij["cases"] as! [[String: Any]]
        XCTAssertGreaterThan(cases.count, 20)
        for c in cases {
            let s = c["settings"] as! [String: Any]
            let settings = SearchCore.Settings(learn: s["learn"] as! String, dir: s["dir"] as! String,
                                               off: Set(s["off"] as! [String]), inText: s["inText"] as! Bool, ijekavian: list)
            let got = SearchCore.run([of[c["deck"] as? String ?? "sr-ru"]!], settings, c["query"] as! String)
                .map { "\($0.lang) \($0.type) \($0.total) \($0.hits)" }
            let expect = (c["expect"] as! [[Any]]).map { "\($0[0] as! String) \($0[1] as! String) \($0[2] as! Int) \($0[3] as! [String])" }
            XCTAssertEqual(got, expect, c["name"] as! String)
        }
    }

    func testTheSearchCasesOverTheCardsOfImportedDecksSerbianByOurFormsOthersByStemsOrAsWritten() {
        let im = Fixtures.json("tests/search-imported.json") as! [String: Any]
        func deck(_ o: [String: String]) -> Deck { Deck(id: o["id"]!, target: o["target"]!, native: o["native"]!, words: "", grammar: "") }
        let finder = WordIndex.finder(im["index"] as! String, deck: deck(im["listed"] as! [String: String]))!
        var indexes: [String: SearchCore.Index] = [:]
        for d in (im["decks"] as! [[String: String]]).map(deck) {
            // The cards as the import library gives them to the repo.
            let words = ((im["cards"] as! [String: Any])[d.id] as! [[String: String]]).map { c in
                Word(card: LibraryCard(id: c["id"]!, translation: c["translation"]!, word: c["word"]!, meaning: c["meaning"]!,
                                       example: c["example"]!, gloss: c["gloss"]!, note: c["note"]!, progress: nil, sections: []), pair: d.pair)
            }
            indexes[d.id] = SearchCore.index(d, words, forms: { finder.forms($0) }, stemmer: Stem.of(d.target))
        }
        let cases = im["cases"] as! [[String: Any]]
        XCTAssertGreaterThan(cases.count, 20)
        for c in cases {
            let s = c["settings"] as! [String: Any]
            let settings = SearchCore.Settings(learn: s["learn"] as! String, dir: s["dir"] as! String,
                                               off: Set(s["off"] as! [String]), inText: s["inText"] as! Bool)
            let got = SearchCore.run([indexes[c["deck"] as! String]!], settings, c["query"] as! String)
                .map { "\($0.lang) \($0.type) \($0.total) \($0.hits)" }
            let expect = (c["expect"] as! [[Any]]).map { "\($0[0] as! String) \($0[1] as! String) \($0[2] as! Int) \($0[3] as! [String])" }
            XCTAssertEqual(got, expect, c["name"] as! String)
        }
    }

    func testAKeyOfAnImportedCardLoosensToWhatAKeyboardWithoutItsMarksTypes() {
        let loosen = (Fixtures.json("tests/search-imported.json") as! [String: Any])["loosen"] as! [[String]]
        XCTAssertGreaterThan(loosen.count, 10)
        for r in loosen { XCTAssertEqual(SearchCore.loosen(r[0]), r[1], r[0]) }
    }

    func testTheStemmersGiveTheStemsOfTheSharedFixture() {
        let stems = (Fixtures.json("tests/search-imported.json") as! [String: Any])["stems"] as! [[String]]
        let langs = Dictionary(grouping: stems) { $0[0] }
        XCTAssertEqual(langs.count, 12)
        for (lang, rows) in langs {
            let stem = Stem.of(lang)!()
            for r in rows { XCTAssertEqual(stem(r[1]), r[2], "\(lang) \(r[1])") }
        }
        XCTAssertNil(Stem.of("pl"))
        XCTAssertNil(Stem.of("sr"))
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

    func testAnImportedExampleIsFoundByItsTextWithoutTheMarksOfTheStudiedWord() {
        let d = Deck(id: "sr-en", target: "sr", native: "en", words: "", grammar: "")
        let card = LibraryCard(id: "I:1", translation: "en", word: "vrel", meaning: "surely", example: #"[Vrel] je \[1\] pala"#, gloss: "Surely it fell",
                               note: "", progress: nil, sections: [])
        let w = Word(card: card, pair: d.pair)
        for q in ["vrel je [1] pala", "je [1]"] { XCTAssertTrue(finds(w, d, q, dir: ""), q) }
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
