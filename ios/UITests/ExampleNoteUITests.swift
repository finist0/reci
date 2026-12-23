import XCTest

// The "?" at an example that has a note: the note opens in its place on the card, a note that did
// not come says so and is asked for again, and an answer that comes late shows on no other card:
// the counterpart of ExampleNoteUiTest.kt and web/tests/ui/example-notes.test.mjs. The site is
// TestNotes of the app, with a note on the first example of «велики».
final class ExampleNoteUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private var ask: XCUIElement { app.buttons["example-note-button"].firstMatch }
    private var note: XCUIElement { app.otherElements["example-note"].firstMatch }

    private func said(_ text: String) -> XCUIElement {
        note.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    private func card(_ word: String) -> XCUIElement {
        app.staticTexts.matching(identifier: "headword").matching(NSPredicate(format: "label ==[cd] %@", word)).firstMatch
    }

    // The card of «велики», found by the search, with the site as `how` has it.
    private func open(_ how: String) {
        app.launchArguments = fresh + ["-uitest-notes", how]
        XCTAssertTrue(app.startFresh())
        let field = app.textFields["searchField"]
        app.buttons["search"].tap(.shows(field))
        XCTAssertTrue(field.appears(within: uiWait))
        field.typeText("велики")
        let hit = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "велики")).firstMatch
        XCTAssertTrue(hit.appears(within: uiWait))
        hit.tap(.shows(card("велики")))
        XCTAssertTrue(ask.appears(within: uiWait), "no «?» at the example")
    }

    func testATapOpensTheNoteAtItsExampleAndASecondOneClosesIt() {
        open("whole")
        XCTAssertEqual(app.buttons.matching(identifier: "example-note-button").count, 1)
        XCTAssertEqual(ask.label, "Пояснение к примеру")
        XCTAssertFalse(note.exists)
        app.shown(ask).tap(.shows(note))
        XCTAssertTrue(said("женского").appears(within: uiWait), "the note did not come")
        XCTAssertTrue(ask.isSelected)
        // Under its example, above the next one.
        let speakers = app.buttons.matching(identifier: "example-speaker")
        XCTAssertGreaterThan(note.frame.minY, speakers.element(boundBy: 0).frame.minY)
        XCTAssertLessThanOrEqual(note.frame.maxY, speakers.element(boundBy: 1).frame.minY)
        app.shown(ask).tap(.hides(note))
        XCTAssertFalse(ask.isSelected)
    }

    func testASerbianWordOfANoteOpensItsCard() {
        open("whole")
        app.shown(ask).tap(.shows(note))
        let word = note.descendants(matching: .any).matching(identifier: "word").matching(NSPredicate(format: "label ==[cd] %@", "Кућа")).firstMatch
        XCTAssertTrue(word.appears(within: uiWait), "«Кућа» opens no card")
        app.shown(word).tap(.shows(card("кућа")))
    }

    func testANoteThatDidNotComeSaysSoAndTheRetryBringsIt() {
        open("broken")
        app.shown(ask).tap(.shows(note))
        XCTAssertTrue(said("Не удалось загрузить пояснение").appears(within: uiWait))
        let retry = app.buttons["example-note-retry"]
        app.shown(retry).tap(.hides(retry))
        XCTAssertTrue(said("женского").appears(within: uiWait), "the retry brought nothing")
    }

    func testNotesPublishedAnewAreReadAtTheTap() {
        open("anew")
        app.shown(ask).tap(.shows(note))
        XCTAssertTrue(said("Другое").appears(within: uiWait))
    }

    func testTheQuestionMarkOfANoteGoneFromTheSiteGoesAtTheTap() {
        open("gone")
        app.shown(ask).tap(.hides(ask))
        XCTAssertFalse(note.exists)
    }

    func testAnAnswerThatComesAfterItsCardHasGoneShowsOnNoOtherOne() {
        open("late")
        app.shown(ask).tap(.shows(note))
        let word = app.descendants(matching: .any).matching(identifier: "word").matching(NSPredicate(format: "label ==[cd] %@", "кућу")).firstMatch
        XCTAssertTrue(word.appears(within: uiWait), "«кућу» opens no card")
        app.shown(word).tap(.shows(card("кућа")))
        XCTAssertTrue(eventually { !card("велики").exists })
        // The answer comes five seconds after the tap.
        XCTAssertFalse(eventually(6) { note.exists || ask.exists }, "a note on another card")
    }
}
