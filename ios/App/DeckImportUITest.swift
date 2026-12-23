#if DEBUG
import Foundation
import ReciCore

// A simulator runner has no signed Files provider. Only the provider response comes from the runner; the host still
// claims, reads, reviews and publishes the document through the ordinary paths.
enum DeckImportUITest {
    private static let address = "https://deck.invalid/pair.tsv"
    private static var fixture: Data? {
        guard let text = ProcessInfo.processInfo.environment["RECI_IMPORT_FIXTURE"], text.count <= 8192 else { return nil }
        return Data(base64Encoded:text)
    }

    static func openIn(_ dir: URL) throws -> URL? {
        guard ProcessInfo.processInfo.environment["RECI_IMPORT_HANDOFF"] == "open-in", let bytes = fixture else { return nil }
        try FileManager.default.createDirectory(at:dir,withIntermediateDirectories:true)
        let file = dir.appendingPathComponent(UUID().uuidString + ".tsv")
        try bytes.write(to:file)
        return file
    }
    static func seed(_ dir: URL) throws {
        guard let bytes = fixture, let route = ProcessInfo.processInfo.environment["RECI_IMPORT_HANDOFF"] else { return }
        _ = try DeckJob.stage(base:dir) { job in
            if route == "link" { try job.stage(link:address); return }
            let source = job.dir.appendingPathComponent("provider.tsv")
            try bytes.write(to:source)
            defer { try? FileManager.default.removeItem(at:source) }
            try job.stage(file:source)
        }
    }

    static func pickerResult(in job: DeckJob?) throws -> URL? {
        guard ProcessInfo.processInfo.environment["RECI_IMPORT_PICKER"] == "1", let job, let bytes = fixture else { return nil }
        let url = job.dir.appendingPathComponent("vocabulary.export")
        try bytes.write(to:url)
        return url
    }

    static func configure(_ config: URLSessionConfiguration) {
        if fixture != nil { config.protocolClasses = [Provider.self] }
    }
    // What the Wiktionary answers, by the word: a JSON object of wikitexts. A word the
    // test did not expect is refused, so it shows in the message of the lookup.
    private static func wiktionary(_ url: URL) -> Data? {
        guard url.host?.hasSuffix(".wiktionary.org") == true,
              let page = URLComponents(url:url,resolvingAgainstBaseURL:false)?.queryItems?.first(where:{ $0.name == "page" })?.value,
              let text = ProcessInfo.processInfo.environment["RECI_WIKTIONARY"],
              let answers = try? JSONDecoder().decode([String:String].self,from:Data(text.utf8)), let wikitext = answers[page] else { return nil }
        return try? JSONSerialization.data(withJSONObject:["parse":["title":page,"wikitext":wikitext]])
    }
    private final class Provider: URLProtocol {
        override class func canInit(with request: URLRequest) -> Bool { true }
        override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
        override func startLoading() {
            guard let url = request.url,
                  let body = url.absoluteString == DeckImportUITest.address ? DeckImportUITest.fixture : DeckImportUITest.wiktionary(url),
                  let reply = HTTPURLResponse(url:url,statusCode:200,httpVersion:"HTTP/1.1",headerFields:["Content-Length":String(body.count)]) else {
                client?.urlProtocol(self,didFailWithError:URLError(.cannotFindHost)); return
            }
            client?.urlProtocol(self,didReceive:reply,cacheStoragePolicy:.notAllowed)
            client?.urlProtocol(self,didLoad:body)
            client?.urlProtocolDidFinishLoading(self)
        }
        override func stopLoading() {}
    }
}
#endif
