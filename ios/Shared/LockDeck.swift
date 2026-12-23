import AppIntents
import Foundation
import OSLog
import ReciCore
import WidgetKit

// What the app and the lock screen widgets share through the App Group container.
enum LockDeck {
    static let appGroup = "group.rs.finist.reci"

    static var dir: URL {
        guard let base = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: appGroup) else {
            // Without the entitlement the app and the widgets each get their own directory, and the
            // widgets never see a card.
            Logger(subsystem: "rs.finist.reci", category: "store").error("no App Group \(appGroup, privacy: .public)")
            return FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
                .appendingPathComponent("reci", isDirectory: true)
        }
        return base.appendingPathComponent("reci", isDirectory: true)
    }

    // The decks and the interface strings, from the resources of the app or of the widgets.
    static func loadTables() {
        if let data = Bundle.main.url(forResource: "decks", withExtension: "json").flatMap({ try? Data(contentsOf: $0) }) { Decks.load(data) }
        if let data = Bundle.main.url(forResource: "ui", withExtension: "json").flatMap({ try? Data(contentsOf: $0) }) { I18n.load(data) }
    }

    // When the wallpaper action last drew a card: the setup tells by it whether the automation runs.
    static var wallpaperDrawn: Date? {
        get { UserDefaults(suiteName: appGroup)?.object(forKey: "wallpaperDrawn") as? Date }
        set { UserDefaults(suiteName: appGroup)?.set(newValue, forKey: "wallpaperDrawn") }
    }

    // The short copy of the dictionary the widgets read (Word.shortDeck). The app writes it at
    // start and when the deck changes, one copy per deck: it holds the translations, which the
    // decks of one language learned do not share.
    private static func deckURL(_ deck: Deck) -> URL { dir.appendingPathComponent(deck.ownScoped("deck.json")) }

    static func writeDeck(_ words: [Word], deck: Deck) {
        guard !deck.words.isEmpty else { return }
        if let data = try? Word.shortDeck(words, deck: deck) { try? data.write(to: deckURL(deck), options: .atomic) }
    }

    // The imported cards the widgets may show next (WidgetCards), one list per deck. The app
    // names them again at start and after every change of the cards or the progress.
    private static func cardsURL(_ deck: Deck) -> URL { dir.appendingPathComponent(deck.ownScoped("widget-cards.json")) }

    static func writeCards(_ repo: Repo) {
        let url = cardsURL(repo.store.deck)
        guard let data = repo.widgetCards() else { try? FileManager.default.removeItem(at: url); return }
        if (try? Data(contentsOf: url)) != data { try? data.write(to: url, options: .atomic) }
    }

    // The repository as a widget or an intent sees it, or nil before the app ran once.
    static func repo() -> Repo? {
        let store = Store(dir: dir, migrateSettings: false)
        let deck = store.deck
        var words = [Word]()
        // A pair learned only from imported decks has no shipped cards.
        if !deck.words.isEmpty {
            guard let data = try? Data(contentsOf: deckURL(deck)), let shipped = try? Word.decode(data, deck: deck) else { return nil }
            words = shipped
        }
        return store.widgetRepo(words: words, cards: try? Data(contentsOf: cardsURL(deck)))
    }

    // Answers the card on the lock screen and moves on, as the buttons of the card screen do.
    // Gives the answer under its name in the statistics, or nil when it repeated the last one.
    static func answer(_ repo: Repo?, know: Bool) -> String? {
        guard let repo, let w = repo.current() else { return nil }
        let counted = repo.answer(w, know ? Mark.known : Mark.dontKnow)
        repo.step(1)
        if let w = repo.current() { repo.markShown(w) }
        WidgetCenter.shared.reloadTimelines(ofKind: "card")
        guard counted else { return nil }
        return w.isArticle ? (know ? "hide" : "later") : know ? "know" : "dontknow"
    }
}

struct AnswerIntent: AppIntent {
    static var title: LocalizedStringResource = "Ответить на карточку"
    static var description = IntentDescription("Отмечает слово на экране блокировки и показывает следующее.")
    // The lock screen buttons work without unlocking the phone.
    static var authenticationPolicy: IntentAuthenticationPolicy = .alwaysAllowed
    static var isDiscoverable = false

    @Parameter(title: "Знаю")
    var know: Bool

    init() {}

    init(know: Bool) {
        self.know = know
    }

    // Once a day this waits for the ping, at most the five seconds of its timeout.
    @MainActor
    func perform() async throws -> some IntentResult {
        let repo = LockDeck.repo()
        let answer = LockDeck.answer(repo, know: know)
        await Stats.fromLockScreen(repo, answer: answer)
        return .result()
    }
}
