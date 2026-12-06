import Foundation
import XCTest
@testable import ReciCore

// When the invitation to the tour and the hints come, by the scenarios of tests/tutorial.json,
// which web/tests/tutorial.test.mjs and TutorialTest.kt run too; and the shared texts.
final class TutorialTests: XCTestCase {
    private let fixture = Fixtures.json("tests/tutorial.json") as! [String: Any]

    private var content: Tutorial.Content {
        Tutorial.parse(try! JSONSerialization.data(withJSONObject: ["limits": fixture["limits"]!, "hints": fixture["hints"]!]))
    }

    private func int(_ o: [String: Any], _ k: String) -> Int { (o[k] as? NSNumber)?.intValue ?? 0 }

    private func run(_ sc: [String: Any]) {
        let c = content
        let name = sc["name"] as! String
        var s: Tutorial.State?
        if let b = sc["begin"] as? [String: Any] {
            s = Tutorial.settle(Tutorial.begin(day: int(b, "day")), seen: int(b, "seen"), c)
        }
        for (i, step) in (sc["steps"] as! [[String: Any]]).enumerated() {
            let at = "\(name), step \(i + 1)"
            if let inv = step["invite"] as? [String: Any] {
                let got = Tutorial.invite(s, day: int(inv, "day"), seen: int(inv, "seen"),
                                          news: inv["news"] as? Bool ?? false, busy: inv["busy"] as? Bool ?? false, c)
                XCTAssertEqual(got, step["expect"] as? Bool, at)
            } else if let id = step["hint"] as? String {
                let (show, after) = Tutorial.hint(s, id, day: int(step, "day"), card: int(step, "card"),
                                                  news: step["news"] as? Bool ?? false, busy: step["busy"] as? Bool ?? false, c)
                XCTAssertEqual(show, step["expect"] as? Bool, at)
                s = after
            } else {
                switch step["do"] as? String {
                case "invited": s = Tutorial.invited(s, day: int(step, "day"), c)
                case "later": s = Tutorial.later(s, day: int(step, "day"), c)
                case "tour": s = Tutorial.toured(s)
                case "settle": s = Tutorial.settle(s, seen: int(step, "seen"), c)
                case "import": s = Tutorial.imported(s, seen: int(step, "seen"), c)
                case "close": s = Tutorial.closed(s, step["id"] as! String)
                case "reset": s = Tutorial.resetHints(s)
                default: XCTFail("\(at): unknown step")
                }
            }
        }
    }

    func testScenarios() {
        for sc in fixture["scenarios"] as! [[String: Any]] { run(sc) }
    }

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

    // The help of the iPhone app: no link to a tour (it has none yet), the tap on a word of an
    // example, its own lines only.
    func testTheHelpOfTheIPhoneKeepsToIt() throws {
        let c = Tutorial.parse(try Data(contentsOf: Fixtures.assets.appendingPathComponent("tutorial.json")))
        let page = Tutorial.page(c.help, Tutorial.Context(platform: "ios", target: "sr", has: ["marks", "review", "reference", "forms", "lock", "favs"]))
        XCTAssertGreaterThan(page.count, 5)
        XCTAssertEqual(page.compactMap(\.show), [])
        let text = page.flatMap { s in s.cards.flatMap { [$0.title] + $0.lines } }.joined(separator: "\n")
        XCTAssertTrue(text.contains("«Скопировать»"))
        XCTAssertTrue(text.contains("«Виджеты»"))
        XCTAssertFalse(text.contains("Shift+F10"))
        XCTAssertFalse(text.contains("Поверх других окон"))
        XCTAssertFalse(text.contains("Показать туры заново"))
        XCTAssertTrue(text.contains("Нажмите на любое слово примера"))
        XCTAssertTrue(text.contains("Сам пример произносит динамик перед ним."))
        XCTAssertFalse(text.contains("Нажмите на пример — он прозвучит."))
    }

    func testSteps() {
        let c = Tutorial.parse(try! JSONSerialization.data(withJSONObject: ["tour": fixture["tour"]!]))
        for s in fixture["steps"] as! [[String: Any]] {
            let got = Tutorial.steps(c, Tutorial.Context(target: "sr", has: Set(s["has"] as! [String]))).map(\.id)
            XCTAssertEqual(got, s["expect"] as! [String], s["name"] as! String)
        }
    }

    func testTheStateSurvivesTheStorageFormat() throws {
        let c = content
        let s = Tutorial.hint(Tutorial.settle(Tutorial.begin(day: 3), seen: 0, c), "links", day: 3, card: 7, c).1!
        XCTAssertEqual(try JSONDecoder().decode(Tutorial.State.self, from: JSONEncoder().encode(s)), s)
        // An unsettled state keeps its "not decided yet".
        let fresh = Tutorial.begin(day: 1)
        XCTAssertNil(try JSONDecoder().decode(Tutorial.State.self, from: JSONEncoder().encode(fresh)).exp)
    }

    func testTheLocalDayChangesAtLocalMidnight() {
        let zone = TimeZone(identifier: "Europe/Belgrade")!
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        let late = cal.date(from: DateComponents(year: 2026, month: 12, day: 4, hour: 23, minute: 59))!
        let early = cal.date(from: DateComponents(year: 2026, month: 12, day: 4, hour: 0, minute: 1))!
        XCTAssertEqual(Tutorial.today(late.addingTimeInterval(120), zone), Tutorial.today(late, zone) + 1)
        XCTAssertEqual(Tutorial.today(early, zone), Tutorial.today(late, zone))
    }

    // The shared texts: every hint the apps ask for, short enough for a strip over the buttons.
    func testTheSharedFileHasTheHintsTheAppsShow() throws {
        let c = Tutorial.parse(try Data(contentsOf: Fixtures.assets.appendingPathComponent("tutorial.json")))
        XCTAssertEqual(c.hints.compactMap(\.id).sorted(), ["article", "check", "links", "search"])
        for h in c.hints { XCTAssertLessThanOrEqual(h.text.count, 90, h.id ?? "") }
        XCTAssertEqual(c.hints.first { $0.id == "search" }?.since, "2.8")
        XCTAssertEqual(c.tour.map(\.id), ["hold", "back", "links", "star", "learn", "search"])
        XCTAssertFalse(c.invite?.text.isEmpty ?? true)
        XCTAssertEqual(Set(c.demo.keys), ["sr", "ru"])
    }
}
