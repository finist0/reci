import Foundation

// The setting "Матовость стекла": how much the picture of a winter theme is blurred under the
// card and the pills. tests/glass.json holds the same rule, which the Android app and the web
// version keep too.
public enum Glass {
    public static let min = 0
    public static let max = 100
    public static let defaultBlur = 20
    // The blur radius, in points, at the largest value of the slider.
    public static let maxRadius = 24.0
    // A wide blur stops looking more frosted under a small card: the fine steps go to the lower half.
    public static let curve = 2.0

    // A value from an old backup or a hand-edited file is kept within the range of the slider.
    public static func clamp(_ blur: Int) -> Int {
        Swift.min(Swift.max(blur, min), max)
    }

    // The radius in points: 0 is no blur at all, and the picture is not drawn a second time.
    public static func radius(_ blur: Int) -> Double {
        pow(Double(clamp(blur)) / Double(max), curve) * maxRadius
    }

    // The setting "Затемнение карточки": how dark the tint of the card and the pills is, the
    // second slider; tests/glass-dim.json holds its range, default and floor.
    public static let minDim = 0
    public static let maxDim = 100
    public static let defaultDim = 30
    // The share of its opacity a tint stop keeps at the lowest value.
    public static let dimFloor = 0.35

    public static func clampDim(_ dim: Int) -> Int {
        Swift.min(Swift.max(dim, minDim), maxDim)
    }

    // The opacity of a tint stop of opacity [alpha] at the setting [dim]: the middle, 50, leaves it
    // as it is, the lowest value keeps dimFloor of it, the highest makes it opaque.
    public static func dimmed(_ alpha: Double, _ dim: Int) -> Double {
        let v = Double(clampDim(dim))
        if v <= 50 { return alpha * (dimFloor + (1 - dimFloor) * v / 50) }
        return alpha + (1 - alpha) * (v - 50) / 50
    }
}
