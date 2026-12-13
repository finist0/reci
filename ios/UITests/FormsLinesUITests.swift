import XCTest

// The look of the tables of forms, the counterpart of FormsLinesTest.kt and
// web/tests/ui/forms-lines.test.mjs: a line over each row, the case column included, and the
// hint words right on their form. Under "-uitest..." each line is an element of its own, and the
// element "forms-hint-gaps" holds, for each phrase with hint words, the distance from their
// baseline to that of the form over the size of the form. The colour of the lines, which XCTest
// cannot read, the Android and web tests check in every theme.
final class FormsLinesUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh
        app.launch()
        XCTAssertTrue(app.firstScreen())
    }

    private func card(_ word: String) {
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        field.takeFocus()
        field.typeText(word)
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: uiWait))
        row.tap(.shows(app.staticTexts["headword"]))
    }

    private func forms(_ word: String, first: String) {
        card(word)
        app.shown(app.buttons["forms-link"]).tap(.shows(el(first)))
    }

    private func el(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }

    private func ids(_ prefix: String) -> [String] {
        app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH %@", prefix))
            .allElementsBoundByIndex.map(\.identifier)
    }

    // A line one point high from `left` to `right`, over the row and close to it.
    private func line(_ id: String, over row: XCUIElement, left: CGFloat, right: CGFloat, file: StaticString = #filePath, line: UInt = #line) {
        let l = el(id)
        XCTAssertTrue(l.exists, "no \(id)", file: file, line: line)
        let f = l.frame, r = row.frame
        XCTAssertEqual(f.height, 1, accuracy: 0.6, "\(id): \(f)", file: file, line: line)
        XCTAssertTrue(f.minX <= left + 1 && f.maxX >= right - 1, "\(id) \(f) across \(left)..\(right)", file: file, line: line)
        // An adjective's stack leaves 8 points between a line and its row.
        XCTAssertTrue(f.maxY <= r.minY + 1 && r.minY - f.maxY < 12, "\(id) \(f) over \(row.identifier) \(r)", file: file, line: line)
    }

    private let cases = ["nom", "gen", "dat", "acc", "voc", "ins", "loc"]

    func testALineRunsOverEveryRowOfANounsTable() {
        forms("брат", first: "forms-nom")
        var above = -CGFloat.infinity
        for c in cases {
            let row = el("forms-" + c)
            line("forms-line-" + c, over: row, left: app.buttons["forms-case-" + c].frame.minX, right: row.frame.maxX)
            XCTAssertTrue(el("forms-line-" + c).frame.minY >= above - 1, "the line of \(c) under the row before")
            above = row.frame.maxY
        }
        // Those are all the lines: none after the last row, where the table ends.
        XCTAssertEqual(ids("forms-line-").sorted(), cases.map { "forms-line-" + $0 }.sorted())
    }

    func testTheYellowRowStandsBetweenItsLines() {
        forms("кућа", first: "forms-nom")
        app.shown(app.buttons["forms-case-dat"]).tap(.selected(el("forms-dat")))
        XCTAssertTrue(el("forms-dat").isSelected)
        let row = el("forms-dat").frame
        XCTAssertTrue(el("forms-line-dat").frame.maxY <= row.minY + 1, "\(el("forms-line-dat").frame) over \(row)")
        XCTAssertTrue(el("forms-line-acc").frame.minY >= row.maxY - 1, "\(el("forms-line-acc").frame) under \(row)")
    }

    func testAnAdjectiveHasALineOverEachGroupOfCasesNoneInsideIt() {
        forms("нов", first: "forms-sg-nom")
        for num in ["sg", "pl"] {
            let groups = ids("forms-\(num)-line-").map { String($0.dropFirst("forms-\(num)-line-".count)) }
            XCTAssertTrue(groups.count >= 3, "\(num): \(groups)")
            XCTAssertTrue(groups.contains("nom") && groups.contains("gen"), "\(num): \(groups)")
            for id in groups {
                let row = el("forms-\(num)-\(id)")
                XCTAssertTrue(row.exists, "no row forms-\(num)-\(id)")
                line("forms-\(num)-line-\(id)", over: row, left: row.frame.minX, right: row.frame.maxX)
                // No line inside the row, between the names of its cases and its forms.
                for other in groups {
                    let o = el("forms-\(num)-line-\(other)").frame
                    XCTAssertTrue(o.maxY <= row.frame.minY + 1 || o.minY >= row.frame.maxY - 1, "the line of \(other) inside \(id)")
                }
            }
        }
    }

    func testAVerbHasALineBetweenItsPersonsNoneOverTheFirst() {
        forms("радити", first: "forms-present-0")
        for (id, n) in [("present", 3), ("perfect", 6)] {
            XCTAssertFalse(el("forms-\(id)-line-0").exists, "\(id): a line over the first person")
            for i in 1..<n {
                let row = el("forms-\(id)-\(i)")
                line("forms-\(id)-line-\(i)", over: row, left: row.frame.minX, right: row.frame.maxX)
                XCTAssertTrue(el("forms-\(id)-line-\(i)").frame.minY >= el("forms-\(id)-\(i - 1)").frame.maxY - 1, "\(id) \(i)")
            }
        }
    }

    // From the baseline of the hint words to that of the form, over the size of the form: in the
    // chosen design about a size and a fifth, with the hint words not touching the form.
    func testTheHintWordsStandRightAboveTheirForm() {
        for (i, word) in ["кућа", "брат", "град"].enumerated() {
            if i > 0 {
                app.terminate()
                app.launch()
                XCTAssertTrue(app.firstScreen())
            }
            forms(word, first: "forms-nom")
            let probe = el("forms-hint-gaps")
            var gaps: [Double] = []
            XCTAssertTrue(eventually {
                gaps = (probe.value as? String ?? "").split(separator: " ").compactMap { Double($0) }
                return gaps.count >= 10
            }, "\(word): \(probe.exists ? probe.value as? String ?? "" : "no element")")
            XCTAssertTrue(gaps.allSatisfy { $0 >= 0.9 && $0 <= 1.2 }, "\(word): \(gaps)")
        }
    }
}
