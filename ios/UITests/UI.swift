import XCTest

// How long a test waits for what it expects. A simulator of the CI answers a query in about a
// second, and the first keyboard of a fresh simulator holds the screen for seconds.
let uiWait: TimeInterval = 30

// How long a test waits for a new deck to load or the text of a deck to be searched: on an
// iPhone 17 Pro Max of the CI one check of a settings row took 30 s while a deck loaded.
let uiLoad: TimeInterval = 90

// How long a test watches for what must not come: what the app still has on its way comes
// within it.
let uiQuiet: TimeInterval = 3

// What a tap is for. The tap waits for it, and fails without it.
struct Effect {
    let what: String
    let holds: () -> Bool
    // Must hold all through uiQuiet, not only come to hold: for a tap that must change nothing.
    var quiet = false
    // Whether it must not hold before the tap; false for .unseen.
    var new = true

    // An element comes: a screen, a popup, a toast.
    static func shows(_ el: XCUIElement) -> Effect { Effect(what: "\(el) to show") { el.exists } }

    // An element goes.
    static func hides(_ el: XCUIElement) -> Effect { Effect(what: "\(el) to go") { !el.exists } }

    // Nothing changes: the element stays there with its label for uiQuiet. For a tap that must
    // open nothing.
    static func stays(_ el: XCUIElement) -> Effect {
        let label = el.label
        return Effect(what: "\(el) to stay «\(label)»", holds: { el.exists && el.label == label }, quiet: true)
    }

    // The effect shows nowhere on this screen, and the test checks it later as it says: for a
    // control that tells nothing of its state.
    static func unseen(_ what: String) -> Effect { Effect(what: what, holds: { true }, new: false) }

    // An element turns selected: a chip of a choice.
    static func selected(_ el: XCUIElement) -> Effect { Effect(what: "\(el) to be selected") { el.exists && el.isSelected } }

    // The selection of an element turns over: a star, a chip of several that may be chosen.
    static func turned(_ el: XCUIElement) -> Effect {
        let before = el.isSelected
        return Effect(what: "\(el) to turn \(before ? "off" : "on")") { el.exists && el.isSelected != before }
    }

    // A field takes the keyboard focus. It may come only with the tap: to ask an element that is not
    // there for anything but exists fails the test at once, here and below.
    static func focus(_ field: XCUIElement) -> Effect {
        Effect(what: "\(field) to take the focus") { field.exists && NSPredicate(format: "hasKeyboardFocus == true").evaluate(with: field) }
    }

    // «Дальше» on a card: another word or another article comes.
    static func nextCard(_ app: XCUIApplication) -> Effect {
        let word = app.staticTexts["headword"], article = app.staticTexts["articleTitle"]
        let card = { word.exists ? "word \(word.label)" : article.exists ? "article \(article.label)" : nil }
        let before = card()
        return Effect(what: "the next card after \(before ?? "none")") {
            let now = card()
            return now != nil && now != before
        }
    }

    // The value of an element becomes one of these.
    static func value(_ el: XCUIElement, in values: [String]) -> Effect {
        Effect(what: "\(el) to read one of \(values)") { el.exists && values.contains(el.value as? String ?? "") }
    }
}

// True once [holds] does, asked until [timeout] runs out.
func eventually(_ timeout: TimeInterval = uiWait, _ holds: () -> Bool) -> Bool {
    let end = Date().addingTimeInterval(timeout)
    while true {
        if holds() { return true }
        if Date() > end { return false }
        Thread.sleep(forTimeInterval: 0.1)
    }
}

// Two frames are the same to half a point: the frame of a view that did not move may come back from
// another layout with another rounding.
func assertSame(_ a: CGRect, _ b: CGRect, _ what: String, file: StaticString = #filePath, line: UInt = #line) {
    for (x, y) in [(a.minX, b.minX), (a.minY, b.minY), (a.width, b.width), (a.height, b.height)] {
        XCTAssertEqual(x, y, accuracy: 0.5, "\(what): \(a) and \(b)", file: file, line: line)
    }
}

// Whether [holds] does all the while until [timeout] runs out.
private func throughout(_ timeout: TimeInterval, _ holds: () -> Bool) -> Bool {
    let end = Date().addingTimeInterval(timeout)
    while Date() < end {
        if !holds() { return false }
        Thread.sleep(forTimeInterval: 0.1)
    }
    return holds()
}

extension XCUIElement {
    // Whether the element is there, or comes within [timeout]. waitForExistence first looks a
    // second after it is called, also for an element that is there already, and the UI tests
    // wait so for most elements they expect: one look at once spares that second, and an
    // element not there yet is waited for by waitForExistence as before. For what must not
    // come, a wait of uiQuiet, waitForExistence stays: it is the whole wait that tells there.
    func appears(within timeout: TimeInterval) -> Bool {
        exists || waitForExistence(timeout: timeout)
    }
}

extension XCUIApplication {
    // The first screen after a launch: a card, or an article where the deck starts with one.
    func firstScreen() -> Bool { eventually { staticTexts["headword"].exists || staticTexts["articleTitle"].exists } }

    // The app left for the home screen and opened again, as a user does: a next start for what
    // waits for one. Each step waits for the app to be where the step put it. On a slow
    // simulator the press of Home may reach the app seconds after it returns: on an iPhone 17 Pro
    // of the CI the app left 13 s after the press, once activate() had found it still in front
    // and done nothing, and it stayed in the background.
    // In front again, the window of the app may read smaller than the screen for a moment: a third
    // of it on an iPhone 16 of the CI, and shown() took that for the screen and dragged the
    // settings away from the slider it was to bring into view. The step ends once the window is
    // as large as before the press.
    func comeBack(file: StaticString = #filePath, line: UInt = #line) {
        let whole = windows.firstMatch.frame
        XCUIDevice.shared.press(.home)
        // A sleeping poll saw the app in front for the whole wait; XCTWaiter turns the run loop.
        let left = XCTNSPredicateExpectation(predicate: NSPredicate(format: "state != %lu", XCUIApplication.State.runningForeground.rawValue), object: self)
        XCTAssertEqual(XCTWaiter().wait(for: [left], timeout: uiWait), .completed, "\(self) did not leave for the home screen", file: file, line: line)
        activate()
        XCTAssertTrue(wait(for: .runningForeground, timeout: uiWait), "\(self) did not come back", file: file, line: line)
        var now = CGRect.null
        let grown = eventually {
            now = self.windows.firstMatch.frame
            return now == whole
        }
        XCTAssertTrue(grown, "the window of \(self) stays at \(now), not \(whole) as before the app left", file: file, line: line)
    }
}

// How far from the top and the bottom of the window a tap may be taken by the system for a
// gesture of its own: on an iPhone SE its gesture gate took a tap 26.5 pt above the bottom edge,
// and the app saw the touch cancelled.
let edgeMargin: CGFloat = 40

// The window of the app; the same for the whole run.
private var knownWindow: CGRect?
private var uiWindow: CGRect {
    if let w = knownWindow { return w }
    let w = XCUIApplication().windows.firstMatch.frame
    if !w.isEmpty { knownWindow = w }
    return w
}

// The touch log of the app (TouchLog), or nil where the app shows none.
func touchLog() -> String? {
    let log = XCUIApplication().descendants(matching: .any)["uitest-touches"].firstMatch
    return log.exists ? log.label : nil
}

// What the app got of the touches, against the time the tap was sent: no touch after it means
// the tap never reached the app; a touch that began and ended on the control means the app
// dropped it.
private func touchesSeen(since sent: TimeInterval) -> String {
    String(format: "the tap was sent at %.2f, the touches the app got: ", sent) + (touchLog() ?? "no touch log")
}

// The entries of a touch log from [sent] on, without their times.
private func touchEntries(_ log: String, since sent: TimeInterval) -> [String] {
    log.components(separatedBy: "; ").compactMap { entry -> String? in
        let parts = entry.split(separator: " ", maxSplits: 1).map(String.init)
        guard parts.count == 2, let t = Double(parts[0]), t >= sent else { return nil }
        return parts[1]
    }
}

// Of a touch that began and was cancelled before its lift, in [lines]: the recognizers that took
// it, read from "why: ..., taken by A ended, B began, idle C failed"; nil for no such touch.
private func cancelTakers(_ lines: [String]) -> [String]? {
    guard lines.contains(where: { $0.hasPrefix("began (") }),
          lines.contains(where: { $0.hasPrefix("cancelled (") }),
          !lines.contains(where: { $0.hasPrefix("ended (") }),
          let why = lines.first(where: { $0.hasPrefix("why: ") }),
          let from = why.range(of: "taken by ") else { return nil }
    let rest = why[from.upperBound...]
    let upTo = rest.range(of: ", idle ").map { rest[..<$0.lowerBound] } ?? rest
    return upTo.components(separatedBy: ", ")
}

// Whether the system took the touch of a tap sent at [sent], by the touch log of the app: the
// touch began and was cancelled before its lift, and the one recognizer that ended on it is the
// system gesture gate of UIKit, which ends when a gesture of the system takes the touch and then
// cancels it in the app. No recognizer of the app ended, and no touch ended, so the control never
// saw the lift of the finger and did nothing. A cancel with no gate in it is not counted here: it
// came on an idle main thread and on a busy one, with a recognizer of the app in it and with none,
// and this log does not name who made it. touchLost counts the ones the simulator makes.
func systemTook(_ log: String, since sent: TimeInterval) -> Bool {
    let gate = "_UISystemGestureGateGestureRecognizer ended"
    guard let took = cancelTakers(touchEntries(log, since: sent)) else { return false }
    return took.contains(gate) && !took.contains { $0 != gate && $0.hasSuffix(" ended") }
}

// Whether the simulator lost the rest of a tap or a drag sent at [sent], by the touch log of the
// app: the touch was cancelled before its lift at the point where it began, and no recognizer of
// the app took it. The recognizer of the controls of SwiftUI may be cancelled with it, and has then
// done nothing.
// A drag the app got ends where the finger lifted, also at the end of a page. On an iPhone 17
// Pro Max of run 50375947921 the simulator attached the digitizer of a swipe twice and skipped
// every move as one with no touch down: the app saw the touch go down, then cancelled as the
// digitizer went away. The lift of a tap is lost so too: on an iPhone 16 of run 51618546168 the log
// of the simulator skips it the same way, and the app saw a cancel as the digitizer went away. On an
// iPhone 17 Pro of run 51829101989 that log is the same for a tap whose recognizer was cancelled.
func touchLost(_ log: String, since sent: TimeInterval) -> Bool {
    let lines = touchEntries(log, since: sent)
    func point(_ phase: String) -> String? {
        lines.first { $0.hasPrefix(phase + " (") }.map { String($0.dropFirst(phase.count + 2).prefix { $0 != ")" }) }
    }
    // The views under the touch unchanged (still in its window, the same view at the point) and
    // the app and its scene active, as in that run: a view gone or moved under the touch, or the
    // app going away, is a cause in the app or the test, and the swipe is not sent again.
    let cancelled = lines.first { $0.hasPrefix("cancelled (") } ?? ""
    let why = lines.first { $0.hasPrefix("why: ") } ?? ""
    let took = cancelTakers(lines)
    return (took == ["none of the app"] || took == ["UIKitResponderGestureRecognizer cancelled"]) && point("cancelled") == point("began")
        && cancelled.contains(" still in its window ") && cancelled.hasSuffix("the point now hits the same view")
        && why.hasPrefix("why: app active, scene active,")
}

// What is on the screen, for a failure: the top of the tree of the app in the message, the
// whole tree and a screenshot attached to the result.
private func screenRecord() -> String {
    let tree = XCUIApplication().debugDescription
    XCTContext.runActivity(named: "The screen at the failure") { activity in
        activity.add(XCTAttachment(screenshot: XCUIScreen.main.screenshot()))
        activity.add(XCTAttachment(string: tree))
    }
    // The top of the tree, and what may cover the element below it: the keyboard with the bar of
    // its suggestions, an alert, a sheet.
    let lines = tree.split(separator: "\n").map(String.init)
    let covers = lines.dropFirst(60).filter { line in
        ["Keyboard, ", "'inputView'", "'SystemInputAssistantView'", "Alert, ", "Sheet, "].contains { line.contains($0) }
    }
    return (lines.prefix(60) + (covers.isEmpty ? [] : ["  ... and further down:"] + covers)).joined(separator: "\n")
}

// The part of a form that shows its rows. In a sheet smaller than the window, as on an iPad, past its
// edges is the dimmed page, and a tap there closes the sheet. On a phone the title of the screen
// stands over it: a row scrolled up under the title is still in the tree, and a tap there goes to the
// title. Its navigation bar, one of [bars], lies over its top. Nil for a narrower form down to the
// bottom of the window.
func formRoom(_ form: CGRect, bars: [CGRect], window: CGRect) -> CGRect? {
    guard !form.isEmpty, form.width >= window.width - 1 || form.maxY < window.maxY - 1 else { return nil }
    let own = bars.filter { abs($0.minY - form.minY) <= 1 && $0.minX < form.maxX && $0.maxX > form.minX && $0.maxY < form.maxY }
    let top = own.map(\.maxY).max() ?? form.minY
    return CGRect(x: form.minX, y: top, width: form.width, height: form.maxY - top)
}

extension XCUIElementSnapshot {
    // The frames of the scroll views this element is in, the outermost first; nil if not in [tree].
    // A form is a collection view, which counts by its formRoom. One in a scroll view
    // is a row of pages, as that of the themes, and does not.
    func scrolls(in tree: XCUIElementSnapshot) -> [CGRect]? {
        func bars(_ s: XCUIElementSnapshot) -> [CGRect] {
            (s.elementType == .navigationBar ? [s.frame] : []) + s.children.flatMap(bars)
        }
        func room(_ s: XCUIElementSnapshot, _ above: [CGRect]) -> CGRect? {
            if s.elementType == .scrollView { return s.frame }
            guard s.elementType == .collectionView, above.isEmpty else { return nil }
            return formRoom(s.frame, bars: bars(tree), window: tree.frame)
        }
        func find(_ s: XCUIElementSnapshot, _ above: [CGRect]) -> [CGRect]? {
            if s.elementType == elementType && s.identifier == identifier && s.label == label && s.frame == frame {
                return above
            }
            let inner = above + (room(s, above).map { [$0] } ?? [])
            for c in s.children { if let found = find(c, inner) { return found } }
            return nil
        }
        return find(tree, [])
    }
}

// When the last tap of tapAndWait was sent, by the system uptime: the timing test measures from it.
private(set) var lastTapSent: TimeInterval = 0

extension XCUIElement {
    // The one tap of the UI tests. It waits for the element to stand still, out of a scroll, an
    // animation or the keyboard coming in, and to be hittable where it stands, taps it, and
    // waits for [effect]. A tap with no effect fails with what the screen showed: an app that
    // ignores a tap on a still, hittable control has a bug, and a second tap would hide it.
    // A second tap is allowed only for a case proven to be the test environment, each named
    // here in one line:
    // - the system took the touch (systemTook): the gate of the system gestures cancelled a tap
    //   on the search button of a slow iPhone 17 Pro Max before the app got it, and a tap on the
    //   star of a card of an iPad Pro 13 that the app had on time.
    // - the simulator lost the lift of the finger (touchLost), so the control did nothing.
    func tap(_ effect: Effect, file: StaticString = #filePath, line: UInt = #line) {
        tapAndWait(nil, effect, file: file, line: line)
    }

    // A text field made ready for typing: tapped for the focus unless it has it once it stands
    // still. A screen may focus its field as it opens, while the field still moves in.
    func takeFocus(file: StaticString = #filePath, line: UInt = #line) {
        let focus = Effect.focus(self)
        if !focus.holds() { tapAndWait(nil, focus, unlessHolds: true, file: file, line: line) }
    }

    // A hold, waited for as a tap.
    func press(forDuration hold: TimeInterval, _ effect: Effect, file: StaticString = #filePath, line: UInt = #line) {
        tapAndWait(nil, effect, hold: hold, file: file, line: line)
    }

    // The same, at a point of the element in fractions of its size: a control the element holds,
    // or a place beside the others. Only the element is waited for to stand still: the place
    // may be on a scrim or a region no query calls hittable. On an iPad a place past the edge of the
    // form or the scroll view of the element is brought in first.
    func tap(at offset: CGVector, _ effect: Effect, file: StaticString = #filePath, line: UInt = #line) {
        tapAndWait(offset, effect, file: file, line: line)
    }

    // [unlessHolds]: no tap at all when the effect holds once the element stands still.
    private func tapAndWait(_ offset: CGVector?, _ effect: Effect, hold: TimeInterval = 0, unlessHolds: Bool = false, file: StaticString, line: UInt) {
        func send() {
            lastTapSent = ProcessInfo.processInfo.systemUptime
            if let offset { coordinate(withNormalizedOffset: offset).tap() } else if hold > 0 { press(forDuration: hold) } else { tap() }
        }
        var seen = "not there"
        guard let before = stillFrame(at: offset, seen: &seen) else {
            XCTFail("\(self) did not stand still and hittable in \(Int(uiWait)) s: \(seen)\n\(screenRecord())", file: file, line: line)
            return
        }
        // An effect that holds before the tap would pass a tap the app ignored. The effects that
        // may hold before by design are .unseen and the quiet ones.
        if effect.new && !effect.quiet && effect.holds() {
            if unlessHolds { return }
            XCTFail("\(effect.what) holds before the \(hold > 0 ? "hold" : "tap") on \(self), so it cannot show that the app took it: give the tap an effect only the tap brings\n\(screenRecord())", file: file, line: line)
            return
        }
        var sent = ProcessInfo.processInfo.systemUptime
        send()
        if effect.quiet ? throughout(uiQuiet, effect.holds) : eventually(uiWait, effect.holds) { return }
        if !effect.quiet, let log = touchLog(), systemTook(log, since: sent) || touchLost(log, since: sent) {
            print("UI-RETRY: the system took or lost the \(hold > 0 ? "hold" : "tap") on \(self) at \(file):\(line), sent at \(String(format: "%.2f", sent)): \(log)")
            sent = ProcessInfo.processInfo.systemUptime
            send()
            if eventually(uiWait, effect.holds) { return }
        }
        let after = (try? snapshot())?.frame
        let hittable = after.map { uiWindow.contains($0) ? "\(isHittable)" : "off the window" } ?? "gone"
        XCTFail("no \(effect.what) in \(Int(effect.quiet ? uiQuiet : uiWait)) s after a \(hold > 0 ? "hold" : "tap") on \(self) at \(before); after it the element is at \(after.map { "\($0)" } ?? "-"), hittable: \(hittable)\n\(touchesSeen(since: sent))\n\(screenRecord())", file: file, line: line)
    }

    // The frame of the element once it stands still: two snapshots in a row give the same frame.
    // Whole in the window it must be hittable too; wholly out of it, XCTest's tap scrolls it in.
    // Whole in the window but cut by the edge of its own scroll view, it is brought in first.
    // Partly off the window, or with its middle at the top or bottom edge, where the system may
    // take the touch, it is dragged clear first where its scroll view lets it, and tapped where
    // it stands where not. Nil if that never came; [seen] tells what came instead.
    // [offset]: the point to tap, which need not be hittable; nil for a tap at the middle.
    private func stillFrame(at offset: CGVector?, seen: inout String) -> CGRect? {
        let hittable = offset == nil
        let end = Date().addingTimeInterval(uiWait)
        var last: CGRect?
        var drags = 0
        var dragged: CGRect?
        var late = false
        while true {
            // A slow simulator may answer one query in most of the wait: one more look past the
            // end lets a frame seen in time be compared.
            if Date() >= end {
                guard last != nil, !late else { break }
                late = true
            }
            let now = (try? snapshot())?.frame
            if let f = now, f == last, !f.isEmpty {
                // A tap at a point of the element lands near the edge as well as one at its middle.
                let edge = atEdge(f)
                let past = offset.map { isPast(f.minY + f.height * $0.dy) } ?? false
                let fine = !hittable || !uiWindow.contains(f) || isHittable
                if fine && edge == nil && !past && (!hittable || !f.intersects(uiWindow)) { return f }
                seen = "still at \(f), " + (edge ?? (past ? "past the edge of its form" : fine ? "hittable" : "not hittable"))
                // XCTest calls an element hittable when a sliver of it shows past the edge of its
                // scroll view, and touches that sliver, where its control may not catch the touch.
                // At an edge, a drag that moved nothing found its scroll view at the end.
                if drags < 4, !(fine && f == dragged), let how = bringIn(f, cutOnly: fine && edge == nil) {
                    drags += 1
                    dragged = f
                    seen += "; " + how
                    print("UI-DRAG: \(self) \(edge.map { $0 + "; " } ?? "")\(how)")
                    last = nil
                    continue
                }
                if fine && !past { return f }
            } else {
                seen = now.map { "moving, at \($0)" } ?? "not there"
            }
            last = now
            if now == nil { Thread.sleep(forTimeInterval: 0.1) }
        }
        return nil
    }

    // Whether the height [y] on the screen of an iPad is outside a scroll view or form of the element.
    private func isPast(_ y: CGFloat) -> Bool {
        guard uiWindow.width > 700, let tree = try? XCUIApplication().snapshot() else { return false }
        return scrolls(around: tree)?.contains { y < $0.minY || y > $0.maxY } ?? false
    }

    // Why a tap at the middle of the element, at least partly in the window, may not reach the
    // app: the element runs off the window, or its middle lies within edgeMargin of the top or
    // bottom of the window. Nil when neither.
    private func atEdge(_ f: CGRect) -> String? {
        let w = uiWindow
        guard f.intersects(w) else { return nil }
        if !w.contains(f) { return "partly off the window \(w)" }
        if f.midY < w.minY + edgeMargin || f.midY > w.maxY - edgeMargin {
            return "its middle within \(Int(edgeMargin)) pt of an edge of the window \(w)"
        }
        return nil
    }

    // The frames of the scroll views the element is in, the outermost first, as [tree] has them;
    // nil if the element is not in it.
    func scrolls(around tree: XCUIElementSnapshot) -> [CGRect]? {
        (try? snapshot())?.scrolls(in: tree)
    }

    // An element in the window that no tap reaches, when the tree tells why: it lies past the
    // edge of the scroll view it is in, under the keyboard with the bar of its suggestions, or
    // within edgeMargin of the top or bottom of the window. That scroll view is dragged by what
    // hides it, as a user would, along its right edge, where no control catches the drag. Nil,
    // with nothing done, when the tree shows no such cause. [cutOnly]: the element is hittable
    // and clear of the window edges, and only a cut by its own scroll view counts.
    private func bringIn(_ f: CGRect, cutOnly: Bool) -> String? {
        guard let tree = try? XCUIApplication().snapshot(), let around = scrolls(around: tree) else { return nil }
        var cover = uiWindow.maxY
        func walk(_ s: XCUIElementSnapshot) {
            if (s.elementType == .keyboard || s.identifier == "SystemInputAssistantView") && s.frame.intersects(uiWindow) {
                cover = min(cover, s.frame.minY)
            }
            for c in s.children { walk(c) }
        }
        walk(tree)
        // A form with no formRoom counts for what the keyboard covers.
        func form(_ s: XCUIElementSnapshot) -> CGRect? {
            if s.elementType == .collectionView && s.frame.contains(CGPoint(x: f.midX, y: f.midY)) { return s.frame }
            return s.children.lazy.compactMap(form).first
        }
        guard let scroll = around.last ?? (cover < uiWindow.maxY ? form(tree) : nil) else { return nil }
        let shown = scroll.intersection(uiWindow.insetBy(dx: 0, dy: edgeMargin))
        let room = CGRect(x: shown.minX, y: shown.minY, width: shown.width, height: min(shown.maxY, cover) - shown.minY)
        guard room.height > 60 else { return nil }
        // A margin of the window or the keyboard keeps no tap from the middle of a hittable
        // element; a sliver past its scroll view draws XCTest's tap to that sliver.
        let cut = cutOnly ? scroll.intersection(uiWindow) : room
        // Positive moves the content down.
        var shift: CGFloat
        // Frames that only differ in rounding, as a chip and the row it fills, are no cut.
        if f.maxY > cut.maxY + 1 && f.minY > cut.minY {
            shift = -(f.maxY - room.maxY + 16)
        } else if f.minY < cut.minY - 1 && f.maxY < cut.maxY {
            shift = room.minY - f.minY + 16
        } else {
            return nil
        }
        shift = max(-(room.height - 20), min(room.height - 20, shift))
        let origin = XCUIApplication().coordinate(withNormalizedOffset: .zero)
        let from = origin.withOffset(CGVector(dx: room.maxX - 8, dy: room.midY - shift / 2))
        // Slow and held at the end, a drag moves the content by its own length and no further.
        from.press(forDuration: 0.1, thenDragTo: from.withOffset(CGVector(dx: 0, dy: shift)), withVelocity: .slow, thenHoldForDuration: 0.3)
        return "hidden in the scroll view at \(scroll), clear of the keyboard down to \(cover): dragged it by \(shift)"
    }
}

// A test that starts the app afresh with the arguments the running app was started with may
// have that app made anew in place instead of a new process (UITestRestart in the app): a launch
// is a good part of a UI test on a simulator of the CI. Only with REUSE_LAUNCH set (the CI's
// "reuse" input), only for the first start of a test, only after a test that passed, only for a
// fresh install ("-uitest-reset") and only when the app tells it was started with the same
// arguments. What the app keeps then must be what it kept after the new start it was made at:
// each key of its defaults, each file, the tours and the decks held. A difference fails the test
// and names the items; with REUSE_LAUNCH=report it is only printed.
enum Reuse {
    static let mode = ProcessInfo.processInfo.environment["REUSE_LAUNCH"] ?? ""
    static var on: Bool { mode == "1" || mode == "report" }
    fileprivate static var launchesInTest = 0
    fileprivate static var lastPassed = false
    fileprivate static var lastTest = ""
    // What the app kept right after a new start, by its arguments.
    fileprivate static var cold: [[String]: [String: String]] = [:]
    // The day those starts were made on. The app keeps the date of its counts and of its
    // statistics, so after midnight even a new start keeps something else.
    private static var day = Date.distantPast
    fileprivate static func forgetAnotherDay() {
        guard !Calendar.current.isDateInToday(day) else { return }
        cold = [:]
        day = Date()
    }
    // The items two new starts with the same arguments keep different, such as a time or a
    // random id: they say nothing of what a test left behind. Those seen so far are known
    // (the ids and times of the statistics, the time of the last check for a dictionary
    // update, the time a card was last shown); others are learned when two new starts differ.
    fileprivate static var volatile: Set<String> = []

    fileprivate static func isVolatile(_ item: String) -> Bool {
        if volatile.contains(item) { return true }
        guard let mark = item.firstIndex(of: "#") else { return false }
        let file = item[..<mark], last = item[item.index(after: mark)...].split(separator: ".").last ?? ""
        if file.hasSuffix("/telemetry.json") { return ["id", "feedbackId", "last", "triedAt"].contains(last) }
        if file.hasSuffix("state.json") { return last == "triedAt" }
        if file.hasSuffix("progress.json") { return last == "last" }
        return false
    }
    private static var observer: Observer?

    private final class Observer: NSObject, XCTestObservation {
        func testCaseWillStart(_ testCase: XCTestCase) { Reuse.launchesInTest = 0 }
        func testCaseDidFinish(_ testCase: XCTestCase) {
            Reuse.lastPassed = testCase.testRun?.hasSucceeded ?? false
            Reuse.lastTest = testCase.name
        }
    }

    fileprivate static func observe() {
        guard observer == nil else { return }
        let o = Observer()
        observer = o
        XCTestObservationCenter.shared.addTestObserver(o)
    }

    static func post(_ name: String) {
        CFNotificationCenterPostNotification(CFNotificationCenterGetDarwinNotifyCenter(), CFNotificationName(name as CFString), nil, nil, true)
    }

    // FNV-1a, 64 bits, as the app hashes.
    fileprivate static func hash(_ text: String) -> String {
        var h: UInt64 = 0xcbf29ce484222325
        for b in text.utf8 {
            h ^= UInt64(b)
            h = h &* 0x100000001b3
        }
        return String(h, radix: 16)
    }

    // What the app keeps, asked for anew: the number of the restarts it made and its items; nil
    // when the app does not answer (it was not started for a fresh install, or not at all).
    fileprivate static func state(_ app: XCUIApplication, within timeout: TimeInterval) -> (restarts: Int, items: [String: String])? {
        let el = app.descendants(matching: .any)["uitest-state"].firstMatch
        func read() -> (Int, Int, [String: String])? {
            guard el.exists else { return nil }
            let parts = el.label.split(separator: " ").map(String.init)
            guard parts.count >= 2, let request = Int(parts[0]), let restarts = Int(parts[1]) else { return nil }
            var items: [String: String] = [:]
            for p in parts.dropFirst(2) {
                guard let eq = p.lastIndex(of: "=") else { continue }
                items[String(p[..<eq])] = String(p[p.index(after: eq)...])
            }
            return (request, restarts, items)
        }
        let before = read()?.0 ?? 0
        post("rs.finist.reci.uitest-state")
        var got: (Int, Int, [String: String])?
        _ = eventually(timeout) {
            got = read()
            return (got?.0 ?? 0) > before
        }
        guard let got, got.0 > before else { return nil }
        return (got.1, got.2)
    }

    // The items that differ, and how.
    // An item the app still writes ("pending") is not compared, nor anything of the dictionary
    // while either side was checking for an update of it: the check writes its files when it
    // ends, which one side may have seen and the other not yet.
    fileprivate static func changed(_ a: [String: String], _ b: [String: String]) -> [String] {
        let checking = a["dict"] == "checking" || b["dict"] == "checking"
        return Set(a.keys).union(b.keys).sorted().filter { k in
            a[k] != b[k] && a[k] != "pending" && b[k] != "pending" && !(checking && (k == "dict" || k.contains("/dict/")))
        }
    }

    // How the items that differ and are not volatile differ.
    fileprivate static func differences(_ a: [String: String], _ b: [String: String]) -> [String] {
        changed(a, b).filter { !isVolatile($0) }.map { "\($0): \(a[$0] ?? "none") -> \(b[$0] ?? "none")" }
    }
}

extension XCUIApplication {
    // Starts the app with its launchArguments for a fresh install and waits for its first screen,
    // in a new process or made anew in place (Reuse).
    func startFresh(file: StaticString = #filePath, line: UInt = #line) -> Bool {
        Reuse.observe()
        Reuse.forgetAnotherDay()
        defer { Reuse.launchesInTest += 1 }
        let args = launchArguments
        let fresh = args.contains("-uitest-reset")
        if Reuse.on, fresh, Reuse.launchesInTest == 0, Reuse.lastPassed, let cold = Reuse.cold[args],
           state == .runningForeground, let now = Reuse.state(self, within: 3),
           now.items["args"] == Reuse.hash(args.joined(separator: "\u{1}")) {
            let t = Date()
            Reuse.post("rs.finist.reci.uitest-restart")
            var made = false
            _ = eventually(uiWait) {
                made = (Reuse.state(self, within: 1)?.restarts ?? -1) > now.restarts
                return made
            }
            let first = made && firstScreen()
            let after = first ? Reuse.state(self, within: uiWait) : nil
            if let after {
                let all = Reuse.changed(cold, after.items)
                let diff = Reuse.differences(cold, after.items)
                print(String(format: "UI-REUSE: made anew in %.2f s after %@, %@ (%d items that differ between new starts too)",
                             Date().timeIntervalSince(t), Reuse.lastTest,
                             diff.isEmpty ? "same as a new start" : "differs: " + diff.joined(separator: "; "), all.filter { Reuse.isVolatile($0) }.count))
                if !diff.isEmpty && Reuse.mode == "1" {
                    XCTFail("the app made anew after \(Reuse.lastTest) keeps what a new start does not: \(diff.joined(separator: "; "))", file: file, line: line)
                }
                return true
            }
            // Not made anew: nothing to compare, and a new start follows. Strict, it is a failure
            // of the making anew, told as such.
            let why = !made ? "it did not tell a restart" : !first ? "no first screen came" : "it did not tell its state"
            print("UI-REUSE: the app was not made anew after \(Reuse.lastTest): \(why); a new start")
            if Reuse.mode == "1" {
                XCTFail("the app was not made anew after \(Reuse.lastTest): \(why)", file: file, line: line)
            }
        }
        if Reuse.on, fresh, Reuse.launchesInTest == 0 {
            print("UI-REUSE: a new start: " + (!Reuse.lastPassed ? "the test before did not pass" : Reuse.cold[args] == nil ? "no new start with these arguments yet"
                : state != .runningForeground ? "the app is not in front" : "the app runs with other arguments or does not answer"))
        }
        let t = Date()
        launch()
        guard firstScreen() else { return false }
        if Reuse.on { print(String(format: "UI-REUSE: new start in %.2f s", Date().timeIntervalSince(t))) }
        if Reuse.on, fresh, let s = Reuse.state(self, within: 3) {
            if let before = Reuse.cold[args] {
                let new = Reuse.changed(before, s.items).filter { !Reuse.isVolatile($0) }
                Reuse.volatile.formUnion(new)
                if !new.isEmpty {
                    print("UI-REUSE: two new starts differ in " + new.joined(separator: ", "))
                    // Unknown so far: either a time or an id to add to isVolatile, or state that
                    // even a new start keeps. Either way someone has to look.
                    if Reuse.mode == "1" {
                        XCTFail("two new starts with the same arguments keep different \(new.joined(separator: ", "))", file: file, line: line)
                    }
                }
            }
            Reuse.cold[args] = s.items
        }
        return true
    }
}

extension XCUIApplication {
    func openSettingsRoot(showing target: XCUIElement? = nil) {
        let destination = target ?? staticTexts["knownCount"]
        buttons["settings"].firstMatch.tap(.shows(destination))
        XCTAssertTrue(destination.appears(within: uiWait))
    }

    func enterSettings(_ section: String) {
        let root = scrollViews["settingsPage-root"]
        let row = root.buttons["section-" + section].firstMatch
        let destination = scrollViews["settingsPage-" + section]
        shown(row).tap(Effect(what: "only the " + section + " settings page") {
            destination.exists && !root.exists
        })
        XCTAssertTrue(destination.appears(within: uiWait))
    }

    // Leaves only this way of answering on, on the page with the plates of «Как отвечать». The last one
    // on takes no tap, so the others go off after it.
    func chooseWay(_ name: String) {
        let way = buttons[name].firstMatch
        if !shown(way).isSelected { way.tap(.selected(way)) }
        for other in ["Кнопками", "Буквами на экране", "Змейкой из букв", "С клавиатуры"] where other != name {
            let plate = buttons[other].firstMatch
            if shown(plate).isSelected { plate.tap(.turned(plate)) }
        }
    }

    func chooseThemeTile(_ tile: XCUIElement) {
        guard !tile.isSelected else { return }
        let choose = buttons["chooseTheme"]
        shown(tile).tap(Effect(what: "theme ready to choose") { choose.isEnabled && choose.label.contains(tile.label) })
        XCTAssertFalse(tile.isSelected)
        shown(choose).tap(.selected(tile))
    }

    func backToSettings() {
        buttons["back"].firstMatch.tap(.shows(staticTexts["knownCount"]))
    }
}
