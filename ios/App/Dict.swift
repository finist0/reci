import Combine
import Foundation
import ReciCore

// The dictionary the app uses: the one built in with the downloaded patch on top (DictUpdate).
enum Dict {
    static let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        .appendingPathComponent("dict", isDirectory: true)

    private static func bundled(_ name: String) -> Data? {
        Bundle.main.url(forResource: name, withExtension: "json").flatMap { try? Data(contentsOf: $0) }
    }

    // Changes with every build and with the built-in dictionary, so a patch kept for one is not
    // applied to another.
    static var install: String {
        let info = Bundle.main.infoDictionary ?? [:]
        let size = Bundle.main.url(forResource: "words", withExtension: "json")
            .flatMap { try? $0.resourceValues(forKeys: [.fileSizeKey]).fileSize } ?? 0
        return "\(info["CFBundleShortVersionString"] ?? "")-\(info["CFBundleVersion"] ?? "")-\(size)"
    }

    // A deck's cards and grammar reference, by their file names in decks.json.
    private static func resource(_ file: String) -> Data? {
        file.isEmpty ? nil : Bundle.main.url(forResource: file, withExtension: nil).flatMap { try? Data(contentsOf: $0) }
    }

    // Some cards of a deck read alone from its file, mapped rather than read, with its patch on top
    // (DeckFiles.cards). Off the main actor.
    static func cards(deck: Deck, keys: [String], patch: DictPatch?) -> [Word] {
        DeckFiles.cards(deck, keys: keys, patch: patch) { file in
            file.isEmpty ? nil : Bundle.main.url(forResource: file, withExtension: nil).flatMap { try? Data(contentsOf: $0, options: .alwaysMapped) }
        }
    }

    // The id build_patches.py gives the built-in dictionary of a deck. Hashing it takes a while, so
    // it is never called on the main actor.
    static func baseId(_ deck: Deck) -> String { DeckFiles.baseId(deck, resource: resource) }

    // The word lists of the noun, adjective and verb forms and the stored tables of pronouns and
    // numerals, the same for every deck that teaches Serbian.
    static let forms: Forms.Data? = bundled("forms").flatMap { try? Forms.Data.parse($0) }
    static let adjForms: Forms.AdjData? = bundled("forms").flatMap { try? Forms.AdjData.parse($0) }
    static let verbForms: Forms.VerbData? = bundled("forms").flatMap { try? Forms.VerbData.parse($0) }
    static let storedForms: Forms.StoredData? = bundled("forms").flatMap { try? Forms.StoredData.parse($0) }

    // The words with a table in the decks that teach Russian, read for such a deck only.
    static let russianKeys = Bundle.main.url(forResource: "forms-ru-keys", withExtension: "txt")
        .flatMap { try? String(contentsOf: $0, encoding: .utf8) }.map { Set($0.split(separator: "\n").map(String.init)) } ?? []

    // Their tables, large. Off the main actor (RussianTables).
    static func russianTables() -> Forms.RussianData? { bundled("forms-ru").flatMap { try? Forms.RussianData.parse($0) } }

    // The tables of forms go by the language learned; other languages than these two have none.
    @MainActor
    static func giveForms(_ repo: Repo) {
        let sr = repo.prefs.deck.target == "sr"
        repo.forms = sr ? forms : nil
        repo.adjForms = sr ? adjForms : nil
        repo.verbForms = sr ? verbForms : nil
        repo.storedForms = sr ? storedForms : nil
        let ru = repo.prefs.deck.target == "ru"
        repo.russianKeys = ru ? russianKeys : nil
        if ru { RussianTables.shared.load() }
    }

    // UI tests: "-uitest-noref" stands for a deck without a reference, whichever the app carries.
    private static let noReference = ProcessInfo.processInfo.arguments.contains("-uitest-noref")

    // The cards and the reference of a deck with the patch kept for it on top.
    static func load(deck: Deck, patch: DictPatch?) -> (words: [Word], topics: [GrammarTopic]) {
        guard !deck.words.isEmpty else { return ([], []) }
        let loaded = DeckFiles.load(deck, patch: patch, resource: resource)
        return noReference ? (loaded.words, []) : loaded
    }

    // UI tests never reach the site; "-uitest-patch" gives them a stand-in (TestSite).
    @MainActor
    static func updater() -> DictUpdate {
        let args = ProcessInfo.processInfo.arguments
        if args.contains("-uitest-patch") { return DictUpdate(dir: dir, install: install) { await TestSite.get($0) } }
        let offline = args.contains { $0.hasPrefix("-uitest") }
        return DictUpdate(dir: dir, install: install) { url in
            #if DEBUG
            if offline { return DeckImportUITest.catalogue(url) }
            #endif
            guard !offline, let u = URL(string: url) else { return nil }
            return await Task.detached { await Dict.download(u) }.value
        }
    }

    // Stops reading past DictUpdate.maxSize instead of taking in whatever the answer holds.
    static func download(_ url: URL) async -> Data? {
        var req = URLRequest(url: url, timeoutInterval: 10)
        req.cachePolicy = .reloadIgnoringLocalCacheData
        guard let answer = try? await URLSession.shared.bytes(for: req),
              (answer.1 as? HTTPURLResponse)?.statusCode == 200,
              answer.1.expectedContentLength <= Int64(DictUpdate.maxSize) else { return nil }
        var data = Data()
        do {
            for try await b in answer.0 {
                data.append(b)
                if data.count > DictUpdate.maxSize { return nil }
            }
        } catch {
            return nil
        }
        return data
    }
}

// The tables of the words of the decks that teach Russian, read off the main actor once a card of
// such a deck may show. Only a table on screen looks here: the cards know their words with a table
// from Repo.russianKeys and stay as they are when the tables come in.
@MainActor
final class RussianTables: ObservableObject {
    static let shared = RussianTables()

    @Published private(set) var data: Forms.RussianData?
    @Published private var failed = false
    private var loading = false
    // UI tests: with "-uitest-tables-held" the tables come in only at a tap on the line that waits
    // for them.
    let held = ProcessInfo.processInfo.arguments.contains("-uitest-tables-held")
    // UI tests: with "-uitest-tables-broken" every load fails until the screen that says so is left.
    var broken = ProcessInfo.processInfo.arguments.contains("-uitest-tables-broken")

    // Whether the tables are still on their way, not in and not failed.
    var pending: Bool { data == nil && !failed }

    // A load that failed is tried again by the next call.
    func load(released: Bool = false) {
        guard data == nil, !loading, released || !held else { return }
        loading = true
        if failed { failed = false }
        let broken = self.broken
        Task {
            data = await Task.detached(priority: .userInitiated) { broken ? nil : Dict.russianTables() }.value
            loading = false
            failed = data == nil
        }
    }

    func table(_ w: Word) -> Forms.StoredTable? {
        data.flatMap { Forms.russianTable(key: w.key, inf: w.acc.isEmpty ? w.cyr : w.acc, data: $0) }
    }
}

// UI tests: "-uitest-patch" stands for the site with a patch of ru-sr that brings that deck a
// reference of two topics, as build_patches.py publishes one for a deck released without. The
// texts quote Russian in Serbian, so the tests see each language in its own script.
private enum TestSite {
    private static var reference: [[String: Any]] {
        [
            ["id": "aspect", "group": "Глаголи", "title": "Глаголски вид: {чита́ть} — {прочита́ть}", "blocks": [
                ["type": "p", "text": "Пар {чита́ть} — {прочита́ть}: **несвршени** и свршени вид."],
                ["type": "ex", "ru": "Я [чита́ю] кни́гу.", "sr": "Ја читам књигу."],
            ] as [[String: String]]],
            ["id": "cases", "group": "Именице", "title": "Падежи", "blocks": [
                ["type": "p", "text": "Шест падежа: {до́м|а}."],
            ] as [[String: String]]],
        ]
    }

    static func get(_ url: String) async -> Data? {
        let deck = Decks.deck("ru-sr")
        let base = await Task.detached { Dict.baseId(deck) }.value
        let patch: [String: Any] = ["format": 1, "base": base, "words": [Any](), "removed": [Any](), "grammar": reference]
        // Sorted keys: the patch comes out the same for the manifest and for its own request.
        guard let data = try? JSONSerialization.data(withJSONObject: patch, options: .sortedKeys) else { return nil }
        if url.hasSuffix("/manifest.json") {
            let entry: [String: Any] = ["deck": deck.id, "file": "patch-uitest.json", "sha256": SHA256.hex(data)]
            let manifest: [String: Any] = ["format": 1, "patches": [base: entry]]
            return try? JSONSerialization.data(withJSONObject: manifest)
        }
        return url.hasSuffix("/patch-uitest.json") ? data : nil
    }
}
