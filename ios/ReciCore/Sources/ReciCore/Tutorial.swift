import Foundation

// The help, Settings → How to use: questions on cards in sections, each with the lines of its
// answer, from tutorial.json, shared with Android and the web; tests/tutorial.json checks all
// three. A line, a card or a section applies on some platforms, to a language learned, or where
// the deck or the settings have something; with VoiceOver a line about a hold names the action
// instead. A section may link to the tour of its screen («Показать на экране ›», Tours). The
// counterpart of data/Tutorial.kt and web/js/tutorial.js.
public enum Tutorial {
    // A line of the help; see visible().
    public struct Item: Equatable {
        public var text: String
        public var reader: String?
        public var only: [String]?
        public var target: String?
        public var needs: [String] = []

        public init(text: String) { self.text = text }

        init(_ o: [String: Any], text: String? = nil) {
            self.text = text ?? o["text"] as? String ?? ""
            reader = o["reader"] as? String
            only = o["only"] as? [String]
            target = o["target"] as? String
            needs = (o["needs"] as? [String]) ?? (o["needs"] as? String).map { [$0] } ?? []
        }
    }

    // A question of the help and the lines of its answer. `filter`: where the question applies.
    public struct Card: Equatable {
        public var title: String
        public var filter: Item
        public var lines: [Item]
    }

    // `show`: the tour the link «Показать на экране ›» of the section starts, as an item whose
    // text is the id of the tour, so that its platforms and needs filter it as a line.
    public struct Section: Equatable {
        public var title: String
        public var cards: [Card]
        public var show: Item?
    }

    // A section as the help shows it here: the tour its link starts, if any, and the cards with
    // the lines that apply.
    public struct Shown: Equatable {
        public var title: String
        public var show: String?
        public var cards: [ShownCard]
    }

    public struct ShownCard: Equatable {
        public var title: String
        public var lines: [String]
    }

    public struct Content: Equatable {
        public var help: [Section] = []
        public init() {}
    }

    public static func parse(_ data: Data) -> Content {
        var c = Content()
        guard let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return c }
        c.help = (o["help"] as? [[String: Any]] ?? []).map { s in
            Section(
                title: s["title"] as? String ?? "",
                cards: (s["cards"] as? [[String: Any]] ?? []).map { card in
                    let title = card["title"] as? String ?? ""
                    return Card(title: title, filter: Item(card, text: title), lines: (card["lines"] as? [[String: Any]] ?? []).map { Item($0) })
                },
                show: (s["show"] as? [String: Any]).map { Item($0, text: $0["tour"] as? String ?? "") })
        }
        return c
    }

    // Where a line is read: the platform, the language learned, what the deck and the settings
    // have (`has`: "reference", "forms", "marks", "review", "lock"...) and whether a screen
    // reader runs.
    public struct Context {
        public var platform: String
        public var target: String
        public var has: Set<String>
        public var reader: Bool

        public init(platform: String = "ios", target: String, has: Set<String> = [], reader: Bool = false) {
            self.platform = platform
            self.target = target
            self.has = has
            self.reader = reader
        }
    }

    // The text of a line, or nil where it does not apply: another platform (`only`), another
    // language learned (`target`), a deck or setting without what it speaks of (`needs`). With a
    // screen reader a line about a hold says where the action is instead (`reader`).
    public static func visible(_ item: Item, _ ctx: Context) -> String? {
        if let only = item.only, !only.contains(ctx.platform) { return nil }
        if let t = item.target, t != ctx.target { return nil }
        if !item.needs.allSatisfy(ctx.has.contains) { return nil }
        return ctx.reader ? item.reader ?? item.text : item.text
    }

    // What the help shows here: a card whose question or every line of whose answer does not
    // apply goes, and so does a section with no card left.
    public static func page(_ help: [Section], _ ctx: Context) -> [Shown] {
        help.compactMap { s in
            let cards = s.cards.compactMap { c -> ShownCard? in
                let lines = visible(c.filter, ctx) == nil ? [] : c.lines.compactMap { visible($0, ctx) }
                return lines.isEmpty ? nil : ShownCard(title: c.title, lines: lines)
            }
            return cards.isEmpty ? nil : Shown(title: s.title, show: s.show.flatMap { visible($0, ctx) }, cards: cards)
        }
    }
}
