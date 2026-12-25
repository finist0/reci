import Foundation
import XCTest
@testable import ReciCore

final class DeckImportTests: XCTestCase {
    private var dir: URL!
    private var importer: DeckImporter { DeckImporter(dir:dir) }
    private let profiles = Fixtures.assets.appendingPathComponent("anki-languages.json")

    override func setUpWithError() throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at:dir,withIntermediateDirectories:true)
    }
    override func tearDownWithError() throws { try FileManager.default.removeItem(at:dir) }

    private func fixture(_ name: String, header: Bool = false) throws -> ImportDocument {
        let input = dir.appendingPathComponent(name)
        try FileManager.default.copyItem(at:Fixtures.root.appendingPathComponent("tests/anki/" + name),to:input)
        return try ImportDocument(file:input,header:header)
    }
    private func review(_ doc: ImportDocument, sections: Set<String>? = nil,
                        maps: [String:AnkiMapping]? = nil) throws -> DeckReview {
        try importer.review(doc,mappings:maps ?? doc.defaults,sections:sections ?? Set(doc.sections.keys),profiles:profiles)
    }
    @discardableResult private func save(_ review: DeckReview, id: String = "first",
                                        learned: String = "de", translation: String = "en") throws -> [String] {
        try importer.save(review,name:"Deck",learned:learned,translation:translation,family:id,job:UUID().uuidString).sections
    }

    func testTextHTMLOverrideAffectsPreview() throws {
        let file = dir.appendingPathComponent("override.txt")
        try FileManager.default.copyItem(at:Fixtures.root.appendingPathComponent("tests/anki/override.txt"),to:file)
        let plain = try review(ImportDocument(file:file,separator:59,html:false))
        let html = try review(ImportDocument(file:file,separator:59,html:true))
        XCTAssertTrue(plain.samples.values.joined().contains { $0.contains("<b>cat</b>") })
        XCTAssertTrue(html.samples.values.joined().contains { $0.contains("cat — animal") })
    }

    func testBothPackageFormatsPreviewBeforeFirstWrite() throws {
        let expected = try JSONSerialization.jsonObject(with:Data(contentsOf:Fixtures.root.appendingPathComponent("tests/anki/expected.json"))) as? [String:Any]
        let cards = try XCTUnwrap(expected?["cardsByGuid"] as? [String:Any])
        let skipped = try XCTUnwrap(expected?["skipped"] as? [String:Int])
        for name in ["legacy.apkg","modern.apkg"] {
            let doc = try fixture(name), r = try review(doc)
            XCTAssertEqual(r.count,cards.count)
            XCTAssertEqual(r.skipped,["cloze","emptyAfterMedia","emptyRequired","mediaReferences"].compactMap { skipped[$0] })
            XCTAssertTrue(r.samples.values.joined().contains { $0.contains("ねこ") && $0.contains("кошка") })
        }
        XCTAssertThrowsError(try fixture("backup.colpkg"))
        XCTAssertThrowsError(try fixture("truncated.apkg"))
        XCTAssertThrowsError(try importer.impact("absent",revision:0))
        XCTAssertEqual(try importer.catalogue().revision,0)
        XCTAssertFalse(FileManager.default.fileExists(atPath:dir.appendingPathComponent("import-library.db").path))
    }

    func testAFileImportedAgainMakesADeckOfItsOwnAndLeavesTheFirstAsItWas() throws {
        let doc = try fixture("modern.apkg")
        try save(review(doc))
        let db = try ImportLibrary(dir:dir)
        let old = try XCTUnwrap(db.cards("de").first { $0.word == "Haus" })
        XCTAssertEqual(old.sections.count,2)
        var star = ReciCore.Progress()
        star.fav = true
        _ = try db.update(old.id,before:ReciCore.Progress(),after:star)
        let section = try XCTUnwrap(doc.sections.first { $0.value == "Reader::Japanese" }?.key)
        let type = try XCTUnwrap(doc.types.first { $0.value == "Basic (and reversed card)" }?.key)
        var maps = doc.defaults
        let given = try XCTUnwrap(maps[type])
        maps[type] = AnkiMapping(word:given.meaning,meaning:given.word,example:given.example,exampleTranslation:given.exampleTranslation,note:given.note)
        try save(review(doc,sections:[section],maps:maps),id:"reversed",learned:"en",translation:"de")
        let reversed = try XCTUnwrap(db.cards("en").first { $0.meaning == "Haus" })
        XCTAssertEqual(reversed.word,"house")
        XCTAssertNil(reversed.progress)
        XCTAssertEqual(try save(review(doc,sections:[section]),id:"subset",learned:"ja").count,1)
        let subset = try db.cards("ja")
        XCTAssertEqual(Set(subset.map(\.word)),["Haus","ねこ"])
        XCTAssertTrue(subset.allSatisfy { $0.progress == nil })
        let kept = try XCTUnwrap(db.cards("de").first { $0.id == old.id })
        XCTAssertEqual([kept.word,kept.meaning],["Haus","house"])
        XCTAssertEqual(kept.sections.sorted(),old.sections.sorted())
        XCTAssertEqual(kept.progress,star)
        XCTAssertEqual(try importer.catalogue().families.map(\.id),["first","reversed","subset"])
    }

    func testANoteInTwoSectionsIsOneCardOfBoth() throws {
        let file = dir.appendingPathComponent("sections.tsv")
        try "#guid column:1\n#deck column:2\ng\tA\tHaus\thouse\ng\tB\tHaus\thouse".write(to:file,atomically:true,encoding:.utf8)
        try save(review(ImportDocument(file:file)))
        let cards = try ImportLibrary(dir:dir).cards("de")
        XCTAssertEqual(cards.count,1)
        XCTAssertEqual(cards.first?.sections.count,2)
    }

    func testCommitReceiptAndStaleDestructiveCounts() throws {
        let doc = try fixture("pair.tsv",header:true)
        let r = try review(doc)
        XCTAssertEqual(r.count,6)
        XCTAssertEqual(doc.fields["Text"],["French","Word","Note"])
        let sections = try importer.save(r,name:"Personal",learned:"fr",translation:"en",family:"first",job:"one")
        XCTAssertEqual(sections.sections.count,1)
        XCTAssertEqual(sections.pair.learned,"fr")
        XCTAssertTrue(try importer.published("one"))
        let db = try ImportLibrary(dir:dir), impact = try importer.impact("first",revision:1)
        let candidate = try XCTUnwrap(db.cards("fr").first)
        var p = ReciCore.Progress()
        p.fav = true; p.seen = 1; p.showAt = 13
        _ = try db.update(candidate.id,before:ReciCore.Progress(),after:p)
        for action in [
            { try self.importer.delete("first",revision:1,impact:impact) },
            { try self.importer.delete("first",revision:0,impact:self.importer.impact("first",revision:1)) },
            { try self.importer.correct("first",learned:"de",translation:"en",revision:0) }
        ] {
            XCTAssertThrowsError(try action()) { XCTAssertEqual(($0 as? AnkiError)?.code,"staleRevision") }
        }
        try importer.rename("first",name:"Changed",revision:1)
        XCTAssertEqual(try importer.catalogue().families.first?.name,"Changed")
        XCTAssertThrowsError(try importer.rename("first",name:"Late",revision:1))
        let updated = try importer.impact("first",revision:2)
        XCTAssertEqual(updated.stars,1); XCTAssertEqual(updated.studied,1)
        let a = Deck(id:"",target:"fr",native:"",words:"",grammar:"")
        let b = Deck(id:"",target:"de",native:"",words:"",grammar:"")
        try JSONSerialization.data(withJSONObject:[a.scoped("cardCount"):10,b.scoped("cardCount"):3])
            .write(to:dir.appendingPathComponent("prefs.json"))
        try importer.correct("first",learned:"de",translation:"en",revision:2)
        XCTAssertEqual(try db.cards("de").first(where:{ $0.id == candidate.id })?.progress?.showAt,6)
        try importer.delete("first",revision:3,impact:updated)
        XCTAssertTrue(try importer.catalogue().families.isEmpty)
    }
}
