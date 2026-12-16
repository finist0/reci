import Foundation

// The setting "Матовость стекла": how much the picture of a winter theme is blurred under the
// card and the pills. tests/glass.json holds the same rule, which the Android app and the web
// version keep too.
public enum Glass {
    public static let min = 0
    public static let max = 100
    public static let defaultBlur = 50
    // The blur radius, in points, at the largest value of the slider.
    public static let maxRadius = 28.0

    // A value from an old backup or a hand-edited file is kept within the range of the slider.
    public static func clamp(_ blur: Int) -> Int {
        Swift.min(Swift.max(blur, min), max)
    }

    // The radius in points: 0 is no blur at all, and the picture is not drawn a second time.
    public static func radius(_ blur: Int) -> Double {
        Double(clamp(blur)) / Double(max) * maxRadius
    }
}
