import XCTest

// One's own decks and lists in «Мои колоды», each changed in its place. The counterpart of
// MyDecksUiTest.kt and web/tests/ui/decks.test.mjs.
final class MyDecksUITests: XCTestCase {
    private let app = XCUIApplication()
    private var back: XCUIElement { app.buttons["importBack"] }
    private var title: XCUIElement { app.staticTexts["deckTitle"] }
    private var ask: XCUIElement { app.alerts.firstMatch }
    // A field that grows with its text is a text view for XCUITest.
    private func field(_ id: String) -> XCUIElement { app.descendants(matching: .any)[id].firstMatch }
    private func word(_ text: String) -> XCUIElement { app.buttons["word:" + text] }
    private func tap(_ id: String, _ effect: Effect) { app.shown(app.buttons[id].firstMatch).tap(effect) }

    override func setUp() { super.setUp(); continueAfterFailure = false }

    private func launch(_ arguments: [String] = []) {
        app.launchArguments = fresh + arguments
        app.launch()
        openMyDecks(.shows(app.buttons["makeList"]))
    }
    private func openMyDecks(_ effect: Effect) {
        app.openSettingsRoot()
        tap("myDecks", effect)
    }
    // At the right end of a field, whose margin takes no focus; the text it held goes.
    private func type(_ id: String, _ text: String) {
        let el = app.shown(field(id))
        if !Effect.focus(el).holds() { el.tap(at: CGVector(dx: 0.9, dy: 0.5), .focus(el)) }
        let old = el.value as? String ?? "", empty = old == el.placeholderValue
        el.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: empty ? 0 : old.count) + text)
    }
    private func message(_ text: String) {
        let told = app.staticTexts["importMessage"]
        XCTAssertTrue(eventually { told.exists && told.label == text }, "no «\(text)»")
    }
    // A list of these words, saved and open as a deck.
    private func make(_ name: String, _ words: String) {
        // The words may come below the first screen with large letters.
        tap("makeList", .shows(field("listName")))
        type("listWords", words)
        type("listName", name + "\n")
        tap("saveList", .shows(title))
        XCTAssertEqual(title.label, name)
    }
    private func answer(_ question: String, _ button: String, _ effect: Effect) {
        XCTAssertEqual(ask.label, question)
        ask.buttons[button].tap(effect)
        XCTAssertTrue(eventually { !ask.exists })
    }

    func testAWordIsCorrectedInItsPlaceAndACorrectionIsLeftOnlyAfterAQuestion() {
        let question = "Исправление не сохранено. Закрыть без него?"
        launch()
        make("Слова", "pospanko - соня\nzvrk - юла")
        XCTAssertEqual(app.shown(word("pospanko")).label, "pospanko, соня")
        word("pospanko").tap(.shows(field("editWord")))
        type("editWord", "\n")
        message("Впишите и слово, и перевод")
        type("editWord", "spavalica\n")
        message("Изменения сохранены")
        XCTAssertTrue(app.shown(word("spavalica")).exists)
        XCTAssertFalse(field("editWord").exists)

        word("spavalica").tap(.shows(field("editMeaning")))
        type("editMeaning", "засоня")
        back.tap(.shows(ask))
        answer(question, "Отмена", .hides(ask))
        XCTAssertEqual(field("editMeaning").value as? String, "засоня")
        back.tap(.shows(ask))
        answer(question, "Закрыть", .hides(field("editMeaning")))
        // An editor with nothing typed closes at once.
        app.shown(word("zvrk")).tap(.shows(field("editMeaning")))
        back.tap(.hides(field("editMeaning")))
        XCTAssertFalse(ask.exists)
        XCTAssertEqual(app.shown(word("spavalica")).label, "spavalica, соня")
    }

    func testAWordIsRemovedAfterAQuestionAndTheLastOneStays() {
        launch()
        make("Слова", "pospanko - соня\nzvrk - юла")
        app.shown(word("pospanko")).tap(.shows(app.buttons["removeWord"]))
        tap("removeWord", .shows(ask))
        XCTAssertFalse(ask.staticTexts["Прогресс и звезда этого слова пропадут."].exists, "it has none")
        answer("Убрать «pospanko» из колоды?", "Убрать", .hides(ask))
        message("Изменения сохранены")
        XCTAssertFalse(word("pospanko").exists || field("editWord").exists)
        app.shown(word("zvrk")).tap(.shows(app.buttons["removeWord"]))
        tap("removeWord", Effect(what: "the last word to be kept") {
            self.app.staticTexts["importMessage"].exists && self.app.staticTexts["importMessage"].label.hasPrefix("В колоде должно остаться хотя бы одно слово")
        })
        XCTAssertFalse(ask.exists)
        back.tap(.shows(word("zvrk")))
    }

    func testWordsAreAddedToADeckApartFromANewListAndAreNotLostWithoutAQuestion() {
        launch()
        make("Слова", "pospanko - соня")
        tap("addToDeck", .shows(field("listWords")))
        XCTAssertEqual(app.staticTexts["listDeck"].label, "Слова")
        XCTAssertFalse(field("listName").exists)
        XCTAssertTrue(eventually { !self.title.exists }, "VoiceOver reads the form alone")
        type("listWords", "Pospanko - засоня\nzvrk - юла")
        // The row may come below the screen, where it does not exist yet.
        tap("addListWords", Effect(what: "the typed words to leave their field") {
            self.field("listWords").exists && (self.field("listWords").value as? String ?? "").isEmpty
        })
        XCTAssertTrue(app.shown(field("listMeaning-zvrk")).exists)
        XCTAssertFalse(field("listMeaning-Pospanko").exists)
        back.tap(.hides(field("listWords")))
        XCTAssertTrue(title.appears(within: uiWait))
        back.tap(.shows(app.buttons["importFamily"]))
        tap("makeList", .shows(field("listName")))
        XCTAssertFalse(field("listMeaning-zvrk").exists, "a draft of its own")
        back.tap(.hides(field("listName")))
        tap("importFamily", .shows(title))
        tap("addToDeck", .shows(field("listWords")))
        back.tap(.hides(field("listWords")))
        XCTAssertTrue(title.appears(within: uiWait))
        back.tap(.shows(app.buttons["importFamily"]))
        back.tap(.shows(ask))
        answer("Слова не добавлены. Закрыть и потерять их?", "Отмена", .hides(ask))
        tap("importFamily", .shows(title))
        tap("addToDeck", .shows(field("listWords")))
        tap("saveList", .hides(field("listWords")))
        message("Добавлено слов: 1")
        XCTAssertEqual(app.shown(word("zvrk")).label, "zvrk, юла")
        back.tap(.shows(app.buttons["importFamily"]))
        back.tap(.hides(back))
    }

    func testTheLanguagesStandInOneRowAreSearchedOverTheKeyboardAndTradePlaces() {
        launch()
        make("Слова", "pospanko - соня")
        let learn = app.buttons["learnedLanguage"], from = app.buttons["translationLanguage"], head = app.buttons["choice:head"]
        let search = app.textFields["choice:search"], german = app.buttons["choice:de"]
        XCTAssertEqual(app.shown(learn).frame.minY, from.frame.minY, accuracy: 1)
        XCTAssertLessThan(learn.frame.maxX, from.frame.minX)
        func reads(_ field: XCUIElement, _ name: String) -> Effect { Effect(what: "\(field) to read \(name)") { field.exists && field.label.hasSuffix(", " + name) } }
        learn.tap(.shows(head))
        XCTAssertEqual(head.label, "сербский")
        XCTAssertFalse(app.keyboards.firstMatch.exists, "the list is seen first")
        app.buttons["choice:ru"].tap(reads(learn, "русский"))
        XCTAssertTrue(eventually { reads(from, "сербский").holds() }, from.label)
        message("Изменения сохранены")
        from.tap(.shows(search))
        search.takeFocus()
        search.typeText("немец")
        XCTAssertTrue(eventually { german.exists && !self.app.buttons["choice:en"].exists })
        let keyboard = app.keyboards.firstMatch
        if keyboard.exists { XCTAssertLessThanOrEqual(german.frame.maxY, keyboard.frame.minY + 1) }
        XCTAssertLessThan(head.frame.maxY, search.frame.midY, "the present value stays on top")
        search.typeText(" нет такого")
        XCTAssertTrue(app.staticTexts["choice:none"].appears(within: uiWait))
        search.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 11))
        german.tap(reads(from, "немецкий"))

        // Enter takes the best match, also when it is the language chosen already.
        from.tap(.shows(search))
        search.takeFocus()
        search.typeText("немец\n")
        XCTAssertTrue(eventually { !head.exists }, "the list folds")
        XCTAssertTrue(reads(from, "немецкий").holds(), from.label)
        // With nothing found it takes none.
        from.tap(.shows(search))
        search.takeFocus()
        search.typeText("нет такого\n")
        XCTAssertTrue(app.staticTexts["choice:none"].appears(within: uiWait))
        XCTAssertTrue(head.exists)
        head.tap(.hides(head))
        XCTAssertTrue(reads(from, "немецкий").holds(), from.label)
    }

    func testANameIsTypedOverInItsPlace() {
        launch()
        make("Слова", "pospanko - соня")
        XCTAssertEqual(app.buttons["renameDeck"].label, "Переименовать")
        app.buttons["renameDeck"].tap(.shows(field("deckName")))
        type("deckName", "  ")
        app.buttons["saveName"].tap(.shows(app.staticTexts["importMessage"]))
        message("Введите название колоды")
        type("deckName", "К пятнице\n")
        XCTAssertTrue(title.appears(within: uiWait))
        XCTAssertEqual(title.label, "К пятнице")
    }

    func testALongDeckIsDrawnInPortionsAndSearched() {
        let rows = (0..<101).map { "reč\($0)\tслово \($0)" }.joined(separator: "\n")
        app.launchEnvironment["RECI_IMPORT_FIXTURE"] = Data(("#separator:tab\n" + rows).utf8).base64EncodedString()
        app.launchEnvironment["RECI_IMPORT_PICKER"] = "1"
        launch()
        tap("fromFile", .shows(app.buttons["importFile"]))
        tap("importFile", .shows(app.buttons["Поменять поля местами"]))
        tap("previewImport", .shows(app.staticTexts["Аудио и изображения не импортируются."]))
        for (id, tag) in [("learnedLanguage", "sr"), ("translationLanguage", "ru")] {
            let line = app.searchFields.firstMatch
            tap(id, .shows(line))
            line.takeFocus()
            line.typeText(tag)
            app.buttons["languageCode"].tap(.hides(line))
        }
        tap("saveImport", .shows(title))
        let more = app.buttons["moreWords"]
        type("findWord", "слово 77\n")
        XCTAssertTrue(eventually { !self.word("reč0").exists })
        XCTAssertEqual(app.shown(word("reč77")).label, "reč77, слово 77")
        XCTAssertFalse(more.exists)
        type("findWord", "нет такого\n")
        XCTAssertTrue(app.staticTexts["noWords"].appears(within: uiWait))
        type("findWord", "\n")
        XCTAssertEqual(app.shown(more).label, "Показать ещё: 50")
        more.tap(.hides(more))
        // The next portion is drawn above the button, which tells how many are left.
        XCTAssertEqual(app.shown(more).label, "Показать ещё: 1")
    }

    // As one gathers the words of a lesson: found in the search, starred on their pages, made a list.
    func testWordsFoundInTheSearchBecomeAListByWayOfTheFavouritesWhichAreThenCleared() {
        app.launchArguments = fresh
        app.launch()
        let star = field("favStar"), search = app.textFields["searchField"], card = app.buttons["next"].firstMatch
        let words = ["кућа", "пас"]
        for word in words {
            app.openFound(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch, by: word, .shows(app.staticTexts["headword"]))
            XCTAssertFalse(star.isSelected, word)
            star.tap(.selected(star))
            app.buttons["back"].firstMatch.tap(.shows(search))
            app.buttons["back"].firstMatch.tap(.shows(card))
        }
        openMyDecks(.shows(app.buttons["makeList"]))
        tap("makeList", .shows(field("listWords")))
        type("listName", "К уроку\n")
        tap("addListFavourites", .unseen("the rows may come below the screen"))
        XCTAssertTrue(app.shown(app.staticTexts["Слов: 2"]).exists)
        tap("saveList", .shows(title))
        back.tap(.shows(app.buttons["importFamily"]))
        back.tap(.hides(back))
        app.buttons["back"].firstMatch.tap(.shows(card))

        star.press(forDuration: 1.0, .shows(app.staticTexts["Избранное · 2"]))
        app.shown(app.buttons["clearFav"]).tap(.shows(ask))
        answer("Убрать из избранного 2 карточки?", "Очистить", .shows(app.staticTexts["Избранное · 0"]))
        app.buttons["back"].firstMatch.tap(.shows(card))
        openMyDecks(.shows(app.buttons["importFamily"]))
        tap("importFamily", .shows(title))
        XCTAssertEqual(title.label, "К уроку")
        for text in words { XCTAssertTrue(app.shown(word(text)).exists, text) }
    }

    // Home first: an app writes what is typed as it leaves the foreground.
    func testWhatIsTypedIntoADeckOutlivesTheApp() {
        launch()
        make("Слова", "pospanko - соня\nzvrk - юла")
        app.shown(word("zvrk")).tap(.shows(field("editMeaning")))
        type("editMeaning", "волчок")
        app.comeBack()
        app.terminate()
        app.launchArguments = ["-uitest", "-AppleLanguages", "(ru)"]
        app.launch()
        openMyDecks(.shows(title))
        XCTAssertEqual(title.label, "Слова")
        XCTAssertEqual(app.shown(field("editMeaning")).value as? String, "волчок")
        back.tap(.shows(ask))
    }

    // On every device the tests run on, the small one and the iPad among them.
    func testTheFirstViewAndADeckFitWithUsualAndWithLargeLetters() {
        for size in ["UICTContentSizeCategoryL", "UICTContentSizeCategoryAccessibilityXXL"] {
            launch(["-UIPreferredContentSizeCategoryName", size])
            let plates = ["makeList", "fromFile", "openCatalogue"].map { app.buttons[$0] }
            for plate in plates { XCTAssertTrue(app.shown(plate).exists, size) }
            let frames = plates.map(\.frame)
            for (above, plate) in zip(frames, frames.dropFirst()) {
                XCTAssertEqual(plate.height, frames[0].height, accuracy: 1, "\(size): \(frames)")
                XCTAssertEqual(plate.width, frames[0].width, accuracy: 1, "\(size): \(frames)")
                XCTAssertGreaterThan(plate.minY, above.maxY, "\(size): \(frames)")
            }
            make("Очень длинное название списка, которому мало одной строки", "pospanko - соня")
            let pencil = app.buttons["renameDeck"].frame, name = title.frame
            XCTAssertGreaterThanOrEqual(pencil.minX, name.maxX - 1, "\(size): \(pencil) \(name)")
            XCTAssertLessThanOrEqual(pencil.midY, name.midY + 2, "\(size): \(pencil) \(name)")
            if size == "UICTContentSizeCategoryL" { XCTAssertEqual(pencil.midY, name.minY + 14, accuracy: 6, "at the first line: \(pencil) \(name)") }
            XCTAssertGreaterThanOrEqual(min(pencil.width, pencil.height), 43.9, "\(size): \(pencil)")
            for id in ["learnedLanguage", "translationLanguage", "studyColumns", "addToDeck", "word:pospanko", "deleteDeck"] {
                XCTAssertTrue(app.shown(app.buttons[id].firstMatch).exists, "\(id), \(size)")
            }
        }
    }
}
