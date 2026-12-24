#if canImport(Darwin)
import Foundation
import XCTest
@testable import ReciCore

private final class DeckServer: URLProtocol {
    static var serve: ((URLRequest) throws -> (Int,[String:String],Data))?
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func startLoading() {
        do {
            guard let serve = Self.serve, let url = request.url else { throw URLError(.cannotConnectToHost) }
            let (code,fields,body) = try serve(request)
            if code == 0 { return } // The provider accepted the request and never responds.
            let http = HTTPURLResponse(url:url,statusCode:code,httpVersion:"HTTP/1.1",headerFields:fields)!
            client?.urlProtocol(self,didReceive:http,cacheStoragePolicy:.notAllowed)
            client?.urlProtocol(self,didLoad:body)
            client?.urlProtocolDidFinishLoading(self)
        } catch { client?.urlProtocol(self,didFailWithError:error) }
    }
    override func stopLoading() {}
}

final class DeckIntakeTests: XCTestCase {
    private var dir: URL!
    private let link = "https://example.invalid/deck.tsv"
    override func setUpWithError() throws {
        dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at:dir,withIntermediateDirectories:true)
    }
    override func tearDownWithError() throws {
        DeckServer.serve = nil
        try FileManager.default.removeItem(at:dir)
    }
    private func fetch(_ job: DeckJob) async throws {
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [DeckServer.self]
        try await DeckDownload.fetch(job,configuration:config)
    }
    private func validator(_ job: DeckJob, resource: String) throws {
        try JSONSerialization.data(withJSONObject:["resource":resource,"etag":"\"v1\""])
            .write(to:job.dir.appendingPathComponent("validator"))
    }
    func testPrivateCopyClaimAndProviderName() throws {
        let file = Fixtures.root.appendingPathComponent("tests/anki/modern.apkg")
        XCTAssertNil(try DeckJob.acquire(base:dir,create:false))
        XCTAssertFalse(FileManager.default.fileExists(atPath:dir.appendingPathComponent("intake").path))
        XCTAssertThrowsError(try DeckJob.stage(base:dir) { try $0.stage(file:file,name:"collection.apkg") })
        var owner: DeckJob? = try DeckJob.stage(base:dir) { try $0.stage(file:file,name:"export.bin") }
        let id = try XCTUnwrap(owner?.id)
        XCTAssertNil(try DeckJob.acquire(base:dir,create:false))
        owner = nil
        let claimed = try XCTUnwrap(DeckJob.acquire(base:dir,create:false))
        XCTAssertEqual(claimed.id,id)
        let staged = try XCTUnwrap(claimed.file)
        XCTAssertEqual(staged.pathExtension,"apkg")
        XCTAssertEqual(try Data(contentsOf:staged),try Data(contentsOf:file))
        // A report of one of its cards names the file the deck came from.
        XCTAssertEqual(claimed.origin,"export.bin")
        claimed.discard()
        XCTAssertNil(try DeckJob.acquire(base:dir,create:false))
        for s in ["http://example.invalid","https://me@example.invalid","https://example.invalid two words"] {
            XCTAssertThrowsError(try DeckJob.address(s))
        }
        var jobs = [DeckJob]()
        for _ in 0..<4 { jobs.append(try DeckJob.stage(base:dir) { try $0.stage(link:self.link) }) }
        XCTAssertThrowsError(try DeckJob.acquire(base:dir,create:true))
        jobs.forEach { $0.discard() }
    }
    func testARefusedDownloadTellsItsStatusAndTheOriginCanBeNamed() async throws {
        for status in [404,410,503] {
            DeckServer.serve = { _ in (status,[:],Data()) }
            let job = try DeckJob.stage(base:dir) { try $0.stage(link:self.link) }
            defer { job.discard() }
            do { try await fetch(job); XCTFail("A refused download went through") }
            catch { XCTAssertEqual((error as? RefusedDownload)?.status,status) }
            XCTAssertNil(job.file)
            try job.setOrigin("https://ankiweb.net/shared/info/1")
            XCTAssertEqual(job.origin,"https://ankiweb.net/shared/info/1")
            XCTAssertNil(job.deck)
            try job.setDeck("sr-ru-hand")
            XCTAssertEqual(job.deck,"sr-ru-hand")
            try job.setDeck(nil)
            XCTAssertNil(job.deck)
        }
    }
    func testRecreatedPickerKeepsChosenDocumentAndTarget() throws {
        let target = "family-before-picker"
        var job: DeckJob? = try DeckJob.acquire(base:dir,create:true)
        let location = try XCTUnwrap(job?.dir)
        try target.write(to:location.appendingPathComponent("target"),atomically:true,encoding:.utf8)
        try Data().write(to:location.appendingPathComponent("picker"))
        let file = Fixtures.root.appendingPathComponent("tests/anki/pair.tsv")
        try job?.rememberPickedFile(file)
        job = nil
        let recovered = try XCTUnwrap(DeckJob.acquire(base:dir,create:false))
        XCTAssertEqual(try String(contentsOf:recovered.dir.appendingPathComponent("target"),encoding:.utf8),target)
        XCTAssertTrue(recovered.hasPickedFile)
        try recovered.finishPickedFile()
        XCTAssertEqual(try Data(contentsOf:XCTUnwrap(recovered.file)),try Data(contentsOf:file))
        XCTAssertFalse(recovered.waitsForPicker)
        XCTAssertFalse(recovered.hasPickedFile)
    }
    func testSharedLinkWaitsForDownloadAndResumesExactRange() async throws {
        let bytes = try Data(contentsOf:Fixtures.root.appendingPathComponent("tests/anki/pair.tsv"))
        var requests = 0
        DeckServer.serve = { request in
            requests += 1
            XCTAssertEqual(request.value(forHTTPHeaderField:"Range"),"bytes=5-")
            XCTAssertEqual(request.value(forHTTPHeaderField:"If-Range"),"\"v1\"")
            return (206,["ETag":"\"v1\"","Content-Range":"bytes 5-\(bytes.count-1)/\(bytes.count)",
                         "Content-Length":String(bytes.count-5)],Data(bytes.dropFirst(5)))
        }
        let job = try DeckJob.stage(base:dir) { try $0.stage(link:self.link) }
        try bytes.prefix(5).write(to:job.dir.appendingPathComponent("partial"))
        try validator(job,resource:link)
        XCTAssertEqual(requests,0)
        try await fetch(job)
        XCTAssertEqual(requests,1)
        XCTAssertNil(job.link)
        XCTAssertEqual(try Data(contentsOf:XCTUnwrap(job.file)),bytes)
        XCTAssertEqual(job.origin,link)
    }
    // Tokens live in the query and the fragment of a link: a report never sends them.
    func testTheOriginOfALinkKeepsNeitherItsQueryNorItsFragment() throws {
        let job = try DeckJob.stage(base:dir) { try $0.stage(link:self.link + "?token=secret#part") }
        let part = job.dir.appendingPathComponent("part")
        try Data("voda\twater\n".utf8).write(to:part)
        try job.publish(part,name:"deck.tsv")
        XCTAssertEqual(job.origin,link)
    }
    func testChangedValidatorAndRefusedRangeRestartWithoutAppending() async throws {
        for status in [206,416] {
            let job = try DeckJob.stage(base:dir) { try $0.stage(link:self.link) }
            try Data("old".utf8).write(to:job.dir.appendingPathComponent("partial"))
            try validator(job,resource:link)
            var calls = 0
            DeckServer.serve = { request in
                calls += 1
                if calls == 1 {
                    XCTAssertEqual(request.value(forHTTPHeaderField:"Range"),"bytes=3-")
                    return (status,["ETag":"\"v2\"","Content-Range":"bytes 3-4/5"],Data("xx".utf8))
                }
                XCTAssertNil(request.value(forHTTPHeaderField:"Range"))
                return (200,["Content-Length":"3"],Data("new".utf8))
            }
            try await fetch(job)
            XCTAssertEqual(calls,2)
            XCTAssertEqual(try Data(contentsOf:XCTUnwrap(job.file)),Data("new".utf8))
            job.discard()
        }
    }
    func testRangeBelongsOnlyToTheRedirectDestination() async throws {
        let job = try DeckJob.stage(base:dir) { try $0.stage(link:self.link) }
        let final = "https://cdn.invalid/file.tsv"
        try validator(job,resource:final)
        try Data("old".utf8).write(to:job.dir.appendingPathComponent("partial"))
        var calls = 0
        DeckServer.serve = { request in
            calls += 1
            if request.url?.absoluteString == self.link {
                XCTAssertNil(request.value(forHTTPHeaderField:"Range"))
                XCTAssertNil(request.value(forHTTPHeaderField:"If-Range"))
                return (302,["Location":final],Data())
            }
            XCTAssertEqual(request.url?.absoluteString,final)
            XCTAssertEqual(request.value(forHTTPHeaderField:"Range"),"bytes=3-")
            return (206,["ETag":"\"v1\"","Content-Range":"bytes 3-4/5","Content-Length":"2"],Data("er".utf8))
        }
        try await fetch(job)
        XCTAssertEqual(calls,2)
        XCTAssertEqual(try Data(contentsOf:XCTUnwrap(job.file)),Data("older".utf8))
        XCTAssertFalse(FileManager.default.fileExists(atPath:job.dir.appendingPathComponent("validator").path))
    }
    func testReplacementGrantCannotRestorePreviousFile() throws {
        let job = try DeckJob.stage(base:dir) { try Data().write(to:$0.dir.appendingPathComponent("picker")) }
        let files = Fixtures.root.appendingPathComponent("tests/anki")
        let first = files.appendingPathComponent("backup.colpkg"), second = files.appendingPathComponent("pair.tsv")
        try job.rememberPickedFile(first)
        XCTAssertThrowsError(try job.stage(file:first))
        XCTAssertTrue(job.hasPickedFile)
        XCTAssertThrowsError(try job.rememberPickedFile(second) { _ in throw IntakeFailure.read })
        XCTAssertFalse(job.hasPickedFile)
        XCTAssertThrowsError(try job.finishPickedFile())
        XCTAssertNil(job.file)
        try job.stage(file:second)
        XCTAssertEqual(try Data(contentsOf:XCTUnwrap(job.file)),try Data(contentsOf:second))
    }

    func testCancellationRetiresJobWhileProviderIsStillReading() throws {
        let base = try XCTUnwrap(dir)
        let request = DeckReadRequest()
        let entered = expectation(description:"provider has its directory")
        let finished = expectation(description:"late provider released")
        let release = DispatchSemaphore(value:0)
        DispatchQueue.global().async {
            defer { finished.fulfill() }
            do {
                _ = try DeckJob.stage(base:base,request:request) { job in
                    entered.fulfill()
                    _ = release.wait(timeout:.now() + 5)
                    try job.stage(link:"https://example.invalid/late")
                }
                XCTFail("cancelled provider published a job")
            } catch {}
        }
        wait(for:[entered],timeout:3)
        request.cancel()
        let entries = try FileManager.default.contentsOfDirectory(atPath:base.appendingPathComponent("intake").path)
        XCTAssertFalse(entries.contains { UUID(uuidString:$0) != nil })
        release.signal()
        wait(for:[finished],timeout:3)
    }

    func testDeadlineInsideGrantedCopyPreventsPublication() throws {
        let source = dir.appendingPathComponent("large.txt")
        try Data(repeating:65,count:131072).write(to:source)
        var tick: TimeInterval = 0
        let request = DeckReadRequest(seconds:120,coordinator:NSFileCoordinator(filePresenter:nil)) {
            defer { tick += 50 }
            return ProcessInfo.processInfo.systemUptime + tick
        }
        XCTAssertThrowsError(try DeckJob.stage(base:dir) { try $0.stage(file:source,request:request) })
        XCTAssertGreaterThanOrEqual(tick,150)
        XCTAssertNil(try DeckJob.acquire(base:dir,create:false))
    }

    func testHeldTransferHonoursDeadline() async throws {
        let job = try DeckJob.stage(base:dir) { try $0.stage(link:self.link) }
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [DeckServer.self]
        DeckServer.serve = { _ in (0,[:],Data()) }
        let end = ProcessInfo.processInfo.systemUptime + 5
        do { try await DeckDownload.fetch(job,configuration:config,timeout:0.25); XCTFail("hung transfer succeeded") }
        catch { XCTAssertEqual((error as? URLError)?.code,.timedOut) }
        XCTAssertLessThan(ProcessInfo.processInfo.systemUptime,end)
        XCTAssertEqual(job.link,link)
    }
    func testProviderDeadlineRejectsLateDeliveryAndExpiredCopy() throws {
        let request = DeckReadRequest(seconds:0.05)
        let timeout = expectation(description:"provider delivery expired")
        let timer = request.timeout(on:.global()) { timeout.fulfill() }
        defer { timer.cancel() }
        wait(for:[timeout],timeout:2)
        XCTAssertThrowsError(try request.check())
        let file = Fixtures.root.appendingPathComponent("tests/anki/pair.tsv")
        XCTAssertThrowsError(try DeckJob.stage(base:dir) { try $0.stage(file:file,request:request) })
        XCTAssertNil(try DeckJob.acquire(base:dir,create:false))
    }

    func testErrorsLeaveLinkAvailableForRetry() async throws {
        let job = try DeckJob.stage(base:dir) { try $0.stage(link:self.link) }
        DeckServer.serve = { _ in throw URLError(.timedOut) }
        do { try await fetch(job); XCTFail("timeout accepted") } catch { XCTAssertEqual((error as? URLError)?.code,.timedOut) }
        DeckServer.serve = { _ in (200,["Content-Length":String(DeckJob.limit+1)],Data()) }
        do { try await fetch(job); XCTFail("oversize accepted") } catch { XCTAssertEqual(error as? IntakeFailure,.limit) }
        XCTAssertEqual(job.link,link)
        XCTAssertNil(job.file)
    }
}
#endif
