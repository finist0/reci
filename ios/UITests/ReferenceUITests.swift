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

    // A segment of the settings, picked.
    fileprivate func pick(_ el: XCUIElement) {
        reach(el).tap(.selected(el))
    }

    // Back to the card, which has no way back.
    fileprivate func back() { buttons["back"].firstMatch.tap(.hides(buttons["back"].firstMatch)) }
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
        XCTAssertTrue(app.firstScreen())
    }

    private func openReference() {
        XCTAssertTrue(app.buttons["grammar"].appears(within: uiWait))
        app.buttons["grammar"].tap(.shows(app.buttons["tab:1"]))
        XCTAssertTrue(app.buttons["tab:1"].appears(within: uiWait))
    }

    // Opens the card of a word through the search.
    private func card(_ word: String) {
        let field = app.textFields["searchField"]
        app.buttons["search"].tap(.shows(field))
        field.takeFocus()
        field.typeText(word)
        let row = app.buttons.matching(label(beginning: word)).firstMatch
        XCTAssertTrue(row.appears(within: uiWait))
        row.tap(.shows(app.staticTexts["headword"]))
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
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
        XCTAssertTrue(first.appears(within: uiWait))
        let title = first.label
        XCTAssertFalse(title.contains("{") || title.contains("**"), title)
        first.tap(.shows(app.staticTexts[title]))
        XCTAssertTrue(app.staticTexts[title].appears(within: uiWait), "the header of \(title)")
        // The button ends a topic several screens long: swipes through the middle bring it in.
        let button = app.reach(app.buttons.matching(label(beginning: "Дальше: ")).firstMatch)
        XCTAssertTrue(button.isHittable, "\(button) is not on the screen")
        let next = String(button.label.dropFirst("Дальше: ".count).dropLast(" ›".count))
        XCTAssertFalse(next.isEmpty || next.contains("{"), button.label)
        button.tap(.shows(app.staticTexts[next]))
        XCTAssertTrue(app.staticTexts[next].appears(within: uiWait), "the header of \(next)")
    }

    // A link kept from before, of a topic the reference of the deck lacks.
    func testALinkToATopicTheDeckLacksOpensTheIndex() {
        launch(fresh + ["-uitest-open", "no-such-topic"], card: false)
        XCTAssertTrue(app.buttons["tab:0"].appears(within: uiWait), "the index, not an empty screen")
        XCTAssertTrue(app.staticTexts["Справочник"].exists)
        app.back()
        XCTAssertTrue(app.firstScreen())
    }

    func testALinkToATopicOfTheDeckOpensIt() {
        launch(fresh + ["-uitest-open", "stress"], card: false)
        XCTAssertTrue(app.buttons["back"].appears(within: uiWait))
        XCTAssertFalse(app.buttons["tab:0"].exists)
        XCTAssertFalse(app.staticTexts["Справочник"].exists)
    }

    // The topic on the stress marks shows them whatever the setting: they are what it explains.
    func testTheTopicOnStressKeepsItsMarksWithTheMarksOff() {
        launch()
        app.openSettingsRoot()
        XCTAssertTrue(app.staticTexts["Настройки"].appears(within: uiWait))
        app.pick(app.buttons["кућа"].firstMatch)
        app.back()
        app.terminate()
        launch(["-uitest", "-AppleLanguages", "(ru)", "-uitest-open", "stress"], card: false)
        XCTAssertTrue(app.buttons["back"].appears(within: uiWait))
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

// ru-sr gets a reference of two topics by a patch, in place of its own; the phone is in Serbian.
final class PatchedReferenceUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-uitest-reset", "-AppleLanguages", "(sr)", "-uitest-patch"]
        XCTAssertTrue(app.startFresh())
    }

    // The patch comes with the first check of the deck, soon after the start.
    private func openReference() {
        XCTAssertTrue(app.buttons["grammar"].appears(within: uiWait))
        app.buttons["grammar"].tap(.shows(app.buttons["tab:1"]))
        XCTAssertTrue(app.buttons["tab:0"].appears(within: uiWait), "no reference")
        // ru-sr carries a reference of its own, shown until the patch replaces it.
        XCTAssertTrue(tile.appears(within: uiWait), "the patch brought no reference")
    }

    // A setting is changed once the patch is in. The patch replaces the cards of the model, which
    // redraws the settings on screen: on the iPad the patch was written while the finger was on
    // "Latinica", the segments were drawn anew right after, and nothing was selected (run
    // 48414871041).
    private func settings(_ change: () -> Void) {
        openReference()
        app.back()
        XCTAssertTrue(app.buttons["settings"].appears(within: uiWait))
        app.openSettingsRoot(showing: app.buttons["back"])
        XCTAssertTrue(app.buttons["back"].appears(within: uiWait))
        change()
        app.back()
        XCTAssertTrue(app.buttons["grammar"].appears(within: uiWait))
    }

    // The colon is the patched topic's: the built-in one is titled "Глаголски вид" alone.
    private var tile: XCUIElement { app.buttons.matching(label(beginning: "Глаголски вид:")).firstMatch }

    // The example: Russian first, the language learned, and its Serbian translation under it.
    private func example(_ translation: String) -> String {
        let ex = app.descendants(matching: .any).matching(identifier: "example").matching(NSPredicate(format: "label CONTAINS %@", translation)).firstMatch
        XCTAssertTrue(ex.appears(within: uiWait), translation)
        return ex.label
    }

    func testAPatchReplacesTheReferenceOfTheDeck() {
        openReference()
        XCTAssertTrue(app.buttons["tab:0"].isSelected)
        XCTAssertTrue(app.staticTexts["ГЛАГОЛИ"].exists)
        XCTAssertTrue(app.staticTexts["ИМЕНИЦЕ"].exists)
        XCTAssertTrue(tile.label.hasPrefix("Глаголски вид: чита́ть — прочита́ть"), tile.label)
        tile.tap(.shows(app.staticTexts["Глаголски вид: чита́ть — прочита́ть"]))
        XCTAssertTrue(app.staticTexts["Глаголски вид: чита́ть — прочита́ть"].appears(within: uiWait))
        let ex = example("Ја читам књигу")
        XCTAssertTrue(ex.hasPrefix("Я чита́ю кни́гу"), ex)
        app.shown(app.buttons["Даље: Падежи ›"]).tap(.shows(app.staticTexts["Падежи"]))
        XCTAssertTrue(app.staticTexts["Падежи"].appears(within: uiWait))
    }

    // In Latin letters the Serbian text changes script, the Russian it quotes does not.
    func testTheSerbianTextTurnsLatinAndTheRussianStays() {
        settings { app.pick(app.buttons["Latinica"].firstMatch) }
        app.buttons["grammar"].tap(.shows(app.buttons["tab:1"]))
        XCTAssertTrue(app.buttons["tab:0"].appears(within: uiWait))
        XCTAssertTrue(app.staticTexts["GLAGOLI"].exists)
        let latin = app.buttons.matching(label(beginning: "Glagolski vid: чита́ть — прочита́ть")).firstMatch
        XCTAssertTrue(latin.exists)
        latin.tap(.shows(app.staticTexts["Glagolski vid: чита́ть — прочита́ть"]))
        XCTAssertTrue(app.staticTexts["Glagolski vid: чита́ть — прочита́ть"].appears(within: uiWait))
        let ex = example("Ja čitam knjigu")
        XCTAssertTrue(ex.hasPrefix("Я чита́ю кни́гу"), ex)
        XCTAssertTrue(app.buttons["Dalje: Padeži ›"].exists)
    }

    // Without stress marks the Russian of the titles and the examples loses them too.
    func testTheTitlesAndExamplesFollowTheStressSetting() {
        settings { app.pick(app.buttons["дорога"].firstMatch) }
        openReference()
        XCTAssertTrue(tile.label.hasPrefix("Глаголски вид: читать — прочитать"), tile.label)
        tile.tap(.hides(tile))
        XCTAssertTrue(example("Ја читам књигу").hasPrefix("Я читаю книгу"))
    }

    // The row of a topic found by the search has its group in the letters of its title.
    func testATopicFoundByTheSearchShowsItsGroupInLatin() {
        settings { app.pick(app.buttons["Latinica"].firstMatch) }
        let field = app.textFields["searchField"]
        app.buttons["search"].tap(.shows(field))
        field.takeFocus()
        field.typeText("glagolski vid")
        let topic = app.buttons.matching(label(beginning: "Glagolski vid: ")).firstMatch
        XCTAssertTrue(app.inList(topic))
        XCTAssertTrue(topic.label.hasSuffix("Glagoli"), topic.label)
    }

    // A Russian verb links the aspect topic of the patched reference from its grammar line.
    func testAVerbLinksTheTopicOnAspectOfThePatchedReference() {
        openReference()
        app.back()
        let field = app.textFields["searchField"]
        app.buttons["search"].tap(.shows(field))
        XCTAssertTrue(field.appears(within: uiWait))
        field.takeFocus()
        field.typeText("читать")
        let row = app.buttons.matching(label(beginning: "читать")).firstMatch
        XCTAssertTrue(row.appears(within: uiWait))
        row.tap(.shows(app.staticTexts["headword"]))
        let link = app.buttons.matching(label(beginning: "§ Глаголски вид")).firstMatch
        XCTAssertTrue(link.appears(within: uiWait))
        app.shown(link).tap(.shows(app.staticTexts["Глаголски вид: чита́ть — прочита́ть"]))
        XCTAssertTrue(app.staticTexts["Глаголски вид: чита́ть — прочита́ть"].appears(within: uiWait))
    }

    // A switch to ru-sr the same day looks for its patch and brings its reference in.
    func testASwitchOfDecksLooksForThePatchOfTheNewDeck() {
        app.terminate()
        app.launchArguments = ["-uitest-reset", "-AppleLanguages", "(ru)", "-uitest-patch"]
        app.launch()
        XCTAssertTrue(app.firstScreen())
        app.buttons["grammar"].tap(.shows(app.buttons["tab:1"]))
        XCTAssertTrue(app.buttons["tab:0"].appears(within: uiWait), "sr-ru has a reference of its own")
        XCTAssertFalse(tile.waitForExistence(timeout: uiQuiet), "the patch of ru-sr is not for sr-ru")
        app.back()

        app.openSettingsRoot()
        XCTAssertTrue(app.staticTexts["Настройки"].appears(within: uiWait))
        let rows = ["Учу", "Перевод на", "Язык интерфейса"]
        let russian = app.buttons.matching(NSPredicate(format: "label == %@ AND NOT (identifier IN %@)", "Русский", rows)).firstMatch
        app.reach(app.buttons["Учу"].firstMatch).tap(.shows(russian))
        XCTAssertTrue(russian.appears(within: uiWait))
        russian.tap(.hides(russian))
        wait(for: [expectation(for: NSPredicate(format: "label ENDSWITH %@", "Русский"), evaluatedWith: app.buttons["Учу"].firstMatch)], timeout: uiLoad)
        app.back()
        openReference()
        XCTAssertTrue(tile.appears(within: uiWait), "the reference the patch of ru-sr brings")
    }
}
