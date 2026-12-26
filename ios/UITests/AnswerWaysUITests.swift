import XCTest

// Several ways of answering, on the settings page and on the cards that take them in turn, the
// counterpart of AnswerWaysUiTest.kt. The rule itself is the matter of AnswerWaysTests.
// "-uitest-ways" turns the ways on.
final class AnswerWaysUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    // The card of a word, on a fresh install or after a restart of the app that keeps what it stored.
    private func open(_ word: String, _ ways: String, reset: Bool = true) {
        app.launchArguments = (reset ? fresh : ["-uitest", "-AppleLanguages", "(ru)"]) + ["-uitest-ways", ways, "-uitest-current", word]
        app.launch()
        // Not firstScreen(): these cards hide their word.
        XCTAssertTrue(app.buttons["next"].firstMatch.appears(within: uiLoad), "no card for \(word)")
    }

    private func restart(_ word: String, _ ways: String) {
        app.terminate()
        open(word, ways, reset: false)
    }

    private func any(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }

    // How the card on the screen is answered, "" for one that asks nothing.
    private var way: String {
        any("letterTiles").exists ? "tiles" : any("letterSnake").exists ? "snake" : app.textFields["typedWord"].exists ? "typing"
            : app.buttons["Показать слово"].exists ? "buttons" : ""
    }

    private func answers(_ expected: String, _ what: String = "", file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(eventually { self.way == expected }, "\(what): «\(way)», not «\(expected)»", file: file, line: line)
    }

    private func openWays() {
        app.openSettingsRoot()
        app.enterSettings("learning")
    }

    private func toTheCard() {
        app.backToSettings()
        app.buttons["back"].firstMatch.tap(.shows(app.buttons["next"].firstMatch))
    }

    // The turns outlive the app, and a phrase passes over the tiles.
    func testEachCardTakesTheNextWayThatSuitsIt() {
        let ways = "buttons,tiles,snake,typing"
        open("пробудити", ways)
        answers("buttons", "пробудити")
        for (word, way) in [("пријатељ", "tiles"), ("млеко", "snake"), ("кућа", "typing"), ("жена", "buttons"), ("бели лук", "snake"), ("књига", "tiles")] {
            restart(word, ways)
            answers(way, word)
        }
    }

    func testACardKeepsItsWayOverAnotherScreenATurnAndARestart() {
        open("пробудити", "tiles,typing")
        answers("tiles")
        openWays()
        toTheCard()
        answers("tiles", "after the settings")
        if UIDevice.current.userInterfaceIdiom == .pad {
            let device = XCUIDevice.shared, before = device.orientation
            defer { device.orientation = before }
            for side in [UIDeviceOrientation.landscapeLeft, .portrait] {
                device.orientation = side
                XCTAssertTrue(eventually { let f = self.app.windows.firstMatch.frame; return (f.width > f.height) == side.isLandscape })
                answers("tiles", "after a turn")
            }
        }
        restart("пробудити", "tiles,typing")
        answers("tiles", "after a restart")
        restart("кућа", "tiles,typing")
        answers("typing", "none of that was a turn")
    }

    func testAnArticleTakesNoTurn() {
        open("пробудити", "tiles,typing")
        answers("tiles")
        restart("note:zivotinje-zvuci", "tiles,typing")
        XCTAssertTrue(app.buttons["markKnow"].firstMatch.appears(within: uiWait))
        answers("", "an article")
        restart("кућа", "tiles,typing")
        answers("typing")
    }

    func testThePlatesGoOnAndOffAndTheLastOneStays() {
        open("пробудити", "buttons")
        openWays()
        let names = ["Кнопками", "Буквами на экране", "Змейкой из букв", "С клавиатуры"]
        let plates = names.map { app.buttons[$0].firstMatch }
        func on(_ expected: [Bool], line: UInt = #line) {
            _ = app.shown(plates[3])
            XCTAssertEqual(plates.map(\.isSelected), expected, line: line)
            // The only one on takes no tap.
            XCTAssertEqual(plates.map(\.isEnabled), expected.map { !$0 || expected.filter { $0 }.count > 1 }, line: line)
        }
        func note(_ text: String, line: UInt = #line) {
            XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", text)).firstMatch.exists, text, line: line)
        }
        on([true, false, false, false])
        note("Вспомните слово и откройте его кнопкой.")
        app.shown(plates[2]).tap(.turned(plates[2]))
        on([true, false, true, false])
        note("Карточки берут эти способы по очереди.")
        app.shown(plates[0]).tap(.turned(plates[0]))
        on([false, false, true, false])
        note("Проведите по буквам слова")
    }

    // The card on the screen is asked anew once its way is turned off.
    func testTurningItsWayOffGivesTheCardAnother() {
        open("пробудити", "tiles")
        answers("tiles")
        openWays()
        let typing = app.buttons["С клавиатуры"].firstMatch
        app.shown(typing).tap(.turned(typing))
        toTheCard()
        answers("tiles", "its way is still on")
        openWays()
        app.chooseWay("С клавиатуры")
        toTheCard()
        answers("typing")
    }
}
