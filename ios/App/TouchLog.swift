import UIKit
import UIKit.UIGestureRecognizerSubclass

// UI tests: the last touches the app got, so that a tap with no effect tells a touch lost on the
// way to the app from a touch the app dropped. They are kept in the label of an element of the
// window, "uitest-touches", which a failed tap reads. Only in a debug build started by a UI test.
@MainActor
enum TouchLog {
    #if DEBUG
    static let on = ProcessInfo.processInfo.arguments.contains { $0.hasPrefix("-uitest") }

    private static var observer: NSObjectProtocol?

    static func start() {
        guard on, observer == nil else { return }
        observer = NotificationCenter.default.addObserver(forName: UIWindow.didBecomeKeyNotification, object: nil, queue: .main) { note in
            MainActor.assumeIsolated { install(note.object as? UIWindow) }
        }
    }

    private static func install(_ window: UIWindow?) {
        guard let window, !(window.gestureRecognizers ?? []).contains(where: { $0 is Recorder }) else { return }
        let label = UIView(frame: CGRect(x: 0, y: 0, width: 1, height: 1))
        label.isUserInteractionEnabled = false
        label.isAccessibilityElement = true
        label.accessibilityIdentifier = "uitest-touches"
        label.accessibilityLabel = "none"
        window.addSubview(label)
        window.addGestureRecognizer(Recorder(label))
    }

    // Sees every touch of the window and never takes one: it recognizes nothing, delays nothing
    // and is never stopped by the recognizers of the views.
    private final class Recorder: UIGestureRecognizer {
        private weak var label: UIView?
        private var lines: [String] = []

        init(_ label: UIView) {
            self.label = label
            super.init(target: nil, action: nil)
            cancelsTouchesInView = false
            delaysTouchesBegan = false
            delaysTouchesEnded = false
        }

        override func canPrevent(_ preventedGestureRecognizer: UIGestureRecognizer) -> Bool { false }
        override func canBePrevented(by preventingGestureRecognizer: UIGestureRecognizer) -> Bool { false }

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) { note("began", touches) }

        // The time is the uptime of the system, as the test reads it too; the view is the one the
        // touch hit.
        private func note(_ phase: String, _ touches: Set<UITouch>) {
            for t in touches {
                let p = t.location(in: view)
                let hit = t.view.map { String(describing: type(of: $0)) } ?? "-"
                lines.append(String(format: "%.2f %@ (%.1f, %.1f) %@", t.timestamp, phase, p.x, p.y, hit))
            }
            lines = Array(lines.suffix(8))
            label?.accessibilityLabel = lines.joined(separator: "; ")
        }

        // Once no finger is left the look at this gesture ends, and the next touch starts anew.
        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
            note("ended", touches)
            finish(event)
        }

        override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
            note("cancelled", touches)
            finish(event)
        }

        private func finish(_ event: UIEvent) {
            if event.allTouches?.allSatisfy({ $0.phase == .ended || $0.phase == .cancelled }) ?? true { state = .failed }
        }
    }
    #else
    static func start() {}
    #endif
}
