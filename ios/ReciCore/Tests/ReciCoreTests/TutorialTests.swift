import Foundation
import XCTest
@testable import ReciCore

// The help: which questions, lines and links to the tours a page shows, by tests/tutorial.json,
// which web/tests/tutorial.test.mjs and HelpTest.kt run too; and the help of this app.
final class TutorialTests: XCTestCase {
    private let fixture = Fixtures.json("tests/tutorial.json") as! [String: Any]

    func testFilters() {
        for f in fixture["filters"] as! [[String: Any]] {
            let item = Tutorial.Item(f["item"] as! [String: Any])
            let ctx = f["ctx"] as! [String: Any]
            let got = Tutorial.visible(item, Tutorial.Context(
                platform: ctx["platform"] as! String, target: ctx["target"] as! String,
                has: Set(ctx["has"] as? [String] ?? []), reader: ctx["reader"] as? Bool ?? false))
            XCTAssertEqual(got, f["expect"] as? String, f["name"] as! String)
        }
    }

    // Which sections, questions, lines and links to the tours a page of the help shows.
    func testHelpPages() {
        let help = fixture["help"] as! [String: Any]
        let content = Tutorial.parse(try! JSONSerialization.data(withJSONObject: ["help": help["content"]!]))
        let pages = help["pages"] as! [[String: Any]]
        XCTAssertGreaterThanOrEqual(pages.count, 4)
        for c in pages {
            let ctx = c["ctx"] as! [String: Any]
            let got = Tutorial.page(content.help, Tutorial.Context(
                platform: ctx["platform"] as! String, target: ctx["target"] as! String,
                has: Set(ctx["has"] as? [String] ?? []), reader: ctx["reader"] as? Bool ?? false))
            let expect = (c["expect"] as! [[String: Any]]).map { s in
                Tutorial.Shown(title: s["title"] as! String, show: s["show"] as? String,
                               cards: (s["cards"] as! [[String: Any]]).map { Tutorial.ShownCard(title: $0["title"] as! String, lines: $0["lines"] as! [String]) })
            }
            XCTAssertEqual(got, expect, c["name"] as! String)
        }
    }

    // The reference tells what the deck has in it: the rules and the phrases only where they are.
    func testTheHelpNamesWhatTheReferenceOfTheDeckHas() throws {
        let c = Tutorial.parse(try Data(contentsOf: Fixtures.assets.appendingPathComponent("tutorial.json")))
        func lines(_ target: String, _ has: Set<String>) -> [String]? {
            Tutorial.page(c.help, Tutorial.Context(platform: "ios", target: target, has: has))
                .flatMap(\.cards).first { $0.title == "Что есть в справочнике?" }?.lines
        }
        let rules = "Правила грамматики.", articles = "Разборы похожих слов и заметки."
        XCTAssertEqual(lines("sr", ["reference", "phrases"]), [rules, articles, "Выражения."])
        XCTAssertEqual(lines("ru", ["reference", "phrases"]), [rules, articles, "Выражения."])
        XCTAssertEqual(lines("ru", ["reference"]), [rules, articles])
        XCTAssertEqual(lines("ru", []), [articles])
    }

    // The help of the iPhone app: a link to the tour of each screen that has one, «Показать туры
    // заново», the tap on a word of an example; its own lines only.
    func testTheHelpOfTheIPhoneKeepsToIt() throws {
        let c = Tutorial.parse(try Data(contentsOf: Fixtures.assets.appendingPathComponent("tutorial.json")))
        let has: Set<String> = ["marks", "review", "reference", "forms", "lock", "favs"]
        let page = Tutorial.page(c.help, Tutorial.Context(platform: "ios", target: "sr", has: has))
        XCTAssertGreaterThan(page.count, 5)
        XCTAssertEqual(page.compactMap(\.show), ["card", "categories", "list", "favourites", "search", "reference", "settings"])
        // No starred card: no link to the favourites, which would open an empty list.
        let none = Tutorial.page(c.help, Tutorial.Context(platform: "ios", target: "sr", has: has.subtracting(["favs"])))
        XCTAssertFalse(none.compactMap(\.show).contains("favourites"))
        let text = page.flatMap { s in s.cards.flatMap { [$0.title] + $0.lines } }.joined(separator: "\n")
        XCTAssertTrue(text.contains("«Скопировать»"))
        XCTAssertTrue(text.contains("«Виджеты»"))
        XCTAssertTrue(text.contains("Показать туры заново"))
        XCTAssertTrue(text.contains("Нажмите на любое слово примера"))
        XCTAssertTrue(text.contains("После выбора языков приложение само предложит это при следующем запуске."))
        XCTAssertFalse(text.contains("Shift+F10"))
        XCTAssertFalse(text.contains("Поверх других окон"))
    }
}
