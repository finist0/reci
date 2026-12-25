import Foundation
import Combine
import ReciCore

func intakeWorker<T>(_ body: @escaping () throws -> T) async throws -> T {
    let task = Task.detached(priority:.userInitiated,operation:body)
    return try await withTaskCancellationHandler { try await task.value } onCancel: { task.cancel() }
}

// A provider can stay in a synchronous filesystem read after cancellation.
// Complete the host wait independently; the request fences late publication.
func documentWorker<T>(timeout: TimeInterval = 120, _ body: @escaping (DeckReadRequest) throws -> T) async throws -> T {
    let request = DeckReadRequest(seconds:timeout)
    let (stream, result) = AsyncThrowingStream<T,Error>.makeStream()
    let deadline = request.timeout(on:.global()) { result.finish(throwing:IntakeFailure.read) }
    defer { deadline.cancel() }
    DispatchQueue.global(qos:.userInitiated).async {
        do {
            try request.check()
            let value = try body(request)
            try request.check()
            result.yield(value)
            result.finish()
        } catch { result.finish(throwing:error) }
    }
    return try await withTaskCancellationHandler {
        var iterator = stream.makeAsyncIterator()
        guard let value = try await iterator.next() else { throw CancellationError() }
        try Task.checkCancellation()
        return value
    } onCancel: {
        request.cancel()
        result.finish(throwing:CancellationError())
    }
}

// The forms of the two messages about the catalogue.
enum CatalogueForm: Equatable {
    case flag(CatalogueDeck,problem:String?)
    // With what a deck of the library brings: the link it came by, "" for a file, and its languages.
    case offer(link:String,LanguagePair)
}

// Why a deck of the catalogue, or the catalogue itself, did not come.
enum CatalogueFailure: String, Error {
    case catalogueList, catalogueNetwork, deadLink, changedDeck

    var text: String {
        switch self {
        case .catalogueList: t("Каталог не загрузился. Проверьте интернет или обновите приложение.")
        case .catalogueNetwork: t("Не удалось скачать колоду. Проверьте интернет и попробуйте ещё раз.")
        case .deadLink: t("Файла этой колоды по ссылке больше нет")
        case .changedDeck: t("Файл колоды изменился после нашей проверки, поэтому он не загружен. Новый файл можно взять на странице колоды.")
        }
    }
}

// The views of «Мои колоды». The last three stand over one of the others.
enum MyDecks { case decks, file, catalogue, list, deck, form, fields, preview }

// A deck or a list as the library had it at one revision.
struct OpenDeck {
    let family: ImportedFamily, words: [DeckWord], impact: DeckImpact
    // The section new words go to, if there are several.
    let lastSection: String?
    // What to offer it for the catalogue with, if it may be offered.
    let offer: CatalogueForm?
    // The word and the translation of each as the search compares them.
    private let folded: [(String,String)]
    var pair: LanguagePair { LanguagePair(learned:family.learned,translation:family.translation) }

    init(family: ImportedFamily, words: [DeckWord], impact: DeckImpact, sections: [String], offer: CatalogueForm?) {
        self.family = family
        self.words = words
        self.impact = impact
        self.offer = offer
        lastSection = sections.count > 1 ? sections.last : nil
        folded = words.map { (SearchCore.fold($0.word,family.learned),SearchCore.fold($0.shownMeaning,family.translation)) }
    }

    // The words with the text in them or in their translation.
    func matching(_ query: String) -> [DeckWord] {
        let text = query.trimmingCharacters(in:.whitespacesAndNewlines)
        guard !text.isEmpty else { return words }
        let word = SearchCore.fold(text,family.learned), meaning = SearchCore.fold(text,family.translation)
        func holds(_ text: String, _ part: String) -> Bool { !part.isEmpty && text.range(of:part,options:.literal) != nil }
        return words.indices.filter { holds(folded[$0].0,word) || holds(folded[$0].1,meaning) }.map { words[$0] }
    }
}

@MainActor
final class DeckImportSession: ObservableObject {
    let importer: DeckImporter
    let readCatalogue: @MainActor () async throws -> DeckCatalogue
    let stageLink: @MainActor (URL,String) async throws -> DeckJob
    let download: @MainActor (DeckJob) async throws -> Void

    static let intakeDirectory = FileManager.default.urls(for:.applicationSupportDirectory,in:.userDomainMask)[0]
    private let jobBase: URL
    private let drafts: ListDrafts

    init(dir: URL? = nil, catalogue: (@MainActor () async throws -> DeckCatalogue)? = nil,
         stageLink: @escaping @MainActor (URL,String) async throws -> DeckJob = DeckImportSession.stageAddress,
         download: @escaping @MainActor (DeckJob) async throws -> Void = DeckImportSession.fetch) {
        jobBase = dir ?? Self.intakeDirectory
        drafts = ListDrafts(base:jobBase)
        let db = DeckImporter(dir:dir ?? LockDeck.dir)
        importer = db
        readCatalogue = catalogue ?? { try await intakeWorker { try db.catalogue() } }
        self.stageLink = stageLink
        self.download = download
    }

    nonisolated static func stageAddress(_ base: URL, _ address: String) async throws -> DeckJob {
        // A link is a short local write. Join it even after cancellation so the
        // session always receives the directory it must discard.
        try await intakeWorker {
            try DeckJob.stage(base:base) { try $0.stage(link:address) }
        }
    }

    nonisolated static func fetch(_ job: DeckJob) async throws {
        let config = URLSessionConfiguration.ephemeral
        #if DEBUG
        DeckImportUITest.configure(config)
        #endif
        try await DeckDownload.fetch(job,configuration:config)
    }

    // Nothing of the device goes along: no cookies, no kept answers. The time left counts for the
    // whole answer, not only for the wait between its parts.
    nonisolated static func askWiktionary(_ url: URL, within left: TimeInterval) async throws -> (status: Int, body: Data) {
        guard left > 0 else { throw URLError(.timedOut) }
        let config = URLSessionConfiguration.ephemeral
        // Wikimedia may refuse a client that names no contact.
        config.httpAdditionalHeaders = ["User-Agent":"Reci/" + Stats.appVersion + " (https://finist0.github.io/reci/web/)"]
        config.httpShouldSetCookies = false
        config.httpCookieStorage = nil
        config.urlCache = nil
        config.timeoutIntervalForResource = left
        #if DEBUG
        DeckImportUITest.configure(config)
        #endif
        let session = URLSession(configuration:config)
        defer { session.finishTasksAndInvalidate() }
        let (body,response) = try await session.data(from:url)
        guard let http = response as? HTTPURLResponse else { throw IntakeFailure.network }
        return (http.statusCode,body)
    }
    // The view under the form of a message and the steps of an import, and the one on screen.
    @Published private(set) var place = MyDecks.decks
    var view: MyDecks { review != nil ? .preview : document != nil ? .fields : form != nil ? .form : place }
    // The text options of a file that could not be read stand over the place it was chosen in.
    var unread: Bool { textFile && document == nil && [.decks,.file,.catalogue].contains(place) }
    // Whether the decks could be read; how many cards each has.
    @Published private(set) var loaded = false
    @Published private(set) var families: [ImportedFamily] = []
    @Published private(set) var sizes = [String:Int]()
    // The open deck, with its new name and the word being corrected while there are such.
    @Published private(set) var deck: OpenDeck? { didSet { search() } }
    @Published var newName: String?
    @Published var edit: WordEdit?
    // The words looked for in the open deck, those found and how many of them are drawn.
    static let portion = 50
    @Published var query = "" { didSet { if query != oldValue { shown = Self.portion; search() } } }
    @Published private(set) var found = [DeckWord]()
    @Published private(set) var shown = DeckImportSession.portion
    // The languages for the menus, whole once they are gathered.
    @Published private(set) var languages = DeckLanguages(own:[],locale:.current,whole:false)
    private var locale: Locale?
    // The languages of the decks the menus were last gathered with.
    private var gathered: [String]?
    // Told once the library has changed, for the screens that study it.
    var changed: () -> Void = {}
    @Published var document: ImportDocument?
    @Published var review: DeckReview?
    @Published var maps: [String:AnkiMapping] = [:]
    @Published var selected = Set<String>()
    private var suggestedName = ""
    @Published var name = ""
    @Published var learned = ""
    @Published var translation = ""
    @Published var link = ""
    @Published var message = ""
    // The draft of a mail about the import that failed.
    @Published private(set) var mail: String?
    // The file of this import, and the step an action takes with it: nil for any other action.
    private var tried: (name: String?, size: Int?, link: String?) = (nil,nil,nil)
    private var facts = AnkiFacts()

    // The catalogue on screen: its decks, the origins of the decks in the library and the two filters.
    // failed: the list did not come, and the way to AnkiWeb stands alone.
    struct Browsing {
        let decks: [CatalogueDeck], origins: Set<String>
        var filter: LanguagePair
        var failed = false
    }
    @Published var browsing: Browsing?
    @Published private(set) var form: CatalogueForm?
    // What is filled into the form.
    @Published var filled = MessageEdit()
    // The report offered after a deck of the catalogue failed, and whether we learn of it anyway.
    @Published private(set) var flag: CatalogueForm?
    @Published private(set) var counted = false
    // The page of a deck whose file is no longer the one checked.
    @Published private(set) var changedPage: URL?
    @Published private(set) var loading: CatalogueDeck?
    // The deck of the catalogue this import is of, and why its file is gone for everyone.
    private var triedDeck: CatalogueDeck?
    private var triedReason: String?
    // The deck of the catalogue whose file the document picker was opened for.
    private var picking: CatalogueDeck?
    private let listCopy = Dict.dir.appendingPathComponent("catalogue.json")
    // What a request of the list goes through, and what counts a deck that is gone.
    var site: (@MainActor (String) async -> Data?) = { _ in nil }
    var telemetry: Telemetry?
    private var step: String?
    @Published var html: Bool?
    @Published var header = false
    @Published var separator: UInt8?
    @Published var busy = false
    @Published var saving = false
    // An import left from before, which waits in the first view.
    @Published private(set) var unfinished: DeckJob?
    // The import at hand is that one: its link is on screen again.
    private var taken = false
    var learnedChosen = false, translationChosen = false
    private(set) var job: DeckJob?
    private var revision = 0
    private var started = false
    private var deliveredFile: URL?
    private var operation: Task<Void,Never>?

    // A word list being made: it stays when the user goes back to the catalogue. Each row keeps the
    // translation as typed, as the senses drop its spaces.
    struct ListRow: Identifiable {
        let id = UUID()
        var row: SchoolList.Row
        var text: String
        init(_ row: SchoolList.Row) {
            self.row = row
            text = row.meanings.joined(separator:"; ")
        }
    }
    struct ListDraft {
        // The pair it is made for; nil until a list is begun.
        var pair: LanguagePair?
        // The deck its words are for, nil for a list of its own.
        var deck: String?
        var name = "", text = ""
        var rows = [ListRow]()
        var pending: Bool { !text.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty }
        var unsaved: Bool { pending || !rows.isEmpty }
    }
    @Published var draft = ListDraft()
    @Published private(set) var asking = false
    private var dictionary: [String:Word]?

    var textFile: Bool { job?.file.map { $0.pathExtension != "apkg" } ?? false }
    func work(_ body: @escaping () async throws -> Void) {
        guard !busy else { return }
        busy = true; forgetMessage(); step = nil
        operation = Task {
            defer {
                busy = false; asking = false; operation = nil
                if Task.isCancelled {
                    deliveredFile = nil; message = ""; mail = nil
                    // A file given up before its fields were read is not wanted.
                    if document == nil { discard() }
                }
                if let file = deliveredFile { deliveredFile = nil; acquire(file:file) }
            }
            do { try await body() }
            catch is CancellationError { }
            catch let e as URLError where e.code == .cancelled { }
            catch {
                if let job, !FileManager.default.fileExists(atPath:job.dir.path) { discard() }
                message = Self.error(error)
                if let step, let deck = triedDeck {
                    guard ImportMail.offered(step,Self.failure(error)) else { return }
                    flag = .flag(deck,problem:Catalogue.problemOf(step,reason:triedReason))
                    if triedReason == "sum" { changedPage = URL(string:deck.page) }
                    if let triedReason, let telemetry { counted = telemetry.deadDeck(deck.id,triedReason,file:deck.source) }
                    return
                }
                mail = step.flatMap { Self.draft(tried.name,size:tried.size,link:tried.link,step:$0,error:error,facts:facts) }
            }
        }
    }
    // What the last action told, with what was offered for it.
    private func forgetMessage() {
        message = ""; mail = nil
        flag = nil; counted = false; changedPage = nil
    }
    static func draft(_ name: String?, size: Int?, link: String?, step: String, error: Error, facts: AnkiFacts = AnkiFacts()) -> String? {
        let code = failure(error)
        guard ImportMail.offered(step,code) else { return nil }
        return ImportMail.draft(.init(name:name,size:size,link:link,step:step,error:code,app:Stats.appVersion,system:"ios, " + Stats.osName,facts:facts))
    }
    // An error we did not raise may quote the deck or a path in its text: only its domain and number are told.
    private static func failure(_ error: Error) -> String {
        if let error = error as? AnkiError { return error.code }
        if let error = error as? IntakeFailure { return error.code }
        if let error = error as? CatalogueFailure { return error.rawValue }
        if diskFull(error) { return "quota" }
        if error is URLError || error is RefusedDownload { return "network" }
        let other = error as NSError
        return "\(other.domain) \(other.code)"
    }
    static func size(_ file: URL) -> Int? {
        let access = file.startAccessingSecurityScopedResource()
        defer { if access { file.stopAccessingSecurityScopedResource() } }
        return (try? file.resourceValues(forKeys:[.fileSizeKey]))?.fileSize
    }
    private func nameLink(_ link: String) { tried = (URL(string:link)?.lastPathComponent,nil,link) }
    static func error(_ error: Error) -> String {
        if let error = error as? CatalogueFailure { return error.text }
        if failure(error) == "quota" { return t("Недостаточно места. Освободите место и повторите импорт.") }
        let code = (error as? AnkiError)?.code
        if code == "limit" || error as? IntakeFailure == .limit { return t("Колода слишком велика. Экспортируйте меньший раздел.") }
        if code == "collectionBackup" || error as? IntakeFailure == .backup { return t("Резервная копия Anki не поддерживается. Экспортируйте колоду.") }
        if code == "staleRevision" { return t("Колода изменилась. Откройте её снова.") }
        if code == "emptyWord" { return t("Впишите и слово, и перевод") }
        if code == "lastWord" { return t("В колоде должно остаться хотя бы одно слово. Ненужную колоду можно удалить целиком.") }
        if code == "invalidLanguage" || code == "invalidMapping" { return t("Проверьте языки и поля слова и перевода") }
        if code == "unsupportedFormat" || error as? IntakeFailure == .unsupported { return t("Выберите файл APKG, CSV, TSV или TXT") }
        if let code, ["unsupportedVersion","invalidCollection","invalidArchive","invalidEncoding","invalidQuoting","needsTwoColumns","invalidSeparator"].contains(code) {
            return t("Не удалось прочитать формат колоды")
        }
        if failure(error) == "network" { return t("Не удалось скачать колоду. Повторите загрузку или выберите файл.") }
        if error as? IntakeFailure == .invalidURL { return t("Введите прямую ссылку HTTPS без имени пользователя и пароля") }
        if error as? IntakeFailure == .busy { return t("Завершите или закройте другой импорт") }
        return t("Не удалось прочитать или сохранить колоду")
    }

    // Reads the decks, and the words of the one with this id. Without it none is open.
    private func load(_ id: String?) async throws {
        let list = try await readCatalogue()
        var open: OpenDeck?
        if let f = list.families.first(where:{ $0.id == id }) {
            let db = importer
            let offer = await offerOf(f.id,LanguagePair(learned:f.learned,translation:f.translation))
            open = try await intakeWorker {
                try OpenDeck(family:f,words:db.words(f.id),impact:db.impact(f.id,revision:list.revision),sections:db.sectionNames(f.id),offer:offer)
            }
        }
        revision = list.revision; families = list.families; sizes = list.sizes; loaded = true
        gatherLanguages()
        guard let open else { closeDeck(); return }
        deck = open
        if let edit, !open.words.contains(where:{ $0.id == edit.id }) { self.edit = nil }
    }
    func reload() { work { try await self.load(nil) } }
    private func closeDeck() {
        deck = nil
        endEdit()
        if place == .deck || place == .list && draft.deck != nil { place = .decks }
    }
    private func enterDeck() {
        endEdit()
        query = ""; shown = Self.portion
        place = .deck
    }
    private func search() { found = deck?.matching(query) ?? [] }
    func showMore() { shown += Self.portion }
    // A change is in the library whatever happens now: when the decks cannot be read after it, the
    // message says so and the first view offers to read them again.
    private func stored(_ id: String?, _ text: String = t("Изменения сохранены")) async throws {
        let open = deck?.family.id
        do {
            try await load(id)
            if deck == nil { place = .decks } else if open == id { place = .deck } else { enterDeck() }
            message = text
        } catch {
            try Task.checkCancellation()
            closeDeck()
            place = .decks
            loaded = false
            message = text + ". " + Self.error(error)
        }
    }

    func nameLanguages(_ locale: Locale) {
        self.locale = locale
        gathered = nil
        languages = DeckLanguages(own:[],locale:locale,whole:false)
        gatherLanguages()
    }
    // Naming all of them takes a while, so the menus have the first of them meanwhile.
    private func gatherLanguages() {
        let own = families.flatMap { [$0.learned,$0.translation] }
        guard let locale, own != gathered else { return }
        gathered = own
        Task {
            let all = await Task.detached(priority:.userInitiated) { DeckLanguages(own:own,locale:locale,whole:true) }.value
            if locale == self.locale && own == gathered { languages = all }
        }
    }
    func languageName(_ tag: String) -> String { languages.names[tag] ?? locale?.localizedString(forIdentifier:tag) ?? tag }
    func pairText(_ pair: LanguagePair) -> String { languageName(pair.learned) + " → " + languageName(pair.translation) }

    private func offerOf(_ family: String, _ pair: LanguagePair) async -> CatalogueForm? {
        let db = importer, copy = listCopy
        guard let link = try? await intakeWorker({ Catalogue.own(Catalogue.kept(copy) ?? [],try db.origins()[family]) }) else { return nil }
        return .offer(link:link,pair)
    }

    func openCatalogue() {
        work {
            self.message = t("Загрузка каталога…")
            defer { if self.browsing != nil { self.place = .catalogue } }
            let db = self.importer
            let list = await Catalogue.load(self.listCopy,get:self.site)
            try Task.checkCancellation()
            guard let list else {
                self.browsing = Browsing(decks:[],origins:[],filter:Catalogue.noFilter,failed:true)
                throw CatalogueFailure.catalogueList
            }
            let origins = try await intakeWorker { try db.origins() }
            self.browsing = Browsing(decks:list.decks,origins:Set(origins.values),filter:Catalogue.noFilter)
            self.message = list.kept ? t("Каталог не обновился. Показан тот, что загрузился раньше.") : ""
        }
    }
    func openForm(_ form: CatalogueForm?) {
        self.form = form
        let email = telemetry?.state.email ?? ""
        switch form {
        case .flag(let deck,let problem)?: filled = MessageEdit(deck:deck.id,problem:problem,email:email)
        case .offer(let link,let pair)?:
            filled = MessageEdit(link:MessageLimit.fit(old:"",new:link,limit:Catalogue.longest),learned:pair.learned,translation:pair.translation,email:email)
        case nil: filled = MessageEdit()
        }
        forgetMessage()
    }
    // A message filled in and not sent.
    var unsent: Bool { form != nil && filled.changed }
    // Text typed into the open deck and not saved.
    var unsaved: Bool {
        edit?.changed == true || newName.map { $0.trimmingCharacters(in:.whitespacesAndNewlines) != deck?.family.name } == true
    }
    // One step back; false when the screen itself is to be left.
    func back() -> Bool {
        // Two presses may come before the arrow is seen to be off.
        guard !busy else { return true }
        guard view != .decks || unread else { return false }
        forgetMessage()
        switch view {
        case .preview: review = nil
        case .fields: discard()
        case .form: form = nil
        case .list: place = draft.deck != nil ? .deck : .decks
        case .deck: if edit != nil || newName != nil { endEdit() } else { closeDeck() }
        case .decks, .file, .catalogue:
            if unread { discard(); break }
            setAside()
            discard()
            browsing = nil
            place = .decks
        }
        return true
    }
    // An import left from before waits in the first view again until it is given up there.
    private func setAside() {
        guard taken, let job, job.file == nil else { return }
        unfinished = job
        self.job = nil
    }
    // The screen is gone.
    func close() {
        setAside()
        discard()
    }
    func open(_ f: ImportedFamily) {
        work {
            try await self.load(f.id)
            if self.deck != nil { self.enterDeck() }
        }
    }
    func openFile() {
        forgetMessage()
        place = .file
    }
    func start(_ pending: DeckJob?) {
        guard !started else { return }
        started = true
        unfinished = pending
        work {
            try await self.load(nil)
            if let pending, try await !self.finished(pending) {
                let opened = pending.dir.appendingPathComponent("opened")
                let chosen = pending.waitsForPicker && !pending.hasPickedFile && pending.file == nil
                if chosen || !FileManager.default.fileExists(atPath:opened.path) && !pending.waitsForPicker {
                    if !chosen { try Data().write(to:opened) }
                    self.unfinished = nil; self.job = pending
                    try await self.restore(pending)
                    return
                }
            }
            try await self.restoreTyped()
        }
    }
    // Whether the import left was saved before the app was ended.
    private func finished(_ pending: DeckJob) async throws -> Bool {
        let db = importer, id = pending.id
        guard try await intakeWorker({ try db.published(id) }) else { return false }
        pending.discard()
        unfinished = nil
        message = t("Изменения сохранены")
        return true
    }
    func recover() {
        guard let pending = unfinished else { return }
        work {
            if try await self.finished(pending) { try await self.load(nil); return }
            self.unfinished = nil; self.job = pending
            self.taken = true
            try await self.restore(pending,resuming:true)
        }
    }
    func dropUnfinished() {
        unfinished?.discard()
        unfinished = nil
        forgetMessage()
    }

    // The deck of the catalogue an import is of.
    private func knownDeck(_ address: String?, id: String? = nil) async -> CatalogueDeck? {
        let copy = listCopy
        return try? await intakeWorker { Catalogue.known(Catalogue.kept(copy) ?? [],address,id:id) }
    }
    private func nameDeck() {
        guard let deck = triedDeck else { return }
        name = deck.title; learned = deck.learn; translation = deck.from
        learnedChosen = true; translationChosen = true
    }
    private func restore(_ pending: DeckJob, resuming: Bool = false) async throws {
        tried = (nil,nil,nil); triedDeck = nil; triedReason = nil
        self.link = pending.link ?? ""
        if pending.file == nil && pending.hasPickedFile {
            step = "open"
            try await documentWorker { try pending.finishPickedFile(request:$0) }
        }
        let origin = pending.origin, deck = await knownDeck(origin,id:pending.deck)
        if pending.file != nil {
            if let deck {
                if try await Self.same(pending,deck) { triedDeck = deck; try pending.setOrigin(deck.source) }
                else if origin != deck.source { try pending.setDeck(nil) }
                else {
                    // It came by the link, and the app was ended before the check.
                    step = "download"; triedDeck = deck
                    discard()
                    triedReason = Catalogue.gone("changedDeck",status:nil)
                    throw CatalogueFailure.changedDeck
                }
            }
            try await self.parse()
            nameDeck()
            return
        }
        if pending.waitsForPicker { picking = deck }
        place = .file
        if !link.isEmpty && resuming { message = t("Загрузка не завершена. Проверьте ссылку и нажмите «Скачать и проверить» ещё раз.") }
        else if link.isEmpty { message = t("Выберите файл APKG, CSV, TSV или TXT") }
    }
    func preparePicker(_ deck: CatalogueDeck? = nil, _ show: @escaping () -> Void) {
        picking = deck
        let base = jobBase
        work {
            let existing = self.job
            self.job = try await intakeWorker {
                existing?.discard()
                guard let new = try DeckJob.acquire(base: base, create: true) else { throw IntakeFailure.busy }
                do {
                    try Data().write(to:new.dir.appendingPathComponent("picker"))
                    if let deck { try new.setDeck(deck.id) }
                } catch { new.discard(); throw error }
                return new
            }
            self.taken = false
            show()
        }
    }
    // UIKit can deliver the document while the restored session is still opening.
    func receive(_ file: URL, pending: DeckJob? = nil) {
        if let target = job ?? pending {
            do { try target.rememberPickedFile(file) }
            catch {
                // A provider may allow the live read but decline a durable bookmark.
                // The picker marker still tells of the import on the next launch.
                if !FileManager.default.fileExists(atPath:file.path) { message = Self.error(error) }
            }
        }
        if !started { deliveredFile = file; start(pending); return }
        if busy { deliveredFile = file; return }
        acquire(file:file)
    }
    func acquire(file: URL?, deck: CatalogueDeck? = nil) {
        let address = deck?.file ?? link
        work {
            var chosen = file == nil ? deck : self.picking
            self.picking = nil
            self.triedDeck = chosen; self.triedReason = nil
            // The answer of a picker opened before the app was ended.
            if file != nil, self.job == nil, let left = self.unfinished, left.waitsForPicker {
                self.job = left; self.unfinished = nil
                chosen = await self.knownDeck(left.origin,id:left.deck); self.triedDeck = chosen
            }
            let existing = self.job, base = self.jobBase
            let job: DeckJob
            self.facts = AnkiFacts()
            if let file {
                self.tried = (file.lastPathComponent,Self.size(file),nil)
                self.step = "open"
                job = try await documentWorker { request in
                    if let existing, existing.waitsForPicker {
                        if existing.file == nil { try existing.stage(file:file,request:request) }
                        return existing
                    }
                    guard let new = try DeckJob.acquire(base:base,create:true) else { throw IntakeFailure.busy }
                    do {
                        try new.stage(file:file,request:request)
                        try request.check()
                        return new
                    } catch { new.discard(); throw error }
                }
            } else {
                let clean = try DeckJob.address(address).absoluteString
                self.nameLink(clean)
                self.step = "download"
                if chosen == nil, let known = await self.knownDeck(clean), known.file != nil { chosen = known; self.triedDeck = known }
                if let existing, existing.link == address { job = existing }
                else { job = try await self.stageLink(base,address) }
            }
            if existing?.id != job.id { existing?.discard(); self.taken = false }
            self.job = job
            try Task.checkCancellation()
            try job.setDeck(chosen?.id)
            try Data().write(to:job.dir.appendingPathComponent("opened"))
            if job.file == nil {
                self.loading = chosen
                defer { self.loading = nil }
                do {
                    try await self.download(job)
                    if let chosen, try await !Self.same(job,chosen) { throw CatalogueFailure.changedDeck }
                } catch {
                    guard chosen != nil, !Task.isCancelled else { throw error }
                    // A download of the catalogue is begun there again, so nothing of it waits here.
                    self.discard()
                    let code = Self.failure(error)
                    self.triedReason = Catalogue.gone(code,status:(error as? RefusedDownload)?.status)
                    throw code != "network" ? error : (self.triedReason != nil ? CatalogueFailure.deadLink : .catalogueNetwork)
                }
            } else if let chosen, try await !Self.same(job,chosen) {
                // Another file of the same page: its name, languages and fields are its own.
                self.triedDeck = nil
                try job.setDeck(nil)
            }
            if let deck = self.triedDeck { try job.setOrigin(deck.source) }
            self.header = false; self.separator = nil; self.html = nil
            try await self.parse()
            self.nameDeck()
        }
    }
    private static func same(_ job: DeckJob, _ deck: CatalogueDeck) async throws -> Bool {
        guard let sum = deck.sha256, let file = job.file else { return true }
        return try await intakeWorker { try Catalogue.sha256(file) } == sum
    }
    func parse() async throws {
        guard let file = job?.file else { throw IntakeFailure.read }
        document = nil; review = nil
        step = "read"
        if tried.name == nil, let origin = job?.origin {
            if origin.lowercased().hasPrefix("https://") { nameLink(origin) } else { tried.name = origin }
        }
        tried.size = Self.size(file)
        let facts = AnkiFacts()
        self.facts = facts
        let sep = separator, head = header, html = html
        let doc = try await intakeWorker { try ImportDocument(file:file,separator:sep,header:head,html:html,facts:facts) }
        document = doc; maps = doc.defaults; selected = Set(doc.sections.keys)
        if let deck = triedDeck {
            for (type,fields) in doc.fields { if let map = Catalogue.mapping(deck,fields) { maps[type] = map } }
        }
        suggestName(doc)
        review = nil
    }
    private func suggestName(_ doc: ImportDocument) {
        guard name.isEmpty || name == suggestedName else { return }
        let common = doc.commonName(in:selected)
        suggestedName = (common == "Imported deck" ? nil : common) ?? t("Импортированная колода")
        name = suggestedName
    }
    @Published var previewCount = ""
    // The pair learned now, [learned, translation], which the language guess leans to.
    var course = [String]()
    func preview() async throws {
        step = "preview"
        guard let doc = document, let profiles = Bundle.main.url(forResource:"anki-languages",withExtension:"json") else { throw IntakeFailure.read }
        suggestName(doc)
        let db = importer, mapping = maps, sections = selected, course = self.course
        previewCount = "0"
        defer { previewCount = "" }
        let r = try await intakeWorker {
            try db.review(doc,mappings:mapping,sections:sections,profiles:profiles,course:course) { done,total in
                Task { @MainActor in guard !self.previewCount.isEmpty else { return }; self.previewCount = "\(done)/\(total)" }
            }
        }
        if !learnedChosen { learned = r.learned.tag ?? "" }
        if !translationChosen { translation = r.translation.tag ?? "" }
        review = r
    }
    // The deck saved opens, unless `study` takes it over to study at once.
    func save(study: ((DeckPublication) -> Void)? = nil) {
        guard let r = review, let job else { return }
        let db = importer, title = name.trimmingCharacters(in:.whitespacesAndNewlines), a = learned, b = translation, origin = job.origin
        work {
            self.saving = true
            self.step = "save"
            defer { self.saving = false }
            let publication = try await intakeWorker {
                try db.save(r,name:title,learned:a,translation:b,job:job.id,origin:origin)
            }
            self.step = nil
            self.discard()
            self.browsing = nil
            if study == nil { self.changed() }
            try await self.stored(publication.family)
            study?(publication)
        }
    }
    // The draft of a new list in this pair, or of the words to add to the open deck. The pair learned
    // may change while the screen is open: the deck that gave it can be deleted here.
    func openList(_ learned: LanguagePair) {
        let pair = deck?.pair ?? learned, id = deck?.family.id
        if draft.pair != pair || draft.deck != id {
            keepDraft()
            dictionary = nil
            let kept = drafts.read(pair,deck:id)
            draft = ListDraft(pair:pair,deck:id,name:kept?.name ?? "",text:kept?.text ?? "",rows:(kept?.rows ?? []).map(ListRow.init))
        }
        forgetMessage()
        place = .list
    }
    // Written when the screen closes or leaves the foreground, as iOS ends an app without a word.
    func keepTexts() {
        keepDraft()
        guard started, loaded else { return }
        if unsaved || unsent {
            typedRead = true
            try? drafts.write(ListDrafts.Typed(deck:deck?.family.id,query:query,shown:shown,name:newName,edit:edit,message:form == nil ? nil : filled))
        } else if typedRead { drafts.deleteTyped() }
    }
    // Until what was typed before is on screen again, its file is not deleted for the lack of it.
    private var typedRead = false
    private func restoreTyped() async throws {
        if let typed = drafts.typed() {
            // All is read before any of it is on screen, or the app could write a part over the whole.
            var told: CatalogueDeck?
            if let id = typed.message?.deck { told = await knownDeck(nil,id:id) }
            if let id = typed.deck { try await load(id) }
            if let deck {
                enterDeck()
                query = typed.query; shown = max(typed.shown,Self.portion)
                newName = typed.name
                edit = typed.edit.flatMap { e in deck.words.contains { $0.id == e.id } ? e : nil }
            }
            if let message = typed.message {
                // A deck no longer in the catalogue has no problem to tell of.
                if let told { form = .flag(told,problem:message.fields.problem) }
                else if message.deck == nil {
                    form = .offer(link:message.fields.link,LanguagePair(learned:message.fields.learned,translation:message.fields.translation))
                }
                if form != nil { filled = message }
            }
        }
        typedRead = true
    }
    private func keepDraft() {
        guard let pair = draft.pair else { return }
        guard draft.unsaved || !draft.name.isEmpty else { drafts.delete(pair,deck:draft.deck); return }
        try? drafts.write(ListDrafts.Draft(name:draft.name,text:draft.text,rows:draft.rows.map(\.row)),pair,deck:draft.deck)
    }
    func dropDraft() {
        if let pair = draft.pair { drafts.delete(pair,deck:draft.deck) }
        if place == .list { place = draft.deck != nil && deck != nil ? .deck : .decks }
        draft = ListDraft()
    }
    // Gives how many of the rows the deck has already.
    private func addRows(_ rows: [SchoolList.Row]) -> Int {
        let lang = draft.pair?.learned ?? ""
        var fresh = rows
        if let deck, deck.family.id == draft.deck {
            let has = Set(deck.words.map { SearchCore.fold($0.word,lang) })
            fresh = rows.filter { !has.contains(SearchCore.fold($0.word,lang)) }
        }
        let merged = SchoolList.merge(draft.rows.map(\.row),fresh,lang)
        draft.rows += merged.dropFirst(draft.rows.count).map(ListRow.init)
        return rows.count - fresh.count
    }
    private func repeats(_ n: Int) -> String { n > 0 ? t("Уже есть в колоде: %d",n) : "" }
    // words: our dictionary of the pair, none for a deck in languages not learned now.
    private func addTyped(_ words: [Word]) -> Int {
        let lang = draft.pair?.learned ?? "", entries = SchoolList.splitWords(draft.text,lang)
        draft.text = ""
        let index = dictionary ?? SchoolList.dictionaryIndex(words,lang)
        dictionary = index
        return addRows(SchoolList.rowsOf(entries,index,lang))
    }
    func addWords(_ words: [Word]) { message = repeats(addTyped(words)) }
    func addFavourites(_ favourites: [Word]) {
        let found = SchoolList.favouriteRows(favourites), had = addRows(found.rows)
        message = found.rows.isEmpty ? t("В избранном нет слов для этой пары языков")
            : [repeats(had),found.skipped > 0 ? t("Пропущены сравнения и заметки: %d",found.skipped) : ""].filter { !$0.isEmpty }.joined(separator:". ")
    }
    // Read as it is now: the row a view was drawn with is a letter behind when one types fast, and
    // the field would take that older text back.
    func text(of id: UUID) -> String { draft.rows.first { $0.id == id }?.text ?? "" }
    func retype(_ id: UUID, _ text: String) {
        guard let i = draft.rows.firstIndex(where:{ $0.id == id }) else { return }
        draft.rows[i].text = text
        draft.rows[i].row = SchoolList.retyped(draft.rows[i].row,text)
    }
    var untranslated: [ListRow] { draft.rows.filter { $0.row.meanings.isEmpty } }
    // Only for the rows the user has seen in the confirmation. A row takes its translation as it
    // comes, so what was found stays when a later word fails or the user stops.
    func findMissing(_ rows: [ListRow], in source: Wiktionary.Source) {
        guard !busy, let lang = draft.pair?.learned else { return }
        // Set and cleared together with busy, so that the draft keeps its place on screen.
        asking = true
        work {
            // The app may have left the foreground, and written the list, during the lookup.
            defer { self.keepDraft() }
            var found = 0, failure = ""
            for item in rows {
                let end = ProcessInfo.processInfo.systemUptime + 15
                do {
                    let hit = try await Wiktionary.lookUp(item.row.word,lang,source) {
                        try await Self.askWiktionary($0,within:end - ProcessInfo.processInfo.systemUptime)
                    }
                    guard let hit, let i = self.draft.rows.firstIndex(where:{ $0.id == item.id }) else { continue }
                    let row = SchoolList.found(item.row,hit.found,url:hit.url)
                    self.draft.rows[i].row = row
                    self.draft.rows[i].text = row.meanings.joined(separator:"; ")
                    found += 1
                } catch let error as Wiktionary.Failure {
                    failure = t(error == .busy ? "Викисловарь просит подождать. Повторите позже или впишите перевод сами."
                        : "Викисловарь не ответил. Проверьте интернет и повторите или впишите перевод сами.") + " "
                    break
                }
            }
            self.message = failure + t("Нашлось в Викисловаре: %d из %d",found,rows.count)
        }
    }
    // A draft the library would refuse stays on screen with the reason. Words still in the text
    // box go in with the others.
    func saveList(_ words: [Word]) {
        guard !busy, let pair = draft.pair else { return }
        let had = draft.pending ? addTyped(words) : 0
        let title = draft.name.trimmingCharacters(in:.whitespacesAndNewlines), rows = draft.rows.map(\.row), id = draft.deck
        let problem: String? = id == nil && title.isEmpty ? t("Введите название списка")
            : rows.isEmpty ? (had > 0 ? repeats(had) : t("Добавьте в список хотя бы одно слово"))
            : SchoolList.needsTranslation(rows) > 0 ? t("Впишите перевод или уберите слова без перевода") : nil
        if let problem { message = problem; return }
        let db = importer, version = revision
        work {
            self.saving = true
            defer { self.saving = false }
            var family = "", text = t("Изменения сохранены")
            if let id {
                guard let added = try await self.writing({ try db.revise(id,DeckEdits(added:rows),revision:version) }) else { return }
                family = id
                text = t("Добавлено слов: %d",added)
            } else {
                family = try await intakeWorker { try db.saveList(rows,name:title,pair:pair) }
            }
            self.dropDraft()
            self.changed()
            try await self.stored(family,text)
        }
    }

    // Does a change of the library; nil when the decks were changed meanwhile, which are then read
    // anew and shown.
    private func writing<T>(_ store: @escaping () throws -> T) async throws -> T? {
        do { return try await intakeWorker(store) }
        catch let error as AnkiError where error.code == "staleRevision" {
            try await load(deck?.family.id)
            message = Self.error(error)
            return nil
        }
    }
    // A change of the open deck, which stays on the screen. What was typed for it goes by `done`,
    // only once it is stored, and what was typed meanwhile stays.
    private func change(_ action: @escaping (DeckImporter,ImportedFamily,Int) throws -> Void, done: @escaping () -> Void = {}) {
        guard let family = deck?.family else { return }
        let db = importer, version = revision
        work {
            self.saving = true
            defer { self.saving = false }
            guard try await self.writing({ try action(db,family,version) }) != nil else { return }
            done()
            self.changed()
            try await self.stored(family.id)
        }
    }
    func rename() {
        forgetMessage()
        newName = deck?.family.name
    }
    func saveName() {
        guard !busy, let typed = newName else { return }
        let name = typed.trimmingCharacters(in:.whitespacesAndNewlines)
        forgetMessage()
        if name.isEmpty { message = t("Введите название колоды") }
        else if name == deck?.family.name { newName = nil }
        else { change({ try $0.rename($1.id,name:name,revision:$2) },done:{ if self.newName == typed { self.newName = nil } }) }
    }
    // The cards keep their progress in other languages. The language of the other side trades places.
    func setLanguage(_ side: DeckSide, _ tag: String) {
        guard let deck else { return }
        let now = deck.pair, other: DeckSide = side == .learn ? .from : .learn
        var next = side.put(now,tag)
        if DeckImporter.languageIdentity(tag) == DeckImporter.languageIdentity(other.of(now)) { next = other.put(next,side.of(now)) }
        let pair = next
        change({ try $0.correct($1.id,learned:pair.learned,translation:pair.translation,revision:$2) })
    }
    func openWord(_ word: DeckWord) {
        forgetMessage()
        edit = WordEdit(word)
        newName = nil
    }
    func saveWord() {
        guard !busy, let edit else { return }
        guard edit.changed else { forgetMessage(); self.edit = nil; return }
        change({ _ = try $0.revise($1.id,edit.edits,revision:$2) },done:{ self.edit = self.edit?.typedSince(edit) })
    }
    // The word being corrected is taken out after a question, which `show` asks: whether its star or
    // progress goes too. The last word stays.
    func askRemoval(_ show: @escaping (DeckWord,Bool) -> Void) {
        guard let deck, let word = deck.words.first(where:{ $0.id == edit?.id }) else { return }
        let db = importer
        work {
            guard deck.words.count > 1 else { throw AnkiError("lastWord") }
            show(word,try await intakeWorker { try db.begun(word.id) })
        }
    }
    func removeWord() {
        guard let edit else { return }
        change({ _ = try $0.revise($1.id,DeckEdits(removed:[edit.id]),revision:$2) },done:{ self.edit = nil })
    }
    func endEdit() {
        edit = nil
        newName = nil
    }
    // The question of the deletion tells the counts of now: the widget changes them too.
    func askDeletion(_ show: @escaping (DeckImpact) -> Void) {
        guard let family = deck?.family else { return }
        work {
            try await self.load(family.id)
            guard let now = self.deck, now.family == family else { throw AnkiError("staleRevision") }
            show(now.impact)
        }
    }
    func delete(_ counts: DeckImpact) {
        guard let deck else { return }
        let id = deck.family.id, pair = deck.pair, db = importer, version = revision
        work {
            self.saving = true
            defer { self.saving = false }
            guard try await self.writing({ try db.delete(id,revision:version,impact:counts) }) != nil else { return }
            if self.draft.deck == id { self.draft = ListDraft() }
            self.drafts.delete(pair,deck:id)
            self.changed()
            try await self.stored(nil)
        }
    }
    func discard() {
        job?.discard()
        job = nil; document = nil; review = nil; taken = false
        maps = [:]; selected = []; header = false; separator = nil; html = nil
        link = ""; name = ""; learned = ""; translation = ""
        learnedChosen = false; translationChosen = false
    }
    func cancelPicker() { picking = nil; if job?.waitsForPicker == true { job?.discard(); job = nil } }
    func cancel() { if !saving { operation?.cancel() } }
}
