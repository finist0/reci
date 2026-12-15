import XCTest

// How the card lays out its parts, as CardLayoutTest.kt and layout.test.mjs check it.
final class CardLayoutUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    // The speaker of the word keeps to the top of the grammar beside it, right under the word:
    // centred on the grammar and the forms of захваљивати, several lines at a large font, it
    // stood far below the word it says.
    func testTheSpeakerOfTheWordKeepsToTheTopOfItsGrammar() {
        app.launchArguments = fresh + ["-uitest-open", "w:захваљивати"]
        app.launch()
        let speaker = app.buttons["word-speaker"].firstMatch
        let grammar = app.otherElements["word-grammar"].firstMatch
        XCTAssertTrue(speaker.waitForExistence(timeout: uiWait), "no speaker of the word")
        XCTAssertTrue(grammar.waitForExistence(timeout: uiWait), "no grammar beside it")
        // Once the card stands still: the push over the first card may leave it gliding.
        var last = CGRect.null
        _ = eventually {
            let now = speaker.frame
            defer { last = now }
            return now == last
        }
        let (s, g) = (speaker.frame, grammar.frame)
        XCTAssertGreaterThan(g.height, s.height + 4, "the grammar \(g) is no taller than the speaker \(s)")
        XCTAssertEqual(s.minY, g.minY, accuracy: 1, "the speaker \(s), the grammar \(g)")
    }
}
