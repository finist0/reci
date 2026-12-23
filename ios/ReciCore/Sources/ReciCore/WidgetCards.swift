import Foundation

// The imported cards a lock screen widget may show. A widget has too little memory for the whole
// library, so the app names the cards the next answers can reach (Repo.widgetCards) and the
// widget reads only their rows (Store.widgetRepo). The progress stays in the library, where the
// widget's own answers go.
struct WidgetCards: Codable {
    // The deck and the library revision the app named the cards for: when the decks changed, the
    // app has to name them again.
    var deck: String
    var revision: Int
    // The sections chosen, as the app checked them against the decks it has.
    var selection: [String]
    var cards: [String]
    // New cards were left out: when the widget runs out of cards, the app has more to show.
    var more: Bool

    static let fresh = 50
    static let due = 50
    static let limit = 300

    func encoded() throws -> Data {
        let enc = JSONEncoder()
        enc.outputFormatting = .sortedKeys
        return try enc.encode(self)
    }
}
