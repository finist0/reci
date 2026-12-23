import Foundation
import XCTest
@testable import ReciCore

// Translations from Wiktionary over saved answers, the cases web wiktionary.test.mjs runs.
final class WiktionaryTests: XCTestCase {
    private let fx = Fixtures.json("tests/school-lists-wiktionary.json") as! [String: Any]
    private func cases(_ kind: String) -> [[String: Any]] { fx[kind] as! [[String: Any]] }
    private func response(_ c: [String: Any]) -> [String: Any] { c["response"] as! [String: Any] }
    private func expected(_ c: [String: Any]) -> Wiktionary.Found? {
        (c["expect"] as? [String: Any]).map {
            Wiktionary.Found(senses: $0["senses"] as! [String], example: $0["example"] as! String, exampleTr: $0["exampleTr"] as! String)
        }
    }
    private func saved(_ kind: String, _ title: String) -> [String: Any] { cases(kind).first { $0["title"] as! String == title }! }
    private func body(_ json: [String: Any]) -> Data { try! JSONSerialization.data(withJSONObject: json) }

    func testTheEnglishEditionGivesTheSensesOfTheLanguageLearnedNeverAFormOfAnotherWord() {
        for c in cases("rest") {
            XCTAssertEqual(Wiktionary.parseRest(response(c), c["learned"] as! String), expected(c), "\(c["title"]!) \(c["learned"]!)")
        }
    }

    func testTheRussianEditionGivesTheNumberedSensesOfTheSectionOfTheLanguage() {
        for c in cases("wikitext") {
            XCTAssertEqual(Wiktionary.parseWikitext(response(c), c["learned"] as! String), expected(c), "\(c["title"]!) \(c["learned"]!)")
        }
    }

    func testASerbianWordInCyrillicIsAskedInLatinLettersToo() {
        for c in fx["titles"] as! [[Any]] {
            XCTAssertEqual(Wiktionary.titles(c[0] as! String, c[1] as! String), c[2] as! [String])
        }
    }

    func testOnlyTheEnglishAndRussianEditionsAreAskedForAnotherLanguageThanTheirOwn() {
        for c in fx["sources"] as! [[Any]] {
            XCTAssertEqual(Wiktionary.source(c[0] as! String, c[1] as! String)?.host, c[2] as? String, "\(c[0])-\(c[1])")
        }
    }

    func testAWordMissingInOneScriptIsAskedInTheOther() async throws {
        let src = Wiktionary.source("sr", "ru")!, kuca = saved("wikitext", "kuća"), missing = saved("wikitext", "кућа")
        var asked = [String]()
        let hit = try await Wiktionary.lookUp("кућа", "sr", src) { url in
            asked.append(url.absoluteString)
            return (200, self.body(self.response(asked.count == 1 ? missing : kuca)))
        }
        let base = "https://ru.wiktionary.org/w/api.php?action=parse&format=json&formatversion=2&redirects=1&prop=wikitext%7Crevid&page="
        XCTAssertEqual(asked, [base + "%D0%BA%D1%83%D1%9B%D0%B0", base + "ku%C4%87a"])
        XCTAssertEqual(hit?.found, expected(kuca))
        XCTAssertEqual(hit?.url, "https://ru.wiktionary.org/wiki/ku%C4%87a")
    }

    func testTheEnglishEditionAnswersAMissingPageWith404() async throws {
        let src = Wiktionary.source("sr", "en")!, kuca = saved("rest", "kuća")
        var asked = [String]()
        let none = try await Wiktionary.lookUp("кућа", "sr", src) { url in
            asked.append(url.absoluteString)
            return (404, Data())
        }
        XCTAssertNil(none)
        XCTAssertEqual(asked, ["https://en.wiktionary.org/api/rest_v1/page/definition/%D0%BA%D1%83%D1%9B%D0%B0",
                               "https://en.wiktionary.org/api/rest_v1/page/definition/ku%C4%87a"])
        let hit = try await Wiktionary.lookUp("kuća", "sr", src) { _ in (200, self.body(self.response(kuca))) }
        XCTAssertEqual(hit?.found, expected(kuca))
        XCTAssertEqual(hit?.url, "https://en.wiktionary.org/wiki/ku%C4%87a")
    }

    private struct Offline: Error {}
    private func failure(_ get: (URL) async throws -> (status: Int, body: Data)) async -> Error? {
        do { _ = try await Wiktionary.lookUp("kuća", "sr", Wiktionary.source("sr", "en")!, get: get); return nil }
        catch { return error }
    }

    func testAnAnswerThatCannotBeReadAndNoneAtAllAreFailures() async {
        let malformed = await failure { _ in (200, Data("<html>".utf8)) }
        XCTAssertEqual(malformed as? Wiktionary.Failure, .network)
        let offline = await failure { _ in throw Offline() }
        XCTAssertEqual(offline as? Wiktionary.Failure, .network)
    }

    // Each answer: none lets the next title be asked, a failure stops the lookup.
    func testATitleTheSiteLacksOrCannotHaveIsNoFailureABusySiteAndABrokenOneAre() async throws {
        for f in fx["failures"] as! [[Any]] {
            let src = Wiktionary.source(f[0] as! String, f[1] as! String)!, body = self.body(f[3] as! [String: Any]), status = f[2] as! Int
            let outcome = f[4] as! String, name = "\(src.host) \(status) \(outcome)"
            var asked = 0
            do {
                let hit = try await Wiktionary.lookUp("кућа", f[0] as! String, src) { _ in
                    asked += 1
                    return (status, body)
                }
                XCTAssertNil(hit, name)
                XCTAssertEqual(outcome, "none", name)
            } catch {
                XCTAssertEqual(error as? Wiktionary.Failure, outcome == "busy" ? Wiktionary.Failure.busy : Wiktionary.Failure.network, name)
                XCTAssertNotEqual(outcome, "none", name)
            }
            XCTAssertEqual(asked, outcome == "none" ? 2 : 1, name)
        }
    }

    private func cancelCurrentTask() { withUnsafeCurrentTask { $0?.cancel() } }

    func testACancelledLookupStopsWithTheCancellationNotAsANetworkFailure() async {
        let error = await Task { await self.failure { _ in
            self.cancelCurrentTask()
            throw Offline()
        } }.value
        XCTAssertTrue(error is CancellationError, "\(String(describing: error))")
    }

    func testAFoundRowKeepsTheAddressOfItsArticle() {
        let row = SchoolList.rowsOf(SchoolList.splitWords("kuća", "sr"), [:], "sr")[0]
        let hit = Wiktionary.Found(senses: ["дом"], example: "[kuća]", exampleTr: "дом")
        XCTAssertEqual(SchoolList.found(row, hit, url: "https://ru.wiktionary.org/wiki/ku%C4%87a"),
                       SchoolList.Row(word: "kuća", meanings: ["дом"], example: "[kuća]", exampleTr: "дом",
                                      note: "Wiktionary (CC BY-SA 4.0): https://ru.wiktionary.org/wiki/ku%C4%87a", origin: .wiki))
    }
}
