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

    // The least share of its size the headword shrinks to.
    const val HEAD_SHRINK = 0.6f

    // The share of the line a shrunk headword's widest word is fitted to: the glyphs do not grow
    // quite in step with the size, and a word fitted to the line exactly could still break.
    const val HEAD_ROOM = 0.98f

    // The size of a headword whose widest word is widest wide at size, on a line room wide: smaller
    // so that the word fits rather than breaks inside, down to HEAD_SHRINK of the size; a word wider
    // than that still breaks. Nothing measured yet (0) leaves the size.
    fun head(size: Float, widest: Float, room: Float): Float =
        if (widest <= room || widest <= 0f || room <= 0f) size else maxOf(size * HEAD_SHRINK, size * room * HEAD_ROOM / widest)
}
