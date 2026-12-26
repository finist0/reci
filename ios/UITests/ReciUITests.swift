import XCTest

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
    // looked for further down, then, from the end of the list, up. False if it never came into
    // view.
    // Each drag reads the screen from two snapshots, of the app and of the element: every
    // query costs about a second on a simulator of the CI, whatever it asks.
    @discardableResult
    func inList(_ el: XCUIElement, timeout: TimeInterval = uiWait) -> Bool {
        let list = collectionViews.firstMatch
        guard list.appears(within: timeout) else { return false }
        searchSettled()
        func first(_ type: XCUIElement.ElementType, _ s: XCUIElementSnapshot) -> XCUIElementSnapshot? {
            s.elementType == type ? s : s.children.lazy.compactMap { first(type, $0) }.first
        }
        // The top of the keyboard: the bar of its suggestions stands above the element Keyboard,
        // in the view of the input that holds both. A drag that starts on the bar moves nothing,
        // and a row under it takes no tap.
        func keyboardTop(_ tree: XCUIElementSnapshot) -> CGFloat? {
            guard let keyboard = first(.keyboard, tree) else { return nil }
            func tops(_ s: XCUIElementSnapshot) -> [CGFloat] {
                (["inputView", "SystemInputAssistantView"].contains(s.identifier) && !s.frame.isEmpty ? [s.frame.minY] : [])
                    + s.children.flatMap(tops)
            }
            return (tops(tree) + [keyboard.frame.minY]).min()
        }
        // The letters of the search lie over the top of its list: a row under them takes no tap, and
        // a drag that starts on them moves nothing.
        func lettersBottom(_ s: XCUIElementSnapshot) -> CGFloat? {
            s.identifier == "searchKeys" ? s.frame.maxY : s.children.lazy.compactMap(lettersBottom).first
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
            let top = max(frame.minY, lettersBottom(tree) ?? 0)
            let bottom = keyboardTop(tree).map { min(frame.maxY, $0) } ?? frame.maxY
            let found = (try? el.snapshot())?.frame
            if let f = found, f.minY >= top - 1 && f.maxY <= bottom + 1 { return true }
            // The list stood still: its end.
            let now = first(.cell, shot).map { "\($0.frame)" } ?? ""
            if now == last && found == nil { back.toggle() }
            last = now
            let up = found.map { $0.maxY > bottom } ?? !back
            let span = max(30, min(240, bottom - top - 40))
            let low = origin.withOffset(CGVector(dx: frame.midX, dy: top + 20 + span))
            let high = origin.withOffset(CGVector(dx: frame.midX, dy: top + 20))
            (up ? low : high).press(forDuration: 0.05, thenDragTo: up ? high : low, withVelocity: .slow, thenHoldForDuration: 0.2)
        }
        return false
    }

    // Opens a row of the search as a person does: the return key puts the keyboard away, and the
    // list is scrolled to the row. With the keyboard up a small phone may show no row at all, for
    // the headers of the list grow with the text size of the system.
    func openFound(_ row: XCUIElement, by query: String, _ effect: Effect, file: StaticString = #filePath, line: UInt = #line) {
        let field = textFields["searchField"]
        buttons["search"].tap(.shows(field), file: file, line: line)
        field.takeFocus(file: file, line: line)
        field.typeText(query)
        field.typeText("\n")
        XCTAssertTrue(inList(row), "no row \(query)", file: file, line: line)
        row.tap(effect, file: file, line: line)
    }

    // On iOS 18 a tap does not scroll a button of a row wider than the screen into view, and asking
    // whether such a button is hittable fails the test: bring it in by its frame instead.
    func shown(_ el: XCUIElement) -> XCUIElement {
        let screen = windows.firstMatch.frame
        // Not in the tree, moved between the two snapshots, or at a frame inside these scroll views and
        // forms.
        enum Seen { case gone, moving, at(CGRect, [CGRect]) }
        func look() -> (seen: Seen, tree: XCUIElementSnapshot?) {
            guard let tree = try? snapshot() else { return (.moving, nil) }
            guard let me = try? el.snapshot() else { return (.gone, tree) }
            guard let scrolls = me.scrolls(in: tree) else { return (.moving, tree) }
            return (.at(me.frame, scrolls.filter { !$0.isEmpty }), tree)
        }
        // On an iPad the screens stand in a column down the middle: drags outside it scroll nothing.
        // The widest scroll view the element is in spans it: the nearest one may be a narrower row
        // of the screen, and a scroll view of a screen pushed away may still be in the tree. With
        // the element not in the tree yet, the widest of all. They are read from one snapshot:
        // one by one, a scroll view gone between the count and its frame fails the test.
        func all(_ s: XCUIElementSnapshot) -> [CGRect] {
            (s.elementType == .scrollView ? [s.frame] : []) + s.children.flatMap(all)
        }
        func frames(_ s: XCUIElementSnapshot) -> [CGRect] { [s.frame] + s.children.flatMap(frames) }
        let first = look()
        var tree = first.tree
        var seen = first.seen
        var around = first.tree.map(all) ?? []
        if case let .at(_, scrolls) = seen { around = scrolls }
        func span(_ scrolls: [CGRect]) -> CGRect {
            let widest = scrolls.filter { !$0.isEmpty }.max { $0.width < $1.width }
            return widest.map { screen.intersection($0) } ?? screen
        }
        var column = span(around)
        // Once the element comes into the tree, its own scroll views tell the column: the widest of
        // all may be one inside a row, narrower than the element.
        func lookAgain() {
            (seen, tree) = look()
            if case let .at(_, scrolls) = seen { column = span(scrolls) }
        }
        let origin = coordinate(withNormalizedOffset: .zero)
        // Slow and held at the end, a drag moves the content by its own length and no further.
        func drag(at point: CGVector, by shift: CGVector) {
            let from = origin.withOffset(CGVector(dx: point.dx - shift.dx / 2, dy: point.dy - shift.dy / 2))
            from.press(forDuration: 0.1, thenDragTo: from.withOffset(shift), withVelocity: .slow, thenHoldForDuration: 0.3)
        }
        // Through the middle: a drag at the right edge grabs the scroll indicator the drag before left.
        var swipedAt: CGRect?
        var sent: TimeInterval = 0
        // A swipe carries the page on by its own speed. Where the room for the element is shorter
        // than that, it overshoots both ways, as on an iPhone SE: from the first turn on, the page
        // is dragged by just the distance that brings the element to the middle of the room.
        var lastUp: Bool?
        var turned = false
        // A form makes only the rows near the screen: an element not in the tree is looked for further
        // down, and up once a swipe moves nothing.
        var down = true
        var stood: [CGRect]?
        for _ in 0..<15 {
            if case .moving = seen {
                lookAgain()
                continue
            }
            var up = true
            var by: CGFloat?
            var middle = screen.midY
            if case let .at(f, scrolls) = seen {
                // Clear of the edges, or the tap drags it along the indicator; unmoved by a swipe
                // the app got, the page ended. A swipe whose moves never reached the app goes again.
                let room = scrolls + [screen.insetBy(dx: 0, dy: edgeMargin)]
                let top = room.map(\.minY).max() ?? screen.minY, bottom = room.map(\.maxY).min() ?? screen.maxY
                if f.minY >= top - 1 && f.maxY <= bottom + 1 { break }
                if f == swipedAt {
                    let log = touchLog() ?? ""
                    if !touchLost(log, since: sent) { break }
                    print("UI-RETRY: the moves of the swipe on \(self), sent at \(String(format: "%.2f", sent)), never reached the app: \(log)")
                }
                up = f.maxY > bottom + 1
                if let was = lastUp, was != up { turned = true }
                if turned { by = max(20, min((bottom - top) * 0.8, abs(f.midY - (top + bottom) / 2))) }
                // A drag that starts past the edge of a sheet moves nothing.
                if let by { middle = min(max(middle, top + by / 2), bottom - by / 2) }
                swipedAt = f
            } else {
                swipedAt = nil
                let now = tree.map(frames)
                if now == stood { down.toggle() }
                stood = now
                up = down
                // Not a swipe: at the top of a sheet that one would close it.
                if !up { by = screen.height * 0.3 }
            }
            sent = ProcessInfo.processInfo.systemUptime
            if let by {
                drag(at: CGVector(dx: column.midX, dy: middle), by: CGVector(dx: 0, dy: up ? -by : by))
            } else if up {
                swipeUp(velocity: .slow)
            } else {
                swipeDown(velocity: .slow)
            }
            lastUp = up
            lookAgain()
        }
        for _ in 0..<6 {
            if case .moving = seen {
                lookAgain()
                continue
            }
            guard case let .at(f, scrolls) = seen else { break }
            let room = scrolls + [screen]
            let left = room.map(\.minX).max() ?? screen.minX, right = room.map(\.maxX).min() ?? screen.maxX
            if f.minX >= max(left - 1, column.minX) && f.maxX <= min(right + 1, column.maxX) { break }
            // A row of wide pages goes back to the page it stood at after a drag of less than half of one.
            let step = f.width > column.width / 2 ? min(abs(f.midX - column.midX), column.width * 0.8) : column.width / 3
            drag(at: CGVector(dx: column.midX, dy: f.midY), by: CGVector(dx: (f.midX > column.midX ? -1 : 1) * step, dy: 0))
            lookAgain()
        }
        if case .moving = seen { lookAgain() }
        var whole = false
        if case let .at(f, scrolls) = seen {
            whole = (scrolls + [screen]).allSatisfy { $0.insetBy(dx: -1, dy: -1).contains(f) }
                && screen.contains(f) && column.minX <= f.minX && f.maxX <= column.maxX
        }
        XCTAssertTrue(whole, "\(el) is not on the screen")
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
        XCTAssertTrue(app.startFresh())
    }

    private var headword: String { app.staticTexts["headword"].label }

    func testTheReferenceListsThePhrasesWithTheirMeaning() {
        let phrases = app.buttons["tab:3"]
        app.buttons["Грамматика"].tap(.shows(phrases))
        XCTAssertTrue(phrases.appears(within: uiWait))
        app.shown(phrases).tap(.selected(phrases))
        let field = app.textFields["найти по слову или названию"]
        field.takeFocus()
        field.typeText("мачка ти")
        let tile = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'мачка ти је појела језик'")).firstMatch
        XCTAssertTrue(tile.appears(within: uiWait))
        XCTAssertTrue(tile.label.contains("Кошка язык съела"))
        // The card of the phrase, with its meaning; each Russian word of it is a link of its own.
        let head = app.staticTexts.matching(identifier: "headword").matching(NSPredicate(format: "label == 'ма́чка ти је по́јела је́зик'")).firstMatch
        tile.tap(.shows(head))
        for word in ["Кошка", "язык", "съела"] {
            let w = app.descendants(matching: .any).matching(identifier: "foreign-word").matching(NSPredicate(format: "label == %@", word)).firstMatch
            XCTAssertTrue(w.appears(within: uiWait), "no «\(word)» of the meaning on the card")
        }
    }

    func testSearchOffersTheSerbianLettersAKeyboardLacks() {
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        XCTAssertTrue(field.appears(within: uiWait))
        XCTAssertTrue(app.staticTexts["ћирилица"].exists)
        XCTAssertTrue(app.staticTexts["latinica"].exists)
        field.takeFocus()
        field.typeText("ку")
        app.buttons["letter:ћ"].tap(.value(field, in: ["кућ"]))
        field.typeText("а")
        XCTAssertEqual(field.value as? String, "кућа")
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'кућа'")).firstMatch.appears(within: uiWait))
        app.buttons["dir:ru"].tap(.selected(app.buttons["dir:ru"]))
        XCTAssertFalse(app.buttons["letter:ћ"].exists)
    }

    // The letters slide in from the right and away again; the results make room below them.
    func testTheLettersSlideAwayAndBackTheResultsMakingRoomBelowThem() {
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        XCTAssertTrue(field.appears(within: uiWait))
        XCTAssertTrue(app.buttons["dir:"].isSelected, "a fresh install looks both ways")
        let toggle = app.buttons["keysToggle"]
        let panel = app.element("searchKeys")
        XCTAssertEqual(toggle.label, "Скрыть буквы")
        XCTAssertEqual(toggle.value as? String, "Развёрнуто", "VoiceOver hears that the letters are out")
        assertSame(toggle.frame, CGRect(origin: toggle.frame.origin, size: CGSize(width: 44, height: 44)), "a 44pt target around the circle")
        XCTAssertTrue(panel.exists)
        field.takeFocus()
        field.typeText("ку")
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'ку'")).firstMatch
        XCTAssertTrue(row.appears(within: uiWait))
        let picker = app.buttons["dir:"]
        let fixed = [picker.frame, toggle.frame]
        let out = row.frame
        // The frame of the letters is that of their rows: the gap under the last row is left
        // out of it, though the results move up by it too.
        let height = panel.frame.height, top = panel.frame.minY
        XCTAssertGreaterThanOrEqual(out.minY, panel.frame.maxY, "the first result is below the letters")

        toggle.tap(.hides(panel))
        XCTAssertTrue(panel.waitForNonExistence(timeout: uiWait))
        XCTAssertFalse(app.buttons["letter:ћ"].exists, "hidden, no letter is left to tap or focus")
        XCTAssertEqual(toggle.label, "Показать буквы")
        XCTAssertEqual(toggle.value as? String, "Свёрнуто")
        assertSame(picker.frame, fixed[0], "the picker")
        assertSame(toggle.frame, fixed[1], "the letters icon")
        XCTAssertLessThanOrEqual(row.frame.minY, out.minY - height + 1, "the results move up by the height of the letters")
        XCTAssertGreaterThanOrEqual(row.frame.minY, top - 1, "and no higher than where the letters began")
        XCTAssertEqual(field.value(forKey: "hasKeyboardFocus") as? Bool, true, "the field keeps the keyboard")
        let screen = app.windows.firstMatch.frame
        XCTAssertTrue(toggle.frame.maxX <= screen.maxX && toggle.frame.minX >= picker.frame.maxX, "the icon keeps to the edge")

        toggle.tap(.shows(panel))
        XCTAssertTrue(panel.appears(within: uiWait))
        assertSame(picker.frame, fixed[0], "the picker")
        assertSame(toggle.frame, fixed[1], "the letters icon")
        XCTAssertEqual(row.frame.minY, out.minY, accuracy: 1)
        XCTAssertEqual(toggle.label, "Скрыть буквы")
        XCTAssertEqual(toggle.value as? String, "Развёрнуто")
        app.shown(app.buttons["letter:ћ"]).tap(.value(field, in: ["кућ"]))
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
    private func sectionsShown(timeout: TimeInterval = uiLoad, _ ok: (Set<String>) -> Bool) -> Bool {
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
        app.buttons["Поиск"].tap(.shows(field))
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
        field.takeFocus()
        field.typeText("предлог")
        XCTAssertTrue(app.staticTexts["section:sr:words"].appears(within: uiWait))
        // The deck searched along adds its hits. On a small phone the last sections are under the
        // keyboard, where the list makes no rows: the app names the sections in an element of
        // its own, and a slow phone may take a while.
        let want: Set<String> = ["sr:words", "ru:words", "ru:articles"]
        XCTAssertTrue(sectionsShown { want.isSubset(of: $0) }, "\(sectionIds())")
        turn(mark("kind:words"), on: false)
        XCTAssertTrue(sectionsShown { !$0.contains("sr:words") }, "\(sectionIds())")
        XCTAssertFalse(isOn(mark("kind:words")))
        turn(mark("kind:words"), on: true)
        app.buttons["dir:ru"].tap(.selected(app.buttons["dir:ru"]))
        XCTAssertTrue(app.buttons["dir:ru"].isSelected)
        // The Russian section was there before the tap: it is the Serbian one going that tells.
        XCTAssertTrue(eventually { !app.staticTexts["section:sr:words"].exists }, "\(sectionIds())")
        XCTAssertTrue(app.staticTexts["section:ru:words"].exists)
        XCTAssertFalse(app.buttons["keysToggle"].exists, "no letters for a Russian query")

        restart()
        app.buttons["Поиск"].tap(.shows(app.buttons["dir:ru"]))
        XCTAssertTrue(app.buttons["dir:ru"].isSelected)
    }

    // The switch of the text finds a word in notes too, after the cards it translates, which
    // come at once.
    func testTheTextFindsAWordInNotesToo() {
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        turn(mark("inText"), on: true)
        XCTAssertTrue(isOn(mark("inText")))
        field.takeFocus()
        field.typeText("подоконник")
        XCTAssertTrue(app.staticTexts["section:ru:words"].appears(within: uiWait))
        XCTAssertTrue(app.staticTexts["section:ru:articles"].appears(within: uiLoad))
    }

    // The index of the search is made again for the cards of another deck.
    func testASearchAfterAChangeOfTheDeckLooksInItsCards() {
        func hit(_ word: String) -> XCUIElement { app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch }
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        // A Russian query finds the Serbian card by its translation, with «Перевод».
        turn(mark("inText"), on: true)
        field.takeFocus()
        field.typeText("хотеть")
        XCTAssertTrue(hit("хтети").appears(within: uiWait))
        back(toTheCard)

        openSettings()
        reach(app.buttons["Учу"].firstMatch).tap(.shows(option("Русский")))
        XCTAssertTrue(option("Русский").appears(within: uiWait))
        option("Русский").tap(.hides(option("Русский")))
        app.enterSettings("about")
        let schools = app.buttons["Куда пойти учиться?"].firstMatch
        wait(for: [expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: schools)], timeout: uiLoad)
        app.backToSettings()
        back(toTheCard)
        XCTAssertTrue(app.buttons["Поиск"].appears(within: uiWait))
        app.buttons["Поиск"].tap(.shows(field))
        // By the headwords only: the Russian card is a headword of the new deck.
        turn(mark("inText"), on: false)
        XCTAssertFalse(isOn(mark("inText")))
        field.takeFocus()
        field.typeText("хотеть")
        XCTAssertTrue(hit("хотеть").appears(within: uiWait), "the Russian card of the new deck")
        XCTAssertFalse(hit("хтети").exists, "none of the deck before")
    }

    // The letters stay at the top while the results scroll under them; at the top of the list
    // nothing is under them.
    func testTheLettersStayOverTheResultsThatScrollUnderThem() {
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        field.takeFocus()
        field.typeText("к")
        let panel = app.element("searchKeys")
        XCTAssertTrue(panel.appears(within: uiWait))
        let first = app.cells.firstMatch
        XCTAssertTrue(first.appears(within: uiWait))
        let rest = panel.frame
        XCTAssertGreaterThanOrEqual(first.frame.minY, rest.maxY - 1, "at the top nothing is under the letters")

        app.collectionViews.firstMatch.swipeUp()
        assertSame(panel.frame, rest, "the letters stay where they were")
        XCTAssertTrue(eventually {
            self.app.cells.allElementsBoundByIndex.contains { $0.frame.minY < rest.maxY && $0.frame.maxY > rest.minY }
        }, "results pass under the letters")
        app.shown(app.buttons["letter:ћ"]).tap(.value(field, in: ["кћ"]))
    }

    func testTheFirstResultOpensWithTheLettersOutAndWithThemHidden() {
        for out in [true, false] {
            let field = app.textFields["searchField"]
            app.buttons["Поиск"].tap(.shows(field))
            XCTAssertTrue(field.appears(within: uiWait))
            if !out { app.buttons["keysToggle"].tap(.hides(app.element("searchKeys"))) }
            XCTAssertEqual(app.element("searchKeys").exists, out)
            field.takeFocus()
            field.typeText("кућа")
            let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'кућа'")).firstMatch
            XCTAssertTrue(row.appears(within: uiWait))
            XCTAssertTrue(row.isHittable, "the first result is whole on the screen")
            if out { XCTAssertGreaterThanOrEqual(row.frame.minY, app.element("searchKeys").frame.maxY) }
            row.tap(.hides(field))
            XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
            back(.shows(field))
            back(toTheCard)
            XCTAssertTrue(app.buttons["Поиск"].appears(within: uiWait))
        }
    }

    // Put away with Return, the keyboard stays away until the icon of the letters or the field is
    // tapped. A simulator with a keyboard of keys attached shows none: nothing to put away there.
    func testTheKeyboardPutAwayWithReturnStaysAwayTheNextTime() throws {
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        field.takeFocus()
        let keyboard = app.keyboards.firstMatch
        try XCTSkipUnless(keyboard.appears(within: uiWait) && keyboard.frame.height > 120, "no keyboard on the screen")
        field.typeText("\n")
        XCTAssertTrue(keyboard.waitForNonExistence(timeout: uiWait))
        back(toTheCard)
        app.buttons["Поиск"].tap(.shows(field))
        XCTAssertFalse(Effect.focus(field).holds(), "the search opens without the keyboard")
        app.buttons["letter:ћ"].tap(.value(field, in: ["ћ"]))
        XCTAssertFalse(Effect.focus(field).holds(), "a letter calls no keyboard")
        app.buttons["keysToggle"].tap(.focus(field))
        back(toTheCard)
        app.buttons["Поиск"].tap(.focus(field))
    }

    func testTheSearchIsAsLeftAfterARestart() {
        let toggle = app.buttons["keysToggle"]
        app.buttons["Поиск"].tap(.shows(toggle))
        XCTAssertTrue(toggle.appears(within: uiWait))
        toggle.tap(.hides(app.element("searchKeys")))
        XCTAssertTrue(app.element("searchKeys").waitForNonExistence(timeout: uiWait))
        app.buttons["dir:ru"].tap(.selected(app.buttons["dir:ru"]))
        XCTAssertFalse(toggle.exists, "no letters while Russian is looked for")

        restart()
        let russian = app.buttons["dir:ru"]
        app.buttons["Поиск"].tap(.shows(russian))
        XCTAssertTrue(russian.appears(within: uiWait))
        XCTAssertTrue(russian.isSelected)
        XCTAssertFalse(toggle.exists)
        XCTAssertFalse(app.buttons["letter:ћ"].exists)
        // The Serbian card comes by its translation, with «Перевод».
        turn(mark("inText"), on: true)
        let field = app.textFields["searchField"]
        field.takeFocus()
        field.typeText("кошка")
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'мачка'")).firstMatch.appears(within: uiWait))

        // Russian in between leaves the letters as they were.
        app.buttons["dir:"].tap(.selected(app.buttons["dir:"]))
        XCTAssertTrue(toggle.appears(within: uiWait))
        XCTAssertEqual(toggle.label, "Показать буквы")
        XCTAssertFalse(app.buttons["letter:ћ"].exists)
        toggle.tap(.shows(app.buttons["letter:ћ"]))
        XCTAssertTrue(app.buttons["letter:ћ"].appears(within: uiWait))

        restart()
        app.buttons["Поиск"].tap(.shows(app.buttons["letter:ћ"]))
        XCTAssertTrue(app.buttons["letter:ћ"].appears(within: uiWait))
        XCTAssertTrue(app.buttons["dir:"].isSelected)
        XCTAssertEqual(toggle.label, "Скрыть буквы")
    }

    // The clear button of a search field (SearchClearTest.kt, web/tests/ui/search-clear.test.mjs).
    private var clearButton: XCUIElement { app.buttons["clearSearch"] }

    // A 44pt target named for VoiceOver, at the end of the row of its field and inside the screen.
    // Whether the frame of the field takes in its padding is left open.
    private func checkClearButton(after field: XCUIElement) {
        XCTAssertTrue(clearButton.appears(within: uiWait), "no button with text in the field")
        XCTAssertEqual(clearButton.label, "Очистить")
        let b = clearButton.frame, f = field.frame
        assertSame(b, CGRect(origin: b.origin, size: CGSize(width: 44, height: 44)), "a 44pt target")
        XCTAssertTrue(f.minY <= b.midY && b.midY <= f.maxY, "the button is in the row of the field: \(b) \(f)")
        XCTAssertGreaterThan(b.midX, f.midX, "the button is at the end of the field")
        XCTAssertLessThanOrEqual(b.maxX, app.windows.firstMatch.frame.maxX)
    }

    // Emptied, a field shows its hint again and keeps the keyboard.
    private func checkCleared(_ field: XCUIElement) {
        XCTAssertTrue(clearButton.waitForNonExistence(timeout: uiWait), "the button stays with the field empty")
        XCTAssertEqual(field.value as? String, field.placeholderValue, "the field is empty")
        XCTAssertEqual(field.value(forKey: "hasKeyboardFocus") as? Bool, true, "the field keeps the keyboard")
    }

    func testTheSearchFieldIsClearedAndKeepsTheKeyboard() {
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        XCTAssertTrue(field.appears(within: uiWait))
        XCTAssertFalse(clearButton.exists, "an empty field has no button")
        field.takeFocus()
        field.typeText("ку")
        checkClearButton(after: field)
        let toggle = app.buttons["keysToggle"]
        XCTAssertFalse(clearButton.frame.intersects(toggle.frame), "the button does not cover the letters icon")
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'ку'")).firstMatch
        XCTAssertTrue(row.appears(within: uiWait))

        clearButton.tap(.hides(clearButton))
        checkCleared(field)
        XCTAssertFalse(row.exists, "no results, as before typing")
        XCTAssertEqual(toggle.label, "Скрыть буквы", "the letters stay out")
        app.shown(app.buttons["letter:ћ"]).tap(.value(field, in: ["ћ"]))
        XCTAssertEqual(field.value as? String, "ћ")
        XCTAssertTrue(clearButton.appears(within: uiWait))
    }

    func testTheFavouritesComeBackWholeAfterTheirSearchIsCleared() throws {
        let words = starWords(3)
        // The longest word, the least likely to be a part of another.
        let word = try XCTUnwrap(words.max { $0.count < $1.count })
        openFavourites(3)
        let field = app.textFields["найти в списке"]
        XCTAssertFalse(clearButton.exists, "an empty field has no button")
        field.takeFocus()
        field.typeText(plain(word))
        checkClearButton(after: field)
        for other in words where other != word {
            expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: row(other))
        }
        waitForExpectations(timeout: uiWait)

        clearButton.tap(.hides(clearButton))
        checkCleared(field)
        for w in words { XCTAssertTrue(row(w).appears(within: uiWait), "\(w) is not back") }
    }

    func testTheReferenceTabComesBackWholeAfterItsSearchIsCleared() throws {
        let phrases = app.buttons["tab:3"]
        app.buttons["Грамматика"].tap(.shows(phrases))
        XCTAssertTrue(phrases.appears(within: uiWait))
        app.shown(phrases).tap(.selected(phrases))
        let field = app.textFields["найти по слову или названию"]
        XCTAssertTrue(field.appears(within: uiWait))
        XCTAssertFalse(clearButton.exists, "an empty field has no button")
        // The first phrase of the tab: the first button of a scroll view below the field, taken
        // before the keyboard is up. The bar over an iPad's keyboard has buttons of its own.
        let first = app.scrollViews.buttons.allElementsBoundByIndex.first { $0.frame.minY > field.frame.maxY }
        let label = try XCTUnwrap(first?.label, "no phrase under the field")
        XCTAssertFalse(label.hasPrefix("мачка ти је појела језик"), "the first phrase is the one looked for")
        let firstTile = app.buttons.matching(NSPredicate(format: "label == %@", label)).firstMatch
        field.takeFocus()
        field.typeText("мачка ти")
        checkClearButton(after: field)
        let tile = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'мачка ти је појела језик'")).firstMatch
        XCTAssertTrue(tile.appears(within: uiWait))
        XCTAssertTrue(firstTile.waitForNonExistence(timeout: uiWait), "the query leaves the first phrase out")

        clearButton.tap(.hides(clearButton))
        checkCleared(field)
        XCTAssertTrue(firstTile.appears(within: uiWait), "the first phrase is back")
    }

    func testWordsWithACardReadAsLinksTheOthersAsSounds() {
        app.buttons["Грамматика"].tap(.shows(app.buttons["tab:2"]))
        XCTAssertTrue(app.buttons["tab:2"].appears(within: uiWait))
        app.buttons["tab:2"].tap(.selected(app.buttons["tab:2"]))
        let field = app.textFields["найти по слову или названию"]
        field.takeFocus()
        field.typeText("кошек")
        let tile = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Как называют кошек'")).firstMatch
        XCTAssertTrue(tile.appears(within: uiWait))
        // Seven words: five with a card of their own, two only to hear.
        let links = app.buttons.matching(NSPredicate(format: "label CONTAINS ' ›'"))
        tile.tap(.shows(links.firstMatch))
        XCTAssertTrue(links.firstMatch.appears(within: uiWait))
        XCTAssertEqual(links.count, 5)
    }

    func testTheTextOfACardCanBeCopiedAndItsLinksStillOpen() {
        app.buttons["Грамматика"].tap(.shows(app.buttons["tab:2"]))
        XCTAssertTrue(app.buttons["tab:2"].appears(within: uiWait))
        app.buttons["tab:2"].tap(.selected(app.buttons["tab:2"]))
        let field = app.textFields["найти по слову или названию"]
        field.takeFocus()
        field.typeText("кошек")
        let tile = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Как называют кошек'")).firstMatch
        XCTAssertTrue(tile.appears(within: uiWait))
        let title = app.staticTexts["articleTitle"]
        tile.tap(.shows(title))
        XCTAssertTrue(title.appears(within: uiWait))
        // The system's own Copy: a menu item or a button, depending on the iOS version.
        let systemCopy = app.descendants(matching: .any).matching(NSPredicate(format: "label IN %@", ["Скопировать", "Copy"])).firstMatch
        title.press(forDuration: 1.2, .shows(systemCopy))
        XCTAssertTrue(systemCopy.appears(within: uiWait), "the text cannot be selected")
        systemCopy.tap(.hides(systemCopy))
        let link = app.buttons.matching(NSPredicate(format: "label CONTAINS ' ›'")).firstMatch
        let copy = app.buttons["copy"]
        link.press(forDuration: 1.2, .shows(copy))
        XCTAssertTrue(copy.appears(within: uiWait))
        copy.tap(.hides(copy))
        XCTAssertTrue(title.appears(within: uiWait), "a long press opened the word")
        link.tap(.shows(app.staticTexts["headword"]))
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
    }

    func testANoteThatOnlyListsWordsGoesFromItsTitleStraightToTheWords() {
        app.buttons["Грамматика"].tap(.shows(app.buttons["tab:2"]))
        XCTAssertTrue(app.buttons["tab:2"].appears(within: uiWait))
        app.buttons["tab:2"].tap(.selected(app.buttons["tab:2"]))
        let field = app.textFields["найти по слову или названию"]
        field.takeFocus()
        field.typeText("спортзал")
        let tile = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'В спортзале'")).firstMatch
        XCTAssertTrue(tile.appears(within: uiWait))
        let title = app.staticTexts["articleTitle"]
        tile.tap(.shows(title))
        XCTAssertTrue(title.appears(within: uiWait))
        let words = app.staticTexts["СЛОВА"]
        XCTAssertTrue(words.exists)
        // One spacing of the stack between them: an empty text would add a second one.
        let gap = words.frame.minY - title.frame.maxY
        XCTAssertLessThan(gap, 20, "gap \(gap)")
    }

    func testAWordsOwnCardDoesNotLinkToItself() {
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        XCTAssertTrue(field.appears(within: uiWait))
        field.takeFocus()
        field.typeText("нарочито")
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'нар'")).firstMatch
        XCTAssertTrue(row.appears(within: uiWait))
        row.tap(.hides(field))
        // Its synonyms list the word itself: that chip only says it, with no arrow.
        let chip = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'нар' AND label CONTAINS ' ›'"))
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        XCTAssertEqual(chip.count, 0)
    }

    private func openSettings() {
        app.openSettingsRoot()
        XCTAssertTrue(app.staticTexts["Настройки"].appears(within: uiWait))
    }

    // «Назад», and what it brings back.
    private func back(_ effect: Effect) { app.buttons["Назад"].firstMatch.tap(effect) }

    // The card again: its button «Дальше» is on no other screen.
    private var toTheCard: Effect { .shows(app.buttons["next"]) }

    // «Дальше», and the card after it: another word, or an article.
    private func nextCard() { app.buttons["next"].tap(.nextCard(app)) }

    private func mark(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }

    // Turns a chip of the search on or off with a tap; it must be the other way before. The value
    // reads the new way a moment after the tap.
    private func turn(_ chip: XCUIElement, on: Bool) {
        XCTAssertEqual(isOn(app.shown(chip)), !on, "\(chip) before the tap")
        chip.tap(.value(chip, in: on ? ["Включено", "1"] : ["Выключено", "0"]))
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
            nextCard()
            left -= 1
        }
        XCTAssertTrue(marked(), "no word with stress marks in the first cards")
    }

    private var stressArticle: XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "кажется сдвинутым на следующий слог")).firstMatch
    }

    func testWithFullAccentuationATapOnTheWordOpensTheArticleOnTheMarks() {
        toAWordWithMarks()
        app.staticTexts["headword"].tap(.stays(app.staticTexts["headword"]))
        XCTAssertFalse(stressArticle.waitForExistence(timeout: uiQuiet), "nothing to explain with the place only")
        openSettings()
        reach(app.buttons["ку̏ћа"].firstMatch).tap(.selected(app.buttons["ку̏ћа"].firstMatch))
        back(toTheCard)
        app.staticTexts["headword"].tap(.shows(stressArticle))
        XCTAssertTrue(stressArticle.appears(within: uiWait))
        XCTAssertFalse(app.alerts["Знаки ударения"].exists)
    }

    func testTheKeyOfTheMarksCanBeTurnedOffWithFullAccentuationOnly() {
        toAWordWithMarks()
        let toggle = app.switches["Пояснять ударения по тапу на слово"].firstMatch
        openSettings()
        XCTAssertFalse(toggle.exists, "no switch with the stressed syllable only")
        reach(app.buttons["ку̏ћа"].firstMatch).tap(.shows(toggle))
        // The label of a SwiftUI Toggle does not toggle it, so tap the switch itself at the right edge.
        reach(toggle).tap(at: CGVector(dx: 0.95, dy: 0.5), .value(toggle, in: ["0"]))
        XCTAssertEqual(toggle.value as? String, "0")
        back(toTheCard)
        app.staticTexts["headword"].tap(.stays(app.staticTexts["headword"]))
        XCTAssertFalse(stressArticle.waitForExistence(timeout: uiQuiet), "the key is off")
        XCTAssertFalse(app.alerts["Знаки ударения"].exists, "no short key either")
        openSettings()
        reach(app.buttons["кућа"].firstMatch).tap(.hides(toggle))
        XCTAssertFalse(toggle.waitForExistence(timeout: uiQuiet), "no switch without marks")
    }

    // A deck without a reference has the short key of the marks instead of the article.
    func testWithoutTheReferenceATapOnTheWordShowsAShortKey() {
        app.terminate()
        app.launchArguments = ["-uitest-reset", "-AppleLanguages", "(en)", "-uitest-noref"]
        app.launch()
        XCTAssertTrue(app.firstScreen())
        toAWordWithMarks()
        app.buttons["Settings"].tap(.shows(app.staticTexts["Settings"]))
        XCTAssertTrue(app.staticTexts["Settings"].appears(within: uiWait))
        reach(app.buttons["ку̏ћа"].firstMatch).tap(.selected(app.buttons["ку̏ћа"].firstMatch))
        app.buttons["Back"].firstMatch.tap(toTheCard)
        let key = app.alerts["Stress marks"]
        app.staticTexts["headword"].tap(.shows(key))
        XCTAssertTrue(key.appears(within: uiWait))
        XCTAssertTrue(key.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "long unstressed vowel")).count > 0)
        XCTAssertEqual(key.buttons.count, 1)
        key.buttons["Got it"].tap(.hides(key))
        XCTAssertFalse(key.waitForExistence(timeout: uiQuiet))
    }

    func testNextShowsAnotherWord() {
        let first = headword
        nextCard()
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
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
        nextCard()
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        XCTAssertNotEqual(headword, first)
    }

    // A tap stars the card, a hold opens the list of starred cards; the card tour tells of both.
    func testTheStarStarsTheCardAndAHoldOpensTheFavourites() {
        let star = app.descendants(matching: .any)["favStar"]
        star.tap(.turned(star))
        XCTAssertTrue(star.isSelected, "the star says the card is starred")
        star.press(forDuration: 1.0, .shows(app.staticTexts["Избранное · 1"]))
        XCTAssertTrue(app.staticTexts["Избранное · 1"].appears(within: uiWait))
        let learn = app.buttons["learnFav"]
        XCTAssertTrue(learn.exists)
        learn.tap(.shows(star))
        XCTAssertTrue(star.appears(within: uiWait))
        star.tap(.turned(star))
        XCTAssertFalse(star.isSelected, "the star says the card is not starred")
        star.press(forDuration: 1.0, .shows(app.staticTexts["Избранное · 0"]))
        XCTAssertTrue(app.staticTexts["Избранное · 0"].appears(within: uiWait))
        XCTAssertEqual(app.buttons["learnFav"].label, "Вернуть прежние слова", "nothing to learn in an empty list, but the way back")
    }

    // Stars the card on screen and the next ones; the headwords of the `n` words starred.
    private func starWords(_ n: Int) -> [String] {
        let star = app.descendants(matching: .any)["favStar"]
        var words: [String] = []
        for _ in 0..<12 where words.count < n {
            if app.staticTexts["headword"].appears(within: uiWait) && !words.contains(headword) {
                words.append(headword)
                star.tap(.selected(star))
            }
            nextCard()
        }
        XCTAssertEqual(words.count, n)
        return words
    }

    private func openFavourites(_ count: Int) {
        app.descendants(matching: .any)["favStar"].press(forDuration: 1.0, .shows(app.staticTexts["Избранное · \(count)"]))
        XCTAssertTrue(app.staticTexts["Избранное · \(count)"].appears(within: uiWait))
    }

    // The row of a word in the list of starred cards and its star.
    private func row(_ word: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch
    }

    // The star on the level of the row; the rows do not move while the list is open.
    private func rowStar(_ word: String) throws -> XCUIElement {
        let r = row(word)
        XCTAssertTrue(r.appears(within: uiWait), "no row of \(word)")
        let stars = app.buttons.matching(identifier: "rowStar").allElementsBoundByIndex
        return try XCTUnwrap(stars.first { abs($0.frame.midY - r.frame.midY) < r.frame.height / 2 }, "no star at \(word)")
    }

    // The tick on the level of the row, as the star.
    private func rowTick(_ word: String) throws -> XCUIElement {
        let r = row(word)
        XCTAssertTrue(r.appears(within: uiWait), "no row of \(word)")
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
        tick.tap(.selected(tick))
        expectation(for: NSPredicate(format: "isSelected == true"), evaluatedWith: tick)
        waitForExpectations(timeout: uiWait)
        XCTAssertFalse(try rowTick(words[1]).isSelected)
        XCTAssertTrue(app.staticTexts["Избранное · 2"].exists, "a tick unstars nothing")
        tick.tap(Effect(what: "\(tick) to be unselected") { !tick.isSelected })
        expectation(for: NSPredicate(format: "isSelected == false"), evaluatedWith: tick)
        waitForExpectations(timeout: uiWait)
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
        star.tap(.shows(app.staticTexts["Избранное · 2"]))
        XCTAssertTrue(row(words[1]).exists)
        XCTAssertFalse(star.isSelected)
        XCTAssertTrue(try rowStar(words[0]).isSelected)
        XCTAssertTrue(try rowStar(words[2]).isSelected)

        star.tap(.shows(app.staticTexts["Избранное · 3"]))
        XCTAssertTrue(app.staticTexts["Избранное · 3"].appears(within: uiWait))
        XCTAssertTrue(star.isSelected)

        star.tap(.shows(app.staticTexts["Избранное · 2"]))
        XCTAssertTrue(app.staticTexts["Избранное · 2"].appears(within: uiWait))
        app.buttons["back"].tap(toTheCard)
        openFavourites(2)
        XCTAssertFalse(row(words[1]).exists)
        XCTAssertTrue(row(words[0]).exists)
        XCTAssertTrue(row(words[2]).exists)
    }

    func testARowTapStillOpensTheWordAndTheWayBackKeepsTheHollowStar() throws {
        let words = starWords(2)
        openFavourites(2)
        try rowStar(words[1]).tap(.shows(app.staticTexts["Избранное · 1"]))
        XCTAssertTrue(app.staticTexts["Избранное · 1"].appears(within: uiWait))
        row(words[0]).tap(.hides(app.staticTexts["Избранное · 1"]))
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        XCTAssertEqual(headword, words[0])
        XCTAssertFalse(app.staticTexts["Избранное · 1"].exists)
        app.buttons["back"].tap(.shows(app.staticTexts["Избранное · 1"]))
        XCTAssertTrue(app.staticTexts["Избранное · 1"].appears(within: uiWait))
        XCTAssertFalse(try rowStar(words[1]).isSelected)

        row(words[1]).tap(.hides(app.staticTexts["Избранное · 1"]))
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        XCTAssertEqual(headword, words[1])
        // The star of the learning card, with its hold.
        let star = app.descendants(matching: .any)["favStar"]
        XCTAssertFalse(star.isSelected)
        star.tap(.selected(star))
        star.press(forDuration: 1.0, .shows(app.staticTexts["Избранное · 2"]))
        XCTAssertTrue(try rowStar(words[1]).isSelected)
    }

    // A word as it is typed, without the stress marks.
    private func plain(_ word: String) -> String {
        String(String.UnicodeScalarView(word.decomposedStringWithCanonicalMapping.unicodeScalars.filter { !(0x300...0x36F).contains($0.value) }))
    }

    func testClearTakesTheStarsOffTheCardsFoundAfterAQuestion() throws {
        let words = starWords(3)
        // The longest word, the least likely to be a part of another.
        let word = try XCTUnwrap(words.max { $0.count < $1.count })
        openFavourites(3)
        let clear = app.buttons["clearFav"], ask = app.alerts.firstMatch
        func answer(_ question: String, _ button: String, _ effect: Effect) {
            app.shown(clear).tap(.shows(ask))
            XCTAssertEqual(ask.label, question)
            XCTAssertTrue(ask.staticTexts["Прогресс останется."].exists)
            ask.buttons[button].tap(effect)
            XCTAssertTrue(eventually { !ask.exists })
        }
        let at = app.shown(clear).frame
        for w in words where row(w).exists { XCTAssertGreaterThanOrEqual(at.minY, row(w).frame.maxY - 1, w) }
        XCTAssertLessThanOrEqual(at.maxY, app.buttons["learnFav"].frame.minY)
        answer("Убрать из избранного 3 карточки?", "Отмена", .hides(ask))
        XCTAssertTrue(app.staticTexts["Избранное · 3"].exists)

        let field = app.textFields["найти в списке"]
        field.takeFocus()
        field.typeText(plain(word))
        XCTAssertTrue(eventually { words.allSatisfy { $0 == word || !self.row($0).exists } })
        answer("Убрать из избранного 1 карточку?", "Очистить", .shows(app.staticTexts["Избранное · 2"]))
        XCTAssertFalse(row(word).exists, "the row goes at once")
        XCTAssertFalse(clear.exists, "no starred card is found")
        app.buttons["clearSearch"].tap(.shows(clear))
        XCTAssertFalse(row(word).exists)
        for other in words where other != word { XCTAssertTrue(try rowStar(other).isSelected, other) }
        // The return key puts the keyboard away: on a small phone it leaves no room for the button.
        field.typeText("\n")
        answer("Убрать из избранного 2 карточки?", "Очистить", .shows(app.staticTexts["Избранное · 0"]))
        XCTAssertEqual(app.buttons.matching(identifier: "rowStar").count, 0)
        XCTAssertFalse(clear.exists)
        XCTAssertFalse(app.buttons["learnFav"].exists)
    }

    func testTheSearchOfTheFavouritesFindsAnUnstarredRow() throws {
        let words = starWords(3)
        // The longest word, the least likely to be a part of another.
        let word = try XCTUnwrap(words.max { $0.count < $1.count })
        openFavourites(3)
        try rowStar(word).tap(.shows(app.staticTexts["Избранное · 2"]))
        XCTAssertTrue(app.staticTexts["Избранное · 2"].appears(within: uiWait))
        let field = app.textFields["найти в списке"]
        field.takeFocus()
        field.typeText(plain(word))
        XCTAssertFalse(try rowStar(word).isSelected)
        for other in words where other != word {
            expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: row(other))
        }
        waitForExpectations(timeout: uiWait)
    }

    func testOtherWordListsHaveNoStars() {
        _ = starWords(1)
        openSettings()
        let list = app.buttons["Список слов"].firstMatch
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Что учим'")).firstMatch.tap(.shows(list))
        XCTAssertTrue(list.appears(within: uiWait))
        list.tap(.shows(app.textFields["найти в списке"]))
        XCTAssertTrue(app.textFields["найти в списке"].appears(within: uiWait))
        XCTAssertEqual(app.buttons.matching(identifier: "rowStar").count, 0)
    }

    func testWithEveryStarOffTheRowsStayAndThereIsNothingToLearn() throws {
        let words = starWords(2)
        openFavourites(2)
        for (i, w) in words.enumerated() { try rowStar(w).tap(.shows(app.staticTexts["Избранное · \(words.count - i - 1)"])) }
        XCTAssertTrue(app.staticTexts["Избранное · 0"].appears(within: uiWait))
        for w in words {
            XCTAssertTrue(row(w).exists)
            XCTAssertFalse(try rowStar(w).isSelected)
        }
        XCTAssertFalse(app.buttons["learnFav"].exists)
        try rowStar(words[0]).tap(.shows(app.staticTexts["Избранное · 1"]))
        XCTAssertTrue(app.staticTexts["Избранное · 1"].appears(within: uiWait))
        XCTAssertTrue(app.buttons["learnFav"].exists)
    }

    func testLearnOnlyTheseSkipsTheWordUnstarredInTheList() throws {
        let words = starWords(3)
        openFavourites(3)
        try rowStar(words[1]).tap(.shows(app.staticTexts["Избранное · 2"]))
        XCTAssertTrue(app.staticTexts["Избранное · 2"].appears(within: uiWait))
        app.buttons["learnFav"].tap(toTheCard)
        var seen = Set<String>()
        for _ in 0..<6 {
            XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
            seen.insert(headword)
            app.buttons["next"].tap(.unseen("the next of the two cards learned, or the same one again"))
        }
        XCTAssertEqual(seen, [words[0], words[2]])
    }

    // The sets themselves are checked by ReciCore's LearningScenariosTests and FavPairsTests.
    func testLearnOnlyTheseTurnsIntoTheWayBackAfterARestartToo() {
        _ = starWords(1)
        let chip = app.buttons["deckChip"]
        XCTAssertFalse(chip.label.hasPrefix("Избранное"), chip.label)
        openFavourites(1)
        XCTAssertEqual(app.buttons["learnFav"].label, "Учить только их")
        app.buttons["learnFav"].tap(toTheCard)
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        XCTAssertTrue(chip.label.hasPrefix("Избранное"), chip.label)
        restart()
        openFavourites(1)
        XCTAssertEqual(app.buttons["learnFav"].label, "Вернуть прежние слова")
        app.buttons["learnFav"].tap(toTheCard)
        XCTAssertTrue(chip.appears(within: uiWait))
        XCTAssertFalse(chip.label.hasPrefix("Избранное"), chip.label)
    }

    func testTheEmptyCardScreenOffersTheWayBackWhenNoFavouriteIsLeft() {
        _ = starWords(1)
        openFavourites(1)
        app.buttons["learnFav"].tap(toTheCard)
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        let star = app.descendants(matching: .any)["favStar"]
        star.tap(.turned(star))
        let back = app.buttons["favBack"]
        app.buttons["next"].tap(.shows(back))
        XCTAssertTrue(back.appears(within: uiWait))
        back.tap(.hides(back))
        let chip = app.buttons["deckChip"]
        XCTAssertFalse(chip.label.hasPrefix("Избранное"), chip.label)
    }

    func testTheFlagComesAfterTheTextAndTheStarScrollsAway() {
        let flag = app.buttons["Сообщить об ошибке"].firstMatch, star = app.buttons["Избранное"].firstMatch
        XCTAssertTrue(star.isHittable)
        if !flag.isHittable {
            reach(flag)
            XCTAssertTrue(flag.isHittable)
            XCTAssertFalse(star.isHittable)
        }
        flag.tap(.shows(app.navigationBars["Что не так?"]))
    }

    func testArticleButtonsKeepTheirFullNamesForVoiceOver() {
        for _ in 0..<6 {
            if app.staticTexts["articleTitle"].exists { break }
            nextCard()
        }
        XCTAssertTrue(app.staticTexts["articleTitle"].appears(within: uiWait), "no article in the first cards")
        XCTAssertEqual(mark("markDontKnow").label, "Перечитать позже")
        XCTAssertEqual(mark("markKnow").label, "Не показывать")
    }

    func testLongPressOnKnowShowsToastAndMovesOn() {
        let first = headword
        // The toast stays longer in the UI tests than the 2.5 s a slow simulator may take to look.
        let toast = app.descendants(matching: .any)["learnedToast"].firstMatch
        mark("markKnow").press(forDuration: 1.0, .shows(toast))
        XCTAssertTrue(app.windows.firstMatch.frame.contains(toast.frame), "\(toast) at \(toast.frame) is not all in the window")
        XCTAssertNotEqual(headword, first)
        let word = app.staticTexts["headword"]
        app.buttons["Предыдущее слово"].tap(Effect(what: "the card before") { word.exists && word.label == first })
        XCTAssertEqual(headword, first)
    }

    // VoiceOver hears what is chosen to learn: a level and a topic say whether they are, and one
    // order of three.
    func testWhatToLearnSaysWhatIsChosen() {
        openSettings()
        let level = app.descendants(matching: .any)["L2"].firstMatch
        let topic = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'T:'")).firstMatch
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Что учим'")).firstMatch.tap(.shows(level))
        for el in [level, topic] {
            let before = reach(el).isSelected
            el.tap(.turned(el))
            el.tap(.turned(el))
            XCTAssertEqual(el.isSelected, before, "\(el)")
        }
        let orders = ["По частоте", "Вперемешку", "По алфавиту"].map { app.buttons[$0].firstMatch }
        let chosen = orders.filter { reach($0).isSelected }
        XCTAssertEqual(chosen.count, 1, "one order chosen")
        let other = orders.first { !$0.isSelected }!
        other.tap(.selected(other))
        XCTAssertFalse(chosen.first?.isSelected ?? true, "the order chosen before")
    }

    // VoiceOver gets the holds as named actions; the gestures themselves must keep working.
    func testAHoldOnATopicStillOpensItsList() {
        openSettings()
        let topic = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH 'T:'")).firstMatch
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Что учим'")).firstMatch.tap(.shows(topic))
        XCTAssertTrue(topic.appears(within: uiWait))
        reach(topic).press(forDuration: 1.0, .shows(app.textFields["найти в списке"]))
        XCTAssertTrue(app.textFields["найти в списке"].appears(within: uiWait))
    }

    func testSettingsPagesFollowTheSharedLayout() throws {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "settings-layout", withExtension: "json"))
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: [Any]])
        app.openSettingsRoot()
        let accents = app.shown(app.buttons["ку̏ћа"].firstMatch)
        accents.tap(.selected(accents))
        let pages = ["Мой прогресс": "progress", "Карточки и обучение": "learning", "Тема": "themes", "Данные и прогресс": "data",
                     "Обратная связь": "feedback", "Экран блокировки и разрешения": "lock", "О приложении": "about"]
        for title in ["Слов в работе одновременно", "Сбросить прогресс", "Анонимная статистика"] {
            XCTAssertFalse(app.descendants(matching: .any)[title].firstMatch.exists, title)
        }
        app.enterSettings("themes")
        app.chooseThemeTile(app.buttons["theme-winter-fir"])
        app.backToSettings()
        func checkLayout(_ context: Set<String>) throws {
            for (screen, rows) in fixture {
                if screen == "Помочь автору" { continue }
                if screen != "Настройки" { app.enterSettings(try XCTUnwrap(pages[screen])) }
                func assertRows(_ state: Set<String>) throws {
                    let expected = try rows.compactMap { row -> String? in
                        if let common = row as? String { return common }
                        let entry = try XCTUnwrap(row as? [String: Any])
                        if let platforms = entry["platforms"] as? [String], !platforms.contains("ios") { return nil }
                        if let condition = entry["when"] as? String, !state.contains(condition) { return nil }
                        return try XCTUnwrap(entry["title"] as? String)
                    }
                    // Not a query: it lists a row within another one after all the rows of the page.
                    func named(_ s: XCUIElementSnapshot) -> [String] {
                        (s.identifier.hasPrefix("row:") ? [String(s.identifier.dropFirst(4))] : []) + s.children.flatMap(named)
                    }
                    let actual = named(try app.scrollViews["settingsPage-" + (pages[screen] ?? "root")].snapshot())
                    XCTAssertEqual(actual, expected, screen)
                }
                try assertRows(context)
                if screen == "Тема", context.contains("selectedWinterPage") {
                    let slider = app.sliders["glassBlur"]
                    app.shown(app.buttons["Изменить"]).tap(.shows(slider))
                    try assertRows(context.subtracting(["selectedWinterPage"]).union(["editorOpen"]))
                    app.shown(app.buttons["applyTheme"]).tap(.hides(slider))
                    try assertRows(context)
                }
                if screen == "Обратная связь" {
                    app.shown(app.buttons["helpTheAuthor"]).tap(.shows(app.navigationBars["Помочь автору"]))
                    let actions = app.descendants(matching: .any)["authorActions"].firstMatch.buttons.allElementsBoundByIndex
                    XCTAssertEqual(actions.map { $0.identifier == "star" ? "Поставить звезду на GitHub" : $0.label },
                                   fixture["Помочь автору"]?.compactMap { $0 as? String })
                    app.buttons["Закрыть"].tap(.hides(app.navigationBars["Помочь автору"]))
                }
                if screen == "Мой прогресс" {
                    let known = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Выучено' AND label ENDSWITH '0'")).firstMatch
                    XCTAssertTrue(known.exists, "VoiceOver reads a number with its name")
                }
                if screen == "Экран блокировки и разрешения" {
                    XCTAssertTrue(app.buttons["Виджеты"].exists)
                    XCTAssertTrue(app.buttons["Обои"].exists)
                }
                if screen != "Настройки" {
                    app.backToSettings()
                    XCTAssertTrue(app.buttons["Поделиться"].exists)
                }
            }
        }
        try checkLayout(["hasSerbian", "learningSerbian", "fullSerbianAccents", "selectedWinterPage"])
        app.enterSettings("themes")
        app.chooseThemeTile(app.buttons["theme-auto"])
        app.backToSettings()
        let plain = app.shown(app.buttons["кућа"].firstMatch)
        plain.tap(.selected(plain))
        try checkLayout(["hasSerbian", "learningSerbian"])
        app.shown(accents).tap(.selected(accents))
        func switchPair(_ picker: String, to optionTitle: String, native: String) {
            let learnedPicker = app.buttons["Учу"].firstMatch
            let nativePicker = app.buttons["Перевод на"].firstMatch
            func published() -> Bool {
                learnedPicker.label.hasSuffix("Русский") && nativePicker.label.hasSuffix(native)
            }
            // A closed menu on the old deck must not satisfy this condition.
            XCTAssertFalse(published())
            let choice = option(optionTitle)
            reach(app.buttons[picker].firstMatch).tap(.shows(choice))
            choice.tap(.hides(choice))
            XCTAssertTrue(eventually(uiLoad, published), "Expected Russian with translations into " + native)
        }
        switchPair("Учу", to: "Русский", native: "Сербский")
        try checkLayout(["hasSerbian"])
        switchPair("Перевод на", to: "Английский", native: "Английский")
        try checkLayout([])
    }

    func testASwipeOverTheWinterThemesChoosesNoneAndATapOnAPaletteChoosesAtOnce() {
        openSettings()
        app.enterSettings("themes")
        let auto = app.buttons["theme-auto"], first = app.buttons["theme-winter-snow"]
        app.chooseThemeTile(auto)
        let left = app.shown(first).frame.minX
        app.scrollViews["winterRow"].swipeLeft()
        XCTAssertTrue(eventually { first.frame.minX < left - 100 }, "the row stands still")
        XCTAssertTrue(auto.isSelected)
        app.chooseThemeTile(app.buttons["theme-Кајмак"])
        XCTAssertFalse(auto.isSelected)
        app.backToSettings()
        app.enterSettings("themes")
        XCTAssertTrue(app.buttons["theme-Кајмак"].isSelected)
    }

    func testTranslationOnlyModeHidesTheWord() {
        openSettings()
        app.enterSettings("learning")
        reach(app.buttons["Перевод"].firstMatch).tap(.selected(app.buttons["Перевод"].firstMatch))
        app.backToSettings()
        back(toTheCard)
        XCTAssertTrue(app.buttons["Показать слово"].appears(within: uiWait))
        XCTAssertFalse(app.staticTexts["headword"].exists)
        app.buttons["Показать слово"].tap(.shows(app.staticTexts["headword"]))
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
    }

    func testKnowButtonsCanBeHidden() {
        XCTAssertTrue(mark("markKnow").exists)
        openSettings()
        app.enterSettings("learning")
        // The label of a SwiftUI Toggle does not toggle it, so tap the switch itself at the right edge.
        let switchKnow = app.switches["Кнопки «Не знаю / Знаю»"].firstMatch
        reach(switchKnow).tap(at: CGVector(dx: 0.95, dy: 0.5), .value(switchKnow, in: ["0"]))
        app.backToSettings()
        back(toTheCard)
        XCTAssertFalse(mark("markKnow").waitForExistence(timeout: uiQuiet))
    }

    // The mode «Перевод» and «С клавиатуры» turned on, and the switches of [more] turned over.
    private func turnTypingOn(_ more: [String] = []) {
        openSettings()
        app.enterSettings("learning")
        reach(app.buttons["Перевод"].firstMatch).tap(.selected(app.buttons["Перевод"].firstMatch))
        app.chooseWay("С клавиатуры")
        for title in more {
            let row = app.switches[title].firstMatch
            let on = reach(row).value as? String == "1"
            row.tap(at: CGVector(dx: 0.95, dy: 0.5), .value(row, in: [on ? "0" : "1"]))
        }
        app.backToSettings()
        back(toTheCard)
    }

    private func start(with word: String) {
        app.terminate()
        app.launchArguments = ["-uitest", "-AppleLanguages", "(ru)", "-uitest-current", word]
        app.launch()
    }

    private func typing(_ more: String..., word: String = "кућа") {
        turnTypingOn(more)
        start(with: word)
        XCTAssertTrue(typed.appears(within: uiWait))
        XCTAssertFalse(app.buttons["Показать слово"].exists)
        XCTAssertFalse(mark("markKnow").exists)
    }

    private var typed: XCUIElement { app.textFields["typedWord"] }

    func testATypedWordAnswersForTheUser() {
        XCTAssertFalse(typed.exists)
        typing()
        typed.takeFocus()
        // Plain Latin letters pass; the return key checks.
        typed.typeText("kuca\n")
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        XCTAssertEqual(app.staticTexts["verdict"].label, "Верно, но пишется так:")
        XCTAssertEqual(app.staticTexts["compared"].label, "kuća")
        XCTAssertTrue(app.shown(mark("markKnow")).isSelected)
        // Another answer replaces it.
        mark("markDontKnow").tap(.selected(mark("markDontKnow")))
        XCTAssertFalse(mark("markKnow").isSelected)
    }

    func testANearMissWaitsForTheButtonsAlsoWhereTheyAreTurnedOff() {
        typing("Кнопки «Не знаю / Знаю»")
        typed.takeFocus()
        typed.typeText("kuča")
        app.buttons["checkTyped"].tap(.shows(app.staticTexts["verdict"]))
        XCTAssertEqual(app.staticTexts["verdict"].label, "Почти: посмотрите на буквы")
        XCTAssertFalse(app.shown(mark("markKnow")).isSelected)
        XCTAssertFalse(mark("markDontKnow").isSelected)
        mark("markKnow").tap(.selected(mark("markKnow")))
    }

    func testTheWordOfAnotherCardWithTheSameTranslationWaitsForTheButtons() {
        typing(word: "пријатељ")
        typed.takeFocus()
        typed.typeText("drugar")
        app.buttons["checkTyped"].tap(.shows(app.staticTexts["verdict"]))
        XCTAssertEqual(app.staticTexts["verdict"].label, "Тоже верно, но на этой карточке другое слово")
        XCTAssertFalse(app.staticTexts["compared"].exists)
        XCTAssertTrue(app.staticTexts["headword"].exists)
        XCTAssertFalse(app.shown(mark("markKnow")).isSelected)
        XCTAssertFalse(mark("markDontKnow").isSelected)
    }

    // The card was turned to while it had no field: the switch must not bring up the keyboard.
    func testTheFieldIsNotInFocusOnTheWayBackFromTheSettings() {
        start(with: "кућа")
        XCTAssertTrue(app.firstScreen())
        nextCard()
        app.buttons["Предыдущее слово"].tap(.nextCard(app))
        turnTypingOn()
        XCTAssertTrue(typed.appears(within: uiWait))
        XCTAssertFalse(eventually(uiQuiet) { Effect.focus(typed).holds() })
        XCTAssertTrue(typed.exists)
    }

    func testDontRememberShowsTheWord() {
        typing()
        app.shown(app.buttons["giveUp"]).tap(.shows(app.staticTexts["headword"]))
        XCTAssertFalse(app.staticTexts["verdict"].exists)
        XCTAssertTrue(app.shown(mark("markDontKnow")).isSelected)
    }

    func testSchoolsOpenFromTheCardAndFromTheSettings() {
        let empty = app.staticTexts["schoolsEmpty"]
        // The school button and the flag come after the text of a long card.
        reach(app.buttons["Куда пойти учиться"].firstMatch).tap(.shows(empty))
        XCTAssertTrue(empty.appears(within: uiWait))
        back(.hides(empty))
        XCTAssertFalse(empty.waitForExistence(timeout: uiQuiet))
        openSettings()
        app.enterSettings("about")
        reach(app.buttons["Куда пойти учиться?"].firstMatch).tap(.shows(empty))
    }

    func testTheWallpaperSetupTellsWhetherTheShortcutRan() {
        openSettings()
        app.enterSettings("lock")
        reach(app.buttons["Обои"].firstMatch).tap(.shows(app.buttons["Создать команду"]))
        let drawn = reach(mark("wallpaperDrawn"))
        XCTAssertTrue(drawn.appears(within: uiWait))
        XCTAssertTrue(drawn.label.contains("Card Wallpaper ещё не запускалась"))
        XCTAssertTrue(app.buttons["Создать команду"].exists)
        XCTAssertTrue(app.buttons["Запустить Card Wallpaper"].exists)
    }

    func testLatinAlphabet() {
        openSettings()
        reach(app.buttons["Latinica"].firstMatch).tap(.selected(app.buttons["Latinica"].firstMatch))
        back(toTheCard)
        XCTAssertNil(headword.range(of: "[\\u0400-\\u04FF]", options: .regularExpression))
    }

    // A tap with no effect says whether the app got the touch: the app keeps its last touches
    // for the failure message (TouchLog), with where they began and ended.
    func testTheAppKeepsTheTouchesItGotForAFailedTap() {
        let log = app.descendants(matching: .any)["uitest-touches"].firstMatch
        XCTAssertTrue(log.appears(within: uiWait))
        let settings = app.buttons["Настройки"]
        let frame = settings.frame
        let sent = ProcessInfo.processInfo.systemUptime
        openSettings()
        let touches = log.label.components(separatedBy: "; ").compactMap { entry -> (Double, String, CGPoint)? in
            let f = entry.components(separatedBy: CharacterSet(charactersIn: " (),")).filter { !$0.isEmpty }
            guard f.count >= 4, let t = Double(f[0]), let x = Double(f[2]), let y = Double(f[3]) else { return nil }
            return (t, f[1], CGPoint(x: x, y: y))
        }.filter { $0.0 >= sent }
        let got = "sent at \(sent), the app got: \(log.label)"
        XCTAssertEqual(touches.map { $0.1 }, ["began", "ended"], got)
        for (_, _, at) in touches { XCTAssertTrue(frame.contains(at), "\(at) is outside \(frame); \(got)") }
    }

    private func theme(_ id: String) -> XCUIElement {
        app.shown(app.buttons["theme-\(id)"])
    }

    // Keeps what the app stored, as an update or a restart of the phone does.
    private func restart() {
        app.terminate()
        app.launchArguments = ["-uitest", "-AppleLanguages", "(ru)"]
        app.launch()
        XCTAssertTrue(app.firstScreen())
    }

    private func relaunch() {
        restart()
        openSettings()
        app.enterSettings("themes")
    }

    // The appearance of the simulator stays light here: ThemeTests in ReciCore check Авто in the dark.
    // Своя тема is gone after 2.14: the row ends with the last palette.
    func testAFreshInstallFollowsTheSystemAndAPickedPaletteSticks() {
        openSettings()
        app.enterSettings("themes")
        XCTAssertTrue(theme("auto").isSelected)
        XCTAssertTrue(app.buttons["theme-Шума"].exists)
        XCTAssertFalse(app.buttons["theme-custom"].exists)
        app.chooseThemeTile(theme("Ноћ"))
        XCTAssertTrue(theme("Ноћ").isSelected)
        XCTAssertFalse(theme("auto").isSelected)
        relaunch()
        XCTAssertTrue(theme("Ноћ").isSelected)
        app.chooseThemeTile(theme("auto"))
        XCTAssertTrue(theme("auto").isSelected)
    }

    // A winter theme picked is marked and the card shows its picture; both stay after a restart.
    // The picture comes from the app bundle by the app's own lookup, so a theme whose file is
    // missing from the bundle shows no picture and fails here: all six are tried.
    func testAWinterThemeIsPickedAndItsPictureIsInTheBundle() throws {
        // tests/winter-themes.json is shared with the other platforms (a resource of this target).
        let url = try XCTUnwrap(Bundle(for: ReciUITests.self).url(forResource: "winter-themes", withExtension: "json"))
        let winter = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let modes = try XCTUnwrap(winter["modes"] as? [String])
        XCTAssertEqual(modes.count, 6)
        for mode in modes {
            openSettings()
            app.enterSettings("themes")
            let tile = app.buttons["theme-\(mode)"]
            app.chooseThemeTile(theme(mode))
            XCTAssertTrue(theme(mode).isSelected, mode)
            XCTAssertFalse(theme("auto").isSelected, mode)
            app.backToSettings()
            back(toTheCard)
            XCTAssertTrue(app.images["winterArtwork"].appears(within: uiWait), "no picture on the card of \(mode)")
        }
        relaunch()
        XCTAssertTrue(theme(modes[5]).isSelected)
        app.chooseThemeTile(theme("Ноћ"))
        app.backToSettings()
        back(toTheCard)
        XCTAssertFalse(app.images["winterArtwork"].exists)
    }

    // In the season of snow a phone that never picked a theme opens on the fir branch, its screen
    // marked; ReciCore's ThemeTests check the rest of the year.
    func testAFreshInstallGetsTheFirBranchInWinter() {
        app.terminate()
        app.launchArguments = fresh + ["-uitest-today", "2026-12-20"]
        app.launch()
        XCTAssertTrue(app.firstScreen())
        XCTAssertTrue(app.images["winterArtwork"].appears(within: uiWait), "no picture on the card")
        openSettings()
        app.enterSettings("themes")
        XCTAssertTrue(theme("winter-fir").isSelected)
        XCTAssertFalse(theme("auto").isSelected)
    }

    // The winter themes stand in one line as large screens, the edge of the next one in sight, and
    // VoiceOver hears the title and the place of each.
    func testTheWinterThemesStandInARowAsLargeScreens() throws {
        let url = try XCTUnwrap(Bundle(for: ReciUITests.self).url(forResource: "winter-themes", withExtension: "json"))
        let winter = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any])
        let modes = try XCTUnwrap(winter["modes"] as? [String])
        let titles = try XCTUnwrap(winter["titles"] as? [String])
        openSettings()
        app.enterSettings("themes")
        let row = app.scrollViews["winterRow"].frame
        let first = theme(modes[0]).frame, second = app.buttons["theme-\(modes[1])"].frame
        XCTAssertTrue(first.width >= 199 && first.width <= 301, "\(first)")
        XCTAssertEqual(first.height, first.width * 1.75, accuracy: 1)
        XCTAssertTrue(second.minX > first.maxX && second.minX < row.maxX - 10, "the next at \(second) in \(row)")
        for (i, (mode, title)) in zip(modes, titles).enumerated() {
            let screen = theme(mode)
            XCTAssertEqual(screen.label, title)
            XCTAssertEqual(screen.value as? String, "\(i + 1) / \(modes.count)")
            XCTAssertEqual(screen.frame.minY, first.minY, accuracy: 1, mode)
        }
        // The page opens at the chosen one, and its button chooses as the screen does.
        let last = try XCTUnwrap(modes.last), title = try XCTUnwrap(titles.last)
        let choose = app.buttons["Выбрать, \(title)"]
        app.shown(choose).tap(.selected(app.buttons["theme-\(last)"]))
        XCTAssertFalse(choose.exists)
        app.backToSettings()
        app.enterSettings("themes")
        let page = app.scrollViews["winterRow"].frame, opened = app.buttons["theme-\(last)"]
        XCTAssertTrue(eventually { page.insetBy(dx: -1, dy: -1).contains(opened.frame) }, "the chosen one is out of sight: \(opened.frame) in \(page)")
    }

    // An option of the open menu, not a menu row whose value reads the same.
    private func option(_ label: String) -> XCUIElement {
        let rows = ["Учу", "Перевод на", "Язык интерфейса", "Учим", "Превод на", "Језик интерфејса"]
        return app.buttons.matching(NSPredicate(format: "label == %@ AND NOT (identifier IN %@)", label, rows)).firstMatch
    }

    // Russian for Serbs: the language learned and the interface language are chosen apart.
    func testTheRussianDeckWithTheSerbianInterface() {
        openSettings()
        reach(app.buttons["Учу"].firstMatch).tap(.shows(option("Сербский")))
        XCTAssertTrue(option("Сербский").appears(within: uiWait))
        option("Русский").tap(.hides(option("Русский")))
        // The schools row is for those who learn Serbian only.
        app.enterSettings("about")
        let schools = app.buttons["Куда пойти учиться?"].firstMatch
        wait(for: [expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: schools)], timeout: uiLoad)
        app.backToSettings()
        // No deck translates Russian into Russian.
        app.buttons["Перевод на"].firstMatch.tap(.shows(option("Сербский")))
        XCTAssertTrue(option("Сербский").appears(within: uiWait))
        XCTAssertFalse(option("Русский").exists)
        option("Сербский").tap(.hides(option("Сербский")))
        XCTAssertTrue(app.staticTexts["Настройки"].exists, "the interface is not the deck's")

        app.buttons["Язык интерфейса"].firstMatch.tap(.shows(option("Српски")))
        XCTAssertTrue(option("Српски").appears(within: uiWait))
        XCTAssertTrue(option("English").exists)
        XCTAssertFalse(option("Как у колоды").exists)
        option("Српски").tap(.shows(app.staticTexts["Подешавања"]))
        XCTAssertTrue(app.staticTexts["Подешавања"].appears(within: uiWait))
        back(.shows(app.staticTexts["stage"]))
        XCTAssertTrue(app.staticTexts["stage"].appears(within: uiWait))
        XCTAssertEqual(app.staticTexts["stage"].label, "Нова реч")
        XCTAssertTrue(app.buttons["Подешавања"].exists)
    }
}

// The statistics notice and switch, reporting a card and writing to the developer. The app answers
// its own requests in UI tests, so nothing reaches the real server.
final class FeedbackUITests: XCTestCase {
    private var app: XCUIApplication!
    // The toast of a message sent, or kept until the network comes.
    private var toast: XCUIElement { app.descendants(matching: .any)["sentToast"].firstMatch }

    private func launch(_ args: [String] = fresh) {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = args
        app.launch()
        XCTAssertTrue(app.firstScreen())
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
        app.openSettingsRoot()
        XCTAssertTrue(app.staticTexts["Настройки"].appears(within: uiWait))
    }

    private func type(_ id: String, _ text: String) {
        let field = app.textFields[id].exists ? app.textFields[id] : app.textViews[id]
        field.takeFocus()
        field.typeText(text)
    }

    // typeText may return while the keyboard is still sliding up and the letters are still
    // going in: wait for the predicate before reading what it checks.
    private func waitUntil(_ el: XCUIElement, _ format: String, _ text: String) {
        let done = XCTNSPredicateExpectation(predicate: NSPredicate(format: format, text), object: el)
        _ = XCTWaiter().wait(for: [done], timeout: uiWait)
    }

    // A chip of a problem says it is chosen, and lets the message go.
    private func report(problem: String) {
        reach(app.buttons["Сообщить об ошибке"].firstMatch).tap(.shows(app.navigationBars["Что не так?"]))
        let send = app.buttons["send"], chip = app.buttons["problem:\(problem)"]
        XCTAssertFalse(send.isEnabled)
        XCTAssertFalse(chip.isSelected)
        chip.tap(.selected(chip))
        XCTAssertTrue(eventually { send.isEnabled }, "\(send) to be enabled")
    }

    func testTheNoticeTellsWhereToTurnStatisticsOffAndStaysClosed() {
        launch()
        let notice = app.staticTexts["statsNotice"]
        XCTAssertTrue(notice.appears(within: uiWait))
        XCTAssertTrue(notice.label.contains("Настройки → Обратная связь → «Анонимная статистика»"))
        app.buttons["Понятно"].tap(.hides(notice))
        // waitForExistence answers at once while the notice is still on its way out.
        let gone = expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: notice)
        wait(for: [gone], timeout: uiWait)
        app.terminate()
        launch(["-uitest"])
        XCTAssertFalse(app.staticTexts["statsNotice"].waitForExistence(timeout: uiQuiet))
    }

    func testTheLastCrashIsOfferedOnceAndSentOnYes() {
        launch(fresh + ["-uitest-crash"])
        XCTAssertTrue(app.alerts["Приложение закрылось с ошибкой"].appears(within: uiWait))
        app.alerts.buttons["Отправить"].tap(.shows(toast))
        XCTAssertTrue(toast.appears(within: uiWait))
        XCTAssertTrue(toast.label.contains("Спасибо"))
        app.terminate()
        launch(["-uitest"])
        XCTAssertFalse(app.alerts["Приложение закрылось с ошибкой"].waitForExistence(timeout: uiQuiet))
    }

    func testADeclinedCrashReportIsNotOfferedAgain() {
        launch(fresh + ["-uitest-crash"])
        XCTAssertTrue(app.alerts["Приложение закрылось с ошибкой"].appears(within: uiWait))
        app.alerts.buttons["Не отправлять"].tap(.hides(app.alerts["Приложение закрылось с ошибкой"]))
        XCTAssertFalse(toast.waitForExistence(timeout: uiQuiet))
        app.terminate()
        launch(["-uitest"])
        XCTAssertFalse(app.alerts["Приложение закрылось с ошибкой"].waitForExistence(timeout: uiQuiet))
    }

    func testTheNewsOfAnUpdateAreShownOnce() {
        let news = { self.app.alerts.matching(NSPredicate(format: "label BEGINSWITH 'Что нового'")).firstMatch }
        launch(fresh + ["-uitest-whatsnew"])
        XCTAssertTrue(news().appears(within: uiWait))
        XCTAssertTrue(news().staticTexts.matching(NSPredicate(format: "label CONTAINS '• '")).firstMatch.exists)
        news().buttons["Понятно"].tap(.hides(news()))
        let gone = expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: news())
        wait(for: [gone], timeout: uiWait)
        app.terminate()
        launch(["-uitest"])
        XCTAssertFalse(news().waitForExistence(timeout: uiQuiet))
    }

    func testAFreshInstallIsNotToldAboutChanges() {
        launch()
        XCTAssertFalse(app.alerts.matching(NSPredicate(format: "label BEGINSWITH 'Что нового'")).firstMatch.waitForExistence(timeout: uiQuiet))
    }

    func testACardIsReportedFromTheCard() {
        launch()
        report(problem: "stress")
        app.buttons["send"].tap(.shows(app.staticTexts["Напишите, что не так"]))
        XCTAssertTrue(app.staticTexts["Напишите, что не так"].appears(within: uiWait))
        type("message", "ударение на втором слоге")
        type("email", "me@example.org")
        app.buttons["send"].tap(.shows(toast))
        XCTAssertTrue(toast.appears(within: uiWait))
        XCTAssertTrue(toast.label.contains("Спасибо"))
        reach(app.buttons["Сообщить об ошибке"].firstMatch).tap(.shows(app.textFields["email"]))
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
        app.buttons["cancel"].tap(.hides(app.staticTexts["count"]))
        openSettings()
        reach(app.buttons["Написать разработчику"]).tap(.shows(app.staticTexts["count"]))
        XCTAssertTrue(app.staticTexts["count"].appears(within: uiWait))
        XCTAssertEqual(app.staticTexts["count"].label, "0 / 4000")
    }

    func testAMistypedEmailIsCaughtBeforeSending() {
        launch()
        report(problem: "translation")
        type("message", "не тот перевод")
        type("email", "me@example")
        app.buttons["send"].tap(.shows(app.staticTexts["Проверьте адрес почты"]))
        XCTAssertTrue(app.staticTexts["Проверьте адрес почты"].appears(within: uiWait))
        XCTAssertTrue(app.navigationBars["Что не так?"].exists)
    }

    func testWithoutNetworkAMessageWaits() {
        launch(fresh + ["-uitest-offline"])
        report(problem: "other")
        type("message", "карточка повторяется")
        app.buttons["send"].tap(.shows(toast))
        XCTAssertTrue(toast.appears(within: uiWait))
        XCTAssertTrue(toast.label.contains("интернет"))
        openSettings()
        XCTAssertTrue(reach(app.buttons["Написать разработчику"]).label.contains("Ждут отправки: 1"))
    }

    func testWritingToTheDeveloperFromTheSettings() {
        launch()
        openSettings()
        reach(app.buttons["Написать разработчику"]).tap(.shows(app.navigationBars["Сообщение"]))
        XCTAssertTrue(app.navigationBars["Сообщение"].appears(within: uiWait))
        app.buttons["send"].tap(.shows(app.staticTexts["Напишите сообщение"]))
        XCTAssertTrue(app.staticTexts["Напишите сообщение"].appears(within: uiWait))
        type("message", "Добавьте глаголы движения")
        app.buttons["send"].tap(.shows(toast))
        XCTAssertTrue(toast.appears(within: uiWait))
    }

    // The photo picker is out of reach of a UI test: "-uitest-picture" makes the button take a
    // screenshot-sized picture of noise in its place.
    func testAPictureGoesWithAMessageAndCanBeRemoved() {
        launch(fresh + ["-uitest-picture"])
        openSettings()
        reach(app.buttons["Написать разработчику"]).tap(.shows(app.navigationBars["Сообщение"]))
        XCTAssertTrue(app.navigationBars["Сообщение"].appears(within: uiWait))
        XCTAssertFalse(app.staticTexts["Картинка уйдёт только разработчику, на почту."].exists)
        XCTAssertEqual(app.buttons["attach"].label, "Приложить картинку")
        app.buttons["attach"].tap(.shows(app.images["picture"]))
        XCTAssertTrue(app.images["picture"].appears(within: uiWait))
        XCTAssertTrue(app.staticTexts["Картинка уйдёт только разработчику, на почту."].exists)
        // The icon on the line of the count gives way to the picture, and comes back when it goes.
        XCTAssertFalse(app.buttons["attach"].exists)
        let size = app.staticTexts.matching(NSPredicate(format: "label ENDSWITH %@", " КБ")).firstMatch
        XCTAssertLessThanOrEqual(Int(size.label.split(separator: " ")[0]) ?? .max, 700_000 / 1024 + 1)
        app.buttons["unattach"].tap(.hides(app.images["picture"]))
        XCTAssertFalse(app.images["picture"].waitForExistence(timeout: uiQuiet))
        app.buttons["attach"].tap(.shows(app.images["picture"]))
        XCTAssertTrue(app.images["picture"].appears(within: uiWait))
        type("message", "Посмотрите на снимок")
        app.buttons["send"].tap(.shows(toast))
        XCTAssertTrue(toast.appears(within: uiWait))
    }

    func testHelpTheAuthor() {
        launch()
        openSettings()
        app.enterSettings("feedback")
        reach(app.buttons["helpTheAuthor"]).tap(.shows(app.navigationBars["Помочь автору"]))
        XCTAssertTrue(app.navigationBars["Помочь автору"].appears(within: uiWait))
        XCTAssertFalse(app.buttons["share"].exists)
        XCTAssertTrue(app.buttons["star"].exists)
        // The row opens the tiles of sharing the app, whose share icon brings the system share
        // sheet over the app with all the links.
        app.buttons["Закрыть"].tap(.hides(app.navigationBars["Помочь автору"]))
        app.backToSettings()
        app.shown(app.buttons["Поделиться"]).tap(.shows(app.buttons["share:play"]))
        XCTAssertTrue(app.buttons["share:play"].appears(within: uiWait))
        XCTAssertFalse(app.navigationBars["Помочь автору"].exists)
        let sheet = app.otherElements["ActivityListView"], list = app.collectionViews.firstMatch
        XCTAssertFalse(sheet.exists || list.exists, "no share sheet before the tap")
        app.buttons["shareAll"].tap(Effect(what: "the share sheet") { sheet.exists || list.exists })
        XCTAssertTrue(sheet.exists || list.exists)
    }

    func testWhatIsSentShowsBothIdsAndForgetsThemOnRequest() {
        launch()
        openSettings()
        app.enterSettings("feedback")
        let installId = app.staticTexts["installId"]
        reach(app.buttons["whatIsSent"]).tap(.shows(installId))
        XCTAssertTrue(installId.appears(within: uiWait))
        let before = installId.label
        XCTAssertNotNil(before.range(of: #"^[0-9a-f-]{36}$"#, options: .regularExpression))
        XCTAssertNotEqual(app.staticTexts["feedbackId"].label, before)
        let alert = app.alerts.firstMatch
        reach(app.buttons["Удалить мои данные с сервера"]).tap(.shows(alert))
        app.alerts.buttons["Отмена"].tap(.hides(alert))
        XCTAssertFalse(app.staticTexts["forgetResult"].exists)
        app.buttons["Удалить мои данные с сервера"].tap(.shows(alert))
        app.alerts.buttons["Удалить"].tap(.shows(app.staticTexts["forgetResult"]))
        XCTAssertTrue(app.staticTexts["forgetResult"].appears(within: uiWait))
        XCTAssertEqual(app.staticTexts["forgetResult"].label, "Данные удалены с сервера")
        XCTAssertNotEqual(app.staticTexts["installId"].label, before)
    }

    func testTheStatisticsSwitchAndWhatIsSent() {
        launch()
        openSettings()
        app.enterSettings("feedback")
        let row = reach(app.buttons["whatIsSent"])
        XCTAssertTrue(row.label.contains("Последний раз:"))
        row.tap(.shows(app.staticTexts["packet"]))
        XCTAssertTrue(app.staticTexts["packet"].appears(within: uiWait))
        app.buttons["Закрыть"].tap(.hides(app.staticTexts["packet"]))
        let toggle = reach(app.switches["Анонимная статистика"].firstMatch)
        XCTAssertEqual(toggle.value as? String, "1")
        toggle.tap(at: CGVector(dx: 0.95, dy: 0.5), .value(toggle, in: ["0"]))
        XCTAssertEqual(toggle.value as? String, "0")
        app.terminate()
        launch(["-uitest","-AppleLanguages","(ru)"])
        XCTAssertTrue(app.descendants(matching:.any)["headword"].firstMatch.appears(within:uiWait))
        XCTAssertFalse(app.staticTexts["statsNotice"].waitForExistence(timeout:uiQuiet))
    }
}

// A first start on a phone in this language picks the deck and the interface language
// (Decks.guess, Decks.guessUi); the store page of the language gets these screens.
struct ShotLanguage {
    let code: String
    // The start of a word of the language learned, for the search screen.
    let query: String

    var args: [String] { ["-uitest-reset", "-AppleLanguages", "(\(code))"] }
    // A word with much to read for the lock screen: the first word of the level says little.
    var lockWord: String { code == "sr" ? "ерунда" : "инат" }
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

    // The only test of the lock screen preview: it runs in every run, and keeps its screens
    // only when asked.
    func testLockScreen() {
        lockScreen(.ru, keep: asked(.ru))
    }

    func testLockScreenInEnglish() throws {
        try skipUnlessAsked(.en)
        lockScreen(.en, keep: true)
    }

    func testLockScreenInSerbian() throws {
        try skipUnlessAsked(.sr)
        lockScreen(.sr, keep: true)
    }

    // The screens are taken only when asked, before a release: CI sets
    // TEST_RUNNER_SCREENSHOT_LANGUAGES for a tag or a run with "screenshots", Russian on every
    // device and the other languages on those that feed the App Store; xcodebuild passes it on
    // without the prefix. By hand: TEST_RUNNER_SCREENSHOT_LANGUAGES="ru en sr" xcodebuild test.
    private func asked(_ lang: ShotLanguage) -> Bool {
        (ProcessInfo.processInfo.environment["SCREENSHOT_LANGUAGES"] ?? "").split(separator: " ").map(String.init).contains(lang.code)
    }

    private func skipUnlessAsked(_ lang: ShotLanguage) throws {
        try XCTSkipUnless(asked(lang), "SCREENSHOT_LANGUAGES has no \(lang.code)")
    }

    private func screens(_ lang: ShotLanguage) {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = lang.args
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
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
        let send = app.buttons["send"], stress = app.buttons["problem:stress"]
        flag.tap(.shows(stress))
        stress.tap(.selected(stress))
        XCTAssertTrue(eventually { send.isEnabled }, "\(send) to be enabled")
        shot("2-report")
        app.buttons["cancel"].tap(.hides(stress))
        app.buttons["closeNotice"].tap(.hides(app.buttons["closeNotice"]))
        app.buttons["next"].tap(.nextCard(app))
        shot("3-card")
        let field = app.textFields.firstMatch, card = app.buttons["next"]
        app.buttons["search"].tap(.shows(field))
        field.takeFocus()
        // A fresh simulator explains swipe typing over the keyboard first.
        let explained = app.buttons["Continue"]
        if explained.waitForExistence(timeout: uiQuiet) { explained.tap(.hides(explained)) }
        field.typeText(lang.query)
        shot("4-search")
        app.buttons["back"].firstMatch.tap(.shows(card))
        app.buttons["grammar"].tap(.shows(app.buttons["tab:1"]))
        shot("5-grammar")
        app.buttons["back"].firstMatch.tap(.shows(card))
        app.openSettingsRoot()
        shot("6-settings")
        app.enterSettings("feedback")
        let help = app.buttons["helpTheAuthor"]
        for _ in 0..<15 {
            if help.isHittable { break }
            app.swipeUp()
        }
        shot("7-settings-feedback")
        app.buttons["whatIsSent"].tap(.shows(app.staticTexts["packet"]))
        _ = app.staticTexts["packet"].appears(within: uiWait)
        shot("8-what-is-sent")
        app.buttons["close"].tap(.hides(app.staticTexts["packet"]))
        help.tap(.shows(app.buttons["star"]))
        _ = app.buttons["star"].appears(within: uiWait)
        shot("9-help-the-author")
    }

    // The real widgets and wallpaper on a stand-in lock screen, see LockPreview.swift; their
    // screens kept if [keep].
    private func lockScreen(_ lang: ShotLanguage, keep: Bool) {
        continueAfterFailure = false
        for mode in ["widgets", "wallpaper"] {
            let app = XCUIApplication()
            app.launchArguments = lang.args + ["-uitest-current", lang.lockWord, "-uitest-lockpreview", mode]
            app.launch()
            XCTAssertTrue(app.descendants(matching: .any)["lockPreview"].firstMatch.appears(within: uiWait), "no lock screen preview with the \(mode)")
            if keep {
                let a = XCTAttachment(screenshot: app.screenshot())
                a.name = "\(lang.prefix)10-lock-\(mode)"
                a.lifetime = .keepAlways
                add(a)
            }
            app.terminate()
        }
    }

    // Cards with much to read, each in a theme of its own: the same as StoreScreenshots.kt on
    // Android. Each is the card of the moment on the main screen, as a new word: a winter
    // picture is drawn only there. A theme takes the first of its cards that fits on the screen
    // whole, its report button in sight, so no block is cut in half.
    private static let themes = [("fir", "winter-fir"), ("lipa", "Липа"), ("suncokret", "Сунцокрет"), ("aurora", "winter-aurora"), ("flurries", "winter-flurries")]
    private static let serbianCards = [
        ["phr:кнедла у грлу", "phr:проћи као бос по трњу"],
        ["phr:бацити хрчка", "phr:пуцати од здравља"],
        ["phr:коштати као светог петра кајгана", "phr:паук ми је однео кола"],
        ["phr:немој да ми солиш памет", "phr:мува без главе"],
        ["phr:клизи као маче низ олук", "phr:киша лије као из кабла"],
    ]
    private static let russianCards = [
        ["фонарь", "халат"],
        ["анекдот", "кресло"],
        ["банка", "пора"],
        ["температура", "ничего"],
        ["шишка", "фишка"],
    ]

    func testCards() throws {
        try skipUnlessAsked(.ru)
        cards(.ru, russian: false)
    }

    func testCardsInEnglish() throws {
        try skipUnlessAsked(.en)
        cards(.en, russian: false)
    }

    func testCardsInSerbian() throws {
        try skipUnlessAsked(.sr)
        cards(.sr, russian: true)
    }

    // The English page of the App Store offers Russian: the Russian deck with English
    // translations, its shots named enru-.
    func testCardsOfRussianInEnglish() throws {
        try skipUnlessAsked(.en)
        cards(.en, russian: true, prefix: "enru-")
    }

    private func cards(_ lang: ShotLanguage, russian: Bool, prefix: String? = nil) {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = lang.args
        app.launch()
        XCTAssertTrue(app.firstScreen())
        let next = app.buttons["next"], back = app.buttons["back"].firstMatch
        let settings = {
            app.openSettingsRoot()
        }
        let keep = { (name: String) in
            // Let screen transitions and button highlights finish.
            sleep(1)
            let a = XCTAttachment(screenshot: app.screenshot())
            a.name = (prefix ?? lang.prefix) + name
            a.lifetime = .keepAlways
            self.add(a)
        }
        // A fresh start, as the app is relaunched for each card; the notice of the statistics,
        // which a fresh install shows over the bottom of the card, closed.
        let start = { (more: [String]) in
            app.terminate()
            app.launchArguments = ["-uitest", "-AppleLanguages", "(\(lang.code))"] + more
            app.launch()
            XCTAssertTrue(app.firstScreen())
            let notice = app.buttons["closeNotice"]
            if notice.waitForExistence(timeout: uiQuiet) { notice.tap(.hides(notice)) }
        }
        // The deck the phone's language gives is Serbian; the Russian one is chosen in the settings.
        if russian && lang.code == "en" {
            settings()
            let row = app.buttons["Learning"].firstMatch
            let option = app.buttons.matching(NSPredicate(format: "label == %@ AND NOT (identifier IN %@)", "Russian",
                                                          ["Learning", "Translated into", "Interface language"])).firstMatch
            for _ in 0..<12 {
                if row.exists && row.isHittable { break }
                app.swipeUp()
            }
            row.tap(.shows(option))
            option.tap(.hides(option))
            wait(for: [expectation(for: NSPredicate(format: "label ENDSWITH %@", "Russian"), evaluatedWith: row)], timeout: uiLoad)
            back.tap(.shows(next))
        }
        // The headword without its stress marks and capitals, as the key of the word spells it.
        let plain = { (s: String) in String(String.UnicodeScalarView(s.unicodeScalars.filter { !(0x300...0x36F).contains($0.value) })) }
        let heads = app.staticTexts.matching(identifier: "headword")
        let report = app.buttons["report"].firstMatch
        // The card of [key] on the main screen; whether it fits whole.
        let show = { (key: String) -> Bool in
            start(["-uitest-current", key])
            XCTAssertTrue(eventually(uiLoad) { heads.count == 1 }, "no single card on the screen for \(key)")
            XCTAssertEqual(plain(heads.firstMatch.label).lowercased(), key.replacingOccurrences(of: "phr:", with: ""), "\(key) is not the card on the screen")
            return report.exists && report.isHittable && app.windows.firstMatch.frame.contains(report.frame)
        }
        for ((name, theme), choice) in zip(Self.themes, russian ? Self.russianCards : Self.serbianCards) {
            // The theme first: the settings keep it for the starts that follow.
            start([])
            settings()
            app.enterSettings("themes")
            let tile = app.buttons["theme-\(theme)"]
            app.chooseThemeTile(tile)
            app.backToSettings()
            back.tap(.shows(next))
            var fits = false
            for key in choice where !fits { fits = show(key) }
            // None fits: the first, the card the theme was meant for.
            if !fits { _ = show(choice[0]) }
            keep("card-" + name)
        }
        // The other screens of a store page that ScreenshotUITests.screens takes for the Serbian
        // deck: the Russian deck's reference, settings and lock screen, in the theme of a fresh
        // install as there.
        if russian && lang.code == "en" {
            start([])
            settings()
            app.enterSettings("themes")
            let tile = app.buttons["theme-Липа"]
            app.chooseThemeTile(tile)
            app.backToSettings()
            back.tap(.shows(next))
            app.buttons["grammar"].tap(.shows(app.buttons["tab:1"]))
            keep("5-grammar")
            back.tap(.shows(next))
            settings()
            keep("6-settings")
            for mode in ["widgets", "wallpaper"] {
                app.terminate()
                app.launchArguments = ["-uitest", "-AppleLanguages", "(\(lang.code))", "-uitest-current", ShotLanguage.sr.lockWord, "-uitest-lockpreview", mode]
                app.launch()
                XCTAssertTrue(app.descendants(matching: .any)["lockPreview"].firstMatch.appears(within: uiWait), "no lock screen preview with the \(mode)")
                keep("10-lock-\(mode)")
            }
        }
    }
}
