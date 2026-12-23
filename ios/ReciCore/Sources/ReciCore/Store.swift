import Foundation

// Settings and progress as two JSON files in one directory. The app and the lock screen widgets
// share the directory through an App Group, so each change is written at once.
//
// Each language learned keeps its own progress and its own place in the cards: Russian вода and
// Serbian вода are different cards, Serbian вода with Russian or English translations is one
// (Deck.store). The first deck keeps the names it had before there were others; another language
// prefixes them with the id of its first deck: "ru-sr.progress.json", "ru-sr.currentKey" in
// prefs.json.
public final class Store {
    private let migrateSettings: Bool
    var library: ImportLibrary?
    public let dir: URL
    // The interface follows the language chosen and the script setting.
    public var prefs = Prefs() {
        didSet { I18n.follow(prefs) }
    }
    // key -> progress; only words that were touched.
    public private(set) var progress: [String: Progress] = [:]
    // The deck whose fields of the language learned prefs holds; switchDeck changes it.
    public private(set) var deck = Decks.deck(nil)
    // prefs.json as read: the settings and the fields of every language learned.
    private var lastLocal: [String: Any] = [:]
    private var stored: [String: Any] = [:]

    // What belongs to the language learned: the place in the cards goes with the progress, as
    // the card numbers in it do.
    static let perLanguage: Set<String> = ["cardCount", "shuffleSeed", "currentKey", "categories", "lastShown", "pendingAnswer"]

    public init(dir: URL, migrateSettings: Bool = true) {
        self.migrateSettings = migrateSettings
        self.dir = dir
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        reload()
    }

    // Widgets use the shipped short deck until private snapshots can be paged.
    // Read only selection metadata to decide whether that deck is sufficient.
    public func widgetSelection() -> [String]? {
        guard loadedSnapshot else { return nil }
        guard !deck.words.isEmpty else { return nil }
        guard let library else { return prefs.categories }
        do {
            let ids = try library.selection(deck.target,deck.native) ?? prefs.categories
            if prefs.currentKey?.hasPrefix("I:") == true || ids.contains(where: { $0.hasPrefix("S:") }) { return nil }
            if Decks.privateTargets.contains(deck.target) {
                if ids.contains(where: { $0.hasPrefix("M:") && $0 != "M:fav" }) { return nil }
                if ids.contains("M:fav"), try library.hasFavourite(deck.target,deck.native) { return nil }
            }
            return ids
        } catch { return nil }
    }

    private var prefsURL: URL { dir.appendingPathComponent("prefs.json") }
    private func progressURL(_ d: Deck) -> URL { dir.appendingPathComponent(d.progressFilename) }

    // Picks up what the other process (the app or a widget) wrote meanwhile.
    private var loadedSnapshot = false
    var backupGeneration: String? { lastLocal["backupGeneration"] as? String }

    public func reload() {
        loadedSnapshot = false
        try? LibraryBackup.reserved(dir) { reloadReserved() }
    }
    private func reloadReserved() {
        if FileManager.default.fileExists(atPath: dir.appendingPathComponent("import-library.db").path) {
            if library == nil { library = try? ImportLibrary(dir: dir) }
            guard let library else { return }
            // The same reservation covers SQLite and the legacy files. A widget
            // cannot combine course rows and a clock from different generations.
            try? library.transaction {
                try LibraryBackup.recover(dir,library)
                Decks.includePairs(try library.pairs())
                reloadFiles()
            }
            return
        } else if !Decks.privateTargets.isEmpty {
            Decks.includePairs([])
        }
        reloadFiles()
    }

    private func reloadFiles() {
        loadedSnapshot = true
        let dec = JSONDecoder()
        stored = (try? Data(contentsOf: prefsURL)).flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] } ?? [:]
        lastLocal = stored
        reconcileCursors()
        // A first start picks a deck by the phone's language. Earlier users learned the first
        // deck before there was a choice.
        let id = stored["deck"] as? String ?? (stored["currentKey"] != nil
            || FileManager.default.fileExists(atPath: progressURL(Decks.deck(nil)).path) ? Decks.first : Decks.guess(Decks.systemLanguage))
        let pairDeck = Decks.available.first {
            $0.target == (stored["learnedTag"] as? String) && $0.native == (stored["translationTag"] as? String)
                && ($0.words.isEmpty ? stored["lastBuiltin"] as? String == id : $0.id == id)
        }
        let d = pairDeck ?? Decks.deck(id)
        deck = d
        var view = stored
        for k in Store.perLanguage { view[k] = stored[d.scoped(k)] }
        var p = (try? JSONSerialization.data(withJSONObject: view)).flatMap { try? dec.decode(Prefs.self, from: $0) } ?? Prefs()
        p.deckId = d.id
        // A first start takes the interface language from the phone. An earlier user keeps the
        // native language of the deck, which the interface spoke before there was a choice.
        let settle = p.uiLang.isEmpty
        if settle {
            let earlier = stored.keys.contains { $0 == "currentKey" || $0.hasSuffix(".currentKey") }
                || FileManager.default.fileExists(atPath: progressURL(d).path)
            let supported = ["ru","sr","en"].contains(d.native)
            p.uiLang = earlier && supported ? d.native : Decks.guessUi(Decks.systemLanguage)
            if !earlier { p.latinFirst = Decks.guessLatin(Decks.systemTag) }
        }
        prefs = p
        progress = (try? Data(contentsOf: progressURL(d))).flatMap { try? dec.decode([String: Progress].self, from: $0) } ?? [:]
        if migrateSettings && (settle || pairDeck == nil) { savePrefs() }
    }

    var legacyCourseEdited: Bool {
        stored[deck.scoped("courseSnapshot")] != nil &&
            stored[deck.scoped("courseSnapshot")] as? [String] != prefs.categories
    }

    // What «Учить только их» in the favourites replaced: the sections learned before, for each
    // pair under its native language. A course that all pairs of a language share has its own
    // under "". The next savePrefs writes it.
    func favBefore(_ native: String) -> [String] {
        (stored[deck.scoped("favBefore")] as? [String: Any])?[native] as? [String] ?? []
    }

    func keepFavBefore(_ native: String, _ ids: [String]) {
        var all = stored[deck.scoped("favBefore")] as? [String: Any] ?? [:]
        all[native] = ids
        stored[deck.scoped("favBefore")] = all
    }

    func dropFavBefore() { stored[deck.scoped("favBefore")] = nil }

    func publishCourse(_ ids: [String]) {
        let shipped = ids.filter { !$0.hasPrefix("S:") }
        if ids.isEmpty || !shipped.isEmpty {
            prefs.categories = shipped
            keepFavBefore("",favBefore(deck.native))
        }
        stored[deck.scoped("courseSnapshot")] = prefs.categories
        savePrefs()
    }

    public func savePrefs() {
        guard let data = try? JSONEncoder().encode(prefs),
              let now = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
        for k in Prefs.keys where k != "deck" { stored[Store.perLanguage.contains(k) ? deck.scoped(k) : k] = now[k] }
        storePair(deck)
        writeStored()
    }

    private func storePair(_ d: Deck) {
        stored["learnedTag"] = d.target
        stored["translationTag"] = d.native
        if Decks.privateTargets.contains(d.target) { stored["translationFor." + d.target] = d.native }
        if !d.words.isEmpty { stored["deck"] = d.id } else { stored["lastBuiltin"] = stored["deck"] }
    }

    public func pickLearned(_ target: String) -> Deck {
        let saved = stored["translationFor." + target] as? String
        if Decks.privateTargets.contains(target), let saved, Decks.natives(target).contains(saved) { return Decks.pick(target,saved) }
        return Decks.pick(target,deck.native)
    }

    private func reconcileCursors() {
        guard let library else { return }
        for key in Array(stored.keys) {
            let field = String(key.split(separator: ".").last ?? "")
            let card: String?
            switch field {
            case "currentKey": card = stored[key] as? String
            case "pendingAnswer": card = (stored[key] as? [String:Any])?["key"] as? String
            default: continue
            }
            guard let card, card.hasPrefix("I:") else { continue }
            do {
                if try library.cursorScope(card,field:field) != key {
                    stored.removeValue(forKey:key)
                    if key == deck.scoped("currentKey") { prefs.currentKey = nil }
                    if key == deck.scoped("pendingAnswer") { prefs.pendingAnswer = nil }
                }
            } catch { continue }
        }
    }

    private func writeStored() {
        try? withPublishedFiles { try persistStored() }
    }

    private func withPublishedFiles(_ write: () throws -> Void) throws {
        try LibraryBackup.reserved(dir) { try writeReserved(write) }
    }

    func studyWrite<T>(_ generation: String?, _ write: () throws -> T) throws -> T {
        var result: T?
        try withPublishedFiles {
            guard loadedSnapshot, generation == backupGeneration else { throw AnkiError("staleRevision") }
            result = try write()
        }
        guard let result else { throw AnkiError("staleRevision") }
        return result
    }

    private func writeReserved(_ write: () throws -> Void) throws {
        // A different process can create the first library after this Store opens.
        if library == nil, FileManager.default.fileExists(atPath:dir.appendingPathComponent("import-library.db").path) {
            library = try ImportLibrary(dir:dir)
        }
        if let library {
            try library.transaction {
                try LibraryBackup.recover(dir,library)
                if try sameBackupGeneration() { try write() }
            }
        } else if try sameBackupGeneration() {
            try write()
        }
    }

    private func sameBackupGeneration() throws -> Bool {
        let latest = FileManager.default.fileExists(atPath:prefsURL.path)
            ? try JSONSerialization.jsonObject(with:Data(contentsOf:prefsURL)) as? [String:Any] : nil
        return latest?["backupGeneration"] as? String == lastLocal["backupGeneration"] as? String
    }

    private func persistStored() throws {
        reconcileCursors()
        // A live Store owns its edits. Another process may have advanced a
        // different language's clock since this Store read the shared file.
        var output = (try? Data(contentsOf:prefsURL)).flatMap {
            try? JSONSerialization.jsonObject(with:$0) as? [String:Any]
        } ?? stored
        for key in Set(lastLocal.keys).union(stored.keys) {
            if (lastLocal[key] as? NSObject)?.isEqual(stored[key]) != true {
                output[key] = stored[key]
            }
        }
        let data = try JSONSerialization.data(withJSONObject:output,options:[.sortedKeys])
        try data.write(to:prefsURL, options:.atomic)
        lastLocal = stored
    }

    var writeProgress: (Data, URL) throws -> Void = { try $0.write(to:$1, options:.atomic) }

    public func saveProgress() {
        guard let data = try? JSONEncoder().encode(progress) else { return }
        try? withPublishedFiles { try writeProgress(data,progressURL(deck)) }
    }

    public func put(_ key: String, _ p: Progress) {
        progress[key] = p
        saveProgress()
    }

    public func replaceProgress(_ all: [String: Progress]) {
        progress = all
        saveProgress()
    }

    // Roll back only routing keys. A widget may update other preferences
    // or progress while the destination is being prepared.
    public func switchForStudy(_ destination: Deck) -> () -> Void {
        savePrefs()
        let keys = ["deck","lastBuiltin","learnedTag","translationTag","translationFor." + destination.target]
        let previous = stored.filter { keys.contains($0.key) }
        switchDeck(destination.id)
        return {
            for key in keys { self.stored[key] = previous[key] }
            self.writeStored()
            self.reload()
        }
    }

    // The caller supplies the new Repo with the destination dictionary.
    public func switchDeck(_ id: String) {
        guard id != deck.id, Decks.available.contains(where: { $0.id == id }) else { return }
        savePrefs()
        storePair(Decks.deck(id))
        writeStored()
        reload()
    }
}
