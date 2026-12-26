import XCTest

// «Буквами на экране» on the card, the counterpart of LetterTilesUiTest.kt and
// web/tests/ui/letter-tiles.test.mjs. Which tiles come is the matter of LetterTilesTests.
// "-uitest-tiles" turns the setting on.
final class LetterTilesUITests: XCTestCase {
    private var app: XCUIApplication!
    private let word = "пробудити"

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private func open(_ word: String = "пробудити", _ more: [String] = [], reset: Bool = true) {
        app.launchArguments = (reset ? fresh : ["-uitest", "-AppleLanguages", "(ru)"]) + ["-uitest-tiles", "-uitest-current", word] + more
        app.launch()
        XCTAssertTrue(rows.appears(within: uiWait), "no tiles for \(word)")
    }

    private struct Tile: Equatable {
        let id: String
        let name: String
        let frame: CGRect
        let enabled: Bool
        var text: String { String(name.prefix { $0 != "," && $0 != ":" }) }
        var tried: Bool { name.contains(": ") }
    }

    private var rows: XCUIElement { app.descendants(matching: .any)["letterTiles"].firstMatch }
    // An empty text is no element.
    private var built: XCUIElement { app.staticTexts["built"] }
    private var headword: XCUIElement { app.staticTexts["headword"] }
    private var verdict: XCUIElement { app.staticTexts["verdict"] }
    private func mark(_ id: String) -> XCUIElement { app.buttons[id].firstMatch }

    // The tiles of one moment, read at once.
    private func tiles() -> [Tile] {
        guard let tree = try? app.snapshot() else { return [] }
        var out: [Tile] = []
        func walk(_ s: XCUIElementSnapshot) {
            if s.identifier.hasPrefix("tile:") { out.append(Tile(id: s.identifier, name: s.label, frame: s.frame, enabled: s.isEnabled)) }
            for c in s.children { walk(c) }
        }
        walk(tree)
        return out
    }

    // A tile is no button for a moment after it has come.
    private func still() -> [Tile] {
        var now: [Tile] = []
        XCTAssertTrue(eventually { now = tiles(); return !now.isEmpty && now.allSatisfy(\.enabled) }, "the tiles do not come to rest: \(now)")
        return now
    }

    // Takes a tile the word goes on with after [line], or one it does not; the line after it.
    @discardableResult
    private func take(_ right: Bool, after line: String = "", of word: String = "пробудити", held: Bool = false) -> Tile {
        let rest = word.dropFirst(line.count)
        let now = still()
        guard let x = now.first(where: { !$0.tried && rest.hasPrefix($0.text) == right }) else {
            XCTFail("no tile, right \(right), for \(rest) among \(now)")
            return now[0]
        }
        let next = line + x.text
        app.buttons[x.id].tap(Effect(what: "\(x.name) to be taken or refused") { [self] in
            guard right else { return tiles().contains { $0.id == x.id && $0.tried } }
            return next == word && !held ? verdict.exists : built.exists && built.label == next
        })
        return x
    }

    private func finish(from line: String = "", of word: String = "пробудити") {
        var line = line
        while line != word { line += take(true, after: line, of: word).text }
    }

    func testTheSettingTurnsTheTilesOnAndOff() {
        app.launchArguments = fresh + ["-uitest-current", word]
        app.launch()
        XCTAssertTrue(app.firstScreen())
        func choose(_ label: String) {
            app.openSettingsRoot()
            app.enterSettings("learning")
            let mode = app.buttons["Перевод"].firstMatch
            if !mode.isSelected { mode.tap(.selected(mode)) }
            let value = app.buttons[label].firstMatch
            app.shown(value).tap(.selected(value))
            app.backToSettings()
            app.buttons["back"].firstMatch.tap(.shows(app.buttons["next"].firstMatch))
        }
        choose("Буквами на экране")
        XCTAssertTrue(rows.appears(within: uiWait))
        XCTAssertFalse(mark("markKnow").exists)
        XCTAssertFalse(app.buttons["Показать слово"].exists)
        choose("С клавиатуры")
        XCTAssertTrue(app.textFields["typedWord"].appears(within: uiWait))
        XCTAssertFalse(rows.exists)
        choose("Кнопками")
        XCTAssertTrue(app.buttons["Показать слово"].appears(within: uiWait))
        XCTAssertFalse(rows.exists)
    }

    func testTheWordWithoutAMistakeIsKnowAndOneTileChangesUnderTheFinger() {
        open()
        let before = still()
        let x = take(true)
        let after = tiles()
        XCTAssertFalse(after.contains { $0.id == x.id })
        XCTAssertTrue((1...2).contains(zip(before, after).filter { $0.id != $1.id }.count), "\(before) to \(after)")
        finish(from: x.text)
        XCTAssertEqual(verdict.label, "Верно")
        XCTAssertTrue(app.shown(mark("markKnow")).isSelected)
        XCTAssertTrue(tiles().isEmpty)
    }

    // One step back stands the word left: a second step on would leave another there.
    func testNextTappedTwiceAsTheLastTileLandsKeepsTheAnswerAndGoesOnByOneWord() {
        open(word, ["-uitest-held"])
        var line = ""
        while line != word { line += take(true, after: line, held: true).text }
        XCTAssertFalse(verdict.exists)
        app.buttons["next"].firstMatch.doubleTap()
        XCTAssertTrue(eventually { !built.exists || built.label != word }, "the word stays")
        XCTAssertFalse(verdict.exists)
        app.buttons["Предыдущее слово"].firstMatch.tap(.selected(mark("markKnow")))
    }

    func testOneWrongTileLeavesTheAnswerToTheUser() {
        open()
        let x = take(false)
        // The same tile again is no second mistake.
        app.buttons[x.id].tap(.stays(app.buttons[x.id]))
        finish()
        XCTAssertEqual(verdict.label, "Почти: одна ошибка")
        XCTAssertFalse(app.shown(mark("markKnow")).isSelected)
        XCTAssertFalse(mark("markDontKnow").isSelected)
        mark("markKnow").tap(.selected(mark("markKnow")))
    }

    func testTwoWrongTilesAndDontRememberAreDontKnow() {
        open()
        take(false)
        take(false)
        finish()
        XCTAssertEqual(verdict.label, "Ошибок: 2")
        XCTAssertTrue(app.shown(mark("markDontKnow")).isSelected)
        open()
        app.shown(app.buttons["giveUp"]).tap(.shows(headword))
        XCTAssertFalse(verdict.exists)
        XCTAssertTrue(app.shown(mark("markDontKnow")).isSelected)
    }

    func testTheTilesAreTheSameAfterARestartAndAnotherScreen() {
        open()
        let first = still().map(\.name)
        app.terminate()
        open(reset: false)
        XCTAssertEqual(still().map(\.name), first)
        take(false)
        let line = take(true).text
        let row = still().map(\.name)
        app.openSettingsRoot()
        XCTAssertTrue(eventually { !built.exists })
        app.buttons["back"].firstMatch.tap(.shows(built))
        XCTAssertEqual(built.label, line)
        XCTAssertEqual(still().map(\.name), row)
        // The mistake made before counts.
        finish(from: line)
        XCTAssertEqual(verdict.label, "Почти: одна ошибка")
    }

    func testVoiceOverHearsTheTwoLettersApart() {
        open("кућа")
        var seen: [Tile] = []
        var line = ""
        while line != "кућа" {
            seen += still()
            line += take(true, after: line, of: "кућа").text
        }
        XCTAssertTrue(seen.contains { $0.text.contains("ћ") })
        for x in seen {
            XCTAssertEqual(x.name.contains("мягкое ћ"), x.text.contains("ћ"), x.name)
            XCTAssertEqual(x.name.contains("твёрдое ч"), x.text.contains("ч"), x.name)
        }
    }

    // The word so far, the translation and all the tiles are seen without scrolling, on the
    // device of the run, with the letters of the card at their usual and largest size.
    func testTheTilesAreLargeAndInSight() {
        for size in [42, 72] {
            open(word, ["-uitest-wordsize", "\(size)"])
            let now = still()
            let window = app.windows.firstMatch.frame
            let small = size == 72 || window.height < 700
            XCTAssertEqual(now.count, small ? 6 : window.width < 480 ? 9 : 8, "\(size)")
            for x in now {
                XCTAssertTrue(x.frame.width >= 56 && x.frame.height >= 55.5 && window.contains(x.frame), "\(size): \(x)")
            }
            let top = now.map(\.frame.minY).min()!
            let meaning = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'разбудить'")).firstMatch
            for el in [app.buttons["giveUp"], meaning] {
                XCTAssertTrue(el.exists, "\(size): \(el)")
                XCTAssertLessThanOrEqual(el.frame.maxY, top, "\(size): \(el)")
            }
        }
    }
}
