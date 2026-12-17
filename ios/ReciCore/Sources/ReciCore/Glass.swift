import Foundation

// The setting "Матовость стекла": how much the picture of a winter theme is blurred under the
// card and the pills. tests/glass.json holds the same rule, which the Android app and the web
// version keep too.
public enum Glass {
    public static let min = 0
    public static let max = 100
    public static let defaultBlur = 50
    // The blur radius, in points, at the largest value of the slider, and at its middle: a light
    // frost, which most like.
    public static let maxRadius = 24.0
    public static let middleRadius = 0.96
    // Each half grows as the share of its travel to this power: the steps next to the middle and
    // to 0 are fine.
    public static let curve = 2.0

    // A value from an old backup or a hand-edited file is kept within the range of the slider.
    public static func clamp(_ blur: Int) -> Int {
        Swift.min(Swift.max(blur, min), max)
    }

    // The radius in points: 0 is no blur at all, and the picture is not drawn a second time.
    public static func radius(_ blur: Int) -> Double {
        let v = Double(clamp(blur)), mid = Double(min + max) / 2
        if v <= mid { return pow(v / mid, curve) * middleRadius }
        return middleRadius + pow((v - mid) / (Double(max) - mid), curve) * (maxRadius - middleRadius)
    }

    // The setting "Затемнение карточки": how dark the tint of the card and the pills is, the
    // second slider; tests/glass-dim.json holds its range, default and middle.
    public static let minDim = 0
    public static let maxDim = 100
    public static let defaultDim = 50
    // The share of its opacity a tint stop keeps at the middle of the slider.
    public static let dimMiddle = 0.61

    public static func clampDim(_ dim: Int) -> Int {
        Swift.min(Swift.max(dim, minDim), maxDim)
    }

    // The opacity of a tint stop of opacity [alpha] at the setting [dim]: none at the lowest value,
    // so the card is clear glass, dimMiddle of it at the middle, 50, and from there straight up to
    // opaque at the highest.
    public static func dimmed(_ alpha: Double, _ dim: Int) -> Double {
        let v = Double(clampDim(dim))
        if v <= 50 { return alpha * dimMiddle * v / 50 }
        let t = (v - 50) / 50
        return alpha * dimMiddle * (1 - t) + t
    }
}
