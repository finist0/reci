import Foundation

// The second tap of a double one, at the same place: after a step from a word still green it would
// pass a word nobody has seen, or answer the next question of an exercise. The times are those of the
// taps themselves, so a slow phone tells them apart as well.
public struct SecondTap {
    private static let again = 0.4, near = 24.0
    private struct Touch { let time, x, y: Double }
    private var last: Touch?
    private var step: Touch?

    public init() {}

    // A finger comes down. True if its tap is to be dropped.
    public mutating func begins(at time: Double, x: Double, y: Double) -> Bool {
        if let step, time - step.time < Self.again, hypot(x - step.x, y - step.y) < Self.near { return true }
        last = Touch(time: time, x: x, y: y)
        return false
    }

    // The tap that began last has made a step.
    public mutating func stepped() { step = last }
}
