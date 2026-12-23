import XCTest

// One cell of the language matrix chosen through the settings menus: Russian with English
// translations under the Serbian interface, three languages that cannot be mistaken for one
// another. The counterpart of DeckMatrixUiTest.kt and web/tests/ui/deck-matrix.test.mjs.
final class DeckMatrixUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh
        XCTAssertTrue(app.startFresh())
    }

    private func mark(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }

    // Settings rows below the fold are not hittable until scrolled to.
    private func reach(_ el: XCUIElement) -> XCUIElement {
        for _ in 0..<12 {
            if el.exists && el.isHittable { break }
            app.swipeUp()
        }
        return el
    }

    // An option of the open menu, not a menu row whose value reads the same.
    private func option(_ label: String) -> XCUIElement {
        let rows = ["Учу", "Перевод на", "Язык интерфейса", "Учим", "Превод на", "Језик интерфејса"]
        return app.buttons.matching(NSPredicate(format: "label == %@ AND NOT (identifier IN %@)", label, rows)).firstMatch
    }

    // Waits for a settings row to show the value; a menu row is named in the interface language.
    // A new deck is loaded before the row changes, which takes a while on a busy simulator: on
    // an iPhone 17 Pro Max of the CI one check of the row took 30 s.
    private func shows(_ row: String, _ label: String) {
        wait(for: [expectation(for: NSPredicate(format: "label ENDSWITH %@", label), evaluatedWith: app.buttons[row].firstMatch)], timeout: uiLoad)
    }

    // Opens the menu of a settings row and picks the option.
    private func choose(_ row: String, _ label: String) {
        reach(app.buttons[row].firstMatch).tap(.shows(option(label)))
        option(label).tap(.hides(option(label)))
    }

    func testRussianWithEnglishTranslationsUnderTheSerbianInterface() {
        app.openSettingsRoot()
        XCTAssertTrue(app.staticTexts["Настройки"].appears(within: uiWait))
        choose("Язык интерфейса", "Српски")
        XCTAssertTrue(app.staticTexts["Подешавања"].appears(within: uiWait))
        shows("Језик интерфејса", "Српски")
        choose("Учим", "Руски")
        shows("Учим", "Руски")
        // Russian is translated into Serbian first; English is the other choice.
        shows("Превод на", "Српски")
        choose("Превод на", "Енглески")
        shows("Превод на", "Енглески")
        XCTAssertTrue(app.buttons["Учим"].firstMatch.label.hasSuffix("Руски"), "the language learned stays")
        XCTAssertTrue(app.buttons["Језик интерфејса"].firstMatch.label.hasSuffix("Српски"), "the interface is not the deck's")
        XCTAssertTrue(app.staticTexts["Подешавања"].exists)
        let headword = app.staticTexts["headword"]
        app.buttons["Назад"].firstMatch.tap(.shows(headword))

        // The interface speaks Serbian.
        XCTAssertTrue(headword.appears(within: uiWait))
        XCTAssertEqual(app.staticTexts["stage"].label, "Нова реч")
        XCTAssertEqual(mark("markKnow").label, "Знам")
        XCTAssertEqual(mark("markDontKnow").label, "Не знам")
        for button in ["Претрага", "Граматика", "Подешавања"] { XCTAssertTrue(app.buttons[button].exists, button) }
        XCTAssertFalse(app.buttons["Настройки"].exists)

        // The cards: Russian words with English translations.
        let english = app.staticTexts.matching(NSPredicate(format: "label MATCHES %@", "[A-Za-z(][A-Za-z ,.;:()'/!?-]{2,}"))
        var words: [String] = []
        for _ in 0..<8 {
            if headword.exists {
                let word = headword.label
                words.append(word)
                XCTAssertNil(word.range(of: "[A-Za-z]", options: .regularExpression), word)
                XCTAssertGreaterThan(english.count, 0, "no English translation of \(word)")
            }
            app.buttons["next"].tap(.nextCard(app))
        }
        let all = words.joined()
        XCTAssertGreaterThan(words.count, 3, "too few words among the cards")
        XCTAssertNotNil(all.range(of: "[ыэъьяюёйщ]", options: .regularExpression), "no Russian word: \(words)")
        XCTAssertNil(all.range(of: "[ђјљњћџ]", options: .regularExpression), "a Serbian word: \(words)")
    }

    // The letters of the search are those of the language learned: the same checks find them on the
    // Serbian deck first. The counterpart of
    // SearchKeysTest.aDeckLearningRussianHasARowOfItsLettersWhichStaysWhateverIsTyped and
    // web/tests/ui/search-keys.test.mjs.
    func testADeckLearningRussianHasARowOfItsLettersWhichStaysWhateverIsTyped() {
        XCTAssertTrue(app.buttons["Поиск"].appears(within: uiWait))
        app.buttons["Поиск"].tap(.shows(app.textFields["searchField"]))
        XCTAssertTrue(app.textFields["searchField"].appears(within: uiWait))
        XCTAssertTrue(app.buttons["keysToggle"].exists)
        XCTAssertTrue(app.element("searchKeys").exists)
        XCTAssertTrue(app.buttons["letter:ћ"].exists)
        app.buttons["Назад"].firstMatch.tap(.shows(app.buttons["Настройки"]))

        XCTAssertTrue(app.buttons["Настройки"].appears(within: uiWait))
        app.openSettingsRoot()
        choose("Учу", "Русский")
        shows("Учу", "Русский")
        app.buttons["Назад"].firstMatch.tap(.shows(app.buttons["Поиск"]))
        XCTAssertTrue(app.buttons["Поиск"].appears(within: uiWait))
        app.buttons["Поиск"].tap(.shows(app.textFields["searchField"]))
        XCTAssertTrue(app.textFields["searchField"].appears(within: uiWait))
        XCTAssertTrue(app.buttons["keysToggle"].exists)
        XCTAssertTrue(app.buttons["letter:ё"].exists)
        XCTAssertFalse(app.buttons["letter:ћ"].exists)
        // Latin letters find the Russian word; the row stays, though they are of another alphabet.
        let field = app.textFields["searchField"]
        field.takeFocus()
        field.typeText("jabloko")
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'яблоко'")).firstMatch.appears(within: uiWait))
        XCTAssertTrue(app.buttons["letter:ё"].exists)
        // A Serbian query is not of the language learned: no letters for it.
        app.buttons["dir:sr"].tap(.selected(app.buttons["dir:sr"]))
        XCTAssertTrue(app.buttons["keysToggle"].waitForNonExistence(timeout: uiWait))
        XCTAssertFalse(app.buttons["letter:ё"].exists)
    }
}
