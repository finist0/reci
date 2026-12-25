import Foundation
import ReciCore
import SQLite3
import SwiftUI
import XCTest
@testable import Reci

@MainActor
final class DeckHostTests: XCTestCase {
    func testIntakeStagesOutsideTheWidgetLibrary() {
        XCTAssertNotEqual(DeckImportSession.intakeDirectory.standardizedFileURL,LockDeck.dir.standardizedFileURL)
    }

    private func directory() throws -> URL {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at:dir,withIntermediateDirectories:true)
        addTeardownBlock { try FileManager.default.removeItem(at:dir) }
        return dir
    }

    // VoiceOver offers these cards: the links of a text have no element of their own for a UI test.
    func testTheWordsOfAnImportedTextOfferEachOfTheirCardsOnce() throws {
        func word(_ cyr: String, _ family: String) throws -> Word {
            var w = try JSONDecoder().decode(Word.self,from:JSONSerialization.data(withJSONObject:["key":"\(family):\(cyr)","cyr":cyr]))
            w.importedFamily = family
            return w
        }
        let own = try word("haljina","F")
        let index = ImportedIndex([own,try word("resica","F"),try word("šljokica","F"),try word("kruh","G")],lang:"sr")
        func cards(_ text: String, example: Bool) -> [String] {
            once(ImportedText(w:own,text:text,font:.body,example:example).content(index,accent:.red).1)
        }
        XCTAssertEqual(cards("Šljokica i resica, [haljina] i šljokica, kruh.",example:true),["F:šljokica","F:resica"])
        XCTAssertEqual(cards("resica",example:false),[],"a note opens only its links")
    }

    // The names of the cards the words of a card only looked at open, with their deck not loaded.
    func testVoiceOverHasTheNamesOfCardsBeforeTheirDeckIsIn() async throws {
        let model = try serbian()
        let ru = try XCTUnwrap(Decks.all.first { $0.id == "ru-sr" })
        let alone = await model.cardsAlone(ru,["стоять"])
        XCTAssertEqual(alone?.words.map(\.key),["стоять"])
        XCTAssertNil(OtherDecks.shared.held("ru-sr"))
        XCTAssertFalse(OtherDecks.shared.loading("ru-sr"))
    }

    private func serbian() throws -> AppModel {
        LockDeck.loadTables()
        let store = Store(dir:try directory())
        store.switchDeck("sr-ru")
        return AppModel(studyStore:store)
    }

    // A text on the screen with VoiceOver: its cards, the copy, then its Russian words that have a
    // card, each once. Their deck is loaded only for the one opened.
    func testVoiceOverIsOfferedTheCardsOfRussianWordsOnATextShown() async throws {
        let model = try serbian(), router = Router()
        var offered: [ReaderActions.Action] = []
        ReaderActions.running = true
        ReaderActions.offered = { told, actions in if told.contains("ыыыы") { offered = actions } }
        defer {
            ReaderActions.running = false
            ReaderActions.offered = nil
        }
        let links = [Lemmas.lookupKey("кућа",target:"sr"):["кућа"]]
        let text = LinkedText(text:"{кућа}: грязь стоит, грязь, ыыыы",own:false,links:links)
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene:scene)
        window.rootViewController = UIHostingController(rootView:text.environmentObject(model).environmentObject(router))
        window.isHidden = false
        defer { window.isHidden = true }
        try await waitUntil { offered.count > 2 }
        let own = model.prefs.headword(try XCTUnwrap(model.repo.word("кућа")))
        XCTAssertEqual(offered.map(\.title),[t("Открыть карточку: %s",own),t("Скопировать"),t("Открыть карточку: %s","грязь"),t("Открыть карточку: %s","стоит")])
        XCTAssertNil(OtherDecks.shared.held("ru-sr"))
        XCTAssertFalse(OtherDecks.shared.loading("ru-sr"))
        offered[2].run()
        XCTAssertEqual(router.path,[.detail("грязь",deck:"ru-sr")])
        // The deck held for that card is let go again: the other tests start without it.
        try await waitUntil { OtherDecks.shared.held("ru-sr") == nil && !OtherDecks.shared.loading("ru-sr") }
    }

    private func waitUntil(_ ready: () -> Bool) async throws {
        let end = ProcessInfo.processInfo.systemUptime + 10
        while !ready() {
            if ProcessInfo.processInfo.systemUptime > end { throw URLError(.timedOut) }
            try await Task.sleep(nanoseconds:10_000_000)
        }
    }

    private func execute(in dir: URL, _ sql: String) {
        var db: OpaquePointer?
        let code = sqlite3_open_v2(dir.appendingPathComponent("import-library.db").path,&db,SQLITE_OPEN_READWRITE,nil)
        defer { sqlite3_close(db) }
        XCTAssertEqual(code,SQLITE_OK)
        XCTAssertEqual(sqlite3_exec(db,sql,nil,nil,nil),SQLITE_OK)
    }

    private func rejectWrites(in dir: URL, table: String) {
        execute(in:dir,"CREATE TRIGGER reject_\(table) BEFORE INSERT ON \(table) BEGIN SELECT RAISE(ABORT,'rejected'); END")
    }

    func testStudySelectsBeforeShowingAndRejectedWritesKeepTheVisibleAnswer() async throws {
        let dir = try directory()
        let importer = DeckImporter(dir:dir)
        let file = dir.appendingPathComponent("words.tsv")
        try "город\tgrad".write(to:file,atomically:true,encoding:.utf8)
        let doc = try ImportDocument(file:file)
        let profiles = try XCTUnwrap(Bundle.main.url(forResource:"anki-languages",withExtension:"json"))
        let preview = try importer.review(doc,mappings:doc.defaults,sections:Set(doc.sections.keys),profiles:profiles,family:nil)
        let publication = try importer.save(preview,name:"Test",learned:"ru",translation:"sr",family:"f",revision:0,job:"j",impact:nil)
        _ = try importer.save(preview,name:"French",learned:"fr",translation:"en",family:"private",revision:1,job:"j2",impact:nil)
        LockDeck.loadTables()
        let store = Store(dir:dir)
        store.switchDeck("ru-sr")
        let initial = Repo(store:store,words:[])
        XCTAssertTrue(initial.setCategories(["L1"],order:initial.prefs.order))
        store.switchDeck("sr-ru")
        let model = AppModel(studyStore:store)
        model.repo.store.reload()
        model.choosePair("sr-ru")
        var privateReady = false
        model.switchDeck("pair.fr.en",then:{ privateReady = true })
        try await waitUntil { privateReady }
        func routes() throws -> [String:String] {
            let data = try Data(contentsOf:dir.appendingPathComponent("prefs.json"))
            let values = try XCTUnwrap(JSONSerialization.jsonObject(with:data) as? [String:Any])
            let keys = ["deck","lastBuiltin","learnedTag","translationTag","translationFor.ru"]
            return values.filter { keys.contains($0.key) }.compactMapValues { $0 as? String }
        }
        let before = try routes()
        var studies = 0, failures = 0
        rejectWrites(in:dir,table:"selections")
        model.studyImported("ru","sr",sections:publication.sections,failed:{ failures += 1 }) { studies += 1 }
        try await waitUntil { failures == 1 }
        XCTAssertEqual(studies,0)
        XCTAssertEqual(model.repo.store.deck.id,"pair.fr.en")
        XCTAssertEqual(try routes(),before)
        XCTAssertEqual(try routes()["deck"],"sr-ru")
        model.repo.store.reload()
        execute(in:dir,"DROP TRIGGER reject_selections")
        model.libraryWriteFailed = false
        model.studyImported("ru","sr",sections:publication.sections) { studies += 1 }
        let duplicate = expectation(description:"duplicate study")
        duplicate.isInverted = true
        model.studyImported("ru","sr",sections:publication.sections) { duplicate.fulfill() }
        try await waitUntil { studies == 1 }
        await fulfillment(of:[duplicate],timeout:0.3)
        let card = try XCTUnwrap(model.repo.current())
        XCTAssertTrue(card.imported)
        XCTAssertEqual(model.repo.prefs.cardCount,1)
        XCTAssertEqual(model.repo.progress(card).seen,1)
        XCTAssertTrue(model.repo.words.contains { !$0.imported })
        XCTAssertTrue(model.repo.words.filter { !$0.imported }.allSatisfy { model.repo.progress($0).seen == 0 })

        model.answer(Mark.dontKnow,learned:false)
        XCTAssertEqual(model.showing?.answered,Mark.dontKnow)
        let previous = model.repo.progress(card)
        rejectWrites(in:dir,table:"progress")
        model.answer(Mark.known,learned:true)
        XCTAssertEqual(model.showing?.answered,Mark.dontKnow)
        XCTAssertEqual(model.showing?.key,card.key)
        XCTAssertFalse(model.learnedToast)
        XCTAssertTrue(model.libraryWriteFailed)
        let reader = Repo(store:Store(dir:dir),words:[])
        XCTAssertEqual(reader.prefs.currentKey,card.key)
        XCTAssertEqual(reader.progress(card),previous)
        XCTAssertEqual(reader.answerOf(card),Mark.dontKnow)

        rejectWrites(in:dir,table:"selections")
        model.studyImported("ru","sr",sections:publication.sections) { studies += 1 }
        XCTAssertEqual(studies,1)
        XCTAssertEqual(model.showing?.answered,Mark.dontKnow)
        XCTAssertEqual(model.repo.prefs.cardCount,1)
    }

    func testRestoringTheSameShowingClearsItsAnswer() async throws {
        LockDeck.loadTables()
        let dir = try directory(), importer = DeckImporter(dir:dir)
        let file = dir.appendingPathComponent("words.tsv")
        try "pain\tbread".write(to:file,atomically:true,encoding:.utf8)
        let doc = try ImportDocument(file:file)
        let profiles = try XCTUnwrap(Bundle.main.url(forResource:"anki-languages",withExtension:"json"))
        let preview = try importer.review(doc,mappings:doc.defaults,sections:Set(doc.sections.keys),profiles:profiles,family:nil)
        let pub = try importer.save(preview,name:"French",learned:"fr",translation:"en",family:"f",revision:0,job:"j",impact:nil)
        let store = Store(dir:dir)
        store.switchDeck("sr-ru")
        let model = AppModel(studyStore:store)
        XCTAssertTrue(Decks.available.contains { $0.target == "fr" && $0.native == "en" })
        model.choosePair("sr-ru")
        var started = false
        model.studyImported("fr","en",sections:pub.sections) { started = true }
        try await waitUntil { started }
        let id = try XCTUnwrap(model.showing?.id)
        // Restore selects the first card and advances this saved clock to one.
        model.repo.prefs.cardCount -= 1
        let image = try LibraryBackup.read(LibraryBackup.export(dir))
        model.repo.prefs.cardCount += 1
        model.answer(Mark.known,learned:false)
        XCTAssertEqual(model.showing?.answered,Mark.known)
        try LibraryBackup.restore(image,into:dir)
        model.libraryRestored()
        XCTAssertEqual(model.showing?.id,id)
        XCTAssertNil(model.showing?.answered)
        XCTAssertEqual(model.showing?.revealed,false)
    }

    func testChangingThePairOfASubsetCreatesThePreviewedFamily() async throws {
        let dir = try directory(), session = DeckImportSession(dir:dir)
        let file = dir.appendingPathComponent("example.tsv")
        try "#guid column:1\n#deck column:2\ng\tA\tHaus\thouse\ng\tB\tHaus\thouse".write(to:file,atomically:true,encoding:.utf8)
        session.start(nil)
        try await waitUntil { !session.busy }
        session.receive(file)
        try await waitUntil { !session.busy }
        try await session.preview()
        session.learned = "de"; session.translation = "en"
        session.save { _ in }
        try await waitUntil { !session.busy }
        let old = try XCTUnwrap(session.families.first)
        try await session.choose(old)
        session.receive(file)
        try await waitUntil { !session.busy }
        session.selected = ["A"]
        try await session.preview()
        session.learned = "fr"
        let review = try XCTUnwrap(session.review)
        let counts = session.previewCounts(review)
        XCTAssertEqual([counts.added,counts.changed,counts.unchanged,counts.retained],[1,0,0,0])
        var created: DeckPublication?
        session.save { created = $0 }
        try await waitUntil { !session.busy }
        XCTAssertNotEqual(try XCTUnwrap(created).family,old.id)
        XCTAssertEqual(session.families.count,2)
    }

    func testBackLeavesAnOpenDeckWhenTheLibraryCannotBeRead() async throws {
        let dir = try directory(), db = DeckImporter(dir:dir), file = dir.appendingPathComponent("words.tsv")
        try "chat\tcat".write(to:file,atomically:true,encoding:.utf8)
        var broken = false
        let session = DeckImportSession(dir:dir,catalogue:{
            if broken { throw IntakeFailure.read }
            return try db.catalogue()
        })
        session.start(nil)
        try await waitUntil { !session.busy }
        session.receive(file)
        try await waitUntil { !session.busy }
        try await session.preview()
        session.learned = "fr"; session.translation = "en"
        session.save { _ in }
        try await waitUntil { !session.busy }
        session.open(try XCTUnwrap(session.families.first))
        XCTAssertTrue(session.back(),"no step while the deck is read")
        try await waitUntil { !session.busy }
        XCTAssertNotNil(session.editing)
        broken = true
        XCTAssertTrue(session.back())
        XCTAssertTrue(session.back(),"a second press at once leaves nothing")
        try await waitUntil { !session.busy }
        XCTAssertNil(session.editing)
        XCTAssertFalse(session.message.isEmpty)
        XCTAssertFalse(session.back())
    }

    func testBackClosesAFormBeforeItDropsAFileThatCouldNotBeRead() async throws {
        let dir = try directory(), file = dir.appendingPathComponent("one.txt"), session = DeckImportSession(dir:dir)
        try "chat\nchien\n".write(to:file,atomically:true,encoding:.utf8)
        session.start(nil)
        try await waitUntil { !session.busy }
        session.receive(file)
        try await waitUntil { !session.busy }
        XCTAssertNil(session.document)
        XCTAssertTrue(session.textFile)
        session.openForm(.offer(link:"",LanguagePair(learned:"fr",translation:"en")))
        XCTAssertTrue(session.back())
        XCTAssertNil(session.form)
        XCTAssertTrue(session.textFile)
        XCTAssertTrue(session.back())
        XCTAssertNil(session.job)
    }

    func testTheExercisesFollowAnUpdateOfTheirDeck() async throws {
        let dir = try directory(), importer = DeckImporter(dir:dir)
        let profiles = try XCTUnwrap(Bundle.main.url(forResource:"anki-languages",withExtension:"json"))
        func save(_ text: String, revision: Int) throws {
            let file = dir.appendingPathComponent("words\(revision).tsv")
            try ("#guid column:1\n#columns:GUID\tWord\tMeaning\n" + text).write(to:file,atomically:true,encoding:.utf8)
            let doc = try ImportDocument(file:file)
            let review = try importer.review(doc,mappings:doc.defaults,sections:Set(doc.sections.keys),profiles:profiles,family:nil)
            _ = try importer.save(review,name:"Test",learned:"sr",translation:"ru",family:"f",revision:revision,job:"j\(revision)",impact:nil)
        }
        try save("a\tkuća\tдом\nb\tprozor\tокно",revision:0)
        LockDeck.loadTables()
        let store = Store(dir:dir)
        store.switchDeck("sr-ru")
        let model = AppModel(studyStore:store), repo = model.repo
        func asked() async -> Set<String> {
            var run = SchoolExercises.Run(await model.drillDecks.deck("f",model),.spelling,seed:1), out = Set<String>()
            while let q = run.question { out.insert(q.prompt); run.next() }
            return out
        }
        let before = await asked()
        XCTAssertEqual(before,["дом","окно"])
        try save("a\tkuća\tдом\nb\tprozor\tокошко\nc\tmačka\tкошка",revision:1)
        model.importedDecksChanged()
        XCTAssertTrue(model.repo === repo,"the repository is the same object")
        let after = await asked()
        XCTAssertEqual(after,["дом","окошко","кошка"])
        try save("a\tkuća\tздание\nb\tprozor\tокошко\nc\tmačka\tкошка",revision:2)
        model.importedDecksChanged()
        let corrected = await asked()
        XCTAssertEqual(corrected,["здание","окошко","кошка"],"the same cards, one translation changed")
    }

    func testAnUnsavedListIsReadByTheNextSessionUntilItIsSaved() async throws {
        let dir = try directory(), deck = try XCTUnwrap(Decks.available.first { $0.target == "sr" && $0.native == "ru" })
        let pair = deck.pair
        let first = DeckImportSession(dir:dir)
        first.openList(pair)
        first.draft.name = "Черновик"
        first.draft.text = "kuća – дом"
        first.addWords([],lang:"sr")
        first.draft.text = "molim – прошу"
        first.keepDraft()
        let next = DeckImportSession(dir:dir)
        next.openList(pair)
        XCTAssertEqual([next.draft.name,next.draft.text],["Черновик","molim – прошу"])
        XCTAssertEqual(next.draft.rows.map(\.row),first.draft.rows.map(\.row))
        XCTAssertEqual(next.draft.rows.map(\.text),["дом"])
        next.saveList([],deck:deck) {}
        try await waitUntil { !next.busy }
        XCTAssertNotNil(next.savedList)
        next.keepDraft()
        let last = DeckImportSession(dir:dir)
        last.openList(pair)
        XCTAssertFalse(last.draft.unsaved)
    }

    func testAFailureOfTheDeckOffersAMailAndAFailureAfterSavingDoesNot() async throws {
        let dir = try directory()
        let broken = dir.appendingPathComponent("Spanish & Co.apkg"), good = dir.appendingPathComponent("words.tsv")
        try "PK broken".write(to:broken,atomically:true,encoding:.utf8)
        try "chat\tcat".write(to:good,atomically:true,encoding:.utf8)
        let db = DeckImporter(dir:dir)
        var saved = false
        let session = DeckImportSession(dir:dir,catalogue:{
            if saved { throw IntakeFailure.read }
            return try db.catalogue()
        })
        session.start(nil)
        try await waitUntil { !session.busy }
        session.receive(broken)
        try await waitUntil { !session.busy }
        let draft = try XCTUnwrap(session.mail)
        XCTAssertTrue(draft.hasPrefix(t("Файл: %s","Spanish & Co.apkg, 1 KB") + "\n" + t("Вставьте ссылку на колоду, если она есть:") + "\n\n" + t("Диагностика:") + "\nstep: read\nerror: invalidArchive\napp: "),draft)
        XCTAssertTrue(draft.contains("\nsystem: ios, iOS ") && draft.hasSuffix("\nformat: apkg"),draft)
        session.receive(good)
        try await waitUntil { !session.busy }
        XCTAssertNotNil(session.document)
        XCTAssertNil(session.mail)
        try await session.preview()
        session.learned = "fr"; session.translation = "en"
        saved = true
        session.save { _ in }
        try await waitUntil { !session.busy }
        XCTAssertTrue(session.message.contains(t("Изменения сохранены")))
        XCTAssertNil(session.mail)
    }

    func testManualScanAfterAnEmptyClaimChecksAgain() async throws {
        let dir = try directory()
        let scan = DeckInboxScan()
        var gate: CheckedContinuation<DeckJob?,Never>?
        var reads = 0
        var claimed: DeckJob?
        let active = Task {
            try await scan.run(claim:{
                reads += 1
                if reads == 1 { return await withCheckedContinuation { gate = $0 } }
                return try DeckJob.acquire(base:dir,create:false)
            }) { claimed = $0 }
        }
        try await waitUntil { gate != nil }
        _ = try DeckJob.stage(base:dir) { try $0.stage(link:"https://example.invalid/late") }
        try await scan.run(claim:{ XCTFail("overlapping scan"); return nil }) { _ in XCTFail("early presentation") }
        gate?.resume(returning:nil)
        try await active.value
        XCTAssertEqual(reads,2)
        XCTAssertEqual(claimed?.link,"https://example.invalid/late")
    }

    func testHostDeadlineReturnsWhileAReadIsBlocked() async throws {
        let release = DispatchSemaphore(value:0)
        defer { release.signal() }
        let start = ProcessInfo.processInfo.systemUptime
        do {
            _ = try await documentWorker(timeout:0.15) { _ -> Bool in
                _ = release.wait(timeout:.now() + 4)
                return true
            }
            XCTFail("blocked provider completed")
        } catch { XCTAssertEqual(error as? IntakeFailure,.read) }
        XCTAssertLessThan(ProcessInfo.processInfo.systemUptime-start,2)
    }

    func testResumingAnOpenedLinkExplainsHowToRetry() async throws {
        let dir = try directory()
        let pending = try DeckJob.stage(base:dir) { job in
            try job.stage(link:"https://example.invalid/words.apkg")
            try Data().write(to:job.dir.appendingPathComponent("opened"))
        }
        let session = DeckImportSession(dir:dir)
        session.start(pending)
        try await waitUntil { !session.busy }
        XCTAssertTrue(session.awaitingRecovery)
        session.recover()
        try await waitUntil { !session.busy }
        XCTAssertEqual(session.link,"https://example.invalid/words.apkg")
        XCTAssertEqual(session.message,t("Загрузка не завершена. Проверьте ссылку и нажмите «Скачать и проверить» ещё раз."))
    }

    func testAbandonedPickerRequiresANewChoiceAndCancelRetiresIt() async throws {
        let dir = try directory()
        let pending = try DeckJob.stage(base:dir) { try Data().write(to:$0.dir.appendingPathComponent("picker")) }
        let session = DeckImportSession(dir:dir)
        session.start(pending)
        try await waitUntil { !session.busy }
        XCTAssertFalse(session.awaitingRecovery)
        XCTAssertEqual(session.message,t("Выберите файл APKG, CSV, TSV или TXT"))
        var opened = false
        session.preparePicker { opened = true }
        try await waitUntil { !session.busy }
        XCTAssertTrue(opened)
        let replacement = try XCTUnwrap(session.job)
        XCTAssertNotEqual(replacement.id,pending.id)
        session.cancelPicker()
        XCTAssertFalse(FileManager.default.fileExists(atPath:pending.dir.path))
        XCTAssertFalse(FileManager.default.fileExists(atPath:replacement.dir.path))
        XCTAssertNil(try DeckJob.acquire(base:dir,create:false))
    }

    func testPickerResultDuringStartupAndFailedRereadAfterCommit() async throws {
        let dir = try directory(), db = DeckImporter(dir:dir)
        let picked = dir.appendingPathComponent("picked.tsv")
        try "chat\tcat".write(to:picked,atomically:true,encoding:.utf8)
        let pending = try DeckJob.stage(base:dir) { try Data().write(to:$0.dir.appendingPathComponent("picker")) }
        var gate: CheckedContinuation<Void,Never>?
        var reads = 0
        let session = DeckImportSession(dir:dir,catalogue:{
            reads += 1
            if reads > 1 { throw IntakeFailure.read }
            await withCheckedContinuation { gate = $0 }
            return try db.catalogue()
        })
        session.start(pending)
        try await waitUntil { gate != nil }
        session.receive(picked)
        gate?.resume()
        try await waitUntil { !session.busy }
        XCTAssertNotNil(session.document)
        try await session.preview()
        session.learned = "fr"; session.translation = "en"
        var published: DeckPublication?
        session.save { published = $0 }
        try await waitUntil { !session.busy }
        XCTAssertEqual(published?.pair.learned,"fr")
        XCTAssertEqual(published?.sections.count,1)
        XCTAssertTrue(session.message.contains(t("Изменения сохранены")))
        XCTAssertEqual(try db.catalogue().revision,1)
        XCTAssertNil(session.review)
    }

    func testCancelDuringPastedLinkHandoffRemovesTheStagedAddress() async throws {
        let dir = try directory()
        var staged: DeckJob?, handoff: CheckedContinuation<Void,Never>?
        let session = DeckImportSession(dir:dir,stageLink:{ base,target,address in
            let job = try await DeckImportSession.stageAddress(base,target,address)
            staged = job
            await withCheckedContinuation { handoff = $0 }
            return job
        },download:{ _ in XCTFail("Cancelled link reached the downloader") })
        session.link = "https://example.invalid/cards?secret=private"
        session.acquire(file:nil)
        try await waitUntil { handoff != nil }
        session.cancel()
        handoff?.resume()
        try await waitUntil { !session.busy }
        XCTAssertNil(session.job)
        XCTAssertEqual(session.link,"")
        let job = try XCTUnwrap(staged)
        XCTAssertFalse(FileManager.default.fileExists(atPath:job.dir.path))
        XCTAssertNil(try DeckJob.acquire(base:dir,create:false))
    }

    func testAFullDiskIsNamedAndAnotherFailureToKeepTheLinkOffersAMail() async throws {
        let dir = try directory()
        var failure = CocoaError.Code.fileWriteOutOfSpace
        let session = DeckImportSession(dir:dir,stageLink:{ _,_,_ in throw CocoaError(failure) })
        session.start(nil)
        try await waitUntil { !session.busy }
        session.link = "https://example.invalid/deck.apkg?key=private"
        session.acquire(file:nil)
        try await waitUntil { !session.busy }
        XCTAssertEqual(session.message,t("Недостаточно места. Освободите место и повторите импорт."))
        XCTAssertNil(session.mail)
        failure = .fileWriteNoPermission
        session.acquire(file:nil)
        try await waitUntil { !session.busy }
        let draft = try XCTUnwrap(session.mail)
        XCTAssertTrue(draft.hasPrefix(t("Файл: %s","deck.apkg") + "\n" + t("Ссылка на колоду: %s","https://example.invalid/deck.apkg?key=private") + "\n"),draft)
        XCTAssertTrue(draft.contains("\nstep: download\nerror: NSCocoaErrorDomain 513\n"),draft)
        session.link = "http://example.invalid/deck.apkg"
        session.acquire(file:nil)
        try await waitUntil { !session.busy }
        XCTAssertNil(session.mail,"A bad link is for the user to mend")
    }

    func testSharedURLWaitsAndExplicitCancelRetiresTheJob() async throws {
        let dir = try directory()
        let pending = try DeckJob.stage(base:dir) { try $0.stage(link:"https://example.invalid/deck?key=private") }
        var calls = 0
        let session = DeckImportSession(dir:dir,download:{ _ in
            calls += 1
            if calls == 1 { throw URLError(.networkConnectionLost) }
            try await Task.sleep(nanoseconds:30_000_000_000)
        })
        session.start(pending)
        try await waitUntil { !session.busy }
        XCTAssertEqual(calls,0)
        session.acquire(file:nil)
        try await waitUntil { !session.busy }
        XCTAssertEqual(calls,1)
        XCTAssertNotNil(pending.link)
        let draft = try XCTUnwrap(session.mail)
        XCTAssertTrue(draft.hasPrefix(t("Файл: %s","deck") + "\n" + t("Ссылка на колоду: %s","https://example.invalid/deck?key=private") + "\n"),draft)
        XCTAssertTrue(draft.contains("\nstep: download\nerror: network\n"),draft)
        session.acquire(file:nil)
        try await waitUntil { calls == 2 }
        session.cancel()
        try await waitUntil { !session.busy }
        XCTAssertNil(session.job)
        XCTAssertNil(session.mail,"A cancelled import is no failure")
        XCTAssertEqual(session.link,"")
        XCTAssertFalse(FileManager.default.fileExists(atPath:pending.dir.path))
    }
}
