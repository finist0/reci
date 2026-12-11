import ReciCore
import UIKit
import UIKit.UIGestureRecognizerSubclass

// UI tests: the last touches the app got, so that a tap with no effect tells a touch lost on the
// way to the app from a touch the app dropped. They are kept in the label of an element of the
// window, "uitest-touches", which a failed tap reads. Only in a debug build started by a UI test.
//
// What the app did meanwhile is kept among them, as "app:" lines: the changes of the model that
// redraw the screens and the choices the controls passed on. Each also goes to the log of the
// app, which the result of the run keeps even when the app hangs and its tree cannot be read.
@MainActor
enum TouchLog {
    #if DEBUG
    static let on = ProcessInfo.processInfo.arguments.contains { $0.hasPrefix("-uitest") }

    private static var observers: [NSObjectProtocol] = []
    // The labels, one in each window that became key.
    private static let labels = NSHashTable<UIView>.weakObjects()
    private static var lines: [String] = []
    // When the current pass of the main run loop began, and the newest passes that held the main
    // thread for a tenth of a second or more: a cancelled touch tells them.
    private static var passBegan = 0.0
    private static var held: [String] = []

    static func start() {
        guard on, observers.isEmpty else { return }
        // XCTest logs each attribute it reads in the app, and the launch copies every log line to
        // stderr: a runner slow to drain that pipe held the main thread in its writes for whole
        // queries. The lines still reach the unified log.
        let null = open("/dev/null", O_WRONLY)
        if null >= 0 {
            dup2(null, STDERR_FILENO)
            close(null)
        }
        let center = NotificationCenter.default
        observers.append(center.addObserver(forName: UIWindow.didBecomeKeyNotification, object: nil, queue: .main) { note in
            MainActor.assumeIsolated {
                install(note.object as? UIWindow)
                TouchLog.note("window key")
            }
        })
        // A touch the system cancels may come with the scene or the window let go for a moment:
        // each such change is a note, so that a lost tap shows it next to its touches.
        let changes: [(Notification.Name, String)] = [
            (UIWindow.didResignKeyNotification, "window not key"),
            (UIScene.willDeactivateNotification, "scene inactive"),
            (UIScene.didActivateNotification, "scene active"),
            (UIScene.didEnterBackgroundNotification, "scene in the background"),
            (UIScene.didDisconnectNotification, "scene disconnected"),
        ]
        for (name, what) in changes {
            observers.append(center.addObserver(forName: name, object: nil, queue: .main) { _ in
                MainActor.assumeIsolated { TouchLog.note(what) }
            })
        }
        let activities = CFRunLoopActivity.afterWaiting.rawValue | CFRunLoopActivity.beforeWaiting.rawValue
        let pass = CFRunLoopObserverCreateWithHandler(nil, activities, true, 0) { _, activity in
            MainActor.assumeIsolated { TouchLog.pass(activity) }
        }
        CFRunLoopAddObserver(CFRunLoopGetMain(), pass, .commonModes)
    }

    private static func pass(_ activity: CFRunLoopActivity) {
        let now = ProcessInfo.processInfo.systemUptime
        if activity == .afterWaiting {
            passBegan = now
            return
        }
        guard passBegan > 0, now - passBegan >= 0.1 else { return }
        let line = String(format: "%.2f+%.2f", passBegan, now - passBegan)
        NSLog("UI-HELD main thread %@", line)
        held = Array((held + [line]).suffix(4))
    }

    // What the app did: its time, then "app:" and a word, never a number, so that the line
    // does not read as a touch with its place.
    static func note(_ what: @autoclosure () -> String) {
        guard on else { return }
        let text = what()
        NSLog("UI-EVENT %@", text)
        add(String(format: "%.2f app: %@", ProcessInfo.processInfo.systemUptime, text))
    }

    // The settings a change of them changed, by name.
    static func noteSet(_ before: Prefs, _ after: Prefs) {
        guard on else { return }
        func fields(_ p: Prefs) -> [String: String] {
            guard let data = try? JSONEncoder().encode(p),
                  let dict = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return [:] }
            return dict.mapValues { "\($0)" }
        }
        let a = fields(before), b = fields(after)
        let changed = Set(a.keys).union(b.keys).filter { a[$0] != b[$0] }.sorted()
        note("set " + (changed.isEmpty ? "nothing" : changed.map { "\($0) \(a[$0] ?? "-") to \(b[$0] ?? "-")" }.joined(separator: ", ")))
    }

    private static func add(_ line: String) {
        lines.append(line)
        lines = Array(lines.suffix(24))
        for label in labels.allObjects { label.accessibilityLabel = lines.joined(separator: "; ") }
    }

    private static func install(_ window: UIWindow?) {
        guard let window, !(window.gestureRecognizers ?? []).contains(where: { $0 is Recorder }) else { return }
        let view = UIView(frame: CGRect(x: 0, y: 0, width: 1, height: 1))
        view.isUserInteractionEnabled = false
        view.isAccessibilityElement = true
        view.accessibilityIdentifier = "uitest-touches"
        view.accessibilityLabel = lines.isEmpty ? "none" : lines.joined(separator: "; ")
        window.addSubview(view)
        labels.add(view)
        window.addGestureRecognizer(Recorder())
    }

    // Sees every touch of the window and never takes one: it recognizes nothing, delays nothing
    // and is never stopped by the recognizers of the views.
    private final class Recorder: UIGestureRecognizer {
        init() {
            super.init(target: nil, action: nil)
            cancelsTouchesInView = false
            delaysTouchesBegan = false
            delaysTouchesEnded = false
        }

        override func canPrevent(_ preventedGestureRecognizer: UIGestureRecognizer) -> Bool { false }
        override func canBePrevented(by preventingGestureRecognizer: UIGestureRecognizer) -> Bool { false }

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) { note("began", touches) }

        // The time is the uptime of the system, as the test reads it too; the view is the one the
        // touch hit, its class without the generic arguments, which run long in SwiftUI. Then how
        // late the app got the touch, and on a segmented control the segment selected: here, before
        // the control has seen the touch, and once the app has handled it.
        private func note(_ phase: String, _ touches: Set<UITouch>) {
            let now = ProcessInfo.processInfo.systemUptime
            for t in touches {
                let p = t.location(in: view)
                let hit = t.view.map { String(String(describing: type(of: $0)).prefix { $0 != "<" }) } ?? "-"
                var line = String(format: "%.2f %@ (%.1f, %.1f) %@, %.2f s late", t.timestamp, phase, p.x, p.y, hit, now - t.timestamp)
                if let seg = t.view as? UISegmentedControl {
                    line += ", segment \(seg.selectedSegmentIndex)"
                    if phase != "began" {
                        DispatchQueue.main.async { [weak seg] in
                            MainActor.assumeIsolated {
                                TouchLog.note("segment then \(seg.map { "\($0.selectedSegmentIndex)" } ?? "gone")")
                            }
                        }
                    }
                }
                if phase == "ended" {
                    let took = recognizers(of: t)
                    if !took.isEmpty { line += ", taken by " + took }
                }
                TouchLog.add(line)
            }
        }

        // The recognizers of the app that have begun or ended with the touch: one of them took it.
        private func recognizers(of t: UITouch) -> String {
            (t.gestureRecognizers ?? []).filter { $0 !== self }.compactMap { g -> String? in
                let name = String(String(describing: type(of: g)).prefix { $0 != "<" })
                switch g.state {
                case .began: return name + " began"
                case .changed: return name + " changed"
                case .ended: return name + " ended"
                case .cancelled: return name + " cancelled"
                default: return nil
                }
            }.joined(separator: ", ")
        }

        // A touch cancelled: what the app and its window were then, how late the cancel came to
        // the app, and the recognizers of the touch that took it, if one of the app did. A cancel
        // with none of them comes from outside the app. Then the recognizers that took nothing,
        // the system gesture gate of UIKit among them where it saw the touch. Last, the time of the
        // event, whether the views of the touches were still in a window, and how the main thread
        // was busy: a cancel UIKit made in the app from one that came from outside.
        private func why(_ touches: Set<UITouch>, _ event: UIEvent) -> String {
            let now = ProcessInfo.processInfo.systemUptime
            let late = touches.map { now - $0.timestamp }.max() ?? 0
            let all = Set(touches.flatMap { $0.gestureRecognizers ?? [] }).filter { $0 !== self }
            func named(_ g: UIGestureRecognizer) -> String { String(String(describing: type(of: g)).prefix { $0 != "<" }) }
            let took = all.compactMap { g -> String? in
                switch g.state {
                case .began: return named(g) + " began"
                case .changed: return named(g) + " changed"
                case .ended: return named(g) + " ended"
                case .cancelled: return named(g) + " cancelled"
                default: return nil
                }
            }
            let idle = all.compactMap { g -> String? in
                switch g.state {
                case .possible: return named(g) + " possible"
                case .failed: return named(g) + " failed"
                default: return nil
                }
            }
            let app: String
            switch UIApplication.shared.applicationState {
            case .active: app = "active"
            case .inactive: app = "inactive"
            case .background: app = "background"
            @unknown default: app = "?"
            }
            // The recognizer is on the window itself, whose own window is nil: read through it,
            // every cancel told "scene -, 0 windows, not key", the long press of a context menu too.
            let window = (view as? UIWindow) ?? view?.window
            let scene: String
            switch window?.windowScene?.activationState {
            case .foregroundActive?: scene = "active"
            case .foregroundInactive?: scene = "inactive"
            case .background?: scene = "background"
            case .unattached?: scene = "unattached"
            default: scene = "-"
            }
            let windows = window?.windowScene?.windows.filter { !$0.isHidden }.count ?? 0
            let key = window?.isKeyWindow == true ? "key" : "not key"
            let inWindow = touches.allSatisfy { $0.view?.window != nil } ? "in a window" : "not all in a window"
            return String(format: "%.2f why: app %@, scene %@, %ld windows, %@, %.2f s late, taken by %@, idle %@ | event %.2f, views %@, main busy since %.2f, held %@",
                          now, app, scene, windows, key, late, took.isEmpty ? "none of the app" : took.joined(separator: ", "),
                          idle.isEmpty ? "none" : idle.joined(separator: ", "), event.timestamp, inWindow, TouchLog.passBegan,
                          TouchLog.held.isEmpty ? "none" : TouchLog.held.joined(separator: " "))
        }

        // Once no finger is left the look at this gesture ends, and the next touch starts anew.
        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
            note("ended", touches)
            finish(event)
        }

        override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
            note("cancelled", touches)
            TouchLog.add(why(touches, event))
            finish(event)
        }

        private func finish(_ event: UIEvent) {
            if event.allTouches?.allSatisfy({ $0.phase == .ended || $0.phase == .cancelled }) ?? true { state = .failed }
        }
    }
    #else
    static func start() {}
    static func note(_ what: @autoclosure () -> String) {}
    static func noteSet(_ before: Prefs, _ after: Prefs) {}
    #endif
}
