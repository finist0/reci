import ReciCore
import UIKit

// Lies over the whole window and lets every touch through but the second tap of a double one
// (SecondTap), which reaches nothing under it.
final class TapShield: UIView {
    private static var second = SecondTap()

    // The tap acted on now has made a step.
    static func stepped() { second.stepped() }

    static func cover(_ window: UIWindow) {
        guard !window.subviews.contains(where: { $0 is TapShield }) else { return }
        let shield = TapShield(frame: window.bounds)
        shield.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        shield.accessibilityElementsHidden = true
        window.addSubview(shield)
    }

    // Asked as a finger comes down. Without an event it is VoiceOver or a UI test that asks.
    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
        guard let event, event.type == .touches else { return false }
        return Self.second.begins(at: event.timestamp, x: point.x, y: point.y)
    }
}
