import Foundation
import XCTest
@testable import ReciCore

// The topics a card links to by tests/grammar-links.json, as GrammarLinksTest.kt and web/tests/grammar.test.mjs.
final class GrammarLinksTests: XCTestCase {
    private struct Card: Decodable {
        let key, cyr, pos, gram: String

        var dictionary: [String: String] { ["key": key, "cyr": cyr, "pos": pos, "gram": gram] }
    }

    private struct Case: Decodable {
        let name, target: String
        let word: Card
        let table: Bool
        let inline: String?
        let links, formsLinks: [String]
        let present: [String]?
    }

    private struct Fixture: Decodable {
        let topics: [String: [String]]
        let gender: [[String]]
        let cases: [Case]
    }

    private static let fixture = try! JSONDecoder().decode(
        Fixture.self, from: Data(contentsOf: Fixtures.root.appendingPathComponent("tests/grammar-links.json")))

    override func setUp() {
        Fixtures.loadTables()
    }

    private func links(_ c: Case, _ has: (String) -> Bool) -> Grammar.Links {
        Grammar.links(target: c.target, key: c.word.key, cyr: c.word.cyr, pos: c.word.pos, gram: c.word.gram, table: c.table, has: has)
    }

    // The topics of the reference of a case: those given, else all of its language.
    private func present(_ c: Case) -> Set<String> { Set(c.present ?? Self.fixture.topics[c.target] ?? []) }

    func testTheGenderOfEveryLabel() {
        XCTAssertFalse(Self.fixture.gender.isEmpty)
        for g in Self.fixture.gender {
            XCTAssertEqual(Grammar.gender(g[0]), g[1], g[0])
        }
    }

    func testEveryCaseOfTheFixture() {
        XCTAssertFalse(Self.fixture.cases.isEmpty)
        for c in Self.fixture.cases {
            let topics = present(c)
            XCTAssertEqual(links(c) { topics.contains($0) }, Grammar.Links(inline: c.inline, links: c.links, formsLinks: c.formsLinks), c.name)
        }
    }

    func testWithoutAReferenceNoCaseLinksAnything() {
        for c in Self.fixture.cases {
            XCTAssertEqual(links(c) { _ in false }, Grammar.Links(), c.name)
        }
    }

    // The repository takes the language, the table and the topics from the deck in use.
    func testTheRepositoryOfADeckLinksAsTheRulesOfItsLanguage() throws {
        let deckOf = ["sr": "sr-ru", "ru": "ru-sr"]
        var checked = 0
        for c in Self.fixture.cases where !c.table {
            guard let deck = deckOf[c.target] else { continue }
            let store = Fixtures.tempStore()
            store.switchDeck(deck)
            XCTAssertEqual(store.prefs.deck.target, c.target)
            let word = try Word.decode(JSONEncoder().encode([c.word.dictionary]), deck: store.prefs.deck)[0]
            let topics = present(c).sorted().map { GrammarTopic(id: $0, group: "", title: $0, blocks: []) }
            let repo = Repo(store: store, words: [word], topics: topics)
            XCTAssertEqual(repo.inlineLinkFor(word), c.inline, c.name)
            XCTAssertEqual(repo.linksFor(word), c.links, c.name)
            XCTAssertEqual(repo.formsLinksFor(word), c.formsLinks, c.name)
            XCTAssertTrue(repo.hasReference, c.name)
            checked += 1
        }
        XCTAssertGreaterThan(checked, 20)
    }

    func testADeckWithoutTopicsHasNoReference() throws {
        let repo = Repo(store: Fixtures.tempStore(), words: Fixtures.words)
        XCTAssertFalse(repo.hasReference)
        let w = try XCTUnwrap(Fixtures.words.first { $0.key == "бити" })
        XCTAssertNil(repo.inlineLinkFor(w))
        XCTAssertEqual(repo.linksFor(w), [])
        XCTAssertEqual(repo.formsLinksFor(w), [])
    }

    // A plural-only noun links the cases, not the masculine nouns.
    func testThePluralOnlyNounsOfTheDeckLinkTheCases() throws {
        let url = Fixtures.assets.appendingPathComponent("grammar.json")
        let topics = try JSONDecoder().decode([GrammarTopic].self, from: Data(contentsOf: url))
        let repo = Repo(store: Fixtures.tempStore(), words: Fixtures.words, topics: topics)
        let plural = Fixtures.words.filter { $0.pos == "noun" && Grammar.gender($0.gram) == "pl" }
        XCTAssertFalse(plural.isEmpty)
        for w in plural {
            XCTAssertFalse(repo.linksFor(w).contains("noun-m"), w.key)
            XCTAssertEqual(repo.formsLinksFor(w), ["cases", "prepositions"], w.key)
        }
    }

    // build_grammar.py holds every reference to the topics its language links to.
    func testEveryReferenceTheAppCarriesHasTheTopicsItsLanguageLinks() throws {
        for d in Decks.all where !d.grammar.isEmpty {
            let topics = try JSONDecoder().decode([GrammarTopic].self, from: Data(contentsOf: Fixtures.assets.appendingPathComponent(d.grammar)))
            let ids = Set(topics.map(\.id))
            for id in Self.fixture.topics[d.target] ?? [] { XCTAssertTrue(ids.contains(id), "\(d.id): \(id)") }
        }
    }

    // A deck with a reference links its own topics, one without links none.
    func testEveryDeckLinksItsCardsToItsOwnReferenceOrToNone() throws {
        let read = { (name: String) in try? Data(contentsOf: Fixtures.assets.appendingPathComponent(name)) }
        XCTAssertFalse(Decks.all.isEmpty)
        for d in Decks.all {
            let store = Fixtures.tempStore()
            store.switchDeck(d.id)
            XCTAssertEqual(store.prefs.deckId, d.id)
            let (words, topics) = DeckFiles.load(d, patch: nil, resource: read)
            XCTAssertFalse(words.isEmpty, d.id)
            let repo = Repo(store: store, words: words, topics: topics)
            XCTAssertEqual(repo.hasReference, !d.grammar.isEmpty, d.id)
            let ids = Set(topics.map(\.id))
            var linked = 0
            for w in words {
                let all = repo.linksFor(w) + repo.formsLinksFor(w) + [repo.inlineLinkFor(w)].compactMap { $0 }
                if !all.isEmpty { linked += 1 }
                for id in all where !ids.contains(id) { XCTFail("\(d.id) \(w.key): \(id) is not in the reference") }
            }
            if d.grammar.isEmpty { XCTAssertEqual(linked, 0, d.id) } else { XCTAssertGreaterThan(linked, 0, d.id) }
        }
    }
}
