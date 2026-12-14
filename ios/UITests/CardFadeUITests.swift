import XCTest

// The bottom fade of a long card, as layout.test.mjs checks it on the web; the flag ends the text.
final class CardFadeUITests: XCTestCase {
    private var app: XCUIApplication!

    // The same cards on every device: thirty words run past any phone, a phrase fits an SE.
    private let long = "note:zivotinje-zvuci"
    private let short = "phr:пун месец"

    // The row of the flag keeps 8 pt under it, where the text of the card ends.
    private let underFlag: CGFloat = 8

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    // Waits for the push over the first card to end: until then both cards are in the tree.
    private func open(_ key: String) -> XCUIElement {
        app.launchArguments = fresh + ["-uitest-open", "w:" + key]
        app.launch()
        let all = app.descendants(matching: .any).matching(identifier: "fade:card")
        let marker = all.matching(NSPredicate(format: "label == %@", "fade:card " + key)).firstMatch
        XCTAssertTrue(eventually { marker.exists && all.count == 1 }, "no card \(key) alone on the screen: \(all.count) cards")
        return marker
    }

    // Once the flag stands still: a swipe may leave the text gliding.
    private func flagAndCard() -> (flag: CGRect, card: CGRect) {
        let flag = app.buttons["report"].firstMatch
        XCTAssertTrue(flag.waitForExistence(timeout: uiWait), "no flag")
        var last = CGRect.null
        _ = eventually {
            let now = flag.frame
            defer { last = now }
            return now == last
        }
        let card = (try? app.snapshot()).flatMap { flag.scrolls(around: $0) }?.last
        XCTAssertNotNil(card, "\(flag) is in no scroll view")
        return (flag.frame, card ?? .zero)
    }

    private func fade(_ marker: XCUIElement) -> String { marker.value as? String ?? "" }

    private func expect(_ marker: XCUIElement, _ value: String, _ seen: (flag: CGRect, card: CGRect), file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(eventually { fade(marker) == value }, "fade:card reads «\(fade(marker))», not «\(value)»: flag \(seen.flag), card \(seen.card)", file: file, line: line)
    }

    func testALongCardFadesAtTheBottomUntilItsEnd() throws {
        let marker = open(long)
        var seen = flagAndCard()
        if seen.flag.maxY <= seen.card.maxY + 0.5 {
            try XCTSkipIf(app.windows.firstMatch.frame.width >= 600, "\(long) fits this tablet: flag \(seen.flag), card \(seen.card)")
            XCTFail("\(long) fits this phone: flag \(seen.flag), card \(seen.card)")
        }
        expect(marker, "end", seen)
        // Through the middle, not along the edge where the scroll indicator takes the drag.
        for _ in 0..<15 where seen.flag.maxY + underFlag > seen.card.maxY + 1 {
            app.swipeUp(velocity: .slow)
            seen = flagAndCard()
        }
        XCTAssertLessThanOrEqual(seen.flag.maxY + underFlag, seen.card.maxY + 1, "the card did not scroll to its end")
        expect(marker, "", seen)
    }

    func testAShortCardFadesNothing() {
        let marker = open(short)
        let seen = flagAndCard()
        XCTAssertLessThanOrEqual(seen.flag.maxY + underFlag, seen.card.maxY + 1, "\(short) does not fit: flag \(seen.flag), card \(seen.card)")
        // "" is also what the card reads before it measures, so it must hold all through uiQuiet.
        let end = Date().addingTimeInterval(uiQuiet)
        while Date() < end, fade(marker) == "" { Thread.sleep(forTimeInterval: 0.2) }
        XCTAssertEqual(fade(marker), "", "flag \(seen.flag), card \(seen.card)")
    }
}
