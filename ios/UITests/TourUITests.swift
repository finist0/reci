import UIKit
import XCTest

// The tours over the real app: the card tour on its own card, every step with its targets, the
// tips clear of the rings, nothing changed by a tap on the dimmed screen, "Skip" with the tip on
// how to see the tours again, the tour of an article, of each screen, the offer of the lock
// screen after the card tour, and no tour for the other UI tests. The counterpart of
// TourUiTest.kt, TourScreensUiTest.kt and web/tests/ui/tour*.test.mjs.
//
// "-uitest-tours" lets the tours begin as on a new install; "-uitest-tours-done a,b" marks those
// tours done.

// All the tours of the app.
let allTours = ["card", "article", "categories", "list", "favourites", "search", "reference", "topic", "settings"]

// What a step of a tour shows: the rings at its targets, the tips at them, the main tip with its
// buttons, in the coordinates of the screen.
struct TourShown {
    var rings: [String: CGRect]
    var tips: [String: CGRect]
    var main: CGRect
}

extension XCUIApplication {
    func element(_ id: String) -> XCUIElement { descendants(matching: .any)[id].firstMatch }

    var tour: XCUIElement { element("tour") }
    var tourMain: XCUIElement { element("tour.main") }

    // The app with the tours: done ones as asked.
    func launchTours(done: [String] = [], _ more: [String] = []) {
        launchArguments = fresh + ["-uitest-tours"] + (done.isEmpty ? [] : ["-uitest-tours-done", done.joined(separator: ",")]) + more
        launch()
    }

    // A step laid out: its main tip comes once its targets are in place.
    func awaitTourStep(_ what: String, timeout: TimeInterval = uiWait) {
        XCTAssertTrue(tourMain.waitForExistence(timeout: timeout),
                      "no step of the tour \(what): \(tour.exists ? "\(tour.value ?? "")" : "no overlay: \(element("tour.trace").value ?? "")") || now: \(element("tour.live").value ?? "")")
    }

    // Read from one snapshot of the app: a query for each ring and tip costs about a second on
    // a simulator of the CI. Without a snapshot or a main tip, the queries one by one, as before.
    func tourShown() -> TourShown {
        var rings: [String: CGRect] = [:], tips: [String: CGRect] = [:], main: CGRect?, buttons: [CGRect] = []
        func walk(_ s: XCUIElementSnapshot) {
            let id = s.identifier
            if id.hasPrefix("tour.frame:") { rings[String(id.dropFirst("tour.frame:".count))] = s.frame }
            if id.hasPrefix("tour.tip:") { tips[String(id.dropFirst("tour.tip:".count))] = s.frame }
            if id == "tour.main" && main == nil { main = s.frame }
            if (id == "tour.next" || id == "tour.skip") && s.elementType == .button { buttons.append(s.frame) }
            s.children.forEach(walk)
        }
        guard let tree = try? snapshot() else { return tourShownByQueries() }
        walk(tree)
        guard let main else { return tourShownByQueries() }
        return TourShown(rings: rings, tips: tips, main: buttons.reduce(main) { $0.union($1) })
    }

    private func tourShownByQueries() -> TourShown {
        func byPrefix(_ prefix: String) -> [String: CGRect] {
            var out: [String: CGRect] = [:]
            let all = descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH %@", prefix))
            for e in all.allElementsBoundByIndex where e.exists { out[String(e.identifier.dropFirst(prefix.count))] = e.frame }
            return out
        }
        var main = tourMain.frame
        for id in ["tour.next", "tour.skip"] where buttons[id].exists { main = main.union(buttons[id].frame) }
        return TourShown(rings: byPrefix("tour.frame:"), tips: byPrefix("tour.tip:"), main: main)
    }

    // What is wrong with a step on screen: a tip or the main tip off the screen, over a ring or
    // over another tip, a ring out of view.
    func tourProblems(_ s: TourShown) -> [String] {
        let window = windows.firstMatch.frame.insetBy(dx: -1, dy: -1)
        let over = { (a: CGRect, b: CGRect) in a.insetBy(dx: 1, dy: 1).intersects(b.insetBy(dx: 1, dy: 1)) }
        var out: [String] = []
        if !window.contains(s.main) { out.append("the main tip \(s.main) is off the screen") }
        for (r, ring) in s.rings {
            if !window.intersects(ring) { out.append("the ring of \(r) is off the screen") }
            if over(s.main, ring) { out.append("the main tip is over the ring of \(r)") }
        }
        for (id, tip) in s.tips {
            if !window.contains(tip) { out.append("the tip of \(id) is off the screen") }
            if over(tip, s.main) { out.append("the tip of \(id) is under the main tip") }
            for (r, ring) in s.rings where over(tip, ring) { out.append("the tip of \(id) is over the ring of \(r)") }
            for (o, other) in s.tips where o < id && over(tip, other) { out.append("the tips of \(id) and \(o) overlap") }
        }
        return out.sorted()
    }

    // «Дальше», and the next screen of the tour laid out, or the tour gone.
    func tourNext() {
        let main = tourMain, count = element("tour.count")
        let before = (main.label, count.exists ? count.label : "")
        buttons["tour.next"].tap(Effect(what: "the next screen of the tour") {
            !main.exists || main.label != before.0 || (count.exists ? count.label : "") != before.1
        })
    }

    // Through the tour with «Дальше» to its end: the targets of each screen of it, each screen
    // checked. `each`: what to do on each screen before going on. The walk stops once the tour
    // is gone: a `where` on the loop only skipped the rest of the 30 rounds, each still asking
    // for the tour with a query of the whole tree, up to 18 s each on a slow CI simulator.
    @discardableResult
    func walkTour(_ what: String, each: () -> Void = {}) -> [Set<String>] {
        var screens: [Set<String>] = []
        for _ in 0..<30 {
            guard tour.exists else { break }
            awaitTourStep(what)
            let s = tourShown()
            XCTAssertEqual(tourProblems(s), [], "\(what), screen \(screens.count + 1)")
            screens.append(Set(s.rings.keys))
            each()
            tourNext()
        }
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: tour)
        XCTAssertEqual(XCTWaiter().wait(for: [gone], timeout: uiWait), .completed, "the tour \(what) did not end")
        return screens
    }

    // A tap at the middle of a target, on the dimmed screen over it. The tour stays; what the
    // tap must not change is checked by the test once the taps of a screen are done. The tour
    // is there before the tap as well: the effect is asked only after it.
    func tapOverTarget(_ id: String) {
        guard let r = tourShown().rings[id] else { return }
        let main = tourMain
        tap(atPoint: CGPoint(x: r.midX, y: r.midY), Effect(what: "the tour to stay", holds: { main.exists }, new: false))
    }

    // A tap at a point of the screen.
    private func tap(atPoint p: CGPoint, _ effect: Effect, file: StaticString = #filePath, line: UInt = #line) {
        let w = frame
        tap(at: CGVector(dx: (p.x - w.minX) / w.width, dy: (p.y - w.minY) / w.height), effect, file: file, line: line)
    }

    // A tap on the dimmed screen clear of the tips and the rings.
    func tapAwayFromTheTips(_ effect: Effect) {
        let s = tourShown()
        let w = windows.firstMatch.frame
        let taken = [s.main] + Array(s.tips.values) + Array(s.rings.values)
        for y in stride(from: 0.2, through: 0.9, by: 0.05) {
            for x in [0.5, 0.25, 0.75] {
                let p = CGPoint(x: w.minX + w.width * x, y: w.minY + w.height * y)
                if !taken.contains(where: { $0.insetBy(dx: -10, dy: -10).contains(p) }) {
                    tap(atPoint: p, effect)
                    return
                }
            }
        }
        XCTFail("no free place on the screen")
    }

    // "Skip", then the tip on how to see the tours again closed.
    func skipTour() {
        let next = buttons["tour.next"]
        buttons["tour.skip"].tap(Effect(what: "the tip after a skip") { next.label == "Понятно" })
        let skipped = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == 'Понятно'"), object: next)
        XCTAssertEqual(XCTWaiter().wait(for: [skipped], timeout: uiWait), .completed, "no tip after a skip")
        next.tap(.hides(tour))
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: tour)
        XCTAssertEqual(XCTWaiter().wait(for: [gone], timeout: uiWait), .completed, "the tip after a skip stayed")
    }

    // The number of steps of the tour on screen, by its count «1 / N».
    var tourSteps: Int? {
        let count = element("tour.count")
        guard count.exists else { return nil }
        return Int(count.label.components(separatedBy: " / ").last ?? "")
    }
}

final class TourUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    private func onCard() {
        XCTAssertTrue(app.firstScreen())
    }

    private func gone(_ el: XCUIElement, _ message: String, timeout: TimeInterval = uiWait) {
        let e = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: el)
        XCTAssertEqual(XCTWaiter().wait(for: [e], timeout: timeout), .completed, message)
    }

    private func union(_ screens: [Set<String>]) -> Set<String> { screens.reduce(Set<String>()) { $0.union($1) } }

    // MARK: The card tour

    func testTheCardTourShowsEveryStepWithItsTargetsOnItsOwnCard() {
        app.launchTours()
        app.awaitTourStep("of the card")
        let steps = app.tourSteps ?? 0
        XCTAssertGreaterThanOrEqual(steps, 4)
        XCTAssertTrue(app.element("tour.count").label.hasPrefix("1 / "))
        // The card of the tour, a new word, not the user's card.
        XCTAssertEqual(app.staticTexts["stage"].label, "Новое слово")
        let demo = app.staticTexts.matching(identifier: "headword").matching(NSPredicate(format: "label ==[cd] %@", "узети")).firstMatch
        XCTAssertTrue(demo.exists, "not the card of the tour: «\(app.staticTexts["headword"].label)»")
        // The rings are at their targets.
        let first = app.tourShown()
        for (ring, target) in [("card.search", app.buttons["Поиск"]), ("card.settings", app.buttons["Настройки"])] where first.rings[ring] != nil {
            let t = target.frame
            XCTAssertTrue(first.rings[ring]!.insetBy(dx: -2, dy: -2).contains(CGPoint(x: t.midX, y: t.midY)), "\(ring) is not at its target")
        }
        let seen = union(app.walkTour("of the card"))
        for id in ["card.deck", "card.search", "card.reference", "card.settings", "card.star", "card.word", "card.flag", "card.know", "card.stage"] {
            XCTAssertTrue(seen.contains(id), "\(id) was never shown: \(seen.sorted())")
        }
        // Done: it does not come again.
        app.terminate()
        app.launchArguments = ["-uitest", "-uitest-tours", "-AppleLanguages", "(ru)"]
        app.launch()
        onCard()
        XCTAssertFalse(app.tour.waitForExistence(timeout: uiQuiet), "the card tour came twice")
    }

    // The tip on taps points at a word of an example of the card that opens a card.
    func testTheCardTourRingsAWordOfAnExample() {
        app.launchTours()
        app.awaitTourStep("of the card")
        var word: String?
        app.walkTour("of the card") {
            if word == nil, self.app.tourShown().rings["card.word"] != nil {
                let w = self.app.descendants(matching: .any).matching(identifier: "word").allElementsBoundByIndex.first { e in
                    e.exists && self.app.tourShown().rings["card.word"]!.insetBy(dx: -2, dy: -2).contains(CGPoint(x: e.frame.midX, y: e.frame.midY))
                }
                word = w?.label
            }
        }
        XCTAssertNotNil(word, "no word of an example was ringed")
    }

    // Taps on the dimmed targets go nowhere and change nothing.
    func testTheCardTourChangesNothing() {
        app.launchTours()
        app.awaitTourStep("of the card")
        app.walkTour("of the card") {
            for a in ["card.star", "card.know", "card.deck", "card.settings", "card.search", "card.flag", "card.word"] { self.app.tapOverTarget(a) }
            XCTAssertFalse(self.app.buttons["back"].exists, "a tap went through the tour")
            XCTAssertTrue(self.app.tourMain.exists, "a tap ended the tour")
        }
        onCard()
        XCTAssertFalse(app.descendants(matching: .any)["markKnow"].firstMatch.isSelected, "the tour answered the card")
        app.descendants(matching: .any)["favStar"].press(forDuration: 1.0, .shows(app.staticTexts["Избранное · 0"]))
        XCTAssertTrue(app.staticTexts["Избранное · 0"].waitForExistence(timeout: uiWait), "the tour starred a card")
    }

    func testSkipPointsAtTheSettingsAndTheHelpBringsTheToursBack() {
        app.launchTours(done: ["settings"])
        app.awaitTourStep("of the card")
        let next = app.buttons["tour.next"]
        app.buttons["tour.skip"].tap(Effect(what: "the tip after a skip") { next.label == "Понятно" })
        let skipped = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == 'Понятно'"), object: next)
        XCTAssertEqual(XCTWaiter().wait(for: [skipped], timeout: uiWait), .completed)
        app.awaitTourStep("after a skip")
        XCTAssertFalse(app.buttons["tour.skip"].exists)
        XCTAssertTrue(app.tourMain.label.contains("Показать туры заново"), app.tourMain.label)
        let s = app.tourShown()
        XCTAssertEqual(Set(s.rings.keys), ["card.settings"])
        XCTAssertEqual(app.tourProblems(s), [])
        // One tap anywhere closes it.
        app.tapAwayFromTheTips(.hides(app.tour))
        gone(app.tour, "a tap did not close the tip")
        // Done: the card again, then the help, which brings it back.
        app.buttons["Настройки"].tap(.shows(app.buttons["help"]))
        XCTAssertTrue(app.buttons["help"].waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.tour.waitForExistence(timeout: uiQuiet), "the settings tour was done")
        app.buttons["help"].tap(.shows(app.buttons["help:tours"]))
        XCTAssertTrue(app.buttons["help:tours"].waitForExistence(timeout: uiWait))
        app.buttons["help:tours"].tap(.shows(app.tourMain))
        app.awaitTourStep("of the card again")
        XCTAssertTrue(app.element("tour.count").label.hasPrefix("1 / "))
        XCTAssertFalse(app.buttons["back"].exists, "not on the card")
    }

    // The settings bring the tours back too, the screens' tours with them.
    func testShowTheToursAgainInTheSettingsBringsEveryTourBack() {
        app.launchTours(done: allTours)
        onCard()
        let again = app.buttons["settings:tours"]
        app.buttons["Настройки"].tap(.shows(again))
        XCTAssertTrue(again.waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.tour.exists)
        again.tap(.shows(app.tourMain))
        app.awaitTourStep("of the card after «Показать туры заново»")
        XCTAssertTrue(app.element("tour.count").label.hasPrefix("1 / "))
        app.skipTour()
        app.buttons["Поиск"].tap(.shows(app.textFields["searchField"]))
        app.awaitTourStep("of the search after «Показать туры заново»")
        XCTAssertTrue(app.textFields["searchField"].exists)
    }

    func testOtherUITestsSeeNoTour() {
        app.launchArguments = fresh
        app.launch()
        onCard()
        XCTAssertFalse(app.tour.waitForExistence(timeout: uiQuiet))
        app.buttons["Поиск"].tap(.shows(app.textFields["searchField"]))
        XCTAssertTrue(app.textFields["searchField"].waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.tour.waitForExistence(timeout: uiQuiet))
    }

    // An article on the card after the card tour gets its own: one step, the button that hides it.
    func testAnArticleGetsItsOwnTourAfterTheCardTour() {
        app.launchTours(done: ["card"])
        onCard()
        for _ in 0..<15 where !app.staticTexts["articleTitle"].exists {
            XCTAssertFalse(app.tour.exists, "a tour on a word card")
            app.buttons["next"].tap(.nextCard(app))
        }
        XCTAssertTrue(app.staticTexts["articleTitle"].exists, "no article in the first cards")
        app.awaitTourStep("of an article")
        let s = app.tourShown()
        XCTAssertEqual(Set(s.rings.keys), ["card.hide"])
        XCTAssertEqual(app.tourProblems(s), [])
        XCTAssertTrue(app.buttons["tour.skip"].exists)
        XCTAssertFalse(app.element("tour.count").exists)
        // The label of the button is named.
        XCTAssertTrue(app.tourMain.label.contains("«Не показывать»") || app.tourMain.label.contains("«Скрыть»"), app.tourMain.label)
        XCTAssertEqual(app.buttons["tour.next"].label, "Готово")
        app.buttons["tour.next"].tap(.hides(app.tour))
        gone(app.tour, "the tour of an article did not end")
        XCTAssertTrue(app.staticTexts["articleTitle"].exists)
    }

    // With the tours, the languages chosen bring the card tour; the lock screen offer comes on the
    // next start.
    func testTheOfferOfTheLockScreenComesAfterTheCardTour() {
        app.launchArguments = fresh + ["-uitest-intro", "-uitest-tours"]
        app.launch()
        XCTAssertTrue(app.buttons["pairStart"].waitForExistence(timeout: uiWait))
        app.buttons["pairStart"].tap(.hides(app.buttons["pairStart"]))
        app.awaitTourStep("of the card after the languages")
        XCTAssertFalse(app.buttons["lockLater"].exists, "the offer over the tour")
        app.skipTour()
        XCTAssertFalse(app.buttons["lockLater"].waitForExistence(timeout: uiQuiet), "the offer on the start of the tour")
        app.comeBack()
        XCTAssertTrue(app.buttons["lockLater"].waitForExistence(timeout: uiWait), "no offer on the next start")
        XCTAssertFalse(app.tour.exists)
    }

    // MARK: The tours of the screens

    func testWhatToLearnTellsTheChoiceAndChangesNothing() {
        app.launchTours(done: ["card"])
        onCard()
        app.buttons["deckChip"].tap(.shows(app.buttons["learn"]))
        app.awaitTourStep("of what to learn")
        let learn = app.buttons["learn"].label
        let seen = app.walkTour("of what to learn") {
            for a in ["cats.levelCheck", "cats.levelList", "cats.section", "cats.marks", "cats.learn"] { self.app.tapOverTarget(a) }
        }
        XCTAssertEqual(union(seen), ["cats.levelCheck", "cats.levelList", "cats.section", "cats.marks", "cats.learn"])
        // Still here, with the same choice.
        XCTAssertTrue(app.buttons["learn"].exists, "a tap went through the tour")
        XCTAssertEqual(app.buttons["learn"].label, learn)
        // Once.
        app.buttons["back"].tap(.shows(app.buttons["deckChip"]))
        app.buttons["deckChip"].tap(.shows(app.buttons["learn"]))
        XCTAssertTrue(app.buttons["learn"].waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.tour.waitForExistence(timeout: uiQuiet), "the tour came twice")
    }

    // A back swipe under a tour does not leave the screen.
    func testASwipeBackDoesNotLeaveTheScreenOfATour() {
        app.launchTours(done: ["card"])
        onCard()
        app.buttons["deckChip"].tap(.shows(app.buttons["learn"]))
        app.awaitTourStep("of what to learn")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5))
            .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)))
        XCTAssertTrue(app.tourMain.waitForExistence(timeout: uiWait))
        XCTAssertTrue(app.buttons["learn"].exists, "the swipe left the screen")
    }

    func testAListTellsItsTickAndTheTickIsLeftAlone() {
        app.launchTours(done: ["card", "categories"])
        onCard()
        let list = app.buttons["Список слов"].firstMatch
        app.buttons["deckChip"].tap(.shows(list))
        XCTAssertTrue(list.waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.tour.exists)
        list.tap(.shows(app.buttons.matching(identifier: "rowTick").firstMatch))
        app.awaitTourStep("of a list")
        let tick = app.buttons.matching(identifier: "rowTick").firstMatch
        XCTAssertFalse(tick.isSelected)
        let seen = app.walkTour("of a list") { self.app.tapOverTarget("list.tick") }
        XCTAssertEqual(seen, [["list.tick"]])
        XCTAssertFalse(tick.isSelected, "the tick under the tour learned the word")
    }

    func testTheFavouritesTellTheStarTheTickAndTheButton() {
        app.launchTours(done: ["card"], ["-uitest-favs", "3"])
        onCard()
        app.descendants(matching: .any)["favStar"].press(forDuration: 1.0, .shows(app.staticTexts["Избранное · 3"]))
        XCTAssertTrue(app.staticTexts["Избранное · 3"].waitForExistence(timeout: uiWait))
        app.awaitTourStep("of the favourites")
        let seen = app.walkTour("of the favourites") { for a in ["fav.star", "list.tick", "fav.learn"] { self.app.tapOverTarget(a) } }
        XCTAssertEqual(union(seen), ["fav.star", "list.tick", "fav.learn"])
        // Still starred, not learned, still here.
        XCTAssertTrue(app.staticTexts["Избранное · 3"].exists)
        let stars = app.buttons.matching(identifier: "rowStar")
        XCTAssertEqual(stars.count, 3)
        for i in 0..<3 { XCTAssertTrue(stars.element(boundBy: i).isSelected) }
        XCTAssertFalse(app.buttons.matching(identifier: "rowTick").firstMatch.isSelected)
        // The tick told here covers the tour of a list.
        app.buttons["back"].tap(.shows(app.buttons["deckChip"]))
        app.buttons["deckChip"].tap(.shows(app.buttons["learn"]))
        app.awaitTourStep("of what to learn")
        app.skipTour()
        app.buttons["Список слов"].firstMatch.tap(.shows(app.buttons.matching(identifier: "rowTick").firstMatch))
        XCTAssertTrue(app.buttons.matching(identifier: "rowTick").firstMatch.waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.tour.waitForExistence(timeout: uiQuiet), "the tour of a list came after the favourites told the tick")
    }

    // With nothing starred the favourites have nothing to show: no tour, and it waits for a star.
    func testEmptyFavouritesWaitForAStar() {
        app.launchTours(done: ["card"])
        onCard()
        let star = app.descendants(matching: .any)["favStar"]
        star.press(forDuration: 1.0, .shows(app.staticTexts["Избранное · 0"]))
        XCTAssertTrue(app.staticTexts["Избранное · 0"].waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.tour.waitForExistence(timeout: uiQuiet))
        app.buttons["back"].tap(.shows(star))
        XCTAssertTrue(star.waitForExistence(timeout: uiWait))
        star.tap(.selected(star))
        star.press(forDuration: 1.0, .shows(app.staticTexts["Избранное · 1"]))
        XCTAssertTrue(app.staticTexts["Избранное · 1"].waitForExistence(timeout: uiWait))
        app.awaitTourStep("of the favourites after a star")
    }

    func testTheSearchTellsItsChoicesWithoutTheKeyboard() {
        app.launchTours(done: ["card"])
        onCard()
        app.buttons["Поиск"].tap(.shows(app.textFields["searchField"]))
        app.awaitTourStep("of the search")
        let field = app.textFields["searchField"]
        XCTAssertNotEqual(field.value(forKey: "hasKeyboardFocus") as? Bool, true, "the keyboard under the tour")
        let seen = app.walkTour("of the search")
        XCTAssertEqual(union(seen), ["search.dir", "search.types", "search.keys"])
        let focused = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in field.value(forKey: "hasKeyboardFocus") as? Bool == true }, object: nil)
        XCTAssertEqual(XCTWaiter().wait(for: [focused], timeout: uiWait), .completed, "the field takes no focus after the tour")
    }

    func testTheReferenceTellsItsTabsInOneStep() {
        app.launchTours(done: ["card"])
        onCard()
        app.buttons["Грамматика"].tap(.shows(app.buttons["tab:1"]))
        app.awaitTourStep("of the reference")
        // One step: "Skip" as on every tour, no count.
        XCTAssertTrue(app.buttons["tour.skip"].exists)
        XCTAssertFalse(app.element("tour.count").exists)
        XCTAssertEqual(app.buttons["tour.next"].label, "Готово")
        XCTAssertEqual(app.walkTour("of the reference"), [["ref.tabs"]])
    }

    // The table of forms tells a tap on a case, on the first one, and opens no popup itself; it
    // comes once.
    func testTheFormsTellATapOnACase() {
        app.launchTours(done: ["card"], ["-uitest-open", "forms:кућа"])
        app.awaitTourStep("of the forms")
        XCTAssertEqual(app.buttons["tour.next"].label, "Готово")
        XCTAssertEqual(app.walkTour("of the forms"), [["forms.case"]])
        XCTAssertFalse(app.element("forms-popup").exists, "the tour opens no popup")
        XCTAssertTrue(app.buttons["forms-case-nom"].exists)
        // Started again with what the tour stored, not with the tour marked done here.
        app.terminate()
        app.launchArguments = ["-uitest", "-uitest-tours", "-AppleLanguages", "(ru)", "-uitest-open", "forms:кућа"]
        app.launch()
        XCTAssertTrue(app.buttons["forms-case-nom"].waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.tourMain.waitForExistence(timeout: uiQuiet), "the tour of the forms comes once")
    }

    // An adjective or a verb has no case to tap: its table starts no tour, which would wait for a
    // target in vain and end as missed, and the tour comes on the first table of a noun after it.
    func testTheTableOfAnAdjectiveOrAVerbLeavesTheFormsTourToTheFirstNoun() {
        app.launchTours(done: ["card", "search"], ["-uitest-open", "forms:нов"])
        let adj = app.element("forms-short")
        XCTAssertTrue(adj.waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.tourMain.waitForExistence(timeout: uiQuiet), "no tour on the table of an adjective")
        XCTAssertFalse(app.tour.exists, "no layer of a tour on the table of an adjective")
        app.buttons["back"].firstMatch.tap(.hides(adj))
        openCard("радити")
        let verb = app.element("forms-present-0")
        app.shown(app.buttons["forms-link"]).tap(.shows(verb))
        XCTAssertFalse(app.tourMain.waitForExistence(timeout: uiQuiet), "no tour on the table of a verb")
        XCTAssertFalse(app.tour.exists, "no layer of a tour on the table of a verb")
        let field = app.textFields["searchField"]
        app.buttons["back"].firstMatch.tap(.hides(verb))
        app.buttons["back"].firstMatch.tap(.shows(field))
        app.buttons["back"].firstMatch.tap(.hides(field))
        openCard("кућа")
        app.shown(app.buttons["forms-link"]).tap(.shows(app.tour))
        app.awaitTourStep("of the forms")
        XCTAssertEqual(app.walkTour("of the forms"), [["forms.case"]])
    }

    // The card of a word, found by the search.
    private func openCard(_ word: String) {
        let field = app.textFields["searchField"]
        app.buttons["Поиск"].tap(.shows(field))
        field.takeFocus()
        field.typeText(word)
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", word)).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: uiWait))
        row.tap(.shows(app.staticTexts["headword"]))
    }

    // An article of the reference brings its tour only with a table wider than the screen.
    func testAnArticleOfTheReferenceTellsItsWideTable() throws {
        // Narrow tables only, three short columns that fit the narrowest phone: no tour.
        app.launchTours(done: ["card", "reference"], ["-uitest-open", "noun-n"])
        XCTAssertTrue(app.buttons["back"].waitForExistence(timeout: uiWait))
        XCTAssertFalse(app.tour.waitForExistence(timeout: uiQuiet), "a tour without a wide table")
        // The widest tables first, until one is wider than this screen.
        var wide: String?
        for id in ["noun-m", "comparison", "numbers", "cases", "prepositions", "future"] {
            app.terminate()
            app.launchTours(done: ["card", "reference"], ["-uitest-open", id])
            XCTAssertTrue(app.buttons["back"].waitForExistence(timeout: uiWait))
            if app.tourMain.waitForExistence(timeout: uiWait) {
                wide = id
                break
            }
        }
        // The column of an iPad fits every table: nothing to show there.
        if wide == nil && UIDevice.current.userInterfaceIdiom == .pad { throw XCTSkip("no table wider than an iPad") }
        XCTAssertNotNil(wide, "no article with a table wider than the screen")
        XCTAssertEqual(app.walkTour("of the article \(wide ?? "")"), [["topic.table"]])
    }

    func testTheSettingsScrollToEachTargetAndChangeNothing() {
        app.launchTours(done: ["card"])
        onCard()
        app.buttons["Настройки"].tap(.shows(app.buttons["help"]))
        app.awaitTourStep("of the settings")
        let seen = app.walkTour("of the settings") {
            for a in ["settings.help", "settings.activeSize", "settings.lock", "settings.accents", "settings.accentKey"] { self.app.tapOverTarget(a) }
            XCTAssertFalse(self.app.buttons["help:tours"].exists, "a tap opened the help")
        }
        let all = union(seen)
        for id in ["settings.help", "settings.activeSize", "settings.lock"] { XCTAssertTrue(all.contains(id), "\(id) was never shown: \(seen)") }
        XCTAssertTrue(all.contains("settings.accents") || all.contains("settings.accentKey"), "no stress marks: \(seen)")
        XCTAssertGreaterThanOrEqual(seen.count, 4)
        XCTAssertTrue(app.buttons["settings:tours"].exists || app.buttons["help"].exists, "not on the settings")
    }

    // "Skip" on a screen other than the card tells the way back in words, with no ring.
    func testSkipOnAScreenTellsTheWayBackInWords() {
        app.launchTours(done: ["card"])
        onCard()
        app.buttons["Поиск"].tap(.shows(app.textFields["searchField"]))
        app.awaitTourStep("of the search")
        let next = app.buttons["tour.next"]
        app.buttons["tour.skip"].tap(Effect(what: "the tip after a skip") { next.label == "Понятно" })
        let skipped = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == 'Понятно'"), object: next)
        XCTAssertEqual(XCTWaiter().wait(for: [skipped], timeout: uiWait), .completed)
        app.awaitTourStep("after a skip")
        XCTAssertEqual(app.tourShown().rings, [:])
        XCTAssertTrue(app.tourMain.label.contains("Настройки → Как пользоваться → Показать туры заново"), app.tourMain.label)
        next.tap(.hides(app.tour))
        gone(app.tour, "the tip after a skip stayed", timeout: uiWait)
        XCTAssertTrue(app.textFields["searchField"].exists)
    }
}
