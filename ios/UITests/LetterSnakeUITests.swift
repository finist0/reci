import XCTest

// The field of letters on the screen, on a card and in the exercises. A finger is a matter of
// places here: the pad behind the cells follows it, not the cells.
struct SnakeOnScreen {
    struct Cell: Equatable {
        let name: String
        let frame: CGRect
        let on: Bool
        var tried: Bool { name.contains(": ") }
        var text: String {
            let said = String(name.prefix { $0 != "," && $0 != ":" })
            return said == "Пробел" ? " " : said
        }
    }

    let app: XCUIApplication
    init(_ app: XCUIApplication) { self.app = app }

    // The cells of one moment, read at once.
    func cells() -> [Cell] {
        guard let tree = try? app.snapshot() else { return [] }
        var out: [(Int, Cell)] = []
        func walk(_ s: XCUIElementSnapshot) {
            if s.identifier.hasPrefix("cell:"), let i = Int(s.identifier.dropFirst(5)) { out.append((i, Cell(name: s.label, frame: s.frame, on: s.isSelected))) }
            for c in s.children { walk(c) }
        }
        walk(tree)
        return out.sorted { $0.0 < $1.0 }.map(\.1)
    }

    var columns: Int { Self.columns(cells()) }
    static func columns(_ cells: [Cell]) -> Int { Set(cells.map { $0.frame.minX.rounded() }).count }

    private func place(_ frame: CGRect) -> XCUICoordinate {
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: frame.midX, dy: frame.midY))
    }

    func tap(_ cell: Int) { place(cells()[cell].frame).tap() }

    // A drag goes straight, so a line with corners takes one for each side of it: the next goes on
    // from the last cell of the one before.
    func draw(_ way: [Int]) {
        let all = cells()
        var i = 0
        while i < way.count - 1 {
            var j = i + 1
            while j < way.count - 1 && way[j + 1] - way[j] == way[i + 1] - way[i] { j += 1 }
            place(all[way[i]].frame).press(forDuration: 0.1, thenDragTo: place(all[way[j]].frame), withVelocity: .slow, thenHoldForDuration: 0.1)
            i = j
        }
    }
}

// «Змейкой из букв» on the card, the counterpart of LetterSnakeUiTest.kt and
// web/tests/ui/letter-snake.test.mjs. What a line takes is the matter of LetterSnakeTests, the
// exercise that of DeckImportUITests. "-uitest-snake" turns the setting on.
final class LetterSnakeUITests: XCTestCase {
    private var app: XCUIApplication!
    private let word = "пробудити"

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private func open(_ shown: String = "пробудити", _ more: [String] = [], reset: Bool = true) {
        app.launchArguments = (reset ? fresh : ["-uitest", "-AppleLanguages", "(ru)"]) + ["-uitest-snake", "-uitest-current", shown] + more
        app.launch()
        XCTAssertTrue(eventually { !field.cells().isEmpty }, "no field for \(shown)")
    }

    private var field: SnakeOnScreen { SnakeOnScreen(app) }
    // An empty text is no element.
    private var built: XCUIElement { app.staticTexts["built"] }
    private var line: String { built.exists ? built.label : "" }
    private var verdict: XCUIElement { app.staticTexts["verdict"] }
    private func mark(_ id: String) -> XCUIElement { app.buttons[id].firstMatch }

    // The cells of the word in their order, and a wrong one beside a cell.
    private struct Way {
        let trail: [Int]
        let columns: Int
        let count: Int

        init(_ cells: [SnakeOnScreen.Cell], _ word: String) throws {
            let columns = SnakeOnScreen.columns(cells)
            func from(_ trail: [Int], _ rest: Substring) -> [Int]? {
                if rest.isEmpty { return trail }
                for i in Way.beside(trail[trail.count - 1], columns, cells.count) where !trail.contains(i) && rest.hasPrefix(cells[i].text) {
                    if let way = from(trail + [i], rest.dropFirst(cells[i].text.count)) { return way }
                }
                return nil
            }
            let start = try XCTUnwrap(cells.firstIndex { $0.name.contains("Начало слова") })
            trail = try XCTUnwrap(from([start], word.dropFirst(cells[start].text.count)), "\(word) in \(cells.map(\.text))")
            self.columns = columns
            count = cells.count
        }

        static func beside(_ a: Int, _ columns: Int, _ count: Int) -> [Int] {
            (0..<count).filter { abs($0 / columns - a / columns) + abs($0 % columns - a % columns) == 1 }
        }

        func wrong(_ k: Int) -> Int? { Way.beside(trail[k], columns, count).first { !trail.contains($0) } }
        var forks: [Int] { trail.indices.dropLast().filter { wrong($0) != nil } }
    }

    private func reads(_ text: String, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(eventually { self.line == text }, "«\(self.line)», not «\(text)»", file: file, line: line)
    }

    private func letters(_ n: Int) -> String { String(word.prefix(n)) }

    func testTheWordIsDrawnAndIsKnow() throws {
        open()
        XCTAssertTrue(app.staticTexts["Проведите по буквам"].exists)
        XCTAssertFalse(mark("markKnow").exists)
        let way = try Way(field.cells(), word)
        field.draw(Array(way.trail.prefix(3)))
        reads(letters(3))
        XCTAssertEqual(field.cells().filter(\.on).count, 3)
        field.draw(Array(way.trail.dropFirst(2)))
        XCTAssertTrue(verdict.appears(within: uiWait))
        XCTAssertEqual(verdict.label, "Верно")
        XCTAssertTrue(app.shown(mark("markKnow")).isSelected)
        XCTAssertTrue(field.cells().isEmpty)
    }

    // Draws the word with this many mistakes; it stays green until a button is pressed.
    private func drawHeld(mistakes: Int = 0) throws {
        open(word, ["-uitest-held"])
        let way = try Way(field.cells(), word)
        var at = 0
        for k in way.forks.prefix(mistakes) {
            if k == 0 { field.tap(way.trail[0]) } else { field.draw(Array(way.trail[at...k])) }
            reads(letters(k + 1))
            let bad = try XCTUnwrap(way.wrong(k))
            field.tap(bad)
            XCTAssertTrue(eventually { field.cells()[bad].tried }, "no mistake at \(bad)")
            at = k
        }
        field.draw(Array(way.trail.dropFirst(at)))
        reads(word)
        XCTAssertFalse(verdict.exists)
    }

    // One step back stands the word left, with its answer: a second step on would leave another there.
    private func assertLeft(_ answer: String) {
        XCTAssertTrue(eventually { self.line != word }, "the word stays")
        XCTAssertFalse(verdict.exists)
        app.buttons["Предыдущее слово"].firstMatch.tap(.selected(mark(answer)))
    }

    func testNextTappedTwiceInTheGreenKeepsTheAnswerAndGoesOnByOneWord() throws {
        try drawHeld()
        app.buttons["next"].firstMatch.doubleTap()
        assertLeft("markKnow")
    }

    func testNextInTheGreenAfterTwoMistakesGoesOnToo() throws {
        try drawHeld(mistakes: 2)
        app.buttons["next"].firstMatch.tap()
        assertLeft("markDontKnow")
    }

    func testNextTappedTwiceInTheGreenAfterOneMistakeOpensTheCardWhichStays() throws {
        try drawHeld(mistakes: 1)
        app.buttons["next"].firstMatch.doubleTap()
        XCTAssertTrue(verdict.appears(within: uiWait))
        XCTAssertFalse(eventually(uiQuiet) { !verdict.exists }, "the card went on")
        XCTAssertEqual(verdict.label, "Почти: одна ошибка")
        XCTAssertFalse(app.shown(mark("markKnow")).isSelected || mark("markDontKnow").isSelected)
    }

    // With no word before, the arrow has nowhere to go.
    func testTheArrowBackAndDontRememberInTheGreenOpenTheCardWithItsAnswer() throws {
        for button in ["Предыдущее слово", "giveUp"] {
            try drawHeld()
            app.buttons[button].firstMatch.tap(.shows(verdict))
            XCTAssertEqual(verdict.label, "Верно", button)
            XCTAssertTrue(app.shown(mark("markKnow")).isSelected, button)
        }
    }

    func testTapsAStartElsewhereAndTheWayBack() throws {
        open()
        let way = try Way(field.cells(), word)
        field.tap(way.trail[2])
        XCTAssertFalse(line != "" || field.cells().contains { $0.on || $0.tried }, "a line begun elsewhere takes nothing")
        for (k, c) in way.trail.prefix(3).enumerated() {
            field.tap(c)
            reads(letters(k + 1))
        }
        // A tap on the last cell takes it off, and so does a step back over the line.
        field.tap(way.trail[2])
        reads(letters(2))
        field.draw([way.trail[1], way.trail[0]])
        reads(letters(1))
        for c in way.trail.dropFirst() { field.tap(c) }
        XCTAssertTrue(verdict.appears(within: uiWait))
        XCTAssertEqual(verdict.label, "Верно")
    }

    func testOneWrongLetterLeavesTheAnswerToTheUserAndTwoAreDontKnow() throws {
        for mistakes in 1...2 {
            open()
            let way = try Way(field.cells(), word)
            var at = 0
            for k in way.forks.prefix(mistakes) {
                if k == 0 { field.tap(way.trail[0]) } else { field.draw(Array(way.trail[at...k])) }
                reads(letters(k + 1))
                let bad = try XCTUnwrap(way.wrong(k))
                field.tap(bad)
                XCTAssertTrue(eventually { field.cells()[bad].tried }, "no mistake at \(bad)")
                reads(letters(k + 1))
                at = k
            }
            field.draw(Array(way.trail.dropFirst(at)))
            XCTAssertTrue(verdict.appears(within: uiWait))
            XCTAssertEqual(verdict.label, mistakes == 1 ? "Почти: одна ошибка" : "Ошибок: 2")
            XCTAssertFalse(app.shown(mark("markKnow")).isSelected)
            XCTAssertEqual(mark("markDontKnow").isSelected, mistakes == 2)
        }
    }

    func testTheLineIsTheSameAfterAnotherScreenAndTheFieldAfterARestart() throws {
        open()
        let first = field.cells().map(\.name)
        let way = try Way(field.cells(), word)
        field.draw(Array(way.trail.prefix(3)))
        reads(letters(3))
        app.openSettingsRoot()
        XCTAssertTrue(eventually { !built.exists })
        app.buttons["back"].firstMatch.tap(.shows(built))
        reads(letters(3))
        XCTAssertEqual(field.cells().filter(\.on).count, 3)
        app.terminate()
        open(reset: false)
        XCTAssertEqual(field.cells().map(\.name), first)
    }

    // The space has a cell of its own, which VoiceOver names.
    func testAPhraseIsDrawnWithItsSpace() throws {
        let phrase = "код куће"
        open(phrase)
        let cells = field.cells()
        XCTAssertEqual(cells.filter { $0.text == " " }.count, 1, "no wrong cell is a space")
        field.draw(try Way(cells, phrase).trail)
        XCTAssertTrue(verdict.appears(within: uiWait))
        XCTAssertEqual(verdict.label, "Верно")
    }

    // The word so far, the translation and the whole field are seen without scrolling, on the
    // device of the run, with the letters of the card at their usual and largest size.
    func testTheFieldIsLargeAndInSight() {
        for (shown, means, size) in [(word, "разбудить", 42), (word, "разбудить", 72), ("ванредно стање", "чрезвычайное", 42), ("ванредно стање", "чрезвычайное", 72)] {
            open(shown, ["-uitest-wordsize", "\(size)"])
            // The notice of a fresh install stands between the card and the field.
            let notice = app.buttons["closeNotice"]
            notice.tap(.hides(notice))
            let cells = field.cells(), window = app.windows.firstMatch.frame
            for x in cells {
                XCTAssertTrue(x.frame.width >= 33.5 && abs(x.frame.width - x.frame.height) < 1, "\(size): \(x)")
                // Clear of the edges, where a drag is the way back.
                XCTAssertTrue(x.frame.minX >= 24 && x.frame.maxX <= window.maxX - 14 && x.frame.maxY <= window.maxY, "\(size): \(x)")
            }
            let top = cells.map(\.frame.minY).min()!
            // The card cuts its text off a little above the field.
            let card = app.scrollViews.containing(.button, identifier: "giveUp").firstMatch.frame
            let meaning = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", means)).firstMatch
            for el in [app.buttons["giveUp"], meaning] {
                XCTAssertTrue(el.exists, "\(size): \(el)")
                XCTAssertLessThanOrEqual(el.frame.maxY, top, "\(size): \(el)")
                XCTAssertLessThanOrEqual(el.frame.maxY, card.maxY, "\(size): \(el)")
            }
        }
    }
}
