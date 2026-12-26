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

    // The repository of a lock screen widget, over the short copy of the shipped cards and the
    // imported cards the app named in `cards` (WidgetCards). nil while the app has to name them
    // again, or when the card to show is not among them: the widget then asks to open the app
    // rather than claim that the words ran out.
    public func widgetRepo(words: [Word], cards: Data?) -> Repo? {
        guard loadedSnapshot else { return nil }
        guard let library else { return deck.words.isEmpty ? nil : Repo(store: self, words: words, includeImports: false, selection: prefs.categories) }
        guard let cards else {
            return shippedSelection(library).map { Repo(store: self, words: words, includeImports: false, selection: $0) }
        }
        guard let named = try? JSONDecoder().decode(WidgetCards.self, from: cards) else { return nil }
        var revision = 0, imported = [LibraryCard]()
        do {
            try library.transaction(readOnly: true) {
                revision = try library.revision()
                imported = try library.cards(ids: named.cards)
            }
        } catch { return nil }
        guard named.deck == deck.id, named.revision == revision else { return nil }
        let repo = Repo(store: self, words: words, imported: imported, selection: named.selection)
        if let key = prefs.currentKey, repo.word(key) == nil { return nil }
        if named.more && repo.current() == nil { return nil }
        return repo
    }

    // The selection of the pair when it can reach no imported card, so that the widget goes on
    // after an update that the app has not run since to name the cards.
    private func shippedSelection(_ library: ImportLibrary) -> [String]? {
        guard !deck.words.isEmpty, prefs.currentKey?.hasPrefix("I:") != true,
              let saved = try? library.selection(deck.target, deck.native) ?? prefs.categories else { return nil }
        // A list by mark holds imported cards of the pair too.
        let imports = Decks.privateTargets.contains(deck.target)
        return saved.contains { $0.hasPrefix("S:") || imports && $0.hasPrefix("M:") } ? nil : saved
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
        // The way of answering chosen in 2.25 or before. A widget may answer before the app is opened:
        // it saves all the settings, so it has to read that way too.
        stored = AnswerWays.upgraded(stored)
        let upgraded = stored["answerWays"] as? String != lastLocal["answerWays"] as? String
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
        if migrateSettings && (settle || pairDeck == nil || upgraded) { savePrefs() }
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

    // Of the language learned; nil before the first answer.
    func studyJournal() -> StudyJournal? { Self.studyJournal(of: stored, deck.target) }

    // What prefs or a progress file keep of the days of a language; a pair of a wrong shape is none.
    static func studyJournal(of saved: [String: Any], _ target: String) -> StudyJournal? {
        guard let days = (saved["studyDays"] as? [String: Any])?[target] as? [Int], let first = days.first, first >= 0,
              zip(days, days.dropFirst()).allSatisfy({ $0 < $1 }),
              let from = (saved["studyDaysFrom"] as? [String: Any])?[target] as? Int, from >= 0 else { return nil }
        return StudyJournal(days: days, from: from)
    }

    // The next savePrefs writes it.
    func keepStudyDay(_ day: Int, before: () -> StudyJournal.Before) {
        let known = studyJournal()
        if let known, StudyJournal.answered(known, on: day, before: before) == known { return }
        readStudyDays()
        setStudyJournal(StudyJournal.answered(studyJournal(), on: day, before: before))
    }

    // Whether a record of another language is such. A file or a library that is there and cannot be
    // read counts as one with such a record.
    func studiedElsewhere(_ begun: (Progress) -> Bool) -> Bool {
        let files = FileManager.default
        if library == nil && files.fileExists(atPath: dir.appendingPathComponent("import-library.db").path) { return true }
        for name in Set(Decks.available.map(\.progressFilename)) where name != deck.progressFilename {
            let url = dir.appendingPathComponent(name)
            guard files.fileExists(atPath: url.path) else { continue }
            guard let data = try? Data(contentsOf: url),
                  let saved = try? JSONDecoder().decode([String: Progress].self, from: data) else { return true }
            if saved.values.contains(where: begun) { return true }
        }
        return false
    }

    // The next savePrefs writes it.
    func dropStudyDays() {
        readStudyDays()
        setStudyJournal(nil)
    }

    // A widget may have kept a day since the last read. The next write compares with lastLocal.
    private func readStudyDays() {
        guard let data = try? Data(contentsOf: prefsURL),
              let saved = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
        for k in ["studyDays", "studyDaysFrom"] {
            stored[k] = saved[k]
            lastLocal[k] = saved[k]
        }
    }

    // The next savePrefs writes it.
    func setStudyJournal(_ journal: StudyJournal?) { Self.setStudyJournal(&stored, deck.target, journal) }

    static func setStudyJournal(_ saved: inout [String: Any], _ target: String, _ journal: StudyJournal?) {
        var days = saved["studyDays"] as? [String: Any] ?? [:]
        var from = saved["studyDaysFrom"] as? [String: Any] ?? [:]
        days[target] = journal?.days
        from[target] = journal?.from
        saved["studyDays"] = days.isEmpty ? nil : days
        saved["studyDaysFrom"] = from.isEmpty ? nil : from
    }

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

    public func put(_ key: String, _ p: Progress) { put([key: p]) }

    public func put(_ records: [String: Progress]) {
        progress.merge(records) { $1 }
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
