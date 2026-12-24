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
            if route == "link" { try job.stage(link:ProcessInfo.processInfo.environment["RECI_IMPORT_LINK"] ?? address); return }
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
    // The list of the catalogue: RECI_CATALOGUE holds it; without it the site gives none.
    static func catalogue(_ url: String) -> Data? {
        guard url.hasSuffix("/catalogue.json"), let text = ProcessInfo.processInfo.environment["RECI_CATALOGUE"] else { return nil }
        return Data(text.utf8)
    }
    // The file of a deck of the catalogue is the fixture, given with the status in
    // RECI_CATALOGUE_STATUS: 200 by default, 0 for no answer at all, -1 for one that never comes.
    private static func status(_ url: URL) -> Int {
        guard url.host == "raw.githubusercontent.com" else { return 200 }
        return ProcessInfo.processInfo.environment["RECI_CATALOGUE_STATUS"].flatMap(Int.init) ?? 200
    }
    private static func body(_ url: URL) -> Data? {
        url.absoluteString == address || url.host == "raw.githubusercontent.com" ? fixture : wiktionary(url)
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
            let status = request.url.map(DeckImportUITest.status) ?? 0
            if status < 0 { return }
            guard status > 0, let url = request.url, let body = DeckImportUITest.body(url),
                  let reply = HTTPURLResponse(url:url,statusCode:status,httpVersion:"HTTP/1.1",headerFields:["Content-Length":String(body.count)]) else {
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
