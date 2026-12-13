import XCTest

// The rows that scroll sideways fade at an edge with more of them beyond: at the end not reached
// yet, at both edges in between, at neither when the row fits. The counterpart of EdgeFadeTest.kt
// and web/tests/ui/edge-fade.test.mjs. The app tells the edges a row fades at in the value of an
// element "fade:<row>": "start", "end", "start end" or "". Whether a row overflows depends on the
// device, so each check measures the row first and expects what its width calls for.
final class EdgeFadeUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh
        app.launch()
        XCTAssertTrue(app.firstScreen())
    }

    private func el(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }

    private func openSearch() {
        app.buttons["Поиск"].tap(.shows(app.textFields["searchField"]))
    }

    // The frame of the row an item is in: the scroll view nearest to it.
    private func rowFrame(_ item: XCUIElement, file: StaticString = #filePath, line: UInt = #line) -> CGRect {
        let tree = try? app.snapshot()
        let row = tree.flatMap { item.scrolls(around: $0) }?.last
        XCTAssertNotNil(row, "\(item) is in no scroll view", file: file, line: line)
        return row ?? .zero
    }

    // The frame of an element once two looks in a row agree: a drag may leave the row gliding.
    private func still(_ e: XCUIElement) -> CGRect {
        var last = CGRect.null
        _ = eventually {
            let now = e.frame
            defer { last = now }
            return now == last
        }
        return e.frame
    }

    // Moves the content of a row by dx, slowly: such a drag moves it by its own length.
    private func drag(_ row: CGRect, by dx: CGFloat) {
        let origin = app.coordinate(withNormalizedOffset: .zero)
        let from = origin.withOffset(CGVector(dx: row.midX - dx / 2, dy: row.midY))
        from.press(forDuration: 0.1, thenDragTo: from.withOffset(CGVector(dx: dx, dy: 0)), withVelocity: .slow, thenHoldForDuration: 0.3)
    }

    private func fade(_ row: String) -> String {
        let e = el("fade:\(row)")
        return e.exists ? e.value as? String ?? "" : "no element"
    }

    private func expect(_ row: String, _ edges: String, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(el("fade:\(row)").waitForExistence(timeout: uiWait), "no element fade:\(row)", file: file, line: line)
        // The label holds the frames of the content and of the row the app saw.
        XCTAssertTrue(eventually { fade(row) == edges }, "fade:\(row) reads «\(fade(row))», not «\(edges)»: \(el("fade:\(row)").label)", file: file, line: line)
    }

    // Checks a row by its first and last items, whose padding to the row is the same at both
    // ends. A row that fits fades nowhere. One that overflows fades at the end at rest, at both
    // edges a little way on, at the start only at the end of the row, and at the end again back
    // at the start. Returns whether the row overflows.
    @discardableResult
    private func check(_ row: String, first: XCUIElement, last: XCUIElement, file: StaticString = #filePath, line: UInt = #line) -> Bool {
        XCTAssertTrue(last.waitForExistence(timeout: uiWait), "no \(last)", file: file, line: line)
        let frame = rowFrame(last, file: file, line: line)
        let rest = still(first).minX
        let pad = rest - frame.minX
        let over = still(last).maxX + pad - frame.maxX
        guard over > 0.5 else {
            expect(row, "", file: file, line: line)
            return false
        }
        expect(row, "end", file: file, line: line)
        // The touch slop may eat the first points of a short drag: too short a row skips this step.
        if over > 30 {
            drag(frame, by: -min(40, over / 2))
            let moved = still(first).minX
            XCTAssertLessThan(moved, rest - 0.5, "the drag did not move \(row)", file: file, line: line)
            expect(row, still(last).maxX + pad > frame.maxX + 0.5 ? "start end" : "start", file: file, line: line)
        }
        for _ in 0..<8 where still(last).maxX + pad > frame.maxX + 0.5 { drag(frame, by: -frame.width / 2) }
        expect(row, "start", file: file, line: line)
        for _ in 0..<8 where still(first).minX < rest - 0.5 { drag(frame, by: frame.width / 2) }
        expect(row, "end", file: file, line: line)
        return true
    }

    func testTheRowsOfTheSearchFadeWhereTheyHaveMore() {
        openSearch()
        check("dirs", first: el("dir:"), last: el("dir:ru"))
        check("types", first: el("kind:words"), last: el("inText"))
        // An empty field shows both alphabets, or one by the language of the keyboard.
        XCTAssertTrue(el("searchKeys").waitForExistence(timeout: uiWait), "no letters")
        let rows = ["ћирилица", "latinica"].filter { el("fade:letters:\($0)").exists }
        XCTAssertFalse(rows.isEmpty, "no row of letters tells its fade")
        for alphabet in rows {
            // The name of the alphabet comes first in the row, before the letters.
            let row = el("letters:\(alphabet)")
            let letters = row.buttons
            check("letters:\(alphabet)", first: row.staticTexts.element(boundBy: 0), last: letters.element(boundBy: letters.count - 1))
        }
    }

    // A chip under the faded edge still takes a tap there.
    func testAChipUnderTheFadeTakesATap() throws {
        openSearch()
        let chips = ["kind:words", "kind:compare", "kind:articles", "inText"].map(el)
        XCTAssertTrue(chips[3].waitForExistence(timeout: uiWait))
        let frame = rowFrame(chips[3])
        try XCTSkipUnless(still(chips[3]).maxX > frame.maxX + 0.5, "the types fit this screen: no fade to tap under")
        expect("types", "end")
        // 12pt in from the right edge is inside the 24pt of the fade; a gap between chips moves the point.
        let hit = [12, 16, 8, 20].lazy.compactMap { inset -> (XCUIElement, CGFloat)? in
            let x = frame.maxX - CGFloat(inset)
            return chips.first { $0.frame.minX < x && x < $0.frame.maxX }.map { ($0, x) }
        }.first
        guard let found = hit else { return XCTFail("no chip under the faded edge of \(frame)") }
        let (chip, x) = found
        let before = chip.value as? String ?? ""
        let after = ["Включено", "1"].contains(before) ? ["Выключено", "0"] : ["Включено", "1"]
        let f = chip.frame
        chip.tap(at: CGVector(dx: (x - f.minX) / f.width, dy: 0.5), .value(chip, in: after))
    }

    func testTheThemesFadeWhereTheyHaveMore() {
        app.buttons["settings"].tap(.shows(app.staticTexts["Настройки"]))
        let auto = app.shown(el("theme-auto"))
        // Every phone has more themes than room: the overflow is the case checked.
        let over = check("themes", first: auto, last: el("theme-custom"))
        if app.windows.firstMatch.frame.width < 600 { XCTAssertTrue(over, "the themes fit a phone") }
    }

    func testTheTabsOfTheReferenceFadeWhereTheyHaveMore() {
        let phrases = app.buttons["tab:3"]
        app.buttons["Грамматика"].tap(.shows(phrases))
        check("refTabs", first: app.buttons["tab:0"], last: phrases)
    }
}
