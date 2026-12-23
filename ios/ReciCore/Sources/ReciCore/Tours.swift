import Foundation

// The tours: on a real screen, dimmed, arrows to what can be tapped and floating tips that say
// what a tap does. The counterpart of data/Tours.kt and web/js/tours.js: the same
// assets/tours.json, the same ids, and tests/tours.json checks when a tour starts on all three.
//
// - The card tour comes once, as soon as the card is on screen with nothing else over it: right
//   after the languages are chosen, and on the first start of an update from a version without
//   it. The tour of an article comes the first time an article is on the card after that.
// - Each other screen with a tour (Что учим, a list of words, the favourites, the search, the
//   reference, an article of the reference, the forms of a noun, the settings) gets it the first
//   time the user opens the screen after the card tour. The tour of an article of the reference
//   waits for an article with a table wider than the screen.
// - Skipped or done, a tour is done; "Show the tours again" makes them all wait again.
// - The state stays on this device, not in the progress file. Without it no tour comes; the UI
//   tests of other things start without it.
//
// What is only on another platform is left out by `only` (the lock screen step of the settings
// on the web), and a tip may carry the text of this platform (`ios`, `iosReader`): a hold here
// offers «Скопировать» rather than a selection, and the lock screen card is widgets or wallpaper.
public enum Tours {
    public static let card = "card"
    public static let article = "article"
    public static let categories = "categories"
    public static let list = "list"
    public static let favourites = "favourites"
    public static let search = "search"
    public static let reference = "reference"
    public static let topic = "topic"
    public static let forms = "forms"
    public static let settings = "settings"

    // The tours of the screens other than the card, which come when the user opens the screen.
    public static let screens: Set<String> = [categories, list, favourites, search, reference, topic, forms, settings]

    // The targets the screens of the iPhone app mark (.tourAnchor); the tips of tours.json point
    // at them.
    public static let anchors: Set<String> = [
        "card.deck", "card.search", "card.reference", "card.settings", "card.star", "card.topic", "card.compare",
        "card.forms", "card.word", "card.flag", "card.know", "card.stage", "card.headword", "card.hide",
        "cats.levelCheck", "cats.levelList", "cats.section", "cats.marks", "cats.learn",
        "list.tick", "fav.star", "fav.learn",
        "search.dir", "search.types", "search.keys",
        "ref.tabs", "topic.table", "forms.case",
        "settings.help", "settings.activeSize", "settings.lock", "settings.accents", "settings.accentKey",
    ]

    // What a step or a tip may need: what the deck, the settings and the card of the tour have,
    // as on Android (Tours.NEEDS). The card: reference, topic, compare, forms, word, accents. The
    // settings: marks (the answer buttons), review (checks of learned words), sr (Serbian
    // learned), fullAccents, accentKey (a tap on the headword explains the marks), letters (the
    // search offers the letters a keyboard lacks), listDone (the tour of a list was seen). The
    // deck: phrases (its reference has them). The screen: listWord (a list with a word, not only articles), favs (a starred card), favWord (a
    // starred word). reader: VoiceOver runs.
    public static let needs: Set<String> = [
        "reference", "topic", "compare", "forms", "word", "marks", "review", "accents", "reader",
        "sr", "fullAccents", "accentKey", "letters", "listDone", "listWord", "favs", "favWord", "otherDeck",
        "phrases",
    ]

    public static let platform = "ios"

    // A tip of a step: the target it points at, its text with **bold** parts, the text a screen
    // reader gets instead, and what the deck, the settings or the card must have for it.
    // `covers`: tours that need not come any more once this tip was seen (the favourites tell of
    // the tick of the lists). `own`: the texts of a platform, by its name and its name + "Reader".
    public struct Tip: Equatable {
        public var anchor: String
        public var text: String
        public var reader: String?
        public var needs: [String] = []
        public var covers: [String] = []
        public var only: [String]?
        public var own: [String: String] = [:]
    }

    public struct Step: Equatable {
        public var id: String
        public var main: String?
        public var tips: [Tip]
        public var needs: [String] = []
        public var only: [String]?
    }

    public struct Tour: Equatable {
        public var id: String
        public var steps: [Step]
    }

    public struct Content: Equatable {
        public var demo: [String: String] = [:]
        public var tours: [Tour] = []
        public var skip = ""
        public init() {}

        public func tour(_ id: String) -> Tour? { tours.first { $0.id == id } }
    }

    private static func strings(_ o: Any?) -> [String] { (o as? [String]) ?? (o as? String).map { [$0] } ?? [] }

    public static func parse(_ data: Data) -> Content {
        var c = Content()
        guard let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return c }
        c.demo = o["demo"] as? [String: String] ?? [:]
        c.skip = o["skip"] as? String ?? ""
        c.tours = (o["tours"] as? [[String: Any]] ?? []).map { t in
            Tour(id: t["id"] as? String ?? "", steps: (t["steps"] as? [[String: Any]] ?? []).map { s in
                Step(id: s["id"] as? String ?? "", main: s["main"] as? String,
                     tips: (s["tips"] as? [[String: Any]] ?? []).map { p in
                         var own: [String: String] = [:]
                         for (k, v) in p where !["anchor", "text", "reader", "needs", "covers", "only"].contains(k) {
                             if let v = v as? String { own[k] = v }
                         }
                         return Tip(anchor: p["anchor"] as? String ?? "", text: p["text"] as? String ?? "", reader: p["reader"] as? String,
                                    needs: strings(p["needs"]), covers: strings(p["covers"]), only: p["only"] as? [String], own: own)
                     },
                     needs: strings(s["needs"]), only: s["only"] as? [String])
            })
        }
        return c
    }

    // Whether what `needs` asks for is here: "x" must be in `has`, "!x" must not.
    public static func meets(_ needs: [String], _ has: Set<String>) -> Bool {
        needs.allSatisfy { $0.hasPrefix("!") ? !has.contains(String($0.dropFirst())) : has.contains($0) }
    }

    // The steps of a tour here, each with the tips that apply and their texts of this platform; a
    // step left with neither tips nor text of its own is dropped.
    public static func steps(_ tour: Tour?, _ has: Set<String>, platform: String = platform) -> [Step] {
        guard let tour else { return [] }
        return tour.steps.filter { s in (s.only ?? [platform]).contains(platform) && meets(s.needs, has) }.map { s in
            var s = s
            s.tips = s.tips.filter { ($0.only ?? [platform]).contains(platform) && meets($0.needs, has) }.map { p in
                var p = p
                if let text = p.own[platform] {
                    p.text = text
                    p.reader = p.own[platform + "Reader"] ?? p.reader
                }
                return p
            }
            return s
        }.filter { !$0.tips.isEmpty || !($0.main ?? "").trimmingCharacters(in: .whitespaces).isEmpty }
    }

    // The tours done, skipped ones too.
    public struct State: Codable, Equatable {
        public var done: Set<String>
        public init(done: Set<String>) { self.done = done }

        public func json() -> Data {
            (try? JSONSerialization.data(withJSONObject: ["done": done.sorted()], options: [.sortedKeys])) ?? Data()
        }

        public static func from(_ data: Data?) -> State? {
            guard let data, let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
                  let done = o["done"] as? [String] else { return nil }
            return State(done: Set(done))
        }
    }

    // What is on screen when a tour may start. `choosing`: the choice of the languages, or the
    // cards of the pair chosen loading; `crash`, `news`: the report of a crash, the news of an
    // update; `onCard`: the card screen in front, not under another screen; `ready`: the cards
    // and the reference loaded; `article`: the card is an article; `shown`: the tours that have
    // steps with this deck and these settings.
    public struct Scene: Equatable {
        public var choosing = false
        public var crash = false
        public var news = false
        public var onCard = true
        public var ready = true
        public var article = false
        public var shown: Set<String> = [Tours.card, Tours.article]
        public init() {}
    }

    // The tour to start now, if any: never two things at once, and the card tour first.
    public static func due(_ s: State?, off: Bool, _ scene: Scene) -> String? {
        guard let s, !off else { return nil }
        if scene.choosing || scene.crash || scene.news || !scene.onCard || !scene.ready { return nil }
        if !s.done.contains(card) { return scene.shown.contains(card) ? card : nil }
        if scene.article && !s.done.contains(article) && scene.shown.contains(article) { return article }
        return nil
    }

    // The tour of a screen just opened, if it comes now: `own`, the user opened it in the app;
    // only after the card tour, and once.
    public static func opened(_ s: State?, off: Bool, _ id: String, own: Bool) -> String? {
        guard let s, !off, own, screens.contains(id) else { return nil }
        if !s.done.contains(card) || s.done.contains(id) { return nil }
        return id
    }

    // Whether the lock screen offer waits: the card tour has yet to come.
    public static func holdsOffer(_ s: State?, off: Bool) -> Bool { s != nil && !off && !s!.done.contains(card) }

    public static func finished(_ s: State?, _ id: String, also: Set<String> = []) -> State? {
        guard var s else { return nil }
        s.done.formUnion([id])
        s.done.formUnion(also)
        return s
    }

    // Settings → How to use → Show the tours again.
    public static func again() -> State { State(done: []) }

    // The word of an example the tip on taps points at: one that opens exactly one other card, so
    // that a tap on it does what the tip says; a longer one first, as a form of a word shows best
    // that any form leads to its card. The index of the example and the word, or nil.
    public static func wordToOpen(_ examples: [String], target: String, native: String, links: [String: [String]]) -> (Int, String)? {
        for (i, text) in examples.enumerated() {
            let words = Lemmas.pieces(text, own: true, target: target, native: native)
                .filter { $0.learned && !$0.head && links[Lemmas.lookupKey($0.text, target: target)]?.count == 1 }
                .map(\.text)
            if let w = words.first(where: { $0.utf16.count >= 4 }) ?? words.first { return (i, w) }
        }
        return nil
    }
}
