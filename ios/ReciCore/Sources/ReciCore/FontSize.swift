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

    // The least share of its size the headword shrinks to.
    public static let headShrink = 0.6

    // The share of the line a shrunk headword's widest word is fitted to: the glyphs do not grow
    // quite in step with the size, and a word fitted to the line exactly could still break.
    public static let headRoom = 0.98

    // The size of a headword whose widest word is widest wide at size, on a line room wide: smaller
    // so that the word fits rather than breaks inside, down to headShrink of the size; a word wider
    // than that still breaks. Nothing measured yet (0) leaves the size.
    public static func head(_ size: Double, widest: Double, room: Double) -> Double {
        widest <= room || widest <= 0 || room <= 0 ? size : Swift.max(size * headShrink, size * room * headRoom / widest)
    }
}
