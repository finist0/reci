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
    private func review(_ doc: ImportDocument, _ id: String? = nil, sections: Set<String>? = nil,
                        maps: [String:AnkiMapping]? = nil) throws -> DeckReview {
        try importer.review(doc,mappings:maps ?? doc.defaults,sections:sections ?? Set(doc.sections.keys),profiles:profiles,family:id)
    }
    @discardableResult private func save(_ review: DeckReview, id: String = "first", revision: Int = 0,
                                        learned: String = "de", translation: String = "en", impact: DeckImpact? = nil) throws -> [String] {
        try importer.save(review,name:"Deck",learned:learned,translation:translation,family:id,revision:revision,job:UUID().uuidString,impact:impact).sections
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
            XCTAssertEqual(r.comparison.added,cards.count)
        }
        XCTAssertThrowsError(try fixture("backup.colpkg"))
        XCTAssertThrowsError(try fixture("truncated.apkg"))
        XCTAssertThrowsError(try importer.impact("absent",revision:0))
        XCTAssertEqual(try importer.catalogue().revision,0)
        XCTAssertFalse(FileManager.default.fileExists(atPath:dir.appendingPathComponent("import-library.db").path))
    }

    func testSubsetKeepsMembershipAndProgressAndReverseStartsFresh() throws {
        let doc = try fixture("modern.apkg")
        try save(review(doc))
        let db = try ImportLibrary(dir:dir)
        let old = try XCTUnwrap(db.cards("de").first { $0.word == "Haus" })
        XCTAssertEqual(old.sections.count,2)
        var star = ReciCore.Progress()
        star.fav = true
        _ = try db.update(old.id,before:ReciCore.Progress(),after:star)
        let section = try XCTUnwrap(doc.sections.first { $0.value == "Reader::Japanese" }?.key)
        let subset = try review(doc,"first",sections:[section])
        XCTAssertEqual(subset.comparison.changed,0)
        XCTAssertGreaterThan(subset.comparison.retained,0)
        let included = try save(subset,revision:1)
        XCTAssertEqual(included.count,1)
        XCTAssertTrue(Set(included).isSubset(of:Set(old.sections)))
        XCTAssertEqual(try db.revision(),1)
        let reread = try XCTUnwrap(db.cards("de").first { $0.id == old.id })
        XCTAssertEqual(Set(reread.sections),Set(old.sections))
        XCTAssertEqual(reread.progress,star)
        XCTAssertTrue(subset.comparison.partial)
        XCTAssertThrowsError(try save(subset,revision:1,learned:"ja",impact:importer.impact("first",revision:1)))
        XCTAssertTrue(try db.cards("de").contains { $0.word == "كتاب" })
        XCTAssertEqual(try db.cards("de").first { $0.id == old.id }?.progress,star)
        var maps = doc.mappings(history:try importer.history("first"))
        let type = try XCTUnwrap(doc.types.first { $0.value == "Basic (and reversed card)" }?.key)
        var mapping = try XCTUnwrap(maps[type])
        let front = mapping.word
        mapping.word = mapping.meaning; mapping.meaning = front; maps[type] = mapping
        let reverse = try review(doc,"first",sections:[section],maps:maps)
        XCTAssertEqual(reverse.comparison.direction,.reversed)
        XCTAssertThrowsError(try save(reverse,revision:1))
        try save(reverse,id:"other",revision:1,learned:"en",translation:"de")
        let fresh = try XCTUnwrap(db.cards("en").first { $0.meaning == "Haus" })
        XCTAssertNotEqual(fresh.id,old.id)
        XCTAssertEqual(fresh.word,"house")
        XCTAssertEqual(reread.meaning,"house")
        XCTAssertEqual(try db.cards("de").first { $0.id == old.id }?.progress,star)
        XCTAssertNil(fresh.progress)
        try save(subset,id:"subset",revision:2,learned:"ja")
        let separate = try db.cards("ja")
        XCTAssertEqual(Set(separate.map(\.word)),["Haus","ねこ"])
        XCTAssertTrue(separate.allSatisfy { $0.progress == nil })
        XCTAssertEqual(try db.cards("de").first { $0.id == old.id }?.sections.sorted(),old.sections.sorted())
    }

    func testUnchangedPositionalLabelsCannotReverseALearnedGUID() throws {
        let file = dir.appendingPathComponent("words.tsv")
        func read(_ fields: String) throws -> ImportDocument {
            try ("#guid column:1\ng\t" + fields).write(to:file,atomically:true,encoding:.utf8)
            return try ImportDocument(file:file)
        }
        try save(review(read("Haus\thouse")))
        let db = try ImportLibrary(dir:dir)
        let original = try XCTUnwrap(db.cards("de").first)
        var progress = ReciCore.Progress()
        progress.fav = true
        _ = try db.update(original.id,before:ReciCore.Progress(),after:progress)
        let reverse = try review(read("house\tHaus"),"first")
        XCTAssertEqual(reverse.comparison.direction,.reversed)
        XCTAssertThrowsError(try save(reverse,revision:1))
        XCTAssertEqual(try db.cards("de").first?.progress,progress)
        XCTAssertEqual(try db.cards("de").first?.word,"Haus")
        XCTAssertEqual(try review(read("building\tHaus"),"first").comparison.direction,.uncertain)
    }

    func testAFileOfNewWordsWithoutFieldNamesGoesIntoTheDeckWhoseLanguagesItHas() throws {
        let fixture = try JSONSerialization.jsonObject(with:Data(contentsOf:Fixtures.root.appendingPathComponent("tests/anki/new-words.json"))) as? [String:Any]
        let file = dir.appendingPathComponent("words.tsv")
        for (i,c) in try XCTUnwrap(fixture?["cases"] as? [[String:Any]]).enumerated() {
            let about = try XCTUnwrap(c["about"] as? String), id = "words\(i)"
            let learned = try XCTUnwrap(c["learned"] as? String), translation = try XCTUnwrap(c["translation"] as? String)
            func read(_ rows: String) throws -> ImportDocument {
                let text = try XCTUnwrap(c[rows] as? [[String]]).map { $0.joined(separator:"\t") }.joined(separator:"\n")
                try text.write(to:file,atomically:true,encoding:.utf8)
                return try ImportDocument(file:file)
            }
            try save(review(read("stored")),id:id,revision:importer.catalogue().revision,learned:learned,translation:translation)
            let update = try review(read("file"),id), revision = try importer.catalogue().revision
            XCTAssertEqual("\(update.comparison.direction)",c["direction"] as? String,about)
            if let counts = c["counts"] as? [Int] {
                XCTAssertEqual([update.comparison.added,update.comparison.changed,update.comparison.unchanged],counts,about)
                // The library compares again when it changed since the review.
                try importer.rename(id,name:"Renamed",revision:revision)
                try save(update,id:id,revision:revision + 1,learned:learned,translation:translation)
            } else { XCTAssertThrowsError(try save(update,id:id,revision:revision,learned:learned,translation:translation),about) }
        }
    }

    func testTextRowsWithOneIdentityCanCoverTheWholeFamily() throws {
        let file = dir.appendingPathComponent("sections.tsv")
        try "#guid column:1\n#deck column:2\ng\tA\tHaus\thouse\ng\tB\tHaus\thouse".write(to:file,atomically:true,encoding:.utf8)
        let doc = try ImportDocument(file:file)
        try save(review(doc))
        let subset = try review(doc,"first",sections:["A"])
        XCTAssertTrue(subset.comparison.partial)
        XCTAssertEqual(subset.comparison.unchanged,1)
        let counts = subset.comparison.displayed(separate:true)
        XCTAssertEqual([counts.added,counts.changed,counts.unchanged,counts.retained],[1,0,0,0])
        let full = try review(doc,"first")
        XCTAssertFalse(full.comparison.partial)
        try save(full,revision:1,learned:"fr",impact:importer.impact("first",revision:1))
        let cards = try ImportLibrary(dir:dir).cards("fr")
        XCTAssertEqual(cards.count,1)
        XCTAssertEqual(cards.first?.sections.count,2)
    }

    func testUnchangedNamedLabelsCannotHideExchangedSides() throws {
        let file = dir.appendingPathComponent("named.tsv")
        func rows(_ fields: String, titles: String = "Front\tBack") throws -> ImportDocument {
            try ("#guid column:1\n#columns:GUID\t" + titles + "\ng\t" + fields).write(to:file,atomically:true,encoding:.utf8)
            return try ImportDocument(file:file)
        }
        try save(review(rows("Haus\thouse")))
        let reversed = try review(rows("house\tHaus"),"first")
        XCTAssertEqual(reversed.comparison.direction,.reversed)
        XCTAssertThrowsError(try save(reversed,revision:1))
        let duplicate = try rows("Haus\thouse",titles:"Side\tSide")
        try save(review(duplicate),id:"duplicate",revision:1)
        let changed = try rows("Wohnung\tapartment",titles:"Side\tSide")
        XCTAssertEqual(try review(changed,"duplicate").comparison.direction,.uncertain)
    }

    func testPartialLegacyMappingCannotAdoptAnUnseenReversedType() throws {
        let url = dir.appendingPathComponent("types.tsv")
        func input(_ titles: String, _ records: [String]) throws -> ImportDocument {
            let lines = ["#separator:tab","#guid column:1","#notetype column:2","#columns:GUID\tType\t" + titles] + records
            try lines.joined(separator:"\n").write(to:url,atomically:true,encoding:.utf8)
            return try ImportDocument(file:url)
        }
        let a = "g1\tA\tHaus\thouse", b = "g2\tB\tZug\ttrain"
        _ = try input("Word\tMeaning",[a,b])
        let source = try AnkiText.read(Data(contentsOf:url))
        let db = try ImportLibrary(dir:dir)
        try db.commit(name:"Deck",learned:"de",translation:"en",preview:AnkiText.map(source),family:"first",expected:0)
        let first = try input("Word\tMeaning",[a])
        try save(review(first,"first"),revision:1)
        let next = try input("Term\tDefinition",["g3\tB\tbread\tBrot"])
        let uncertain = try review(next,"first")
        XCTAssertEqual(uncertain.comparison.direction,.uncertain)
        XCTAssertThrowsError(try save(uncertain,revision:2))
        XCTAssertNil(try importer.history("first")["B"])
        let returning = try input("Term\tDefinition",["g2\tB\ttrain\tZug"])
        XCTAssertEqual(try review(returning,"first").comparison.direction,.reversed)
        XCTAssertEqual(try db.cards("de").first(where:{ $0.word == "Zug" })?.meaning,"train")
    }

    func testCommitReceiptAndStaleDestructiveCounts() throws {
        let doc = try fixture("pair.tsv",header:true)
        let r = try review(doc)
        XCTAssertEqual(r.count,6)
        XCTAssertEqual(doc.fields["Text"],["French","Word","Note"])
        let sections = try importer.save(r,name:"Personal",learned:"fr",translation:"en",family:"first",revision:0,job:"one",impact:nil)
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
            { try self.importer.correct("first",learned:"de",translation:"en",revision:1,impact:impact) },
            { _ = try self.save(r,revision:1,learned:"de",impact:impact) }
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
        try save(review(doc,"first"),revision:2,learned:"de",impact:updated)
        XCTAssertEqual(try db.cards("de").first(where:{ $0.id == candidate.id })?.progress?.showAt,6)
        try importer.delete("first",revision:3,impact:updated)
        XCTAssertTrue(try importer.catalogue().families.isEmpty)
    }
}
