#if canImport(Darwin)
import Foundation

private final class DeckConnection: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, didReceive challenge: URLAuthenticationChallenge,
                    completionHandler: @escaping (URLSession.AuthChallengeDisposition,URLCredential?) -> Void) {
        let trust = challenge.protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust
        completionHandler(trust ? .performDefaultHandling : .cancelAuthenticationChallenge,nil)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        // The next GET is built from scratch after validating its destination.
        completionHandler(nil)
    }
}

public enum DeckDownload {
    private struct Validator: Codable {
        let resource: URL
        let etag: String
    }
    private enum Outcome { case complete, restart, redirect(URL) }

    public static func fetch(_ job: DeckJob, configuration config: URLSessionConfiguration = .ephemeral, timeout: TimeInterval = 120) async throws {
        guard let link = job.link else { throw IntakeFailure.invalidURL }
        let initial = try DeckJob.address(link)
        var url = initial
        config.httpShouldSetCookies = false
        config.httpCookieStorage = nil
        config.urlCredentialStorage = nil
        config.urlCache = nil
        config.timeoutIntervalForRequest = 15
        let deadline = ProcessInfo.processInfo.systemUptime + timeout
        for _ in 0..<6 {
            try Task.checkCancellation()
            let remaining = deadline - ProcessInfo.processInfo.systemUptime
            guard remaining > 0 else { throw URLError(.timedOut) }
            config.timeoutIntervalForResource = remaining
            let session = URLSession(configuration:config,delegate:DeckConnection(),delegateQueue:nil)
            let stop = DispatchWorkItem { session.invalidateAndCancel() }
            DispatchQueue.global().asyncAfter(deadline:.now() + remaining,execute:stop)
            defer { stop.cancel(); session.invalidateAndCancel() }
            let result: Outcome
            do {
                result = try await withTaskCancellationHandler {
                    try await transfer(job,url:url,session:session)
                } onCancel: { session.invalidateAndCancel() }
            } catch {
                try Task.checkCancellation()
                if ProcessInfo.processInfo.systemUptime >= deadline { throw URLError(.timedOut) }
                throw error
            }
            switch result {
            case .complete: return
            case .restart: url = initial
            case .redirect(let target): url = try DeckJob.redirect(target.absoluteString,from:initial)
            }
        }
        throw IntakeFailure.network
    }

    private static func transfer(_ job: DeckJob, url: URL, session: URLSession) async throws -> Outcome {
        let part = job.dir.appendingPathComponent("partial")
        let metadata = job.dir.appendingPathComponent("validator")
        let saved = (try? Data(contentsOf:metadata)).flatMap { try? JSONDecoder().decode(Validator.self,from:$0) }
        let size = (try? part.resourceValues(forKeys:[.fileSizeKey]).fileSize) ?? 0
        guard size <= DeckJob.limit else { throw IntakeFailure.limit }
        let offset = saved?.resource == url ? size : 0
        var request = URLRequest(url:url)
        request.setValue("identity",forHTTPHeaderField:"Accept-Encoding")
        if offset > 0, let saved {
            request.setValue("bytes=\(offset)-",forHTTPHeaderField:"Range")
            request.setValue(saved.etag,forHTTPHeaderField:"If-Range")
        }
        let (bytes,response) = try await session.bytes(for:request)
        guard let http = response as? HTTPURLResponse else { throw IntakeFailure.network }
        if [301,302,303,307,308].contains(http.statusCode) {
            guard let location = http.value(forHTTPHeaderField:"Location"),
                  let target = URL(string:location,relativeTo:url)?.absoluteURL else { throw IntakeFailure.network }
            return .redirect(target)
        }
        let tag = http.value(forHTTPHeaderField:"ETag")
        let identity = (http.value(forHTTPHeaderField:"Content-Encoding") ?? "identity").lowercased() == "identity"
        let partial = http.statusCode == 206
        var total: Int?
        if partial, let range = http.value(forHTTPHeaderField:"Content-Range"),
           let length = Int(range.split(separator:"/").last ?? ""), length > offset,
           range == "bytes \(offset)-\(length-1)/\(length)" { total = length }

        if http.statusCode == 416 || (partial && (offset == 0 || saved?.etag != tag || !identity || total == nil)) {
            guard offset > 0 else { throw IntakeFailure.network }
            try FileManager.default.removeItem(at:metadata)
            try FileManager.default.removeItem(at:part)
            return .restart
        }
        guard http.statusCode == 200 || partial else { throw RefusedDownload(status:http.statusCode) }
        var count = partial ? offset : 0
        let expected = http.expectedContentLength
        guard (total ?? 0) <= DeckJob.limit, expected <= Int64(DeckJob.limit-count) else { throw IntakeFailure.limit }
        if !partial {
            if FileManager.default.fileExists(atPath:metadata.path) { try FileManager.default.removeItem(at:metadata) }
            try Data().write(to:part)
            if identity, let tag, (2...1024).contains(tag.utf8.count), tag.hasPrefix("\""), tag.hasSuffix("\"") {
                try JSONEncoder().encode(Validator(resource:url,etag:tag)).write(to:metadata,options:.atomic)
            }
        }

        let output = try FileHandle(forWritingTo:part)
        defer { try? output.close() }
        try output.seekToEnd()
        var chunk = Data()
        for try await byte in bytes {
            count += 1
            guard count <= DeckJob.limit else { throw IntakeFailure.limit }
            chunk.append(byte)
            if chunk.count == 65536 {
                try Task.checkCancellation()
                try output.write(contentsOf:chunk)
                chunk.removeAll(keepingCapacity:true)
            }
        }
        try Task.checkCancellation()
        try output.write(contentsOf:chunk)
        guard total.map({ $0 == count }) ?? true,
              !identity || expected < 0 || expected == Int64(count - (partial ? offset : 0)) else { throw IntakeFailure.network }
        try output.close()
        try job.publish(part,name:http.suggestedFilename ?? url.lastPathComponent)
        try? FileManager.default.removeItem(at:metadata)
        return .complete
    }
}
#endif
