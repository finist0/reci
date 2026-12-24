import XCTest

// The choices of the settings, the search and the import: a field that unfolds over itself. The
// counterpart of MenuChoiceTest.kt and web/tests/ui/drop-menu.test.mjs.
final class ChoiceUITests: XCTestCase {
    private let app = XCUIApplication()
    private var head: XCUIElement { app.buttons["choice:head"] }
    // Modal, so XCUITest takes it for an alert and not for an Other.
    private var box: XCUIElement { app.descendants(matching: .any)["choiceBox"].firstMatch }
    private var entries: XCUIElementQuery { app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:' AND identifier != 'choice:head'")) }

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        app.launchArguments = fresh
    }

    private func assertSame(_ a: CGRect, _ b: CGRect, _ what: String) {
        for (x, y) in [(a.minX, b.minX), (a.minY, b.minY), (a.width, b.width), (a.height, b.height)] {
            XCTAssertEqual(x, y, accuracy: 0.5, "\(what): \(a) and \(b)")
        }
    }

    // In a form the field is told with the frame of its whole row, and it stands in the middle of it.
    private func assertInRow(_ line: CGRect, _ row: CGRect) {
        XCTAssertTrue(row.contains(line), "\(line) in \(row)")
        XCTAssertEqual(line.midY, row.midY, accuracy: 1.5, "\(line) in \(row)")
        XCTAssertLessThan(row.height, 2 * line.height, "a row is no taller for the entries of its field")
    }

    // Opens the choice and folds it by a tap on its first line. The page may go up as it opens, so
    // the place of the field is read again once the box is gone.
    private func assertUnfolds(_ field: XCUIElement, _ chosen: String, _ others: [String], inForm: Bool = false) {
        let before = app.shown(field).frame, label = field.label
        field.tap(.shows(head))
        XCTAssertTrue(eventually { self.entries.count == others.count })
        let open = head.frame, rows = entries.allElementsBoundByIndex.map(\.frame)
        XCTAssertEqual(head.label, chosen)
        XCTAssertTrue(head.isSelected)
        XCTAssertEqual(entries.allElementsBoundByIndex.map(\.label), others, "the others in their order, the present value not among them")
        XCTAssertLessThanOrEqual(open.midY, before.midY + (inForm ? 1.5 : 0.5), "the page only goes up")
        var above = open
        for row in rows {
            XCTAssertEqual(row.minY, above.maxY, accuracy: 1, "one line under the other")
            XCTAssertEqual(row.minX, open.minX, accuracy: 0.5)
            XCTAssertEqual(row.width, open.width, accuracy: 0.5)
            above = row
        }
        XCTAssertTrue(app.windows.firstMatch.frame.contains(above), "the last entry is on the screen: \(above)")
        head.tap(.hides(head))
        if inForm { assertInRow(open, field.frame) } else { assertSame(field.frame, open, "the first line stands where the field does") }
        XCTAssertEqual(field.label, label, "nothing changed")
    }

    func testTheFieldsOfTheSettingsUnfoldOverThemselves() {
        app.launch()
        app.openSettingsRoot()
        let fields = ["Учу", "Перевод на", "Язык интерфейса"].map { app.buttons[$0].firstMatch }
        assertUnfolds(fields[0], "Сербский", ["Русский"])
        assertUnfolds(fields[1], "Русский", ["Английский"])
        assertUnfolds(fields[2], "Русский", ["Српски", "English"])
        let frames = fields.map(\.frame)
        for f in frames {
            XCTAssertEqual(f.minX, frames[0].minX, accuracy: 0.5, "one width: \(frames)")
            XCTAssertEqual(f.maxX, frames[0].maxX, accuracy: 0.5, "one right edge: \(frames)")
        }
        app.enterSettings("data")
        assertUnfolds(app.buttons["Язык совместимого файла"].firstMatch, "Сербский", ["Русский"])
    }

    // A tap beside folds the box and does nothing else: the way back lies under it.
    func testATapBesideFoldsTheBoxWithNoChange() {
        app.launch()
        app.openSettingsRoot()
        let field = app.shown(app.buttons["Язык интерфейса"].firstMatch)
        let back = app.buttons["back"].firstMatch.frame
        field.tap(.shows(head))
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: back.midX, dy: back.midY)).tap()
        XCTAssertTrue(eventually { !self.head.exists })
        XCTAssertTrue(app.staticTexts["Настройки"].exists, "the screen stays")
        XCTAssertTrue(field.label.hasSuffix("Русский"))
    }

    func testAnEntryPickedMovesToTheFieldAndIsKept() {
        app.launch()
        app.openSettingsRoot()
        app.shown(app.buttons["Язык интерфейса"].firstMatch).tap(.shows(head))
        entries.matching(NSPredicate(format: "label == 'Српски'")).firstMatch.tap(.shows(app.staticTexts["Подешавања"]))
        XCTAssertTrue(eventually { !self.head.exists })
        app.terminate()
        app.launchArguments = ["-uitest", "-AppleLanguages", "(ru)"]
        app.launch()
        app.openSettingsRoot()
        assertUnfolds(app.buttons["Језик интерфејса"].firstMatch, "Српски", ["Русский", "English"])
    }

    // The chip has no text while it is closed: the box starts at its place and is wider.
    func testTheChipOfTheSearchUnfoldsFromItsPlace() {
        app.launch()
        app.buttons["Поиск"].tap(.shows(app.textFields["searchField"]))
        let chip = app.buttons["searchPair"].firstMatch
        let closed = chip.frame
        chip.tap(.shows(head))
        let open = head.frame
        XCTAssertEqual(open.minX, closed.minX, accuracy: 0.5)
        XCTAssertEqual(open.minY, closed.minY, accuracy: 0.5)
        XCTAssertEqual(open.height, closed.height, accuracy: 0.5)
        XCTAssertGreaterThan(open.width, closed.width)
        XCTAssertEqual(head.label, "Сербский → Русский")
        XCTAssertTrue(app.windows.firstMatch.frame.contains(box.frame), "\(box.frame)")
        head.tap(.hides(head))
        XCTAssertEqual(chip.value as? String, "Сербский → Русский")
    }

    // Opens the import on the fields of a card.
    private func importing(_ rows: [[String]]) {
        let text = "#separator:tab\n#columns:" + rows.map { $0.joined(separator: "\t") + "\n" }.joined()
        app.launchEnvironment["RECI_IMPORT_FIXTURE"] = Data(text.utf8).base64EncodedString()
        app.launchEnvironment["RECI_IMPORT_HANDOFF"] = "file"
        app.launch()
        app.openSettingsRoot()
        app.shown(app.buttons["myDecks"].firstMatch).tap(.shows(app.buttons["Поменять поля местами"]))
    }

    // The entries do not fit under the field, and the page is not at its end yet.
    func testNearTheBottomOfTheScreenTheBoxStillGoesDown() {
        let columns = (1...8).map { "Column \($0)" }
        importing([columns, columns.map { "of " + $0 }])
        assertUnfolds(app.buttons["Слово"].firstMatch, "Column 1", Array(columns.dropFirst(2)), inForm: true)
    }

    // The list is longer than any screen, so the last field goes up past the end of its page.
    func testAtTheEndOfAPageRoomIsMadeWhileTheBoxIsOpen() {
        let columns = (1...40).map { "Column \($0)" }
        importing([columns, columns.map { "of " + $0 }])
        let field = app.shown(app.buttons["Примечание"].firstMatch)
        func toTheEnd() -> CGRect {
            var last = CGRect.null
            XCTAssertTrue(eventually {
                self.app.swipeUp()
                defer { last = field.frame }
                return field.frame == last
            })
            return field.frame
        }
        let before = toTheEnd()
        field.tap(.shows(head))
        let open = head.frame
        XCTAssertLessThan(open.midY, before.midY - 50, "the page went up")
        assertInRow(open.offsetBy(dx: 0, dy: before.midY - open.midY), before)
        XCTAssertTrue(app.windows.firstMatch.frame.contains(box.frame), "\(box.frame)")
        head.tap(.hides(head))
        XCTAssertTrue(eventually { abs(field.frame.minY - before.minY) <= 0.5 }, "\(field.frame), it was at \(before)")
        assertSame(toTheEnd(), before, "the page is as long as before")
    }

    // The fields of a card in the import stand in a form of a sheet.
    func testAFieldOfTheImportUnfoldsInItsSheet() {
        importing([["Front", "Back", "Note"], ["bread", "pain", "a"], ["milk", "lait", "b"]])
        // The field the word has is no choice for the translation, and the other way round.
        assertUnfolds(app.buttons["Перевод"].firstMatch, "Back", ["Note"], inForm: true)
        let word = app.shown(app.buttons["Слово"].firstMatch)
        XCTAssertEqual(word.label, "Слово, Front")
        word.tap(.shows(head))
        entries.matching(NSPredicate(format: "label == 'Note'")).firstMatch.tap(.hides(head))
        XCTAssertTrue(eventually { word.label == "Слово, Note" })
    }
}
