import ReciCore
import SwiftUI
import UIKit

#if DEBUG
// UI tests: the app made anew in place, as a new start with the same arguments makes it, so that
// a test that follows one with the same arguments needs no new process: the launch is a good part
// of a UI test on a simulator of the CI. Only in a debug build started with "-uitest-reset", the
// start of a fresh install, and only on a Darwin notification from the test runner.
//
// It closes what UIKit shows over the app (a sheet, an alert, the keyboard), puts back what lives
// outside the views (the tours, the decks held, the caches of the lookups and of the search, the
// timing marks) and makes the model and the screens anew (AppParts.makeAnew): the model's start
// wipes and reads the files as a new start does.
//
// What the app keeps then is told on request, for the test to compare with what a new start keeps:
// the element "uitest-state" reads "<request> <restarts> <item>=<hash> ..." for each key of the
// defaults, each file of the app and the state of the singletons.
@MainActor
enum UITestRestart {
    static let on = ProcessInfo.processInfo.arguments.contains("-uitest-reset")
    static let restartName = "rs.finist.reci.uitest-restart"
    static let stateName = "rs.finist.reci.uitest-state"
    // Not of the restart: the next touch is the one a test waits for (TouchLog.arm).
    static let touchName = "rs.finist.reci.uitest-touch"

    private(set) static var restarts = 0
    private static var requests = 0
    private static let labels = NSHashTable<UIView>.weakObjects()
    private static var label = "none"

    static func listen() {
        guard on else { return }
        let center = CFNotificationCenterGetDarwinNotifyCenter()
        CFNotificationCenterAddObserver(center, nil, uitestRestartAsked, restartName as CFString, nil, .deliverImmediately)
        CFNotificationCenterAddObserver(center, nil, uitestStateAsked, stateName as CFString, nil, .deliverImmediately)
        CFNotificationCenterAddObserver(center, nil, uitestTouchAsked, touchName as CFString, nil, .deliverImmediately)
        NotificationCenter.default.addObserver(forName: UIWindow.didBecomeKeyNotification, object: nil, queue: .main) { note in
            MainActor.assumeIsolated { install(note.object as? UIWindow) }
        }
    }

    fileprivate static func restart() {
        for scene in UIApplication.shared.connectedScenes {
            guard let scene = scene as? UIWindowScene else { continue }
            for window in scene.windows {
                window.endEditing(true)
                window.rootViewController?.dismiss(animated: false)
            }
        }
        AppParts.shared.makeAnew {
            TourEngine.shared.restartForUITest()
            OtherDecks.shared.restartForUITest()
            LemmaCache.restartForUITest()
            restartSearchCacheForUITest()
            Timing.restartForUITest()
            restarts += 1
            TouchLog.note("made anew")
        }
    }

    fileprivate static func tell() {
        requests += 1
        // A space parts the items: one in a name (a key of a card, "десити се") is written %20.
        let name = { (k: String) in k.replacingOccurrences(of: "%", with: "%25").replacingOccurrences(of: " ", with: "%20") }
        label = "\(requests) \(restarts) " + state().map { "\(name($0.key))=\($0.value)" }.sorted().joined(separator: " ")
        for view in labels.allObjects { view.accessibilityLabel = label }
    }

    private static func install(_ window: UIWindow?) {
        guard let window, !window.subviews.contains(where: { $0.accessibilityIdentifier == "uitest-state" }) else { return }
        let view = UIView(frame: CGRect(x: 0, y: 0, width: 1, height: 1))
        view.isUserInteractionEnabled = false
        view.isAccessibilityElement = true
        view.accessibilityIdentifier = "uitest-state"
        view.accessibilityLabel = label
        window.addSubview(view)
        labels.add(view)
    }

    // What the app keeps, by item: each key of its defaults and of those of the App Group, each
    // file of its own directory and of the App Group's, and the singletons.
    private static func state() -> [String: String] {
        var items: [String: String] = [:]
        if let id = Bundle.main.bundleIdentifier, let d = UserDefaults.standard.persistentDomain(forName: id) {
            for (k, v) in d { items["defaults:" + k] = hash(canonical(v)) }
        }
        if let d = UserDefaults(suiteName: LockDeck.appGroup)?.persistentDomain(forName: LockDeck.appGroup) {
            for (k, v) in d { items["group:" + k] = hash(canonical(v)) }
        }
        let fm = FileManager.default
        var roots = [("support", fm.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]),
                     ("documents", fm.urls(for: .documentDirectory, in: .userDomainMask)[0])]
        // Without the entitlement, as on the simulator of the CI, the App Group's directory is
        // one in Application Support.
        let group = LockDeck.dir.deletingLastPathComponent()
        if !group.path.hasPrefix(roots[0].1.path) { roots.append(("group", group)) }
        for (name, root) in roots {
            guard let files = fm.enumerator(at: root, includingPropertiesForKeys: [.isRegularFileKey]) else { continue }
            for case let url as URL in files {
                guard (try? url.resourceValues(forKeys: [.isRegularFileKey]))?.isRegularFile == true,
                      let data = try? Data(contentsOf: url) else { continue }
                let path = String(url.path.dropFirst(root.path.count))
                // The defaults of the App Group lie in its directory too.
                if path.hasPrefix("/Library/Preferences/") { continue }
                let item = "file:\(name)\(path)"
                // A JSON file by its keys, three deep, whatever their order: the order of the keys
                // of a dictionary differs from one dictionary to the next.
                if url.pathExtension == "json", let json = try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed]) {
                    flatten(json, item + "#", depth: 3, into: &items)
                } else {
                    items[item] = hash(data)
                }
            }
        }
        // A check for a dictionary update under way writes the state of its deck, the patch it
        // found and the word index with it when it ends, at a time no test controls: nothing of
        // the dictionary is compared until it ends, also what the other side has and this one
        // has not yet (Reuse.changed in the tests reads "dict").
        let checking = AppParts.shared.model.dict.checking
        if checking {
            for k in items.keys where k.contains("/dict/") { items[k] = "pending" }
        }
        items["dict"] = checking ? "checking" : "idle"
        items["unsettled"] = AppParts.unsettled ? "yes" : "no"
        items["tours"] = hash(Data(TourEngine.shared.stateForUITest.utf8))
        items["decks-held"] = OtherDecks.shared.stateForUITest
        items["path"] = "\(AppParts.shared.router.path.count)"
        // The arguments of the start: the test makes the app anew only for the same arguments.
        items["args"] = hash(Data(ProcessInfo.processInfo.arguments.dropFirst().joined(separator: "\u{1}").utf8))
        return items
    }

    // A dictionary by its keys, each value by its own keys down to `depth`, the rest hashed.
    private static func flatten(_ v: Any, _ path: String, depth: Int, into items: inout [String: String]) {
        guard depth > 0, let d = v as? [String: Any] else {
            items[path] = hash(canonical(v))
            return
        }
        items[path] = "{\(d.count)}"
        let sep = path.hasSuffix("#") ? "" : "."
        for (k, x) in d { flatten(x, path + sep + k, depth: depth - 1, into: &items) }
    }

    // A value of the defaults written the same whatever the order of its keys.
    private static func canonical(_ v: Any) -> Data {
        func text(_ v: Any) -> String {
            switch v {
            case let d as [String: Any]: return "{" + d.keys.sorted().map { "\($0):\(text(d[$0]!))" }.joined(separator: ",") + "}"
            case let a as [Any]: return "[" + a.map(text).joined(separator: ",") + "]"
            case let n as NSNumber: return n.stringValue
            case let d as Data: return "data:" + hash(d)
            case let d as Date: return "date:\(d.timeIntervalSince1970)"
            default: return "\(v)"
            }
        }
        return Data(text(v).utf8)
    }

    // FNV-1a, 64 bits: the same in every process, as Hasher is not.
    private static func hash(_ data: Data) -> String {
        var h: UInt64 = 0xcbf29ce484222325
        for b in data {
            h ^= UInt64(b)
            h = h &* 0x100000001b3
        }
        return String(h, radix: 16)
    }
}

// The Darwin notifications come on a thread of their own, to a C function.
private func uitestRestartAsked(_: CFNotificationCenter?, _: UnsafeMutableRawPointer?, _: CFNotificationName?,
                                _: UnsafeRawPointer?, _: CFDictionary?) {
    DispatchQueue.main.async { MainActor.assumeIsolated { UITestRestart.restart() } }
}

private func uitestStateAsked(_: CFNotificationCenter?, _: UnsafeMutableRawPointer?, _: CFNotificationName?,
                              _: UnsafeRawPointer?, _: CFDictionary?) {
    DispatchQueue.main.async { MainActor.assumeIsolated { UITestRestart.tell() } }
}

private func uitestTouchAsked(_: CFNotificationCenter?, _: UnsafeMutableRawPointer?, _: CFNotificationName?,
                              _: UnsafeRawPointer?, _: CFDictionary?) {
    DispatchQueue.main.async { MainActor.assumeIsolated { TouchLog.arm() } }
}
#endif
