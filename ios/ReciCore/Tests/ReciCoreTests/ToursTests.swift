import Foundation
import XCTest
@testable import ReciCore

// When a tour starts, by the scenarios of tests/tours.json, which ToursTest.kt and
// web/tests/tours.test.mjs run too; what the iPhone app shows of assets/tours.json; the card the
// card tour is shown on in each deck.
final class ToursTests: XCTestCase {
    private static let fixture = Fixtures.json("tests/tours.json") as! [String: Any]
    private static let content = Tours.parse(try! Data(contentsOf: Fixtures.assets.appendingPathComponent("tours.json")))
    private static let ui = Fixtures.json("app/app/src/main/assets/ui.json") as! [String: Any]

    override class func setUp() {
        super.setUp()
        Fixtures.loadTables()
    }

    private func tour(_ id: String) -> Tours.Tour { Self.content.tour(id)! }

    private func scene(_ o: [String: Any]) -> Tours.Scene {
        var s = Tours.Scene()
        s.choosing = o["choosing"] as? Bool ?? false
        s.crash = o["crash"] as? Bool ?? false
        s.news = o["news"] as? Bool ?? false
        s.onCard = o["onCard"] as? Bool ?? true
        s.ready = o["ready"] as? Bool ?? true
        s.article = o["article"] as? Bool ?? false
        if let shown = o["shown"] as? [String] { s.shown = Set(shown) }
        return s
    }

    func testScenarios() {
        for sc in Self.fixture["scenarios"] as! [[String: Any]] {
            let name = sc["name"] as! String
            var s = (sc["state"] as? [String: Any]).map { Tours.State(done: Set($0["done"] as! [String])) }
            let off = sc["off"] as? Bool ?? false
            for (i, step) in (sc["steps"] as! [[String: Any]]).enumerated() {
                let at = "\(name), step \(i + 1)"
                if let what = step["do"] as? String {
                    switch what {
                    case "finish": s = Tours.finished(s, step["tour"] as! String, also: Set(step["also"] as? [String] ?? []))
                    case "again": s = Tours.again()
                    default: XCTFail("\(at): unknown step")
                    }
                } else if let id = step["open"] as? String {
                    XCTAssertEqual(Tours.opened(s, off: off, id, own: step["own"] as! Bool), step["expect"] as? String, at)
                } else {
                    XCTAssertEqual(Tours.due(s, off: off, scene(step["scene"] as! [String: Any])), step["expect"] as? String, at)
                    if let held = step["offerHeld"] as? Bool { XCTAssertEqual(Tours.holdsOffer(s, off: off), held, "\(at), offer") }
                }
            }
        }
    }

    func testTheStateComesBackAsSaved() {
        let s = Tours.State(done: ["card", "search"])
        XCTAssertEqual(Tours.State.from(s.json()), s)
        XCTAssertEqual(String(data: s.json(), encoding: .utf8), #"{"done":["card","search"]}"#)
        XCTAssertNil(Tours.State.from(Data("off".utf8)))
        XCTAssertNil(Tours.State.from(nil))
        XCTAssertEqual(Tours.finished(Tours.State(done: ["card"]), "favourites", also: ["list"])?.done, ["card", "favourites", "list"])
        XCTAssertNil(Tours.finished(nil, "card"))
    }

    func testANeedIsMetByWhatIsThereAndANegatedOneByWhatIsNot() {
        XCTAssertTrue(Tours.meets(["marks", "!review"], ["marks"]))
        XCTAssertFalse(Tours.meets(["marks", "!review"], ["marks", "review"]))
        XCTAssertFalse(Tours.meets(["marks"], []))
        XCTAssertTrue(Tours.meets([], []))
    }

    // Every tip the iPhone shows points at a target its screens mark and needs only what the app
    // tells; the card tour has a demo card for each deck; each step has one tip per target in any
    // settings.
    func testTheToursPointAtTargetsTheScreensMark() {
        let c = Self.content
        XCTAssertEqual(Set(c.demo.keys), Set(Decks.all.map(\.id)))
        XCTAssertEqual(Set(c.tours.map(\.id)), Tours.screens.union([Tours.card, Tours.article]))
        XCTAssertFalse(c.skip.isEmpty)
        for t in c.tours {
            for s in Tours.steps(t, Tours.needs) {
                for n in s.needs + s.tips.flatMap(\.needs) {
                    XCTAssertTrue(Tours.needs.contains(n.hasPrefix("!") ? String(n.dropFirst()) : n), "\(t.id).\(s.id): \(n)")
                }
                for p in s.tips {
                    XCTAssertTrue(Tours.anchors.contains(p.anchor), "\(t.id).\(s.id): \(p.anchor)")
                    for cover in p.covers { XCTAssertTrue(Tours.screens.contains(cover) && cover != t.id, "\(t.id).\(s.id): covers \(cover)") }
                }
            }
        }
        let needs = Array(Tours.needs)
        for mask in 0..<(1 << needs.count) where mask % 7 == 0 || mask == (1 << needs.count) - 1 {
            let has = Set(needs.enumerated().filter { mask & (1 << $0.offset) != 0 }.map(\.element))
            for t in c.tours {
                for s in Tours.steps(t, has) {
                    let anchors = s.tips.map(\.anchor)
                    XCTAssertEqual(Set(anchors).count, anchors.count, "\(t.id).\(s.id)")
                }
            }
        }
    }

    func testTheCardTourAlwaysHasItsFirstStep() {
        XCTAssertEqual(Tours.steps(tour(Tours.card), []).first?.id, "places")
        XCTAssertEqual(Tours.steps(tour(Tours.card), []).first?.tips.count, 4)
        XCTAssertEqual(Tours.steps(tour(Tours.card), Tours.needs).map(\.id), ["places", "icons", "text", "know", "accents"])
    }

    // «Проверим через три недели» only where learned words are checked at all.
    func testTheCheckOfALearnedWordIsToldOnlyWithChecks() {
        let know = { (has: Set<String>) in
            Tours.steps(self.tour(Tours.card), has).first { $0.id == "know" }!.tips.first { $0.anchor == "card.know" }!.text
        }
        XCTAssertTrue(know(["marks", "review"]).contains("проверим"))
        XCTAssertFalse(know(["marks"]).contains("провер"))
    }

    private func ids(_ id: String, _ has: Set<String>) -> [String] { Tours.steps(tour(id), has).map(\.id) }

    private func anchors(_ id: String, _ has: Set<String>) -> [[String]] { Tours.steps(tour(id), has).map { $0.tips.map(\.anchor) } }

    // The tours of the screens, in the order their steps come, as on Android.
    func testTheScreenToursHaveTheirSteps() {
        let all = Tours.needs.subtracting(["listDone"])
        XCTAssertEqual(anchors(Tours.categories, []), [["cats.levelCheck", "cats.levelList"], ["cats.section", "cats.marks"], ["cats.learn"]])
        XCTAssertEqual(anchors(Tours.list, ["listWord"]), [["list.tick"]])
        XCTAssertEqual(ids(Tours.list, all.subtracting(["listWord"])), [])
        XCTAssertEqual(anchors(Tours.favourites, all), [["fav.star", "list.tick"], ["fav.learn"]])
        XCTAssertEqual(anchors(Tours.favourites, all.union(["listDone"])), [["fav.star"], ["fav.learn"]])
        XCTAssertEqual(ids(Tours.favourites, all.subtracting(["favs"])), [])
        XCTAssertEqual(ids(Tours.search, all), ["dir", "types", "keys"])
        XCTAssertEqual(ids(Tours.search, all.subtracting(["letters"])), ["dir", "types"])
        XCTAssertEqual(anchors(Tours.reference, all), [["ref.tabs"]])
        // The phrases are named only where the deck has them.
        let tabs = { (has: Set<String>) in Tours.steps(self.tour(Tours.reference), has).flatMap { $0.tips.map(\.text) } }
        XCTAssertEqual(tabs(all).map { $0.contains("выражения") }, [true])
        XCTAssertEqual(tabs(all.subtracting(["phrases"])).map { $0.contains("выражения") }, [false])
        XCTAssertEqual(ids(Tours.reference, all.subtracting(["reference"])), [])
        XCTAssertEqual(anchors(Tours.topic, []), [["topic.table"]])
        XCTAssertEqual(anchors(Tours.forms, all), [["forms.case"]])
        XCTAssertEqual(anchors(Tours.forms, []), [["forms.case"]])
        XCTAssertEqual(ids(Tours.article, []), [])
        XCTAssertEqual(ids(Tours.article, ["marks"]), ["hide"])
    }

    // The iPhone has a lock screen card, of widgets or wallpaper: the settings tour keeps its step,
    // in words of this app; the web leaves the step out and Android speaks of its own card.
    func testTheSettingsTourOfTheIPhoneTellsOfItsLockScreen() {
        XCTAssertEqual(anchors(Tours.settings, ["sr", "accentKey"]), [["settings.help"], ["settings.activeSize"], ["settings.lock"], ["settings.accents"]])
        XCTAssertEqual(ids(Tours.settings, []), ["help", "active", "lock"])
        let lock = { (platform: String) in
            Tours.steps(self.tour(Tours.settings), [], platform: platform).first { $0.id == "lock" }?.tips.first?.text
        }
        XCTAssertEqual(lock("ios"), "Карточка на экране блокировки — виджеты и обои")
        XCTAssertEqual(lock("android"), "Карточка при каждом включении экрана — учишь между делом")
        XCTAssertNil(lock("web"))
        XCTAssertEqual(Tours.steps(tour(Tours.settings), ["sr", "fullAccents"]).last?.tips.map(\.anchor), ["settings.accentKey"])
    }

    // A hold on a text of the iPhone offers «Скопировать», it selects nothing; a screen reader finds
    // the cards of the words and the copy among the actions of the text.
    func testTheWordTipOfTheIPhoneSpeaksOfItsCopyMenu() {
        let tip = Tours.steps(tour(Tours.card), ["word"]).first { $0.id == "text" }!.tips.first { $0.anchor == "card.word" }!
        XCTAssertTrue(tip.text.contains("скопировать"))
        XCTAssertFalse(tip.text.contains("выдел"))
        XCTAssertFalse(tip.text.contains("Shift+F10"))
        XCTAssertTrue(tip.reader!.contains("«Скопировать»"))
        let android = Tours.steps(tour(Tours.card), ["word"], platform: "android").first { $0.id == "text" }!.tips.first!.text
        XCTAssertTrue(android.contains("выделится"))
    }

    // No text of the web reaches the iPhone: a hold here is a hold, not a right click.
    func testNoTipOfTheIPhoneNamesTheMouseOrTheKeyboard() {
        for t in Self.content.tours {
            for s in Tours.steps(t, Tours.needs) {
                for p in s.tips { XCTAssertFalse(p.text.contains("Shift+F10") || p.text.contains("Выдели"), "\(t.id).\(s.id) \(p.anchor)") }
            }
        }
    }

    // The texts the iPhone shows are in ui.json in every language of the interface.
    func testEveryTextOfTheToursOfTheIPhoneIsTranslated() {
        var texts = [Self.content.skip]
        for t in Self.content.tours {
            for has in [Tours.needs, Tours.needs.subtracting(["reader"]), Tours.needs.subtracting(["phrases"])] {
                for s in Tours.steps(t, has) {
                    if let m = s.main { texts.append(m) }
                    for p in s.tips {
                        texts.append(p.text)
                        if let r = p.reader { texts.append(r) }
                    }
                }
            }
        }
        texts += ["Пропустить", "Дальше", "Готово", "Понятно", "Тур по экрану", "Показать туры заново", "Показать на экране", "Шаг %d из %d"]
        for x in texts {
            for l in ["en", "sr"] { XCTAssertFalse(((Self.ui[x] as? [String: Any])?[l] as? String ?? "").isEmpty, "\(x) (\(l))") }
        }
    }

    func testTheWordATipPointsAtOpensExactlyOneOtherCardALongerOneFirst() {
        let links = Dictionary(uniqueKeysWithValues: [("пас", ["пас"]), ("кућа", ["кућа"]), ("град", ["град", "град2"])].map {
            (Lemmas.lookupKey($0.0, target: "sr"), $0.1)
        })
        XCTAssertTrue(Tours.wordToOpen(["Видим [кућу] и пас.", "Пас и кућа."], target: "sr", native: "ru", links: links)! == (0, "пас"))
        XCTAssertTrue(Tours.wordToOpen(["Град.", "Пас и кућа."], target: "sr", native: "ru", links: links)! == (1, "кућа"))
        XCTAssertNil(Tours.wordToOpen(["Град."], target: "sr", native: "ru", links: links))
    }

    // The card the card tour is shown on, in each deck, has what the tips of the tour speak of,
    // so that no tip of a step is left out on it.
    func testTheDemoCardOfEachDeckHasWhatTheTourSpeaksOf() throws {
        let forms = try Forms.Data.parse(Data(contentsOf: Fixtures.assets.appendingPathComponent("forms.json")))
        for d in Decks.all {
            let (words, topics) = DeckFiles.load(d, patch: nil) { file in
                file.isEmpty ? nil : try? Data(contentsOf: Fixtures.assets.appendingPathComponent(file))
            }
            let store = Fixtures.tempStore()
            store.switchDeck(d.id)
            let repo = Repo(store: store, words: words, topics: topics)
            repo.forms = d.target == "sr" ? forms : nil
            let w = try XCTUnwrap(Self.content.demo[d.id].flatMap(repo.word), "\(d.id): no demo card")
            XCTAssertFalse(w.isArticle, d.id)
            if words.contains(where: { $0.pos == "compare" }) { XCTAssertFalse(repo.comparesFor(w).isEmpty, "\(d.id): no comparison") }
            if repo.hasReference { XCTAssertTrue(repo.inlineLinkFor(w) != nil || !repo.linksFor(w).isEmpty, "\(d.id): no topic") }
            if d.target == "sr" { XCTAssertFalse(w.acc.isEmpty, "\(d.id): no stress marks") }
            let texts = w.examples.map(\.text)
            let asked = Set(texts.flatMap { t in
                Lemmas.pieces(t, own: true, target: d.target, native: d.native).filter { $0.learned && !$0.head }.map(\.text)
            })
            let links = Lemmas.resolve(Lemmas.prepare(words, target: d.target, data: repo.forms), asked, self: w.key)
            let word = try XCTUnwrap(Tours.wordToOpen(texts, target: d.target, native: d.native, links: links), "\(d.id): no word opens one other card")
            let keys = links[Lemmas.lookupKey(word.1, target: d.target)]!
            XCTAssertEqual(keys.count, 1, d.id)
            XCTAssertNotEqual(keys[0], w.key, d.id)
        }
    }
}
