import Foundation

// The setting "Размер шрифта": the size of the headword of a card, in points, which the rest of
// the text of the card follows. tests/font-size.json holds the same rule, which the Android app
// and the web version keep too.
public enum FontSize {
    public static let defaultSize = 42
    public static let min = 28
    public static let max = 72

    // Phrases are several words long and would wrap badly at the headword size.
    public static let phrase = 0.72

    // The factor of every other text of a card: 1 at the default size, so the card stays as it
    // was drawn before the setting reached past the headword. A size from an old backup is kept
    // within the range of the slider.
    public static func scale(_ size: Int) -> Double {
        Double(Swift.min(Swift.max(size, min), max)) / Double(defaultSize)
    }
}
