import Foundation
import XCTest
@testable import ReciCore

// A tour under way (TourRun.swift): the counterparts of the runtime tests of ToursTest.kt, and
// what the iPhone app works out for a tour before it draws it.
final class TourRunTests: XCTestCase {
    private func machine(_ done: Set<String>) -> Tours.Machine { Tours.Machine(state: Tours.State(done: done)) }

    // A screen the user opens starts its tour over that screen, at its depth in the stack.
    func testOpeningAScreenStartsItsTourOverIt() {
        var m = machine([Tours.card])
        m.open(Tours.search, depth: 1)
        XCTAssertEqual(m.running, Tours.Run(Tours.search, depth: 1))
        // Another screen opened meanwhile does not take its place.
        m.open(Tours.settings, depth: 2)
        XCTAssertEqual(m.running?.id, Tours.search)
        m.end()
        XCTAssertEqual(m.state?.done, [Tours.card, Tours.search])
        m.open(Tours.search, depth: 1)
        XCTAssertNil(m.running)
        m.open(nil, depth: 1)
        XCTAssertNil(m.running)
    }

    // No screen tour before the card tour, and none without a state: the UI tests of other
    // things start without one.
    func testNoScreenTourBeforeTheCardTourOrWithoutAState() {
        var m = machine([])
        m.open(Tours.search, depth: 1)
        XCTAssertNil(m.running)
        var none = Tours.Machine(state: nil)
        none.open(Tours.search, depth: 1)
        XCTAssertNil(none.running)
        // The help may still show a tour without a state; it is not saved as done.
        none.start(Tours.search, depth: 1)
        none.end()
        XCTAssertNil(none.state)
    }

    // An article of the reference starts its tour only once a wide table shows, on the article
    // the user opened.
    func testAnArticleWaitsForAWideTable() {
        var m = machine([Tours.card])
        m.open(Tours.topic, depth: 2)
        XCTAssertNil(m.running)
        XCTAssertEqual(m.armed, 2)
        m.wideTable()
        XCTAssertEqual(m.running, Tours.Run(Tours.topic, depth: 2))
        m.close()
        // Not done: the next article with a wide table brings it again, but not one left.
        m.open(Tours.topic, depth: 2)
        m.depthChanged(1)
        m.wideTable()
        XCTAssertNil(m.running)
        // Another article opened from it waits at its own depth.
        m.open(Tours.topic, depth: 2)
        m.depthChanged(3)
        m.open(Tours.topic, depth: 3)
        m.wideTable()
        XCTAssertEqual(m.running, Tours.Run(Tours.topic, depth: 3))
        // Nor a wide table after the tour was done.
        m = machine([Tours.card, Tours.topic])
        m.open(Tours.topic, depth: 2)
        m.wideTable()
        XCTAssertNil(m.running)
    }

    // A tour goes, not done, when its screen is no longer at the top.
    func testATourGoesWithItsScreen() {
        var m = machine([Tours.card])
        m.open(Tours.settings, depth: 1)
        m.depthChanged(1)
        XCTAssertNotNil(m.running)
        m.depthChanged(0)
        XCTAssertNil(m.running)
        XCTAssertEqual(m.state?.done, [Tours.card])
    }

    // A tip of the favourites covers the tour of a list: done or skipped, both are done.
    func testATipCoversAnotherTour() {
        var m = machine([Tours.card])
        m.open(Tours.favourites, depth: 2)
        m.cover([Tours.list])
        m.cover([Tours.list])
        XCTAssertEqual(m.running?.covers, [Tours.list])
        m.skip()
        XCTAssertEqual(m.state?.done, [Tours.card, Tours.favourites, Tours.list])
        XCTAssertEqual(m.running?.skipped, true)
        m.close()
        XCTAssertNil(m.running)
    }

    // The targets of the turns shown are kept with the run: the next step starts afresh, and the
    // last one ends the tour.
    func testTheTurnsOfAStepAndItsScreens() {
        var m = machine([Tours.card])
        m.open(Tours.categories, depth: 1)
        m.next(parts: 2, steps: 3)
        XCTAssertEqual(m.running, Tours.Run(Tours.categories, part: 1, depth: 1))
        m.next(parts: 2, steps: 3, more: true, shown: ["cats.levelCheck"])
        XCTAssertEqual(m.running, Tours.Run(Tours.categories, group: 1, depth: 1, seen: ["cats.levelCheck"]))
        m.next(parts: 1, steps: 3, more: false, shown: ["cats.levelList"])
        XCTAssertEqual(m.running, Tours.Run(Tours.categories, step: 1, depth: 1))
        m.next(parts: 1, steps: 3)
        m.next(parts: 1, steps: 3)
        XCTAssertNil(m.running)
        XCTAssertEqual(m.state?.done, [Tours.card, Tours.categories])
    }

    // A tour none of whose targets came goes, not done, and does not come again by itself in
    // this run of the app: the card tour, still due, would else close and start again at once,
    // forever. The help brings it, and so does "Show the tours again". A tour closed for another
    // reason comes again. ToursTest.kt has the same.
    func testATourThatFoundNoTargetDoesNotComeAgainByItself() {
        var m = machine([Tours.card])
        m.open(Tours.search, depth: 1)
        m.close()
        m.open(Tours.search, depth: 1)
        m.miss()
        XCTAssertNil(m.running)
        XCTAssertEqual(m.state?.done, [Tours.card])
        m.open(Tours.search, depth: 1)
        XCTAssertNil(m.running)
        m.start(Tours.search, depth: 1)
        XCTAssertEqual(m.running, Tours.Run(Tours.search, depth: 1))
        m.close()
        m.open(Tours.search, depth: 1)
        XCTAssertEqual(m.running, Tours.Run(Tours.search, depth: 1))
        m.close()
        m.start(Tours.card)
        m.miss()
        XCTAssertEqual(m.missed, [Tours.card])
        m.showAgain()
        XCTAssertEqual(m.missed, [])
    }

    // Show the tours again: every tour waits again, the screens' too.
    func testShowAgainMakesEveryTourWait() {
        var m = machine(Set([Tours.card, Tours.article]).union(Tours.screens))
        m.start(Tours.settings, depth: 1)
        m.showAgain()
        XCTAssertEqual(m.state?.done, [])
        XCTAssertNil(m.running)
        XCTAssertNil(m.armed)
    }

    func testWhatTheAppAndTheCardHave() {
        var s = Tours.Settings()
        s.reference = true
        s.marks = true
        s.accentKey = true
        XCTAssertEqual(Tours.has(s, card: nil), ["reference", "marks", "sr", "fullAccents", "accentKey"])
        var c = Tours.CardHas()
        c.examples = true
        c.accents = true
        c.forms = true
        XCTAssertEqual(Tours.has(s, card: c), ["reference", "marks", "sr", "fullAccents", "accentKey", "word", "forms", "accents"])
        // A deck that teaches the user's language: its words open cards there.
        s.otherDeck = true
        XCTAssertTrue(Tours.has(s, card: nil).contains("otherDeck"))
        s.otherDeck = false
        s.phrases = true
        XCTAssertTrue(Tours.has(s, card: nil).contains("phrases"))
        s.phrases = false
        // The key of the stress marks only with full accentuation, the key on, in Serbian.
        s.accentMode = 1
        XCTAssertFalse(Tours.has(s, card: c).contains("accents"))
        s.accentMode = 0
        s.target = "ru"
        XCTAssertFalse(Tours.has(s, card: c).contains("accents"))
        XCTAssertFalse(Tours.has(s, card: c).contains("sr"))
        s.reader = true
        s.letters = true
        s.listDone = true
        XCTAssertTrue(Tours.has(s, card: nil).isSuperset(of: ["reader", "letters", "listDone"]))
        for n in Tours.has(s, card: c) { XCTAssertTrue(Tours.needs.contains(n), n) }
    }

    func testWhatAListHas() {
        XCTAssertEqual(Tours.listHas("L1", articles: [false, true]), ["listWord"])
        XCTAssertEqual(Tours.listHas("X:note", articles: [true]), [])
        XCTAssertEqual(Tours.listHas("M:fav", articles: [true]), ["favs"])
        XCTAssertEqual(Tours.listHas("M:fav", articles: [true, false]), ["favs", "favWord", "listWord"])
        XCTAssertEqual(Tours.listHas("M:fav", articles: []), [])
    }

    func testTheTourOfEachScreen() {
        XCTAssertEqual(Tours.of(route: "categories"), Tours.categories)
        XCTAssertEqual(Tours.of(route: "list:L1"), Tours.list)
        XCTAssertEqual(Tours.of(route: "list:M:fav"), Tours.favourites)
        XCTAssertEqual(Tours.of(route: "search"), Tours.search)
        XCTAssertEqual(Tours.of(route: "grammar"), Tours.reference)
        XCTAssertEqual(Tours.of(route: "topic"), Tours.topic)
        XCTAssertEqual(Tours.of(route: "forms"), Tours.forms)
        XCTAssertEqual(Tours.of(route: "settings"), Tours.settings)
        for none in ["lockSetup", "detail", "help", "theme", "schools"] { XCTAssertNil(Tours.of(route: none), none) }
    }

    // The first target needs only a part in view; the ones after it must be whole, or they wait
    // for another turn. A target that never came is left out.
    func testWhichTargetsAreInView() {
        let whole = TourLayout.Box(0, 0, 100, 40)
        let seen: [String: Tours.Seen] = [
            "a": .init(whole: whole, shown: TourLayout.Box(0, 20, 100, 40)),
            "b": .init(whole: whole, shown: whole),
            "c": .init(whole: whole, shown: TourLayout.Box(0, 0, 100, 30)),
            "d": .init(whole: whole, shown: nil),
        ]
        let r = Tours.settle(["a", "b", "c", "d", "x"], seen)
        XCTAssertEqual(r.inView, ["a", "b"])
        XCTAssertEqual(r.gone, ["x"])
        // Not even the first in view: every target goes.
        let none = Tours.settle(["d", "x"], seen)
        XCTAssertEqual(none.inView, [])
        XCTAssertEqual(none.gone, ["d", "x"])
    }

    func testTheBoldPartsOfATip() {
        let parts = Tours.bold("**★** — в избранное. **Подержи** — весь список")
        XCTAssertEqual(parts.map(\.text), ["★", " — в избранное. ", "Подержи", " — весь список"])
        XCTAssertEqual(parts.map(\.bold), [true, false, true, false])
        XCTAssertEqual(Tours.bold("plain").map(\.bold), [false])
    }

    func testAWordIsNotBrokenButAfterItsHyphen() {
        XCTAssertEqual(Tours.unbreakable("Тап по **слову** — его\u{00A0}карточка"), ["Тап", "по", "**слову**", "—", "его\u{00A0}карточка"])
        XCTAssertEqual(Tours.unbreakable("e-pošta ru-sr"), ["e-", "pošta", "ru-", "sr"])
    }
}
