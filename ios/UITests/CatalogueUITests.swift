import CryptoKit
import XCTest

// The catalogue of Anki decks in «Мои колоды», as CatalogueUiTest.kt: a deck added from it, one
// taken from its page by hand, a dead link and the two messages. The app gets the list and the
// file of the deck from the environment (DeckImportUITest) and asks no site.
final class CatalogueUITests: XCTestCase {
    private let app = XCUIApplication()
    private let raw = "https://raw.githubusercontent.com/ana/deck/0123456789abcdef0123456789abcdef01234567/words.tsv"
    // The catalogue names the fields the other way round than they stand.
    private let deck = Data("#separator:tab\n#columns:Front\tBack\nbread\tpain\nmilk\tlait\n".utf8)

    override func setUp() { super.setUp(); continueAfterFailure = false }

    private func launch(status: Int = 200, sum: String? = nil, listed: Bool = true) throws {
        func entry(_ id: String, _ from: String, _ title: String, _ more: [String: Any]) -> [String: Any] {
            ["id": id, "learn": "sr", "from": from, "title": title, "author": "Ana", "licence": NSNull(), "kind": "vocabulary",
             "about": ["ru": "Слова по темам", "sr": "Речи по темама", "en": "Words by topic"]].merging(more) { $1 }
        }
        let hash = SHA256.hash(data: deck).map { String(format: "%02x", $0) }.joined()
        let list: [String: Any] = ["format": 1, "decks": [
            // The same page as the deck of Boris, and before it: only the id tells the two apart.
            entry("sr-en-hand", "en", "Deck of Vera", ["page": "https://ankiweb.net/shared/info/1"]),
            entry("sr-ru-words", "ru", "Deck of Ana", ["page": "https://github.com/ana/deck", "file": raw, "size": deck.count, "sha256": sum ?? hash,
                "level": "A1", "cards": 12, "licence": "CC BY 4.0", "fields": ["word": "Back", "meaning": "Front"]]),
            entry("sr-ru-hand", "ru", "Deck of Boris", ["page": "https://ankiweb.net/shared/info/1"]),
            entry("fr-uk-hand", "uk", "Deck of Denis", ["learn": "fr", "page": "https://ankiweb.net/shared/info/2"]),
        ]]
        app.launchEnvironment["RECI_CATALOGUE"] = !listed ? nil : String(decoding: try JSONSerialization.data(withJSONObject: list), as: UTF8.self)
        app.launchEnvironment["RECI_CATALOGUE_STATUS"] = String(status)
        app.launchEnvironment["RECI_IMPORT_FIXTURE"] = deck.base64EncodedString()
        app.launchEnvironment["RECI_IMPORT_PICKER"] = "1"
        app.launchArguments = fresh
        app.launch()
        app.openSettingsRoot()
        app.shown(app.buttons["myDecks"].firstMatch).tap(.shows(app.buttons["fromFile"]))
    }
    private func tap(_ id: String, _ effect: Effect) { app.shown(app.buttons[id].firstMatch).tap(effect) }
    private func text(_ part: String) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", part)).firstMatch
    }
    // The first screens of an import, by what stands high on them: on an iPhone SE the button that
    // goes on is below the edge, and a form does not make it until it is scrolled to.
    private var fields: XCUIElement { app.buttons["Поменять поля местами"] }
    private var review: XCUIElement { app.staticTexts["Аудио и изображения не импортируются."] }
    // The decks stand under the way to AnkiWeb and the filters: a small screen may not have made them.
    private func openCatalogue() {
        tap("openCatalogue", .shows(app.buttons["ankiWebFile"]))
        XCTAssertTrue(app.shown(app.staticTexts["deck:sr-ru-words"]).exists)
    }
    // The entries of a filter unfold from its field, which then shows the one chosen.
    private func entry(_ label: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:' AND identifier != 'choice:head' AND label == %@", label)).firstMatch
    }
    private func pick(_ id: String, _ label: String) {
        let field = app.buttons[id].firstMatch
        tap(id, .shows(app.buttons["choice:head"]))
        entry(label).tap(Effect(what: "\(label) in \(id)") { field.exists && field.label.hasSuffix(", " + label) })
    }
    // The deck saved opens; one of the catalogue is not offered for it. Then back to the first view.
    private func saveKnown(_ title: String) {
        let head = app.staticTexts["deckTitle"]
        tap("saveImport", .shows(head))
        XCTAssertEqual(head.label, title)
        XCTAssertTrue(app.shown(app.buttons["deleteDeck"]).exists)
        XCTAssertFalse(app.buttons["offerThis"].exists, "it is in the catalogue")
        app.buttons["importBack"].tap(.hides(head))
    }
    private func type(_ field: XCUIElement, _ text: String) {
        app.shown(field).takeFocus()
        field.typeText(text)
    }

    func testTheCatalogueOpensWithTheDecksOfAllLanguagesAndBackLeavesItForMyDecks() throws {
        try launch()
        tap("openCatalogue", .shows(app.buttons["ankiWebFile"]))
        XCTAssertTrue(app.shown(app.staticTexts["deck:sr-en-hand"]).exists, "a deck of another pair")
        XCTAssertTrue(app.shown(app.staticTexts["deck:sr-ru-words"]).exists)
        XCTAssertTrue(text("Слова · A1 · Карточек: 12 · ").exists)
        XCTAssertTrue(text("Автор: Ana · Лицензия: CC BY 4.0").exists)
        XCTAssertTrue(app.shown(app.buttons["deckFile:sr-ru-hand"]).exists)
        XCTAssertFalse(app.buttons["deckGet:sr-ru-hand"].exists)
        app.buttons["importBack"].tap(.shows(app.buttons["fromFile"]))
    }

    func testThePageOfADeckStandsBesideItsTitleAndTheFlagBesideItsMainButton() throws {
        try launch()
        openCatalogue()
        for (id, main, page) in [("sr-ru-words", "deckGet:", "https://github.com/ana/deck"), ("sr-ru-hand", "deckFile:", "https://ankiweb.net/shared/info/1")] {
            let link = app.descendants(matching: .any)["deckPage:" + id].firstMatch, flag = app.buttons["deckFlag:" + id]
            for (icon, name, beside) in [(link, "Страница колоды", app.staticTexts["deck:" + id]), (flag, "Сообщить о проблеме", app.buttons[main + id])] {
                let at = app.shown(icon).frame, left = beside.frame
                XCTAssertEqual(icon.label, name)
                XCTAssertLessThanOrEqual(left.maxX, at.minX + 0.1, "\(id): \(left) \(at)")
                XCTAssertTrue(left.minY < at.maxY && at.minY < left.maxY, "\(id): \(left) \(at)")
                XCTAssertGreaterThanOrEqual(min(at.width, at.height), 43.9, "\(id): \(at)")
            }
            XCTAssertEqual(app.shown(link).value as? String, page)
        }
        tap("deckFlag:sr-ru-hand", .shows(app.buttons["problem:other"]))
        XCTAssertTrue(app.staticTexts["Deck of Boris"].exists)
    }

    func testAFilterOffersTheLanguagesWithDecksUnderTheOtherAndTheDecksGoByTheNames() throws {
        try launch()
        openCatalogue()
        XCTAssertTrue(text("сербский → русский").exists)
        // Side by side.
        let learn = app.shown(app.buttons["filter:learn"]).frame, from = app.buttons["filter:from"].frame
        XCTAssertEqual(learn.minY, from.minY, accuracy: 1)
        XCTAssertLessThan(learn.maxX, from.minX)
        // Any translation: the English one stands before the Russian ones.
        pick("filter:learn", "сербский (3)")
        let english = app.shown(app.staticTexts["deck:sr-en-hand"]), russian = app.staticTexts["deck:sr-ru-words"]
        XCTAssertTrue(!russian.exists || russian.frame.minY > english.frame.minY)
        pick("filter:from", "английский (1)")
        XCTAssertTrue(eventually { !app.staticTexts["deck:sr-ru-words"].exists }, "a deck the filter does not let through")
        XCTAssertTrue(app.shown(app.staticTexts["deck:sr-en-hand"]).exists)
        // The languages learned that have a deck with an English translation.
        tap("filter:learn", .shows(app.buttons["choice:head"]))
        XCTAssertTrue(entry("любой (1)").exists)
        XCTAssertEqual(app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'choice:' AND identifier != 'choice:head'")).count, 1, "French has no such deck")
    }

    func testTheWayToAnkiWebStandsWithTheListOrWithoutItAndAFileFromThereIsOfNoDeckListed() throws {
        for listed in [true, false] {
            try launch(listed: listed)
            tap("openCatalogue", .shows(app.buttons["ankiWebFile"]))
            let link = app.descendants(matching: .any)["ankiWeb"].firstMatch
            XCTAssertEqual(app.shown(link).value as? String, "https://ankiweb.net/shared/decks")
            if listed {
                let filter = app.shown(app.buttons["filter:learn"])
                XCTAssertLessThan(link.frame.maxY, filter.frame.minY)
            } else {
                XCTAssertTrue(text("Каталог не загрузился").exists)
                XCTAssertFalse(app.buttons["filter:learn"].exists)
            }
            tap("ankiWebFile", .shows(fields))
            tap("previewImport", .shows(review))
            XCTAssertEqual((app.shown(app.textFields["deckName"]).value as? String)?.hasPrefix("Deck of"), false)
        }
    }

    func testADeckIsAddedWithTheFieldsTheLanguagesAndTheNameOfTheCatalogue() throws {
        try launch()
        openCatalogue()
        tap("deckGet:sr-ru-words", .shows(app.staticTexts["pain — bread"]))
        tap("previewImport", .shows(review))
        XCTAssertEqual(app.shown(app.textFields["deckName"]).value as? String, "Deck of Ana")
        saveKnown("Deck of Ana")
        openCatalogue()
        XCTAssertTrue(app.staticTexts["deckAdded:sr-ru-words"].exists)
        XCTAssertFalse(app.staticTexts["deckAdded:sr-ru-hand"].exists)
    }

    func testADeckOfAPageIsAddedFromTheFileChosenByHand() throws {
        try launch()
        openCatalogue()
        tap("deckFile:sr-ru-hand", .shows(fields))
        tap("previewImport", .shows(review))
        XCTAssertEqual(app.shown(app.textFields["deckName"]).value as? String, "Deck of Boris")
        saveKnown("Deck of Boris")
    }

    // A new start that keeps the files of the app.
    private func relaunch() {
        app.terminate()
        app.launchArguments = ["-uitest", "-AppleLanguages", "(ru)"]
        app.launch()
        app.openSettingsRoot()
    }

    func testAnImportTakenUpAgainIsStillOfTheDeckOfTheCatalogue() throws {
        try launch()
        openCatalogue()
        for (id, sample, title) in [("deckGet:sr-ru-words", "pain — bread", "Deck of Ana"), ("deckFile:sr-ru-hand", "", "Deck of Boris")] {
            tap(id, .shows(fields))
            relaunch()
            tap("myDecks", .shows(app.buttons["resumeImport"]))
            tap("resumeImport", .shows(fields))
            if !sample.isEmpty { XCTAssertTrue(app.shown(app.staticTexts[sample]).exists) }
            tap("previewImport", .shows(review))
            XCTAssertEqual(app.shown(app.textFields["deckName"]).value as? String, title)
            saveKnown(title)
            openCatalogue()
        }
    }

    func testALinkLeftByADownloadIsCheckedLikeANewOne() throws {
        try launch(sum: String(repeating: "a", count: 64))
        openCatalogue()
        app.launchEnvironment["RECI_IMPORT_HANDOFF"] = "link"
        app.launchEnvironment["RECI_IMPORT_LINK"] = raw
        relaunch()
        tap("myDecks", .shows(app.buttons["importFile"]))
        tap("downloadImport", .shows(app.staticTexts["deadDeck"]))
        XCTAssertTrue(text("изменился после нашей проверки").exists)
        XCTAssertTrue(app.descendants(matching: .any)["changedPage"].firstMatch.exists)
        XCTAssertFalse(fields.exists)
    }

    func testADeadLinkIsToldOfByItselfAndAMessageHasTheAnswerChosen() throws {
        try launch(status: 404)
        openCatalogue()
        let told = app.staticTexts["deadDeck"], report = app.buttons["flagFailed"]
        tap("deckGet:sr-ru-words", .shows(told))
        XCTAssertTrue(text("по ссылке больше нет").exists)
        report.tap(.shows(app.buttons["problem:dead"]))
        XCTAssertTrue(app.buttons["problem:dead"].isSelected)
        app.buttons["importBack"].tap(.hides(app.buttons["problem:dead"]))
        XCTAssertFalse(told.exists)
        tap("deckGet:sr-ru-words", .shows(report))
        XCTAssertFalse(told.exists, "counted once")
        report.tap(.shows(app.buttons["problem:dead"]))
        tap("catalogueSend", .shows(app.descendants(matching: .any)["sentToast"].firstMatch))
        XCTAssertTrue(app.shown(app.staticTexts["deck:sr-ru-words"]).exists)
    }

    func testAFileOtherThanTheOneCheckedIsNotAdded() throws {
        try launch(sum: String(repeating: "a", count: 64))
        openCatalogue()
        tap("deckGet:sr-ru-words", .shows(app.staticTexts["deadDeck"]))
        XCTAssertTrue(text("изменился после нашей проверки").exists)
        XCTAssertTrue(app.descendants(matching: .any)["changedPage"].firstMatch.exists)
        XCTAssertFalse(fields.exists)
    }

    func testWithoutAnAnswerNothingIsTold() throws {
        try launch(status: 0)
        openCatalogue()
        tap("deckGet:sr-ru-words", .shows(app.buttons["flagFailed"]))
        XCTAssertTrue(text("Не удалось скачать колоду").exists)
        XCTAssertFalse(app.staticTexts["deadDeck"].exists)
        app.buttons["flagFailed"].tap(.shows(app.buttons["problem:load"]))
        XCTAssertTrue(app.buttons["problem:load"].isSelected)
    }

    func testADownloadIsCancelledBackToTheCatalogue() throws {
        try launch(status: -1)
        openCatalogue()
        let cancel = app.buttons["Отмена"].firstMatch
        tap("deckGet:sr-ru-words", .shows(cancel))
        XCTAssertTrue(app.staticTexts["Загрузка колоды…"].exists)
        cancel.tap(.hides(app.staticTexts["Загрузка колоды…"]))
        XCTAssertTrue(app.shown(app.staticTexts["deck:sr-ru-words"]).exists)
        XCTAssertFalse(app.buttons["flagFailed"].exists)
    }

    func testAProblemIsChosenBeforeItIsSentAndAWrongEmailIsCaught() throws {
        try launch()
        openCatalogue()
        tap("deckFlag:sr-ru-words", .shows(app.buttons["problem:other"]))
        let error = app.staticTexts["catalogueError"]
        tap("catalogueSend", .shows(error))
        XCTAssertEqual(error.label, "Выберите, что не так")
        let other = app.buttons["problem:other"]
        app.shown(other).tap(.selected(other))
        type(app.textFields["catalogueEmail"], "ana@\n")
        tap("catalogueSend", Effect(what: "the wrong address named") { error.exists && error.label == "Проверьте адрес почты" })
        leave("Отмена", .hides(app.alerts.firstMatch))
        XCTAssertTrue(app.shown(other).isSelected)
        // Ended without a question, the app has the message again.
        app.comeBack()
        relaunch()
        tap("myDecks", .shows(other))
        XCTAssertTrue(app.staticTexts["Deck of Ana"].exists)
        XCTAssertTrue(app.shown(other).isSelected)
        XCTAssertEqual(app.shown(app.textFields["catalogueEmail"]).value as? String, "ana@")
        leave("Закрыть", .shows(app.buttons["fromFile"]))
    }
    // Back from a message with something in it, by this answer to the question.
    private func leave(_ button: String, _ effect: Effect) {
        let ask = app.alerts.firstMatch
        app.buttons["importBack"].tap(.shows(ask))
        XCTAssertEqual(ask.label, "Сообщение не отправлено. Закрыть без него?")
        ask.buttons[button].tap(effect)
        XCTAssertTrue(eventually { !ask.exists })
    }

    func testTheCatalogueStaysAtItsPlaceUnderAMessage() throws {
        try launch()
        openCatalogue()
        let deck = app.shown(app.staticTexts["deck:sr-ru-hand"]), flag = app.shown(app.buttons["deckFlag:sr-ru-hand"])
        let before = deck.frame.minY
        let problem = app.buttons["problem:other"]
        flag.tap(.shows(problem))
        XCTAssertTrue(eventually { !deck.exists }, "VoiceOver reads the message alone")
        app.buttons["importBack"].tap(.hides(problem))
        XCTAssertTrue(deck.appears(within: uiWait))
        XCTAssertEqual(deck.frame.minY, before, accuracy: 1)
    }

    private func addOwn() {
        tap("fromFile", .shows(app.buttons["importFile"]))
        tap("importFile", .shows(fields))
        tap("previewImport", .shows(review))
        for id in ["learnedLanguage", "translationLanguage"] {
            let field = app.searchFields.firstMatch
            tap(id, .shows(field))
            field.takeFocus()
            field.typeText(id == "learnedLanguage" ? "fr" : "en")
            app.buttons["languageCode"].tap(.hides(field))
        }
        tap("saveImport", .shows(app.staticTexts["deckTitle"]))
    }

    func testBackTakesOneStepThroughEveryViewOfMyDecks() throws {
        try launch()
        addOwn()
        let back = app.buttons["importBack"], file = app.buttons["importFile"], first = app.buttons["fromFile"], deck = app.staticTexts["deck:sr-en-hand"]
        let filter = app.buttons["filter:from"], words = app.descendants(matching: .any)["listWords"].firstMatch
        // The preview, then the fields, then where the file was chosen.
        func backFromAFile(_ id: String, _ from: XCUIElement) {
            tap(id, .shows(fields))
            tap("previewImport", .shows(review))
            back.tap(.shows(fields))
            back.tap(.hides(fields))
            XCTAssertTrue(app.shown(from).exists)
        }
        let link = app.textFields["offerLink"]
        tap("offerThis", .shows(link))
        back.tap(.hides(link))
        tap("addToDeck", .shows(words))
        back.tap(.hides(words))
        XCTAssertTrue(app.shown(app.buttons["offerThis"]).exists)
        back.tap(.shows(app.buttons["importFamily"].firstMatch))

        tap("openCatalogue", .shows(app.buttons["ankiWebFile"]))
        pick("filter:from", "английский (1)")
        tap("deckFlag:sr-en-hand", .shows(app.buttons["problem:other"]))
        back.tap(.hides(app.buttons["problem:other"]))
        XCTAssertTrue(app.shown(deck).exists)
        backFromAFile("deckFile:sr-en-hand", deck)
        XCTAssertTrue(app.shown(filter).label.hasSuffix(", английский (1)"), "at the same filters")
        back.tap(.hides(filter))

        tap("fromFile", .shows(file))
        backFromAFile("importFile", file)
        back.tap(.hides(file))
        tap("makeList", .shows(words))
        back.tap(.hides(words))
        XCTAssertTrue(app.shown(first).exists)
        back.tap(.hides(back))
        XCTAssertTrue(app.buttons["myDecks"].firstMatch.exists)
    }

    func testADeckOfOnesOwnIsOfferedInItsLanguagesByTheButtonAlone() throws {
        try launch()
        addOwn()
        let link = app.textFields["offerLink"], error = app.staticTexts["catalogueError"]
        tap("offerThis", .shows(link))
        XCTAssertTrue(app.shown(app.buttons["offerLearned"]).label.hasSuffix(", французский"))
        XCTAssertTrue(app.buttons["offerTranslation"].label.hasSuffix(", английский"))
        tap("catalogueSend", .shows(error))
        type(link, "https://github.com/me/deck\n")
        tap("catalogueSend", .shows(app.descendants(matching: .any)["sentToast"].firstMatch))
        XCTAssertTrue(app.shown(app.buttons["offerThis"]).exists)
    }

    func testADeckOfALanguageTheListLacksIsOfferedByTheNameTyped() throws {
        try launch()
        openCatalogue()
        let link = app.textFields["offerLink"], error = app.staticTexts["catalogueError"], other = app.textFields["offerOtherLearned"]
        tap("offerDeck", .shows(link))
        XCTAssertTrue(text("даже если его нет в приложении").exists)
        for id in ["offerLearned", "offerTranslation"] { XCTAssertTrue(app.shown(app.buttons[id]).label.hasSuffix(", Выберите язык"), id) }
        type(link, "https://github.com/me/deck\n")
        tap("catalogueSend", .shows(error))
        XCTAssertEqual(error.label, "Не указан язык: Учу, Перевод на")
        tap("offerTranslation", .shows(app.buttons["choice:head"]))
        let search = app.textFields["choice:search"]
        search.takeFocus()
        search.typeText("немец\n")
        XCTAssertTrue(eventually { app.buttons["offerTranslation"].exists && app.buttons["offerTranslation"].label.hasSuffix(", немецкий") })
        XCTAssertFalse(error.exists, "a language picked takes the reason away")
        tap("offerLearned", .shows(app.buttons["choice:head"]))
        // In sight under the list, wherever that is scrolled to.
        app.buttons["choice:other"].tap(.shows(other))
        tap("catalogueSend", .shows(error))
        XCTAssertEqual(error.label, "Не указан язык: Учу")
        type(other, "Клингонский\n")
        tap("catalogueSend", .shows(app.descendants(matching: .any)["sentToast"].firstMatch))
    }
}
