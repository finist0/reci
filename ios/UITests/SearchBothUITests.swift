import XCTest

// The search over the deck learned and the deck of the two languages the other way round, the
// marks of what was searched on the card or the topic it opens, and the look of the search
// screen: no tick on a chip, one alphabet of letters. The counterpart of SearchBothTest.kt and
// web/tests/ui/search-both.test.mjs. The app tells the tests what it marked in the value of an
// element "marks": "headword:к|meaning:дом".
final class SearchBothUITests: XCTestCase {
    private var app: XCUIApplication!

    private func launch(_ extra: [String] = []) {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = fresh + extra
        app.launch()
        XCTAssertTrue(app.firstScreen())
    }

    override func setUp() { launch() }

    // Keeps what the app stored, as a restart of the phone does.
    private func restart() {
        app.terminate()
        app.launchArguments = ["-uitest", "-AppleLanguages", "(ru)"]
        app.launch()
        XCTAssertTrue(app.firstScreen())
    }

    private var field: XCUIElement { app.textFields["searchField"] }

    private func openSearch() {
        app.buttons["Поиск"].tap(.shows(field))
    }

    private func type(_ text: String) {
        field.takeFocus()
        field.typeText(text)
    }

    private func clear() {
        app.buttons["clearSearch"].tap(.hides(app.buttons["clearSearch"]))
        XCTAssertTrue(app.buttons["clearSearch"].waitForNonExistence(timeout: uiWait))
    }

    private var inText: XCUIElement { app.descendants(matching: .any)["inText"].firstMatch }

    // A row of the hits whose word is word: its label starts with it, and goes on with no letter.
    private func row(_ word: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label MATCHES %@", "(?s)\(word)([^\\p{L}\\p{M}].*)?")).firstMatch
    }

    private func open(_ word: String) {
        let r = row(word)
        XCTAssertTrue(app.inList(r), "no row \(word)")
        r.tap(.shows(app.staticTexts["headword"]))
    }

    // What the screen marks, each with its place: "headword:к".
    private func marks(waiting: Bool = true) -> [String] {
        let el = app.descendants(matching: .any)["marks"].firstMatch
        guard waiting ? el.appears(within: uiWait) : el.exists else { return [] }
        let value = el.value as? String ?? ""
        return value.isEmpty ? [] : value.components(separatedBy: "|")
    }

    // Marks once there are some.
    private func someMarks() -> [String] {
        var m: [String] = []
        _ = eventually { m = marks(waiting: false); return !m.isEmpty }
        return m
    }

    // A text without its stress marks, in small letters.
    private func plain(_ s: String) -> String {
        String(String.UnicodeScalarView(s.decomposedStringWithCanonicalMapping.unicodeScalars.filter { !(0x300...0x36F).contains($0.value) })).lowercased()
    }

    func testARussianWordFindsTheCardOfTheRussianDeckWhichOpensForALookOnly() {
        openSearch()
        type("помощь")
        // The row of ru-sr, with its direction; no Serbian card by its translation without «Перевод».
        let r = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'помощь' AND label CONTAINS 'ru → sr'")).firstMatch
        XCTAssertTrue(r.appears(within: uiWait))
        XCTAssertFalse(row("помоћ").exists)
        // The row names the direction too: the effect is the search gone.
        r.tap(.hides(field))
        XCTAssertTrue(app.staticTexts["ru → sr"].appears(within: uiWait), "the header names the direction")
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        XCTAssertFalse(app.buttons["Знаю"].exists, "no answers on a card only looked at")
        XCTAssertFalse(app.descendants(matching: .any)["favStar"].exists, "no star")
        let m = someMarks()
        XCTAssertFalse(m.isEmpty)
        XCTAssertTrue(m.allSatisfy { plain($0) == "headword:помощь" || plain($0).hasSuffix(":помощь") }, "\(m)")
    }

    func testTheDirectionOfTheDeckLearnedLooksInItAloneTheOtherOneInBoth() {
        openSearch()
        app.shown(inText).tap(.value(inText, in: ["Включено", "1"]))
        // The Russian card is found by its Serbian translation while both directions are searched.
        type("помоћ")
        XCTAssertTrue(row("помощь").appears(within: uiWait))
        app.buttons["dir:sr"].tap(.selected(app.buttons["dir:sr"]))
        XCTAssertTrue(row("помощь").waitForNonExistence(timeout: uiWait))
        XCTAssertTrue(row("помоћ").exists)
        // Russian to Serbian: the card of the dictionary of that direction, and the user's own
        // by its translation.
        app.buttons["dir:ru"].tap(.selected(app.buttons["dir:ru"]))
        clear()
        type("помощь")
        XCTAssertTrue(row("помощь").appears(within: uiWait))
        XCTAssertTrue(row("помоћ").appears(within: uiWait))
    }

    // With the list the app carries, not that of the unit tests.
    func testAnIjekavianSpellingFindsTheEkavianCard() {
        openSearch()
        type("vrijeme")
        XCTAssertTrue(row("време").appears(within: uiWait))
    }

    func testAnotherPairOfLanguagesIsSearchedWithoutChangingTheDeckLearned() {
        openSearch()
        let pair = app.descendants(matching: .any)["searchPair"].firstMatch
        // The item of the menu, not the chip of the direction, which reads the same once it is picked.
        let english = app.buttons["Русский → Английский"].firstMatch
        XCTAssertEqual(pair.value as? String, "Сербский → Русский")
        pair.tap(.shows(english))
        english.tap(.value(pair, in: ["Русский → Английский"]))
        // Its own direction looks in that deck alone; a card of it is only looked at.
        app.buttons["dir:ru"].tap(.selected(app.buttons["dir:ru"]))
        type("помощь")
        let r = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'помощь' AND label CONTAINS 'ru → en'")).firstMatch
        XCTAssertTrue(r.appears(within: uiWait))
        r.tap(.hides(field))
        XCTAssertTrue(app.staticTexts["ru → en"].appears(within: uiWait), "the header names the direction")
        XCTAssertFalse(app.buttons["Знаю"].exists, "no answers on a card only looked at")

        restart()
        openSearch()
        XCTAssertEqual(pair.value as? String, "Русский → Английский", "the pair picked is remembered")
        // The deck learned is no choice of a pair: the search follows it again.
        let own = app.buttons["Сербский → Русский"].firstMatch
        pair.tap(.shows(own))
        own.tap(.value(pair, in: ["Сербский → Русский"]))
        type("помощь")
        let back = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'помощь' AND label CONTAINS 'ru → sr'")).firstMatch
        XCTAssertTrue(back.appears(within: uiWait), "the deck that goes with the one learned is searched again")
        XCTAssertFalse(r.exists)
        restart()
        openSearch()
        XCTAssertEqual(pair.value as? String, "Сербский → Русский", "and that is remembered too")
    }

    // The deck of ru-sr comes in while the hits of the text are scrolled ("-uitest-decks-on-touch"):
    // the first row in view stays where it is, whatever comes in above it. SearchPlaceTest.kt
    // theDeckSearchedAlongComesInWithoutMovingTheRows on Android.
    func testTheResultsKeepTheirPlaceAsTheOtherDeckComesIn() throws {
        // Found by its text; ru-sr has headwords that go above it.
        try keepsItsPlace("производ", inTexts: true)
    }

    func testTheHeadwordsKeepTheirPlaceAsTheOtherDeckComesIn() throws {
        try keepsItsPlace("домородац", inTexts: false)
    }

    private func keepsItsPlace(_ word: String, inTexts: Bool) throws {
        app.terminate()
        launch(["-uitest-decks-on-touch"])
        openSearch()
        if inTexts { app.shown(inText).tap(.value(inText, in: ["Включено", "1"])) }
        type("дом")
        // Before the scroll: its drags push older lines out of the touch log.
        XCTAssertTrue(eventually { (touchLog() ?? "").contains("deck ru-sr is read") }, "the deck of ru-sr was not read")
        XCTAssertTrue(app.inList(row(word)), "no row \(word)")
        let sections = app.descendants(matching: .any)["searchSections"].firstMatch
        let found = sections.label
        let shown = try app.collectionViews.firstMatch.snapshot()
        let top = listTop(shown)
        let before = try XCTUnwrap(rows(shown).filter { $0.frame.minY >= top }.min { $0.frame.minY < $1.frame.minY })
        XCTAssertFalse(before.label.contains("ru → sr"), "the hits of the deck learned alone")
        Reuse.post("rs.finist.reci.uitest-touch")
        XCTAssertTrue(eventually { (touchLog() ?? "").contains("app: armed") }, "the app did not hear that the next touch lets the deck in")
        // The title of the screen: a touch that changes nothing.
        app.staticTexts["Поиск"].firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        XCTAssertTrue(eventually(uiLoad) { sections.label != found }, "the hits of ru-sr did not come in")
        app.searchSettled()
        let now = try app.collectionViews.firstMatch.snapshot()
        let after = try XCTUnwrap(rows(now).first { $0.label == before.label }, "the list left «\(before.label)»")
        XCTAssertEqual(after.frame.minY, before.frame.minY, accuracy: 2, "where «\(before.label)» stands")
    }

    // One letter more is another search: it starts at its best hits, whatever was in view before.
    func testAnotherSearchAfterACardStartsAtTheTop() throws {
        openSearch()
        app.shown(inText).tap(.value(inText, in: ["Включено", "1"]))
        type("дом")
        // Far down, and found by "дома", too.
        open("производ")
        app.buttons["Назад"].firstMatch.tap(.shows(field))
        // The search runs again on the way back.
        app.searchSettled()
        XCTAssertTrue(row("производ").exists, "the place is kept over a card")
        type("а")
        XCTAssertEqual(field.value as? String, "дома")
        app.searchSettled()
        let title = app.descendants(matching: .any)["section:sr:words"].firstMatch
        XCTAssertTrue(title.exists, "the list is not at its top")
        let list = try app.collectionViews.firstMatch.snapshot()
        XCTAssertGreaterThanOrEqual(title.frame.minY, listTop(list) - 2)
    }

    // Below the letters, which lie over the list.
    private func listTop(_ list: XCUIElementSnapshot) -> CGFloat {
        let letters = app.descendants(matching: .any)["searchKeys"].firstMatch
        return letters.exists ? letters.frame.maxY : list.frame.minY
    }

    // The rows of the results.
    private func rows(_ s: XCUIElementSnapshot) -> [XCUIElementSnapshot] {
        (s.elementType == .button ? [s] : []) + s.children.flatMap(rows)
    }

    func testOneLetterMarksOnlyTheHeadword() {
        openSearch()
        type("к")
        open("ко")
        let m = someMarks()
        XCTAssertFalse(m.isEmpty)
        XCTAssertEqual(Set(m.map { plain($0) }), ["headword:к"], "the card has many a word with к")
    }

    // What is typed is marked in the rows found as on the cards they open: a headword by its
    // start, a translation in its language, only in the direction searched. A row tells its
    // marks in its value: "hit:дом|hitmeaning:дом".
    private func rowMarks(_ r: XCUIElement) -> [String] {
        let value = r.value as? String ?? ""
        return value.isEmpty ? [] : value.components(separatedBy: "|")
    }

    func testTheRowsFoundMarkWhatIsTypedAsTheCardsDo() {
        openSearch()
        type("дом")
        let home = row("дом")
        XCTAssertTrue(home.appears(within: uiWait), "no row дом")
        XCTAssertTrue(eventually { rowMarks(home).contains("hit:дом") }, "\(rowMarks(home))")
        // Russian only, with «Перевод»: кућа, found by its translation, is marked there, not in
        // its headword.
        app.buttons["dir:ru"].tap(.selected(app.buttons["dir:ru"]))
        app.shown(inText).tap(.value(inText, in: ["Включено", "1"]))
        clear()
        type("дом")
        let house = row("кућа")
        XCTAssertTrue(app.inList(house), "no row кућа")
        let m = rowMarks(house)
        XCTAssertFalse(m.isEmpty, "nothing marked in the row кућа")
        XCTAssertTrue(m.allSatisfy { plain($0) == "hitmeaning:дом" }, "\(m)")
        // A section of the reference by its title, as the topic marks it once opened.
        clear()
        type("падеж")
        let topic = row("Падежи: обзор")
        XCTAssertTrue(app.inList(topic), "no row of the topic")
        XCTAssertEqual(rowMarks(topic), ["hit:Падеж"])
    }

    func testATranslationFoundIsMarkedInTheTranslations() {
        openSearch()
        // Russian only: both ways the Serbian hits of дом come first, a hundred rows above кућа.
        app.buttons["dir:ru"].tap(.selected(app.buttons["dir:ru"]))
        app.shown(inText).tap(.value(inText, in: ["Включено", "1"]))
        type("дом")
        open("кућа")
        let m = someMarks()
        XCTAssertTrue(m.contains { plain($0) == "meaning:дом" }, "\(m)")
    }

    func testACardMarksWhatWasSearchedOnlyInTheLanguageAndTheDirectionSearched() {
        openSearch()
        app.shown(inText).tap(.value(inText, in: ["Включено", "1"]))
        // Plain Latin finds Serbian only: the Russian домашний of домаћи is not marked, though it
        // starts with the same letters read as Serbian.
        type("doma")
        open("домаћи")
        var m = someMarks()
        XCTAssertTrue(m.contains { plain($0) == "headword:дома" }, "\(m)")
        XCTAssertFalse(m.contains { $0.hasPrefix("meaning:") || $0.hasPrefix("translation:") }, "\(m)")
        app.buttons["Назад"].firstMatch.tap(.shows(field))
        // Russian to Serbian: the Serbian card found by its translation is marked in its
        // translations, not in its headword.
        app.buttons["dir:ru"].tap(.selected(app.buttons["dir:ru"]))
        clear()
        type("дом")
        open("кућа")
        m = someMarks()
        XCTAssertFalse(m.isEmpty)
        XCTAssertTrue(m.allSatisfy { plain($0).hasSuffix(":дом") }, "\(m)")
        XCTAssertFalse(m.contains { $0.hasPrefix("headword:") }, "\(m)")
    }

    func testATopicOpenedFromTheSearchMarksItsTitleAndTheCellsOfItsTables() {
        openSearch()
        type("падеж")
        let topic = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Падежи: обзор'")).firstMatch
        XCTAssertTrue(app.inList(topic))
        // The row bears the title too: the effect is the search gone, then the title is looked for.
        topic.tap(.hides(field))
        XCTAssertTrue(app.staticTexts["Падежи: обзор"].appears(within: uiWait))
        var m = someMarks()
        XCTAssertTrue(m.contains("title:Падеж"), "\(m)")
        app.buttons["Назад"].firstMatch.tap(.shows(field))
        // A Serbian word of a table, typed plain, with «Перевод». The list was scrolled down to
        // the topic and took the chips along: an empty field brings them back. The words left
        // out, the topic is near the top: on a small phone a long list hides it under the keyboard.
        // A country no other article names: Србија in many an article put the topic far down.
        clear()
        app.shown(inText).tap(.value(inText, in: ["Включено", "1"]))
        for kind in ["kind:words", "kind:compare"] {
            let chip = app.descendants(matching: .any)[kind].firstMatch
            app.shown(chip).tap(.value(chip, in: ["Выключено", "0"]))
        }
        type("ukrajin")
        XCTAssertTrue(app.inList(topic, timeout: uiWait))
        // The row bears the title too: the effect is the search gone, then the title is looked for.
        topic.tap(.hides(field))
        XCTAssertTrue(app.staticTexts["Падежи: обзор"].appears(within: uiWait))
        m = someMarks()
        XCTAssertTrue(m.contains { plain($0) == "cell:украјин" || plain($0) == "cell:ukrajin" }, "\(m)")
        XCTAssertFalse(m.contains { $0.hasPrefix("title:") }, "\(m)")
    }

    func testACardOpenedFromTheMarkedCardMarksNothing() {
        openSearch()
        type("кућ")
        open("кућа")
        XCTAssertFalse(someMarks().isEmpty)
        // Its synonym дом opens its own card, which is no longer the one searched. The link
        // carries the stress mark: "до́м ›".
        let link = app.buttons.matching(NSPredicate(format: "label BEGINSWITH[d] 'дом ›'")).firstMatch
        XCTAssertTrue(link.appears(within: uiWait))
        let before = app.staticTexts["headword"].label
        // While the card of дом is pushed over this one, both are in the tree: the label read
        // through the plain query of the headword then fails the test, and the marks read below
        // may be the ones of this card. The push is over once this card has left the tree.
        func headword(_ op: String) -> XCUIElement {
            app.staticTexts.matching(NSPredicate(format: "identifier == 'headword' AND label \(op) %@", before)).firstMatch
        }
        let card = headword("!="), old = headword("==")
        app.shown(link).tap(Effect(what: "the card of дом alone") { card.exists && !old.exists })
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiWait))
        XCTAssertEqual(marks(), [])
    }

    func testNoChipHasATickTheTranslationChipLooksAsTheOthers() {
        openSearch()
        // The last chip of a row wider than a phone.
        let off = app.shown(inText).frame.width
        inText.tap(.value(inText, in: ["Включено", "1"]))
        XCTAssertEqual(inText.frame.width, off, accuracy: 0.5, "the chip grows no tick")
    }

    // The rows of letters on screen, by a letter of each: a single row takes the name of the
    // whole panel for VoiceOver, and loses its own.
    private func rows() -> [String] {
        ["ћирилица", "latinica"].filter { letter($0).exists }
    }

    private func letter(_ row: String) -> XCUIElement { app.buttons[row == "latinica" ? "letter:č" : "letter:ђ"] }

    func testTheLettersShowTheAlphabetOfTheLastLetterTypedElseOfTheKeyboard() {
        openSearch()
        XCTAssertEqual(rows(), ["ћирилица", "latinica"], "a keyboard of no known language: both")
        type("k")
        XCTAssertTrue(letter("ћирилица").waitForNonExistence(timeout: uiWait))
        XCTAssertEqual(rows(), ["latinica"])
        field.typeText("у")
        XCTAssertTrue(letter("ћирилица").appears(within: uiWait))
        XCTAssertEqual(rows(), ["ћирилица"])
        clear()
        XCTAssertEqual(rows(), ["ћирилица"], "an empty field keeps the row")

        // A keyboard of a known language, before any letter: its alphabet; a letter typed tells
        // more than the keyboard.
        app.terminate()
        launch(["-uitest-keyboard", "sr-Latn"])
        openSearch()
        XCTAssertEqual(rows(), ["latinica"])
        type("ж")
        XCTAssertTrue(letter("ћирилица").appears(within: uiWait))
        XCTAssertEqual(rows(), ["ћирилица"])
    }
}
