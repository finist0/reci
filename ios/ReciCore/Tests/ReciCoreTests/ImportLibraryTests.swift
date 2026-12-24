import Foundation
import XCTest
@testable import ReciCore

final class ImportLibraryTests: XCTestCase {
    private struct Fixture: Decodable {
        struct Card: Decodable {
            struct Section: Decodable { var id: String, name: String }
            var noteId: String, notetypeId: String, guid: String, sections: [Section]
            var word: String, meaning: String
            var example: String?
            var exampleTranslation: String?
            var note: String?
            var mapped: AnkiCard {
                AnkiCard(noteId: noteId, notetypeId: notetypeId, guid: guid,
                         sections: sections.map { AnkiSection(id: $0.id, name: $0.name) },
                         word: word, meaning: meaning, example: example, exampleTranslation: exampleTranslation, note: note)
            }
        }
        var family: String, name: String, learned: String, translation: String, otherTranslation: String, correction: String, updatedWord: String
        struct MixedPair: Decodable { var learned: String, translation: String, section: String, builtIn: String }
        var sectionCounts: [String:Int]
        var alphaSteps: [String], mixedQueueKinds: [String]
        var publicDeck: String
        var contentRevision: Int
        struct Alternate: Decodable { var key: String, learned: String, translation: String, source: String }
        var alternate: Alternate
        var mixedPair: MixedPair
        var cards: [Card]
        var progress: ReciCore.Progress
        var transitQueue: [String], favouritesAfterUpdate: [String], categories: [String]
    }

    func testAReportFindsTheNoteAndTheOriginOfItsCardUntilTheDeckGoes() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at:dir) }
        try FileManager.default.createDirectory(at:dir,withIntermediateDirectories:true)
        let deck = try AnkiText.read(Data("#columns:Word\tMeaning\tNote\nvoda\twater\tx\n".utf8))
        let preview = try AnkiText.map(deck, mappings: ["Text": AnkiMapping(word: 0, meaning: 1, note: 2)])
        let key = try ImportLibrary.identity(preview.cards[0])
        let lib = try ImportLibrary(dir:dir)
        _ = try lib.publish(name:"Voda",learned:"sr",translation:"en",preview:preview,family:"voda",expected:0,origin:"deck.tsv")
        let card = try XCTUnwrap(lib.cards("sr").first).id
        XCTAssertEqual(try lib.report(card), ImportedReport(key:key,deck:"Voda",origin:"deck.tsv",type:"Text",
                                                            fields:["Word","Meaning",nil,nil,"Note"],raw:"Word: voda\nMeaning: water\nNote: x"))
        // The notes live apart from the library: an import that changes nothing keeps its revision.
        let revision = try lib.revision()
        _ = try lib.publish(name:"Voda",learned:"sr",translation:"en",preview:preview,family:"voda",expected:revision,origin:"deck.tsv")
        XCTAssertEqual(try lib.revision(), revision)
        // A restored library has no notes; the report still has the card's key and deck.
        try ImportNotes(dir:dir).clear()
        XCTAssertEqual(try lib.report(card), ImportedReport(key:key,deck:"Voda",origin:nil,type:nil,fields:[],raw:nil))
        _ = try lib.publish(name:"Voda",learned:"sr",translation:"en",preview:preview,family:"voda",expected:revision,origin:"deck.tsv")
        try lib.delete("voda",expected:try lib.revision())
        XCTAssertNil(try lib.report(card))
        let notes = try ImportNotes(dir:dir)
        XCTAssertNil(try notes.origin("voda"))
        XCTAssertNil(try notes.note("voda",key))
    }

    func testTheLineSaysWhatGoesAndTheTypeLineNamesTheFieldOfEachRole() {
        let all = ["снимок карточки", "название колоды", "откуда колода", "тип записи и поля", "исходная запись",
                   "слово карточки и её ключ в колоде", "версия приложения, устройство и настройки"]
        XCTAssertEqual(ImportedReport.sent(picture: true, snapshot: true, key: "g:k", deck: "D", source: "a.apkg", type: "Basic", raw: true),
                       t("Вместе с сообщением уйдёт: %s.", all.map { t($0) }.joined(separator: ", ")))
        // Without ids in the deck, the key is the start of the card's text.
        XCTAssertEqual(ImportedReport.sent(picture: true, snapshot: false, key: "t:[\"voda\"", deck: " ", source: "", type: "", raw: false),
                       t("Вместе с сообщением уйдёт: %s.", ["картинка", "слово карточки и начало её текста", "версия приложения, устройство и настройки"]
                        .map { t($0) }.joined(separator: ", ")))
        let report = ImportedReport(key: "k", deck: "D", origin: nil, type: "Basic", fields: ["Front", "Back", nil, "", nil], raw: nil)
        XCTAssertEqual(report.typeLine, "Basic · " + t("Слово") + ": Front, " + t("Перевод") + ": Back")
    }

    func testPrivateCoursePreservesAnOlderEmptyChoice() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at:dir) }
        let store = Store(dir:dir)
        store.prefs.categories = []
        store.publishCourse(["S:private"])
        XCTAssertTrue(store.prefs.categories.isEmpty)
        store.publishCourse([])
        store.publishCourse(["S:private"])
        XCTAssertTrue(store.prefs.categories.isEmpty)
    }

    func testShippedTickInvalidatesPendingBeforePublishingProgress() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at:dir) }
        let store = Store(dir:dir)
        let word = try XCTUnwrap(Fixtures.words.first { !$0.isArticle })
        store.prefs.currentKey = word.key
        store.savePrefs()
        let repo = Repo(store:store,words:[word])
        XCTAssertTrue(repo.answer(word,Mark.dontKnow))
        let pending = try XCTUnwrap(store.prefs.pendingAnswer)
        var publications = 0
        store.writeProgress = { data, url in
            try data.write(to:url,options:.atomic)
            let prefs = try JSONSerialization.jsonObject(with:Data(contentsOf:dir.appendingPathComponent("prefs.json"))) as? [String:Any]
            XCTAssertNil(prefs?["pendingAnswer"])
            let published = try JSONDecoder().decode([String:ReciCore.Progress].self,from:data)
            XCTAssertEqual(published[word.key]?.state, publications == 0 ? Mark.known : Mark.dontKnow)
            publications += 1
        }
        XCTAssertTrue(repo.setLearned(word,true))
        store.prefs.pendingAnswer = pending
        store.savePrefs()
        XCTAssertTrue(repo.setLearned(word,false))
        XCTAssertEqual(publications,2)
        XCTAssertEqual(store.prefs.pendingAnswer,pending)
    }

    func testRepeatedLanguageSubtagsAreReadableOnlyAsStoredData() throws {
        for tag in ["de-1901-1901","sl-rozaj-ROZAJ","en-a-foo-A-bar"] {
            XCTAssertThrowsError(try DeckImporter.inputLanguageTag(tag))
        }
        XCTAssertEqual(try ImportLibrary.canonicalTag("de-1901-1901"),"de-1901-1901")
        XCTAssertEqual(try DeckImporter.inputLanguageTag("x-one-one"),"x-one-one")
    }

    func testHeaderNamesTheSectionOfTheShownCard() {
        XCTAssertEqual(Decks.sectionOnCard(["S:first","S:next"],memberships:["S:next"]),"S:next")
        XCTAssertEqual(Decks.sectionOnCard(["S:first","M:fav"],memberships:["S:next"]),"M:fav")
        XCTAssertNil(Decks.sectionOnCard(["S:private"],memberships:[]))
    }

    func testFamilyLifecycleAndLearning() throws {
        let original = Decks.all
        defer { Decks.includePairs([]); Decks.all = original }
        Decks.load(try Data(contentsOf: Fixtures.assets.appendingPathComponent("decks.json")))
        let f = try JSONDecoder().decode(Fixture.self, from: Data(contentsOf: Fixtures.root.appendingPathComponent("tests/import-library.json")))
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        try JSONSerialization.data(withJSONObject: ["deck":"sr-ru","categories":f.categories] as [String:Any])
            .write(to: dir.appendingPathComponent("prefs.json"))
        XCTAssertNil(Store(dir:dir).library)
        XCTAssertFalse(FileManager.default.fileExists(atPath:dir.appendingPathComponent("import-library.db").path))
        XCTAssertFalse(Decks.targets.contains(f.learned))
        let lib = try ImportLibrary(dir: dir)
        var preview = AnkiPreview()
        preview.cards = f.cards.map(\.mapped)
        try lib.commit(name: f.name, learned: f.learned, translation: f.translation, preview: preview, family: f.family, expected: 0)
        let store = Store(dir: dir)
        XCTAssertNotNil(store.library)
        XCTAssertTrue(Decks.targets.contains(f.learned))
        XCTAssertEqual(store.prefs.categories,f.categories)
        XCTAssertEqual(store.deck.store,"sr-ru")
        let firstCourse = Repo(store:store,words:Fixtures.words).categories
        store.switchDeck("sr-en")
        XCTAssertEqual(store.deck.id,"sr-en")
        Repo(store:store,words:[]).setCategories(["L5"],order:0)
        store.switchDeck("sr-ru")
        XCTAssertEqual(store.deck.id,"sr-ru")
        XCTAssertEqual(Repo(store:store,words:Fixtures.words).categories,firstCourse)
        store.switchDeck(Decks.pick(f.learned,f.translation).id)
        XCTAssertEqual(store.deck.id,Decks.pick(f.learned,f.translation).id)
        store.savePrefs()
        let oldSettings = try JSONSerialization.jsonObject(with: Data(contentsOf: dir.appendingPathComponent("prefs.json"))) as? [String: Any]
        XCTAssertEqual(oldSettings?["deck"] as? String,"sr-ru")
        let repo = Repo(store: store, words: [])
        XCTAssertEqual(Set(repo.deckSections.map(\.family)),[f.family])
        let section = try XCTUnwrap(repo.importedSections.first { $0.1.hasSuffix("Transit") }?.0)
        for (id,title) in repo.importedSections {
            XCTAssertEqual(repo.counts()[id]?.all,f.sectionCounts[String(title.components(separatedBy:" · ").last ?? "")])
        }
        repo.setCategories(repo.importedSections.map { $0.0 },order:2)
        for word in f.alphaSteps { repo.step(1); XCTAssertEqual(repo.current()?.cyr,word) }
        repo.reloadFromStore()
        repo.step(-1)
        XCTAssertEqual(repo.current()?.cyr,f.alphaSteps.first)
        let stats = repo.progressStats()
        XCTAssertEqual(stats.known + stats.working + stats.fresh,repo.words.count)
        XCTAssertGreaterThan(repo.words.count,0)
        repo.setCategories([section],order: 0)
        XCTAssertNil(Store(dir:dir,migrateSettings:false).widgetRepo(words:[],cards:nil))
        let sectionWidget = try XCTUnwrap(Store(dir:dir,migrateSettings:false).widgetRepo(words:[],cards:repo.widgetCards()))
        XCTAssertEqual(sectionWidget.words.map(\.cyr),f.transitQueue)
        XCTAssertEqual(repo.words.filter { repo.inCategory($0,section) }.map(\.cyr),f.transitQueue)
        repo.step(1)
        let first = try XCTUnwrap(repo.current())
        let query = try XCTUnwrap(f.cards.first?.note)
        let matches = SearchCore.run([SearchCore.index(store.deck,repo.words)],SearchCore.Settings(learn:store.deck.target,inText:true),query)
        XCTAssertEqual(matches.first?.hits,[store.deck.id + ":" + first.key])
        XCTAssertTrue(repo.answer(first,Mark.known))
        XCTAssertEqual(repo.progress(first).phase,Repo.recall)
        repo.reloadFromStore()
        XCTAssertTrue(repo.answer(first,Mark.dontKnow))
        repo.toggleFav(first)
        XCTAssertEqual(try lib.cards(f.learned).first?.progress?.fav,true)
        _ = try lib.update(first.key,before:repo.progress(first),after:f.progress)
        let revision = try lib.revision()
        XCTAssertThrowsError(try lib.rename(f.family,name:"Stale",expected:revision - 1))
        XCTAssertEqual(try lib.revision(),revision)
        var updated = preview.cards[0]
        updated.sections = Array(updated.sections.prefix(1))
        updated.word = f.updatedWord
        preview.cards = [preview.cards[0],updated]
        XCTAssertThrowsError(try lib.commit(name:f.name, learned:f.learned, translation:f.translation, preview:preview, family:f.family, expected:revision))
        XCTAssertEqual(try lib.revision(),revision)
        preview.cards = [updated]
        XCTAssertEqual(revision,f.contentRevision)
        XCTAssertEqual(repo.telemetryPrefs.deckId,f.publicDeck)
        let backup = try XCTUnwrap(JSONSerialization.jsonObject(with: Backup.export(repo)) as? [String:Any])
        XCTAssertNil((backup["progress"] as? [String:Any])?[first.key])
        try lib.commit(name:f.name, learned:f.learned, translation:f.translation, preview:preview, family:f.family, expected:revision)
        repo.reloadFromStore()
        XCTAssertEqual(repo.words.filter { repo.inCategory($0,"M:fav") }.map(\.cyr),f.favouritesAfterUpdate)
        XCTAssertEqual(try lib.cards(f.learned).first?.sections.count,f.cards[0].sections.count)
        XCTAssertEqual(repo.progress(first),f.progress)
        var other = AnkiPreview()
        other.cards = [f.cards[1].mapped]
        try lib.commit(name:"Second",learned:f.learned,translation:f.otherTranslation,preview:other,family:"second",expected:lib.revision())
        let across = Store(dir:dir)
        across.switchDeck(Decks.pick(f.learned,f.otherTranslation).id)
        XCTAssertEqual(across.deck.id,Decks.pick(f.learned,f.otherTranslation).id)
        // A star belongs to the pair it was set in.
        let favourites = Repo(store:across,words:[])
        XCTAssertNil(favourites.word(first.key))
        XCTAssertTrue(favourites.words.filter { favourites.inCategory($0,"M:fav") }.isEmpty)
        across.switchDeck("sr-ru")
        XCTAssertEqual(across.deck.id,"sr-ru")
        XCTAssertEqual(across.pickLearned(f.learned).native,f.otherTranslation)
        try lib.delete("second",expected:lib.revision())
        try lib.rename(f.family,name:"Updated",expected:lib.revision())
        store.prefs.cardCount = 2
        store.savePrefs()
        let destination = Deck(id:"",target:f.correction,native:"",words:"",grammar:"")
        let prefsFile = dir.appendingPathComponent("prefs.json")
        var counters = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf:prefsFile)) as? [String:Any])
        counters[destination.scoped("cardCount")] = 12
        try JSONSerialization.data(withJSONObject:counters).write(to:prefsFile)
        try lib.correct(f.family,learned:f.correction,translation:f.translation,expected:lib.revision())
        store.prefs.currentKey = first.key
        store.prefs.pendingAnswer = PendingAnswer(key:first.key,state:Mark.dontKnow,learned:false,before:f.progress)
        store.savePrefs()
        XCTAssertNil(store.prefs.currentKey)
        XCTAssertNil(store.prefs.pendingAnswer)
        let saved = try XCTUnwrap(JSONSerialization.jsonObject(with:Data(contentsOf:prefsFile)) as? [String:Any])
        XCTAssertEqual(saved[destination.scoped("cardCount")] as? Int,12)
        XCTAssertTrue(try lib.cards(f.learned).isEmpty)
        XCTAssertEqual(try lib.cards(f.correction).first?.id,first.key)
        XCTAssertEqual(try lib.cards(f.correction).first?.progress?.showAt,f.progress.showAt + 10)
        try lib.delete(f.family,expected:lib.revision())
        XCTAssertTrue(try lib.pairs().isEmpty)
        let migrated = Store(dir:dir)
        migrated.reload()
        XCTAssertEqual(migrated.deck.store,"sr-ru")
        XCTAssertEqual(migrated.prefs.categories,f.categories)
        preview.cards = f.cards.map(\.mapped)
        let pair = f.mixedPair
        let mixedFamily = try lib.commit(name:f.name,learned:pair.learned,translation:pair.translation,preview:preview,expected:lib.revision())
        migrated.reload()
        let mixed = Repo(store:migrated,words:Fixtures.words)
        let travel = try XCTUnwrap(mixed.importedSections.first { $0.1.hasSuffix(pair.section) }?.0)
        mixed.setCategories([pair.builtIn],order:0)
        let privateWord = try XCTUnwrap(mixed.words.first { $0.imported })
        let shipped = try XCTUnwrap(mixed.words.first { !$0.imported && !$0.isArticle && !mixed.starred($0) })
        mixed.toggleFav(shipped)
        mixed.setCategories(["M:fav"],order:0)
        func widget() throws -> Repo {
            try XCTUnwrap(Store(dir:dir,migrateSettings:false).widgetRepo(words:Fixtures.words,cards:mixed.widgetCards()))
        }
        let favouritesWidget = try widget()
        XCTAssertEqual(favouritesWidget.categories,["M:fav"])
        XCTAssertTrue(favouritesWidget.inCategory(shipped,"M:fav"))
        mixed.toggleFav(shipped)
        mixed.toggleFav(privateWord)
        // An imported star reaches the widget with the cards the app names for it.
        let starredWidget = try widget()
        XCTAssertEqual(starredWidget.words.filter(\.imported).map(\.key),[privateWord.key])
        XCTAssertTrue(starredWidget.inCategory(try XCTUnwrap(starredWidget.word(privateWord.key)),"M:fav"))
        mixed.toggleFav(privateWord)
        mixed.setCategories([pair.builtIn],order:0)
        let shippedWidget = try widget()
        XCTAssertEqual(shippedWidget.categories,[pair.builtIn])
        XCTAssertFalse(shippedWidget.words.contains(where: { $0.imported }))
        mixed.setCategories([pair.builtIn,travel],order:0)
        XCTAssertEqual(try widget().words.filter(\.imported).map(\.cyr),f.cards.map(\.word))
        XCTAssertEqual(migrated.prefs.categories,[pair.builtIn])
        let prefsURL = dir.appendingPathComponent("prefs.json")
        func legacyEdit(_ values: [String:Any]) throws {
            var prefs = try XCTUnwrap(JSONSerialization.jsonObject(with:Data(contentsOf:prefsURL)) as? [String:Any])
            for (key,value) in values { prefs[key] = value }
            try JSONSerialization.data(withJSONObject:prefs).write(to:prefsURL,options:.atomic)
        }
        try legacyEdit(["categories":["L4"]])
        let returned = Repo(store:Store(dir:dir),words:Fixtures.words)
        XCTAssertEqual(returned.categories,["L4",travel])
        returned.store.switchDeck("sr-en")
        XCTAssertEqual(returned.store.deck.id,"sr-en")
        Repo(store:returned.store,words:[]).setCategories(["L1"],order:0)
        returned.store.switchDeck("sr-ru")
        XCTAssertEqual(returned.store.deck.id,"sr-ru")
        XCTAssertEqual(Repo(store:returned.store,words:[]).categories,["L4",travel])
        try legacyEdit(["deck":"sr-en","categories":["L3"]])
        let upgraded = Store(dir:dir)
        XCTAssertEqual(upgraded.deck.id,"sr-en")
        XCTAssertEqual(Repo(store:upgraded,words:[]).categories,["L3"])
        upgraded.switchDeck("sr-ru")
        XCTAssertEqual(upgraded.deck.id,"sr-ru")
        XCTAssertEqual(Repo(store:upgraded,words:[]).categories,["L4",travel])
        mixed.setCategories([pair.builtIn,travel],order:0)
        let eligible = mixed.words.filter { w in mixed.categories.contains { mixed.inCategory(w,$0) } }
        XCTAssertTrue(eligible.contains { !$0.imported })
        XCTAssertEqual(eligible.filter(\.imported).map(\.cyr),f.cards.map(\.word))
        mixed.setCategories([pair.builtIn,travel,"X:phrase"],order:0)
        for kind in f.mixedQueueKinds {
            mixed.step(1)
            let word = try XCTUnwrap(mixed.current())
            XCTAssertEqual(word.pos == "phrase" ? "phrase" : "word",kind)
            mixed.markShown(word)
        }
        mixed.setCategories([travel],order:0)
        XCTAssertEqual(Store(dir:dir).prefs.categories,[pair.builtIn,"X:phrase"])
        mixed.step(1)
        let removed = try XCTUnwrap(mixed.current())
        XCTAssertEqual(mixed.telemetryPrefs.deckId,f.publicDeck)
        XCTAssertTrue(mixed.telemetryPrefs.categories.isEmpty)
        try lib.delete(mixedFamily,expected:lib.revision())
        var reported = false
        mixed.onLibraryWriteError = { reported = true }
        XCTAssertFalse(mixed.answer(removed,Mark.known))
        XCTAssertTrue(reported)
        XCTAssertNil(mixed.answerOf(removed))
        mixed.reloadFromStore()
        XCTAssertNotEqual(mixed.prefs.currentKey,removed.key)
        let alt = f.alternate
        mixed.toggleFav(try XCTUnwrap(mixed.word(alt.key)))
        try lib.commit(name:"Alternate",learned:alt.learned,translation:alt.translation,preview:preview,expected:lib.revision())
        migrated.reload()
        migrated.switchDeck(Decks.pick(alt.learned,alt.translation).id)
        XCTAssertEqual(migrated.deck.id,Decks.pick(alt.learned,alt.translation).id)
        let ru = Decks.pick("ru","sr")
        XCTAssertNil(Lemmas.otherDeck(ru,[migrated.deck]))
        XCTAssertEqual(Lemmas.otherDeck(ru,Decks.all)?.id,alt.source)
        let alternateRepo = Repo(store:migrated,words:[])
        XCTAssertNil(alternateRepo.word(alt.key))
        XCTAssertTrue(alternateRepo.words.filter { alternateRepo.inCategory($0,"M:fav") }.isEmpty)
        var legacy = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: dir.appendingPathComponent("prefs.json"))) as? [String:Any])
        legacy["deck"] = "ru-sr"
        try JSONSerialization.data(withJSONObject:legacy).write(to:dir.appendingPathComponent("prefs.json"))
        migrated.reload()
        XCTAssertEqual(migrated.deck.id,"ru-sr")
        XCTAssertTrue(Decks.all.allSatisfy { !$0.words.isEmpty })
    }

    // tests/other-imports.json, shared with OtherDecksTest and web other-imports.test.mjs. The cards
    // as OtherDecks of the app puts them after those of a deck held.
    func testADeckHeldIsSearchedWithTheCardsImportedForItsPairAndNoneOfAnother() throws {
        Fixtures.loadTables()
        let f = Fixtures.json("tests/other-imports.json") as! [String: Any]
        let store = Fixtures.tempStore()
        defer { try? FileManager.default.removeItem(at: store.dir) }
        let sr = Decks.deck("sr-ru")
        XCTAssertEqual(Repo.importedCards(store.dir, sr).count, 0, "no library yet")
        let lib = try ImportLibrary(dir: store.dir)
        for (i, x) in (f["families"] as! [[String: Any]]).enumerated() {
            var preview = AnkiPreview()
            preview.cards = (x["cards"] as! [[String]]).enumerated().map { n, c in
                AnkiCard(noteId: "\(n)", notetypeId: "1", guid: c[0], sections: [AnkiSection(id: "1", name: "D\(i)")], word: c[0], meaning: c[1])
            }
            try lib.commit(name: "D\(i)", learned: x["learned"] as! String, translation: x["translation"] as! String,
                           preview: preview, expected: lib.revision())
        }
        let finder = try XCTUnwrap(WordIndex.finder(String(contentsOf: Fixtures.assets.appendingPathComponent("index-sr.txt"), encoding: .utf8), deck: sr))
        for c in f["cases"] as! [[String: Any]] {
            let deck = Decks.deck(c["deck"] as? String), words = Repo.importedCards(store.dir, deck)
            let index = SearchCore.index(deck, words, forms: { finder.forms($0) }, stemmer: Stem.of(deck.target))
            let settings = SearchCore.Settings(learn: deck.target, dir: "", off: [], inText: c["inText"] as! Bool)
            let hits = SearchCore.run([index], settings, c["query"] as! String).flatMap { $0.hits }
            let found = hits.compactMap { h in words.first { deck.id + ":" + $0.key == h }?.cyr }
            XCTAssertEqual(found, c["words"] as! [String], "\(deck.id): \(c["query"]!)")
        }
    }
}
