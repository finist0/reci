#if canImport(Darwin)
import Darwin
import Foundation

public enum IntakeFailure: Error {
    case limit, busy, invalidURL, unsupported, backup, network, read

    // The name the readers and the other platforms give the same failure.
    public var code: String {
        switch self {
        case .limit: "limit"
        case .busy: "busy"
        case .invalidURL: "invalidURL"
        case .unsupported: "unsupportedFormat"
        case .backup: "collectionBackup"
        case .network: "network"
        case .read: "readFailed"
        }
    }
}

// The status a server refused a download with.
public struct RefusedDownload: Error {
    public let status: Int
}

// Provider delivery and coordinated copying share one deadline. A late callback
// must observe cancellation before it can leave a claimable document.
public final class DeckReadRequest: @unchecked Sendable {
    public let coordinator: NSFileCoordinator
    private let lock = NSLock()
    private var stopped = false
    private weak var staging: DeckJob?
    private let expires: TimeInterval
    private let uptime: () -> TimeInterval

    public convenience init(seconds: TimeInterval = 120, coordinator: NSFileCoordinator = NSFileCoordinator(filePresenter:nil)) {
        self.init(seconds:seconds, coordinator:coordinator, uptime:{ ProcessInfo.processInfo.systemUptime })
    }
    init(seconds: TimeInterval, coordinator: NSFileCoordinator, uptime: @escaping () -> TimeInterval) {
        self.uptime = uptime
        self.coordinator = coordinator
        expires = uptime() + seconds
    }
    public func timeout(on queue: DispatchQueue, perform action: @escaping () -> Void) -> DispatchWorkItem {
        let item = DispatchWorkItem { [weak self] in
            self?.cancel()
            action()
        }
        queue.asyncAfter(deadline:.now() + max(0,expires - uptime()),execute:item)
        return item
    }
    public func cancel() {
        lock.lock()
        stopped = true
        let abandoned = staging
        lock.unlock()
        abandoned?.discard()
        DispatchQueue.global().async { [coordinator] in coordinator.cancel() }
    }
    // A provider may remain inside a read after its UI has been dismissed.
    // Release its unpublished directory even if the accessor cannot yet return.
    fileprivate func own(_ job: DeckJob?) throws {
        lock.lock(); defer { lock.unlock() }
        if stopped { throw CancellationError() }
        staging = job
    }
    public func check() throws {
        lock.lock(); defer { lock.unlock() }
        if uptime() >= expires { throw IntakeFailure.read }
        if stopped { throw CancellationError() }
        try Task.checkCancellation()
    }
}

public final class DeckJob {
    public static let limit = 64 * 1024 * 1024
    public let dir: URL
    public var id: String { dir.lastPathComponent }
    private let descriptor: Int32
    private init(_ directory: URL) throws {
        dir = directory
        let fd = open(directory.appendingPathComponent("owner").path,O_CREAT | O_RDWR,0o600)
        guard fd >= 0 else { throw IntakeFailure.read }
        if flock(fd,LOCK_EX | LOCK_NB) != 0 { Darwin.close(fd); throw IntakeFailure.busy }
        descriptor = fd
    }
    deinit { Darwin.close(descriptor) }
    public func discard() { try? FileManager.default.removeItem(at:dir) }
    public static func address(_ value: String) throws -> URL {
        guard value.utf8.count <= 8192 else { throw IntakeFailure.invalidURL }
        let text = value.trimmingCharacters(in:.whitespacesAndNewlines)
        guard text.rangeOfCharacter(from:.whitespacesAndNewlines) == nil, let c = URLComponents(string:text),
              c.scheme?.lowercased() == "https", c.host?.isEmpty == false, c.user == nil, c.password == nil,
              var url = c.url else { throw IntakeFailure.invalidURL }
        if c.fragment != nil { var clean = c; clean.fragment = nil; if let stripped = clean.url { url = stripped } }
        return url
    }
    // Where a server sends the download on to: another public site, as the hosts of real decks do, or
    // the host of the link itself. An address by number or a name of the local network was not chosen
    // by the user, so nothing is asked there.
    static func redirect(_ value: String, from link: URL) throws -> URL {
        let url = try address(value)
        let host = (url.host ?? "").lowercased(), name = host.hasSuffix(".") ? String(host.dropLast()) : host
        let open = name.range(of:#"^[a-z0-9_-]+(\.[a-z0-9_-]+)*\.[a-z][a-z0-9-]*$"#,options:.regularExpression) != nil &&
            ![".local",".localhost",".internal",".home.arpa",".lan"].contains { name.hasSuffix($0) }
        guard open || host == link.host?.lowercased() else { throw IntakeFailure.network }
        return url
    }
    public static func inbox(base: URL) -> URL { base.appendingPathComponent("intake",isDirectory:true) }
    // A directory lock bounds allocations across the containing app and extension.
    // Each owner lock is released by the kernel on process termination.
    public static func acquire(base: URL, create: Bool) throws -> DeckJob? {
        var root = inbox(base:base)
        let fm = FileManager.default
        if !create && !fm.fileExists(atPath:root.path) { return nil }
        try fm.createDirectory(at:root,withIntermediateDirectories:true)
        var values = URLResourceValues(); values.isExcludedFromBackup = true
        try root.setResourceValues(values)
        let lock = open(root.appendingPathComponent("lock").path,O_CREAT | O_RDWR,0o600)
        guard lock >= 0 else { throw IntakeFailure.read }
        defer { Darwin.close(lock) }
        guard flock(lock,LOCK_EX) == 0 else { throw IntakeFailure.busy }
        var count = 0
        var oldest: (job:DeckJob,created:Date)?
        let entries = try fm.contentsOfDirectory(at:root,includingPropertiesForKeys:[.creationDateKey,.contentModificationDateKey])
        for url in entries where UUID(uuidString:url.lastPathComponent) != nil {
            count += 1
            guard let job = try? DeckJob(url) else { continue }
            let dates = try url.resourceValues(forKeys:[.creationDateKey,.contentModificationDateKey])
            let date = dates.contentModificationDate ?? .distantPast
            if Date().timeIntervalSince(date) > 86400 || (job.file == nil && job.link == nil && !job.waitsForPicker) {
                job.discard(); count -= 1
            } else if !create {
                let created = dates.creationDate ?? date
                if created < (oldest?.created ?? .distantFuture) { oldest = (job,created) }
            }
        }
        guard create else { return oldest?.job }
        guard count < 4 else { throw IntakeFailure.busy }
        let url = root.appendingPathComponent(UUID().uuidString)
        try fm.createDirectory(at:url,withIntermediateDirectories:false)
        return try DeckJob(url)
    }
    public static func stage(base: URL, request: DeckReadRequest? = nil, write: (DeckJob) throws -> Void) throws -> DeckJob {
        guard let job = try acquire(base:base,create:true) else { throw IntakeFailure.busy }
        do {
            try request?.own(job)
            try write(job)
            try request?.check()
            try request?.own(nil)
            return job
        }
        catch { job.discard(); throw error }
    }
    public var file: URL? {
        ["apkg","tsv","csv","txt"].map { dir.appendingPathComponent("source." + $0) }.first { FileManager.default.fileExists(atPath:$0.path) }
    }
    public var hasPickedFile: Bool { FileManager.default.fileExists(atPath:dir.appendingPathComponent("bookmark").path) }

    public func rememberPickedFile(_ url: URL) throws {
        try rememberPickedFile(url) { try $0.bookmarkData(options:.minimalBookmark,includingResourceValuesForKeys:nil,relativeTo:nil) }
    }
    func rememberPickedFile(_ url: URL, bookmarkData: (URL) throws -> Data) throws {
        let bookmark = dir.appendingPathComponent("bookmark")
        if hasPickedFile { try FileManager.default.removeItem(at:bookmark) }
        let access = url.startAccessingSecurityScopedResource()
        defer { if access { url.stopAccessingSecurityScopedResource() } }
        let data = try bookmarkData(url)
        try data.write(to:dir.appendingPathComponent("bookmark"),options:.atomic)
    }

    public func finishPickedFile(request: DeckReadRequest = DeckReadRequest()) throws {
        let data = try Data(contentsOf:dir.appendingPathComponent("bookmark"))
        var stale = false
        let url = try URL(resolvingBookmarkData:data,options:.withoutUI,relativeTo:nil,bookmarkDataIsStale:&stale)
        try stage(file:url,request:request)
    }

    public var waitsForPicker: Bool { FileManager.default.fileExists(atPath:dir.appendingPathComponent("picker").path) }
    public var link: String? { try? String(contentsOf:dir.appendingPathComponent("link"),encoding:.utf8) }
    // The file name or the link the deck came from, once it is read.
    public var origin: String? { try? String(contentsOf:dir.appendingPathComponent("origin"),encoding:.utf8) }
    public func setOrigin(_ origin: String) throws {
        try origin.write(to:dir.appendingPathComponent("origin"),atomically:true,encoding:.utf8)
    }
    // The id of the deck of the catalogue the job is of.
    public var deck: String? { try? String(contentsOf:dir.appendingPathComponent("deck"),encoding:.utf8) }
    public func setDeck(_ id: String?) throws {
        let file = dir.appendingPathComponent("deck")
        if let id { try id.write(to:file,atomically:true,encoding:.utf8) }
        else if FileManager.default.fileExists(atPath:file.path) { try FileManager.default.removeItem(at:file) }
    }
    public func stage(link: String) throws {
        try Self.address(link).absoluteString.write(to:dir.appendingPathComponent("link"),atomically:true,encoding:.utf8)
    }
    private static func checkName(_ name: String) throws {
        let basename = (name as NSString).lastPathComponent.lowercased()
        if basename == "collection.apkg" || basename.hasSuffix(".colpkg") { throw IntakeFailure.backup }
    }
    func publish(_ part: URL, name: String) throws {
        try Self.checkName(name)
        var ext = (name as NSString).pathExtension.lowercased()
        if !["apkg","csv","tsv","txt"].contains(ext) {
            let f = try FileHandle(forReadingFrom:part); defer { try? f.close() }
            ext = try f.read(upToCount:2) == Data([80,75]) ? "apkg" : "txt"
        }
        try FileManager.default.moveItem(at:part,to:dir.appendingPathComponent("source." + ext))
        // A report of a card names the file or the link the deck came from, the link without its
        // query: tokens live there. address() has dropped the fragment and refused a user.
        let origin = link.flatMap { URLComponents(string:$0) }.flatMap { c -> String? in var c = c; c.query = nil; return c.string }
        try (origin ?? (name as NSString).lastPathComponent).write(to:dir.appendingPathComponent("origin"),atomically:true,encoding:.utf8)
        try? FileManager.default.removeItem(at:dir.appendingPathComponent("link"))
        try? FileManager.default.removeItem(at:dir.appendingPathComponent("picker"))
        try? FileManager.default.removeItem(at:dir.appendingPathComponent("bookmark"))
    }
    public func stage(file url: URL, name: String? = nil, coordinator: NSFileCoordinator = NSFileCoordinator(filePresenter:nil)) throws {
        try stage(file:url,name:name,request:DeckReadRequest(coordinator:coordinator))
    }

    public func stage(file url: URL, name: String? = nil, request: DeckReadRequest) throws {
        guard url.isFileURL else { throw IntakeFailure.unsupported }
        try request.own(self)
        let coordinator = request.coordinator
        try Self.checkName(url.lastPathComponent)
        if let name { try Self.checkName(name) }
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        var coordination: NSError?, result: Result<Void,Error>?
        let deadline = request.timeout(on:.global()) {}
        defer { deadline.cancel() }
        coordinator.coordinate(readingItemAt:url,options:[],error:&coordination) { local in
            result = Result {
                let input = try FileHandle(forReadingFrom:local)
                defer { try? input.close() }
                let part = dir.appendingPathComponent("copy")
                defer { try? FileManager.default.removeItem(at:part) }
                try Data().write(to:part)
                let out = try FileHandle(forWritingTo:part)
                defer { try? out.close() }
                var count = 0
                while true {
                    try request.check()
                    guard let chunk = try input.read(upToCount:65536), !chunk.isEmpty else { break }
                    count += chunk.count
                    guard count <= Self.limit else { throw IntakeFailure.limit }
                    try out.write(contentsOf:chunk)
                }
                try out.close()
                try request.check()
                try publish(part,name:name ?? url.lastPathComponent)
            }
        }
        if let coordination { try request.check(); throw coordination }
        guard let result else { throw IntakeFailure.read }
        try result.get()
    }
}
#endif
