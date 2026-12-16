package org.kostja.reci.data

// The setting "Матовость стекла": how much the picture of a winter theme is blurred under the card
// and the pills, 0..100. tests/glass.json holds the same rule, which the iPhone app and the web
// version keep too.
object Glass {
    const val DEFAULT = 50
    const val MIN = 0
    const val MAX = 100

    // The blur radius, in dp, at MAX.
    const val MAX_RADIUS = 28

    // 0 is no blur at all. A value from an old backup is kept within the range of the slider.
    fun radius(value: Int): Float = value.coerceIn(MIN, MAX) * MAX_RADIUS / MAX.toFloat()
}
