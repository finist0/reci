import Foundation

// The ways of answering a card that asks for its word, «Как отвечать»: which are on, and which of
// them the next card takes. Without the screen and the storage; the port of web/v226/answer-ways.js,
// tests/answer-ways.json holds the cases of all ports.
public enum AnswerWays {
    // In the order of the plates in the settings, which is the order of the turns.
    public enum Way: String, CaseIterable, Codable, Sendable { case buttons, tiles, snake, typing }

    // The setting holds the names of the ways that are on, parted by commas. What is no way, or none
    // at all, as in a broken file, leaves the buttons.
    public static func chosen(_ setting: String?) -> [Way] {
        let names = (setting ?? "").components(separatedBy: ",")
        let on = Way.allCases.filter { names.contains($0.rawValue) }
        return on.isEmpty ? [.buttons] : on
    }

    // The setting after a tap on a plate; the last one stays on.
    public static func tapped(_ setting: String?, _ way: Way) -> String {
        let was = chosen(setting), on = Way.allCases.filter { was.contains($0) != ($0 == way) }
        return (on.isEmpty ? was : on).map(\.rawValue).joined(separator: ",")
    }

    // The settings, stored or of a file, with the way chosen in 2.25 or before in place of its three
    // settings. The keyboard won over the snake there, and the snake over the tiles.
    static func upgraded(_ settings: [String: Any]) -> [String: Any] {
        let old: [(key: String, way: Way)] = [("typeAnswer", .typing), ("letterSnake", .snake), ("letterTiles", .tiles)]
        guard old.contains(where: { settings[$0.key] != nil }) else { return settings }
        var now = settings
        if now["answerWays"] == nil { now["answerWays"] = (old.first { settings[$0.key] as? Bool == true }?.way ?? .buttons).rawValue }
        for o in old { now[o.key] = nil }
        return now
    }

    // The state of the turns, to be stored before the next one.
    //   used: the ways that had their turn in this round; a round is over when all that are on had it
    //   cards: the last showings and their ways, so that one shown already keeps its way
    public struct Turns: Codable, Equatable, Sendable {
        struct Card: Codable, Equatable, Sendable {
            let id: String
            let way: Way
        }
        var used = [Way]()
        var cards = [Card]()

        public init() {}
        public func wayOf(_ id: String) -> Way? { cards.first { $0.id == id }?.way }
    }

    // How many showings keep their way: the one on the screen, and those of other languages,
    // whose card is there again when one switches back.
    private static let kept = 10

    // The way a showing of a card is answered, with the state after it. fits tells whether the word
    // suits a way; the buttons suit any.
    // A way the word does not suit is passed over and keeps its turn. When all that are left are
    // passed over, a new round begins without them. A round does not begin with the way of the card
    // before where another suits. When the word suits none that is on, the snake gives way to the
    // tiles, else there are the buttons, and nobody's turn is used.
    public static func turn(_ state: Turns, _ id: String, _ setting: String?, fits: (Way) -> Bool) -> (Turns, Way) {
        let on = chosen(setting), last = state.cards.last?.way
        func suits(_ way: Way) -> Bool { way == .buttons || fits(way) }
        func first(_ ways: [Way]) -> Way? { ways.first { $0 != last && suits($0) } ?? ways.first { suits($0) } }
        if let was = state.wayOf(id), on.contains(was), suits(was) { return (state, was) }
        var now = state
        now.used = state.used.filter { on.contains($0) }
        let way: Way
        if let next = first(on.filter { !now.used.contains($0) }) {
            way = next
            now.used.append(way)
        } else if let next = first(on) {
            way = next
            now.used = [way]
        } else {
            return (state, on.contains(.snake) && suits(.tiles) ? .tiles : .buttons)
        }
        if now.used.count == on.count { now.used = [] }
        now.cards = Array((state.cards.filter { $0.id != id } + [Turns.Card(id: id, way: way)]).suffix(kept))
        return (now, way)
    }
}
