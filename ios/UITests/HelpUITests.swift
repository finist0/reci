import XCTest

// Settings → How to use: questions on cards in sections, of this platform only, each section with
// a tour linked to it by «Показать на экране ›», which opens its screen with its tour, and «Показать
// туры заново» at the top. The counterpart of HelpUiTest.kt and web/tests/ui/tutorial.test.mjs.
final class HelpUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    // Every tour done: none comes over the screens on the way to the help.
    private func launch(_ more: [String] = []) {
        app.launchTours(done: allTours, more)
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20) || app.staticTexts["articleTitle"].exists)
    }

    // Rows below the fold are not hittable until scrolled to. A swipe leaves the list still
    // moving: a tap then only stops it, so the row is reached once it stands still.
    private func reach(_ el: XCUIElement) -> XCUIElement {
        for up in [true, false] {
            for _ in 0..<15 {
                if el.exists && el.isHittable {
                    var frame = el.frame
                    for _ in 0..<10 {
                        Thread.sleep(forTimeInterval: 0.3)
                        guard el.exists else { break }
                        if el.frame == frame { break }
                        frame = el.frame
                    }
                    if el.exists && el.isHittable { return el }
                }
                if up { app.swipeUp() } else { app.swipeDown() }
            }
        }
        return el
    }

    private func openHelp() {
        app.buttons["Настройки"].tap()
        XCTAssertTrue(app.buttons["help"].waitForExistence(timeout: 5))
        app.buttons["help"].tap()
        XCTAssertTrue(app.buttons["help:tours"].waitForExistence(timeout: 5))
    }

    // A card of the help is one element, the question and its answer read as one.
    private func help(_ part: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", part)).firstMatch
    }

    private func link(_ tour: String) -> XCUIElement { app.buttons["help.show:" + tour] }

    func testTheHelpIsTheFirstRowOfTheSettingsAndKeepsToThisPlatform() {
        launch()
        openHelp()
        XCTAssertTrue(reach(help("Удерживайте «Знаю» — слово сразу станет выученным")).exists)
        XCTAssertTrue(reach(help("«Виджеты» или «Обои»")).exists)
        XCTAssertTrue(reach(help("Как работают туры?")).exists)
        // Android and the web have their own lines.
        XCTAssertFalse(help("Поверх других окон").exists)
        XCTAssertFalse(help("Shift+F10").exists)
        XCTAssertFalse(help("Как послушать пример в статье справочника?").exists)
    }

    // Each question a card in a section; a section with a tour links to it.
    func testTheHelpIsQuestionsOnCardsInSectionsWithLinksToTheTours() {
        launch()
        openHelp()
        let cards = app.descendants(matching: .any).matching(identifier: "helpCard")
        XCTAssertTrue(cards.firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["КАРТОЧКА"].exists)
        let first = help("Когда слово считается выученным?")
        XCTAssertTrue(first.exists)
        XCTAssertTrue(first.label.contains("Три «Знаю» подряд"))
        XCTAssertGreaterThan(cards.count, 5)
        XCTAssertEqual(link("card").label, "Показать на экране: Карточка")
        for tour in ["card", "categories", "list", "search", "reference", "settings"] {
            XCTAssertTrue(reach(link(tour)).exists, "no link to the tour \(tour)")
        }
        // Nothing starred: nothing for the tour of the favourites to show.
        XCTAssertFalse(link("favourites").exists)
        XCTAssertTrue(reach(app.staticTexts["ЭКРАН БЛОКИРОВКИ"]).exists)
    }

    func testAStarBringsTheLinkToTheTourOfTheFavourites() {
        launch(["-uitest-favs", "1"])
        openHelp()
        XCTAssertTrue(reach(link("favourites")).exists)
    }

    // «Показать на экране ›» opens the screen of the section with its tour, done or not.
    func testEachLinkOpensItsScreenWithItsTour() {
        // What shows that the screen of each tour is open.
        let screens: [(String, () -> XCUIElement)] = [
            ("card", { self.app.descendants(matching: .any)["favStar"] }),
            ("categories", { self.app.buttons["learn"] }),
            ("list", { self.app.buttons.matching(identifier: "rowTick").firstMatch }),
            ("favourites", { self.app.buttons["learnFav"] }),
            ("search", { self.app.textFields["searchField"] }),
            ("reference", { self.app.staticTexts["Справочник"] }),
            ("settings", { self.app.buttons["help"] }),
        ]
        // One launch: a link puts its screen over the help, so «Назад» brings the help back where
        // it was scrolled to. Only the card's link clears the stack, and it comes first.
        launch(["-uitest-favs", "3"])
        for (tour, screen) in screens {
            if !app.buttons["help:tours"].exists {
                if app.buttons["back"].exists {
                    app.buttons["back"].tap()
                    XCTAssertTrue(app.buttons["help:tours"].waitForExistence(timeout: 5), "\(tour): «Назад» did not bring the help back")
                } else {
                    openHelp()
                }
            }
            reach(link(tour)).tap()
            // A tap after the swipes to the link was once lost on an iPhone 17 Pro Max (iOS 26),
            // the help still there with the link in view: once more then.
            let left = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: app.buttons["help:tours"])
            if XCTWaiter().wait(for: [left], timeout: 5) != .completed && link(tour).isHittable { link(tour).tap() }
            app.awaitTourStep("\(tour) from the help")
            XCTAssertTrue(screen().exists, "the link to \(tour) did not open its screen")
            XCTAssertFalse(app.buttons["help:tours"].exists, "still on the help")
            if tour == "card" {
                XCTAssertTrue(app.element("tour.count").label.hasPrefix("1 / "))
                XCTAssertEqual(app.staticTexts["stage"].label, "Новое слово")
            }
            app.skipTour()
            XCTAssertTrue(screen().exists, "\(tour): the screen went with the tour")
        }
    }

    // «Показать туры заново» goes to the card, where the card tour starts.
    func testShowTheToursAgainStartsTheCardTour() {
        launch()
        openHelp()
        app.buttons["help:tours"].tap()
        app.awaitTourStep("of the card from the help")
        XCTAssertTrue(app.element("tour.count").label.hasPrefix("1 / "))
        XCTAssertFalse(app.buttons["back"].exists, "not on the card")
    }
}
