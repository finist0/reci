import Foundation
import UIKit
import XCTest

final class DeckImportUITests: XCTestCase {
    private let app = XCUIApplication()
    private let url = "https://deck.invalid/pair.tsv"

    override func setUp() { super.setUp(); continueAfterFailure = false }

    private func launch(_ handoff: String? = nil, fixture: String = "pair", contents: String? = nil, arguments: [String] = []) throws {
        let source = try XCTUnwrap(Bundle(for:Self.self).url(forResource:fixture,withExtension:"tsv"))
        let bytes = try contents.map { Data($0.utf8) } ?? Data(contentsOf:source)
        app.launchEnvironment["RECI_IMPORT_FIXTURE"] = bytes.base64EncodedString()
        app.launchEnvironment["RECI_IMPORT_HANDOFF"] = handoff
        app.launchArguments = fresh + arguments
        app.launch()
    }
    // A new start that keeps the files of the app, without a new arrival.
    private func relaunchKeepingTheImport() {
        app.terminate()
        app.launchArguments = ["-uitest","-AppleLanguages","(ru)"]
        app.launchEnvironment.removeValue(forKey:"RECI_IMPORT_HANDOFF")
        app.launch()
    }
    private func tap(_ id: String) {
        let button = app.buttons[id].firstMatch
        app.shown(button).tap()
    }
    private func studyImport() {
        let button = app.buttons["studyImport"].firstMatch
        app.shown(button).tap(.hides(button))
    }
    private func choose(_ id: String, _ tag: String) {
        tap(id)
        let field = app.searchFields.firstMatch
        XCTAssertTrue(field.appears(within:uiWait))
        field.tap(); field.typeText(tag)
        let code = app.buttons["languageCode"]
        XCTAssertTrue(code.appears(within:uiWait)); code.tap()
    }
    // "Мои колоды" takes up the import waiting in the inbox: the app does not present it by itself.
    private func openMyDecks() {
        app.openSettingsRoot()
        tap("myDecks")
    }
    private func openLibrary() {
        openMyDecks()
        XCTAssertTrue(app.buttons["importFile"].appears(within:uiWait))
    }
    private func preview(learned: String = "fr") {
        let button = app.buttons["previewImport"]
        app.shown(button).tap()
        let skipped = app.staticTexts.matching(NSPredicate(format:"label CONTAINS %@", "Аудио и изображения не импортируются")).firstMatch
        XCTAssertTrue(app.shown(skipped).exists,"Preview should explain which media are left out")
        let zeroCounts = app.staticTexts.matching(NSPredicate(format:"label BEGINSWITH %@", "Пропущ"))
        XCTAssertEqual(zeroCounts.count,0)
        choose("learnedLanguage",learned)
        choose("translationLanguage","en")
    }

    private let onPad = UIDevice.current.userInterfaceIdiom == .pad
    // The navigation bar of the system document picker: the same identifier to save and to open.
    private var documentPicker: XCUIElement { app.navigationBars["FullDocumentManagerViewControllerNavigationBar"] }
    // The picker is drawn by another process, and shown() may not find its elements in the snapshot
    // of the app: the taps in it only wait for them to stand still.
    // On an iPhone the save picker shows no Cancel: a swipe down closes the sheet in both modes.
    // On an iPad the sheet springs back from that swipe, and both modes have Cancel over the list
    // of locations.
    private func closeDocumentPicker() {
        if onPad {
            app.navigationBars["com_apple_DocumentManager_Service.DOCSidebarView"].buttons["Отменить"].tap(.hides(documentPicker))
            return
        }
        let title = documentPicker.staticTexts.firstMatch
        XCTAssertTrue(title.appears(within:uiWait))
        let from = title.coordinate(withNormalizedOffset:CGVector(dx:0.5,dy:0.5))
        from.press(forDuration:0.1,thenDragTo:from.withOffset(CGVector(dx:0,dy:app.windows.firstMatch.frame.height * 0.6)),
                   withVelocity:.fast,thenHoldForDuration:0)
        XCTAssertTrue(eventually { !documentPicker.exists },"The document picker should close")
    }

    func testLibraryActionsOpenTheirDocumentPickers() throws {
        try launch()
        app.openSettingsRoot()
        app.enterSettings("data")
        XCTAssertTrue(app.buttons["Сохранить прогресс в файл"].firstMatch.appears(within:uiWait))
        for title in ["Сохранить всю библиотеку","Восстановить всю библиотеку","Сохранить прогресс в файл","Загрузить прогресс из файла"] {
            app.shown(app.buttons[title].firstMatch).tap(.shows(documentPicker))
            closeDocumentPicker()
        }
    }

    func testFullLibraryDocumentCanBeSavedAndOpened() throws {
        try launch()
        app.openSettingsRoot()
        app.enterSettings("data")
        app.shown(app.buttons["Сохранить всю библиотеку"].firstMatch).tap(.shows(documentPicker))
        // The button that saves is «Переместить» on iOS 18 and «Сохранить» on iOS 26.
        let save = documentPicker.buttons.matching(NSPredicate(format:"label IN %@",["Переместить","Сохранить"] as NSArray)).firstMatch
        // It comes once the picker has its folder. Until then the picker, a process of the system, may
        // crash on a slow simulator, and UIKit starts it again with a new field.
        XCTAssertTrue(save.appears(within:uiWait))
        let field = app.otherElements["Browse View (Picker)"].textFields.firstMatch
        XCTAssertTrue(field.appears(within:uiWait))
        let name = "exchange-" + String(UUID().uuidString.prefix(8))
        field.takeFocus()
        field.typeText(String(repeating:XCUIKeyboardKey.delete.rawValue,count:(field.value as? String)?.count ?? 0) + name)
        save.tap(.hides(documentPicker))
        app.shown(app.buttons["Восстановить всю библиотеку"].firstMatch).tap(.shows(documentPicker))
        // The open picker starts in «Недавние», empty right after the save: the saved file is under
        // «Обзор» on an iPhone, and an iPad has the list of locations beside «Недавние».
        let file = app.descendants(matching:.any).matching(NSPredicate(format:"label BEGINSWITH %@",name)).firstMatch
        let device = onPad ? "На iPad" : "На iPhone"
        let location = app.cells.matching(NSPredicate(format:"label BEGINSWITH %@",device)).firstMatch
        let browse = app.tabBars["DOC.browsingModeTabBar"].buttons["Обзор"]
        let found = Effect(what:"the saved library or the «\(device)» location to show") { file.exists || location.exists }
        if onPad { XCTAssertTrue(eventually { found.holds() },"no \(found.what)") }
        else if !found.holds() { browse.tap(found) }
        // «Обзор» may show its list of locations rather than the folder it last saved into.
        if !file.exists { location.tap(.shows(file)) }
        let replace = app.alerts.buttons["Заменить"]
        file.tap(.shows(replace))
        replace.tap()
        XCTAssertTrue(app.staticTexts["Прогресс сохранён."].firstMatch.appears(within:uiWait))
    }

    func testSettingsPickerAndPastedURL() throws {
        try launch()
        openLibrary()
        XCTAssertTrue(app.descendants(matching:.any)["importIntroduction"].firstMatch.appears(within:uiWait))
        tap("importFile")
        let field = app.textFields["importURL"]
        let cancel = app.buttons["cancelDeckPicker"]
        XCTAssertTrue(cancel.appears(within:uiWait))
        let importFile = app.buttons["importFile"]
        cancel.tap(Effect(what: "return to the import form") { !cancel.exists && importFile.exists })
        app.shown(field).takeFocus()
        field.typeText(url + "\n")
        XCTAssertEqual(field.value as? String, url)
        tap("downloadImport")
        preview()
        tap("saveImport")
        let family = app.buttons["importFamily"]
        XCTAssertTrue(family.appears(within:uiWait))
        family.tap()
        let name = app.textFields["deckName"]
        XCTAssertTrue(eventually { name.isHittable })
        name.tap(); name.typeText(" ABC\n")
        tap("Переименовать")
        XCTAssertTrue(eventually { family.exists && family.label.contains("ABC") })
        family.tap()
        XCTAssertTrue(eventually { name.isHittable })
        choose("learnedLanguage","de")
        tap("Изменить языки")
        let dialog = app.alerts.firstMatch
        XCTAssertTrue(dialog.staticTexts["Карточек: 7, звёзд: 0, с прогрессом: 0"].appears(within:uiWait))
        dialog.buttons["Изменить"].tap()
        XCTAssertTrue(eventually { family.isHittable && family.label.contains("de → en") })
        tap("importBack"); tap("myDecks")
        XCTAssertTrue(eventually { family.isHittable && family.label.contains("de → en") })
        family.tap()
        XCTAssertTrue(eventually { name.isHittable })
        tap("Удалить колоду")
        let confirm = app.alerts.buttons["Удалить колоду"]
        XCTAssertTrue(confirm.appears(within:uiWait)); confirm.tap()
        XCTAssertTrue(eventually { !name.exists && !family.exists && app.buttons["importFile"].isHittable })
        tap("importBack"); tap("myDecks")
        XCTAssertTrue(app.buttons["importFile"].appears(within:uiWait))
        XCTAssertFalse(family.exists)
    }

    func testSharedFileReviewSurvivesTerminationAndStudiesTheChosenFields() throws {
        try launch("file")
        openMyDecks()
        let header = app.switches["Первая строка содержит названия полей"].firstMatch
        XCTAssertTrue(header.appears(within:uiWait))
        relaunchKeepingTheImport()
        openMyDecks()
        let resume = app.buttons["resumeImport"]
        XCTAssertTrue(resume.appears(within:uiWait)); resume.tap()
        XCTAssertTrue(header.appears(within:uiWait))
        let row = app.shown(header)
        let control = row.switches.firstMatch
        if control.exists && control.isHittable {
            control.tap(.value(control, in: ["1"]))
        } else {
            // Some Form rows expose a single accessibility element. Aim inside
            // the switch track, accounting for the trailing inset of the cell.
            let x = max(0.5, 1 - 40 / row.frame.width)
            row.tap(at: CGVector(dx: x, dy: 0.5), .value(row, in: ["1"]))
        }
        let swap = app.shown(app.buttons["Поменять поля местами"].firstMatch)
        let suggested = app.staticTexts["bread — pain"]
        XCTAssertTrue(suggested.appears(within:uiWait),
                      "Expected the header-aware mapping bread — pain before swapping.\n\(app.debugDescription)")
        swap.tap(.shows(app.staticTexts["pain — bread"]))
        preview()
        studyImport()
        let word = app.staticTexts["headword"]
        let french = ["pain","lait","enfant","école","fleur","ami"]
        XCTAssertTrue(eventually(uiLoad) { word.exists && french.contains(word.label) },
                      "Expected a French fixture headword from \(french), found \(word.exists ? word.label : "<missing>").\n\(app.debugDescription)")
        let studied = word.label
        let star = app.descendants(matching:.any)["favStar"].firstMatch
        star.tap(.turned(star))
        let only = app.buttons["learnFav"]
        star.press(forDuration:1,.shows(only))
        only.tap(.shows(word))
        XCTAssertEqual(word.label,studied)
        app.openSettingsRoot()
        app.shown(app.buttons["Что учим"]).tap()
        XCTAssertTrue(app.buttons["myDecks"].appears(within:uiWait))
        let section = app.descendants(matching:.any).matching(NSPredicate(format:"identifier BEGINSWITH %@", "S:")).firstMatch
        XCTAssertFalse(section.exists)
        let disclosure = app.shown(app.buttons["expandFamily"])
        // The 48-point frame comes back with floating-point noise far below a pixel.
        XCTAssertGreaterThanOrEqual(disclosure.frame.width,47.99)
        XCTAssertGreaterThanOrEqual(disclosure.frame.height,47.99)
        disclosure.tap()
        XCTAssertTrue(section.appears(within:uiWait))
    }

    func testAnUnfinishedImportWaitsInMyDecksAndCanBeCancelled() throws {
        try launch("file")
        openMyDecks()
        XCTAssertTrue(app.switches["Первая строка содержит названия полей"].firstMatch.appears(within:uiWait))
        relaunchKeepingTheImport()
        openMyDecks()
        XCTAssertTrue(app.staticTexts["Незавершённый импорт"].appears(within:uiWait))
        let importFile = app.buttons["importFile"]
        app.shown(app.buttons["dropImport"]).tap(.shows(importFile))
        tap("importBack"); tap("myDecks")
        XCTAssertTrue(importFile.appears(within:uiWait))
        XCTAssertFalse(app.buttons["resumeImport"].exists)
        XCTAssertFalse(app.buttons["importMail"].exists)
    }

    // The draft is read from the button: a tap would leave for the mail program.
    func testADamagedDeckOffersAMailWithItsDiagnostics() throws {
        try launch("file",contents:"word,\"unfinished")
        openMyDecks()
        let mail = app.buttons["importMail"]
        XCTAssertTrue(mail.appears(within:uiWait))
        XCTAssertTrue(app.staticTexts["reci.serbian.app@gmail.com"].exists)
        let link = try XCTUnwrap(URLComponents(string:mail.value as? String ?? ""))
        XCTAssertEqual(link.scheme,"mailto")
        XCTAssertEqual(link.path,"reci.serbian.app@gmail.com")
        let body = try XCTUnwrap(link.queryItems?.first { $0.name == "body" }?.value).replacingOccurrences(of:"\r\n",with:"\n")
        XCTAssertTrue(body.hasPrefix("Файл: provider.tsv, 1 KB\nВставьте ссылку на колоду, если она есть:\n\nДиагностика:\nstep: read\nerror: invalidQuoting\napp: "),body)
        XCTAssertTrue(body.contains("\nsystem: ios, iOS ") && body.hasSuffix("\nformat: text"),body)
    }

    func testAFreshStartForgetsTheImportLeftByTheTestBefore() throws {
        try launch("file")
        openMyDecks()
        XCTAssertTrue(app.switches["Первая строка содержит названия полей"].firstMatch.appears(within:uiWait))
        try launch()
        openLibrary()
        XCTAssertFalse(app.buttons["resumeImport"].exists)
    }

    func testADictionaryCardLabelsItsGlossesAndKeepsTheirNotesBehindReveal() throws {
        try launch("file", contents: "#html:true\n#columns:Front\tBack\nda\t\"<pre><b>yes</b>\n\nconjunction\n<b>    that</b>\nда\n\n<u>da</u>\n</pre><hr>\"")
        openMyDecks()
        preview(learned: "sr")
        studyImport()
        XCTAssertTrue(app.staticTexts["headword"].appears(within: uiLoad))
        app.openSettingsRoot()
        app.enterSettings("learning")
        let mode = app.buttons["Перевод"].firstMatch
        app.shown(mode).tap(.selected(mode))
        app.backToSettings()
        let reveal = app.buttons["Показать слово"]
        app.buttons["Назад"].firstMatch.tap(.shows(reveal))
        for label in ["yes", "CONJUNCTION", "that"] { XCTAssertTrue(app.staticTexts[label].exists, label) }
        XCTAssertFalse(app.staticTexts["conjunction"].exists)
        XCTAssertFalse(app.staticTexts["да"].exists)
        reveal.tap(.shows(app.staticTexts["да"]))
    }

    func testGermanQuestionShowsItsSensesExampleAndNote() throws {
        try launch("file", fixture: "german-card")
        openMyDecks()
        preview(learned: "de")
        studyImport()
        let head = app.staticTexts["headword"]
        XCTAssertTrue(head.appears(within: uiLoad))
        XCTAssertEqual(head.label, "Welche Form passt hier zum deutschen Satz?")
        for label in ["first sense", "second sense", "final sense", "Dem Kind", "To the child", "Dative case"] {
            XCTAssertTrue(app.shown(app.staticTexts[label].firstMatch).exists, label)
        }
    }

    // Saved for a pair not learned, found once that pair is picked in the search. Its cards are
    // only looked at, and a word of an example opens the card of the same deck.
    func testACardImportedForThePairPickedIsFoundAndOpensTheCardsOfItsDeck() throws {
        try launch("file", contents: "#columns:Word\tMeaning\tExample\nšljokica\ta sequin\tHaljina i resica.\nresica\ta tassel\t\n")
        openMyDecks()
        preview(learned: "sr")
        tap("saveImport")
        XCTAssertTrue(app.buttons["importFamily"].firstMatch.appears(within: uiWait))
        relaunchKeepingTheImport()
        XCTAssertTrue(app.firstScreen())
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        let pair = app.descendants(matching: .any)["searchPair"].firstMatch
        let english = app.buttons["Сербский → Английский"].firstMatch
        pair.tap(.shows(english))
        english.tap(.value(pair, in: ["Сербский → Английский"]))
        field.takeFocus()
        field.typeText("шљокица")
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "šljokica")).firstMatch
        XCTAssertTrue(app.inList(row), "no row šljokica")
        row.tap(.hides(field))
        XCTAssertTrue(app.staticTexts["a sequin"].appears(within: uiWait))
        XCTAssertFalse(app.buttons["Знаю"].exists, "no answers on a card only looked at")
        // The text is one element, its links in none of their own: the tap goes to the last word.
        let example = app.staticTexts.matching(identifier: "imported-links").matching(NSPredicate(format: "label == %@", "Haljina i resica.")).firstMatch
        XCTAssertTrue(example.appears(within: uiWait), app.debugDescription)
        example.tap(at: CGVector(dx: 0.8, dy: 0.5), .shows(app.staticTexts["a tassel"]))
        XCTAssertTrue(app.staticTexts["sr → en"].exists, "the header names the direction")
    }

    // RECI_VOICES stands for the voices of the device: the speaker of an imported card comes only
    // with one for the language of its deck, and the settings name it or say there is none.
    func testAnImportedCardHasASpeakerOnlyWithAVoiceOfTheDevice() throws {
        for (voices, speaks) in [("fr-FR", false), ("fr-FR,de-DE", true)] {
            app.launchEnvironment["RECI_VOICES"] = voices
            try launch("file", fixture: "german-card")
            openMyDecks()
            preview(learned: "de")
            studyImport()
            XCTAssertTrue(app.staticTexts["headword"].appears(within: uiLoad))
            XCTAssertEqual(app.buttons["word-speaker"].exists, speaks, voices)
            app.openSettingsRoot()
            let row = app.shown(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Голос")).firstMatch)
            XCTAssertTrue(row.label.contains(speaks ? "Немецкий" : "Нет голоса этого языка на устройстве"), row.label)
        }
    }

    func testPickerUpdateWithReversedFieldsKeepsBothFamilies() throws {
        app.launchEnvironment["RECI_IMPORT_PICKER"] = "1"
        try launch()
        openLibrary()
        XCTAssertTrue(app.descendants(matching:.any)["importIntroduction"].firstMatch.appears(within:uiWait))
        tap("importFile")
        preview()
        tap("saveImport")
        let rows = app.buttons.matching(identifier:"importFamily")
        XCTAssertTrue(rows.firstMatch.appears(within:uiWait))
        rows.firstMatch.tap()
        XCTAssertTrue(eventually { app.textFields["deckName"].isHittable })
        tap("importFile")
        let sample = app.staticTexts["Word — French"].firstMatch
        app.shown(app.buttons["Поменять поля местами"].firstMatch).tap(.shows(sample))
        tap("previewImport")
        let warning = app.staticTexts["Обратное направление будет сохранено в новой колоде без прогресса."]
        XCTAssertTrue(warning.appears(within:uiWait))
        tap("saveImport")
        XCTAssertTrue(eventually { rows.count == 2 })
        let labels = rows.allElementsBoundByIndex.map(\.label)
        XCTAssertTrue(labels.contains { $0.contains("fr → en") })
        XCTAssertTrue(labels.contains { $0.contains("en → fr") })
    }

    func testOpenInCopiesTheProviderFileBeforeReview() throws {
        try launch("open-in")
        XCTAssertTrue(app.switches["Первая строка содержит названия полей"].appears(within:uiWait))
        tap("previewImport")
        let count = app.staticTexts["Карточек: 7"].firstMatch
        XCTAssertTrue(count.appears(within:uiWait))
    }

    func testManualOpeningClaimsAnArrivalWhileAlreadyActive() throws {
        try launch("late")
        openMyDecks()
        XCTAssertTrue(app.switches["Первая строка содержит названия полей"].appears(within:uiWait))
        XCTAssertFalse(app.buttons["importFile"].exists)
    }

    // An element of the list draft. The Form holds only the rows near the screen, and shown() looks
    // for one that is not there further down only: the search starts at the top.
    private func inList(_ el: XCUIElement) -> XCUIElement {
        let top = app.textFields["listName"]
        for _ in 0..<15 where !el.exists && !top.exists { app.swipeDown(velocity:.slow) }
        return app.shown(el)
    }
    // The rows added may stand below the screen, where they do not exist yet.
    private func addWords() {
        let words = app.descendants(matching:.any)["listWords"].firstMatch
        app.shown(app.buttons["addListWords"]).tap(Effect(what:"the typed words to leave their field") {
            words.exists && (words.value as? String ?? "").isEmpty
        })
    }
    // A field of the list draft with the text typed after what it holds; the return key of a
    // one-line field puts the keyboard away. On iOS 18 the frame of the field is that of its row,
    // whose margin takes no focus.
    private func type(_ field: XCUIElement, _ text: String, clear: Bool = false) {
        inList(field).tap(at:CGVector(dx:0.9,dy:0.5),.focus(field))
        let old = clear ? (field.value as? String ?? "").count : 0
        field.typeText(String(repeating:XCUIKeyboardKey.delete.rawValue,count:old) + text)
    }
    private func listMessage(_ text: String) -> Bool {
        let message = app.staticTexts["importMessage"]
        return eventually { message.exists && message.label == text }
    }
    // A row of the draft: the translation field shows the senses or its placeholder.
    private func checkRow(_ word: String, _ meanings: String, _ origin: String?) {
        let field = inList(app.textFields["listMeaning-" + word])
        // The letters typed may still be going in when typeText returns.
        _ = eventually(5) { field.value as? String == meanings }
        XCTAssertEqual(field.value as? String, meanings, word)
        // The origin stands between the field and this button.
        _ = inList(app.buttons["listRemove-" + word])
        let label = app.staticTexts["listOrigin-" + word]
        XCTAssertEqual(label.exists ? label.label : nil, origin, word)
    }

    func testAListOfPastedWordsAndFavouritesIsSavedAsAPrivateDeckOfThePair() throws {
        try launch(arguments:["-uitest-current","молим"])
        let star = app.descendants(matching:.any)["favStar"]
        XCTAssertTrue(star.appears(within:uiLoad))
        star.tap(.turned(star))
        openMyDecks()
        let words = app.descendants(matching:.any)["listWords"].firstMatch
        app.shown(app.buttons["makeList"]).tap(.shows(words))
        type(words,"kuća, molim\nnepoznato - neznano\nnepoznato drugo")
        type(app.textFields["listName"],"К пятнице\n")
        addWords()
        XCTAssertEqual(words.value as? String ?? "","")
        app.shown(app.buttons["addListFavourites"]).tap(.unseen("the starred молим is in the draft already"))
        XCTAssertTrue(app.shown(app.staticTexts["Слов: 4"]).exists)
        checkRow("кућа","дом; здание","Из словаря")
        type(app.textFields["listMeaning-кућа"],"дом; кућа-здание\n",clear:true)
        checkRow("кућа","дом; кућа-здание","Свой перевод")
        checkRow("молим","пожалуйста (в ответ на «хвала»); прошу; что? (переспрос)","Из словаря")
        checkRow("nepoznato","neznano","Свой перевод")
        checkRow("nepoznato drugo","Нужен перевод",nil)

        tap("saveList")
        XCTAssertTrue(listMessage("Впишите перевод или уберите слова без перевода"))
        let remove = app.buttons["listRemove-nepoznato drugo"]
        inList(remove).tap(.hides(remove))
        let family = app.buttons["importFamily"]
        app.shown(app.buttons["saveList"]).tap(.shows(family))
        XCTAssertTrue(eventually { family.label == "К пятнице · sr → ru" }, family.label)
        XCTAssertTrue(listMessage("Изменения сохранены"))
        app.shown(family).tap(.shows(app.staticTexts["Карточек: 3, звёзд: 0, с прогрессом: 0"]))
    }

    func testWiktionaryIsAskedOnlyForTheConfirmedWordsWithoutATranslation() throws {
        let answers = ["pospanko":"= {{-sr-}} =\n==== Значение ====\n# [[соня]] {{пример||перевод=}}",
                       "nepoznato":"= {{-de-}} =\n==== Значение ====\n# нет"]
        app.launchEnvironment["RECI_WIKTIONARY"] = String(decoding:try JSONEncoder().encode(answers),as:UTF8.self)
        try launch()
        openMyDecks()
        let words = app.descendants(matching:.any)["listWords"].firstMatch
        app.shown(app.buttons["makeList"]).tap(.shows(words))
        type(words,"кућа, pospanko, nepoznato")
        type(app.textFields["listName"],"Вики\n")
        addWords()
        let find = app.buttons["findInWiktionary"], ask = app.alerts.firstMatch
        XCTAssertEqual(app.shown(find).label,"Найти в Викисловаре: 2")
        find.tap(.shows(ask))
        XCTAssertTrue(ask.label.contains("ru.wiktionary.org"),ask.label)
        XCTAssertTrue(ask.staticTexts["pospanko\nnepoznato"].exists,ask.debugDescription)
        ask.buttons["Отмена"].tap(.hides(ask))
        XCTAssertFalse(app.staticTexts["importMessage"].exists,"a declined confirmation asks nothing")
        app.shown(find).tap(.shows(ask))
        ask.buttons["Отправить"].tap(.hides(ask))
        XCTAssertTrue(listMessage("Нашлось в Викисловаре: 1 из 2"))
        XCTAssertEqual(app.shown(find).label,"Найти в Викисловаре: 1")
        checkRow("nepoznato","Нужен перевод",nil)
        checkRow("pospanko","соня","Викисловарь")
        checkRow("кућа","дом; здание","Из словаря")
    }

    // Makes a list and opens it in columns.
    private func openColumns(_ name: String, _ text: String) {
        openMyDecks()
        let words = app.descendants(matching:.any)["listWords"].firstMatch
        app.shown(app.buttons["makeList"]).tap(.shows(words))
        type(words,text)
        type(app.textFields["listName"],name + "\n")
        addWords()
        let study = app.buttons["studyColumns"]
        app.shown(app.buttons["saveList"]).tap(.shows(study))
        app.shown(study).tap(.shows(app.buttons["columnRow"].firstMatch))
    }
    private var columnRows: [String] { app.buttons.matching(identifier:"columnRow").allElementsBoundByIndex.map(\.label) }

    func testAListInColumnsHidesASideShowsARowOnATapAndOpensTheCardOnAHold() throws {
        try launch()
        openColumns("Столбик","kuća\nmolim\npospanko - соня")
        let molim = "пожалуйста (в ответ на «хвала»); прошу; что? (переспрос)"
        XCTAssertEqual(columnRows,["кућа — дом; здание","молим — " + molim,"pospanko — соня"])
        let meanings = app.buttons["Скрыть переводы"], words = app.buttons["Скрыть слова"]
        meanings.tap(.selected(meanings))
        XCTAssertEqual(columnRows,["кућа","молим","pospanko"])
        app.buttons["pospanko"].tap(.shows(app.buttons["pospanko — соня"]))
        words.tap(.selected(words))
        XCTAssertEqual(columnRows,["дом; здание",molim,"соня"],"another side starts hidden again")
        app.buttons["Перемешать"].tap(.unseen("a shuffle may give the same order"))
        let shuffled = columnRows
        XCTAssertEqual(shuffled.sorted(),["дом; здание",molim,"соня"].sorted())

        let head = app.staticTexts["headword"], row = app.buttons["columnRow"].firstMatch
        app.buttons["дом; здание"].press(forDuration:1,.shows(head))
        XCTAssertTrue(app.shown(app.buttons["forms-link"]).exists,"the dictionary's card of the headword")
        app.buttons["back"].firstMatch.tap(.shows(row))
        XCTAssertEqual(columnRows,shuffled,"the order and the hidden side stay")
        app.buttons["соня"].press(forDuration:1,.shows(head))
        XCTAssertEqual(head.label,"pospanko")
    }

    // Opens an exercise of a list just made.
    private func openDrill(_ title: String) {
        openColumns("Задания","kuća, ćerka, džep, molim")
        let first = app.buttons["drill:meaning"]
        app.buttons["Задания"].tap(.shows(first))
        XCTAssertTrue(first.label.contains("Вопросов: 4"),first.label)
        app.buttons.matching(NSPredicate(format:"label CONTAINS %@",title)).firstMatch.tap(.shows(app.staticTexts["drillPrompt"]))
    }
    private func nextQuestion(_ count: String) {
        app.shown(app.buttons["Дальше"]).tap(.shows(app.staticTexts.matching(NSPredicate(format:"identifier == 'drillCount' AND label == %@",count)).firstMatch))
    }

    func testAnExerciseCountsTheFirstAnswerAndAsksTheMistakesAgain() throws {
        try launch()
        let words = ["кућа":["дом","здание"],"ћерка":["дочь"],"џеп":["карман"],"молим":["пожалуйста (в ответ на «хвала»)","прошу","что? (переспрос)"]]
        openDrill("Слово → перевод")
        let prompt = app.staticTexts["drillPrompt"], verdict = app.staticTexts["drillVerdict"]
        for i in 1...4 {
            if i > 1 { nextQuestion("\(i) / 4") }
            let senses = try XCTUnwrap(words[prompt.label])
            let options = app.buttons.matching(identifier:"drillOption").allElementsBoundByIndex.map(\.label)
            XCTAssertEqual(options.count,4)
            XCTAssertEqual(options.filter(senses.contains).count,1,"one right option for \(prompt.label): \(options)")
            let right = try XCTUnwrap(options.first(where:senses.contains))
            let pick = i == 1 ? try XCTUnwrap(options.first { $0 != right }) : right
            app.shown(app.buttons[pick]).tap(.shows(verdict))
            XCTAssertEqual(verdict.label,i == 1 ? "Ошибка" : "Верно")
            if i == 1 {
                XCTAssertEqual(app.buttons[right].value as? String,"Верно")
                app.shown(app.buttons[right]).tap(.stays(verdict))
            }
        }
        let result = app.staticTexts["drillResult"]
        app.shown(app.buttons["Дальше"]).tap(.shows(result))
        XCTAssertEqual(result.label,"Правильно: 3 из 4")
        app.buttons["Повторить ошибки"].tap(.shows(prompt))
        XCTAssertEqual(app.staticTexts["drillCount"].label,"1 / 1")
    }

    func testAMissingWordIsAskedWithTheTranslationOfItsSentence() throws {
        try launch()
        openDrill("Пропущенное слово")
        let words = ["Наш дом недалеко от моря.":"кућа","У них сын и две дочери.":"ћерке","Ключи у меня в кармане.":"џепу","- Спасибо за кофе! - Пожалуйста.":"молим"]
        let translation = app.staticTexts["drillTranslation"], verdict = app.staticTexts["drillVerdict"]
        let shown = translation.label
        app.shown(app.buttons[try XCTUnwrap(words[shown])]).tap(.shows(verdict))
        XCTAssertEqual(verdict.label,"Верно")
        XCTAssertEqual(translation.label,shown)
        XCTAssertFalse(app.staticTexts["drillPrompt"].label.contains("…"),"the whole sentence after the answer")
    }

    func testASnakeOfLettersIsWalkedFromTheMarkedCell() throws {
        try launch()
        let words = ["дом; здание":"кућа","дочь":"ћерка","карман":"џеп","пожалуйста (в ответ на «хвала»); прошу; что? (переспрос)":"молим"]
        openDrill("Змейка из букв")
        let word = try XCTUnwrap(words[app.staticTexts["drillPrompt"].label])
        let letters = word.map { String($0) }
        let field = SnakeOnScreen(app), names = field.cells().map(\.name), grid = names.map { String($0.prefix { $0 != "," }) }
        let size = Int(Double(grid.count).squareRoot())
        let start = try XCTUnwrap(names.firstIndex { $0.contains("Начало слова") })
        func walk(_ path: [Int]) -> [Int]? {
            if path.count == letters.count { return path }
            let last = path[path.count - 1]
            for i in grid.indices where !path.contains(i) && grid[i] == letters[path.count] {
                if abs(last / size - i / size) + abs(last % size - i % size) == 1, let done = walk(path + [i]) { return done }
            }
            return nil
        }
        XCTAssertEqual(grid[start],letters[0])
        let path = try XCTUnwrap(walk([start]),"\(word): \(grid)"), verdict = app.staticTexts["drillVerdict"]
        // The first two letters by taps, the rest by a drag, as on the card.
        for i in path.prefix(2) {
            field.tap(i)
            XCTAssertTrue(eventually { field.cells()[i].on },"cell \(i) of \(grid)")
        }
        field.draw(Array(path.dropFirst()))
        XCTAssertTrue(verdict.appears(within:uiWait))
        XCTAssertEqual(verdict.label,"Верно: " + word)
    }

    func testAnUnsavedListIsLeftOnlyAfterAQuestion() throws {
        try launch()
        openMyDecks()
        let words = app.descendants(matching:.any)["listWords"].firstMatch
        app.shown(app.buttons["makeList"]).tap(.shows(words))
        type(words,"кућа")
        let back = app.buttons["importBack"], ask = app.alerts.firstMatch
        back.tap(.hides(words))
        XCTAssertFalse(ask.exists, "the list waits in My decks")
        back.tap(.shows(ask))
        ask.buttons["Отмена"].tap(.hides(ask))
        app.shown(app.buttons["makeList"]).tap(.shows(words))
        // Words still in the box go into the list with the others.
        type(app.textFields["listName"],"Дом\n")
        let family = app.buttons["importFamily"]
        app.shown(app.buttons["saveList"]).tap(.shows(family))
        app.shown(family).tap(.shows(app.staticTexts["Карточек: 1, звёзд: 0, с прогрессом: 0"]))
        // Nothing is left to lose: no question.
        back.tap(.hides(app.textFields["deckName"]))
        back.tap(.hides(back))
        tap("myDecks")
        app.shown(app.buttons["makeList"]).tap(.shows(words))
        type(words,"око")
        back.tap(.hides(words))
        back.tap(.shows(ask))
        ask.buttons["Закрыть"].tap(.hides(back))
        // A confirmed loss is a loss.
        tap("myDecks")
        app.shown(app.buttons["makeList"]).tap(.shows(words))
        XCTAssertEqual(words.value as? String,"")
    }

    func testAnUnsavedListOutlivesTheApp() throws {
        try launch()
        openMyDecks()
        let words = app.descendants(matching:.any)["listWords"].firstMatch, name = app.textFields["listName"]
        app.shown(app.buttons["makeList"]).tap(.shows(words))
        type(words,"pospanko - соня")
        type(name,"Черновик\n")
        addWords()
        app.comeBack()
        relaunchKeepingTheImport()
        openMyDecks()
        app.shown(app.buttons["makeList"]).tap(.shows(name))
        XCTAssertEqual(name.value as? String,"Черновик")
        checkRow("pospanko","соня","Свой перевод")
    }

    func testAnUnsavedListWaitsWhenAnImportIsSavedAndStudied() throws {
        try launch()
        openMyDecks()
        let words = app.descendants(matching:.any)["listWords"].firstMatch, name = app.textFields["listName"]
        app.shown(app.buttons["makeList"]).tap(.shows(words))
        type(words,"око")
        type(name,"Черновик\n")
        let link = app.textFields["importURL"]
        app.shown(app.buttons["listBack"]).tap(.shows(link))
        app.shown(link).takeFocus()
        link.typeText(url + "\n")
        tap("downloadImport")
        preview(learned:"sr")
        choose("translationLanguage","ru")
        studyImport()
        XCTAssertTrue(app.staticTexts["headword"].appears(within:uiLoad))
        openMyDecks()
        app.shown(app.buttons["makeList"]).tap(.shows(words))
        XCTAssertEqual(words.value as? String,"око")
        XCTAssertEqual(name.value as? String,"Черновик")
    }

    func testAListKeepsItsNameAndWordsWhenItCannotBeSavedYet() throws {
        try launch()
        openMyDecks()
        let name = app.textFields["listName"]
        app.shown(app.buttons["makeList"]).tap(.shows(name))
        tap("saveList")
        XCTAssertTrue(listMessage("Введите название списка"))
        type(name,"Пусто\n")
        tap("saveList")
        XCTAssertTrue(listMessage("Добавьте в список хотя бы одно слово"))
        tap("addListFavourites")
        XCTAssertTrue(listMessage("В избранном нет слов для этой пары языков"))
        type(app.descendants(matching:.any)["listWords"].firstMatch,"ђак")
        type(name,"\n")
        addWords()
        app.shown(app.buttons["listBack"]).tap(.shows(app.buttons["makeList"]))
        app.shown(app.buttons["makeList"]).tap(.shows(name))
        XCTAssertEqual(name.value as? String,"Пусто")
        checkRow("ђак","школьник; ученик","Из словаря")
    }

    func testSharedLinkNeedsAnExplicitDownload() throws {
        try launch("link")
        openMyDecks()
        let field = app.textFields["importURL"]
        XCTAssertTrue(field.appears(within:uiWait))
        XCTAssertEqual(field.value as? String,url)
        XCTAssertFalse(app.buttons["previewImport"].exists)
        tap("downloadImport")
        XCTAssertTrue(app.switches["Первая строка содержит названия полей"].appears(within:uiWait))
    }
}
