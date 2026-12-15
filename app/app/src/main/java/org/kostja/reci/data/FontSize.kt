package org.kostja.reci.data

// The setting "Размер шрифта": the size of the headword of a card, in sp, which the rest of the
// text of the card follows. tests/font-size.json holds the same rule, which the iPhone app and the
// web version keep too.
object FontSize {
    const val DEFAULT = 42
    const val MIN = 28
    const val MAX = 72

    // Phrases are several words long and would wrap badly at the headword size.
    const val PHRASE = 0.72f

    // The factor of every other text of a card: 1 at the default size, so the card stays as it was
    // drawn before the setting reached past the headword. A size from an old backup is kept within
    // the range of the slider.
    fun scale(size: Int): Float = size.coerceIn(MIN, MAX) / DEFAULT.toFloat()
}
