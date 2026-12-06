import XCTest

private func label(beginning text: String) -> NSPredicate { NSPredicate(format: "label BEGINSWITH %@", text) }

extension XCUIApplication {
    // Settings rows below the fold are not hittable until scrolled to.
    fileprivate func reach(_ el: XCUIElement) -> XCUIElement {
        for _ in 0..<12 {
            if el.exists && el.isHittable { break }
            swipeUp()
        }
        return el
    }

    // The simulator now and then loses a tap in the settings: a segment it left unpicked is tapped again.
    fileprivate func pick(_ el: XCUIElement) {
        reach(el).tap()
        let picked = XCTNSPredicateExpectation(predicate: NSPredicate(format: "isSelected == true"), object: el)
        if XCTWaiter().wait(for: [picked], timeout: 3) != .completed { el.tap() }
    }

    fileprivate func back() { buttons["back"].firstMatch.tap() }
}

// The reference of a deck on screen, as GrammarUiTest.kt and web/tests/ui/reference.test.mjs.
final class ReferenceUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    // A link opened at the start covers the card.
    private func launch(_ args: [String] = fresh, card: Bool = true) {
        app.launchArguments = args
        app.launch()
        guard card else { return }
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20) || app.staticTexts["articleTitle"].exists)
    }

    private func openReference() {
        XCTAssertTrue(app.buttons["grammar"].waitForExistence(timeout: 10))
        app.buttons["grammar"].tap()
        XCTAssertTrue(app.buttons["tab:1"].waitForExistence(timeout: 5))
    }

    // Opens the card of a word through the search.
    private func card(_ word: String) {
        let field = app.textFields["searchField"]
        // A tap at once after the start is now and then lost: tap again if no search opens.
        XCTAssertTrue(app.buttons["search"].tap(opening: field))
        field.tap()
        field.typeText(word)
        let row = app.buttons.matching(label(beginning: word)).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 3))
        row.tap()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5))
    }

    // The decks of decks.json with a reference of their own, by id.
    private func decksWithAReference() throws -> [String: Bool] {
        let url = try XCTUnwrap(Bundle(for: ReferenceUITests.self).url(forResource: "decks", withExtension: "json"))
        let list = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [[String: Any]])
        return Dictionary(uniqueKeysWithValues: list.map { ($0["id"] as? String ?? "", !($0["grammar"] as? String ?? "").isEmpty) })
    }

    // Offline a first start shows the tab for exactly the decks that carry a reference.
    func testEachDeckShowsItsTopicsTabWhenItCarriesAReference() throws {
        let has = try decksWithAReference()
        for (lang, deck) in [("ru", "sr-ru"), ("en", "sr-en"), ("sr", "ru-sr")] {
            let carries = try XCTUnwrap(has[deck], deck)
            launch(["-uitest-reset", "-AppleLanguages", "(\(lang))"])
            openReference()
            XCTAssertEqual(app.buttons["tab:0"].exists, carries, deck)
            XCTAssertEqual(app.buttons[carries ? "tab:0" : "tab:1"].isSelected, true, "\(deck) opens on its first tab")
            app.terminate()
        }
    }

    // A tile's title heads its topic, and the next-topic button names the topic it opens.
    func testATopicOpensUnderItsTitleAndLeadsToTheNextOne() {
        launch()
        openReference()
        XCTAssertTrue(app.buttons["tab:0"].isSelected)
        let first = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'topic:'")).firstMatch
        XCTAssertTrue(first.waitForExistence(timeout: 5))
        let title = first.label
        XCTAssertFalse(title.contains("{") || title.contains("**"), title)
        first.tap()
        XCTAssertTrue(app.staticTexts[title].waitForExistence(timeout: 5), "the header of \(title)")
        // The button ends a topic several screens long. There the slow drags of shown(_:), along
        // the right edge where the scroll indicator is, run the text up and down by turns:
        // swipes through the middle bring the end in.
        let button = app.reach(app.buttons.matching(label(beginning: "Дальше: ")).firstMatch)
        XCTAssertTrue(button.isHittable, "\(button) is not on the screen")
        let next = String(button.label.dropFirst("Дальше: ".count).dropLast(" ›".count))
        XCTAssertFalse(next.isEmpty || next.contains("{"), button.label)
        button.tap()
        XCTAssertTrue(app.staticTexts[next].waitForExistence(timeout: 5), "the header of \(next)")
    }

    // A link kept from before, of a topic the reference of the deck lacks.
    func testALinkToATopicTheDeckLacksOpensTheIndex() {
        launch(fresh + ["-uitest-open", "no-such-topic"], card: false)
        XCTAssertTrue(app.buttons["tab:0"].waitForExistence(timeout: 10), "the index, not an empty screen")
        XCTAssertTrue(app.staticTexts["Справочник"].exists)
        app.back()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5) || app.staticTexts["articleTitle"].exists)
    }

    func testALinkToATopicOfTheDeckOpensIt() {
        launch(fresh + ["-uitest-open", "stress"], card: false)
        XCTAssertTrue(app.buttons["back"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["tab:0"].exists)
        XCTAssertFalse(app.staticTexts["Справочник"].exists)
    }

    // The topic on the stress marks shows them whatever the setting: they are what it explains.
    func testTheTopicOnStressKeepsItsMarksWithTheMarksOff() {
        launch()
        app.buttons["settings"].tap()
        XCTAssertTrue(app.staticTexts["Настройки"].waitForExistence(timeout: 5))
        app.reach(app.buttons["кућа"].firstMatch).tap()
        app.back()
        app.terminate()
        launch(["-uitest", "-AppleLanguages", "(ru)", "-uitest-open", "stress"], card: false)
        XCTAssertTrue(app.buttons["back"].waitForExistence(timeout: 10))
        let marked = app.staticTexts.allElementsBoundByIndex.contains { $0.label.range(of: "[\\u0300-\\u036F]", options: .regularExpression) != nil }
        XCTAssertTrue(marked, "no stress mark left in the topic on them")
    }

    func testADeckWithoutAReferenceHasNoTopicsTabAndNoLinks() {
        launch(fresh + ["-uitest-noref"])
        openReference()
        XCTAssertFalse(app.buttons["tab:0"].exists)
        XCTAssertTrue(app.buttons["tab:1"].isSelected)
        app.back()
        // A noun without a table of forms links its topics from its card.
        card("сафари")
        XCTAssertFalse(app.buttons.matching(label(beginning: "§ ")).firstMatch.exists)
    }
}

// ru-sr gets a reference of two topics by a patch; the phone is in Serbian.
final class PatchedReferenceUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-uitest-reset", "-AppleLanguages", "(sr)", "-uitest-patch"]
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20) || app.staticTexts["articleTitle"].exists)
    }

    // The patch comes with the first check of the deck, soon after the start.
    private func openReference() {
        XCTAssertTrue(app.buttons["grammar"].waitForExistence(timeout: 10))
        app.buttons["grammar"].tap()
        XCTAssertTrue(app.buttons["tab:0"].waitForExistence(timeout: 30), "the patch brought no reference")
    }

    private func settings(_ change: () -> Void) {
        app.buttons["settings"].tap()
        XCTAssertTrue(app.buttons["back"].waitForExistence(timeout: 5))
        change()
        app.back()
        XCTAssertTrue(app.buttons["grammar"].waitForExistence(timeout: 10))
    }

    private var tile: XCUIElement { app.buttons.matching(label(beginning: "Глаголски вид")).firstMatch }

    // The example: Russian first, the language learned, and its Serbian translation under it.
    private func example(_ translation: String) -> String {
        let ex = app.descendants(matching: .any).matching(identifier: "example").matching(NSPredicate(format: "label CONTAINS %@", translation)).firstMatch
        XCTAssertTrue(ex.waitForExistence(timeout: 5), translation)
        return ex.label
    }

    func testAPatchBringsAReferenceToADeckWithout() {
        openReference()
        XCTAssertTrue(app.buttons["tab:0"].isSelected)
        XCTAssertTrue(app.staticTexts["ГЛАГОЛИ"].exists)
        XCTAssertTrue(app.staticTexts["ИМЕНИЦЕ"].exists)
        XCTAssertTrue(tile.label.hasPrefix("Глаголски вид: чита́ть — прочита́ть"), tile.label)
        tile.tap()
        XCTAssertTrue(app.staticTexts["Глаголски вид: чита́ть — прочита́ть"].waitForExistence(timeout: 5))
        let ex = example("Ја читам књигу")
        XCTAssertTrue(ex.hasPrefix("Я чита́ю кни́гу"), ex)
        app.shown(app.buttons["Даље: Падежи ›"]).tap()
        XCTAssertTrue(app.staticTexts["Падежи"].waitForExistence(timeout: 5))
    }

    // In Latin letters the Serbian text changes script, the Russian it quotes does not.
    func testTheSerbianTextTurnsLatinAndTheRussianStays() {
        settings { app.pick(app.buttons["Latinica"].firstMatch) }
        app.buttons["grammar"].tap()
        XCTAssertTrue(app.buttons["tab:0"].waitForExistence(timeout: 30))
        XCTAssertTrue(app.staticTexts["GLAGOLI"].exists)
        let latin = app.buttons.matching(label(beginning: "Glagolski vid: чита́ть — прочита́ть")).firstMatch
        XCTAssertTrue(latin.exists)
        latin.tap()
        XCTAssertTrue(app.staticTexts["Glagolski vid: чита́ть — прочита́ть"].waitForExistence(timeout: 5))
        let ex = example("Ja čitam knjigu")
        XCTAssertTrue(ex.hasPrefix("Я чита́ю кни́гу"), ex)
        XCTAssertTrue(app.buttons["Dalje: Padeži ›"].exists)
    }

    // Without stress marks the Russian of the titles and the examples loses them too.
    func testTheTitlesAndExamplesFollowTheStressSetting() {
        settings { app.pick(app.buttons["дорога"].firstMatch) }
        openReference()
        XCTAssertTrue(tile.label.hasPrefix("Глаголски вид: читать — прочитать"), tile.label)
        tile.tap()
        XCTAssertTrue(example("Ја читам књигу").hasPrefix("Я читаю книгу"))
    }

    // A Russian verb links the aspect topic of the patched reference from its grammar line.
    func testAVerbLinksTheTopicOnAspectOfThePatchedReference() {
        openReference()
        app.back()
        app.buttons["search"].tap()
        let field = app.textFields["searchField"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.tap()
        field.typeText("читать")
        let row = app.buttons.matching(label(beginning: "читать")).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 3))
        row.tap()
        let link = app.buttons.matching(label(beginning: "§ Глаголски вид")).firstMatch
        XCTAssertTrue(link.waitForExistence(timeout: 5))
        app.shown(link).tap()
        XCTAssertTrue(app.staticTexts["Глаголски вид: чита́ть — прочита́ть"].waitForExistence(timeout: 5))
    }

    // A switch to ru-sr the same day looks for its patch and brings its reference in.
    func testASwitchOfDecksLooksForThePatchOfTheNewDeck() {
        app.terminate()
        app.launchArguments = ["-uitest-reset", "-AppleLanguages", "(ru)", "-uitest-patch"]
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20) || app.staticTexts["articleTitle"].exists)
        app.buttons["grammar"].tap()
        XCTAssertTrue(app.buttons["tab:0"].waitForExistence(timeout: 5), "sr-ru has a reference of its own")
        XCTAssertFalse(tile.waitForExistence(timeout: 3), "the patch of ru-sr is not for sr-ru")
        app.back()

        app.buttons["settings"].tap()
        XCTAssertTrue(app.staticTexts["Настройки"].waitForExistence(timeout: 5))
        app.reach(app.buttons["Учу"].firstMatch).tap()
        let rows = ["Учу", "Перевод на", "Язык интерфейса"]
        let russian = app.buttons.matching(NSPredicate(format: "label == %@ AND NOT (identifier IN %@)", "Русский", rows)).firstMatch
        XCTAssertTrue(russian.waitForExistence(timeout: 5))
        russian.tap()
        wait(for: [expectation(for: NSPredicate(format: "label ENDSWITH %@", "Русский"), evaluatedWith: app.buttons["Учу"].firstMatch)], timeout: 30)
        app.back()
        openReference()
        XCTAssertTrue(tile.waitForExistence(timeout: 5), "the reference the patch of ru-sr brings")
    }
}
