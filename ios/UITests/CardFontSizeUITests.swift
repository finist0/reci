import XCTest

// "Размер шрифта" scales the whole text of a card by size / 42 (tests/font-size.json, ReciCore's
// FontSizeTests), and the headword keeps the size of the setting itself; the rest of the app
// keeps its sizes. The counterpart of CardFontSizeTest.kt and web/tests/ui/font-size.test.mjs.
// A text is measured by its frame: a line is as tall as its font is large. "-uitest-wordsize N"
// sets the size as the slider would.
final class CardFontSizeUITests: XCTestCase {
    private var app: XCUIApplication!
    private let largest = 72
    private var k: CGFloat { CGFloat(largest) / 42 }

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    // The card of кућа, with all a word card has: a gender other than in Russian, forms, two
    // meanings, examples, tips, synonyms and related words; opened by a link.
    private func open(_ key: String = "кућа", size: Int?, _ more: [String] = []) {
        var args = fresh + ["-uitest-open", "w:" + key] + more
        if let size { args += ["-uitest-wordsize", "\(size)"] }
        app.launchArguments = args
        app.launch()
        XCTAssertTrue(app.staticTexts["headword"].firstMatch.appears(within: uiWait), "no card of \(key)")
        settle()
    }

    // Once the card stands still: the push over the first card may leave it gliding.
    private func settle() {
        let head = app.staticTexts["headword"].firstMatch
        var last = CGRect.null
        _ = eventually {
            let now = head.frame
            defer { last = now }
            return now == last
        }
    }

    // The first text of the card whose label starts with [start]: a plain text, or a word that
    // opens a card, which is a button "word" (LinkedText.swift), as «близу» of the example is.
    private func text(_ start: String) -> XCUIElement {
        let starts = NSPredicate(format: "label BEGINSWITH %@", start)
        let plain = app.staticTexts.matching(starts).firstMatch
        if plain.exists { return plain }
        return app.descendants(matching: .any).matching(identifier: "word").matching(starts).firstMatch
    }

    // The parts measured: the headword, the meaning «дом», a word of the first example and of its
    // translation, a word of the first tip, the line of the grammar beside the speaker and the
    // forms under it, the speakers.
    private struct Sizes {
        var parts: [String: CGFloat] = [:]
        var speaker: CGSize = .zero
        var exampleSpeaker: CGSize = .zero
    }

    private static let parts = [("meaning", "дом"), ("example", "близу"), ("translation", "недалеко"), ("note", "Прилагательное")]

    private func measure() -> Sizes {
        var s = Sizes()
        // The words that open cards are looked up a moment after the card shows, and each turns
        // from a text into a button then: the parts are measured once they have.
        _ = app.descendants(matching: .any).matching(identifier: "word").firstMatch.appears(within: uiWait)
        s.parts["headword"] = app.staticTexts["headword"].firstMatch.frame.height
        for (part, start) in Self.parts {
            let el = text(start)
            XCTAssertTrue(el.exists, "no \(part) «\(start)»")
            s.parts[part] = el.frame.height
        }
        // The texts of the line and of the forms, the first and the last of "word-grammar", not
        // the whole of it: the chips beside the line keep their padding at any size, and in the
        // wide column of an iPad they stay on the line at 72 too.
        let grammar = app.otherElements["word-grammar"].firstMatch.staticTexts
        XCTAssertGreaterThan(grammar.count, 1, "no grammar and forms")
        s.parts["grammar"] = grammar.firstMatch.frame.height
        s.parts["forms"] = grammar.element(boundBy: grammar.count - 1).frame.height
        s.speaker = app.buttons["word-speaker"].firstMatch.frame.size
        s.exampleSpeaker = app.buttons["example-speaker"].firstMatch.frame.size
        return s
    }

    // At the default size the frames of the speakers are as they were, and a card set to the
    // default by the setting is the card of a fresh install.
    func testAtTheDefaultSizeTheCardKeepsItsSizes() {
        open(size: nil)
        let unset = measure()
        XCTAssertEqual(unset.speaker.width, 38, accuracy: 0.5)
        XCTAssertEqual(unset.speaker.height, 38, accuracy: 0.5)
        XCTAssertEqual(unset.exampleSpeaker.width, 40, accuracy: 0.5)
        open(size: 42)
        let set = measure()
        XCTAssertEqual(set.parts, unset.parts)
        XCTAssertEqual(set.speaker, unset.speaker)
    }

    // At the largest size the meaning, the example, its translation, the tip and the grammar
    // grow by the factor, the speakers with them; the headword is the size of the setting, not
    // that times the factor once more.
    func testTheTextOfTheCardGrowsByTheFactor() {
        open(size: nil)
        let base = measure()
        open(size: largest)
        let big = measure()
        for (part, _) in Self.parts {
            let (a, b) = (base.parts[part]!, big.parts[part]!)
            XCTAssertEqual(b / a, k, accuracy: k * 0.1, "\(part): \(a) to \(b)")
        }
        for part in ["grammar", "forms"] {
            let (g1, g2) = (base.parts[part]!, big.parts[part]!)
            XCTAssertGreaterThanOrEqual(g2, g1 * k * 0.9, "the \(part): \(g1) to \(g2)")
        }
        let (h1, h2) = (base.parts["headword"]!, big.parts["headword"]!)
        XCTAssertEqual(h2 / h1, CGFloat(largest) / 42, accuracy: 0.15, "the headword: \(h1) to \(h2)")
        XCTAssertLessThan(h2 / h1, k * k * 0.9, "the headword took the factor twice: \(h1) to \(h2)")
        XCTAssertEqual(big.speaker.width, 38 * k, accuracy: 1)
        XCTAssertEqual(big.exampleSpeaker.width, 40 * k, accuracy: 1)
    }

    // The frame of the card, the innermost scroll view with the headword in it, and its texts as
    // the snapshot has them, each with its frame, the words that open cards included. The texts
    // under the card, the answers, stay on the screen while the card scrolls under them.
    private func card() -> (frame: CGRect, texts: [(String, CGRect)]) {
        guard let tree = try? app.snapshot() else { return (.null, []) }
        func hasHead(_ s: XCUIElementSnapshot) -> Bool {
            s.identifier == "headword" || s.children.contains { hasHead($0) }
        }
        func scroll(_ s: XCUIElementSnapshot) -> XCUIElementSnapshot? {
            for c in s.children {
                if let found = scroll(c) { return found }
            }
            return s.elementType == .scrollView && hasHead(s) ? s : nil
        }
        guard let root = scroll(tree) else { return (.null, []) }
        var out: [(String, CGRect)] = []
        func walk(_ s: XCUIElementSnapshot) {
            // A word that opens a card is one element: its text is not counted twice.
            let word = s.identifier == "word"
            if (s.elementType == .staticText || word) && !s.label.isEmpty && s.frame.width > 0 { out.append((s.label, s.frame)) }
            if word { return }
            for c in s.children { walk(c) }
        }
        walk(root)
        return (root.frame, out)
    }

    // Each pair of texts that run over each other by more than a third of a line: the letters of
    // two lines may touch where the line height is less than the font's.
    private func overlaps(_ all: [(String, CGRect)]) -> [String] {
        var hits: [String] = []
        for i in all.indices {
            for j in all.indices where j > i {
                let cut = all[i].1.intersection(all[j].1)
                let line = min(all[i].1.height, all[j].1.height)
                if !cut.isNull && cut.width > 1 && cut.height > line / 3 { hits.append("«\(all[i].0)» \(all[i].1) over «\(all[j].0)» \(all[j].1)") }
            }
        }
        return hits
    }

    // The largest size over the largest text size of the system on the device of the run: no
    // text sticks out of the card or runs over another, and the card scrolls to its end. On an
    // iPad the card is a column down the middle of the window (ReciApp.swift), and the window is
    // tall enough for a shorter card to fit whole: the scroll to the end is tried on the cards
    // longer than their view, and at least one is.
    func testTheLargestSizeOverTheLargestTextSizeLaysTheCardOut() {
        var longer: [String] = []
        for key in ["кућа", "захваљивати", "човек"] {
            open(key, size: largest, ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"])
            let window = app.windows.firstMatch.frame
            let (view, all) = card()
            XCTAssertGreaterThan(all.count, 15, "\(key): the texts of the card")
            let column = view.intersection(window)
            for (label, f) in all {
                XCTAssertTrue(f.minX >= column.minX - 1 && f.maxX <= column.maxX + 1, "\(key): «\(label)» \(f) sticks out of \(column)")
            }
            XCTAssertEqual(overlaps(all), [], key)
            if (all.map { $0.1.maxY }.max() ?? 0) > column.maxY { longer.append(key) }
            let report = app.buttons["report"].firstMatch
            for _ in 0..<20 where !(report.exists && report.isHittable && window.contains(report.frame)) { app.swipeUp(velocity: .slow) }
            XCTAssertTrue(report.isHittable, "\(key): the end of the card does not scroll into view")
        }
        XCTAssertFalse(longer.isEmpty, "no card is longer than its view: the scroll to its end was not tried")
    }

    // A word too wide for its line at the size makes the headword smaller, so that the word takes
    // one line rather than leaves its last letters for the next (tests/font-size.json, head): its
    // headword is no taller than the one line of a short word at the size, and less tall than that
    // line at the full size would be.
    func testTheHeadwordShrinksSoThatItsWidestWordFitsItsLine() {
        open(size: largest)
        let short = app.staticTexts["headword"].firstMatch.frame.height
        open("телефон", size: largest)
        let long = app.staticTexts["headword"].firstMatch.frame.height
        XCTAssertLessThanOrEqual(long, short + 1, "«телефон» is \(long) tall, a line of «кућа» \(short)")
        if app.windows.firstMatch.frame.width <= 402 {
            XCTAssertLessThan(long, short * 0.98, "The long headword should shrink on this narrow screen")
        }
        XCTAssertGreaterThan(long, short * 0.6 - 1, "«телефон» is \(long) tall, a line of «кућа» \(short)")
    }

    // A card found by the search follows the size as one opened by a link does.
    func testACardOpenedFromTheSearchFollowsTheSize() {
        app.launchArguments = fresh + ["-uitest-wordsize", "\(largest)"]
        app.launch()
        XCTAssertTrue(app.firstScreen())
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        field.takeFocus()
        field.typeText("кућа")
        let row = app.buttons.matching(NSPredicate(format: "label MATCHES %@", "(?s)кућа([^\\p{L}\\p{M}].*)?")).firstMatch
        XCTAssertTrue(app.inList(row), "no row of кућа")
        row.tap(.shows(app.buttons["word-speaker"].firstMatch))
        settle()
        let found = measure()
        open(size: largest)
        let linked = measure()
        XCTAssertEqual(found.speaker.width, 38 * k, accuracy: 1)
        for (part, _) in Self.parts {
            XCTAssertEqual(found.parts[part]!, linked.parts[part]!, accuracy: 1, part)
        }
    }
}
