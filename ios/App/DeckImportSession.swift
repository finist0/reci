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

@MainActor
final class DeckImportSession: ObservableObject {
    let importer: DeckImporter
    let readCatalogue: @MainActor () async throws -> DeckCatalogue
    let stageLink: @MainActor (URL,String?,String) async throws -> DeckJob
    let download: @MainActor (DeckJob) async throws -> Void

    static let intakeDirectory = FileManager.default.urls(for:.applicationSupportDirectory,in:.userDomainMask)[0]
    private let jobBase: URL
    private let drafts: ListDrafts

    init(dir: URL? = nil, catalogue: (@MainActor () async throws -> DeckCatalogue)? = nil,
         stageLink: @escaping @MainActor (URL,String?,String) async throws -> DeckJob = DeckImportSession.stageAddress,
         download: @escaping @MainActor (DeckJob) async throws -> Void = DeckImportSession.fetch) {
        jobBase = dir ?? Self.intakeDirectory
        drafts = ListDrafts(base:jobBase)
        let db = DeckImporter(dir:dir ?? LockDeck.dir)
        importer = db
        readCatalogue = catalogue ?? { try await intakeWorker { try db.catalogue() } }
        self.stageLink = stageLink
        self.download = download
    }

    nonisolated static func stageAddress(_ base: URL, _ target: String?, _ address: String) async throws -> DeckJob {
        // A link is a short local write. Join it even after cancellation so the
        // session always receives the directory it must discard.
        try await intakeWorker {
            try DeckJob.stage(base:base) { job in
                if let target { try target.write(to:job.dir.appendingPathComponent("target"),atomically:true,encoding:.utf8) }
                try job.stage(link:address)
            }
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
    @Published var families: [ImportedFamily] = []
    @Published var editing: ImportedFamily?
    @Published var impact: DeckImpact?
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
    // The report offered after a deck of the catalogue failed, and whether we learn of it anyway.
    @Published private(set) var flag: CatalogueForm?
    @Published private(set) var counted = false
    // The page of a deck whose file is no longer the one checked.
    @Published private(set) var changedPage: URL?
    // The deck just imported or open, if it may be offered for the catalogue.
    @Published private(set) var offer: CatalogueForm?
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
    @Published var confirmDelete = false
    @Published var confirmCorrection = false
    @Published var awaitingRecovery = false
    var learnedChosen = false, translationChosen = false
    private(set) var job: DeckJob?
    private var revision = 0, family = UUID().uuidString
    private var started = false
    private var direction: ImportDirection?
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
        var name = "", text = ""
        var rows = [ListRow]()
        var pending: Bool { !text.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty }
        var unsaved: Bool { pending || !rows.isEmpty }
    }
    @Published var draft = ListDraft()
    @Published var listing = false
    @Published private(set) var asking = false
    // The list just saved, offered for study until the next thing done here.
    @Published private(set) var savedList: String?
    private var dictionary: [String:Word]?

    var textFile: Bool { job?.file.map { $0.pathExtension != "apkg" } ?? false }
    func work(_ body: @escaping () async throws -> Void) {
        guard !busy else { return }
        busy = true; forgetMessage(); savedList = nil; step = nil
        if editing == nil { offer = nil }
        operation = Task {
            defer {
                busy = false; asking = false; operation = nil
                if Task.isCancelled { deliveredFile = nil; discard(); message = ""; mail = nil }
                if let file = deliveredFile { deliveredFile = nil; acquire(file:file) }
            }
            do { try await body() }
            catch is CancellationError { }
            catch let e as URLError where e.code == .cancelled { }
            catch {
                if let job, !FileManager.default.fileExists(atPath:job.dir.path) { discard() }
                let detail = Self.error(error)
                message = message == t("Изменения сохранены") ? message + ". " + detail : detail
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

    func catalogue() async throws {
        let list = try await readCatalogue()
        families = list.families; revision = list.revision
    }
    func choose(_ f: ImportedFamily?) async throws {
        direction = nil
        editing = f; family = f?.id ?? UUID().uuidString
        name = f?.name ?? ""; learned = f?.learned ?? ""; translation = f?.translation ?? ""
        learnedChosen = f != nil; translationChosen = f != nil
        impact = nil; offer = nil
        if let f {
            let db = importer, rev = revision
            impact = try await intakeWorker { try db.impact(f.id,revision:rev) }
            offer = await offerOf(f.id,LanguagePair(learned:f.learned,translation:f.translation))
        }
    }
    private func offerOf(_ family: String, _ pair: LanguagePair) async -> CatalogueForm? {
        let db = importer, copy = listCopy
        guard let link = try? await intakeWorker({ Catalogue.own(Catalogue.kept(copy) ?? [],try db.origins()[family]) }) else { return nil }
        return .offer(link:link,pair)
    }

    func openCatalogue() {
        work {
            self.message = t("Загрузка каталога…")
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
        forgetMessage()
    }
    // One step back; false when the screen itself is to be left.
    func back() -> Bool {
        // Two presses may come before the arrow is seen to be off.
        guard !busy else { return true }
        guard !awaitingRecovery else { return false }
        // The import in hand is on screen: its fields, or its text options alone when it could not be read.
        let importing = document != nil || textFile && !listing
        guard importing || form != nil || browsing != nil || listing || editing != nil else { return false }
        forgetMessage()
        if review != nil { review = nil }
        // Over the text options of a file that could not be read.
        else if form != nil && document == nil { form = nil }
        else if importing { discard() }
        // A file that could not be read is of the catalogue, and would hide its button in My decks.
        else if browsing != nil { discard(); browsing = nil }
        else if listing { listing = false }
        else {
            discard()
            // Left first: the library may fail to be read.
            work { try await self.choose(nil); try await self.catalogue() }
        }
        return true
    }
    func open(_ f: ImportedFamily) {
        work {
            try await self.catalogue()
            if !self.families.contains(where:{ $0.id == f.id }) { throw IntakeFailure.read }
            do { try await self.choose(self.families.first { $0.id == f.id }) }
            catch let error as AnkiError where error.code == "staleRevision" {
                try await self.catalogue()
                try await self.choose(self.families.first { $0.id == f.id })
                self.message = t("Колода изменилась. Откройте её снова.")
            }
        }
    }
    func start(_ pending: DeckJob?) {
        guard !started else { return }
        started = true
        job = pending
        awaitingRecovery = pending != nil
        work {
            try await self.catalogue()
            guard let pending else { return }
            self.job = pending
            let db = self.importer
            if try await intakeWorker({ try db.published(pending.id) }) {
                self.discard(); self.message = t("Изменения сохранены"); return
            }
            let opened = pending.dir.appendingPathComponent("opened")
            if pending.waitsForPicker && !pending.hasPickedFile && pending.file == nil {
                self.awaitingRecovery = false
                try await self.restore(pending)
                return
            }
            self.awaitingRecovery = FileManager.default.fileExists(atPath:opened.path) || pending.waitsForPicker
            if !self.awaitingRecovery {
                try Data().write(to:opened)
                try await self.restore(pending)
            }
        }
    }
    func recover() {
        guard let pending = job else { return }
        work {
            try await self.catalogue()
            let db = self.importer
            if try await intakeWorker({ try db.published(pending.id) }) {
                self.discard(); self.message = t("Изменения сохранены"); return
            }
            self.awaitingRecovery = false
            try await self.restore(pending,resuming:true)
        }
    }

    // The deck of the catalogue an import is of. An update of a deck here keeps that deck's own name,
    // languages and fields.
    private func knownDeck(_ address: String?, id: String? = nil) async -> CatalogueDeck? {
        guard editing == nil else { return nil }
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
        let target = try? String(contentsOf:pending.dir.appendingPathComponent("target"),encoding:.utf8)
        try await self.choose(self.families.first { $0.id == target })
        if target != nil && self.editing == nil { self.message = t("Исходная колода удалена. Подтвердите новый импорт.") }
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
        if !link.isEmpty && resuming { message = t("Загрузка не завершена. Проверьте ссылку и нажмите «Скачать и проверить» ещё раз.") }
        else if link.isEmpty { message = t("Выберите файл APKG, CSV, TSV или TXT") }
    }
    func preparePicker(_ deck: CatalogueDeck? = nil, _ show: @escaping () -> Void) {
        picking = deck
        let base = jobBase, target = editing?.id
        work {
            let existing = self.job
            self.job = try await intakeWorker {
                existing?.discard()
                guard let new = try DeckJob.acquire(base: base, create: true) else { throw IntakeFailure.busy }
                do {
                    if let target { try target.write(to:new.dir.appendingPathComponent("target"),atomically:true,encoding:.utf8) }
                    try Data().write(to:new.dir.appendingPathComponent("picker"))
                    if let deck { try new.setDeck(deck.id) }
                } catch { new.discard(); throw error }
                return new
            }
            show()
        }
    }
    // UIKit can deliver the document while the restored session is still opening.
    func receive(_ file: URL, pending: DeckJob? = nil) {
        if let target = job ?? pending {
            do { try target.rememberPickedFile(file) }
            catch {
                // A provider may allow the live read but decline a durable bookmark.
                // The picker marker still identifies the family on the next launch.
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
            let existing = self.job, base = self.jobBase
            if self.awaitingRecovery, let existing {
                let stored = try? String(contentsOf:existing.dir.appendingPathComponent("target"),encoding:.utf8)
                try await self.choose(self.families.first { $0.id == stored })
                self.awaitingRecovery = false
                if stored != nil && self.editing == nil { self.message = t("Исходная колода удалена. Подтвердите новый импорт.") }
                if file != nil && existing.waitsForPicker { chosen = await self.knownDeck(existing.origin,id:existing.deck); self.triedDeck = chosen }
            }
            let target = self.editing?.id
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
                        if let target { try target.write(to:new.dir.appendingPathComponent("target"),atomically:true,encoding:.utf8) }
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
                else { job = try await self.stageLink(base,target,address) }
            }
            if existing?.id != job.id { existing?.discard() }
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
        let db = importer, id = editing?.id, sep = separator, head = header, html = html
        let (doc,history) = try await intakeWorker {
            try (ImportDocument(file:file,separator:sep,header:head,html:html,facts:facts), id.map { try db.history($0) } ?? [:])
        }
        document = doc; maps = doc.mappings(history:history); selected = Set(doc.sections.keys)
        if let deck = triedDeck {
            for (type,fields) in doc.fields { if let map = Catalogue.mapping(deck,fields) { maps[type] = map } }
        }
        suggestName(doc)
        review = nil
    }
    private func suggestName(_ doc: ImportDocument) {
        guard editing == nil, name.isEmpty || name == suggestedName else { return }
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
        let db = importer, mapping = maps, sections = selected, id = editing?.id, course = self.course
        previewCount = "0"
        defer { previewCount = "" }
        let r = try await intakeWorker {
            try db.review(doc,mappings:mapping,sections:sections,profiles:profiles,family:id,course:course) { done,total in
                Task { @MainActor in guard !self.previewCount.isEmpty else { return }; self.previewCount = "\(done)/\(total)" }
            }
        }
        if let f = editing, direction != r.comparison.direction {
            learned = r.comparison.direction == .reversed ? f.translation : f.learned
            translation = r.comparison.direction == .reversed ? f.learned : f.translation
        } else {
            if !learnedChosen { learned = r.learned.tag ?? "" }
            if !translationChosen { translation = r.translation.tag ?? "" }
        }
        direction = r.comparison.direction
        review = r
    }
    var needsSeparateFamily: Bool {
        guard let r = review else { return false }
        if r.comparison.direction != .same { return true }
        guard r.comparison.partial, let editing else { return false }
        return learned.lowercased() != editing.learned.lowercased() || translation.lowercased() != editing.translation.lowercased()
    }
    func previewCounts(_ review: DeckReview) -> ImportComparison {
        review.comparison.displayed(separate:needsSeparateFamily)
    }
    func save(_ done: @escaping (DeckPublication) -> Void) {
        guard let r = review, let job else { return }
        guard !busy else { return }
        let id = needsSeparateFamily ? UUID().uuidString : family
        let db = importer, rev = revision, title = name, a = learned, b = translation, counts = impact, origin = job.origin
        work {
            self.saving = true
            self.step = "save"
            defer { self.saving = false }
            do {
                let publication = try await intakeWorker { try db.save(r,name:title,learned:a,translation:b,family:id,revision:rev,job:job.id,impact:counts,origin:origin) }
                self.step = nil
                self.discard()
                try await self.choose(nil)
                self.browsing = nil
                self.message = t("Изменения сохранены")
                done(publication)
                try await self.catalogue()
                self.offer = await self.offerOf(publication.family,publication.pair)
            } catch let e as AnkiError where e.code == "staleRevision" {
                let old = self.editing
                try await self.catalogue()
                if let old {
                    guard let latest = self.families.first(where:{ $0.id == old.id }) else {
                        try await self.choose(nil); self.review = nil
                        self.message = t("Исходная колода удалена. Подтвердите новый импорт."); return
                    }
                    try await self.choose(latest)
                    self.review = nil
                }
                try await self.preview()
                self.message = t("Колода изменилась. Проверьте обновлённый предпросмотр.")
            }
        }
    }
    // The pair learned may change while the screen is open: the deck that gave it can be deleted here.
    func openList(_ pair: LanguagePair) {
        if draft.pair != pair {
            keepDraft()
            dictionary = nil
            let kept = drafts.read(pair)
            draft = ListDraft(pair:pair,name:kept?.name ?? "",text:kept?.text ?? "",rows:(kept?.rows ?? []).map(ListRow.init))
        }
        listing = true
    }
    // Written when the screen closes or leaves the foreground, as iOS ends an app without a word.
    func keepDraft() {
        guard let pair = draft.pair else { return }
        try? drafts.write(ListDrafts.Draft(name:draft.name,text:draft.text,rows:draft.rows.map(\.row)),pair)
    }
    func dropDraft() {
        if let pair = draft.pair { drafts.delete(pair) }
        draft = ListDraft()
    }
    private func addRows(_ rows: [SchoolList.Row], _ lang: String) {
        let merged = SchoolList.merge(draft.rows.map(\.row),rows,lang)
        let added = merged.dropFirst(draft.rows.count).map(ListRow.init)
        draft.rows += added
    }
    func addWords(_ words: [Word], lang: String) {
        let entries = SchoolList.splitWords(draft.text,lang)
        draft.text = ""
        let index = dictionary ?? SchoolList.dictionaryIndex(words,lang)
        dictionary = index
        addRows(SchoolList.rowsOf(entries,index,lang),lang)
    }
    func addFavourites(_ favourites: [Word], lang: String) {
        let found = SchoolList.favouriteRows(favourites)
        addRows(found.rows,lang)
        message = found.rows.isEmpty ? t("В избранном нет слов для этой пары языков")
            : found.skipped > 0 ? t("Пропущены сравнения и заметки: %d",found.skipped) : ""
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
    func findMissing(_ rows: [ListRow], lang: String, in source: Wiktionary.Source) {
        guard !busy else { return }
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
    func saveList(_ words: [Word], deck: Deck, done: @escaping () -> Void) {
        if draft.pending { addWords(words,lang:deck.target) }
        let pair = deck.pair
        let title = draft.name.trimmingCharacters(in:.whitespacesAndNewlines), rows = draft.rows.map(\.row)
        let problem: String? = title.isEmpty ? "Введите название списка" : rows.isEmpty ? "Добавьте в список хотя бы одно слово"
            : SchoolList.needsTranslation(rows) > 0 ? "Впишите перевод или уберите слова без перевода" : nil
        if let problem { message = t(problem); return }
        let db = importer
        work {
            self.saving = true
            defer { self.saving = false }
            let saved = try await intakeWorker { try db.saveList(rows,name:title,pair:pair) }
            self.dropDraft(); self.listing = false; self.savedList = saved
            self.message = t("Изменения сохранены")
            done()
            try await self.catalogue()
        }
    }
    enum Edit { case rename, correct, delete }
    func confirm(_ action: Edit) {
        guard let f = editing else { return }
        let db = importer, rev = revision
        work {
            do { self.impact = try await intakeWorker { try db.impact(f.id,revision:rev) } }
            catch { try await self.catalogue(); try await self.choose(self.families.first { $0.id == f.id }); throw error }
            if action == .delete { self.confirmDelete = true } else { self.confirmCorrection = true }
        }
    }
    func edit(_ action: Edit, done: @escaping () -> Void) {
        guard !busy, let f = editing, let counts = impact else { return }
        let db = importer, rev = revision, title = name, a = learned, b = translation
        work {
            self.saving = true
            defer { self.saving = false }
            do {
                try await intakeWorker {
                    switch action {
                    case .rename: try db.rename(f.id,name:title,revision:rev)
                    case .delete: try db.delete(f.id,revision:rev,impact:counts)
                    case .correct: try db.correct(f.id,learned:a,translation:b,revision:rev,impact:counts)
                    }
                }
            } catch let e as AnkiError where e.code == "staleRevision" {
                try await self.catalogue(); try await self.choose(self.families.first { $0.id == f.id }); throw e
            }
            try await self.choose(nil); done()
            self.message = t("Изменения сохранены"); try await self.catalogue()
        }
    }
    func discard() {
        job?.discard()
        job = nil; document = nil; review = nil; direction = nil
        maps = [:]; selected = []; header = false; separator = nil; html = nil
        link = ""; awaitingRecovery = false
        family = editing?.id ?? UUID().uuidString
        name = editing?.name ?? ""
        learned = editing?.learned ?? ""; translation = editing?.translation ?? ""
        learnedChosen = editing != nil; translationChosen = editing != nil
    }
    func cancelPicker() { picking = nil; if job?.waitsForPicker == true { job?.discard(); job = nil } }
    func cancel() { if !saving { operation?.cancel() } }
}
