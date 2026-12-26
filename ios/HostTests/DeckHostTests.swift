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
        let preview = try importer.review(doc,mappings:doc.defaults,sections:Set(doc.sections.keys),profiles:profiles)
        let publication = try importer.save(preview,name:"Test",learned:"ru",translation:"sr",family:"f",job:"j")
        _ = try importer.save(preview,name:"French",learned:"fr",translation:"en",family:"private",job:"j2")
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
        let preview = try importer.review(doc,mappings:doc.defaults,sections:Set(doc.sections.keys),profiles:profiles)
        let pub = try importer.save(preview,name:"French",learned:"fr",translation:"en",family:"f",job:"j")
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

    // A session with the list in it saved as a deck, which is then open.
    private func opened(_ session: DeckImportSession, _ words: String = "kuća – дом\nprozor – окно") async throws -> OpenDeck {
        session.start(nil)
        try await waitUntil { !session.busy }
        session.openList(LanguagePair(learned:"sr",translation:"ru"))
        session.draft.name = "К пятнице"; session.draft.text = words
        session.saveList([])
        try await waitUntil { !session.busy }
        XCTAssertEqual(session.view,.deck)
        return try XCTUnwrap(session.deck)
    }
    private func edited(_ session: DeckImportSession, _ change: () -> Void) async throws {
        change()
        try await waitUntil { !session.busy }
    }

    func testADeckStaysOpenThroughEachChangeOfItsNameLanguagesAndWords() async throws {
        let session = DeckImportSession(dir:try directory())
        var told = 0
        session.changed = { told += 1 }
        let deck = try await opened(session)
        XCTAssertEqual([deck.words.count,told],[2,1])
        session.rename()
        session.newName = "  "
        session.saveName()
        XCTAssertEqual(session.message,t("Введите название колоды"))
        session.newName = " К субботе "
        try await edited(session) { session.saveName() }
        XCTAssertEqual(session.deck?.family.name,"К субботе")
        XCTAssertNil(session.newName)
        try await edited(session) { session.setLanguage(.from,"en") }
        XCTAssertEqual(session.deck?.pair,LanguagePair(learned:"sr",translation:"en"))
        try await edited(session) { session.setLanguage(.learn,"en") }
        XCTAssertEqual(session.deck?.pair,LanguagePair(learned:"en",translation:"sr"),"the language of the other side trades places")
        session.openWord(deck.words[0])
        XCTAssertFalse(session.unsaved)
        session.edit?.meaning = "дом; здание"
        XCTAssertTrue(session.unsaved)
        try await edited(session) { session.saveWord() }
        XCTAssertEqual(session.deck?.words.map(\.meaning),["дом; здание","окно"])
        XCTAssertEqual(session.message,t("Изменения сохранены"))
        XCTAssertNil(session.edit)
        session.openWord(deck.words[0])
        session.edit?.word = " "
        try await edited(session) { session.saveWord() }
        XCTAssertEqual(session.message,t("Впишите и слово, и перевод"))
        XCTAssertEqual(session.edit?.word," ","what was typed stays")
        try await edited(session) { session.removeWord() }
        XCTAssertEqual(session.deck?.words.map(\.word),["prozor"])
        session.openWord(deck.words[1])
        try await edited(session) { session.askRemoval { _,_ in XCTFail("the last word is not asked about") } }
        XCTAssertEqual(session.message,DeckImportSession.error(AnkiError("lastWord")))
        XCTAssertEqual(session.view,.deck)
        XCTAssertEqual(told,6)
    }

    func testAChangeMadeMeanwhileIsShownInsteadOfBeingOverwritten() async throws {
        let dir = try directory(), session = DeckImportSession(dir:dir), db = DeckImporter(dir:dir)
        let deck = try await opened(session)
        try db.rename(deck.family.id,name:"Чужое",revision:db.catalogue().revision)
        session.openWord(deck.words[0])
        session.edit?.word = "dom"
        try await edited(session) { session.saveWord() }
        XCTAssertEqual(session.message,t("Колода изменилась. Откройте её снова."))
        XCTAssertEqual(session.deck?.family.name,"Чужое")
        XCTAssertEqual(session.edit?.word,"dom","what was typed stays")
        try await edited(session) { session.saveWord() }
        XCTAssertEqual(session.deck?.words.first?.word,"dom")
    }

    func testWordsAreAddedToADeckFromADraftOfItsOwn() async throws {
        let dir = try directory(), session = DeckImportSession(dir:dir), pair = LanguagePair(learned:"sr",translation:"ru")
        let deck = try await opened(session)
        session.openList(pair)
        XCTAssertEqual(session.draft.deck,deck.family.id)
        session.draft.text = "Kuća – жилище\nmačka – кошка"
        session.addWords([])
        XCTAssertEqual(session.draft.rows.map(\.row.word),["mačka"])
        XCTAssertEqual(session.message,t("Уже есть в колоде: %d",1))
        XCTAssertTrue(session.back())
        XCTAssertEqual(session.view,.deck)
        XCTAssertTrue(session.back())
        session.openList(pair)
        XCTAssertFalse(session.draft.unsaved,"a new list does not take the words for a deck")
        XCTAssertTrue(session.back())
        let next = DeckImportSession(dir:dir)
        next.start(nil)
        try await waitUntil { !next.busy }
        next.open(deck.family)
        try await waitUntil { !next.busy }
        next.openList(pair)
        XCTAssertEqual(next.draft.rows.map(\.row.word),["mačka"])
        next.saveList([])
        try await waitUntil { !next.busy }
        XCTAssertEqual(next.message,t("Добавлено слов: %d",1))
        XCTAssertEqual(next.deck?.words.map(\.word),["kuća","prozor","mačka"])
        next.openList(pair)
        XCTAssertFalse(next.draft.unsaved,"the draft went with the words")
    }

    // SwiftUI makes its accessibility elements only for a reader. XCTest is one in a UI test; here the
    // same switch is turned.
    private func turnReaderOn() throws {
        let library = try XCTUnwrap(dlopen("/usr/lib/libAccessibility.dylib",RTLD_NOW))
        let get = unsafeBitCast(try XCTUnwrap(dlsym(library,"_AXSAutomationEnabled")),to:(@convention(c) () -> Int32).self)
        let set = unsafeBitCast(try XCTUnwrap(dlsym(library,"_AXSSetAutomationEnabled")),to:(@convention(c) (Int32) -> Void).self)
        let before = get()
        set(1)
        addTeardownBlock { set(before) }
        XCTAssertNotEqual(get(),0)
    }

    // The identifiers a reader comes to: nothing in a hidden view, and the elements a view names
    // instead of its subviews. A list may name elements that stand for its cells: both count.
    private func read(_ window: UIWindow) -> Set<String> {
        let name = NSSelectorFromString("accessibilityIdentifier")
        var ids = Set<String>(), seen = [ObjectIdentifier:NSObject]()
        func walk(_ object: NSObject) {
            guard !object.accessibilityElementsHidden, seen.updateValue(object,forKey:ObjectIdentifier(object)) == nil else { return }
            let view = object as? UIView
            if view?.isHidden == true { return }
            if object.responds(to:name), let id = object.perform(name)?.takeUnretainedValue() as? String { ids.insert(id) }
            let count = object.accessibilityElementCount()
            var named = (object.accessibilityElements ?? []).compactMap { $0 as? NSObject }
            if named.isEmpty && count > 0 && count != NSNotFound {
                named = (0..<count).compactMap { object.accessibilityElement(at:$0) as? NSObject }
            }
            named.forEach(walk)
            if named.isEmpty || view is UICollectionView { view?.subviews.forEach(walk) }
        }
        walk(window)
        return ids
    }
    private func lists(_ view: UIView) -> [UICollectionView] {
        ((view as? UICollectionView).map { [$0] } ?? []) + view.subviews.flatMap(lists)
    }

    // A UI test cannot tell: XCTest lists elements VoiceOver does not come to.
    func testAFormUnderAnotherViewIsHiddenFromVoiceOverAndComesBack() async throws {
        try turnReaderOn()
        let model = try serbian(), session = DeckImportSession(dir:try directory())
        _ = try await opened(session)
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene:scene)
        window.rootViewController = UIHostingController(rootView:DeckImportScreen(session:session,pending:nil,model:model,router:Router(),columns:{ _ in }))
        window.isHidden = false
        defer { window.isHidden = true }
        func comesTo(_ id: String) async {
            do { try await waitUntil { read(window).contains(id) } }
            catch { XCTFail("no \(id) among \(read(window).sorted())") }
        }
        func check(_ kept: String, _ over: String, cover: () throws -> Void) async throws {
            await comesTo(kept)
            XCTAssertEqual(lists(window).count,1)
            let list = try XCTUnwrap(lists(window).first)
            XCTAssertFalse(list.accessibilityElementsHidden)
            try cover()
            await comesTo(over)
            XCTAssertNotNil(list.window,"\(kept): the form stays in place")
            XCTAssertTrue(list.accessibilityElementsHidden,"\(kept): the list was not told that it is covered")
            XCTAssertFalse(read(window).contains(kept),"\(kept) is read under \(over)")
            XCTAssertTrue(session.back())
            await comesTo(kept)
            XCTAssertFalse(list.accessibilityElementsHidden,"\(kept): the list stays hidden")
            XCTAssertFalse(read(window).contains(over))
        }
        try await check("deckTitle","listDeck") { session.openList(LanguagePair(learned:"sr",translation:"ru")) }

        XCTAssertTrue(session.back())
        // The screen gives the session the site of the model as it opens, before this.
        try await waitUntil { session.telemetry != nil }
        let deck: [String:Any] = ["id":"d","learn":"sr","from":"ru","title":"Deck","author":"Ana","licence":NSNull(),"kind":"vocabulary",
                                  "about":["ru":"Слова","sr":"Речи","en":"Words"],"page":"https://ankiweb.net/shared/info/1"]
        let answer = try JSONSerialization.data(withJSONObject:["format":1,"decks":[deck]])
        let copy = Dict.dir.appendingPathComponent("catalogue.json")
        addTeardownBlock { try? FileManager.default.removeItem(at:copy) }
        session.site = { _ in answer }
        try await edited(session) { session.openCatalogue() }
        XCTAssertEqual(session.view,.catalogue)
        try await check("ankiWebFile","problem:other") {
            let first = try XCTUnwrap(session.browsing?.decks.first)
            session.openForm(.flag(first,problem:nil))
        }
    }

    func testADeckDeletedTakesItsDraftAlong() async throws {
        let dir = try directory(), session = DeckImportSession(dir:dir)
        let deck = try await opened(session)
        session.openList(deck.pair)
        session.draft.text = "mačka – кошка"
        session.keepTexts()
        XCTAssertNotNil(ListDrafts(base:dir).read(deck.pair,deck:deck.family.id))
        XCTAssertTrue(session.back())
        var counts: DeckImpact?
        try await edited(session) { session.askDeletion { counts = $0 } }
        let shown = try XCTUnwrap(counts)
        XCTAssertEqual([shown.cards,shown.stars,shown.studied],[2,0,0])
        try await edited(session) { session.delete(shown) }
        XCTAssertEqual(session.view,.decks)
        XCTAssertTrue(session.families.isEmpty)
        XCTAssertNil(ListDrafts(base:dir).read(deck.pair,deck:deck.family.id))
        session.keepTexts()
        XCTAssertNil(ListDrafts(base:dir).read(deck.pair,deck:deck.family.id),"nor is it written again")
    }

    func testACorrectionUnderWayIsOnScreenAgainInTheNextSession() async throws {
        let dir = try directory(), session = DeckImportSession(dir:dir)
        let deck = try await opened(session)
        session.query = "окн"
        XCTAssertEqual(session.found.map(\.word),["prozor"])
        session.openWord(deck.words[1])
        session.edit?.meaning = "окошко"
        session.keepTexts()
        let next = DeckImportSession(dir:dir)
        next.start(nil)
        try await waitUntil { !next.busy }
        XCTAssertEqual(next.view,.deck)
        XCTAssertEqual([next.query,next.edit?.meaning],["окн","окошко"])
        XCTAssertTrue(next.unsaved)
        next.endEdit()
        next.keepTexts()
        let last = DeckImportSession(dir:dir)
        last.start(nil)
        try await waitUntil { !last.busy }
        XCTAssertEqual(last.view,.decks,"nothing is left to go back to")
    }

    func testWhatIsTypedWhileASaveRunsStays() async throws {
        let session = DeckImportSession(dir:try directory())
        let deck = try await opened(session)
        session.openWord(deck.words[0])
        session.edit?.word = "dom"
        try await edited(session) { session.saveWord(); session.edit?.word = "domovi" }
        XCTAssertEqual(session.deck?.words.first?.word,"dom")
        XCTAssertEqual(session.edit?.word,"domovi")
        XCTAssertTrue(session.unsaved)
        try await edited(session) { session.saveWord() }
        XCTAssertEqual(session.deck?.words.first?.word,"domovi")
        XCTAssertNil(session.edit)
        session.rename()
        session.newName = "К субботе"
        try await edited(session) { session.saveName(); session.newName = "К субботе 2" }
        XCTAssertEqual(session.deck?.family.name,"К субботе")
        XCTAssertEqual(session.newName,"К субботе 2")
    }

    func testTextThatCouldNotBeShownYetIsNotDeleted() async throws {
        let dir = try directory(), session = DeckImportSession(dir:dir), db = DeckImporter(dir:dir)
        let deck = try await opened(session)
        session.openWord(deck.words[0])
        session.edit?.word = "dom"
        session.keepTexts()
        var reads = 0
        let failing = DeckImportSession(dir:dir,catalogue:{
            reads += 1
            if reads > 1 { throw AnkiError("staleRevision") }
            return try db.catalogue()
        })
        failing.start(nil)
        try await waitUntil { !failing.busy }
        XCTAssertEqual(reads,2)
        XCTAssertNil(failing.edit)
        failing.keepTexts()
        let next = DeckImportSession(dir:dir)
        next.start(nil)
        try await waitUntil { !next.busy }
        XCTAssertEqual(next.edit?.word,"dom")
    }

    // A message stands over a deck or over none, and a file that came first does not lose it.
    func testAMessageNotSentIsOnScreenAgainInTheNextSession() async throws {
        let dir = try directory(), session = DeckImportSession(dir:dir), offer = CatalogueForm.offer(link:"",LanguagePair(learned:"fr",translation:"en"))
        let deck = try await opened(session)
        func reopened(_ pending: DeckJob? = nil) async throws -> DeckImportSession {
            let next = DeckImportSession(dir:dir)
            next.start(pending)
            try await waitUntil { !next.busy }
            return next
        }
        session.openForm(offer)
        XCTAssertFalse(session.unsent)
        session.keepTexts()
        let untouched = try await reopened()
        XCTAssertNil(untouched.form)
        session.filled.fields.comment = "Моя"
        XCTAssertTrue(session.unsent)
        session.keepTexts()

        let file = try DeckJob.stage(base:dir) { try $0.stage(link:"https://example.com/deck.apkg") }
        let busy = try await reopened(file)
        XCTAssertNil(busy.form)
        busy.keepTexts()
        busy.close()

        let next = try await reopened()
        XCTAssertEqual(next.view,.form)
        XCTAssertEqual(next.form,offer)
        XCTAssertEqual(next.filled.fields.comment,"Моя")
        XCTAssertTrue(next.unsent)
        XCTAssertTrue(next.back())
        XCTAssertEqual(next.deck?.family.id,deck.family.id)
        XCTAssertFalse(next.unsent)
        next.keepTexts()
        let last = try await reopened()
        XCTAssertNil(last.form)
    }

    func testAChangeIsToldEvenIfTheDecksCannotBeReadAfterIt() async throws {
        let dir = try directory(), db = DeckImporter(dir:dir)
        var broken = false
        let session = DeckImportSession(dir:dir,catalogue:{
            if broken { throw IntakeFailure.read }
            return try db.catalogue()
        })
        _ = try await opened(session)
        session.changed = { broken = true }
        try await edited(session) { session.setLanguage(.from,"en") }
        XCTAssertEqual(session.view,.decks)
        XCTAssertFalse(session.loaded)
        XCTAssertTrue(session.message.hasPrefix(t("Изменения сохранены")) && session.message != t("Изменения сохранены"),session.message)
        broken = false
        try await edited(session) { session.reload() }
        XCTAssertTrue(session.loaded)
        XCTAssertEqual(session.families.map(\.translation),["en"])
        session.open(session.families[0])
        XCTAssertTrue(session.back(),"no step while the deck is read")
        try await waitUntil { !session.busy }
        XCTAssertEqual(session.view,.deck)
        XCTAssertTrue(session.back())
        XCTAssertEqual(session.view,.decks)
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
        XCTAssertTrue(session.unread)
        XCTAssertTrue(session.back())
        XCTAssertNil(session.job)
    }

    func testTheExercisesFollowTheChangesOfTheirDeck() async throws {
        let dir = try directory(), importer = DeckImporter(dir:dir)
        func rows(_ text: String) -> [SchoolList.Row] { SchoolList.rowsOf(SchoolList.splitWords(text,"sr"),[:],"sr") }
        let id = try importer.saveList(rows("kuća – дом\nprozor – окно"),name:"Test",pair:LanguagePair(learned:"sr",translation:"ru"))
        let words = try importer.words(id)
        LockDeck.loadTables()
        let store = Store(dir:dir)
        store.switchDeck("sr-ru")
        let model = AppModel(studyStore:store), repo = model.repo
        func asked() async -> Set<String> {
            var run = SchoolExercises.Run(await model.drillDecks.deck(id,model),.spelling,seed:1), out = Set<String>()
            while let q = run.question { out.insert(q.prompt); run.next() }
            return out
        }
        let before = await asked()
        XCTAssertEqual(before,["дом","окно"])
        _ = try importer.revise(id,DeckEdits(changed:[.init(id:words[1].id,meaning:"окошко")],added:rows("mačka – кошка")),revision:1)
        model.importedDecksChanged()
        XCTAssertTrue(model.repo === repo,"the repository is the same object")
        let after = await asked()
        XCTAssertEqual(after,["дом","окошко","кошка"])
        _ = try importer.revise(id,DeckEdits(changed:[.init(id:words[0].id,meaning:"здание")]),revision:2)
        model.importedDecksChanged()
        let corrected = await asked()
        XCTAssertEqual(corrected,["здание","окошко","кошка"],"the same cards, one translation changed")
    }

    func testAnUnsavedListIsReadByTheNextSessionUntilItIsSaved() async throws {
        let dir = try directory(), pair = LanguagePair(learned:"sr",translation:"ru")
        let first = DeckImportSession(dir:dir)
        first.openList(pair)
        first.draft.name = "Черновик"
        first.draft.text = "kuća – дом"
        first.addWords([])
        first.draft.text = "molim – прошу"
        first.keepTexts()
        let next = DeckImportSession(dir:dir)
        next.openList(pair)
        XCTAssertEqual([next.draft.name,next.draft.text],["Черновик","molim – прошу"])
        XCTAssertEqual(next.draft.rows.map(\.row),first.draft.rows.map(\.row))
        XCTAssertEqual(next.draft.rows.map(\.text),["дом"])
        next.saveList([])
        try await waitUntil { !next.busy }
        XCTAssertEqual(next.deck?.family.name,"Черновик")
        next.keepTexts()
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
        session.save()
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
        XCTAssertNotNil(session.unfinished)
        XCTAssertEqual(session.view,.decks)
        session.recover()
        try await waitUntil { !session.busy }
        XCTAssertEqual(session.view,.file)
        XCTAssertEqual(session.link,"https://example.invalid/words.apkg")
        XCTAssertEqual(session.message,t("Загрузка не завершена. Проверьте ссылку и нажмите «Скачать и проверить» ещё раз."))
        XCTAssertTrue(session.back())
        XCTAssertEqual(session.unfinished?.id,pending.id,"it waits in the first view again")
        XCTAssertNil(session.job)
        session.openFile()
        XCTAssertEqual(session.link,"")
        session.preparePicker {}
        try await waitUntil { !session.busy }
        session.cancelPicker()
        XCTAssertTrue(FileManager.default.fileExists(atPath:pending.dir.path),"another import leaves it alone")
        session.dropUnfinished()
        XCTAssertFalse(FileManager.default.fileExists(atPath:pending.dir.path))
    }

    func testAbandonedPickerRequiresANewChoiceAndCancelRetiresIt() async throws {
        let dir = try directory()
        let pending = try DeckJob.stage(base:dir) { try Data().write(to:$0.dir.appendingPathComponent("picker")) }
        let session = DeckImportSession(dir:dir)
        session.start(pending)
        try await waitUntil { !session.busy }
        XCTAssertNil(session.unfinished)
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
        let session = DeckImportSession(dir:dir,stageLink:{ base,address in
            let job = try await DeckImportSession.stageAddress(base,address)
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
        let session = DeckImportSession(dir:dir,stageLink:{ _,_ in throw CocoaError(failure) })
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
