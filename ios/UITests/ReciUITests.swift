import XCTest

extension XCUIElement {
    // The newest simulator now and then loses a tap on a button in a scroll view.
    @discardableResult
    func tap(opening screen: XCUIElement) -> Bool {
        tap()
        if screen.waitForExistence(timeout: 5) { return true }
        if isHittable { tap() }
        return screen.waitForExistence(timeout: 5)
    }
}

extension XCUIApplication {
    // The results of the search once they stand still: the deck searched along comes a moment
    // later and its hits move the rows, so a row found at once may be gone by the tap.
    // The headers are read from one snapshot of the list: read one by one, a header that went
    // between the count and the read failed the test.
    func searchSettled() {
        func headers(_ s: XCUIElementSnapshot) -> [String] {
            (s.identifier.hasPrefix("section:") ? [s.label] : []) + s.children.flatMap { headers($0) }
        }
        var before = ""
        for _ in 0..<20 {
            let now = (try? collectionViews.firstMatch.snapshot()).map { headers($0).joined(separator: "|") } ?? ""
            if !now.isEmpty && now == before { return }
            before = now
            Thread.sleep(forTimeInterval: 1)
        }
    }

    // An element of the list of the search results, brought whole into view above the keyboard
    // by short drags of the list: a list makes only the rows near the screen. Not there, it is
    // looked for further down, then, from the end of the list, up. False if it never came.
    // Each drag reads the screen from two snapshots, of the app and of the element: every
    // query costs about a second on a simulator of the CI, whatever it asks.
    @discardableResult
    func inList(_ el: XCUIElement, timeout: TimeInterval = 20) -> Bool {
        let list = collectionViews.firstMatch
        guard list.waitForExistence(timeout: timeout) else { return false }
        searchSettled()
        func first(_ type: XCUIElement.ElementType, _ s: XCUIElementSnapshot) -> XCUIElementSnapshot? {
            s.elementType == type ? s : s.children.lazy.compactMap { first(type, $0) }.first
        }
        let origin = coordinate(withNormalizedOffset: .zero)
        var back = false
        var last = ""
        for _ in 0..<60 {
            guard let tree = try? snapshot(), let shot = first(.collectionView, tree) else {
                Thread.sleep(forTimeInterval: 0.5)
                continue
            }
            let frame = shot.frame
            let bottom = first(.keyboard, tree).map { min(frame.maxY, $0.frame.minY) } ?? frame.maxY
            let found = (try? el.snapshot())?.frame
            if let f = found, f.minY >= frame.minY - 1 && f.maxY <= bottom + 1 { return true }
            // The list stood still: its end.
            let now = first(.cell, shot).map { "\($0.frame)" } ?? ""
            if now == last && found == nil { back.toggle() }
            last = now
            let up = found.map { $0.maxY > bottom } ?? !back
            let span = max(30, min(240, bottom - frame.minY - 40))
            let low = origin.withOffset(CGVector(dx: frame.midX, dy: frame.minY + 20 + span))
            let high = origin.withOffset(CGVector(dx: frame.midX, dy: frame.minY + 20))
            (up ? low : high).press(forDuration: 0.05, thenDragTo: up ? high : low, withVelocity: .slow, thenHoldForDuration: 0.2)
        }
        return el.exists
    }

    // On iOS 18 a tap does not scroll a button of a row wider than the screen into view, and asking
    // whether such a button is hittable fails the test: bring it in by its frame instead.
    func shown(_ el: XCUIElement) -> XCUIElement {
        let screen = windows.firstMatch.frame
        // On an iPad the screens stand in a column down the middle: drags outside it scroll nothing.
        // The widest scroll view spans it: the first one may be a narrower row of the screen. They
        // are read from one snapshot: one by one, a scroll view gone between the count and its
        // frame fails the test.
        func scrolls(_ s: XCUIElementSnapshot) -> [CGRect] {
            (s.elementType == .scrollView ? [s.frame] : []) + s.children.flatMap(scrolls)
        }
        let widest = ((try? snapshot()).map(scrolls) ?? []).filter { !$0.isEmpty }.max { $0.width < $1.width }
        let column = widest.map { screen.intersection($0) } ?? screen
        let origin = coordinate(withNormalizedOffset: .zero)
        // Slow and held at the end, a drag moves the content by its own length and no further.
        func drag(at point: CGVector, by shift: CGVector) {
            let from = origin.withOffset(CGVector(dx: point.dx - shift.dx / 2, dy: point.dy - shift.dy / 2))
            from.press(forDuration: 0.1, thenDragTo: from.withOffset(shift), withVelocity: .slow, thenHoldForDuration: 0.3)
        }
        // Clear of the bottom edge; along the column's right edge no control catches the drag.
        for _ in 0..<15 {
            if el.exists && el.frame.maxY <= screen.maxY - 100 { break }
            drag(at: CGVector(dx: column.maxX - 8, dy: screen.midY), by: CGVector(dx: 0, dy: -screen.height / 3))
        }
        for _ in 0..<6 {
            let f = el.frame
            if f.minX >= column.minX && f.maxX <= column.maxX { break }
            drag(at: CGVector(dx: column.midX, dy: f.midY), by: CGVector(dx: (f.midX > column.midX ? -1 : 1) * column.width / 3, dy: 0))
        }
        XCTAssertTrue(el.exists && screen.contains(el.frame) && column.minX <= el.frame.minX && el.frame.maxX <= column.maxX, "\(el) is not on the screen")
        return el
    }
}

// A fresh install on a phone in Russian: a first start takes the interface language from it.
let fresh = ["-uitest-reset", "-AppleLanguages", "(ru)"]

// UI tests of the iPhone app in the simulator, the counterpart of CardScreenTest.kt and
// web/tests/ui/*.test.mjs. Each test starts from a fresh install.
final class ReciUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20) || app.staticTexts["articleTitle"].exists)
    }

    private var headword: String { app.staticTexts["headword"].label }

    func testTheReferenceListsThePhrasesWithTheirMeaning() {
        app.buttons["Грамматика"].tap()
        let phrases = app.buttons["tab:3"]
        XCTAssertTrue(phrases.waitForExistence(timeout: 5))
        app.shown(phrases).tap()
        let field = app.textFields["найти по слову или названию"]
        field.tap()
        field.typeText("мачка ти")
        let tile = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'мачка ти је појела језик'")).firstMatch
        XCTAssertTrue(tile.waitForExistence(timeout: 3))
        XCTAssertTrue(tile.label.contains("Кошка язык съела"))
        tile.tap()
        let example = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'кошка язык съела?'")).firstMatch
        XCTAssertTrue(example.waitForExistence(timeout: 5))
    }

    func testSearchOffersTheSerbianLettersAKeyboardLacks() {
        app.buttons["Поиск"].tap()
        let field = app.textFields["searchField"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["ћирилица"].exists)
        XCTAssertTrue(app.staticTexts["latinica"].exists)
        field.tap()
        field.typeText("ку")
        app.buttons["letter:ћ"].tap()
        field.typeText("а")
        XCTAssertEqual(field.value as? String, "кућа")
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'кућа'")).firstMatch.waitForExistence(timeout: 3))
        app.buttons["dir:ru"].tap()
        XCTAssertFalse(app.buttons["letter:ћ"].exists)
    }

    // The letters slide in from the right and away again; the results make room below them.
    func testTheLettersSlideAwayAndBackTheResultsMakingRoomBelowThem() {
        app.buttons["Поиск"].tap()
        let field = app.textFields["searchField"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["dir:"].isSelected, "a fresh install looks both ways")
        let toggle = app.buttons["keysToggle"]
        let panel = app.element("searchKeys")
        XCTAssertEqual(toggle.label, "Скрыть буквы")
        XCTAssertEqual(toggle.value as? String, "Развёрнуто", "VoiceOver hears that the letters are out")
        XCTAssertEqual(toggle.frame.size, CGSize(width: 44, height: 44), "a 44pt target around the circle")
        XCTAssertTrue(panel.exists)
        field.tap()
        field.typeText("ку")
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'ку'")).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 3))
        let picker = app.buttons["dir:"]
        let fixed = [picker.frame, toggle.frame]
        let out = row.frame
        // The frame of the letters is that of their rows: the gap under the last row is left
        // out of it, though the results move up by it too.
        let height = panel.frame.height, top = panel.frame.minY
        XCTAssertGreaterThanOrEqual(out.minY, panel.frame.maxY, "the first result is below the letters")

        toggle.tap()
        XCTAssertTrue(panel.waitForNonExistence(timeout: 3))
        XCTAssertFalse(app.buttons["letter:ћ"].exists, "hidden, no letter is left to tap or focus")
        XCTAssertEqual(toggle.label, "Показать буквы")
        XCTAssertEqual(toggle.value as? String, "Свёрнуто")
        XCTAssertEqual([picker.frame, toggle.frame], fixed)
        XCTAssertLessThanOrEqual(row.frame.minY, out.minY - height + 1, "the results move up by the height of the letters")
        XCTAssertGreaterThanOrEqual(row.frame.minY, top - 1, "and no higher than where the letters began")
        XCTAssertEqual(field.value(forKey: "hasKeyboardFocus") as? Bool, true, "the field keeps the keyboard")
        let screen = app.windows.firstMatch.frame
        XCTAssertTrue(toggle.frame.maxX <= screen.maxX && toggle.frame.minX >= picker.frame.maxX, "the icon keeps to the edge")

        toggle.tap()
        XCTAssertTrue(panel.waitForExistence(timeout: 3))
        XCTAssertEqual([picker.frame, toggle.frame], fixed)
        XCTAssertEqual(row.frame.minY, out.minY, accuracy: 1)
        XCTAssertEqual(toggle.label, "Скрыть буквы")
        XCTAssertEqual(toggle.value as? String, "Развёрнуто")
        app.shown(app.buttons["letter:ћ"]).tap()
        field.typeText("а")
        XCTAssertEqual(field.value as? String, "кућа")
        XCTAssertEqual(field.value(forKey: "hasKeyboardFocus") as? Bool, true)
    }

    // The sections of the hits of the search, as the app names them for the tests.
    private func sectionIds() -> Set<String> {
        let el = app.descendants(matching: .any)["searchSections"].firstMatch
        return el.exists ? Set(((el.value as? String) ?? "").split(separator: "|").map(String.init)) : []
    }

    // Whether the sections come to be as wanted within the time given.
    private func sectionsShown(timeout: TimeInterval = 90, _ ok: (Set<String>) -> Bool) -> Bool {
        let end = Date().addingTimeInterval(timeout)
        while Date() < end {
            if ok(sectionIds()) { return true }
            Thread.sleep(forTimeInterval: 1)
        }
        return ok(sectionIds())
    }

    // The search on the deck learned: both ways or one, the types of cards, kept after a restart.
    func testTheSearchKeepsItsDirectionAndTypes() {
        let field = app.textFields["searchField"]
        XCTAssertTrue(app.buttons["Поиск"].tap(opening: field))
        XCTAssertTrue(app.buttons["dir:"].isSelected)
        XCTAssertEqual(app.buttons["dir:"].label, "Оба направления")
        XCTAssertEqual(app.buttons["dir:ru"].label, "Русский → Сербский")
        XCTAssertTrue(isOn(mark("kind:words")))
        XCTAssertFalse(isOn(mark("inText")))
        turn(mark("inText"), on: true)
        XCTAssertTrue(isOn(mark("inText")))
        turn(mark("inText"), on: false)
        XCTAssertFalse(isOn(mark("inText")))
        // Few hits, so that every section is on the screen: the list realizes only those. With
        // «Перевод» the text of both decks brings hundreds; without it «предлог» is a Serbian
        // card, a Russian one of the deck searched along and a few articles.
        field.tap()
        field.typeText("предлог")
        XCTAssertTrue(app.staticTexts["section:sr:words"].waitForExistence(timeout: 10))
        // The deck searched along adds its hits. On a small phone the last sections are under the
        // keyboard, where the list makes no rows: the app names the sections in an element of
        // its own, and a slow phone may take a while.
        let want: Set<String> = ["sr:words", "ru:words", "ru:articles"]
        XCTAssertTrue(sectionsShown { want.isSubset(of: $0) }, "\(sectionIds())")
        mark("kind:words").tap()
        XCTAssertTrue(sectionsShown { !$0.contains("sr:words") }, "\(sectionIds())")
        XCTAssertFalse(isOn(mark("kind:words")))
        mark("kind:words").tap()
        app.buttons["dir:ru"].tap()
        XCTAssertTrue(app.buttons["dir:ru"].isSelected)
        XCTAssertTrue(app.staticTexts["section:ru:words"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["section:sr:words"].exists)
        XCTAssertFalse(app.buttons["keysToggle"].exists, "no letters for a Russian query")

        restart()
        XCTAssertTrue(app.buttons["Поиск"].tap(opening: app.buttons["dir:ru"]))
        XCTAssertTrue(app.buttons["dir:ru"].isSelected)
    }

    // The switch of the text finds a word in notes too, after the cards it translates, which
    // come at once.
    func testTheTextFindsAWordInNotesToo() {
        let field = app.textFields["searchField"]
        XCTAssertTrue(app.buttons["Поиск"].tap(opening: field))
        turn(mark("inText"), on: true)
        XCTAssertTrue(isOn(mark("inText")))
        field.tap()
        field.typeText("подоконник")
        XCTAssertTrue(app.staticTexts["section:ru:words"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["section:ru:articles"].waitForExistence(timeout: 60))
    }

    // The index of the search is made again for the cards of another deck.
    func testASearchAfterAChangeOfTheDeckLooksInItsCards() {
        func hit(_ word: String) -> XCUIElement { app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch }
        let field = app.textFields["searchField"]
        XCTAssertTrue(app.buttons["Поиск"].tap(opening: field))
        // A Russian query finds the Serbian card by its translation, with «Перевод».
        turn(mark("inText"), on: true)
        field.tap()
        field.typeText("хотеть")
        XCTAssertTrue(hit("хтети").waitForExistence(timeout: 10))
        back()

        openSettings()
        reach(app.buttons["Учу"].firstMatch).tap()
        XCTAssertTrue(option("Русский").waitForExistence(timeout: 5))
        option("Русский").tap()
        let schools = app.buttons["Куда пойти учиться?"].firstMatch
        wait(for: [expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: schools)], timeout: 10)
        back()
        XCTAssertTrue(app.buttons["Поиск"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["Поиск"].tap(opening: field))
        // By the headwords only: the Russian card is a headword of the new deck.
        turn(mark("inText"), on: false)
        XCTAssertFalse(isOn(mark("inText")))
        field.tap()
        field.typeText("хотеть")
        XCTAssertTrue(hit("хотеть").waitForExistence(timeout: 10), "the Russian card of the new deck")
        XCTAssertFalse(hit("хтети").exists, "none of the deck before")
    }

    func testTheFirstResultOpensWithTheLettersOutAndWithThemHidden() {
        for out in [true, false] {
            app.buttons["Поиск"].tap()
            let field = app.textFields["searchField"]
            XCTAssertTrue(field.waitForExistence(timeout: 5))
            if !out { app.buttons["keysToggle"].tap() }
            XCTAssertEqual(app.element("searchKeys").exists, out)
            field.tap()
            field.typeText("кућа")
            let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'кућа'")).firstMatch
            XCTAssertTrue(row.waitForExistence(timeout: 3))
            XCTAssertTrue(row.isHittable, "the first result is whole on the screen")
            if out { XCTAssertGreaterThanOrEqual(row.frame.minY, app.element("searchKeys").frame.maxY) }
            row.tap()
            XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5))
            back()
            back()
            XCTAssertTrue(app.buttons["Поиск"].waitForExistence(timeout: 5))
        }
    }

    func testTheSearchIsAsLeftAfterARestart() {
        app.buttons["Поиск"].tap()
        let toggle = app.buttons["keysToggle"]
        XCTAssertTrue(toggle.waitForExistence(timeout: 5))
        toggle.tap()
        XCTAssertTrue(app.element("searchKeys").waitForNonExistence(timeout: 3))
        app.buttons["dir:ru"].tap()
        XCTAssertFalse(toggle.exists, "no letters while Russian is looked for")

        restart()
        app.buttons["Поиск"].tap()
        let russian = app.buttons["dir:ru"]
        XCTAssertTrue(russian.waitForExistence(timeout: 5))
        XCTAssertTrue(russian.isSelected)
        XCTAssertFalse(toggle.exists)
        XCTAssertFalse(app.buttons["letter:ћ"].exists)
        // The Serbian card comes by its translation, with «Перевод».
        turn(mark("inText"), on: true)
        let field = app.textFields["searchField"]
        field.tap()
        field.typeText("кошка")
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'мачка'")).firstMatch.waitForExistence(timeout: 3))

        // Russian in between leaves the letters as they were.
        app.buttons["dir:"].tap()
        XCTAssertTrue(toggle.waitForExistence(timeout: 3))
        XCTAssertEqual(toggle.label, "Показать буквы")
        XCTAssertFalse(app.buttons["letter:ћ"].exists)
        toggle.tap()
        XCTAssertTrue(app.buttons["letter:ћ"].waitForExistence(timeout: 3))

        restart()
        app.buttons["Поиск"].tap()
        XCTAssertTrue(app.buttons["letter:ћ"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["dir:"].isSelected)
        XCTAssertEqual(toggle.label, "Скрыть буквы")
    }

    // The clear button of a search field (SearchClearTest.kt, web/tests/ui/search-clear.test.mjs).
    private var clearButton: XCUIElement { app.buttons["clearSearch"] }

    // A 44pt target named for VoiceOver, at the end of the row of its field and inside the screen.
    // Whether the frame of the field takes in its padding is left open.
    private func checkClearButton(after field: XCUIElement) {
        XCTAssertTrue(clearButton.waitForExistence(timeout: 3), "no button with text in the field")
        XCTAssertEqual(clearButton.label, "Очистить")
        XCTAssertEqual(clearButton.frame.size, CGSize(width: 44, height: 44))
        let b = clearButton.frame, f = field.frame
        XCTAssertTrue(f.minY <= b.midY && b.midY <= f.maxY, "the button is in the row of the field: \(b) \(f)")
        XCTAssertGreaterThan(b.midX, f.midX, "the button is at the end of the field")
        XCTAssertLessThanOrEqual(b.maxX, app.windows.firstMatch.frame.maxX)
    }

    // Emptied, a field shows its hint again and keeps the keyboard.
    private func checkCleared(_ field: XCUIElement) {
        XCTAssertTrue(clearButton.waitForNonExistence(timeout: 3), "the button stays with the field empty")
        XCTAssertEqual(field.value as? String, field.placeholderValue, "the field is empty")
        XCTAssertEqual(field.value(forKey: "hasKeyboardFocus") as? Bool, true, "the field keeps the keyboard")
    }

    func testTheSearchFieldIsClearedAndKeepsTheKeyboard() {
        app.buttons["Поиск"].tap()
        let field = app.textFields["searchField"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        XCTAssertFalse(clearButton.exists, "an empty field has no button")
        field.tap()
        field.typeText("ку")
        checkClearButton(after: field)
        let toggle = app.buttons["keysToggle"]
        XCTAssertFalse(clearButton.frame.intersects(toggle.frame), "the button does not cover the letters icon")
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'ку'")).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 3))

        clearButton.tap()
        checkCleared(field)
        XCTAssertFalse(row.exists, "no results, as before typing")
        XCTAssertEqual(toggle.label, "Скрыть буквы", "the letters stay out")
        app.shown(app.buttons["letter:ћ"]).tap()
        XCTAssertEqual(field.value as? String, "ћ")
        XCTAssertTrue(clearButton.waitForExistence(timeout: 3))
    }

    func testTheFavouritesComeBackWholeAfterTheirSearchIsCleared() throws {
        let words = starWords(3)
        // The longest word, the least likely to be a part of another.
        let word = try XCTUnwrap(words.max { $0.count < $1.count })
        openFavourites(3)
        let field = app.textFields["найти в списке"]
        XCTAssertFalse(clearButton.exists, "an empty field has no button")
        let plain = String(String.UnicodeScalarView(word.decomposedStringWithCanonicalMapping.unicodeScalars
            .filter { !(0x300...0x36F).contains($0.value) }))
        field.tap()
        field.typeText(plain)
        checkClearButton(after: field)
        for other in words where other != word {
            expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: row(other))
        }
        waitForExpectations(timeout: 5)

        clearButton.tap()
        checkCleared(field)
        for w in words { XCTAssertTrue(row(w).waitForExistence(timeout: 3), "\(w) is not back") }
    }

    func testTheReferenceTabComesBackWholeAfterItsSearchIsCleared() throws {
        app.buttons["Грамматика"].tap()
        let phrases = app.buttons["tab:3"]
        XCTAssertTrue(phrases.waitForExistence(timeout: 5))
        app.shown(phrases).tap()
        let field = app.textFields["найти по слову или названию"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        XCTAssertFalse(clearButton.exists, "an empty field has no button")
        // The first phrase of the tab: the first button of a scroll view below the field, taken
        // before the keyboard is up. The bar over an iPad's keyboard has buttons of its own.
        let first = app.scrollViews.buttons.allElementsBoundByIndex.first { $0.frame.minY > field.frame.maxY }
        let label = try XCTUnwrap(first?.label, "no phrase under the field")
        XCTAssertFalse(label.hasPrefix("мачка ти је појела језик"), "the first phrase is the one looked for")
        let firstTile = app.buttons.matching(NSPredicate(format: "label == %@", label)).firstMatch
        field.tap()
        field.typeText("мачка ти")
        checkClearButton(after: field)
        let tile = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'мачка ти је појела језик'")).firstMatch
        XCTAssertTrue(tile.waitForExistence(timeout: 3))
        XCTAssertTrue(firstTile.waitForNonExistence(timeout: 3), "the query leaves the first phrase out")

        clearButton.tap()
        checkCleared(field)
        XCTAssertTrue(firstTile.waitForExistence(timeout: 3), "the first phrase is back")
    }

    func testWordsWithACardReadAsLinksTheOthersAsSounds() {
        app.buttons["Грамматика"].tap()
        XCTAssertTrue(app.buttons["tab:2"].waitForExistence(timeout: 5))
        app.buttons["tab:2"].tap()
        let field = app.textFields["найти по слову или названию"]
        field.tap()
        field.typeText("кошек")
        let tile = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Как называют кошек'")).firstMatch
        XCTAssertTrue(tile.waitForExistence(timeout: 3))
        tile.tap()
        // Seven words: five with a card of their own, two only to hear.
        let links = app.buttons.matching(NSPredicate(format: "label CONTAINS ' ›'"))
        XCTAssertTrue(links.firstMatch.waitForExistence(timeout: 5))
        XCTAssertEqual(links.count, 5)
    }

    func testTheTextOfACardCanBeCopiedAndItsLinksStillOpen() {
        app.buttons["Грамматика"].tap()
        XCTAssertTrue(app.buttons["tab:2"].waitForExistence(timeout: 5))
        app.buttons["tab:2"].tap()
        let field = app.textFields["найти по слову или названию"]
        field.tap()
        field.typeText("кошек")
        let tile = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Как называют кошек'")).firstMatch
        XCTAssertTrue(tile.waitForExistence(timeout: 3))
        tile.tap()
        let title = app.staticTexts["articleTitle"]
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        title.press(forDuration: 1.2)
        // The system's own Copy: a menu item or a button, depending on the iOS version.
        let systemCopy = app.descendants(matching: .any).matching(NSPredicate(format: "label IN %@", ["Скопировать", "Copy"])).firstMatch
        XCTAssertTrue(systemCopy.waitForExistence(timeout: 3), "the text cannot be selected")
        systemCopy.tap()
        let link = app.buttons.matching(NSPredicate(format: "label CONTAINS ' ›'")).firstMatch
        link.press(forDuration: 1.2)
        let copy = app.buttons["copy"]
        XCTAssertTrue(copy.waitForExistence(timeout: 3))
        copy.tap()
        XCTAssertTrue(title.waitForExistence(timeout: 3), "a long press opened the word")
        link.tap()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5))
    }

    func testANoteThatOnlyListsWordsGoesFromItsTitleStraightToTheWords() {
        app.buttons["Грамматика"].tap()
        XCTAssertTrue(app.buttons["tab:2"].waitForExistence(timeout: 5))
        app.buttons["tab:2"].tap()
        let field = app.textFields["найти по слову или названию"]
        field.tap()
        field.typeText("спортзал")
        let tile = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'В спортзале'")).firstMatch
        XCTAssertTrue(tile.waitForExistence(timeout: 3))
        tile.tap()
        let title = app.staticTexts["articleTitle"]
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        let words = app.staticTexts["СЛОВА"]
        XCTAssertTrue(words.exists)
        // One spacing of the stack between them: an empty text would add a second one.
        let gap = words.frame.minY - title.frame.maxY
        XCTAssertLessThan(gap, 20, "gap \(gap)")
    }

    func testAWordsOwnCardDoesNotLinkToItself() {
        app.buttons["Поиск"].tap()
        let field = app.textFields["searchField"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.tap()
        field.typeText("нарочито")
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'нар'")).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 3))
        row.tap()
        // Its synonyms list the word itself: that chip only says it, with no arrow.
        let chip = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'нар' AND label CONTAINS ' ›'"))
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5))
        XCTAssertEqual(chip.count, 0)
    }

    private func openSettings() {
        app.buttons["Настройки"].tap()
        XCTAssertTrue(app.staticTexts["Настройки"].waitForExistence(timeout: 5))
    }

    private func back() { app.buttons["Назад"].firstMatch.tap() }

    private func mark(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }

    // Turns a chip of the search on or off with a tap; it must be the other way before. The value
    // reads the new way a moment after the tap, and the newest simulator now and then loses a tap
    // on a control just scrolled into view: a chip that has not turned in 5 s is tapped once more.
    private func turn(_ chip: XCUIElement, on: Bool) {
        XCTAssertEqual(isOn(app.shown(chip)), !on, "\(chip) before the tap")
        chip.tap()
        let turned = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value IN %@", on ? ["Включено", "1"] : ["Выключено", "0"]), object: chip)
        if XCTWaiter().wait(for: [turned], timeout: 5) != .completed && chip.isHittable { chip.tap() }
    }

    // A chip of the search that is on: its value as VoiceOver reads it, or 1 where XCUITest takes
    // a button with the toggle trait for a switch.
    private func isOn(_ chip: XCUIElement) -> Bool {
        let value = chip.value as? String
        XCTAssertTrue(["Включено", "Выключено", "1", "0"].contains(value ?? ""), "\(chip)")
        return value == "Включено" || value == "1"
    }

    // Settings rows below the fold are not hittable until scrolled to.
    // A lazy grid keeps no element for a row out of sight, so the target may lie above as well.
    private func reach(_ el: XCUIElement) -> XCUIElement {
        for up in [true, false] {
            for _ in 0..<12 {
                if el.exists && el.isHittable { return el }
                if up { app.swipeUp() } else { app.swipeDown() }
            }
        }
        return el
    }

    // The first cards may lack stress marks or be articles without a headword.
    private func toAWordWithMarks() {
        let word = app.staticTexts["headword"]
        let marked = { word.exists && word.label.range(of: "[\\u0300-\\u036F]", options: .regularExpression) != nil }
        var left = 20
        while left > 0 && !marked() {
            app.buttons["next"].tap()
            _ = word.waitForExistence(timeout: 3)
            left -= 1
        }
        XCTAssertTrue(marked(), "no word with stress marks in the first cards")
    }

    private var stressArticle: XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "кажется сдвинутым на следующий слог")).firstMatch
    }

    func testWithFullAccentuationATapOnTheWordOpensTheArticleOnTheMarks() {
        toAWordWithMarks()
        app.staticTexts["headword"].tap()
        XCTAssertFalse(stressArticle.waitForExistence(timeout: 2), "nothing to explain with the place only")
        openSettings()
        reach(app.buttons["ку̏ћа"].firstMatch).tap()
        back()
        app.staticTexts["headword"].tap()
        XCTAssertTrue(stressArticle.waitForExistence(timeout: 5))
        XCTAssertFalse(app.alerts["Знаки ударения"].exists)
    }

    func testTheKeyOfTheMarksCanBeTurnedOffWithFullAccentuationOnly() {
        toAWordWithMarks()
        let toggle = app.switches["Пояснять ударения по тапу на слово"].firstMatch
        openSettings()
        XCTAssertFalse(toggle.exists, "no switch with the stressed syllable only")
        reach(app.buttons["ку̏ћа"].firstMatch).tap()
        // The label of a SwiftUI Toggle does not toggle it, so tap the switch itself at the right edge.
        reach(toggle).coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)).tap()
        XCTAssertEqual(toggle.value as? String, "0")
        back()
        app.staticTexts["headword"].tap()
        XCTAssertFalse(stressArticle.waitForExistence(timeout: 2), "the key is off")
        XCTAssertFalse(app.alerts["Знаки ударения"].exists, "no short key either")
        openSettings()
        reach(app.buttons["кућа"].firstMatch).tap()
        XCTAssertFalse(toggle.waitForExistence(timeout: 2), "no switch without marks")
    }

    // A deck without a reference has the short key of the marks instead of the article.
    func testWithoutTheReferenceATapOnTheWordShowsAShortKey() {
        app.terminate()
        app.launchArguments = ["-uitest-reset", "-AppleLanguages", "(en)", "-uitest-noref"]
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20) || app.staticTexts["articleTitle"].exists)
        toAWordWithMarks()
        app.buttons["Settings"].tap()
        XCTAssertTrue(app.staticTexts["Settings"].waitForExistence(timeout: 5))
        reach(app.buttons["ку̏ћа"].firstMatch).tap()
        app.buttons["Back"].firstMatch.tap()
        app.staticTexts["headword"].tap()
        let key = app.alerts["Stress marks"]
        XCTAssertTrue(key.waitForExistence(timeout: 5))
        XCTAssertTrue(key.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "long unstressed vowel")).count > 0)
        XCTAssertEqual(key.buttons.count, 1)
        key.buttons["Got it"].tap()
        XCTAssertFalse(key.waitForExistence(timeout: 2))
    }

    func testNextShowsAnotherWord() {
        let first = headword
        app.buttons["next"].tap()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5))
        XCTAssertNotEqual(headword, first)
    }

    // CI runs this on an iPhone SE, below 700pt with one row of buttons, and on larger iPhones.
    func testTheCardScreenFitsTheScreen() {
        let screen = app.windows.firstMatch.frame
        for icon in ["Поиск", "Грамматика", "Настройки"] {
            XCTAssertLessThanOrEqual(app.buttons[icon].frame.maxX, screen.maxX, "\(icon) sticks out of the screen")
        }
        let know = mark("markKnow").frame, next = app.buttons["next"].frame
        let sameRow = know.minY < next.maxY && next.minY < know.maxY
        if screen.height < 700 {
            XCTAssertTrue(sameRow)
            XCTAssertTrue(app.buttons["Предыдущее слово"].frame.minY < know.maxY)
        } else if screen.height > 760 {
            XCTAssertFalse(sameRow)
        }
        let first = headword
        app.buttons["next"].tap()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5))
        XCTAssertNotEqual(headword, first)
    }

    // A tap stars the card, a hold opens the list of starred cards; the card tour tells of both.
    func testTheStarStarsTheCardAndAHoldOpensTheFavourites() {
        let star = app.descendants(matching: .any)["favStar"]
        star.tap()
        star.press(forDuration: 1.0)
        XCTAssertTrue(app.staticTexts["Избранное · 1"].waitForExistence(timeout: 5))
        let learn = app.buttons["learnFav"]
        XCTAssertTrue(learn.exists)
        learn.tap()
        XCTAssertTrue(star.waitForExistence(timeout: 5))
        star.tap()
        star.press(forDuration: 1.0)
        XCTAssertTrue(app.staticTexts["Избранное · 0"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["learnFav"].exists, "nothing to learn in an empty list")
    }

    // Stars the card on screen and the next ones; the headwords of the `n` words starred.
    private func starWords(_ n: Int) -> [String] {
        let star = app.descendants(matching: .any)["favStar"]
        var words: [String] = []
        for _ in 0..<12 where words.count < n {
            if app.staticTexts["headword"].waitForExistence(timeout: 5) && !words.contains(headword) {
                words.append(headword)
                star.tap()
            }
            app.buttons["next"].tap()
        }
        XCTAssertEqual(words.count, n)
        return words
    }

    private func openFavourites(_ count: Int) {
        app.descendants(matching: .any)["favStar"].press(forDuration: 1.0)
        XCTAssertTrue(app.staticTexts["Избранное · \(count)"].waitForExistence(timeout: 5))
    }

    // The row of a word in the list of starred cards and its star.
    private func row(_ word: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch
    }

    // The star on the level of the row; the rows do not move while the list is open.
    private func rowStar(_ word: String) throws -> XCUIElement {
        let r = row(word)
        XCTAssertTrue(r.waitForExistence(timeout: 5), "no row of \(word)")
        let stars = app.buttons.matching(identifier: "rowStar").allElementsBoundByIndex
        return try XCTUnwrap(stars.first { abs($0.frame.midY - r.frame.midY) < r.frame.height / 2 }, "no star at \(word)")
    }

    // The tick on the level of the row, as the star.
    private func rowTick(_ word: String) throws -> XCUIElement {
        let r = row(word)
        XCTAssertTrue(r.waitForExistence(timeout: 5), "no row of \(word)")
        let ticks = app.buttons.matching(identifier: "rowTick").allElementsBoundByIndex
        return try XCTUnwrap(ticks.first { abs($0.frame.midY - r.frame.midY) < r.frame.height / 2 }, "no tick at \(word)")
    }

    // A tick learns its word and a second tap takes it back; it stars nothing.
    func testEveryRowHasATickOfItsOwnThatLearnsTheWordAndTakesItBack() throws {
        let words = starWords(2)
        openFavourites(2)
        for w in words {
            let tick = try rowTick(w)
            XCTAssertFalse(tick.isSelected, "\(w) is not learnt yet: \(tick.debugDescription)")
            XCTAssertEqual(tick.label, "Выучено: \(w)", "VoiceOver names the word of the tick")
            XCTAssertGreaterThanOrEqual(tick.frame.width, 44)
            XCTAssertGreaterThanOrEqual(tick.frame.height, 44)
            XCTAssertFalse(row(w).frame.intersects(tick.frame), "the tick is no part of the row's button")
        }
        let tick = try rowTick(words[0])
        tick.tap()
        expectation(for: NSPredicate(format: "isSelected == true"), evaluatedWith: tick)
        waitForExpectations(timeout: 5)
        XCTAssertFalse(try rowTick(words[1]).isSelected)
        XCTAssertTrue(app.staticTexts["Избранное · 2"].exists, "a tick unstars nothing")
        tick.tap()
        expectation(for: NSPredicate(format: "isSelected == false"), evaluatedWith: tick)
        waitForExpectations(timeout: 5)
    }

    func testEveryRowOfTheFavouritesHasAStarOfItsOwn() throws {
        let words = starWords(3)
        openFavourites(3)
        for w in words {
            let star = try rowStar(w)
            XCTAssertTrue(star.isSelected, "the star of \(w) is not lit")
            XCTAssertEqual(star.label, "Избранное: \(w)", "VoiceOver names the word of the star")
            XCTAssertGreaterThanOrEqual(star.frame.width, 44)
            XCTAssertGreaterThanOrEqual(star.frame.height, 44)
            XCTAssertFalse(row(w).frame.intersects(star.frame), "the star is no part of the row's button")
        }
        XCTAssertTrue(app.buttons["learnFav"].exists)
    }

    func testAnUnstarredRowStaysHollowStarsAgainAndLeavesOnTheNextOpening() throws {
        let words = starWords(3)
        openFavourites(3)
        let star = try rowStar(words[1])
        XCTAssertTrue(star.tap(opening: app.staticTexts["Избранное · 2"]))
        XCTAssertTrue(row(words[1]).exists)
        XCTAssertFalse(star.isSelected)
        XCTAssertTrue(try rowStar(words[0]).isSelected)
        XCTAssertTrue(try rowStar(words[2]).isSelected)

        star.tap()
        XCTAssertTrue(app.staticTexts["Избранное · 3"].waitForExistence(timeout: 5))
        XCTAssertTrue(star.isSelected)

        star.tap()
        XCTAssertTrue(app.staticTexts["Избранное · 2"].waitForExistence(timeout: 5))
        app.buttons["back"].tap()
        openFavourites(2)
        XCTAssertFalse(row(words[1]).exists)
        XCTAssertTrue(row(words[0]).exists)
        XCTAssertTrue(row(words[2]).exists)
    }

    func testARowTapStillOpensTheWordAndTheWayBackKeepsTheHollowStar() throws {
        let words = starWords(2)
        openFavourites(2)
        try rowStar(words[1]).tap()
        XCTAssertTrue(app.staticTexts["Избранное · 1"].waitForExistence(timeout: 5))
        row(words[0]).tap()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5))
        XCTAssertEqual(headword, words[0])
        XCTAssertFalse(app.staticTexts["Избранное · 1"].exists)
        app.buttons["back"].tap()
        XCTAssertTrue(app.staticTexts["Избранное · 1"].waitForExistence(timeout: 5))
        XCTAssertFalse(try rowStar(words[1]).isSelected)

        row(words[1]).tap()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5))
        XCTAssertEqual(headword, words[1])
        // As on Android and the web: a hold on a star here would stack a second list of starred cards.
        XCTAssertFalse(app.descendants(matching: .any)["favStar"].exists, "a star on the word screen")
    }

    func testTheSearchOfTheFavouritesFindsAnUnstarredRow() throws {
        let words = starWords(3)
        // The longest word, the least likely to be a part of another.
        let word = try XCTUnwrap(words.max { $0.count < $1.count })
        openFavourites(3)
        try rowStar(word).tap()
        XCTAssertTrue(app.staticTexts["Избранное · 2"].waitForExistence(timeout: 5))
        let plain = String(String.UnicodeScalarView(word.decomposedStringWithCanonicalMapping.unicodeScalars
            .filter { !(0x300...0x36F).contains($0.value) }))
        let field = app.textFields["найти в списке"]
        field.tap()
        field.typeText(plain)
        XCTAssertFalse(try rowStar(word).isSelected)
        for other in words where other != word {
            expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: row(other))
        }
        // The simulators of iOS 26 on GitHub stall for half a minute at times.
        waitForExpectations(timeout: 30)
    }

    func testOtherWordListsHaveNoStars() {
        _ = starWords(1)
        openSettings()
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Что учим'")).firstMatch.tap()
        let list = app.buttons["Список слов"].firstMatch
        XCTAssertTrue(list.waitForExistence(timeout: 5))
        list.tap()
        XCTAssertTrue(app.textFields["найти в списке"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.buttons.matching(identifier: "rowStar").count, 0)
    }

    func testWithEveryStarOffTheRowsStayAndThereIsNothingToLearn() throws {
        let words = starWords(2)
        openFavourites(2)
        for w in words { try rowStar(w).tap() }
        XCTAssertTrue(app.staticTexts["Избранное · 0"].waitForExistence(timeout: 5))
        for w in words {
            XCTAssertTrue(row(w).exists)
            XCTAssertFalse(try rowStar(w).isSelected)
        }
        XCTAssertFalse(app.buttons["learnFav"].exists)
        try rowStar(words[0]).tap()
        XCTAssertTrue(app.staticTexts["Избранное · 1"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["learnFav"].exists)
    }

    func testLearnOnlyTheseSkipsTheWordUnstarredInTheList() throws {
        let words = starWords(3)
        openFavourites(3)
        try rowStar(words[1]).tap()
        XCTAssertTrue(app.staticTexts["Избранное · 2"].waitForExistence(timeout: 5))
        app.buttons["learnFav"].tap()
        var seen = Set<String>()
        for _ in 0..<6 {
            XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5))
            seen.insert(headword)
            app.buttons["next"].tap()
        }
        XCTAssertEqual(seen, [words[0], words[2]])
    }

    func testTheFlagComesAfterTheTextAndTheStarScrollsAway() {
        let flag = app.buttons["Сообщить об ошибке"].firstMatch, star = app.buttons["Избранное"].firstMatch
        XCTAssertTrue(star.isHittable)
        if !flag.isHittable {
            reach(flag)
            XCTAssertTrue(flag.isHittable)
            XCTAssertFalse(star.isHittable)
        }
        XCTAssertTrue(flag.tap(opening: app.navigationBars["Что не так?"]))
    }

    func testArticleButtonsKeepTheirFullNamesForVoiceOver() {
        for _ in 0..<6 {
            if app.staticTexts["articleTitle"].exists { break }
            app.buttons["next"].tap()
        }
        XCTAssertTrue(app.staticTexts["articleTitle"].waitForExistence(timeout: 5), "no article in the first cards")
        XCTAssertEqual(mark("markDontKnow").label, "Перечитать позже")
        XCTAssertEqual(mark("markKnow").label, "Не показывать")
    }

    func testLongPressOnKnowShowsToastAndMovesOn() {
        let first = headword
        mark("markKnow").press(forDuration: 1.0)
        XCTAssertTrue(app.descendants(matching: .any)["learnedToast"].firstMatch.waitForExistence(timeout: 3))
        XCTAssertNotEqual(headword, first)
        app.buttons["Предыдущее слово"].tap()
        XCTAssertEqual(headword, first)
    }

    // VoiceOver gets the holds as named actions; the gestures themselves must keep working.
    func testAHoldOnATopicStillOpensItsList() {
        openSettings()
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Что учим'")).firstMatch.tap()
        let topic = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'T:'")).firstMatch
        XCTAssertTrue(topic.waitForExistence(timeout: 5))
        reach(topic).press(forDuration: 1.0)
        XCTAssertTrue(app.textFields["найти в списке"].waitForExistence(timeout: 5))
    }

    func testTranslationOnlyModeHidesTheWord() {
        openSettings()
        reach(app.buttons["Перевод"].firstMatch).tap()
        back()
        XCTAssertTrue(app.buttons["Показать слово"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["headword"].exists)
        app.buttons["Показать слово"].tap()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 5))
    }

    func testKnowButtonsCanBeHidden() {
        XCTAssertTrue(mark("markKnow").exists)
        openSettings()
        // The label of a SwiftUI Toggle does not toggle it, so tap the switch itself at the right edge.
        reach(app.switches["Кнопки «Не знаю / Знаю»"].firstMatch).coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)).tap()
        back()
        XCTAssertFalse(mark("markKnow").waitForExistence(timeout: 2))
    }

    func testSchoolsOpenFromTheCardAndFromTheSettings() {
        let empty = app.staticTexts["schoolsEmpty"]
        // The school button and the flag come after the text of a long card.
        reach(app.buttons["Куда пойти учиться"].firstMatch).tap()
        XCTAssertTrue(empty.waitForExistence(timeout: 5))
        back()
        XCTAssertFalse(empty.waitForExistence(timeout: 2))
        openSettings()
        XCTAssertTrue(reach(app.buttons["Куда пойти учиться?"].firstMatch).tap(opening: empty))
    }

    func testTheWallpaperSetupTellsWhetherTheShortcutRan() {
        openSettings()
        reach(app.buttons["Обои"].firstMatch).tap()
        let drawn = reach(mark("wallpaperDrawn"))
        XCTAssertTrue(drawn.waitForExistence(timeout: 5))
        XCTAssertTrue(drawn.label.contains("Card Wallpaper ещё не запускалась"))
        XCTAssertTrue(app.buttons["Создать команду"].exists)
        XCTAssertTrue(app.buttons["Запустить Card Wallpaper"].exists)
    }

    func testLatinAlphabet() {
        openSettings()
        reach(app.buttons["Latinica"].firstMatch).tap()
        back()
        XCTAssertNil(headword.range(of: "[\\u0400-\\u04FF]", options: .regularExpression))
    }

    private func theme(_ id: String) -> XCUIElement {
        app.shown(app.buttons["theme-\(id)"])
    }

    // Keeps what the app stored, as an update or a restart of the phone does.
    private func restart() {
        app.terminate()
        app.launchArguments = ["-uitest", "-AppleLanguages", "(ru)"]
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20) || app.staticTexts["articleTitle"].exists)
    }

    private func relaunch() {
        restart()
        openSettings()
    }

    // The appearance of the simulator stays light here: ThemeTests in ReciCore check Авто in the dark.
    func testAFreshInstallFollowsTheSystemAndAPickedPaletteSticks() {
        openSettings()
        XCTAssertTrue(theme("auto").isSelected)
        theme("Ноћ").tap()
        XCTAssertTrue(theme("Ноћ").isSelected)
        XCTAssertFalse(theme("auto").isSelected)
        relaunch()
        XCTAssertTrue(theme("Ноћ").isSelected)
        theme("auto").tap()
        XCTAssertTrue(theme("auto").isSelected)
    }

    // The editor slides in over the settings: a tap on the base while it still moves may land
    // beside the segment and leave the light base on.
    private func darkBase() {
        let dark = app.segmentedControls.buttons["Тёмная"]
        XCTAssertTrue(dark.waitForExistence(timeout: 5))
        let on = NSPredicate(format: "isSelected == true")
        for _ in 0..<3 where !dark.isSelected {
            dark.tap()
            // An expectation is waited on once only: a new one for each tap.
            _ = XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: on, object: dark)], timeout: 2)
        }
        XCTAssertTrue(dark.isSelected, "the dark base is not on")
    }

    func testTheCustomThemeEditorAppliesOnlyByItsButton() {
        openSettings()
        theme("custom").tap()
        XCTAssertTrue(app.staticTexts["Своя тема"].waitForExistence(timeout: 5))
        darkBase()
        for s in ["bg-#000000", "card-#14305A", "accent-#C89B22", "word-#8E96A3"] { reach(app.buttons["swatch-\(s)"]).tap() }
        XCTAssertTrue(mark("warning-word").exists)
        XCTAssertFalse(mark("warning-accent").exists)
        reach(app.buttons["swatch-word-#FFFFFF"]).tap()
        XCTAssertFalse(mark("warning-word").exists)
        back()
        XCTAssertTrue(theme("auto").isSelected)
        theme("custom").tap()
        darkBase()
        reach(app.buttons["swatch-bg-#000000"]).tap()
        app.buttons["apply"].tap()
        XCTAssertTrue(app.staticTexts["Настройки"].waitForExistence(timeout: 5))
        XCTAssertTrue(theme("custom").isSelected)
        relaunch()
        XCTAssertTrue(theme("custom").isSelected)
        // Opened again, it starts from the colours applied.
        theme("custom").tap()
        XCTAssertTrue(reach(app.buttons["swatch-bg-#000000"]).isSelected)
        XCTAssertFalse(app.buttons["swatch-bg-#111612"].isSelected)
    }

    // An option of the open menu, not a menu row whose value reads the same.
    private func option(_ label: String) -> XCUIElement {
        let rows = ["Учу", "Перевод на", "Язык интерфейса", "Учим", "Превод на", "Језик интерфејса"]
        return app.buttons.matching(NSPredicate(format: "label == %@ AND NOT (identifier IN %@)", label, rows)).firstMatch
    }

    // Russian for Serbs: the language learned and the interface language are chosen apart.
    func testTheRussianDeckWithTheSerbianInterface() {
        openSettings()
        reach(app.buttons["Учу"].firstMatch).tap()
        XCTAssertTrue(option("Сербский").waitForExistence(timeout: 5))
        option("Русский").tap()
        // The schools row is for those who learn Serbian only.
        let schools = app.buttons["Куда пойти учиться?"].firstMatch
        wait(for: [expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: schools)], timeout: 10)
        // No deck translates Russian into Russian.
        app.buttons["Перевод на"].firstMatch.tap()
        XCTAssertTrue(option("Сербский").waitForExistence(timeout: 5))
        XCTAssertFalse(option("Русский").exists)
        option("Сербский").tap()
        XCTAssertTrue(app.staticTexts["Настройки"].exists, "the interface is not the deck's")

        app.buttons["Язык интерфейса"].firstMatch.tap()
        XCTAssertTrue(option("Српски").waitForExistence(timeout: 5))
        XCTAssertTrue(option("English").exists)
        XCTAssertFalse(option("Как у колоды").exists)
        option("Српски").tap()
        XCTAssertTrue(app.staticTexts["Подешавања"].waitForExistence(timeout: 10))
        back()
        XCTAssertTrue(app.staticTexts["stage"].waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["stage"].label, "Нова реч")
        XCTAssertTrue(app.buttons["Подешавања"].exists)
    }
}

// The statistics notice and switch, reporting a card and writing to the developer. The app answers
// its own requests in UI tests, so nothing reaches the real server.
final class FeedbackUITests: XCTestCase {
    private var app: XCUIApplication!

    private func launch(_ args: [String] = fresh) {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = args
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20) || app.staticTexts["articleTitle"].exists)
    }

    // A button with a sliver at the bottom edge is hittable, yet a tap goes to its middle, off
    // the screen (iPad): it is swiped up until all of it is on the screen.
    private func reach(_ el: XCUIElement) -> XCUIElement {
        let screen = app.windows.firstMatch.frame
        for _ in 0..<15 {
            if el.exists && el.isHittable && screen.contains(el.frame) { break }
            app.swipeUp()
        }
        return el
    }

    private func openSettings() {
        app.buttons["Настройки"].tap()
        XCTAssertTrue(app.staticTexts["Настройки"].waitForExistence(timeout: 5))
    }

    private func type(_ id: String, _ text: String) {
        let field = app.textFields[id].exists ? app.textFields[id] : app.textViews[id]
        field.tap()
        field.typeText(text)
    }

    // typeText may return while the keyboard is still sliding up and the letters are still
    // going in: wait for the predicate before reading what it checks.
    private func waitUntil(_ el: XCUIElement, _ format: String, _ text: String) {
        let done = XCTNSPredicateExpectation(predicate: NSPredicate(format: format, text), object: el)
        _ = XCTWaiter().wait(for: [done], timeout: 5)
    }

    private func report(problem: String) {
        XCTAssertTrue(reach(app.buttons["Сообщить об ошибке"].firstMatch).tap(opening: app.navigationBars["Что не так?"]))
        XCTAssertFalse(app.buttons["send"].isEnabled)
        app.buttons["problem:\(problem)"].tap()
    }

    func testTheNoticeTellsWhereToTurnStatisticsOffAndStaysClosed() {
        launch()
        let notice = app.staticTexts["statsNotice"]
        XCTAssertTrue(notice.waitForExistence(timeout: 5))
        XCTAssertTrue(notice.label.contains("Настройки → «Анонимная статистика»"))
        app.buttons["Понятно"].tap()
        // waitForExistence answers at once while the notice is still on its way out.
        let gone = expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: notice)
        wait(for: [gone], timeout: 5)
        app.terminate()
        launch(["-uitest"])
        XCTAssertFalse(app.staticTexts["statsNotice"].waitForExistence(timeout: 3))
    }

    func testTheLastCrashIsOfferedOnceAndSentOnYes() {
        launch(fresh + ["-uitest-crash"])
        XCTAssertTrue(app.alerts["Приложение закрылось с ошибкой"].waitForExistence(timeout: 10))
        app.alerts.buttons["Отправить"].tap()
        // A tap while the alert is still coming in is lost: the alert stays, and is answered again.
        let toast = app.descendants(matching: .any)["sentToast"].firstMatch
        if !toast.waitForExistence(timeout: 5) && app.alerts["Приложение закрылось с ошибкой"].exists { app.alerts.buttons["Отправить"].tap() }
        XCTAssertTrue(toast.waitForExistence(timeout: 5))
        XCTAssertTrue(app.descendants(matching: .any)["sentToast"].firstMatch.label.contains("Спасибо"))
        app.terminate()
        launch(["-uitest"])
        XCTAssertFalse(app.alerts["Приложение закрылось с ошибкой"].waitForExistence(timeout: 3))
    }

    func testADeclinedCrashReportIsNotOfferedAgain() {
        launch(fresh + ["-uitest-crash"])
        XCTAssertTrue(app.alerts["Приложение закрылось с ошибкой"].waitForExistence(timeout: 10))
        app.alerts.buttons["Не отправлять"].tap()
        XCTAssertFalse(app.descendants(matching: .any)["sentToast"].firstMatch.waitForExistence(timeout: 2))
        app.terminate()
        launch(["-uitest"])
        XCTAssertFalse(app.alerts["Приложение закрылось с ошибкой"].waitForExistence(timeout: 3))
    }

    func testTheNewsOfAnUpdateAreShownOnce() {
        let news = { self.app.alerts.matching(NSPredicate(format: "label BEGINSWITH 'Что нового'")).firstMatch }
        launch(fresh + ["-uitest-whatsnew"])
        XCTAssertTrue(news().waitForExistence(timeout: 10))
        XCTAssertTrue(news().staticTexts.matching(NSPredicate(format: "label CONTAINS '• '")).firstMatch.exists)
        news().buttons["Понятно"].tap()
        let gone = expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: news())
        wait(for: [gone], timeout: 5)
        app.terminate()
        launch(["-uitest"])
        XCTAssertFalse(news().waitForExistence(timeout: 3))
    }

    func testAFreshInstallIsNotToldAboutChanges() {
        launch()
        XCTAssertFalse(app.alerts.matching(NSPredicate(format: "label BEGINSWITH 'Что нового'")).firstMatch.waitForExistence(timeout: 3))
    }

    func testACardIsReportedFromTheCard() {
        launch()
        report(problem: "stress")
        app.buttons["send"].tap()
        XCTAssertTrue(app.staticTexts["Напишите, что не так"].waitForExistence(timeout: 3))
        type("message", "ударение на втором слоге")
        type("email", "me@example.org")
        app.buttons["send"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["sentToast"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.descendants(matching: .any)["sentToast"].firstMatch.label.contains("Спасибо"))
        XCTAssertTrue(reach(app.buttons["Сообщить об ошибке"].firstMatch).tap(opening: app.textFields["email"]))
        XCTAssertEqual(app.textFields["email"].value as? String, "me@example.org")
    }

    func testTheMessageFieldsTakeSeveralLinesAndCountAsTheServerDoes() {
        launch()
        report(problem: "other")
        XCTAssertEqual(app.staticTexts["count"].label, "0 / 2000")
        type("message", "перевод\nи пример")
        let field = app.textFields["message"].exists ? app.textFields["message"] : app.textViews["message"]
        waitUntil(field, "value == %@", "перевод\nи пример")
        XCTAssertEqual(field.value as? String, "перевод\nи пример")
        XCTAssertEqual(app.staticTexts["count"].label, "16 / 2000")
        // An emoji is two units for the server, as for Android and the web.
        field.typeText("😀")
        waitUntil(app.staticTexts["count"], "label == %@", "18 / 2000")
        XCTAssertEqual(app.staticTexts["count"].label, "18 / 2000")
        app.buttons["cancel"].tap()
        openSettings()
        reach(app.buttons["Написать разработчику"]).tap()
        XCTAssertTrue(app.staticTexts["count"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.staticTexts["count"].label, "0 / 4000")
    }

    func testAMistypedEmailIsCaughtBeforeSending() {
        launch()
        report(problem: "translation")
        type("message", "не тот перевод")
        type("email", "me@example")
        app.buttons["send"].tap()
        XCTAssertTrue(app.staticTexts["Проверьте адрес почты"].waitForExistence(timeout: 3))
        XCTAssertTrue(app.navigationBars["Что не так?"].exists)
    }

    func testWithoutNetworkAMessageWaits() {
        launch(fresh + ["-uitest-offline"])
        report(problem: "other")
        type("message", "карточка повторяется")
        app.buttons["send"].tap()
        let toast = app.descendants(matching: .any)["sentToast"].firstMatch
        XCTAssertTrue(toast.waitForExistence(timeout: 5))
        XCTAssertTrue(toast.label.contains("интернет"))
        openSettings()
        XCTAssertTrue(reach(app.buttons["Написать разработчику"]).label.contains("Ждут отправки: 1"))
    }

    func testWritingToTheDeveloperFromTheSettings() {
        launch()
        openSettings()
        reach(app.buttons["Написать разработчику"]).tap()
        XCTAssertTrue(app.navigationBars["Сообщение"].waitForExistence(timeout: 5))
        app.buttons["send"].tap()
        XCTAssertTrue(app.staticTexts["Напишите сообщение"].waitForExistence(timeout: 3))
        type("message", "Добавьте глаголы движения")
        app.buttons["send"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["sentToast"].firstMatch.waitForExistence(timeout: 5))
    }

    // The photo picker is out of reach of a UI test: "-uitest-picture" makes the button take a
    // screenshot-sized picture of noise in its place.
    func testAPictureGoesWithAMessageAndCanBeRemoved() {
        launch(fresh + ["-uitest-picture"])
        openSettings()
        reach(app.buttons["Написать разработчику"]).tap()
        XCTAssertTrue(app.navigationBars["Сообщение"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["Картинка уйдёт только разработчику, на почту."].exists)
        XCTAssertEqual(app.buttons["attach"].label, "Приложить картинку")
        app.buttons["attach"].tap()
        XCTAssertTrue(app.images["picture"].waitForExistence(timeout: 30))
        XCTAssertTrue(app.staticTexts["Картинка уйдёт только разработчику, на почту."].exists)
        // The icon on the line of the count gives way to the picture, and comes back when it goes.
        XCTAssertFalse(app.buttons["attach"].exists)
        let size = app.staticTexts.matching(NSPredicate(format: "label ENDSWITH %@", " КБ")).firstMatch
        XCTAssertLessThanOrEqual(Int(size.label.split(separator: " ")[0]) ?? .max, 700_000 / 1024 + 1)
        app.buttons["unattach"].tap()
        XCTAssertFalse(app.images["picture"].waitForExistence(timeout: 2))
        app.buttons["attach"].tap()
        XCTAssertTrue(app.images["picture"].waitForExistence(timeout: 30))
        type("message", "Посмотрите на снимок")
        app.buttons["send"].tap()
        XCTAssertTrue(app.descendants(matching: .any)["sentToast"].firstMatch.waitForExistence(timeout: 5))
    }

    func testHelpTheAuthor() {
        launch()
        openSettings()
        reach(app.buttons["helpTheAuthor"]).tap()
        XCTAssertTrue(app.navigationBars["Помочь автору"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["share"].exists)
        XCTAssertTrue(app.buttons["star"].exists)
        app.buttons["share"].tap()
        // The system share sheet comes up over the app.
        XCTAssertTrue(app.otherElements["ActivityListView"].waitForExistence(timeout: 5) || app.collectionViews.firstMatch.waitForExistence(timeout: 1))
    }

    func testWhatIsSentShowsBothIdsAndForgetsThemOnRequest() {
        launch()
        openSettings()
        reach(app.buttons["whatIsSent"]).tap()
        let installId = app.staticTexts["installId"]
        XCTAssertTrue(installId.waitForExistence(timeout: 5))
        let before = installId.label
        XCTAssertNotNil(before.range(of: #"^[0-9a-f-]{36}$"#, options: .regularExpression))
        XCTAssertNotEqual(app.staticTexts["feedbackId"].label, before)
        reach(app.buttons["Удалить мои данные с сервера"]).tap()
        app.alerts.buttons["Отмена"].tap()
        XCTAssertFalse(app.staticTexts["forgetResult"].exists)
        app.buttons["Удалить мои данные с сервера"].tap()
        app.alerts.buttons["Удалить"].tap()
        XCTAssertTrue(app.staticTexts["forgetResult"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.staticTexts["forgetResult"].label, "Данные удалены с сервера")
        XCTAssertNotEqual(app.staticTexts["installId"].label, before)
    }

    func testTheStatisticsSwitchAndWhatIsSent() {
        launch()
        openSettings()
        let row = reach(app.buttons["whatIsSent"])
        XCTAssertTrue(row.label.contains("Последний раз:"))
        row.tap()
        XCTAssertTrue(app.staticTexts["packet"].waitForExistence(timeout: 5))
        app.buttons["Закрыть"].tap()
        let toggle = reach(app.switches["Анонимная статистика"].firstMatch)
        XCTAssertEqual(toggle.value as? String, "1")
        toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)).tap()
        XCTAssertEqual(toggle.value as? String, "0")
    }
}

// A first start on a phone in this language picks the deck and the interface language
// (Decks.guess, Decks.guessUi); the store page of the language gets these screens.
struct ShotLanguage {
    let code: String
    // The start of a word of the language learned, for the search screen.
    let query: String

    var args: [String] { ["-uitest-reset", "-AppleLanguages", "(\(code))"] }
    // The Russian shots keep the names they had before there were others.
    var prefix: String { code == "ru" ? "" : "\(code)-" }

    static let ru = ShotLanguage(code: "ru", query: "кућ")
    static let en = ShotLanguage(code: "en", query: "кућ")
    // Russian with Serbian translations.
    static let sr = ShotLanguage(code: "sr", query: "дом")
}

// Screens of the app for the store pages and for looking at the app without an iPhone. They
// are kept in the test results; the iOS workflow exports them as PNG files.
final class ScreenshotUITests: XCTestCase {
    func testScreens() throws {
        try skipUnlessAsked(.ru)
        screens(.ru)
    }

    func testScreensInEnglish() throws {
        try skipUnlessAsked(.en)
        screens(.en)
    }

    func testScreensInSerbian() throws {
        try skipUnlessAsked(.sr)
        screens(.sr)
    }

    func testLockScreen() throws {
        try skipUnlessAsked(.ru)
        lockScreen(.ru)
    }

    func testLockScreenInEnglish() throws {
        try skipUnlessAsked(.en)
        lockScreen(.en)
    }

    func testLockScreenInSerbian() throws {
        try skipUnlessAsked(.sr)
        lockScreen(.sr)
    }

    // The screens are taken only when asked, before a release: CI sets
    // TEST_RUNNER_SCREENSHOT_LANGUAGES for a tag or a run with "screenshots", Russian on every
    // device and the other languages on those that feed the App Store; xcodebuild passes it on
    // without the prefix. By hand: TEST_RUNNER_SCREENSHOT_LANGUAGES="ru en sr" xcodebuild test.
    private func skipUnlessAsked(_ lang: ShotLanguage) throws {
        let asked = (ProcessInfo.processInfo.environment["SCREENSHOT_LANGUAGES"] ?? "").split(separator: " ").map(String.init)
        try XCTSkipUnless(asked.contains(lang.code), "SCREENSHOT_LANGUAGES has no \(lang.code)")
    }

    private func screens(_ lang: ShotLanguage) {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = lang.args
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].waitForExistence(timeout: 20))
        let shot = { (name: String) in
            // Let screen transitions and button highlights finish.
            sleep(1)
            let a = XCTAttachment(screenshot: app.screenshot())
            a.name = lang.prefix + name
            a.lifetime = .keepAlways
            self.add(a)
        }
        shot("1-card-with-notice")
        let flag = app.buttons["report"].firstMatch
        for _ in 0..<15 {
            if flag.isHittable { break }
            app.swipeUp()
        }
        flag.tap(opening: app.buttons["problem:stress"])
        app.buttons["problem:stress"].tap()
        shot("2-report")
        app.buttons["cancel"].tap()
        app.buttons["closeNotice"].tap()
        app.buttons["next"].tap()
        shot("3-card")
        app.buttons["search"].tap()
        app.textFields.firstMatch.tap()
        // A fresh simulator explains swipe typing over the keyboard first.
        if app.buttons["Continue"].waitForExistence(timeout: 2) { app.buttons["Continue"].tap() }
        app.textFields.firstMatch.typeText(lang.query)
        shot("4-search")
        app.buttons["back"].firstMatch.tap()
        app.buttons["grammar"].tap()
        shot("5-grammar")
        app.buttons["back"].firstMatch.tap()
        app.buttons["settings"].tap()
        _ = app.staticTexts["knownCount"].waitForExistence(timeout: 5)
        shot("6-settings")
        let help = app.buttons["helpTheAuthor"]
        for _ in 0..<15 {
            if help.isHittable { break }
            app.swipeUp()
        }
        shot("7-settings-feedback")
        app.buttons["whatIsSent"].tap()
        _ = app.staticTexts["packet"].waitForExistence(timeout: 5)
        shot("8-what-is-sent")
        app.buttons["close"].tap()
        help.tap()
        _ = app.buttons["share"].waitForExistence(timeout: 5)
        shot("9-help-the-author")
    }

    // The real widgets and wallpaper on a stand-in lock screen, see LockPreview.swift.
    private func lockScreen(_ lang: ShotLanguage) {
        continueAfterFailure = false
        for mode in ["widgets", "wallpaper"] {
            let app = XCUIApplication()
            app.launchArguments = lang.args + ["-uitest-lockpreview", mode]
            app.launch()
            XCTAssertTrue(app.descendants(matching: .any)["lockPreview"].firstMatch.waitForExistence(timeout: 20))
            let a = XCTAttachment(screenshot: app.screenshot())
            a.name = "\(lang.prefix)10-lock-\(mode)"
            a.lifetime = .keepAlways
            add(a)
            app.terminate()
        }
    }
}
