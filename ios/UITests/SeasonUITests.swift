import XCTest

// The seasonal look on the card screen: by the day the app is given, off and on in the settings,
// and never over a text or a control, at the usual and the largest text size, light and dark.
// The counterpart of web/tests/ui/season.test.mjs and SeasonUiTest.kt. The UI tests run on a
// summer day; "-uitest-today" gives the app another.
final class SeasonUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private func launch(_ day: String?, _ extra: [String] = [], reset: Bool = true) {
        app.terminate()
        app.launchArguments = (reset ? fresh : ["-uitest", "-AppleLanguages", "(ru)"]) + (day.map { ["-uitest-today", $0] } ?? []) + extra
        app.launch()
        XCTAssertTrue(app.firstScreen())
    }

    private func parts(_ id: String) -> XCUIElementQuery { app.descendants(matching: .any).matching(identifier: id) }

    // The parts on the screen: the drift, the garland, the piles of snow on the chip of the words
    // and on the answers, and the snowflakes.
    private func look() -> [Int] { ["season.drift", "season.garland", "season.cap", "season.flake"].map { parts($0).count } }

    private let none = [0, 0, 0, 0], snow = [1, 0, 2, 3], garland = [1, 1, 2, 3]

    // The pile on the answers needs room over them: none while the notice on the statistics
    // lies right over them, and none with the answers off.
    private func piles() -> Int {
        app.descendants(matching: .any)["markDontKnow"].exists && !app.buttons["closeNotice"].exists ? 2 : 1
    }

    private func expect(_ want: [Int], _ what: String, file: StaticString = #filePath, line: UInt = #line) {
        let target = { want == self.none ? want : [want[0], want[1], self.piles(), want[3]] }
        XCTAssertTrue(eventually(want == none ? uiQuiet : uiWait) { look() == target() } || look() == target(), "\(what): \(look()), not \(target())", file: file, line: line)
    }

    func testTheLookFollowsTheDay() {
        for (day, want) in [("2026-11-30", none), ("2026-12-01", snow), ("2026-12-15", garland), ("2027-01-15", garland),
                            ("2027-01-16", snow), ("2028-02-29", snow), ("2027-03-01", none)] {
            launch(day)
            expect(want, day)
        }
    }

    func testTheTestsSeeNoSeasonUnlessTheyAskForOne() {
        launch(nil)
        expect(none, "a UI test with no day")
    }

    private func openSettings() {
        app.buttons["Настройки"].tap(.shows(app.staticTexts["Настройки"]))
        XCTAssertTrue(app.staticTexts["Настройки"].waitForExistence(timeout: uiWait))
    }

    private func back() { app.buttons["Назад"].firstMatch.tap(.shows(app.buttons["next"])) }

    private func reach(_ el: XCUIElement) -> XCUIElement {
        for up in [true, false] {
            for _ in 0..<12 {
                if el.exists && el.isHittable { return el }
                if up { app.swipeUp() } else { app.swipeDown() }
            }
        }
        return el
    }

    func testTheSettingTakesTheLookAwayAndBringsItBack() {
        launch("2026-12-20")
        expect(garland, "on by default")
        openSettings()
        // The label of a SwiftUI Toggle does not toggle it: the switch itself, at the right edge.
        let toggle = reach(app.switches["Сезонное оформление"].firstMatch)
        XCTAssertEqual(toggle.value as? String, "1")
        toggle.tap(at: CGVector(dx: 0.95, dy: 0.5), .value(toggle, in: ["0"]))
        back()
        expect(none, "turned off")
        // It stays off after a restart.
        launch("2026-12-20", reset: false)
        expect(none, "off after a restart")
        openSettings()
        let again = reach(app.switches["Сезонное оформление"].firstMatch)
        again.tap(at: CGVector(dx: 0.95, dy: 0.5), .value(again, in: ["1"]))
        back()
        expect(garland, "turned on again")
    }

    // Every text, icon and control on the screen, where it is seen: a text in a scroll view is cut
    // at its edges. Each against every part of the look, whose frame holds its outline, 1pt apart.
    // The one exception: a pile of snow lying on a button (the chip of the words) may touch its
    // top edge, and no more. Texts and icons keep the 1pt.
    private func overlaps() -> [String] {
        guard let tree = try? app.snapshot() else { return ["no snapshot"] }
        var shapes: [(String, CGRect)] = [], things: [(String, CGRect, Bool)] = []
        let kinds: [XCUIElement.ElementType] = [.staticText, .button, .switch, .image, .link, .textField]
        func walk(_ s: XCUIElementSnapshot, _ clip: CGRect) {
            let inner = s.elementType == .scrollView ? clip.intersection(s.frame) : clip
            if s.identifier == "season.icons" {
            } else if s.identifier.hasPrefix("season.") {
                shapes.append((s.identifier, s.frame))
            } else if kinds.contains(s.elementType) {
                let seen = s.frame.intersection(inner)
                if !seen.isNull && seen.width > 0 && seen.height > 0 { things.append(("\(s.elementType.rawValue) «\(s.label)» \(s.identifier)", seen, s.elementType == .button)) }
            }
            for c in s.children { walk(c, inner) }
        }
        walk(tree, tree.frame)
        XCTAssertGreaterThanOrEqual(shapes.count, 6, "the parts of the look")
        XCTAssertGreaterThan(things.count, 10, "texts and controls")
        var hits: [String] = []
        for (part, a) in shapes {
            for (what, b, button) in things {
                let lies = part == "season.cap" && button && abs(b.minY - a.maxY) <= 1 && a.minX >= b.minX && a.maxX <= b.maxX
                if lies ? a.maxY > b.minY + 1 : a.insetBy(dx: -1, dy: -1).intersects(b) { hits.append("\(part) \(a) over \(what) \(b)") }
            }
        }
        return hits
    }

    // The parts lie where they belong: the drift between the top bar and the word, a pile of snow
    // on the chip of the words and one on the answers, the snowflakes right of that one, all over
    // the buttons under the card. A screenshot of the day goes with the results, to look at.
    func testThePartsLieAroundTheCard() {
        launch("2026-12-20")
        let notice = app.buttons["closeNotice"]
        if notice.exists { notice.tap(.hides(notice)) }
        expect(garland, "the garland")
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "season-2026-12-20"
        shot.lifetime = .keepAlways
        add(shot)
        let frame = { (id: String) in self.parts(id).firstMatch.frame }
        let drift = frame("season.drift"), garland = frame("season.garland")
        let caps = parts("season.cap").allElementsBoundByIndex.map(\.frame).sorted { $0.minY < $1.minY }
        let flakes = parts("season.flake").allElementsBoundByIndex.map(\.frame)
        let bar = app.buttons["Настройки"].frame
        let word = app.staticTexts["headword"].exists ? app.staticTexts["headword"].frame : app.staticTexts["articleTitle"].frame
        let next = app.buttons["next"].frame
        XCTAssertGreaterThanOrEqual(drift.minY, bar.maxY, "drift \(drift) under the top bar \(bar)")
        XCTAssertLessThan(drift.maxY, word.minY, "drift \(drift) over the word \(word)")
        XCTAssertGreaterThan(drift.width, app.windows.firstMatch.frame.width / 2, "drift \(drift) along the card")
        // The garland hangs under the drift, its wire from the lumps on the drift's lower edge;
        // each frame may round to a pixel.
        XCTAssertGreaterThanOrEqual(garland.minY, drift.maxY - 1, "garland \(garland) under the drift \(drift)")
        XCTAssertLessThan(garland.minY, drift.maxY + 1, "garland \(garland) hung from the drift \(drift)")
        // The piles lie on the straight part of the top edges of the chip of the words and of the
        // answers (4pt above their buttons, a word's or an article's); both have round ends.
        let chip = app.buttons["deckChip"].frame, dontKnow = app.descendants(matching: .any)["markDontKnow"].firstMatch.frame
        XCTAssertEqual(caps.count, 2)
        XCTAssertEqual(caps[0].maxY, chip.minY, accuracy: 1, "pile \(caps[0]) on the chip \(chip)")
        XCTAssertTrue(caps[0].minX >= chip.minX + chip.height / 2 - 1 && caps[0].maxX <= chip.maxX - chip.height / 2 + 1, "pile \(caps[0]) on the straight edge of the chip \(chip)")
        XCTAssertGreaterThanOrEqual(caps[0].minY, app.windows.firstMatch.frame.minY, "pile \(caps[0]) on the screen")
        XCTAssertEqual(caps[1].maxY, dontKnow.minY - 4, accuracy: 1, "pile \(caps[1]) on the answers over \(dontKnow)")
        XCTAssertGreaterThan(caps[1].minY, word.maxY, "pile \(caps[1]) under the word \(word)")
        XCTAssertEqual(flakes.count, 3)
        for f in flakes {
            XCTAssertGreaterThan(f.minX, caps[1].maxX, "snowflake \(f) right of the pile \(caps[1])")
            XCTAssertTrue(f.maxY < dontKnow.minY && f.maxY < next.minY, "snowflake \(f) over the answers \(dontKnow)")
        }
    }

    // The build has the icons of the seasons, under the names the app asks for.
    func testTheBuildHasTheIconsOfTheSeasons() {
        launch(nil)
        let icons = app.descendants(matching: .any)["season.icons"]
        XCTAssertTrue(icons.waitForExistence(timeout: uiWait))
        XCTAssertEqual(icons.label, "AppIconGarland,AppIconSnow")
    }

    func testTheLookLiesOverNoTextAndNoControl() {
        for size in ["", "UICTContentSizeCategoryAccessibilityXXXL"] {
            for dark in [false, true] {
                launch("2026-12-20", size.isEmpty ? [] : ["-UIPreferredContentSizeCategoryName", size])
                if dark {
                    openSettings()
                    let night = app.shown(app.buttons["theme-Ноћ"])
                    night.tap(.selected(night))
                    back()
                }
                expect(garland, "\(size) dark \(dark)")
                for answers in [true, false] {
                    if !answers {
                        openSettings()
                        let marks = reach(app.switches["Кнопки «Не знаю / Знаю»"].firstMatch)
                        marks.tap(at: CGVector(dx: 0.95, dy: 0.5), .value(marks, in: ["0"]))
                        back()
                    }
                    XCTAssertEqual(overlaps(), [], "text size \(size.isEmpty ? "usual" : size), dark \(dark), answer buttons \(answers)")
                }
            }
        }
    }
}
