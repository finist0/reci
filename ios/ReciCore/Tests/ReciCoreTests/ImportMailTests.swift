import XCTest
@testable import ReciCore

// The mail about a failed import against tests/anki/import-mail.json, which the Android app and
// the web version are checked against too.
final class ImportMailTests: XCTestCase {
    private struct Shared: Decodable {
        struct Facts: Decodable {
            var error: String?, format: String?, schema: Int64?, notes: Int?, columns: Int?, types: [[String]]?

            var known: AnkiFacts {
                let facts = AnkiFacts()
                facts.format = format; facts.schema = schema; facts.notes = notes; facts.columns = columns; facts.types = types
                return facts
            }
        }
        struct Report: Decodable {
            var name: String?, size: Int?, link: String?, step: String, error: String, app: String, system: String, facts: Facts
        }
        struct Case: Decodable { var name: String, report: Report, body: String, url: String }
        struct Offer: Decodable { var step: String, error: String, offered: Bool }
        var cases: [Case], offered: [Offer], read: [String: Facts]
    }
    private let root = Fixtures.root.appendingPathComponent("tests/anki")
    private func shared() throws -> Shared {
        try JSONDecoder().decode(Shared.self, from: Data(contentsOf: root.appendingPathComponent("import-mail.json")))
    }

    override func setUp() {
        super.setUp()
        I18n.lang = "ru"
    }

    func testTheDraftAndItsLinkFollowTheSharedCases() throws {
        for row in try shared().cases {
            let r = row.report
            let draft = ImportMail.draft(.init(name: r.name, size: r.size, link: r.link, step: r.step, error: r.error, app: r.app,
                                               system: r.system, facts: r.facts.known))
            XCTAssertEqual(draft, row.body, row.name)
            XCTAssertEqual(ImportMail.mailto(draft).absoluteString, row.url, row.name)
        }
    }

    func testTheMailIsOfferedForAFailureOfTheDeckOnly() throws {
        for row in try shared().offered { XCTAssertEqual(ImportMail.offered(row.step, row.error), row.offered, row.step + " " + row.error) }
    }

    #if canImport(Darwin)
    func testAFullDiskIsFoundInAnErrorOfFoundation() {
        let full = NSError(domain: NSPOSIXErrorDomain, code: Int(ENOSPC))
        XCTAssertTrue(diskFull(full))
        XCTAssertTrue(diskFull(CocoaError(.fileWriteOutOfSpace)))
        XCTAssertTrue(diskFull(NSError(domain: NSCocoaErrorDomain, code: CocoaError.Code.fileWriteUnknown.rawValue, userInfo: [NSUnderlyingErrorKey: full])))
        XCTAssertFalse(diskFull(CocoaError(.fileWriteNoPermission)))
        XCTAssertFalse(diskFull(AnkiError("readFailed")))
    }
    #endif

    func testALibraryWithoutRoomToGrowTellsAFullDisk() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let lib = try ImportLibrary(dir: dir)
        // SQLite answers a file over this limit as it answers a full disk.
        try lib.rows("PRAGMA max_page_count=1")
        XCTAssertThrowsError(try lib.rows("INSERT INTO families VALUES('f',?,'fr','en')", [String(repeating: "x", count: 1 << 20)])) {
            XCTAssertEqual($0 as? AnkiError, AnkiError("quota"))
        }
    }

    func testAFailedReaderLeavesWhatItLearnedOfTheFile() throws {
        for (name, want) in try shared().read {
            let got = AnkiFacts()
            var limits = AnkiLimits()
            if name == "modern.apkg" { limits.notes = 1 }
            var error: Error?
            do {
                _ = try AnkiReader.read(Data(contentsOf: root.appendingPathComponent(name)), name: name,
                                        scratch: FileManager.default.temporaryDirectory, header: name == "pair.tsv", limits: limits, facts: got)
            } catch let e { error = e }
            XCTAssertEqual((error as? AnkiError)?.code, want.error, name)
            XCTAssertEqual(got.format, want.format, name)
            XCTAssertEqual(got.schema, want.schema, name)
            XCTAssertEqual(got.notes, want.notes, name)
            XCTAssertEqual(got.columns, want.columns, name)
            XCTAssertEqual(got.types?.sorted { $0.joined(separator: ", ") < $1.joined(separator: ", ") }, want.types, name)
        }
    }
}
