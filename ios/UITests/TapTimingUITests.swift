import XCTest

// How long the words of a card take to open cards on the iPhone, as TapTimingTest.kt measures
// them on Android: from the start to the first card and to its words opening cards, and from a
// tap on a Russian word to its card of ru-sr, with the reads of the word indexes and of the card
// read alone. The app measures them itself (Timing) and shows them to the test (TimingProbe):
// seen from here, each would carry the snapshots and waits of XCUITest. A tap is also measured
// from here, to its card on screen, marked as such. The numbers are printed as "ReciTiming:"
// lines, which the CI puts in the summary of the run; the test asserts only that each comes at
// all, within a minute, so that a slow simulator does not fail it. The UI tests run a debug
// build: compare the numbers with those of the same device, not with a release build. A measure
// to compare a change of the lookup with:
// xcodebuild test ... -only-testing:ReciUITests/TapTimingUITests
final class TapTimingUITests: XCTestCase {
    private var app: XCUIApplication!
    private let limit: TimeInterval = 60

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private var device: String {
        let env = ProcessInfo.processInfo.environment
        return "\(env["SIMULATOR_DEVICE_NAME"] ?? "device"), iOS \(env["SIMULATOR_RUNTIME_VERSION"] ?? ProcessInfo.processInfo.operatingSystemVersionString)"
    }

    private func log(_ what: String, _ ms: Int) {
        print("ReciTiming: \(what): \(ms) ms (\(device))")
    }

    private func ms(_ since: TimeInterval) -> Int { Int((ProcessInfo.processInfo.systemUptime - since) * 1000) }

    // Stress marks and case aside.
    private func same(_ word: String) -> NSPredicate { NSPredicate(format: "label ==[cd] %@", word) }

    private func card(_ word: String) -> XCUIElement {
        app.staticTexts.matching(identifier: "headword").matching(same(word)).firstMatch
    }

    private func word(_ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: "word").matching(same(text)).firstMatch
    }

    private func foreign(_ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: "foreign-word").matching(same(text)).firstMatch
    }

    // Whether [holds] comes true within the limit, looked at every 50 ms: each look takes a
    // snapshot of the screen in the app, which a tighter loop would slow down.
    private func comes(_ holds: () -> Bool) -> Bool {
        let end = Date().addingTimeInterval(limit)
        while !holds() {
            if Date() > end { return false }
            Thread.sleep(forTimeInterval: 0.05)
        }
        return true
    }

    // What the app measured, by the probe: "card", "links", "tap", "index sr-ru", "alone", in
    // milliseconds.
    private func probed() -> [String: Int] {
        let probe = app.descendants(matching: .any)["timing"].firstMatch
        guard probe.exists else { return [:] }
        var out: [String: Int] = [:]
        for part in probe.label.split(separator: ";") {
            let words = part.split(separator: " ")
            if words.count >= 2, let n = Int(words[words.count - 1]) { out[words.dropLast().joined(separator: " ")] = n }
        }
        return out
    }

    // The first card after a start: from the start of the app to the card asking for its links,
    // and to its words opening cards.
    func testTheWordsOfTheFirstCardOpenCards() {
        app.launchArguments = fresh + ["-uitest-timing", "-uitest-open", "w:велики"]
        app.launch()
        XCTAssertTrue(comes { card("велики").exists }, "the card did not show")
        XCTAssertTrue(comes { word("кућу").exists }, "the words of the card open no cards")
        var inside: [String: Int] = [:]
        XCTAssertTrue(comes {
            inside = probed()
            return inside["links"] != nil
        }, "the app measured no links")
        if let n = inside["card"] { log("first card shown", n) }
        if let n = inside["links"] { log("first card links", n) }
        if let n = inside["index sr-ru"] { log("index of sr-ru read", n) }
    }

    // A tap on a Russian word of the translation of an example: from the touch to its card of
    // ru-sr on screen, the Russian deck not held before.
    func testATapOnARussianWordOpensItsCard() {
        app.launchArguments = fresh + ["-uitest-timing", "-uitest-open", "w:захваљивати"]
        app.launch()
        let w = foreign("Благодарю")
        XCTAssertTrue(w.waitForExistence(timeout: limit), "«Благодарю» of the translation is not there")
        let header = app.staticTexts["ru → sr"]
        app.shown(w).tap(.shows(header))
        XCTAssertTrue(comes { header.exists && card("благодарить").exists }, "the card of благодарить did not show")
        let seen = ms(lastTapSent)
        var inside: [String: Int] = [:]
        XCTAssertTrue(comes {
            inside = probed()
            return inside["tap"] != nil
        }, "the app measured no tap")
        if let n = inside["tap"] { log("Russian word tapped to its card", n) }
        log("Russian word tapped to its card on screen, seen by XCUITest", seen)
        if let n = inside["index ru-sr"] { log("index of ru-sr read", n) }
        if let n = inside["alone"] { log("its card read alone", n) }
    }
}
