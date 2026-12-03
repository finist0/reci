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

    // The id build_patches.py gives the built-in dictionary of a deck. Hashing it takes a while, so
    // it is never called on the main actor.
    static func baseId(_ deck: Deck) -> String { DeckFiles.baseId(deck, resource: resource) }

    // The word lists of the noun forms, the same for every deck that teaches Serbian.
    static let forms: Forms.Data? = bundled("forms").flatMap { try? Forms.Data.parse($0) }

    // The cards and the reference of a deck with the patch kept for it on top.
    static func load(deck: Deck, patch: DictPatch?) -> (words: [Word], topics: [GrammarTopic]) {
        DeckFiles.load(deck, patch: patch, resource: resource)
    }

    // UI tests never reach the site.
    @MainActor
    static func updater() -> DictUpdate {
        let offline = ProcessInfo.processInfo.arguments.contains { $0.hasPrefix("-uitest") }
        return DictUpdate(dir: dir, install: install) { url in
            guard !offline, let u = URL(string: url) else { return nil }
            return await Task.detached { await Dict.download(u) }.value
        }
    }

    // Stops reading past DictUpdate.maxSize instead of taking in whatever the answer holds.
    private static func download(_ url: URL) async -> Data? {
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
