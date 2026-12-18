import ReciCore
import SwiftUI

// How long the app took for what the timing test (TapTimingUITests) measures, inside the app, as
// TapTimingTest measures it on Android: a test outside sees the screen only after the snapshots
// and waits of XCUITest. In milliseconds: from the start to the first card asking for its links
// and to the links found, and from a tap on a word of the user's language to its card opened or
// its cards offered.
@MainActor
enum Timing {
    // The system uptime at the start of the app (ReciApp.init).
    static var start: TimeInterval = 0
    private(set) static var marks: [String: Int] = [:]
    private static var tapAt: TimeInterval = 0

    private static var now: TimeInterval { ProcessInfo.processInfo.systemUptime }

    // The first card asks for its links, and they are found: once per start.
    static func card() { if marks["card"] == nil { marks["card"] = Int((now - start) * 1000) } }
    static func links() { if marks["links"] == nil { marks["links"] = Int((now - start) * 1000) } }

    // A tap on a word of the user's language, and its card opened or cards offered: the last one.
    static func tapped() { tapAt = now }
    static func opened() { marks["tap"] = Int((now - tapAt) * 1000) }
}

// UI tests: with "-uitest-timing" the app shows, in an element no one sees, the marks of Timing
// and the reads of the word indexes (LemmaCache.readMs) and of the cards read alone
// (OtherDecks.peekMs), in milliseconds, as "card 900;links 1300;index sr-ru 80;alone 12". Read
// again four times a second.
struct TimingProbe: View {
    static let on = CommandLine.arguments.contains("-uitest-timing")

    var body: some View {
        TimelineView(.periodic(from: .now, by: 0.25)) { _ in
            probe(TimingProbe.line())
        }
    }

    private func probe(_ line: String) -> some View {
        Text(line)
            .font(.system(size: 2))
            .foregroundStyle(Color.clear)
            .allowsHitTesting(false)
            .accessibilityLabel(line)
            .accessibilityIdentifier("timing")
    }

    @MainActor
    static func line() -> String {
        var parts: [String] = ["card", "links", "tap"].compactMap { (k: String) -> String? in Timing.marks[k].map { "\(k) \($0)" } }
        parts += LemmaCache.readMs.keys.sorted().map { (id: String) -> String in "index \(id) \(LemmaCache.readMs[id] ?? 0)" }
        if OtherDecks.peekMs >= 0 { parts.append("alone \(OtherDecks.peekMs)") }
        return parts.isEmpty ? "none" : parts.joined(separator: ";")
    }
}

#if DEBUG
// UI tests: the timing marks of a new start (UITestRestart).
extension Timing {
    static func restartForUITest() {
        start = ProcessInfo.processInfo.systemUptime
        marks = [:]
        tapAt = 0
    }
}
#endif
